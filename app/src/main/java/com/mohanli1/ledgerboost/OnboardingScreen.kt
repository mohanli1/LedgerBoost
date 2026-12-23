package com.mohanli1.ledgerboost

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ObOk = Color(0xFF34C759)
private val ObWarn = Color(0xFFFF9F0A)
private val ObErr = Color(0xFFFF3B30)
private val ObGray = Color(0xFF8E8E93)

/** 应用根入口：首次启动先走引导，完成后再进入主界面 */
@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    var onboarded by remember { mutableStateOf(AppPrefs.isOnboarded(ctx)) }
    var showNotice by remember { mutableStateOf(!AppPrefs.isNoticeShown(ctx)) }
    var launchUpdate by remember { mutableStateOf<UpdateInfo?>(null) }

    // 打开 App 自动检查更新：有新版本只弹窗提示，不自动下载
    LaunchedEffect(onboarded, showNotice) {
        if (onboarded && !showNotice && !UpdateAutoCheck.checkedThisProcess) {
            UpdateAutoCheck.checkedThisProcess = true
            delay(600)
            val result = withContext(Dispatchers.IO) { UpdateChecker.check(ctx) }
            if (result is UpdateResult.Newer) launchUpdate = result.info
        }
    }

    if (onboarded) {
        HomeScreen()
    } else {
        OnboardingScreen(
            onDone = {
                AppPrefs.setOnboarded(ctx, true)
                onboarded = true
            }
        )
    }
    if (showNotice) {
        FirstRunNoticeDialog(
            onConfirm = {
                AppPrefs.setNoticeShown(ctx, true)
                showNotice = false
            }
        )
    }
    val pending = launchUpdate
    if (pending != null) {
        UpdateDialog(
            info = pending,
            currentVersion = UpdateChecker.currentVersion(ctx),
            onDismiss = { launchUpdate = null }
        )
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(0) }

    // 首次引导不可跳过；按返回键只能退回上一步
    BackHandler(enabled = step > 0) { step -= 1 }

    var triggerSource by remember { mutableStateOf(AppPrefs.getTriggerSource(ctx)) }
    var actionMode by remember { mutableStateOf(AppPrefs.getActionMode(ctx)) }
    var deepLink by remember { mutableStateOf(AppPrefs.getDeepLink(ctx)) }
    var appliedDeepLink by remember { mutableStateOf(AppPrefs.getDeepLink(ctx)) }
    var targetPkg by remember { mutableStateOf(AppPrefs.getTargetPackage(ctx)) }
    var appliedTargetPkg by remember { mutableStateOf(AppPrefs.getTargetPackage(ctx)) }
    var launchTrigger by remember { mutableStateOf(AppPrefs.isLaunchTriggerEnabled(ctx)) }

    var serviceEnabled by remember { mutableStateOf(LedgerAccessibilityService.isServiceEnabled(ctx)) }
    var popupItem by remember { mutableStateOf(PermissionChecks.backgroundPopup(ctx)) }
    var dndItem by remember { mutableStateOf(PermissionChecks.dnd(ctx)) }
    var batteryItem by remember { mutableStateOf(PermissionChecks.battery(ctx)) }

    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary

    // 每秒刷新权限状态（从系统设置返回后自动更新）
    LaunchedEffect(Unit) {
        while (true) {
            serviceEnabled = LedgerAccessibilityService.isServiceEnabled(ctx)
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
            delay(1000)
        }
    }

    val linkResolvable = if (actionMode == AppPrefs.ACTION_LINK) {
        ActionLauncher.canOpenLink(ctx, appliedDeepLink)
    } else true
    val targetInstalled: Boolean? = if (actionMode == AppPrefs.ACTION_SHOT && appliedTargetPkg.isNotBlank()) {
        ActionLauncher.isPackageInstalled(ctx, appliedTargetPkg)
    } else null
    val shotBlocked = actionMode == AppPrefs.ACTION_SHOT && !serviceEnabled
    val accessNeeded = triggerSource == AppPrefs.SOURCE_SILENT || actionMode == AppPrefs.ACTION_SHOT
    val dndNeeded = triggerSource == AppPrefs.SOURCE_SILENT

    fun finish() {
        ShortcutPublisher.update(ctx)
        AppPrefs.setOnboarded(ctx, true)
        onDone()
    }

    fun applyDeepLink() {
        val link = deepLink.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        if (!Regex("^[A-Za-z][A-Za-z0-9+.-]*://.+").matches(link)) {
            Toast.makeText(ctx, "快捷指令格式不正确，例如 likejz://ai-scan", Toast.LENGTH_LONG).show()
            return
        }
        deepLink = link
        AppPrefs.setDeepLink(ctx, link)
        appliedDeepLink = link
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
    }

    Scaffold(
        topBar = { TopAppBar(title = "记账增强") }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // 步骤头：进度（首次引导不可跳过）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "第 ${step + 1} / 4 步",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = primary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "首次设置需走完 4 步",
                    fontSize = 12.sp,
                    color = summaryColor,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(4) { index ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (index <= step) primary
                                else MiuixTheme.colorScheme.surfaceContainerHigh
                            )
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                when (step) {
                    0 -> StepTrigger(
                        triggerSource = triggerSource,
                        onSelect = { source ->
                            triggerSource = source
                            AppPrefs.setTriggerSource(ctx, source)
                        }
                    )
                    1 -> StepAction(
                        actionMode = actionMode,
                        deepLink = deepLink,
                        appliedDeepLink = appliedDeepLink,
                        targetPkg = targetPkg,
                        appliedTargetPkg = appliedTargetPkg,
                        linkResolvable = linkResolvable,
                        targetInstalled = targetInstalled,
                        onAction = { mode ->
                            actionMode = mode
                            AppPrefs.setActionMode(ctx, mode)
                        },
                        onDeepLink = { deepLink = it },
                        onApplyDeepLink = { applyDeepLink() },
                        onTargetPkg = { targetPkg = it },
                        onApplyTargetPkg = { applyTargetPkg() }
                    )
                    2 -> StepPermissions(
                        serviceEnabled = serviceEnabled,
                        accessNeeded = accessNeeded,
                        dndNeeded = dndNeeded,
                        dndItem = dndItem,
                        popupItem = popupItem,
                        batteryItem = batteryItem,
                        onAccessibility = { openAccessibility(ctx) },
                        onDnd = { openDndSettings(ctx) },
                        onPopup = { openAppDetails(ctx) },
                        onBattery = { requestBattery(ctx) },
                        onStartup = { openAppDetails(ctx) },
                        onLikeJzDetails = { openPackageDetails(ctx, ActionLauncher.LIKEJZ_PACKAGE) }
                    )
                    else -> StepFinish(
                        triggerSource = triggerSource,
                        actionLabel = if (actionMode == AppPrefs.ACTION_LINK) "快捷指令" else "分享截图",
                        launchTrigger = launchTrigger,
                        shotBlocked = shotBlocked,
                        linkResolvable = linkResolvable,
                        targetInstalled = targetInstalled,
                        actionMode = actionMode,
                        onToggleLaunch = { checked ->
                            if (checked) {
                                launchTrigger = true
                                AppPrefs.setLaunchTriggerEnabled(ctx, true)
                                if (triggerSource != AppPrefs.SOURCE_SHORTCUT) {
                                    triggerSource = AppPrefs.SOURCE_SHORTCUT
                                    AppPrefs.setTriggerSource(ctx, triggerSource)
                                }
                                ShortcutPublisher.update(ctx)
                                Toast.makeText(
                                    ctx,
                                    "已开启：启动应用即触发；回设置请长按图标 →「设置」",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                launchTrigger = false
                                AppPrefs.setLaunchTriggerEnabled(ctx, false)
                            }
                        }
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            // 底部按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (step > 0) {
                    ObPillButton(
                        text = "上一步",
                        primary = false,
                        onClick = { step -= 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
                ObPillButton(
                    text = if (step < 3) "下一步" else "完成并开始使用",
                    primary = true,
                    onClick = {
                        if (step < 3) step += 1 else finish()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ObPillButton(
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

// ── 第 1 步：触发方式 ────────────────────────────────────────

@Composable
private fun StepTrigger(triggerSource: String, onSelect: (String) -> Unit) {
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("先选一种触发方式", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "看手机系统里，背部轻敲 / AI 键能设置成什么。之后可在「触发」页随时修改。",
                fontSize = 13.sp,
                color = summaryColor,
                lineHeight = 19.sp
            )
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                OnboardOption(
                    selected = triggerSource == AppPrefs.SOURCE_SHORTCUT,
                    title = "方式二 · 快捷方式 / 打开应用",
                    tag = "推荐",
                    desc = "把背部轻敲或 AI 键设为「打开应用」并选择「记账增强」，或在按键上绑定本应用的快捷方式。适合 vivo（OriginOS）等可直接打开自定义应用的机型，以及支持绑定应用 / 快捷方式的 AI 键。",
                    onClick = { onSelect(AppPrefs.SOURCE_SHORTCUT) }
                )
                Spacer(Modifier.height(10.dp))
                OnboardOption(
                    selected = triggerSource == AppPrefs.SOURCE_SILENT,
                    title = "方式一 · 静音触发",
                    tag = null,
                    desc = "把背部轻敲或按键设为「静音」，铃声变成静音（或振动）时触发，随后自动还原铃声。适合只能把按键设为静音的小米 HyperOS、OPPO / 一加等机型。",
                    onClick = { onSelect(AppPrefs.SOURCE_SILENT) }
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "提示：小米 / Redmi 的背部轻敲没有「打开应用」，请选方式一；vivo 等能选「打开应用」或快捷方式的机型选方式二。",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = summaryColor
                )
            }
        }
    }
}

@Composable
private fun OnboardOption(
    selected: Boolean,
    title: String,
    tag: String?,
    desc: String,
    onClick: () -> Unit
) {
    val primary = MiuixTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) primary.copy(alpha = 0.08f)
                else MiuixTheme.colorScheme.surfaceContainerHigh
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) primary else MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
                .border(
                    width = 2.dp,
                    color = if (selected) primary else MiuixTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(primary, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (tag != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tag,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primary,
                        modifier = Modifier
                            .background(primary.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

// ── 第 2 步：执行动作 ────────────────────────────────────────

@Composable
private fun StepAction(
    actionMode: String,
    deepLink: String,
    appliedDeepLink: String,
    targetPkg: String,
    appliedTargetPkg: String,
    linkResolvable: Boolean,
    targetInstalled: Boolean?,
    onAction: (String) -> Unit,
    onDeepLink: (String) -> Unit,
    onApplyDeepLink: () -> Unit,
    onTargetPkg: (String) -> Unit,
    onApplyTargetPkg: () -> Unit
) {
    val ctx = LocalContext.current
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("触发后做什么？", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "记账增强支持两种动作，选好后可在「触发」页随时修改参数。",
                fontSize = 13.sp,
                color = summaryColor,
                lineHeight = 19.sp
            )
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                OnboardOption(
                    selected = actionMode == AppPrefs.ACTION_LINK,
                    title = "快捷指令",
                    tag = "推荐",
                    desc = "由系统直接打开对应的记账软件自动记账页（默认 Like记账，likejz://ai-scan），只做跳转、不截屏。不需要记账增强的无障碍，也不需要 Shizuku / MonetSU。",
                    onClick = { onAction(AppPrefs.ACTION_LINK) }
                )
                Spacer(Modifier.height(10.dp))
                OnboardOption(
                    selected = actionMode == AppPrefs.ACTION_SHOT,
                    title = "分享截图",
                    tag = null,
                    desc = "截取当前屏幕并分享给支持的记账软件（默认 Like记账），由它识别账单内容。需要开启无障碍服务，支付 / 密码页面有系统保护无法截取。",
                    onClick = { onAction(AppPrefs.ACTION_SHOT) }
                )
            }
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                if (actionMode == AppPrefs.ACTION_LINK) {
                    Text("快捷指令地址", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OnboardInput(
                            value = deepLink,
                            onValueChange = onDeepLink,
                            placeholder = AppPrefs.DEFAULT_DEEPLINK,
                            modifier = Modifier.weight(1f)
                        )
                        ObSmallButton(text = "确定", onClick = onApplyDeepLink)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "改完点「确定」才会生效；默认 likejz://ai-scan 只交给 Like记账，换其他记账软件时改成它提供的地址。",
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
                                onDeepLink(AppPrefs.DEFAULT_DEEPLINK)
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val dirty = deepLink.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK } != appliedDeepLink
                    Text(
                        text = "当前生效：" + ActionLauncher.describeLink(ctx, appliedDeepLink) +
                                if (dirty) "（输入框有未保存修改，点「确定」生效）" else "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 18.sp,
                        color = if (linkResolvable) primary else ObErr
                    )
                    Spacer(Modifier.height(8.dp))
                    InlineCheck(
                        ok = linkResolvable,
                        okText = "检测到记账软件可以处理该快捷指令",
                        badText = "未找到能处理该快捷指令的应用，请确认已安装支持的记账软件（默认 Like记账）"
                    )
                } else {
                    Text("目标记账 App 包名", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OnboardInput(
                            value = targetPkg,
                            onValueChange = onTargetPkg,
                            placeholder = AppPrefs.DEFAULT_TARGET_PACKAGE,
                            modifier = Modifier.weight(1f)
                        )
                        ObSmallButton(text = "确定", onClick = onApplyTargetPkg)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "改完点「确定」才会生效；默认 com.zyydxs.likejz 对应 Like记账，留空则每次弹出系统分享面板。",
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
                                onTargetPkg(AppPrefs.DEFAULT_TARGET_PACKAGE)
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val dirty = targetPkg.trim() != appliedTargetPkg
                    Text(
                        text = "当前生效：" + (
                                if (appliedTargetPkg.isBlank()) "系统分享面板"
                                else appliedTargetPkg + (ActionLauncher.appLabel(ctx, appliedTargetPkg)?.let { "（$it）" } ?: "（未安装）")
                                ) + if (dirty) "（输入框有未保存修改，点「确定」生效）" else "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 18.sp,
                        color = if (targetInstalled == false) ObErr else primary
                    )
                    Spacer(Modifier.height(8.dp))
                    InlineCheck(
                        ok = appliedTargetPkg.isBlank() || targetInstalled == true,
                        okText = if (appliedTargetPkg.isBlank()) "未填写包名：触发时弹出系统分享面板" else "检测到目标记账软件已安装",
                        badText = "未检测到 $appliedTargetPkg，请确认已安装该记账软件"
                    )
                }
            }
        }
    }
}

@Composable
private fun ObSmallButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.primary)
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

// ── 第 3 步：权限检查 ────────────────────────────────────────

@Composable
private fun StepPermissions(
    serviceEnabled: Boolean,
    accessNeeded: Boolean,
    dndNeeded: Boolean,
    dndItem: PermissionChecks.Item,
    popupItem: PermissionChecks.Item,
    batteryItem: PermissionChecks.Item,
    onAccessibility: () -> Unit,
    onDnd: () -> Unit,
    onPopup: () -> Unit,
    onBattery: () -> Unit,
    onStartup: () -> Unit,
    onLikeJzDetails: () -> Unit
) {
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("把需要的权限开好", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "所有权限都集中在这一步，点任意一行进入对应设置，返回后状态会自动更新。当前方案不需要的权限可以稍后再管。",
                fontSize = 13.sp,
                color = summaryColor,
                lineHeight = 19.sp
            )
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                ObPermRow(
                    label = "无障碍服务",
                    desc = if (accessNeeded) "当前方案需要：静音触发 / 截屏分享必需" else "当前方案不需要：快捷指令由系统直接跳转，不依赖它",
                    text = if (serviceEnabled) "已开启" else if (accessNeeded) "未开启" else "未开启（可选）",
                    color = if (serviceEnabled) ObOk else if (accessNeeded) ObErr else ObGray,
                    onClick = onAccessibility
                )
                ObPermRow(
                    label = "勿扰权限",
                    desc = if (dndNeeded) "静音触发后还原铃声需要" else "当前方案不需要",
                    text = dndItem.text,
                    color = if (dndItem.level == PermissionChecks.Level.OK) ObOk else if (dndNeeded) ObErr else ObGray,
                    onClick = onDnd
                )
                ObPermRow(
                    label = "后台弹出界面",
                    desc = "后台拉起记账软件需要，小米 / Redmi 必须允许",
                    text = popupItem.text,
                    color = levelColor(popupItem.level, true),
                    onClick = onPopup
                )
                ObPermRow(
                    label = "电池优化",
                    desc = "建议设为无限制，避免后台被系统冻结",
                    text = batteryItem.text,
                    color = levelColor(batteryItem.level, false),
                    onClick = onBattery
                )
                ObPermRow(
                    label = "自启动",
                    desc = "建议允许，重启手机后自动恢复服务",
                    text = "需手动确认",
                    color = ObWarn,
                    onClick = onStartup
                )
            }
        }

        Card {
            Column(Modifier.padding(16.dp)) {
                Text("没有 Shizuku / MonetSU 也能防杀后台", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "快捷指令由系统直接把链接交给记账 App，跳转不依赖记账增强的无障碍，也不需要 Shizuku / MonetSU。但 Like记账 自己的「自动记账」无障碍必须保持运行，否则不会弹出识屏框。系统清理后台时按下面设置：",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = summaryColor
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "1. Like记账 和 记账增强 的电池 / 耗电管理都设为「允许后台高耗电」或「无限制」\n" +
                            "2. 允许 Like记账 的 自启动、关联启动、后台弹出界面、悬浮窗\n" +
                            "3. 在最近任务里下拉，锁定 Like记账 和 记账增强 的卡片\n" +
                            "4. 无障碍被关掉后，到 系统设置 → 无障碍 重新打开 Like记账 的「自动记账」\n" +
                            "5. 关闭省电 / 睡眠模式后再试",
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = summaryColor
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "打开 Like记账 应用信息 ›",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = primary,
                    modifier = Modifier.clickable { onLikeJzDetails() }
                )
            }
        }

        Text(
            "Android 13+ 若无障碍开关是灰色的：到 应用信息 → 右上角 ⋮ → 允许受限设置。\n权限可以稍后再调，但首次引导必须走完 4 步，下一步会完成「打开应用跳转」设置。",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = summaryColor
        )
    }
}

private fun levelColor(level: PermissionChecks.Level, badIsFatal: Boolean): Color = when (level) {
    PermissionChecks.Level.OK -> ObOk
    PermissionChecks.Level.WARN -> ObWarn
    PermissionChecks.Level.BAD -> if (badIsFatal) ObErr else ObWarn
    PermissionChecks.Level.NA -> ObGray
}

@Composable
private fun ObPermRow(
    label: String,
    desc: String,
    text: String,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = color
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = "›",
            fontSize = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

// ── 第 4 步：打开应用跳转 / 完成 ─────────────────────────────

@Composable
private fun StepFinish(
    triggerSource: String,
    actionLabel: String,
    launchTrigger: Boolean,
    shotBlocked: Boolean,
    linkResolvable: Boolean,
    targetInstalled: Boolean?,
    actionMode: String,
    onToggleLaunch: (Boolean) -> Unit
) {
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val onSurface = MiuixTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("最后一步", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "设置好了，确认一下关键开关就可以开始使用。",
                fontSize = 13.sp,
                color = summaryColor,
                lineHeight = 19.sp
            )
        }

        if (actionMode == AppPrefs.ACTION_LINK) {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = "快捷指令不需要无障碍",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "快捷指令由系统把链接直接交给 Like记账，跳转过程不经过记账增强的无障碍服务，也不需要 Shizuku / MonetSU；即使无障碍没开或被系统关闭，也能正常跳转。无障碍只在「分享截图」模式和诊断日志确认 Like记账 是否弹出识屏窗口时用到。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = summaryColor
                    )
                }
            }
        }

        if (triggerSource == AppPrefs.SOURCE_SHORTCUT) {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = "打开应用跳转",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "在系统设置里把背部轻敲 / AI 键设为「打开应用」并选择「记账增强」。开启下面开关后，启动应用会直接执行「$actionLabel」并退出。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = summaryColor
                    )
                    Spacer(Modifier.height(4.dp))
                    SuperSwitch(
                        title = "打开应用即触发",
                        summary = if (launchTrigger) {
                            "已开启：启动应用直接执行动作并退出"
                        } else {
                            "关闭时：启动应用会进入设置页，不会触发"
                        },
                        checked = launchTrigger,
                        onCheckedChange = onToggleLaunch,
                        insideMargin = DpSize(0.dp, 12.dp)
                    )

                    if (shotBlocked) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "注意：当前动作是「分享截图」，但无障碍服务还没开启，触发会失败；可以回到上一步开启，或仍先用快捷指令动作。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = ObErr
                        )
                    }
                    if (actionMode == AppPrefs.ACTION_LINK && !linkResolvable) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "注意：未找到能处理该快捷指令的应用，请确认已安装支持的记账软件（默认 Like记账）。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = ObErr
                        )
                    }
                    if (actionMode == AppPrefs.ACTION_SHOT && targetInstalled == false) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "注意：未检测到目标记账软件，请确认已安装（默认 Like记账）。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = ObErr
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MiuixTheme.colorScheme.surfaceContainerHigh,
                                RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "开启后怎么回到设置页",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "1. 长按桌面上的「记账增强」图标 → 选「设置」",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 21.sp,
                            color = onSurface
                        )
                        Text(
                            text = "2. 或 系统设置 → 无障碍 → 记账增强 → 设置",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 21.sp,
                            color = onSurface
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "提示：也可以先完成引导，在系统里试一次「打开应用」；需要时再回到「触发」页开启这个开关。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = summaryColor
                    )
                }
            }
        } else {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = "确认按键设置",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "在系统设置里把背部轻敲 / AI 键设为「静音」或「切换响铃、振动和静音」。轻敲后铃声变成静音即触发，随后自动还原铃声。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = summaryColor
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "小米 / Redmi：设置 → 更多设置 → 快捷手势 → 背部轻敲 → 轻敲两下 → 静音",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = onSurface,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "OPPO / 一加：设置 → 快捷键 → 声音与振动",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = onSurface,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "本方式始终需要无障碍服务与勿扰权限；轻敲会切换铃声模式并在触发后自动还原，长期静音/振动下也能轻敲触发。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = summaryColor
                    )
                }
            }
        }

        // 摘要
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("设置摘要", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                SummaryRow(
                    "触发方式",
                    if (triggerSource == AppPrefs.SOURCE_SHORTCUT) "快捷方式 / 打开应用" else "静音触发"
                )
                SummaryRow("执行动作", actionLabel)
                SummaryRow(
                    "打开应用即触发",
                    if (triggerSource == AppPrefs.SOURCE_SHORTCUT) {
                        if (launchTrigger) "已开启" else "未开启"
                    } else "不适用"
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "完成后可在「权限 / 触发 / 保活 / 关于」四个页面继续调整。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = summaryColor
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(120.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface
        )
    }
}

// ── 通用小部件与系统跳转 ────────────────────────────────────

@Composable
private fun InlineCheck(ok: Boolean, okText: String, badText: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .background(if (ok) ObOk else ObErr, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (ok) okText else badText,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = if (ok) ObOk else ObErr
        )
    }
}

@Composable
private fun OnboardInput(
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

private fun openAccessibility(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
    }
}

private fun openDndSettings(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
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

private fun requestBattery(ctx: Context) {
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
