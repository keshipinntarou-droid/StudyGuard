package com.example.studyguard

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * 前面アプリの検知だけを行う AccessibilityService。
 * 判定・復帰・残り時間カウントは GuardEngine に任せる。
 *
 * [Google Play ポリシー注意]
 * AccessibilityService API は、障害のあるユーザーを支援する用途が主目的でないアプリでは
 * 審査が厳しく、申告フォーム・目立つ開示(prominent disclosure)・ユーザー同意が必要。
 * アプリブロック用途は却下される可能性があるため、本MVPは「個人利用(サイドロード)」前提。
 *
 * [Android 13+ の制限付き設定]
 * サイドロードしたAPKは、アクセシビリティのスイッチがグレーアウトされることがある。
 * その場合は 設定 > アプリ > StudyGuard > ︙ > 「制限付き設定を許可」 を実行してから有効化する。
 */
class GuardAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardEngine.setAccessibilityConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        GuardEngine.onForegroundPackage(pkg)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        GuardEngine.setAccessibilityConnected(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        GuardEngine.setAccessibilityConnected(false)
        super.onDestroy()
    }
}
