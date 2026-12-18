package com.example.studyguard.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.studyguard.GuardEngine
import com.example.studyguard.GuardState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(state: GuardState, resumeTick: Int, toast: (String) -> Unit) {
    val context = LocalContext.current
    val locked = state.timerRunning

    var showAllowedPicker by remember { mutableStateOf(false) }
    var showRewardPicker by remember { mutableStateOf(false) }
    var editingPkg by remember { mutableStateOf<String?>(null) }

    val installed by produceState(initialValue = emptyList<InstalledApp>(), resumeTick) {
        value = withContext(Dispatchers.Default) { loadInstalledApps(context) }
    }

    fun report(error: String?) {
        if (error != null) toast(error)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("設定", style = MaterialTheme.typography.headlineSmall)

        if (locked) {
            MessageCard("勉強タイマー中は設定を変更できません。")
        }

        // ------------------------------------------------------------------
        // 権限・案内
        // ------------------------------------------------------------------
        SectionCard("権限と案内") {
            PermissionRow(
                title = "アクセシビリティサービス(必須)",
                description = "前面のアプリを検知するために必要です。設定 > アクセシビリティ > インストール済みのアプリ > " +
                    "StudyGuard をオンにしてください。スイッチが押せない場合は、設定 > アプリ > StudyGuard > ︙ > " +
                    "「制限付き設定を許可」を実行してからやり直してください(Android 13以降)。",
                granted = state.accessibilityConnected,
                buttonLabel = "アクセシビリティ設定を開く",
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            )
            HorizontalDivider()

            val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            val notifGranted = remember(resumeTick) {
                Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            }
            PermissionRow(
                title = "通知(Android 13以降・推奨)",
                description = "勉強タイマー中の常駐通知を表示します。許可しなくても動作しますが、システムに終了されやすくなります。",
                granted = notifGranted,
                buttonLabel = "通知を許可する",
                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            )
            HorizontalDivider()

            val batteryOk = remember(resumeTick) {
                (context.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager)
                    .isIgnoringBatteryOptimizations(context.packageName)
            }
            PermissionRow(
                title = "電池の最適化から除外(推奨)",
                description = "バックグラウンドで止められにくくなります。一覧で StudyGuard を探し「最適化しない」にしてください。",
                granted = batteryOk,
                buttonLabel = "電池の最適化設定を開く",
                onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
            )
            HorizontalDivider()

            val overlayOk = remember(resumeTick) { Settings.canDrawOverlays(context) }
            PermissionRow(
                title = "他のアプリの上に重ねて表示(任意)",
                description = "Android 10以降のバックグラウンド起動制限で、自アプリへ戻れない端末がある場合に許可すると改善することがあります。",
                granted = overlayOk,
                buttonLabel = "重ねて表示の設定を開く",
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                },
            )
        }

        // ------------------------------------------------------------------
        // コイン・タイマー設定
        // ------------------------------------------------------------------
        SectionCard("コイン・タイマー設定") {
            Stepper(
                label = "コインレート",
                valueText = "1分 = ${state.coinsPerMinute}コイン",
                enabled = !locked,
                onMinus = { report(GuardEngine.setCoinsPerMinute(state.coinsPerMinute - 1)) },
                onPlus = { report(GuardEngine.setCoinsPerMinute(state.coinsPerMinute + 1)) },
            )
            Stepper(
                label = "離脱猶予",
                valueText = "${state.graceSeconds}秒(超えると中断扱い)",
                enabled = !locked,
                onMinus = { report(GuardEngine.setGraceSeconds(state.graceSeconds - 1)) },
                onPlus = { report(GuardEngine.setGraceSeconds(state.graceSeconds + 1)) },
            )
            SwitchRow(
                title = "電源ボタンで画面オフ → 中断",
                description = "オンの場合、勉強中に画面を消すとコインを破棄して中断します。",
                checked = state.screenOffInterrupts,
                enabled = !locked,
                onChange = { report(GuardEngine.setScreenOffInterrupts(it)) },
            )
            SwitchRow(
                title = "画面固定(Screen Pinning)を併用",
                description = "勉強中にホーム/履歴ボタンを無効化します。ただし許可アプリへの切替もできなくなります。端末側の設定が必要な場合があります。",
                checked = state.useScreenPinning,
                enabled = !locked,
                onChange = { report(GuardEngine.setScreenPinning(it)) },
            )

            var code by remember(state.passcode) { mutableStateOf(state.passcode) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { c -> c.isDigit() }.take(8) },
                    label = { Text("緊急停止パスコード(4〜8桁)") },
                    singleLine = true,
                    enabled = !locked,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = !locked && code != state.passcode,
                    onClick = { toast(GuardEngine.setPasscode(code) ?: "保存しました") },
                ) { Text("保存") }
            }
        }

        // ------------------------------------------------------------------
        // 許可アプリ
        // ------------------------------------------------------------------
        SectionCard("許可アプリ(勉強中も使える)") {
            Text(
                "ここに入れたアプリは、勉強中も、勉強していない時も常に使えます。自アプリと緊急通話は自動で許可されます。",
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.allowedPackages.isEmpty()) {
                Text("未登録", style = MaterialTheme.typography.bodyMedium)
            } else {
                state.allowedPackages.sorted().forEach { AppNameRow(it) }
            }
            OutlinedButton(onClick = { showAllowedPicker = true }, enabled = !locked) {
                Text("許可アプリを選ぶ(${state.allowedPackages.size}件)")
            }
        }

        // ------------------------------------------------------------------
        // 解放対象アプリ & 価格
        // ------------------------------------------------------------------
        SectionCard("解放対象アプリ・価格(コインショップ)") {
            Text(
                "コインで購入した時間の間だけ使えるゲーム・アプリです。勉強中は使えません。" +
                    "残り時間があるアプリの設定は、時間を使い切るまで変更できません。",
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.rewardApps.isEmpty()) {
                Text("未登録", style = MaterialTheme.typography.bodyMedium)
            }
            state.rewardApps.forEach { app ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.packageName, 36.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.appName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${app.minutesPerPurchase}分 / ${app.coinCost}コイン ・ 残り ${formatRemaining(app.remainingSeconds)}" +
                                if (app.isEnabled) "" else "(無効)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { editingPkg = app.packageName }) { Text("編集") }
                }
            }
            OutlinedButton(onClick = { showRewardPicker = true }, enabled = !locked) {
                Text("解放対象アプリを選ぶ(${state.rewardApps.size}件)")
            }
        }
    }

    // ------------------------------------------------------------------
    // ダイアログ
    // ------------------------------------------------------------------
    if (showAllowedPicker) {
        AppPickerDialog(
            title = "許可アプリを選択",
            apps = installed,
            checked = state.allowedPackages,
            disabledReasons = state.rewardApps.associate { it.packageName to "解放対象アプリに登録済み" },
            onToggle = { app, on -> report(GuardEngine.setAllowed(app.packageName, on)) },
            onDismiss = { showAllowedPicker = false },
        )
    }

    if (showRewardPicker) {
        AppPickerDialog(
            title = "解放対象アプリを選択",
            apps = installed,
            checked = state.rewardApps.map { it.packageName }.toSet(),
            disabledReasons = state.allowedPackages.associateWith { "許可アプリに登録済み" },
            onToggle = { app, on ->
                if (on) report(GuardEngine.addRewardApp(app.packageName, app.label))
                else report(GuardEngine.removeRewardApp(app.packageName))
            },
            onDismiss = { showRewardPicker = false },
        )
    }

    val pkg = editingPkg
    val target = state.rewardApps.firstOrNull { it.packageName == pkg }
    if (pkg != null && target != null) {
        RewardEditDialog(state = state, packageName = pkg, onDismiss = { editingPkg = null })
    }
}

@Composable
private fun RewardEditDialog(state: GuardState, packageName: String, onDismiss: () -> Unit) {
    val app = state.rewardApps.first { it.packageName == packageName }
    val locked = GuardEngine.isRewardLocked(state, packageName)

    var minutes by remember(packageName) { mutableStateOf(app.minutesPerPurchase.toString()) }
    var cost by remember(packageName) { mutableStateOf(app.coinCost.toString()) }
    var enabled by remember(packageName) { mutableStateOf(app.isEnabled) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.appName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (locked) {
                    val reason = if (state.timerRunning) "勉強タイマー中は変更できません。"
                    else "残り時間があるため、使い切るまで変更・削除できません。"
                    Text(reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = minutes,
                    onValueChange = { minutes = it.filter { c -> c.isDigit() }.take(3); error = null },
                    label = { Text("1回の購入で解放される時間(分)") },
                    singleLine = true,
                    enabled = !locked,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it.filter { c -> c.isDigit() }.take(6); error = null },
                    label = { Text("必要コイン数") },
                    singleLine = true,
                    enabled = !locked,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                SwitchRow(
                    title = "有効",
                    description = "無効にするとショップで購入できなくなります。",
                    checked = enabled,
                    enabled = !locked,
                    onChange = { enabled = it },
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                enabled = !locked,
                onClick = {
                    val m = minutes.toIntOrNull()
                    val c = cost.toIntOrNull()
                    if (m == null || c == null) {
                        error = "数字を入力してください"
                    } else {
                        val err = GuardEngine.updateRewardApp(packageName, m, c, enabled)
                        if (err == null) onDismiss() else error = err
                    }
                },
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                TextButton(
                    enabled = !locked,
                    onClick = {
                        val err = GuardEngine.removeRewardApp(packageName)
                        if (err == null) onDismiss() else error = err
                    },
                ) { Text("削除", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("キャンセル") }
            }
        },
    )
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (granted) "✅" else "⚠️")
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        Text(description, style = MaterialTheme.typography.bodySmall)
        if (!granted) {
            OutlinedButton(onClick = onClick) { Text(buttonLabel) }
        }
    }
}

@Composable
private fun Stepper(
    label: String,
    valueText: String,
    enabled: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(valueText, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = onMinus, enabled = enabled) { Text("−") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onPlus, enabled = enabled) { Text("＋") }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
