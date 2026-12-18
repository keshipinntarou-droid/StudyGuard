package com.example.studyguard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.studyguard.GuardEngine
import com.example.studyguard.GuardState
import com.example.studyguard.PurchaseResult
import com.example.studyguard.RewardApp

@Composable
fun ShopScreen(state: GuardState, toast: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("コインショップ", style = MaterialTheme.typography.headlineSmall)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("所持コイン", style = MaterialTheme.typography.titleMedium)
                    Text("${state.coins}", style = MaterialTheme.typography.headlineMedium)
                }
                if (state.timerRunning) {
                    Text(
                        "勉強中でも購入できます。購入した時間は、勉強を終えたあと対象アプリを開いている間だけ減ります。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.rewardApps.isEmpty()) {
            item {
                Text(
                    "解放対象アプリが未登録です。「設定」タブの「解放対象アプリ」から追加してください。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        items(state.rewardApps, key = { it.packageName }) { app ->
            RewardCard(app = app, coins = state.coins, toast = toast)
        }
    }
}

@Composable
private fun RewardCard(app: RewardApp, coins: Long, toast: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(app.packageName, 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.appName, style = MaterialTheme.typography.titleMedium)
                Text("1回 ${app.minutesPerPurchase}分 / ${app.coinCost}コイン", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "残り ${formatRemaining(app.remainingSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (app.remainingSeconds > 0L) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!app.isEnabled) {
                    Text("無効(購入できません)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Button(
                enabled = app.isEnabled && coins >= app.coinCost,
                onClick = {
                    when (GuardEngine.purchase(app.packageName)) {
                        PurchaseResult.OK -> toast("「${app.appName}」を${app.minutesPerPurchase}分購入しました")
                        PurchaseResult.NOT_ENOUGH_COINS -> toast("コインが足りません")
                        PurchaseResult.NOT_AVAILABLE -> toast("このアプリは購入できません")
                    }
                },
            ) { Text("購入") }
        }
    }
}
