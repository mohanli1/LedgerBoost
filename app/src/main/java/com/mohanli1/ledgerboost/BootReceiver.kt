package com.mohanli1.ledgerboost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机后如果用户开启了「后台守护」，自动重新拉起守护进程。
 * 守护进程独立于 App 进程，App 被回收也不影响。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (AppPrefs.isNotifyKeepAliveEnabled(context)) {
            KeepAliveService.start(context)
        }
        if (!AppPrefs.isGuardEnabled(context)) return
        val pending = goAsync()
        Thread {
            try {
                val result = KeepAlive.startGuard()
                LedgerAccessibilityService.addEvent(
                    if (result.ok) "开机自动启动守护（${result.mode}）"
                    else "开机启动守护失败: ${result.message}"
                )
            } finally {
                pending.finish()
            }
        }.start()
    }
}
