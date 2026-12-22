package com.mohanli1.ledgerboost

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager

/**
 * 快捷指令跳转：不依赖无障碍服务，Activity 与无障碍服务共用。
 */
object ActionLauncher {

    /**
     * 构造打开 deep link 的 Intent。
     * likejz:// 是 Like记账 的快捷指令协议，若本机装了 Like记账 就显式指定包名，
     * 避免被其他同样注册了 likejz 的应用（如蜜蜂记账）或系统默认打开方式抢走。
     */
    private fun buildViewIntent(context: Context, raw: String): Intent {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val uri = Uri.parse(link)
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (uri.scheme.equals("likejz", ignoreCase = true) &&
            isPackageInstalled(context, AppPrefs.DEFAULT_TARGET_PACKAGE)
        ) {
            val probe = Intent(Intent.ACTION_VIEW, uri).setPackage(AppPrefs.DEFAULT_TARGET_PACKAGE)
            if (probe.resolveActivity(context.packageManager) != null) {
                intent.setPackage(AppPrefs.DEFAULT_TARGET_PACKAGE)
            }
        }
        return intent
    }

    /** 打开 deep link；成功返回 null，失败返回错误描述 */
    fun openLink(context: Context, raw: String): String? {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        return try {
            context.startActivity(buildViewIntent(context, link))
            null
        } catch (e: ActivityNotFoundException) {
            "没有 App 能处理 $link"
        } catch (e: Exception) {
            "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        }
    }

    /** 当前会被拉起的目标包名（用于跳转确认日志） */
    fun handlerPackage(context: Context, raw: String): String? {
        return try {
            buildViewIntent(context, raw).resolveActivity(context.packageManager)?.packageName
        } catch (_: Exception) {
            null
        }
    }

    /** 是否存在能处理该快捷指令的 Activity（用于开启前检查） */
    fun canOpenLink(context: Context, raw: String): Boolean {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        return try {
            buildViewIntent(context, link).resolveActivity(context.packageManager) != null
        } catch (_: Exception) {
            false
        }
    }

    /** 目标包是否已安装（未声明的包名在 Android 11+ 下可能查询不到） */
    fun isPackageInstalled(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
