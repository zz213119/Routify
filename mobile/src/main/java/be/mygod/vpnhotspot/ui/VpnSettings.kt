package be.mygod.vpnhotspot.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import be.mygod.vpnhotspot.util.AppLog
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import be.mygod.vpnhotspot.R
import be.mygod.vpnhotspot.xray.XrayController
import be.mygod.vpnhotspot.xray.XrayServer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.launch

/** Routify: VPN options shown on the Settings page. Both apply the next time you press Connect. */
@Composable
fun VpnDnsRow() {
    var dns by remember { mutableStateOf(XrayController.dnsServer) }
    var editDns by remember { mutableStateOf(false) }
    PreferenceRow(
        icon = R.drawable.ic_route,
        title = "DNS 服务器",
        summary = "$dns（热点设备使用此 DNS 服务器，与 VPN 开关状态无关）。下次连接时生效。",
        onClick = { editDns = true },
    )
    if (editDns) {
        var draft by remember { mutableStateOf(dns) }
        val ok = XrayController.isIpv4(draft.trim())
        AlertDialog(
            onDismissRequest = { editDns = false },
            title = { Text("DNS 服务器") },
            text = {
                Column {
                    Text("IPv4 地址，例如 1.1.1.1 或 8.8.8.8。连接到热点的设备无论 VPN 是否开启，都会向此服务器查询 DNS。")
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it }, singleLine = true,
                        isError = !ok, label = { Text("DNS 服务器") },
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = ok, onClick = {
                    XrayController.dnsServer = draft.trim(); dns = XrayController.dnsServer; editDns = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editDns = false }) { Text("取消") } },
        )
    }
}

@Composable
fun VpnModeRow() {
    var mode by remember { mutableStateOf(XrayController.mode) }
    var sel by remember { mutableStateOf(false) }
    val keys = listOf("auto", "transparent", "proxy")
    val names = listOf("自动", "Root（透明代理）", "代理")
    PreferenceRow(
        icon = R.drawable.ic_route,
        title = "模式",
        summary = names[keys.indexOf(mode)] + "。下次连接时生效。",
        onClick = { sel = true },
    )
    if (sel) PreferenceSelectionSheet(
        title = "模式",
        entryCount = 3,
        selectedIndex = keys.indexOf(mode),
        entryLabel = names::get,
        entrySummary = { when (it) {
            0 -> AnnotatedString("Uses the best way this phone allows: root when the phone is rooted, proxy otherwise.")
            1 -> AnnotatedString("Hotspot TCP, DNS and UDP go through the server with no settings on the other device. Needs root.")
            else -> AnnotatedString("Devices on your hotspot set the proxy in their Wi-Fi settings. Only apps that follow the Wi-Fi proxy are covered.")
        } },
        onDismissRequest = { sel = false },
        onSelect = { XrayController.mode = keys[it]; mode = keys[it] },
    )
}

@Composable
fun VpnCoverageRow() {
    var phone by remember { mutableStateOf(XrayController.phoneVpn) }
    var sel by remember { mutableStateOf(false) }
    val names = listOf("仅本机", "仅其他设备", "本机和其他设备")
    var devOnly by remember { mutableStateOf(XrayController.deviceOnly) }
    val cur = if (devOnly) 0 else if (phone) 2 else 1
    PreferenceRow(
        icon = R.drawable.ic_route,
        title = "连接功能的作用范围",
        summary = names[cur] + "。下次连接时生效。",
        onClick = { sel = true },
    )
    if (sel) PreferenceSelectionSheet(
        title = "连接功能的作用范围",
        entryCount = 3,
        selectedIndex = cur,
        entryLabel = names::get,
        entrySummary = { when (it) {
            0 -> AnnotatedString("Only this phone or tablet uses the VPN, like a normal VPN app. Nothing is shared. Android asks for permission the first time.")
            2 -> AnnotatedString("Also puts this phone or tablet on the VPN, like a normal VPN app. Android asks for permission the first time.")
            else -> AnnotatedString("Only devices on your hotspot use the VPN. This phone or tablet does not use it.")
        } },
        onDismissRequest = { sel = false },
        onSelect = {
            XrayController.deviceOnly = it == 0; devOnly = it == 0
            XrayController.phoneVpn = it != 1; phone = it != 1
        },
    )
}

@Composable
fun VpnFailRow() {
    var block by remember { mutableStateOf(XrayController.blockOnFail) }
    var sel by remember { mutableStateOf(false) }
    val names = listOf("使用正常网络连接", "阻止流量，直到连接恢复")
    PreferenceRow(
        icon = R.drawable.ic_route,
        title = "服务器不可用时",
        summary = names[if (block) 1 else 0] + "。下次连接时生效。",
        onClick = { sel = true },
    )
    if (sel) PreferenceSelectionSheet(
        title = "服务器不可用时",
        entryCount = 2,
        selectedIndex = if (block) 1 else 0,
        entryLabel = names::get,
        entrySummary = { AnnotatedString(if (it == 0) "Other devices keep working, but without the VPN, while the server does not answer." else "Other devices have no internet until the server answers.") },
        onDismissRequest = { sel = false },
        onSelect = { XrayController.blockOnFail = it == 1; block = it == 1 },
    )
}

@Composable
fun VpnLogRow() {
    var level by remember { mutableStateOf(XrayController.logLevel) }
    var sel by remember { mutableStateOf(false) }
    val levels = XrayController.LOG_LEVELS.toList()
    PreferenceRow(
        icon = R.drawable.ic_bug_report,
        title = "VPN 日志详细程度",
        summary = "${level.replaceFirstChar { it.uppercase() }}。仅在需要排查问题时使用调试级别，然后分享日志。",
        onClick = { sel = true },
    )
    if (sel) PreferenceSelectionSheet(
        title = "VPN 日志详细程度",
        entryCount = levels.size,
        selectedIndex = levels.indexOf(level).coerceAtLeast(0),
        entryLabel = levels::get,
        onDismissRequest = { sel = false },
        onSelect = { XrayController.logLevel = levels[it]; level = levels[it] },
    )
}

/** Settings row that opens the app-wide error log (Copy and Clear). */
/** True when Android Developer options are switched on. The Error log is shown only then. */
fun developerOptionsOn(context: Context): Boolean =
    android.provider.Settings.Global.getInt(context.contentResolver,
        android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

@Composable
fun ErrorLogRow() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    PreferenceRow(
        icon = R.drawable.ic_bug_report,
        title = "错误日志",
        summary = "查看、复制或清除最近的应用错误",
        onClick = { text = AppLog.read(); open = true },
    )
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("错误日志") },
        text = {
            Column {
                Column(androidx.compose.ui.Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(if (text.isBlank()) "暂无日志。" else text.takeLast(6000), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { AppLog.clear(); text = "" }) { Text("清空") }
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Routify 日志", text))
                }) { Text("复制") }
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("关闭") } },
    )
}


@Composable
fun VpnHealthRow() {
    var on by remember { mutableStateOf(XrayController.keepHealthy) }
    PreferenceSwitchRow(
        icon = R.drawable.ic_route,
        title = "保持连接稳定",
        summary = "持续监测网络连接；如果连接卡住，会立即尝试重连。连接期间保持 Wi‑Fi 运行，并在没有网络时暂停检测。",
        checked = on,
        onCheckedChange = { XrayController.keepHealthy = it; on = it },
    )
}

@Composable
fun VpnBootRow() {
    var on by remember { mutableStateOf(XrayController.reconnectAfterRestart) }
    PreferenceSwitchRow(
        icon = R.drawable.ic_route,
        title = "设备重启后重新连接",
        summary = "如果设备重启或 Routify 更新前 VPN 处于开启状态，应用会自动重新连接。如果 Android 要求你确认此设备的 VPN，请打开一次 Routify 并点击“连接”。",
        checked = on,
        onCheckedChange = { XrayController.reconnectAfterRestart = it; on = it },
    )
}

