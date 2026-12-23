package com.mohanli1.ledgerboost

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build

/**
 * 发布动态快捷方式（长按应用图标可见），供 AI 键 / 系统快捷方式绑定：
 *   立即记账（按当前设置）、截图记账、快捷指令记账、设置
 */
object ShortcutPublisher {

    private const val ID_TRIGGER = "lb_trigger"
    private const val ID_SHOT = "lb_shot"
    private const val ID_LINK = "lb_link"
    private const val ID_SETTINGS = "lb_settings"

    fun update(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        try {
            val sm = context.getSystemService(ShortcutManager::class.java) ?: return
            val triggerIcon = Icon.createWithResource(context, R.drawable.ic_shortcut)
            val settingsIcon = Icon.createWithResource(context, R.drawable.ic_shortcut_settings)
            val list = listOf(
                build(
                    context, triggerIcon, ID_TRIGGER, "立即记账",
                    "按当前设置立即触发一次", TriggerActivity.intent(context, TriggerActivity.ACTION_AUTO), 1
                ),
                build(
                    context, triggerIcon, ID_SHOT, "截图记账",
                    "截屏并分享给记账应用", TriggerActivity.intent(context, TriggerActivity.ACTION_SHOT), 2
                ),
                build(
                    context, triggerIcon, ID_LINK, "快捷指令记账",
                    "打开记账 App 的记一笔页面", TriggerActivity.intent(context, TriggerActivity.ACTION_LINK), 3
                ),
                build(
                    context, settingsIcon, ID_SETTINGS, "设置",
                    "打开记账增强设置页", MainActivity.settingsIntent(context), 4
                )
            )
            sm.setDynamicShortcuts(list)
            // 同步刷新已固定到桌面的快捷方式，避免桌面上残留旧版本入口的额外参数或动作
            try {
                sm.updateShortcuts(list)
            } catch (_: Throwable) {
            }
        } catch (_: Throwable) {
        }
    }

    private fun build(
        context: Context,
        icon: Icon,
        id: String,
        short: String,
        long: String,
        intent: android.content.Intent,
        rank: Int
    ): ShortcutInfo {
        return ShortcutInfo.Builder(context, id)
            .setShortLabel(short)
            .setLongLabel(long)
            .setIcon(icon)
            .setIntent(intent)
            .setRank(rank)
            .build()
    }
}
