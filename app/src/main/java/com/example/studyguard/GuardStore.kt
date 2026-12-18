package com.example.studyguard

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.guardDataStore by preferencesDataStore(name = "study_guard")

/** DataStore(Preferences) による永続化。解放対象リストだけ JSON 文字列で保存する。 */
internal object GuardStore {
    private val COINS = longPreferencesKey("coins")
    private val RATE = intPreferencesKey("coins_per_minute")
    private val GRACE = intPreferencesKey("grace_seconds")
    private val SCREEN_OFF = booleanPreferencesKey("screen_off_interrupts")
    private val PINNING = booleanPreferencesKey("use_screen_pinning")
    private val PASSCODE = stringPreferencesKey("passcode")
    private val ALLOWED = stringSetPreferencesKey("allowed_packages")
    private val REWARDS = stringPreferencesKey("reward_apps_json")
    private val TIMER_RUNNING = booleanPreferencesKey("timer_running")

    suspend fun load(context: Context): GuardState {
        return try {
            val p = context.guardDataStore.data.first()
            GuardState(
                coins = p[COINS] ?: 0L,
                coinsPerMinute = p[RATE] ?: 1,
                graceSeconds = p[GRACE] ?: 3,
                screenOffInterrupts = p[SCREEN_OFF] ?: true,
                useScreenPinning = p[PINNING] ?: false,
                passcode = p[PASSCODE] ?: GuardState.DEFAULT_PASSCODE,
                allowedPackages = p[ALLOWED] ?: emptySet(),
                rewardApps = decodeRewards(p[REWARDS]),
                timerRunning = p[TIMER_RUNNING] ?: false,
            )
        } catch (e: Exception) {
            GuardState()
        }
    }

    suspend fun save(context: Context, s: GuardState) {
        context.guardDataStore.edit { p ->
            p[COINS] = s.coins
            p[RATE] = s.coinsPerMinute
            p[GRACE] = s.graceSeconds
            p[SCREEN_OFF] = s.screenOffInterrupts
            p[PINNING] = s.useScreenPinning
            p[PASSCODE] = s.passcode
            p[ALLOWED] = s.allowedPackages
            p[REWARDS] = encodeRewards(s.rewardApps)
            p[TIMER_RUNNING] = s.timerRunning
        }
    }

    private fun encodeRewards(list: List<RewardApp>): String {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("p", r.packageName)
                    .put("n", r.appName)
                    .put("m", r.minutesPerPurchase)
                    .put("c", r.coinCost)
                    .put("r", r.remainingSeconds)
                    .put("e", r.isEnabled)
            )
        }
        return arr.toString()
    }

    private fun decodeRewards(json: String?): List<RewardApp> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RewardApp(
                    packageName = o.getString("p"),
                    appName = o.getString("n"),
                    minutesPerPurchase = o.optInt("m", 15),
                    coinCost = o.optInt("c", 100),
                    remainingSeconds = o.optLong("r", 0L),
                    isEnabled = o.optBoolean("e", true),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
