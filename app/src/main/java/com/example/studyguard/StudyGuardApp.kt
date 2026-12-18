package com.example.studyguard

import android.app.Application

/**
 * Activity / AccessibilityService / ForegroundService は同一プロセスで動くため、
 * Application で GuardEngine(状態の単一の置き場)を初期化しておけば全員が同じ状態を見られる。
 */
class StudyGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        GuardEngine.init(this)
    }
}
