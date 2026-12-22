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

    const val LIKEJZ_PACKAGE = "com.zyydxs.likejz"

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
        // 用户明确设置了目标包名时，优先按包名投递，不再固定写死成 Like记账，
        // 这样换包名就能真正切到别的记账 App；投递前会再检查它能否处理这条 deep link。
        val configured = AppPrefs.getTargetPackage(context).trim()
        if (configured.isNotEmpty()) {
            val probe = Intent(Intent.ACTION_VIEW, uri).setPackage(configured)
            if (probe.resolveActivity(context.packageManager) != null) {
                intent.setPackage(configured)
                return intent
            }
            // 配置的包名不能处理这条链接：
            //  - 链接已不是 likejz 协议（换软件时只改了快捷指令地址）→ 交给系统按地址匹配；
            //  - 仍是 likejz 协议 → 显式保留配置的包名，让调用报明确错误，避免被别家抢走。
            if (uri.scheme.equals("likejz", ignoreCase = true)) {
                intent.setPackage(configured)
                return intent
            }
        }
        // 留空时：likejz:// 仍优先给 Like记账，避免被其他注册了同名 scheme 的应用抢走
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
        val intent = buildViewIntent(context, link)
        return try {
            if (intent.resolveActivity(context.packageManager) == null) {
                val configured = AppPrefs.getTargetPackage(context).trim()
                if (configured.isNotEmpty() && intent.`package` == configured) {
                    return "目标应用 $configured 不支持 $link，请检查包名或快捷指令地址"
                }
                return "没有 App 能处理 $link"
            }
            context.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            val configured = AppPrefs.getTargetPackage(context).trim()
            if (configured.isNotEmpty()) "目标应用 $configured 不支持 $link，请检查包名或快捷指令地址"
            else "没有 App 能处理 $link"
        } catch (e: Exception) {
            "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        }
    }

    /** 当前会被拉起的目标包名（用于跳转确认日志） */
    fun handlerPackage(context: Context, raw: String): String? {
        return try {
            val intent = buildViewIntent(context, raw)
            val resolved = intent.resolveActivity(context.packageManager)?.packageName
            if (resolved != null) return resolved
            // 配置的包名不能处理链接时，也返回它，便于日志指出是谁出了问题
            val configured = AppPrefs.getTargetPackage(context).trim()
            configured.takeIf { it.isNotEmpty() && intent.`package` == it }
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

    /** 快捷指令是否指向 Like记账（它的「AI 一键识屏」依赖自身无障碍服务弹悬浮窗） */
    fun isLikeJzLink(context: Context, raw: String): Boolean {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val resolved = handlerPackage(context, link)
        if (resolved != null) return resolved == LIKEJZ_PACKAGE
        return Uri.parse(link).scheme.equals("likejz", ignoreCase = true)
    }

    /** 目标 App 的无障碍服务是否已在系统设置里启用（Like记账 的组件是「Like记账 · 自动记账」） */
    fun isAccessibilityServiceEnabled(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                    as? android.view.accessibility.AccessibilityManager
            val list = am?.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            )
            if (list != null && list.any {
                    it.resolveInfo?.serviceInfo?.packageName == pkg
                }
            ) return true
        } catch (_: Exception) {
        }
        try {
            val raw = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return raw.split(':').any { it.startsWith("$pkg/") }
        } catch (_: Exception) {
        }
        return false
    }

    /** 打开目标 App 的主界面（例如被拉起后没有响应时，引导用户去 App 内检查设置） */
    fun openMainApp(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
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
