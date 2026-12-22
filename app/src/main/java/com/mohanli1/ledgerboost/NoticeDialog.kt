package com.mohanli1.ledgerboost

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 首次打开时的必读弹窗：倒数 5 秒后才能点确认，
 * 点遮罩、按返回键都不会关闭，必须点确认。
 */
@Composable
fun FirstRunNoticeDialog(onConfirm: () -> Unit) {
    var left by remember { mutableStateOf(5) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1000)
            left -= 1
        }
    }
    val primary = MiuixTheme.colorScheme.primary
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val surface = MiuixTheme.colorScheme.surface
    val cardBg = MiuixTheme.colorScheme.surfaceContainerHigh

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(surface)
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "使用前必读",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "仅适配部分手机",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))

                // 适配范围提醒
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFF9F0A).copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "仅适配部分支持「背部轻敲」或「AI 键」功能的手机，其他机型可能无法触发。",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 21.sp,
                        color = Color(0xFFB25E00)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "目前主要覆盖小米 / Redmi、OPPO / 一加（静音触发），以及 vivo 等可直接把按键设为「打开应用」或快捷方式的机型。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Color(0xFF8A4A00)
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "功能介绍",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))

                NoticeFeature(
                    title = "方式一 · 静音触发",
                    body = "把背部轻敲 / 按键设为「静音」，铃声变静音时触发并自动还原。"
                )
                NoticeFeature(
                    title = "方式二 · 快捷方式 / 打开应用",
                    body = "把按键设为「打开应用」或绑定本应用快捷方式，启动即执行，可开启「打开应用即触发」。"
                )
                NoticeFeature(
                    title = "快捷指令动作",
                    body = "直接打开支持的记账软件自动记账页（默认 Like记账，likejz://ai-scan），不截屏、不需无障碍。"
                )
                NoticeFeature(
                    title = "分享截图动作",
                    body = "截取当前屏幕并分享给记账 App，由它识别账单内容。"
                )
                NoticeFeature(
                    title = "其他能力",
                    body = "首次启动四步引导、权限集中检查、Shizuku / Root 可选保活、隐藏多任务卡片、诊断日志与检查更新。"
                )
            }

            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (left == 0) primary else primary.copy(alpha = 0.35f)
                    )
                    .clickable(enabled = left == 0) { onConfirm() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (left == 0) "确认" else "请先阅读（${left}s）",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun NoticeFeature(title: String, body: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface
            )
            Text(
                text = body,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}
