package com.mohanli1.ledgerboost

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class MainActivity : ComponentActivity() {

    companion object {
        /** 带这个 extra 启动时，强制进入设置页，不执行「打开应用即触发」 */
        const val EXTRA_OPEN_SETTINGS = "open_settings"

        fun settingsIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(EXTRA_OPEN_SETTINGS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EventLog.init(applicationContext)
        Recents.apply(this)
        if (AppPrefs.isNotifyKeepAliveEnabled(applicationContext)) {
            KeepAliveService.start(applicationContext)
        }

        // 「打开应用即触发」：AI 键只能绑定「打开应用」时，启动本应用就直接执行动作并退出。
        // 从最近任务回来、或从长按图标的「设置」入口进入时不触发。
        val openSettings = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true
        val fromHistory = ((intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        // 防呆：只有从桌面图标 / 按键「打开应用」带 LAUNCHER 类别进来才触发。
        // 从无障碍设置里的「设置」按钮、应用详情等入口进来时 category 不带 LAUNCHER，
        // 始终显示设置页，避免开启后无法回到设置。
        val fromLauncher = intent?.action == Intent.ACTION_MAIN &&
                (intent.categories?.contains(Intent.CATEGORY_LAUNCHER) == true)
        val shouldTrigger = fromLauncher && !openSettings && !fromHistory &&
                AppPrefs.isLaunchTriggerEnabled(this) &&
                AppPrefs.getTriggerSource(this) == AppPrefs.SOURCE_SHORTCUT

        if (shouldTrigger) {
            val handled = TriggerRouter.execute(
                context = this,
                override = TriggerActivity.ACTION_AUTO,
                openSettingsOnFailure = false,
                sourceLabel = "打开应用"
            )
            if (handled) {
                finishAndRemoveTask()
                return
            }
        }

        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            MiuixTheme(
                colors = if (dark) darkColorScheme() else lightColorScheme()
            ) {
                AppRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 发布/刷新动态快捷方式（AI 键、桌面快捷方式入口）
        ShortcutPublisher.update(this)
        Recents.apply(this)
    }
}
