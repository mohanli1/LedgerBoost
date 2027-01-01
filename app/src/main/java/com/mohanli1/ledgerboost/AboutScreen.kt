package com.mohanli1.ledgerboost

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.HorizontalDivider

private val AboutOk = Color(0xFF34C759)
private val AboutErr = Color(0xFFFF3B30)

@Composable
fun AboutTab(
    events: List<String>,
    onRefreshLogs: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    val version = remember { UpdateChecker.currentVersion(ctx) }

    var updateBusy by remember { mutableStateOf(false) }
    var updateText by remember { mutableStateOf("") }
    var updateColor by remember { mutableStateOf(summaryColor) }
    var foundUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    fun openUrl(url: String) {
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(ctx, "没有可处理该链接的应用", Toast.LENGTH_SHORT).show()
        }
    }

    fun checkUpdate() {
        if (updateBusy) return
        scope.launch {
            updateBusy = true
            updateText = "正在检查更新…"
            updateColor = summaryColor
            foundUpdate = null
            val result = withContext(Dispatchers.IO) { UpdateChecker.check(ctx) }
            updateBusy = false
            when (result) {
                is UpdateResult.Newer -> {
                    foundUpdate = result.info
                    showUpdateDialog = true
                    updateText = "发现新版本 v${result.info.version}（当前 v$version · ${result.info.source}）"
                    updateColor = primary
                }
                UpdateResult.Latest -> {
                    updateText = "已是最新版本（v$version）"
                    updateColor = AboutOk
                }
                is UpdateResult.Failed -> {
                    updateText = "检查失败：${result.reason}"
                    updateColor = AboutErr
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // 应用信息
        Card {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFE3F6F1)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "记账增强 LedgerBoost",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "v$version · MIT License",
                            fontSize = 12.sp,
                            color = summaryColor
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "把背部轻敲 / AI 键变成记账入口：静音触发或快捷方式触发，可执行支持的记账软件（默认 Like记账）快捷指令或截屏分享。核心功能纯本地运行，配置与日志只保存在本机；仅检查更新 / 下载安装包时联网。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = summaryColor
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AboutPillButton(
                        text = "项目主页",
                        primary = false,
                        onClick = { openUrl(AboutInfo.REPO_URL) },
                        modifier = Modifier.weight(1f)
                    )
                    AboutPillButton(
                        text = if (updateBusy) "检查中…" else "检查更新",
                        primary = true,
                        onClick = { checkUpdate() },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (updateText.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = updateText,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = updateColor,
                            modifier = Modifier.weight(1f)
                        )
                        val info = foundUpdate
                        if (info != null) {
                            Text(
                                text = "查看更新 ›",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = primary,
                                modifier = Modifier
                                    .clickable { showUpdateDialog = true }
                                    .padding(start = 8.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "检查更新只访问 Gitee / GitHub Releases 获取版本号与更新说明，下载安装包时也仅访问对应 Release，不上传任何本机数据。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = summaryColor
                )
            }
        }

        // 开源信息与致谢
        Card {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "开源与致谢",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "本应用以 MIT 协议开源，欢迎提交 Issue 与 PR。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = summaryColor
                )
                Spacer(Modifier.height(8.dp))
                LinkRow(
                    label = "开源仓库",
                    value = AboutInfo.REPO_LABEL,
                    onClick = { openUrl(AboutInfo.REPO_URL) }
                )
                LinkRow(
                    label = "国内镜像",
                    value = AboutInfo.GITEE_LABEL,
                    onClick = { openUrl(AboutInfo.GITEE_URL) }
                )
                LinkRow(
                    label = "开源协议",
                    value = "MIT License",
                    onClick = { openUrl(AboutInfo.LICENSE_URL) }
                )
                LinkRow(
                    label = "问题反馈",
                    value = "GitHub / Gitee Issues",
                    onClick = { openUrl("${AboutInfo.REPO_URL}/issues") }
                )
                LinkRow(
                    label = "邮箱反馈",
                    value = AboutInfo.FEEDBACK_EMAIL,
                    onClick = { openUrl("mailto:${AboutInfo.FEEDBACK_EMAIL}") }
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.outline)
                Spacer(Modifier.height(10.dp))

                Text(
                    text = "特别致谢",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                CreditRow(
                    title = "静音项目致敬",
                    body = "XiaoMiBackTapHTTP · JiXiangKing80（MIT）\n「背部轻敲绑定静音 → 无障碍监听铃声」的原始思路",
                    onClick = { openUrl("https://github.com/JiXiangKing80/XiaoMiBackTapHTTP") }
                )
                CreditRow(
                    title = "快捷手势+ QuickGesturePlus",
                    body = "mohanli1（MIT）\n本应用沿用其触发链路、保活与日志等实现",
                    onClick = { openUrl("https://github.com/mohanli1/QuickGesturePlus") }
                )
                CreditRow(
                    title = "Miuix for Android",
                    body = "HyperOS 风格的 Jetpack Compose 界面组件库",
                    onClick = { openUrl("https://github.com/miuix-kotlin-multiplatform/miuix") }
                )
                CreditRow(
                    title = "Shizuku / MonetSU",
                    body = "RikkaApps / monetcarlos2026（Apache-2.0）\n可选的后台保活授权框架，同时兼容 MonetSU",
                    onClick = { openUrl("https://github.com/RikkaApps/Shizuku") }
                )
                CreditRow(
                    title = "Like记账",
                    body = "默认适配的记账 App，感谢其开放 likejz://ai-scan 自动记账快捷指令",
                    onClick = null
                )
            }
        }

        // 诊断日志
        Card {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "诊断日志",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "复制",
                        fontSize = 13.sp,
                        color = primary,
                        modifier = Modifier.clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(
                                ClipData.newPlainText(
                                    "LedgerBoost log",
                                    events.joinToString("\n")
                                )
                            )
                            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
                        }
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = "清空",
                        fontSize = 13.sp,
                        color = primary,
                        modifier = Modifier.clickable {
                            EventLog.clear()
                            onRefreshLogs()
                            Toast.makeText(ctx, "已清空", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "最近 80 条记录（含毫秒时间戳），完整日志可点「复制」；仅保存在本机，自动清理 7 天前的日志。",
                    fontSize = 11.sp,
                    color = summaryColor,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MiuixTheme.colorScheme.outline
                )
                Spacer(Modifier.height(8.dp))

                val shown = events.takeLast(80).reversed()
                if (shown.isEmpty()) {
                    Text(
                        text = "暂无日志。触发一次轻敲 / 快捷方式，或点「测试一次」后会出现记录。",
                        fontSize = 12.sp,
                        color = summaryColor
                    )
                } else {
                    shown.forEach { line ->
                        Text(
                            text = line,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 17.sp,
                            color = summaryColor
                        )
                    }
                }
            }
        }
    }

    val pending = foundUpdate
    if (showUpdateDialog && pending != null) {
        UpdateDialog(
            info = pending,
            currentVersion = version,
            onDismiss = { showUpdateDialog = false }
        )
    }
}

@Composable
private fun AboutPillButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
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
            fontSize = 14.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) Color.White else MiuixTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LinkRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(84.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "›",
            fontSize = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun CreditRow(title: String, body: String, onClick: (() -> Unit)?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (onClick != null) {
                Text(
                    text = "›",
                    fontSize = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = body,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}
