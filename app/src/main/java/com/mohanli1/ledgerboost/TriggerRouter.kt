package com.mohanli1.ledgerboost

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast

/**
 * 触发入口的统一分发：
 *  - TriggerActivity（长按图标快捷方式 / 系统快捷方式）
 *  - MainActivity（「打开应用即触发」开启时，AI 键绑定「打开记账增强」直接启动）
 */
object TriggerRouter {

    /** 同一入口在极短时间内被系统重复派发时只执行一次（AI 键 / 系统启动钩子常见） */
    private const val DEDUPE_MS = 2000L
    @Volatile private var lastExecuteAt = 0L

    /**
     * 按当前设置（或强制动作）执行一次触发。
     * @param openSettingsOnFailure 截屏模式且无障碍未开启时，是否自动打开设置页
     * @return true 表示动作已执行/已交给后台服务，调用方可以关闭界面
     */
    fun execute(
        context: Context,
        override: String?,
        openSettingsOnFailure: Boolean,
        sourceLabel: String = "快捷方式"
    ): Boolean {
        EventLog.init(context.applicationContext)

        // 去重：2 秒内重复拉起视为同一次触发（系统/AI 键重复派发）
        val now = SystemClock.elapsedRealtime()
        if (now - lastExecuteAt < DEDUPE_MS) {
            return true
        }
        lastExecuteAt = now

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

        // 快捷指令：如果是 Activity 触发（快捷方式 / 打开应用 / 测试按钮），
        // 就在当前 Activity 仍处于前台时直接 startActivity。部分厂商（vivo / OPPO）会静默拦截
        // 后台服务拉起其他应用，交给服务执行会表现为「日志说已发出请求，但什么都没打开」。
        if (context is android.app.Activity) {
            val link = AppPrefs.getDeepLink(context).trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
            val err = ActionLauncher.openLink(context.applicationContext, link)
            if (err != null) {
                EventLog.add("$sourceLabel 触发（快捷指令）失败：$err")
                Toast.makeText(
                    context.applicationContext,
                    "快捷指令跳转失败：$err",
                    Toast.LENGTH_LONG
                ).show()
                return false
            }
            val expected = ActionLauncher.handlerPackage(context, link)
            EventLog.add("$sourceLabel 触发（快捷指令）")
            EventLog.add(
                "已发出启动请求: $link" +
                        if (expected != null) " → $expected" else "（未解析到目标应用）"
            )
            LedgerAccessibilityService.verifyExternalLaunch(link, expected)
            return true
        }

        // 快捷指令：由后台服务触发；服务在跑就交给服务统一记录；服务没开也能直接跳转，不需要无障碍
        if (LedgerAccessibilityService.isRunning &&
            LedgerAccessibilityService.triggerFromShortcut(
                context.applicationContext, AppPrefs.ACTION_LINK, sourceLabel
            )
        ) {
            return true
        }

        val link = AppPrefs.getDeepLink(context).trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        EventLog.add("$sourceLabel 触发（快捷指令，无需无障碍）")
        val err = ActionLauncher.openLink(context.applicationContext, link)
        if (err != null) {
            EventLog.add("快捷指令跳转失败：$err")
            Toast.makeText(
                context.applicationContext,
                "快捷指令跳转失败：$err",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        EventLog.add("已发出启动请求: $link")
        return true
    }
}
