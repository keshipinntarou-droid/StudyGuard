package com.example.studyguard

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.studyguard.ui.AppRoot
import com.example.studyguard.ui.StudyGuardTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var blockedAppName by mutableStateOf<String?>(null)
    private var requestedTab by mutableStateOf<Int?>(null)
    private var resumeTick by mutableIntStateOf(0)
    private var lockTaskActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        // タイマー稼働状態に応じて FLAG_KEEP_SCREEN_ON と Screen Pinning を切り替える
        lifecycleScope.launch {
            GuardEngine.state
                .map { it.timerRunning to it.useScreenPinning }
                .distinctUntilChanged()
                .collect { (running, pin) -> applyTimerWindowState(running, pin) }
        }

        setContent {
            StudyGuardTheme {
                AppRoot(
                    blockedAppName = blockedAppName,
                    onDismissBlocked = { blockedAppName = null },
                    requestedTab = requestedTab,
                    onTabConsumed = { requestedTab = null },
                    resumeTick = resumeTick,
                    onStartTimer = {
                        if (GuardEngine.startTimer()) {
                            ContextCompat.startForegroundService(
                                this,
                                Intent(this, GuardForegroundService::class.java),
                            )
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.getStringExtra(GuardEngine.EXTRA_ACTION)
        val appName = intent.getStringExtra(GuardEngine.EXTRA_APP_NAME)
        when (action) {
            GuardEngine.ACTION_BLOCKED -> {
                blockedAppName = appName ?: "このアプリ"
                requestedTab = TAB_SHOP
            }
            GuardEngine.ACTION_AWAY -> requestedTab = TAB_TIMER
        }
        // 同じ extras で再処理されないように消費する
        intent.removeExtra(GuardEngine.EXTRA_ACTION)
        intent.removeExtra(GuardEngine.EXTRA_APP_NAME)
    }

    private fun applyTimerWindowState(running: Boolean, pin: Boolean) {
        if (running) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Screen Pinning は端末側の設定・確認ダイアログに依存するため、失敗しても握りつぶす。
        // ピン留め中はホーム/履歴が使えず、許可アプリへ移動もできない点に注意(READMEに記載)。
        if (running && pin && !lockTaskActive) {
            try {
                startLockTask()
                lockTaskActive = true
            } catch (e: Exception) {
                Log.w(TAG, "startLockTask failed", e)
            }
        } else if ((!running || !pin) && lockTaskActive) {
            try {
                stopLockTask()
            } catch (e: Exception) {
                Log.w(TAG, "stopLockTask failed", e)
            }
            lockTaskActive = false
        }
    }

    override fun onStart() {
        super.onStart()
        GuardEngine.setActivityVisible(true)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        GuardEngine.onActivityLeft()
    }

    override fun onStop() {
        GuardEngine.setActivityVisible(false)
        GuardEngine.onActivityLeft()
        super.onStop()
    }

    override fun onDestroy() {
        if (lockTaskActive) {
            try {
                stopLockTask()
            } catch (e: Exception) {
                Log.w(TAG, "stopLockTask failed", e)
            }
            lockTaskActive = false
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MainActivity"
        const val TAB_TIMER = 0
        const val TAB_SHOP = 1
        const val TAB_SETTINGS = 2
    }
}
