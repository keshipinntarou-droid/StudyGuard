package com.example.studyguard

/**
 * コインで解放するゲーム・アプリ1件分の設定。
 * remainingSeconds は「いま残っているプレイ秒数」で、フォアグラウンドにある間だけ減る。
 */
data class RewardApp(
    val packageName: String,
    val appName: String,
    val minutesPerPurchase: Int = 15,
    val coinCost: Int = 100,
    val remainingSeconds: Long = 0L,
    val isEnabled: Boolean = true,
)

/**
 * アプリ全体の状態。
 * 「永続化する項目」と「実行時だけの項目」を1つのデータクラスにまとめ、
 * GuardEngine の StateFlow として公開する(UI も Service もこれを見る)。
 */
data class GuardState(
    // ---------- 永続化する ----------
    val coins: Long = 0L,
    val coinsPerMinute: Int = 1,
    val graceSeconds: Int = 3,
    val screenOffInterrupts: Boolean = true,
    val useScreenPinning: Boolean = false,
    val passcode: String = DEFAULT_PASSCODE,
    val allowedPackages: Set<String> = emptySet(),
    val rewardApps: List<RewardApp> = emptyList(),
    /** 永続化するのは「異常終了の検知」用。次回起動時に true なら中断扱いにする。 */
    val timerRunning: Boolean = false,

    // ---------- 実行時のみ ----------
    val elapsedSeconds: Long = 0L,
    /** 許可外アプリに出た時刻(SystemClock.elapsedRealtime)。0 = 離脱していない */
    val awaySinceMs: Long = 0L,
    val accessibilityConnected: Boolean = false,
    val message: String? = null,
) {
    /** 今回のタイマーで獲得予定のコイン(終了時に付与、中断時は破棄) */
    val pendingCoins: Long get() = (elapsedSeconds / 60L) * coinsPerMinute

    companion object {
        const val DEFAULT_PASSCODE = "0000"
    }
}

enum class PurchaseResult { OK, NOT_ENOUGH_COINS, NOT_AVAILABLE }
