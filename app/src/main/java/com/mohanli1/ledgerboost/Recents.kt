package com.mohanli1.ledgerboost

import android.app.Activity
import android.app.ActivityManager
import android.content.Context

/** 最近任务（多任务）卡片显示控制 */
object Recents {

    /** 按当前设置给本应用的任务设置「是否出现在最近任务」 */
    fun apply(activity: Activity) {
        val exclude = AppPrefs.isHideRecentsEnabled(activity)
        try {
            val am = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(exclude) }
        } catch (_: Throwable) {
        }
    }
}
