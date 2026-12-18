package com.example.studyguard

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * アプリの頭脳。状態(StateFlow)・ルール判定・1秒ごとのタイマー/残り時間カウントを持つ。
 *
 * 2状態だけで動く:
 *   ① timerRunning = true  : 厳格モード。自アプリ/保護UI/許可アプリ以外は即座に自アプリへ戻す
 *   ② timerRunning = false : 許可アプリは自由。解放対象アプリは remainingSeconds > 0 の間だけ使え、前面にある間カウントダウン
 *
 * 前面アプリの検知は AccessibilityService(onForegroundPackage)が担当する。
 */
object GuardEngine {
    private const val TAG = "GuardEngine"

    const val EXTRA_ACTION = "extra_action"
    const val EXTRA_APP_NAME = "extra_app_name"
    const val ACTION_BLOCKED = "blocked"
    const val ACTION_AWAY = "away"

    private const val LOCKED_BY_TIMER = "勉強タイマー中は変更できません"
    private const val LOCKED_BY_REMAINING = "残り時間があるあいだは、このアプリの設定は変更できません"
    private const val MSG_AWAY = "許可されていないアプリは勉強中に使えません。勉強に戻りましょう。"

    /**
     * 厳格モード中でも「開かれても戻さない」保護対象(緊急通話・通話UIなど)。
     * 端末メーカーによってパッケージ名が違うため、主要なものを列挙している。実機で足りなければ追加する。
     */
    private val ALWAYS_SAFE_PACKAGES = setOf(
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
    )

    /**
     * 「前面アプリが変わった」とは見なさず無視するパッケージ。
     * 通知ドロワー・音量UI・権限ダイアログ・キーボードが前面扱いになって、
     * ゲームの残り時間が止まったり、厳格モードで誤って復帰ループしたりするのを防ぐ。
     */
    private val IGNORED_PACKAGES = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
    )

    private lateinit var app: Context
    private var initialized = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(GuardState())
    val state: StateFlow<GuardState> = _state.asStateFlow()

    @Volatile private var foregroundPackage: String? = null
    @Volatile private var lastLaunchMs = 0L
    @Volatile private var activityVisible = false

    // ------------------------------------------------------------------
    // 初期化
    // ------------------------------------------------------------------

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        app = context.applicationContext

        val loaded = runBlocking { GuardStore.load(app) }
        _state.value = if (loaded.timerRunning) {
            // 前回プロセスが死んだ(強制終了など) = 中断扱い。獲得予定コインは付与されない。
            loaded.copy(
                timerRunning = false,
                message = "前回のタイマーは途中で終了したため、中断扱いになりました(コインは付与されません)",
            )
        } else {
            loaded
        }

        // 変更があるたびに最新の状態を保存する(StateFlow は自動で間引かれ、1秒に1回まで)
        scope.launch {
            _state.map { it.persistable() }.distinctUntilChanged().collect { snapshot ->
                try {
                    GuardStore.save(app, snapshot)
                } catch (e: Exception) {
                    Log.w(TAG, "save failed", e)
                }
                delay(1000)
            }
        }
        scope.launch { tickerLoop() }
    }

    private fun GuardState.persistable() = copy(
        elapsedSeconds = 0L,
        awaySinceMs = 0L,
        accessibilityConnected = false,
        message = null,
    )

    // ------------------------------------------------------------------
    // 外部(Service / Activity)からの通知
    // ------------------------------------------------------------------

    fun setAccessibilityConnected(connected: Boolean) {
        if (!connected) foregroundPackage = null
        _state.update { it.copy(accessibilityConnected = connected) }
    }

    fun setActivityVisible(visible: Boolean) {
        activityVisible = visible
    }

    /** AccessibilityService から「前面ウィンドウのパッケージ」が通知される */
    fun onForegroundPackage(pkg: String) {
        if (isIgnored(pkg)) return
        foregroundPackage = pkg

        val s = _state.value
        if (s.timerRunning) {
            enforceTimer(pkg, fromTick = false)
            return
        }
        val reward = s.rewardApps.firstOrNull { it.packageName == pkg && it.isEnabled } ?: return
        if (reward.remainingSeconds <= 0L) {
            // 残り時間 0(未購入)の解放対象アプリが開かれた → ブロック画面(ショップへ誘導)
            bringToFront(ACTION_BLOCKED, reward.appName)
        }
    }

    /** MainActivity の onUserLeaveHint / onStop から呼ばれる(離脱の再確認) */
    fun onActivityLeft() {
        if (!_state.value.timerRunning) return
        scope.launch {
            delay(600)
            enforceTimer(foregroundPackage, fromTick = true)
        }
    }

    /** 前面サービスが ACTION_SCREEN_OFF を受けたとき */
    fun onScreenOff() {
        val s = _state.value
        if (!s.timerRunning || !s.screenOffInterrupts) return
        // 通話中の近接センサーによる画面オフでは中断しない
        if (foregroundPackage in ALWAYS_SAFE_PACKAGES) return
        interrupt("電源ボタンで画面が消されたため中断しました(コインは付与されません)")
    }

    // ------------------------------------------------------------------
    // 勉強タイマー
    // ------------------------------------------------------------------

    /** 開始できたら true。呼び出し側(Activity)が前面サービスを起動する */
    fun startTimer(): Boolean {
        var started = false
        _state.update { s ->
            started = false
            when {
                s.timerRunning -> s
                !s.accessibilityConnected ->
                    s.copy(message = "先に「設定」タブでアクセシビリティサービスを有効にしてください")
                else -> {
                    started = true
                    s.copy(timerRunning = true, elapsedSeconds = 0L, awaySinceMs = 0L, message = null)
                }
            }
        }
        return started
    }

    /** 通常終了: 獲得予定コインを付与する */
    fun finishTimer() {
        _state.update { s ->
            if (!s.timerRunning) {
                s
            } else {
                s.copy(
                    coins = s.coins + s.pendingCoins,
                    timerRunning = false,
                    elapsedSeconds = 0L,
                    awaySinceMs = 0L,
                    message = "お疲れさま! ${s.pendingCoins}コインを獲得しました",
                )
            }
        }
    }

    /** 緊急停止(パスコード一致のみ)。コインは付与されない */
    fun emergencyStop(code: String): Boolean {
        if (code != _state.value.passcode) return false
        interrupt("緊急停止しました(コインは付与されません)")
        return true
    }

    /** 中断: 獲得予定コインは破棄 */
    private fun interrupt(reason: String) {
        _state.update { s ->
            if (!s.timerRunning) s
            else s.copy(timerRunning = false, elapsedSeconds = 0L, awaySinceMs = 0L, message = reason)
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    // ------------------------------------------------------------------
    // コインショップ
    // ------------------------------------------------------------------

    fun purchase(pkg: String): PurchaseResult {
        var result = PurchaseResult.NOT_AVAILABLE
        _state.update { s ->
            val target = s.rewardApps.firstOrNull { it.packageName == pkg }
            when {
                target == null || !target.isEnabled -> {
                    result = PurchaseResult.NOT_AVAILABLE
                    s
                }
                s.coins < target.coinCost -> {
                    result = PurchaseResult.NOT_ENOUGH_COINS
                    s
                }
                else -> {
                    result = PurchaseResult.OK
                    s.copy(
                        coins = s.coins - target.coinCost,
                        rewardApps = s.rewardApps.map {
                            if (it.packageName == pkg) {
                                it.copy(remainingSeconds = it.remainingSeconds + target.minutesPerPurchase * 60L)
                            } else it
                        },
                    )
                }
            }
        }
        return result
    }

    // ------------------------------------------------------------------
    // 設定の変更(エラーなら文字列、成功なら null を返す)
    // ------------------------------------------------------------------

    /** そのアプリの価格・リスト変更がロック中か(タイマー中 or 残り時間が残っている) */
    fun isRewardLocked(s: GuardState, pkg: String): Boolean =
        s.timerRunning || s.rewardApps.any { it.packageName == pkg && it.remainingSeconds > 0L }

    private fun mutate(check: (GuardState) -> String?, change: (GuardState) -> GuardState): String? {
        var error: String? = null
        _state.update { s ->
            error = check(s)
            if (error == null) change(s) else s
        }
        return error
    }

    fun setAllowed(pkg: String, allowed: Boolean): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                allowed && pkg == app.packageName -> "このアプリは常に許可されています"
                allowed && s.rewardApps.any { it.packageName == pkg } ->
                    "解放対象アプリに登録済みのため、許可アプリには追加できません"
                else -> null
            }
        },
        change = { s ->
            s.copy(allowedPackages = if (allowed) s.allowedPackages + pkg else s.allowedPackages - pkg)
        },
    )

    fun addRewardApp(pkg: String, name: String): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                pkg == app.packageName -> "このアプリは登録できません"
                pkg in s.allowedPackages -> "許可アプリに登録済みのため、解放対象には追加できません"
                s.rewardApps.any { it.packageName == pkg } -> "すでに登録されています"
                else -> null
            }
        },
        change = { s -> s.copy(rewardApps = s.rewardApps + RewardApp(packageName = pkg, appName = name)) },
    )

    fun updateRewardApp(pkg: String, minutes: Int, cost: Int, enabled: Boolean): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                isRewardLocked(s, pkg) -> LOCKED_BY_REMAINING
                minutes !in 1..600 -> "解放時間は1〜600分で指定してください"
                cost !in 1..100000 -> "必要コインは1〜100000で指定してください"
                else -> null
            }
        },
        change = { s ->
            s.copy(
                rewardApps = s.rewardApps.map {
                    if (it.packageName == pkg) it.copy(minutesPerPurchase = minutes, coinCost = cost, isEnabled = enabled)
                    else it
                },
            )
        },
    )

    fun removeRewardApp(pkg: String): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                isRewardLocked(s, pkg) -> LOCKED_BY_REMAINING
                else -> null
            }
        },
        change = { s -> s.copy(rewardApps = s.rewardApps.filterNot { it.packageName == pkg }) },
    )

    fun setCoinsPerMinute(value: Int): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                value !in 1..1000 -> "コインレートは1〜1000で指定してください"
                else -> null
            }
        },
        change = { s -> s.copy(coinsPerMinute = value) },
    )

    fun setGraceSeconds(value: Int): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                value !in 0..30 -> "離脱猶予は0〜30秒で指定してください"
                else -> null
            }
        },
        change = { s -> s.copy(graceSeconds = value) },
    )

    fun setScreenOffInterrupts(value: Boolean): String? = mutate(
        check = { s -> if (s.timerRunning) LOCKED_BY_TIMER else null },
        change = { s -> s.copy(screenOffInterrupts = value) },
    )

    fun setScreenPinning(value: Boolean): String? = mutate(
        check = { s -> if (s.timerRunning) LOCKED_BY_TIMER else null },
        change = { s -> s.copy(useScreenPinning = value) },
    )

    fun setPasscode(code: String): String? = mutate(
        check = { s ->
            when {
                s.timerRunning -> LOCKED_BY_TIMER
                code.length !in 4..8 || !code.all { it.isDigit() } -> "パスコードは4〜8桁の数字にしてください"
                else -> null
            }
        },
        change = { s -> s.copy(passcode = code) },
    )

    // ------------------------------------------------------------------
    // 1秒ごとの処理
    // ------------------------------------------------------------------

    private suspend fun tickerLoop() {
        var last = SystemClock.elapsedRealtime()
        var carryMs = 0L
        while (true) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            // 端末スリープ明けの巨大な経過を丸ごと加算しないよう、1周期あたり最大2.5秒に制限
            carryMs += minOf(now - last, 2500L)
            last = now
            val secs = (carryMs / 1000L).toInt()
            carryMs %= 1000L
            if (secs > 0) {
                try {
                    tick(secs)
                } catch (e: Exception) {
                    Log.e(TAG, "tick failed", e)
                }
            }
        }
    }

    private fun tick(secs: Int) {
        if (_state.value.timerRunning) tickTimer(secs) else tickReward(secs)
    }

    private fun tickTimer(secs: Int) {
        if (!_state.value.accessibilityConnected) {
            interrupt("アクセシビリティサービスが無効になったため中断しました(コインは付与されません)")
            return
        }
        // 画面が消えている間は判定もカウントもしない(消えた時点の扱いは onScreenOff が決める)
        if (!isScreenInteractive()) return

        enforceTimer(foregroundPackage, fromTick = true)

        val s = _state.value
        if (s.timerRunning && s.awaySinceMs == 0L) {
            _state.update { if (it.timerRunning) it.copy(elapsedSeconds = it.elapsedSeconds + secs) else it }
        }
    }

    private fun tickReward(secs: Int) {
        val pkg = foregroundPackage ?: return
        val reward = _state.value.rewardApps.firstOrNull { it.packageName == pkg && it.isEnabled } ?: return
        if (!isScreenInteractive() || isKeyguardLocked()) return

        if (reward.remainingSeconds <= 0L) {
            bringToFront(ACTION_BLOCKED, reward.appName)
            return
        }
        _state.update { cur ->
            cur.copy(
                rewardApps = cur.rewardApps.map {
                    if (it.packageName == pkg) it.copy(remainingSeconds = maxOf(0L, it.remainingSeconds - secs)) else it
                },
            )
        }
        val after = _state.value.rewardApps.firstOrNull { it.packageName == pkg }
        if (after != null && after.remainingSeconds <= 0L) {
            bringToFront(ACTION_BLOCKED, after.appName)
        }
    }

    // ------------------------------------------------------------------
    // 厳格モードの判定と復帰
    // ------------------------------------------------------------------

    private fun enforceTimer(fg: String?, fromTick: Boolean) {
        val s = _state.value
        if (!s.timerRunning) return

        val violating = when {
            fg == null -> false
            // 自アプリが前面扱いでも、画面に自アプリが出ていないなら離脱(イベント取りこぼしの保険)
            fg == app.packageName -> fromTick && !activityVisible
            else -> !(fg in ALWAYS_SAFE_PACKAGES || fg in s.allowedPackages)
        }

        if (!violating) {
            if (s.awaySinceMs != 0L) {
                _state.update { if (it.awaySinceMs != 0L) it.copy(awaySinceMs = 0L) else it }
            }
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (s.awaySinceMs == 0L) {
            _state.update { if (it.awaySinceMs == 0L) it.copy(awaySinceMs = now, message = MSG_AWAY) else it }
        } else if (now - s.awaySinceMs > s.graceSeconds * 1000L) {
            interrupt("離脱猶予(${s.graceSeconds}秒)を超えたため中断しました(コインは付与されません)")
            return
        }
        bringToFront(ACTION_AWAY, null)
    }

    /** 自アプリの画面を最前面へ。連打による無限ループを避けるため 500ms 以内の再実行は無視する */
    private fun bringToFront(action: String, appName: String?) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunchMs < 500L) return
        lastLaunchMs = now

        val intent = Intent(app, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            .putExtra(EXTRA_ACTION, action)
        if (appName != null) intent.putExtra(EXTRA_APP_NAME, appName)
        try {
            app.startActivity(intent)
        } catch (e: Exception) {
            // Android 10+ のバックグラウンド起動制限で拒否される場合がある(README参照)
            Log.w(TAG, "bringToFront failed", e)
        }
    }

    private fun isIgnored(pkg: String): Boolean = pkg in IGNORED_PACKAGES || pkg in imePackages()

    private fun imePackages(): Set<String> = try {
        val imm = app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.enabledInputMethodList.map { it.packageName }.toSet()
    } catch (e: Exception) {
        emptySet()
    }

    private fun isScreenInteractive(): Boolean =
        (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    private fun isKeyguardLocked(): Boolean =
        (app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
}
