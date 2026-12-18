package com.example.studyguard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.studyguard.GuardEngine
import com.example.studyguard.GuardState

@Composable
fun TimerScreen(state: GuardState, onStartTimer: () -> Unit, toast: (String) -> Unit) {
    var showEmergency by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("勉強タイマー", style = MaterialTheme.typography.headlineSmall)

        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("所持コイン", style = MaterialTheme.typography.titleMedium)
                Text("${state.coins}", style = MaterialTheme.typography.headlineMedium)
            }
        }

        state.message?.let { MessageCard(it, onDismiss = { GuardEngine.clearMessage() }) }

        if (!state.accessibilityConnected) {
            MessageCard(
                "アクセシビリティサービスが無効です。「設定」タブの案内に従って有効にするまで、タイマーは開始できません。",
                isWarning = true,
            )
        }

        if (state.timerRunning) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("厳格モード中", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "このアプリ・許可アプリ・緊急通話だけ使えます。それ以外を開くと自動でここに戻ります。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        Text(formatHms(state.elapsedSeconds), style = MaterialTheme.typography.displayLarge)

        if (state.timerRunning) {
            Text(
                "獲得予定: ${state.pendingCoins}コイン(終了時に付与 / 中断すると破棄)",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(
                onClick = {
                    val earned = state.pendingCoins
                    GuardEngine.finishTimer()
                    toast("${earned}コインを獲得しました")
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("終了してコインを受け取る") }
            OutlinedButton(
                onClick = { showEmergency = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("緊急停止(コインなし)") }
        } else {
            Text(
                "レート: 1分 = ${state.coinsPerMinute}コイン",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(
                onClick = onStartTimer,
                enabled = state.accessibilityConnected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("勉強を開始する") }
        }
    }

    if (showEmergency) {
        EmergencyDialog(
            onDismiss = { showEmergency = false },
            onStopped = {
                showEmergency = false
                toast("緊急停止しました")
            },
        )
    }
}

@Composable
private fun EmergencyDialog(onDismiss: () -> Unit, onStopped: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("緊急停止") },
        text = {
            Column {
                Text("パスコードを入力すると、コインを受け取らずにタイマーを止めます。(初期値は 0000、設定タブで変更できます)")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.filter { c -> c.isDigit() }.take(8)
                        wrong = false
                    },
                    label = { Text("パスコード") },
                    singleLine = true,
                    isError = wrong,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (wrong) {
                    Text("パスコードが違います", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (GuardEngine.emergencyStop(code)) onStopped() else wrong = true
            }) { Text("停止する") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}
