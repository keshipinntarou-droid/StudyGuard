package com.example.studyguard.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.studyguard.GuardEngine
import com.example.studyguard.MainActivity
import kotlinx.coroutines.launch

@Composable
fun AppRoot(
    blockedAppName: String?,
    onDismissBlocked: () -> Unit,
    requestedTab: Int?,
    onTabConsumed: () -> Unit,
    resumeTick: Int,
    onStartTimer: () -> Unit,
) {
    val state by GuardEngine.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(MainActivity.TAB_TIMER) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }

    // Service からの起動(ブロック/離脱復帰)で指定されたタブへ切り替える
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onTabConsumed()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == MainActivity.TAB_TIMER,
                    onClick = { tab = MainActivity.TAB_TIMER },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    label = { Text("タイマー") },
                )
                NavigationBarItem(
                    selected = tab == MainActivity.TAB_SHOP,
                    onClick = { tab = MainActivity.TAB_SHOP },
                    icon = { Icon(Icons.Default.ShoppingCart, contentDescription = null) },
                    label = { Text("ショップ") },
                )
                NavigationBarItem(
                    selected = tab == MainActivity.TAB_SETTINGS,
                    onClick = { tab = MainActivity.TAB_SETTINGS },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("設定") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                MainActivity.TAB_TIMER -> TimerScreen(state, onStartTimer, toast)
                MainActivity.TAB_SHOP -> ShopScreen(state, toast)
                else -> SettingsScreen(state, resumeTick, toast)
            }
        }
    }

    // 残り時間0の解放対象アプリが開かれたときのブロック表示
    if (blockedAppName != null) {
        AlertDialog(
            onDismissRequest = onDismissBlocked,
            title = { Text("プレイ時間がありません") },
            text = { Text("「$blockedAppName」: コインが足りません。勉強してプレイ権を購入してください。") },
            confirmButton = {
                Button(onClick = {
                    tab = MainActivity.TAB_SHOP
                    onDismissBlocked()
                }) { Text("ショップへ") }
            },
            dismissButton = { TextButton(onClick = onDismissBlocked) { Text("閉じる") } },
        )
    }
}
