package com.mohanli1.ledgerboost

import android.content.Context
import android.os.SystemClock
import android.widget.Toast

/**
 * 触发入口的统一分发：
 *  - TriggerActivity（桌面快捷方式 / 长按图标快捷方式 / 应用内「测试一次」）
 *  - MainActivity（「打开应用即触发」开启时）
 *  - 无障碍静音触发（由 LedgerAccessibilityService 直接调用同一套动作逻辑）
 *
 * 只按当前保存的设置执行：
 *  动作=快捷指令 → 打开保存的指令；动作=分享截图 → 按保存的包名发送截图。
 * 不做任何额外推断、改道或兜底。
 */
object TriggerRouter {

    /** 同一入口在极短时间内被系统重复派发时只执行一次（AI 键 / 系统启动钩子常见） */
    private const val DEDUPE_MS = 4000L
    @Volatile private var lastExecuteAt = 0L

    fun execute(
        context: Context,
        override: String?,
        openSettingsOnFailure: Boolean,
        sourceLabel: String = "快捷方式"
    ): Boolean {
        EventLog.init(context.applicationContext)

        // 去重：4 秒内重复拉起视为同一次触发（系统/AI 键重复派发）
        val now = SystemClock.elapsedRealtime()
        if (now - lastExecuteAt < DEDUPE_MS) {
            EventLog.add("重复触发已忽略（距上次 ${now - lastExecuteAt}ms，来源：$sourceLabel）")
            return true
        }
        lastExecuteAt = now
        EventLog.add(AppPrefs.settingsLine(context))
        EventLog.add(ActionLauncher.directionLine(context))

        val action = when (override) {
            TriggerActivity.ACTION_SHOT -> AppPrefs.ACTION_SHOT
            TriggerActivity.ACTION_LINK -> AppPrefs.ACTION_LINK
            else -> AppPrefs.getActionMode(context)
        }

        if (action == AppPrefs.ACTION_SHOT) {
            if (LedgerAccessibilityService.isRunning &&
                LedgerAccessibilityService.triggerFromShortcut(
                    context.applicationContext, AppPrefs.ACTION_SHOT, sourceLabel
                )
            ) {
                return true
            }
            EventLog.add("触发截屏失败：无障碍服务未开启")
            Toast.makeText(
                context.applicationContext,
                "请先开启记账增强的无障碍服务",
                Toast.LENGTH_LONG
            ).show()
            if (openSettingsOnFailure) {
                try {
                    context.startActivity(MainActivity.settingsIntent(context.applicationContext))
                } catch (_: Exception) {
                }
            }
            return false
        }

        // 快捷指令：无论从哪里触发，都只打开保存的指令本身。
        // Activity 入口优先用当前 Activity 上下文发起，避免厂商拦截后台启动。
        val link = AppPrefs.getDeepLink(context).trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val launchContext = if (context is android.app.Activity) context else context.applicationContext
        EventLog.add("$sourceLabel 触发（快捷指令）")
        EventLog.add(ActionLauncher.intentLine(context, link))
        val err = ActionLauncher.openLink(launchContext, link)
        if (err != null) {
            EventLog.add("快捷指令跳转失败：$err")
            Toast.makeText(
                context.applicationContext,
                "快捷指令跳转失败：$err",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        val resolved = ActionLauncher.handlerPackage(context, link)
        EventLog.add("已发出启动请求: $link" + if (resolved != null) " → $resolved" else "")
        return true
    }
}
