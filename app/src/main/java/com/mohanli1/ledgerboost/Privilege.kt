package com.mohanli1.ledgerboost

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/**
 * Shizuku / MonetSU 兼容层。
 *
 * MonetSU 与 Shizuku 使用相同的 binder 协议（moe.shizuku.server.IShizukuService）和
 * 客户端 Provider 约定（${applicationId}.shizuku），它的服务端会把 binder 投递到本应用的
 * ShizukuProvider，授权记录则由当前运行的那一个管理器维护。
 * 所以这里统一通过 rikka.shizuku API 绑定服务、查询授权并发起授权请求：
 *  - 只装 Shizuku：走 Shizuku；
 *  - 只装 MonetSU：MonetSU 把 binder 投递给 ShizukuProvider，申请/结果回调同样生效；
 *  - 两者都装：由先投递 binder 的服务负责授权（两者同时运行时由 MonetSU 按其文档说明处理）。
 *
 * 这里额外负责识别当前安装的管理器，用于界面文案和「未运行」时的跳转引导。
 */
object Privilege {

    const val PKG_SHIZUKU = "moe.shizuku.privileged.api"
    const val PKG_MONETSU = "com.monetcarlos.monetsu"

    fun isInstalled(context: Context, pkg: String): Boolean {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isShizukuInstalled(context: Context) = isInstalled(context, PKG_SHIZUKU)

    fun isMonetSuInstalled(context: Context) = isInstalled(context, PKG_MONETSU)

    /** 当前设备上可用的授权管理器名称 */
    fun managerLabel(context: Context): String {
        val s = isShizukuInstalled(context)
        val m = isMonetSuInstalled(context)
        return when {
            s && m -> "Shizuku / MonetSU"
            m -> "MonetSU"
            else -> "Shizuku"
        }
    }

    /** binder 是否已连接（Shizuku 或 MonetSU 投递的 binder 都算） */
    fun isAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun isGranted(): Boolean {
        if (!isAlive()) return false
        // 先直接问 binder，绕过 Shizuku 客户端静态缓存
        if (checkGrantedDirect()) return true
        return try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    /** 直接调用 IShizukuService.checkSelfPermission()，不经过 Shizuku 的静态缓存 */
    fun checkGrantedDirect(): Boolean = try {
        val b = getBinder() ?: return false
        IShizukuService.Stub.asInterface(b).checkSelfPermission()
    } catch (_: Throwable) {
        false
    }

    /** 一次性诊断文本，用于排查「管理器显示已授权但应用读不到」 */
    fun diagnose(): String {
        val alive = isAlive()
        val binder = getBinder()
        val apiGranted = try {
            if (alive) Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED else false
        } catch (t: Throwable) {
            false
        }
        val sb = StringBuilder()
        sb.append("binder=").append(if (binder != null) "有" else "无")
        sb.append(", ping=").append(alive)
        sb.append(", API授权=").append(apiGranted)
        if (binder != null) {
            try {
                val s = IShizukuService.Stub.asInterface(binder)
                val self = try { s.checkSelfPermission() } catch (t: Throwable) { null }
                val uid = try { s.getUid() } catch (t: Throwable) { -1 }
                val ver = try { s.getVersion() } catch (t: Throwable) { -1 }
                sb.append(", 直连授权=").append(self)
                sb.append(", serverUid=").append(uid)
                sb.append(", api=").append(ver)
            } catch (t: Throwable) {
                sb.append(", 直连异常=").append(t.javaClass.simpleName).append(':').append(t.message)
            }
        }
        return sb.toString()
    }

    /** 发起授权申请；MonetSU 会弹出它自己的授权确认界面，结果通过同一个回调返回 */
    fun requestPermission(requestCode: Int) {
        try {
            if (isAlive()) Shizuku.requestPermission(requestCode)
        } catch (_: Throwable) {
        }
    }

    fun getBinder(): android.os.IBinder? = try {
        if (isAlive()) Shizuku.getBinder() else null
    } catch (_: Throwable) {
        null
    }

    fun startHint(context: Context): String {
        val s = isShizukuInstalled(context)
        val m = isMonetSuInstalled(context)
        return when {
            m && !s -> "MonetSU 未运行，请先打开 MonetSU 启动服务"
            s && !m -> "Shizuku 未运行，请先打开 Shizuku 启动服务"
            m && s -> "Shizuku / MonetSU 未运行，请先启动其中一个服务"
            else -> "未检测到 Shizuku / MonetSU，请先安装并启动其中一个"
        }
    }

    /** 打开已安装的授权管理器；都没装时返回 false */
    fun openManager(context: Context): Boolean {
        val targets = listOf(PKG_MONETSU, PKG_SHIZUKU)
        for (pkg in targets) {
            if (!isInstalled(context, pkg)) continue
            try {
                val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: continue
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    /** 打开授权管理器的应用详情页（授权被拒后可去手动允许） */
    fun openManagerDetails(context: Context): Boolean {
        val pkg = when {
            isMonetSuInstalled(context) -> PKG_MONETSU
            isShizukuInstalled(context) -> PKG_SHIZUKU
            else -> return false
        }
        return try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (_: Exception) {
            false
        }
    }
}
