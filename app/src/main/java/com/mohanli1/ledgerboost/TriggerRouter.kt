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
    private const val DEDUPE_MS = 4000L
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

        // 快捷指令：如果是 Activity 触发（快捷方式 / 打开应用 / 测试按钮），
        // 就在当前 Activity 仍处于前台时直接 startActivity。部分厂商（vivo / OPPO）会静默拦截
        // 后台服务拉起其他应用，交给服务执行会表现为「日志说已发出请求，但什么都没打开」。
        if (context is android.app.Activity) {
            val link = AppPrefs.getDeepLink(context).trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
            val expected = ActionLauncher.handlerPackage(context, link)

            // Like记账 的 likejz://ai-scan 只是跳板：真正识屏靠它自己的「自动记账」无障碍服务弹悬浮窗。
            // 没开时它只会闪退并弹一个容易被系统吞掉的 Toast，用户看到的就是「没反应」，
            // 所以这里直接把 Like记账 打开并提示去开启。
            if (expected == ActionLauncher.LIKEJZ_PACKAGE &&
                !ActionLauncher.isAccessibilityServiceEnabled(context, ActionLauncher.LIKEJZ_PACKAGE)
            ) {
                EventLog.add("$sourceLabel 触发（快捷指令）")
                EventLog.add("Like记账 的「Like记账 · 自动记账」无障碍未开启，AI 一键识屏不会生效；已打开 Like记账")
                Toast.makeText(
                    context.applicationContext,
                    "请先在 Like记账 开启「自动记账」无障碍并配置 AI 模型",
                    Toast.LENGTH_LONG
                ).show()
                ActionLauncher.openMainApp(context.applicationContext, ActionLauncher.LIKEJZ_PACKAGE)
                return true
            }

            EventLog.add(
                "跳转方式：Activity 直接 startActivity（不依赖记账增强无障碍）；目标=${expected ?: "未解析"}"
            )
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
            EventLog.add("$sourceLabel 触发（快捷指令）")
            EventLog.add(
                "已发出启动请求: $link" +
                        if (expected != null) " → $expected" else "（未解析到目标应用）"
            )
            LedgerAccessibilityService.verifyExternalLaunch(link, expected)
            return true
        }

        // 快捷指令：Activity 触发时已经在上面直接拉起；这里只处理没有 Activity 的入口。
        // 服务在跑就交给服务统一记录；服务没开也能直接跳转，不需要无障碍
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
