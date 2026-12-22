package com.mohanli1.ledgerboost

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process

/**
 * 权限状态检查：只读取本应用自身状态，用于「权限检查」卡片与跳转前的前置判断。
 */
object PermissionChecks {

    enum class Level { OK, WARN, BAD, NA }

    data class Item(val level: Level, val text: String)

    /** MIUI / HyperOS 的后台弹出界面 AppOps（标准 Android 没有该 op） */
    private const val OP_BACKGROUND_START_ACTIVITY = "android:background_start_activity"

    /** 系统框架里存在 miui.os.Build 才认为是 MIUI / HyperOS */
    val isMiui: Boolean by lazy {
        try {
            Class.forName("miui.os.Build")
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** vivo / iQOO（OriginOS）除了后台弹出界面，还有单独的「关联启动」开关 */
    val isVivo: Boolean by lazy {
        val m = (Build.MANUFACTURER ?: "").lowercase()
        val b = (Build.BRAND ?: "").lowercase()
        m.contains("vivo") || m.contains("iqoo") || b.contains("vivo") || b.contains("iqoo")
    }

    /**
     * 后台弹出界面：未允许时，服务里 startActivity 拉起目标记账 App 不会抛异常，
     * 但请求会被系统静默拦截。vivo 无法查询，只能提醒用户手动检查。
     */
    fun backgroundPopup(ctx: Context): Item {
        if (isVivo) return Item(Level.WARN, "需手动允许（后台弹出界面 + 关联启动）")
        if (!isMiui) return Item(Level.NA, "非小米系统 · 不适用")
        return try {
            val aom = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                aom.unsafeCheckOpNoThrow(
                    OP_BACKGROUND_START_ACTIVITY, Process.myUid(), ctx.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                aom.checkOpNoThrow(
                    OP_BACKGROUND_START_ACTIVITY, Process.myUid(), ctx.packageName
                )
            }
            when (mode) {
                AppOpsManager.MODE_ALLOWED -> Item(Level.OK, "已允许")
                AppOpsManager.MODE_DEFAULT -> Item(Level.WARN, "未设置（建议设为允许）")
                else -> Item(Level.BAD, "未允许")
            }
        } catch (_: Throwable) {
            Item(Level.NA, "无法查询")
        }
    }

    /** 勿扰权限：还原铃声（setRingerMode）需要 */
    fun dnd(ctx: Context): Item {
        return try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.isNotificationPolicyAccessGranted) Item(Level.OK, "已授予")
            else Item(Level.BAD, "未授予")
        } catch (_: Throwable) {
            Item(Level.NA, "无法查询")
        }
    }

    /** 电池优化白名单：未忽略时后台进程可能被冻结、收不到铃声广播 */
    fun battery(ctx: Context): Item {
        return try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                Item(Level.OK, "已忽略（无限制）")
            } else {
                Item(Level.WARN, "未忽略（可能被冻结）")
            }
        } catch (_: Throwable) {
            Item(Level.NA, "无法查询")
        }
    }
}
