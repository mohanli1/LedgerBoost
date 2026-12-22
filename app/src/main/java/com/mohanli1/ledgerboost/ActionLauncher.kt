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

    /** 打开 deep link；成功返回 null，失败返回错误描述 */
    fun openLink(context: Context, raw: String): String? {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            "没有 App 能处理 $link"
        } catch (e: Exception) {
            "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        }
    }

    /** 是否存在能处理该快捷指令的 Activity（用于开启前检查） */
    fun canOpenLink(context: Context, raw: String): Boolean {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            intent.resolveActivity(context.packageManager) != null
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
