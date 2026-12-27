package com.mohanli1.ledgerboost

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.HorizontalDivider

private const val REQUEST_SHIZUKU = 10086

private val OkColor = Color(0xFF34C759)
private val WarnColor = Color(0xFFFF9F0A)
private val ErrColor = Color(0xFFFF3B30)
private val GrayColor = Color(0xFF8E8E93)

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // 配置项
    var triggerSource by remember { mutableStateOf(AppPrefs.getTriggerSource(ctx)) }
    var actionMode by remember { mutableStateOf(AppPrefs.getActionMode(ctx)) }
    var vibrateCompat by remember { mutableStateOf(AppPrefs.isVibrateCompatEnabled(ctx)) }
    var manualGuard by remember { mutableStateOf(AppPrefs.isManualGuardEnabled(ctx)) }
    var reverseTrigger by remember { mutableStateOf(AppPrefs.isReverseTriggerEnabled(ctx)) }
    var sourcePackage by remember { mutableStateOf(AppPrefs.isSourcePackageEnabled(ctx)) }
    var delayMs by remember { mutableStateOf(AppPrefs.getDelayMs(ctx)) }
    var maxEdge by remember { mutableStateOf(AppPrefs.getMaxEdge(ctx)) }
    var quality by remember { mutableStateOf(AppPrefs.getQuality(ctx)) }
    var deepLink by remember { mutableStateOf(AppPrefs.getDeepLink(ctx)) }
    var appliedDeepLink by remember { mutableStateOf(AppPrefs.getDeepLink(ctx)) }
    var targetPkg by remember { mutableStateOf(AppPrefs.getTargetPackage(ctx)) }
    var appliedTargetPkg by remember { mutableStateOf(AppPrefs.getTargetPackage(ctx)) }
    var launchTrigger by remember { mutableStateOf(AppPrefs.isLaunchTriggerEnabled(ctx)) }
    var hideRecents by remember { mutableStateOf(AppPrefs.isHideRecentsEnabled(ctx)) }
    var notifyKeepAlive by remember { mutableStateOf(AppPrefs.isNotifyKeepAliveEnabled(ctx)) }

    fun applyNotifyKeepAlive(on: Boolean) {
        notifyKeepAlive = on
        AppPrefs.setNotifyKeepAlive(ctx, on)
        if (on) {
            KeepAliveService.start(ctx)
            LedgerAccessibilityService.addEvent("已开启通知栏保活（前台服务，无需 Shizuku）")
        } else {
            KeepAliveService.stop(ctx)
            LedgerAccessibilityService.addEvent("已关闭通知栏保活")
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            applyNotifyKeepAlive(true)
        } else {
            Toast.makeText(ctx, "需要通知权限才能在通知栏常驻保活", Toast.LENGTH_LONG).show()
        }
    }

    // 运行状态
    var tab by remember { mutableStateOf(0) }
    var showLaunchDialog by remember { mutableStateOf(false) }
    var serviceEnabled by remember { mutableStateOf(LedgerAccessibilityService.isServiceEnabled(ctx)) }
    var events by remember { mutableStateOf(LedgerAccessibilityService.getEvents()) }
    var popupItem by remember { mutableStateOf(PermissionChecks.backgroundPopup(ctx)) }
    var dndItem by remember { mutableStateOf(PermissionChecks.dnd(ctx)) }
    var batteryItem by remember { mutableStateOf(PermissionChecks.battery(ctx)) }
    var likeJzReady by remember {
        mutableStateOf(ActionLauncher.isAccessibilityServiceEnabled(ctx, ActionLauncher.LIKEJZ_PACKAGE))
    }

    // 保活状态
    var guardEnabled by remember { mutableStateOf(AppPrefs.isGuardEnabled(ctx)) }
    var guardRunning by remember { mutableStateOf(false) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var shizukuAlive by remember { mutableStateOf(false) }
    var shizukuGranted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var shizukuTick by remember { mutableStateOf(0) }

    var managerName by remember { mutableStateOf(Privilege.managerLabel(ctx)) }

    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary

    // 每秒刷新服务状态、权限与日志
    LaunchedEffect(Unit) {
        if (AppPrefs.isNotifyKeepAliveEnabled(ctx)) KeepAliveService.start(ctx)
        while (true) {
            serviceEnabled = LedgerAccessibilityService.isServiceEnabled(ctx)
            events = LedgerAccessibilityService.getEvents()
            // 每次回到前台 / 配置被修改后，都从存储刷新生效值
            appliedDeepLink = AppPrefs.getDeepLink(ctx)
            appliedTargetPkg = AppPrefs.getTargetPackage(ctx)
            notifyKeepAlive = AppPrefs.isNotifyKeepAliveEnabled(ctx)
            val snapshot = withContext(Dispatchers.IO) {
                Triple(
                    PermissionChecks.backgroundPopup(ctx),
                    PermissionChecks.dnd(ctx),
                    PermissionChecks.battery(ctx)
                )
            }
            popupItem = snapshot.first
            dndItem = snapshot.second
            batteryItem = snapshot.third
            // 前置检查里的 Like记账 状态、Shizuku 状态也实时刷新，避免显示过期结果
            likeJzReady = ActionLauncher.isAccessibilityServiceEnabled(ctx, ActionLauncher.LIKEJZ_PACKAGE)
            managerName = Privilege.managerLabel(ctx)
            val sz = withContext(Dispatchers.IO) {
                KeepAlive.isShizukuAlive() to KeepAlive.isShizukuGranted()
            }
            shizukuAlive = sz.first
            shizukuGranted = sz.second
            delay(1000)
        }
    }

    // 初次进入：IO 线程检测 root / 守护 / Shizuku
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            val root = KeepAlive.hasRoot()
            val running = KeepAlive.isGuardRunning()
            val alive = KeepAlive.isShizukuAlive()
            val granted = KeepAlive.isShizukuGranted()
            listOf(root, running, alive, granted)
        }
        rootOk = result[0] as Boolean
        guardRunning = result[1] as Boolean
        shizukuAlive = result[2] as Boolean
        shizukuGranted = result[3] as Boolean
    }

    // Shizuku 授权结果回调
    DisposableEffect(Unit) {
        val handler = Handler(Looper.getMainLooper())
        val listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_SHIZUKU) {
                handler.post {
                    Toast.makeText(
                        ctx,
                        if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            "${Privilege.managerLabel(ctx)} 已授权，可开启后台守护"
                        } else {
                            "${Privilege.managerLabel(ctx)} 授权被拒绝"
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                    shizukuTick++
                }
            }
        }
        try {
            Shizuku.addRequestPermissionResultListener(listener)
        } catch (_: Throwable) {
        }
        onDispose {
            try {
                Shizuku.removeRequestPermissionResultListener(listener)
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(shizukuTick) {
        val pair = withContext(Dispatchers.IO) {
            KeepAlive.isShizukuAlive() to KeepAlive.isShizukuGranted()
        }
        shizukuAlive = pair.first
        shizukuGranted = pair.second
    }

    // ── 动作 ────────────────────────────────────────────────

    /** 用透明入口按当前设置执行一次（与 AI 键/快捷方式同一条链路） */
    fun runTest() {
        try {
            ctx.startActivity(TriggerActivity.intent(ctx, TriggerActivity.ACTION_AUTO))
        } catch (e: Exception) {
            Toast.makeText(ctx, "启动失败：${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    fun openAccessibilitySettings() {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    fun startGuard() {
        if (busy.isNotEmpty()) return
        scope.launch {
            busy = "启动守护"
            val result = withContext(Dispatchers.IO) { KeepAlive.startGuard() }
            delay(800)
            val running = if (result.ok) {
                withContext(Dispatchers.IO) { KeepAlive.isGuardRunning() }
            } else {
                false
            }
            val root = withContext(Dispatchers.IO) { KeepAlive.hasRoot() }
            val pair = withContext(Dispatchers.IO) {
                KeepAlive.isShizukuAlive() to KeepAlive.isShizukuGranted()
            }
            rootOk = root
            shizukuAlive = pair.first
            shizukuGranted = pair.second
            busy = ""
            if (result.ok) {
                guardEnabled = true
                guardRunning = running
                AppPrefs.setGuardEnabled(ctx, true)
                AppPrefs.setGuardMode(ctx, result.mode)
                LedgerAccessibilityService.addEvent("已启动后台守护（${result.mode}）")
                Toast.makeText(
                    ctx,
                    if (result.mode == "root") "Root 守护已启动" else "${Privilege.managerLabel(ctx)} 守护已启动",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                guardEnabled = false
                guardRunning = false
                AppPrefs.setGuardEnabled(ctx, false)
                AppPrefs.setGuardMode(ctx, "")
                Toast.makeText(ctx, result.message, Toast.LENGTH_LONG).show()
            }
            delay(600)
            serviceEnabled = LedgerAccessibilityService.isServiceEnabled(ctx)
        }
    }

    fun stopGuard() {
        if (busy.isNotEmpty()) return
        scope.launch {
            busy = "停止守护"
            withContext(Dispatchers.IO) { KeepAlive.stopGuard() }
            guardEnabled = false
            guardRunning = false
            AppPrefs.setGuardEnabled(ctx, false)
            AppPrefs.setGuardMode(ctx, "")
            busy = ""
            LedgerAccessibilityService.addEvent("后台守护已停止")
            Toast.makeText(ctx, "后台守护已停止", Toast.LENGTH_SHORT).show()
        }
    }

    fun repairNow() {
        if (busy.isNotEmpty()) return
        scope.launch {
            busy = "修复无障碍"
            val r = withContext(Dispatchers.IO) { KeepAlive.repair() }
            busy = ""
            val ok = r.code == 0 && r.out.contains("OK")
            Toast.makeText(
                ctx,
                if (ok) "已请求系统重新启用无障碍" else "修复失败：${r.out.take(80)}",
                Toast.LENGTH_LONG
            ).show()
            delay(700)
            serviceEnabled = LedgerAccessibilityService.isServiceEnabled(ctx)
            rootOk = withContext(Dispatchers.IO) { KeepAlive.hasRoot() }
        }
    }

    fun refreshPermissions() {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(
                    PermissionChecks.backgroundPopup(ctx),
                    PermissionChecks.dnd(ctx),
                    PermissionChecks.battery(ctx)
                )
            }
            popupItem = snapshot.first
            dndItem = snapshot.second
            batteryItem = snapshot.third
            Toast.makeText(ctx, "权限状态已刷新", Toast.LENGTH_SHORT).show()
        }
    }

    val sourceLabel = when {
        triggerSource == AppPrefs.SOURCE_SILENT -> "静音触发"
        launchTrigger -> "快捷方式 / 打开应用"
        else -> "快捷方式"
    }
    val actionLabel = if (actionMode == AppPrefs.ACTION_LINK) "快捷指令" else "分享截图"

    // 打开应用跳转的前置检查（随配置变化自动重算）
    val linkResolvable = if (actionMode == AppPrefs.ACTION_LINK) {
        ActionLauncher.canOpenLink(ctx, appliedDeepLink)
    } else true
    val targetInstalled: Boolean? = if (actionMode == AppPrefs.ACTION_SHOT && appliedTargetPkg.isNotBlank()) {
        ActionLauncher.isPackageInstalled(ctx, appliedTargetPkg)
    } else null
    val shotBlocked = actionMode == AppPrefs.ACTION_SHOT && !serviceEnabled
    val linkIsLikeJz = actionMode == AppPrefs.ACTION_LINK && ActionLauncher.isLikeJzLink(ctx, appliedDeepLink)

    val launchIssues = buildList {
        if (shotBlocked) {
            add("无障碍服务未开启，分享截图会失败；请先到「权限」页开启，或把动作改为「快捷指令」。")
        }
        if (actionMode == AppPrefs.ACTION_LINK && !linkResolvable) {
            add("未找到能处理该快捷指令的 App：请确认支持的记账软件（默认 Like记账）已安装，或在本页修改快捷指令地址。")
        }
        if (linkIsLikeJz && linkResolvable && !likeJzReady) {
            add("Like记账 的「Like记账 · 自动记账」无障碍未开启：AI 一键识屏不会生效。请到 Like记账 → 设置 开启该无障碍并配置 AI 模型。")
        }
        if (actionMode == AppPrefs.ACTION_SHOT && targetInstalled == false) {
            add("未检测到目标记账 App（$appliedTargetPkg）：触发后没有应用能接收截图。")
        }
    }
    val switchingToShortcut = triggerSource != AppPrefs.SOURCE_SHORTCUT

    fun applyDeepLink() {
        val link = deepLink.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        if (!Regex("^[A-Za-z][A-Za-z0-9+.-]*://.+").matches(link)) {
            Toast.makeText(ctx, "快捷指令格式不正确，例如 likejz://ai-scan", Toast.LENGTH_LONG).show()
            return
        }
        deepLink = link
        AppPrefs.setDeepLink(ctx, link)
        appliedDeepLink = link
        val resolved = ActionLauncher.handlerPackage(ctx, link)
        val msg = if (resolved == null) {
            "已保存快捷指令：$link（未找到能处理它的应用）"
        } else {
            "已切换快捷指令：$link → $resolved"
        }
        LedgerAccessibilityService.addEvent(msg)
        LedgerAccessibilityService.addEvent(AppPrefs.settingsLine(ctx))
        LedgerAccessibilityService.addEvent(ActionLauncher.directionLine(ctx))
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    fun applyTargetPkg() {
        val pkg = targetPkg.trim()
        if (pkg.isNotEmpty() &&
            !Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$").matches(pkg)
        ) {
            Toast.makeText(ctx, "包名格式不正确，例如 com.zyydxs.likejz", Toast.LENGTH_LONG).show()
            return
        }
        targetPkg = pkg
        AppPrefs.setTargetPackage(ctx, pkg)
        appliedTargetPkg = pkg
        val msg = when {
            pkg.isEmpty() -> "已保存：目标包名留空，截图后弹出系统分享面板"
            ActionLauncher.isPackageInstalled(ctx, pkg) -> "已切换目标应用：$pkg"
            else -> "已保存包名，但未检测到该应用：$pkg"
        }
        LedgerAccessibilityService.addEvent(msg)
        LedgerAccessibilityService.addEvent(AppPrefs.settingsLine(ctx))
        LedgerAccessibilityService.addEvent(ActionLauncher.directionLine(ctx))
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    fun confirmEnableLaunch() {
        launchTrigger = true
        AppPrefs.setLaunchTriggerEnabled(ctx, true)
        if (switchingToShortcut) {
            triggerSource = AppPrefs.SOURCE_SHORTCUT
            AppPrefs.setTriggerSource(ctx, triggerSource)
        }
        ShortcutPublisher.update(ctx)
        showLaunchDialog = false
        Toast.makeText(
            ctx,
            "已开启：启动应用即触发；回设置请长按图标 →「设置」",
            Toast.LENGTH_LONG
        ).show()
    }

    // ── 界面 ────────────────────────────────────────────────

    Scaffold(
        topBar = { TopAppBar(title = "记账增强") }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    // ═══════════════════════════════════════════
                    // 0 · 权限
                    // ═══════════════════════════════════════════
                    0 -> {
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(10.dp)
                                            .background(
                                                if (serviceEnabled) OkColor else ErrColor,
                                                CircleShape
                                            )
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (serviceEnabled) "无障碍服务运行中" else "无障碍服务未开启",
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "全部权限都在这页，点任意一行去设置，返回后自动刷新。",
                                            fontSize = 12.sp,
                                            color = summaryColor,
                                            lineHeight = 17.sp
                                        )
                                    }
                                }

                                if (!serviceEnabled) {
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        text = "去开启无障碍服务",
                                        onClick = { openAccessibilitySettings() },
                                        submit = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "Android 13+ 若开关是灰色，请到 应用信息 → 右上角 ⋮ → 允许受限设置。",
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                }

                                Spacer(Modifier.height(12.dp))
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MiuixTheme.colorScheme.outline
                                )
                                Spacer(Modifier.height(6.dp))

                                PermRow(
                                    label = "无障碍服务",
                                    text = if (serviceEnabled) "已开启" else "未开启",
                                    level = if (serviceEnabled) PermissionChecks.Level.OK else PermissionChecks.Level.BAD,
                                    usage = "静音触发必备；截屏分享也依赖它。快捷指令 + 快捷方式不需要。"
                                ) { openAccessibilitySettings() }
                                PermRow(
                                    label = "勿扰权限",
                                    text = dndItem.text,
                                    level = dndItem.level,
                                    usage = "静音触发后还原铃声需要。"
                                ) {
                                    try {
                                        ctx.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (_: Exception) {
                                    }
                                }
                                PermRow(
                                    label = "后台弹出界面",
                                    text = popupItem.text,
                                    level = popupItem.level,
                                    usage = "后台拉起记账 App 需要。小米 / Redmi 必须允许「后台弹出界面」；vivo / iQOO 还需允许「关联启动」。"
                                ) { openAppDetails(ctx) }
                                if (PermissionChecks.isVivo) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "vivo / iQOO：设置 → 应用与权限 → 权限管理 → 记账增强 → 允许「后台弹出界面」「关联启动」；再到 i 管家 → 应用管理 → 自启动 中允许。",
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                }
                                PermRow(
                                    label = "电池优化",
                                    text = batteryItem.text,
                                    level = batteryItem.level,
                                    usage = "建议设为无限制，避免后台被系统冻结。"
                                ) { requestIgnoreBatteryOptimization(ctx) }
                                PermRow(
                                    label = "自启动",
                                    text = "需手动确认（系统不开放查询）",
                                    level = PermissionChecks.Level.WARN,
                                    usage = "建议允许，重启手机后自动恢复服务。"
                                ) { openAppDetails(ctx) }

                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        text = "重新检查",
                                        onClick = { refreshPermissions() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        text = "应用详情",
                                        onClick = { openAppDetails(ctx) },
                                        submit = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    "本应用只使用系统截屏接口，不读取屏幕文字；除「检查更新」访问 Gitee / GitHub 获取版本号、下载安装包外不联网，配置与日志仅保存在本机。",
                                    fontSize = 11.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }

                    // ═══════════════════════════════════════════
                    // 1 · 触发（触发方式 + 用法 + 动作）
                    // ═══════════════════════════════════════════
                    1 -> {
                        // ① 当前组合 + 测试
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(10.dp)
                                            .background(
                                                if (serviceEnabled) OkColor else WarnColor,
                                                CircleShape
                                            )
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "$sourceLabel → $actionLabel",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (serviceEnabled) "无障碍服务运行中" else "无障碍服务未开启",
                                            fontSize = 12.sp,
                                            color = summaryColor
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                if (actionMode == AppPrefs.ACTION_SHOT && !serviceEnabled) {
                                    Button(
                                        text = "去开启无障碍服务",
                                        onClick = { openAccessibilitySettings() },
                                        submit = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "分享截图需要无障碍服务才能截屏；只选快捷指令则不需要。",
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                } else {
                                    Button(
                                        text = if (actionMode == AppPrefs.ACTION_SHOT) "测试一次（截屏并分享）" else "测试一次（快捷指令）",
                                        onClick = { runTest() },
                                        submit = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        if (actionMode == AppPrefs.ACTION_SHOT) {
                                            "走与触发时相同的链路：截当前屏幕并分享给目标记账 App。"
                                        } else {
                                            "直接打开下方设置的快捷指令地址，验证记账 App 是否接收；不需要无障碍。"
                                        },
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                }

                                if (launchTrigger && triggerSource != AppPrefs.SOURCE_SHORTCUT) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        "「打开应用即触发」已开启，但当前是「静音触发」，启动应用不会触发。",
                                        fontSize = 12.sp,
                                        color = WarnColor,
                                        lineHeight = 17.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        text = "切换到方式二",
                                        onClick = {
                                            triggerSource = AppPrefs.SOURCE_SHORTCUT
                                            AppPrefs.setTriggerSource(ctx, triggerSource)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        // ② 触发方式（分段切换，只显示当前方式）
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("触发方式", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "二选一：静音触发适合把按键/背部轻敲设为「静音」的机型；快捷方式适合能直接打开应用或快捷方式的机型。",
                                    fontSize = 12.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(10.dp))
                                SegmentedTabs(
                                    tabs = listOf("静音触发", "快捷方式 / 打开应用"),
                                    selected = if (triggerSource == AppPrefs.SOURCE_SILENT) 0 else 1,
                                    onSelect = { idx ->
                                        val target = if (idx == 0) AppPrefs.SOURCE_SILENT else AppPrefs.SOURCE_SHORTCUT
                                        if (target != triggerSource) {
                                            triggerSource = target
                                            AppPrefs.setTriggerSource(ctx, target)
                                            if (target == AppPrefs.SOURCE_SILENT && launchTrigger) {
                                                Toast.makeText(
                                                    ctx,
                                                    "已切到静音触发；「打开应用即触发」仍开启，切回方式二才生效",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                )
                                Spacer(Modifier.height(10.dp))

                                if (triggerSource == AppPrefs.SOURCE_SILENT) {
                                    Text(
                                        "系统把铃声切成静音（或振动）时触发，随即还原铃声再执行动作。不要求按键能绑定应用，适合小米 / OPPO / 一加等把背部轻敲或按键设为「静音」的机型。",
                                        fontSize = 12.sp,
                                        color = summaryColor,
                                        lineHeight = 18.sp
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    SuperSwitch(
                                        title = "兼容振动触发",
                                        summary = "铃声变成振动也算触发（部分机型「静音」实际落到振动）",
                                        checked = vibrateCompat,
                                        onCheckedChange = {
                                            vibrateCompat = it
                                            AppPrefs.setVibrateCompatEnabled(ctx, it)
                                        },
                                        insideMargin = DpSize(0.dp, 10.dp)
                                    )
                                    SuperSwitch(
                                        title = "防误触抑制",
                                        summary = "音量键或控制中心等系统界面操作不触发",
                                        checked = manualGuard,
                                        onCheckedChange = {
                                            manualGuard = it
                                            AppPrefs.setManualGuardEnabled(ctx, it)
                                        },
                                        insideMargin = DpSize(0.dp, 10.dp)
                                    )
                                    SuperSwitch(
                                        title = "静音/振动下轻敲也触发",
                                        summary = "已静音或振动时，轻敲切回响铃也触发并自动设回静音",
                                        checked = reverseTrigger,
                                        onCheckedChange = {
                                            reverseTrigger = it
                                            AppPrefs.setReverseTriggerEnabled(ctx, it)
                                        },
                                        insideMargin = DpSize(0.dp, 10.dp)
                                    )
                                    var silentHelpOpen by remember { mutableStateOf(false) }
                                    Spacer(Modifier.height(4.dp))
                                    FoldHeader(
                                        title = "静音触发怎么设置",
                                        open = silentHelpOpen,
                                        onToggle = { silentHelpOpen = !silentHelpOpen }
                                    )
                                    if (silentHelpOpen) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MiuixTheme.colorScheme.surfaceContainerHigh,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            LaunchStep(
                                                index = 1,
                                                title = "系统里绑定「静音」",
                                                body = "背部轻敲或 AI 键设为「静音」或「切换响铃、振动和静音」。小米在 设置 → 更多设置 → 快捷手势 → 背部轻敲；OPPO / 一加在 设置 → 快捷键 → 声音与振动。"
                                            )
                                            LaunchStep(
                                                index = 2,
                                                title = "开好无障碍与勿扰权限",
                                                body = if (serviceEnabled && dndItem.level == PermissionChecks.Level.OK) {
                                                    "已就绪：无障碍运行中，勿扰权限已允许"
                                                } else {
                                                    "到「权限」页开启无障碍服务和勿扰权限，并允许「后台弹出界面」，否则无法还原铃声或拉不起记账 App"
                                                }
                                            )
                                            LaunchStep(
                                                index = 3,
                                                title = "轻敲两下验证",
                                                body = "轻敲会切换铃声模式，触发后自动还原；长期静音/振动下也能轻敲触发。没反应先看「关于」页日志。"
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "其他机型：任何能把背部轻敲、侧边栏或通知栏磁贴映射为「静音」的手机都能用；没有这类操作的机型请用「快捷方式 / 打开应用」。本方式始终需要无障碍服务。",
                                                fontSize = 11.sp,
                                                lineHeight = 16.sp,
                                                color = summaryColor
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        "不经过铃声。vivo（OriginOS）等机型的背部轻敲可直接打开自定义应用或快捷方式，部分机型的 AI 键也能绑定应用或快捷方式。",
                                        fontSize = 12.sp,
                                        color = summaryColor,
                                        lineHeight = 18.sp
                                    )
                                    SuperSwitch(
                                        title = "打开应用即触发",
                                        summary = if (launchTrigger) {
                                            "启动本应用（含背部轻敲 / AI 键设为「打开记账增强」）会立即执行动作并退出；回设置请长按图标选「设置」"
                                        } else {
                                            "系统只能设成「打开应用」时用：启动即执行动作并自动退出"
                                        },
                                        checked = launchTrigger,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                showLaunchDialog = true
                                            } else {
                                                launchTrigger = false
                                                AppPrefs.setLaunchTriggerEnabled(ctx, false)
                                                Toast.makeText(ctx, "已关闭：启动应用进入设置页", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        insideMargin = DpSize(0.dp, 12.dp)
                                    )
                                    var shortcutHelpOpen by remember { mutableStateOf(false) }
                                    Spacer(Modifier.height(4.dp))
                                    FoldHeader(
                                        title = "前置检查与用法",
                                        subtitle = if (launchIssues.isEmpty()) {
                                            "当前配置没有发现问题，点击展开详情"
                                        } else {
                                            "有 ${launchIssues.size} 项需要处理，点击查看"
                                        },
                                        open = shortcutHelpOpen,
                                        onToggle = { shortcutHelpOpen = !shortcutHelpOpen }
                                    )
                                    if (shortcutHelpOpen) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MiuixTheme.colorScheme.surfaceContainerHigh,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            CheckRow(
                                                ok = !shotBlocked,
                                                label = "动作与无障碍",
                                                text = when {
                                                    actionMode == AppPrefs.ACTION_LINK -> "快捷指令 · 不需要无障碍"
                                                    serviceEnabled -> "分享截图 · 无障碍已开启"
                                                    else -> "分享截图 · 无障碍未开启，触发会失败"
                                                }
                                            )
                                            CheckRow(
                                                ok = when {
                                                    actionMode == AppPrefs.ACTION_LINK -> linkResolvable
                                                    targetPkg.isBlank() -> true
                                                    targetInstalled == true -> true
                                                    else -> false
                                                },
                                                label = "目标应用",
                                                text = if (actionMode == AppPrefs.ACTION_LINK) {
                                                    if (linkResolvable) "可处理快捷指令：${appliedDeepLink.ifBlank { AppPrefs.DEFAULT_DEEPLINK }}"
                                                    else "未找到能处理该快捷指令的 App"
                                                } else {
                                                    when {
                                                        targetPkg.isBlank() -> "未填写包名，触发时弹出系统分享面板"
                                                        targetInstalled == true -> "已安装 $targetPkg"
                                                        else -> "未检测到 $targetPkg"
                                                    }
                                                }
                                            )
                                            if (linkIsLikeJz) {
                                                CheckRow(
                                                    ok = likeJzReady,
                                                    label = "Like记账 识屏",
                                                    text = if (likeJzReady) {
                                                        "「自动记账」无障碍已开启；还需在 Like记账 内配置 AI 模型并允许悬浮窗"
                                                    } else {
                                                        "未开启「Like记账 · 自动记账」无障碍，识屏不会生效"
                                                    }
                                                )
                                                Spacer(Modifier.height(4.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    SmallButton(
                                                        text = "Like记账 权限",
                                                        onClick = {
                                                            openPackageDetails(ctx, ActionLauncher.LIKEJZ_PACKAGE)
                                                        }
                                                    )
                                                    SmallButton(
                                                        text = "$managerName 授权保活",
                                                        onClick = {
                                                            if (!shizukuGranted) {
                                                                Toast.makeText(
                                                                    ctx,
                                                                    "请先在「保活」页授权 $managerName",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                                KeepAlive.requestShizukuPermission(REQUEST_SHIZUKU)
                                                            } else if (busy.isEmpty()) {
                                                                scope.launch {
                                                                    busy = "Like记账 授权"
                                                                    val res = withContext(Dispatchers.IO) {
                                                                        val r = KeepAlive.grantWriteSecureSettings(
                                                                            ActionLauncher.LIKEJZ_PACKAGE
                                                                        )
                                                                        val ok = KeepAlive.hasWriteSecureSettings(
                                                                            ActionLauncher.LIKEJZ_PACKAGE
                                                                        )
                                                                        r to ok
                                                                    }
                                                                    busy = ""
                                                                    val ok = res.second
                                                                    val out = res.first.out.ifBlank {
                                                                        if (res.first.code == 0) "已授权" else "code=${res.first.code}"
                                                                    }
                                                                    LedgerAccessibilityService.addEvent(
                                                                        "$managerName 为 Like记账 授予 WRITE_SECURE_SETTINGS：" +
                                                                                if (ok) "成功" else "未生效（$out）"
                                                                    )
                                                                    Toast.makeText(
                                                                        ctx,
                                                                        if (ok) "已为 Like记账 授予保活权限" else "授权未生效：$out",
                                                                        Toast.LENGTH_LONG
                                                                    ).show()
                                                                }
                                                            }
                                                        }
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    "没有 Shizuku / MonetSU 也能防杀后台：「Like记账 权限」里把电池设为「无限制」、允许自启动 / 关联启动 / 后台弹出界面 / 悬浮窗，并锁定最近任务卡片。",
                                                    fontSize = 11.sp,
                                                    lineHeight = 16.sp,
                                                    color = summaryColor
                                                )
                                            }
                                            CheckRow(
                                                ok = true,
                                                label = "回设置页",
                                                text = "长按图标 →「设置」；或 系统设置 → 无障碍 → 记账增强 → 设置"
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            UsageBox(
                                                steps = listOf(
                                                    "背部轻敲 / AI 键直接打开应用" to
                                                            "系统设置里设为「打开应用 → 记账增强」，再打开上面的「打开应用即触发」。",
                                                    "绑定桌面快捷方式" to
                                                            "长按桌面图标有「立即记账」「截图记账」「快捷指令记账」「设置」四个快捷方式，可直接绑到按键。",
                                                    "回到设置页" to
                                                            "长按图标选「设置」；或 系统设置 → 无障碍 → 记账增强 → 设置。"
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // ③ 执行动作
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("执行动作", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "两种触发方式都能配这两种动作：快捷指令直达，或截屏交给记账 App 识别。",
                                    fontSize = 12.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(10.dp))
                                SegmentedTabs(
                                    tabs = listOf("快捷指令", "分享截图"),
                                    selected = if (actionMode == AppPrefs.ACTION_LINK) 0 else 1,
                                    onSelect = { idx ->
                                        actionMode = if (idx == 0) AppPrefs.ACTION_LINK else AppPrefs.ACTION_SHOT
                                        AppPrefs.setActionMode(ctx, actionMode)
                                    }
                                )
                                Spacer(Modifier.height(12.dp))

                                if (actionMode == AppPrefs.ACTION_LINK) {
                                    Text(
                                        "快捷指令（deep link）",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        InputField(
                                            value = deepLink,
                                            onValueChange = { deepLink = it },
                                            placeholder = AppPrefs.DEFAULT_DEEPLINK,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SmallButton(text = "确定", primary = true, onClick = { applyDeepLink() })
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "改完点「确定」才会切换；默认只为 Like记账 提供。",
                                            fontSize = 11.sp,
                                            color = summaryColor,
                                            lineHeight = 16.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "恢复默认",
                                            fontSize = 12.sp,
                                            color = primary,
                                            modifier = Modifier.clickable {
                                                deepLink = AppPrefs.DEFAULT_DEEPLINK
                                                applyDeepLink()
                                            }
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val linkDirty = deepLink.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK } != appliedDeepLink
                                    Text(
                                        text = "当前生效：" + ActionLauncher.describeLink(ctx, appliedDeepLink) +
                                                if (linkDirty) "（输入框有未保存修改）" else "",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 18.sp,
                                        color = if (linkResolvable) primary else ErrColor
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "默认 likejz://ai-scan 只交给 Like记账；其他软件换成它提供的地址即可，是否跳转与「分享截图」的目标包名无关。",
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                    var linkHelpOpen by remember { mutableStateOf(false) }
                                    Spacer(Modifier.height(4.dp))
                                    FoldHeader(
                                        title = "快捷指令怎么用",
                                        open = linkHelpOpen,
                                        onToggle = { linkHelpOpen = !linkHelpOpen }
                                    )
                                    if (linkHelpOpen) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MiuixTheme.colorScheme.surfaceContainerHigh,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            LaunchStep(
                                                index = 1,
                                                title = "确认快捷指令地址",
                                                body = "默认 likejz://ai-scan 是 Like记账 的「AI 一键识屏」；换用其他记账软件时改成它提供的地址。"
                                            )
                                            LaunchStep(
                                                index = 2,
                                                title = "在 Like记账 里准备好识屏",
                                                body = "Like记账 需先开启「自动记账」无障碍并配置 AI 模型，否则触发后没有反应。"
                                            )
                                            LaunchStep(
                                                index = 3,
                                                title = "点顶部「测试一次」",
                                                body = "Like记账 会在当前画面弹出识屏悬浮窗，不会跳到 Like记账 界面；出现悬浮窗就说明配好了。"
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        "目标记账 App 包名",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        InputField(
                                            value = targetPkg,
                                            onValueChange = { targetPkg = it },
                                            placeholder = AppPrefs.DEFAULT_TARGET_PACKAGE,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SmallButton(text = "确定", primary = true, onClick = { applyTargetPkg() })
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "改完点「确定」才会切换；留空 = 每次弹出系统分享面板。",
                                            fontSize = 11.sp,
                                            color = summaryColor,
                                            lineHeight = 16.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "恢复默认",
                                            fontSize = 12.sp,
                                            color = primary,
                                            modifier = Modifier.clickable {
                                                targetPkg = AppPrefs.DEFAULT_TARGET_PACKAGE
                                                applyTargetPkg()
                                            }
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val pkgDirty = targetPkg.trim() != appliedTargetPkg
                                    Text(
                                        text = "当前生效：" + (
                                                if (appliedTargetPkg.isBlank()) "系统分享面板"
                                                else appliedTargetPkg + (ActionLauncher.appLabel(ctx, appliedTargetPkg)?.let { "（$it）" } ?: "（未安装）")
                                                ) + if (pkgDirty) "（输入框有未保存修改）" else "",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 18.sp,
                                        color = if (targetInstalled == false) ErrColor else primary
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "默认 com.zyydxs.likejz 对应 Like记账；目标软件需支持从外部接收图片分享。",
                                        fontSize = 11.sp,
                                        color = summaryColor,
                                        lineHeight = 16.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    SuperSwitch(
                                        title = "附带来源应用（默认关闭）",
                                        summary = "截屏分享时附带当前前台应用的包名（如微信、支付宝），供支持它的记账软件判断支付平台、补默认账户（目前为自维护版蜜蜂记账）；其他记账软件会忽略。只取包名，不读屏幕内容，不申请应用列表权限。",
                                        checked = sourcePackage,
                                        onCheckedChange = { checked ->
                                            sourcePackage = checked
                                            AppPrefs.setSourcePackageEnabled(ctx, checked)
                                        },
                                        insideMargin = DpSize(0.dp, 12.dp)
                                    )

                                    var advancedOpen by remember { mutableStateOf(false) }
                                    var shotHelpOpen by remember { mutableStateOf(false) }
                                    Spacer(Modifier.height(4.dp))
                                    FoldHeader(
                                        title = "截图参数（延迟 / 压缩）",
                                        subtitle = "当前：延迟 ${delayMs}ms · 长边 $maxEdge · 质量 $quality",
                                        open = advancedOpen,
                                        onToggle = { advancedOpen = !advancedOpen }
                                    )
                                    if (advancedOpen) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MiuixTheme.colorScheme.surfaceContainerHigh,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text("动作延迟", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Spacer(Modifier.height(4.dp))
                                            val delayOptions = listOf(0, 100, 150, 300)
                                            SegmentedTabs(
                                                tabs = delayOptions.map { "${it}ms" },
                                                selected = delayOptions.indexOf(delayMs).coerceAtLeast(0),
                                                onSelect = { idx ->
                                                    delayMs = delayOptions[idx]
                                                    AppPrefs.setDelayMs(ctx, delayMs)
                                                }
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "静音触发后等一小会儿再执行，避免把系统音量条截进画面。",
                                                fontSize = 11.sp,
                                                color = summaryColor,
                                                lineHeight = 16.sp
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Text("压缩长边", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Spacer(Modifier.height(4.dp))
                                            val edgeOptions = listOf(1280, 1600, 2048)
                                            SegmentedTabs(
                                                tabs = edgeOptions.map { it.toString() },
                                                selected = edgeOptions.indexOf(maxEdge).coerceAtLeast(0),
                                                onSelect = { idx ->
                                                    maxEdge = edgeOptions[idx]
                                                    AppPrefs.setMaxEdge(ctx, maxEdge)
                                                }
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Text("JPEG 质量", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Spacer(Modifier.height(4.dp))
                                            val qualityOptions = listOf(80, 85, 92)
                                            SegmentedTabs(
                                                tabs = qualityOptions.map { it.toString() },
                                                selected = qualityOptions.indexOf(quality).coerceAtLeast(0),
                                                onSelect = { idx ->
                                                    quality = qualityOptions[idx]
                                                    AppPrefs.setQuality(ctx, quality)
                                                }
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "长边越大、质量越高，识图越准，但发送和识别会稍慢。",
                                                fontSize = 11.sp,
                                                color = summaryColor,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    }
                                    FoldHeader(
                                        title = "分享截图怎么用",
                                        open = shotHelpOpen,
                                        onToggle = { shotHelpOpen = !shotHelpOpen }
                                    )
                                    if (shotHelpOpen) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MiuixTheme.colorScheme.surfaceContainerHigh,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            LaunchStep(
                                                index = 1,
                                                title = "填好目标记账 App",
                                                body = "默认 com.zyydxs.likejz 对应 Like记账；换用其他记账软件时改成它的包名，留空则每次弹出系统分享面板。"
                                            )
                                            LaunchStep(
                                                index = 2,
                                                title = "开启无障碍服务",
                                                body = if (serviceEnabled) {
                                                    "已开启：截屏接口就绪"
                                                } else {
                                                    "到「权限」页开启；没有它无法截屏。支付、密码页面受系统保护，截不到内容。"
                                                }
                                            )
                                            LaunchStep(
                                                index = 3,
                                                title = "调好参数并测试",
                                                body = "点顶部「测试一次」会截取当前屏幕并发送给目标 App。"
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // ④ 常见问题（默认折叠）
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                var faqOpen by remember { mutableStateOf(false) }
                                FoldHeader(
                                    title = "常见问题与排查",
                                    subtitle = "触发没反应 / 没跳转 / 无障碍被关",
                                    open = faqOpen,
                                    onToggle = { faqOpen = !faqOpen }
                                )
                                if (faqOpen) {
                                    Column {
                                        GuideStep(
                                            title = "触发了但没跳转",
                                            body = "看「关于」页日志：出现「Like记账 已弹出识屏窗口」才算成功。若显示 Like记账 自己弹出的提示（如「请先开启 Like记账无障碍服务」），到 系统设置 → 无障碍 关掉再打开 Like记账 的「自动记账」。支付、密码等受保护页面无法识屏。"
                                        )
                                        GuideStep(
                                            title = "轻敲没有触发",
                                            body = "确认已选中「静音触发」、已开启「兼容振动触发」；长期静音时还需开启「静音/振动下轻敲也触发」。防误触抑制会把音量键或控制中心操作当成手动静音。"
                                        )
                                        GuideStep(
                                            title = "无障碍总被系统关掉",
                                            body = "不用 Shizuku 也能缓解：Like记账 和 记账增强 都设为「允许后台高耗电 / 无限制」，允许自启动、关联启动、后台弹出界面，并锁定最近任务卡片；无障碍被关后到 系统设置 → 无障碍 重新打开。已授权 Shizuku / MonetSU / Root 时，可到「保活」页开启后台守护自动修复。"
                                        )
                                        GuideStep(
                                            title = "快捷指令需要开无障碍吗？",
                                            body = "不需要。快捷指令由系统直接把链接交给 Like记账，也不需要 Shizuku / MonetSU；无障碍只用于「分享截图」模式和诊断日志确认。"
                                        )
                                        GuideStep(
                                            title = "开了「打开应用即触发」，进不去设置了",
                                            body = "长按桌面上的「记账增强」图标选「设置」；或从 系统设置 → 无障碍 → 记账增强 → 设置 进入。"
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MiuixTheme.colorScheme.outline
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "记账增强 v${UpdateChecker.currentVersion(ctx)} · 包名 com.mohanli1.ledgerboost · 除检查更新外不联网，数据仅保存在本机。",
                                    fontSize = 11.sp,
                                    color = summaryColor,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }

                    // ═══════════════════════════════════════════
                    // 2 · 保活
                    // ═══════════════════════════════════════════
                    2 -> {
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("$managerName 后台保活", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "系统清理后台后可能关闭无障碍服务。授权 $managerName 后可开启后台守护：每 10 秒检查一次并写回无障碍开关，服务被关掉后自动恢复。兼容 Shizuku 与 MonetSU，两者授权记录各自独立，用哪个都行。有 Root 时优先走 Root（独立于 App 进程，开机自启）。",
                                    fontSize = 12.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(10.dp))

                                StatusLine(
                                    label = managerName,
                                    value = when {
                                        shizukuGranted -> "已授权"
                                        shizukuAlive -> "运行中，未授权"
                                        else -> "未运行"
                                    },
                                    color = when {
                                        shizukuGranted -> OkColor
                                        shizukuAlive -> WarnColor
                                        else -> ErrColor
                                    }
                                )
                                if (shizukuAlive && !shizukuGranted) {
                                    Spacer(Modifier.height(4.dp))
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(WarnColor.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            "已连上 $managerName 服务，但读不到本应用的授权记录。",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF8A4A00),
                                            lineHeight = 18.sp
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "常见原因：① 管理器里的「已授权」还没同步到服务，重新点一次「授权」并在弹窗里允许；② 同时装了 Shizuku 和 MonetSU，两者授权记录独立，本应用只会连上其中一个。建议只保留一个授权管理器并重启本应用；③ 若你已在管理器里授权，可先点下方「诊断写入日志」把结果记下来。",
                                            fontSize = 11.sp,
                                            lineHeight = 17.sp,
                                            color = Color(0xFF8A4A00)
                                        )
                                    }
                                }
                                StatusLine(
                                    label = "Root",
                                    value = when (rootOk) {
                                        true -> "已授权"
                                        false -> "未检测到"
                                        null -> "检测中"
                                    },
                                    color = when (rootOk) {
                                        true -> OkColor
                                        null -> GrayColor
                                        else -> GrayColor
                                    }
                                )
                                StatusLine(
                                    label = "守护进程",
                                    value = when {
                                        guardRunning -> "运行中"
                                        guardEnabled -> "未运行"
                                        else -> "未开启"
                                    },
                                    color = when {
                                        guardRunning -> OkColor
                                        guardEnabled -> WarnColor
                                        else -> GrayColor
                                    }
                                )

                                Spacer(Modifier.height(12.dp))
                                if (busy.isNotEmpty()) {
                                    Text("$busy…", fontSize = 12.sp, color = primary)
                                    Spacer(Modifier.height(10.dp))
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        text = "授权 $managerName",
                                        onClick = {
                                            try {
                                                if (KeepAlive.isShizukuAlive()) {
                                                    scope.launch {
                                                        val diag = withContext(Dispatchers.IO) {
                                                            KeepAlive.shizukuDiagnostics()
                                                        }
                                                        LedgerAccessibilityService.addEvent("请求 $managerName 授权；$diag")
                                                        KeepAlive.requestShizukuPermission(REQUEST_SHIZUKU)
                                                        shizukuTick++
                                                    }
                                                } else {
                                                    Toast.makeText(
                                                        ctx,
                                                        Privilege.startHint(ctx),
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                    Privilege.openManager(ctx)
                                                }
                                            } catch (_: Exception) {
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        text = if (guardRunning) "重启后台守护" else "开启后台守护",
                                        onClick = { startGuard() },
                                        submit = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        text = "停止守护",
                                        onClick = { stopGuard() },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        text = "立即修复无障碍",
                                        onClick = { repairNow() },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SmallButton(
                                            text = "诊断写入日志",
                                            onClick = {
                                                scope.launch {
                                                    val text = withContext(Dispatchers.IO) {
                                                        KeepAlive.shizukuDiagnostics()
                                                    }
                                                    LedgerAccessibilityService.addEvent(text)
                                                    val granted2 = withContext(Dispatchers.IO) {
                                                        KeepAlive.isShizukuGranted()
                                                    }
                                                    shizukuGranted = granted2
                                                    shizukuTick++
                                                    Toast.makeText(ctx, "已写入日志，可到「关于」页查看", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                        SmallButton(
                                            text = "打开 $managerName",
                                            onClick = { Privilege.openManager(ctx) }
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "说明：守护脚本位于 /data/local/tmp/ledgerboost_guard.sh，只维护本应用自己的无障碍条目；停止守护会清理脚本与进程。Shizuku / MonetSU 在重启手机后需要重新激活。",
                                    fontSize = 11.sp,
                                    color = summaryColor,
                                    lineHeight = 16.sp
                                )
                            }
                        }

                        // 通知栏保活（无需 Shizuku）
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("通知栏保活（无需 Shizuku）", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "开启后通知栏会常驻一条「记账增强正在后台运行」的通知，用前台服务提高进程优先级，降低被系统清理的概率。它只保活记账增强自身，Like记账 的「自动记账」无障碍仍需配合电池 / 自启动设置。",
                                    fontSize = 12.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(8.dp))
                                SuperSwitch(
                                    title = "常驻通知栏保活",
                                    summary = if (notifyKeepAlive) "已开启：通知栏常驻运行通知" else "未开启",
                                    checked = notifyKeepAlive,
                                    onCheckedChange = { checked ->
                                        if (!checked) {
                                            applyNotifyKeepAlive(false)
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                ctx,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            applyNotifyKeepAlive(true)
                                        }
                                    }
                                )
                            }
                        }

                        // 无 Shizuku 的替代方案
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("没有 Shizuku / MonetSU 怎么办", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "不授权也能用：快捷指令跳转本身不需要无障碍，也不需要 Shizuku / MonetSU；只有分享截图和日志确认会用到无障碍。系统清理后台主要影响 Like记账 的「自动记账」无障碍，按下面做可以降低被杀的几率：",
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = summaryColor
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "• 电池：Like记账 和 记账增强 都设为「无限制 / 允许后台高耗电」\n" +
                                            "• 权限：允许 自启动、关联启动、后台弹出界面、悬浮窗\n" +
                                            "• 最近任务：下拉锁定 Like记账 和 记账增强 的卡片\n" +
                                            "• 无障碍被关：系统设置 → 无障碍 重新打开 Like记账 的「自动记账」\n" +
                                            "• 关闭省电 / 睡眠模式后再测",
                                    fontSize = 12.sp,
                                    lineHeight = 19.sp,
                                    color = summaryColor
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SmallButton(
                                        text = "Like记账 应用信息",
                                        onClick = { openPackageDetails(ctx, ActionLauncher.LIKEJZ_PACKAGE) }
                                    )
                                    SmallButton(
                                        text = "系统无障碍设置",
                                        onClick = { openAccessibilitySettings() }
                                    )
                                }
                            }
                        }

                        // 隐藏后台多任务卡片
                        Card {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    "后台多任务卡片",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "开启后，「记账增强」不再出现在最近任务（多任务）列表里，避免误划掉卡片把无障碍服务一起关掉。",
                                    fontSize = 12.sp,
                                    color = summaryColor,
                                    lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                SuperSwitch(
                                    title = "隐藏后台多任务卡片",
                                    summary = if (hideRecents) {
                                        "已隐藏：多任务里看不到本应用，回设置请长按图标 →「设置」"
                                    } else {
                                        "开启后从最近任务列表移除本应用；对快捷方式 / 打开应用触发同样生效"
                                    },
                                    checked = hideRecents,
                                    onCheckedChange = { checked ->
                                        hideRecents = checked
                                        AppPrefs.setHideRecentsEnabled(ctx, checked)
                                        (ctx as? android.app.Activity)?.let { Recents.apply(it) }
                                        Toast.makeText(
                                            ctx,
                                            if (checked) "已隐藏：回设置请长按图标 →「设置」" else "已恢复显示多任务卡片",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    },
                                    insideMargin = DpSize(0.dp, 12.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            MiuixTheme.colorScheme.surfaceContainerHigh,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "隐藏后怎么回到设置页",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "1. 长按桌面上的「记账增强」图标 →「设置」",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 19.sp,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "2. 或 系统设置 → 无障碍 → 记账增强 → 设置",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 19.sp,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // ═══════════════════════════════════════════
                    // 3 · 关于（开源信息 + 检查更新 + 日志）
                    // ═══════════════════════════════════════════
                    else -> {
                        AboutTab(
                            events = events,
                            onRefreshLogs = { events = LedgerAccessibilityService.getEvents() }
                        )
                    }
                }
            }

            // 底部标签栏：放在屏幕下方，单手更好点
            SegmentedTabs(
                tabs = listOf("权限", "触发", "保活", "关于"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 10.dp, bottom = 14.dp)
            )
        }
    }

    if (showLaunchDialog) {
        EnableLaunchDialog(
            actionLabel = actionLabel,
            switching = switchingToShortcut,
            issues = launchIssues,
            shotBlocked = shotBlocked,
            onDismiss = { showLaunchDialog = false },
            onOpenAccessibility = {
                showLaunchDialog = false
                openAccessibilitySettings()
                Toast.makeText(ctx, "开启无障碍后再回来打开本开关", Toast.LENGTH_LONG).show()
            },
            onConfirm = { confirmEnableLaunch() }
        )
    }
}

@Composable
private fun EnableLaunchDialog(
    actionLabel: String,
    switching: Boolean,
    issues: List<String>,
    shotBlocked: Boolean,
    onDismiss: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(24.dp))
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Text(
                text = if (issues.isEmpty()) "开启「打开应用即触发」？" else "开启前请注意",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "开启后，从桌面点图标或用背部轻敲 / AI 键「打开应用」启动时，会直接执行「$actionLabel」并退出，不再显示设置页。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            if (switching) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "当前选中的是方式一（静音触发），开启时会同时切换到方式二。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = WarnColor
                )
            }

            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MiuixTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "怎么回到设置页",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "1. 长按桌面上的「记账增强」图标 →「设置」",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 21.sp,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Text(
                    text = "2. 或 系统设置 → 无障碍 → 记账增强 → 设置",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 21.sp,
                    color = MiuixTheme.colorScheme.onSurface
                )
            }

            if (issues.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            WarnColor.copy(alpha = 0.12f),
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "注意",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB25E00)
                    )
                    Spacer(Modifier.height(4.dp))
                    issues.forEach { issue ->
                        Text(
                            text = "· $issue",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFF8A4A00)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PillButton(
                    text = "取消",
                    primary = false,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                PillButton(
                    text = if (issues.isEmpty()) "确认开启" else "仍要开启",
                    primary = true,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                )
            }

            if (shotBlocked) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "先去开启无障碍服务 →",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAccessibility() }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PillButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.surfaceContainerHigh
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) Color.White else MiuixTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SmallButton(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.surfaceContainerHigh
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (primary) Color.White else MiuixTheme.colorScheme.primary
        )
    }
}

@Composable
private fun MethodHeader(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .border(
                    width = 2.dp,
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(MiuixTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 17.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (selected) "使用中" else "点击切换",
            fontSize = 11.sp,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun UsageBox(steps: List<Pair<String, String>>, title: String = "用法") {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MiuixTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.primary
        )
        Spacer(Modifier.height(6.dp))
        steps.forEachIndexed { index, (head, body) ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            Text(
                text = head,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = body,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

@Composable
private fun SegmentedTabs(
    tabs: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(50))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        tabs.forEachIndexed { index, title ->
            val active = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (active) MiuixTheme.colorScheme.primary else Color.Transparent
                    )
                    .clickable { onSelect(index) }
                    .height(46.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    color = if (active) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun InputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .background(
                MiuixTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        textStyle = TextStyle(
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurface
        ),
        singleLine = true,
        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                inner()
            }
        }
    )
}

@Composable
private fun PermRow(
    label: String,
    text: String,
    level: PermissionChecks.Level,
    usage: String,
    onClick: () -> Unit
) {
    val color = when (level) {
        PermissionChecks.Level.OK -> OkColor
        PermissionChecks.Level.WARN -> WarnColor
        PermissionChecks.Level.BAD -> ErrColor
        PermissionChecks.Level.NA -> GrayColor
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = usage,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 16.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            color = color,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = "›",
            fontSize = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun StatusLine(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 14.sp, modifier = Modifier.width(76.dp))
        Box(
            Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            color = color,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun LaunchStep(index: Int, title: String, body: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .background(
                    MiuixTheme.colorScheme.primary.copy(alpha = 0.14f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = index.toString(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(1.dp))
            Text(
                text = body,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

@Composable
private fun FoldHeader(
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.primary
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (open) "收起" else "展开",
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.primary
        )
    }
}

@Composable
private fun CheckRow(ok: Boolean, label: String, text: String) {
    val color = if (ok) OkColor else ErrColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(78.dp),
            lineHeight = 16.sp
        )
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = if (ok) MiuixTheme.colorScheme.onSurfaceVariantSummary else ErrColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun GuideStep(title: String, body: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(3.dp))
        Text(
            text = body,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

private fun openPackageDetails(ctx: Context, pkg: String) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(ctx, "无法打开 $pkg 的应用详情", Toast.LENGTH_SHORT).show()
    }
}

private fun openAppDetails(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
    }
}

private fun requestIgnoreBatteryOptimization(ctx: Context) {
    try {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
            Toast.makeText(ctx, "已忽略电池优化", Toast.LENGTH_SHORT).show()
            return
        }
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}
