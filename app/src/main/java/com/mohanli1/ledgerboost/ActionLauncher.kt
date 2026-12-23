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
     * 只依据已保存的快捷指令地址：
     *  - likejz:// 是 Like记账 的专用协议，显式交给 Like记账，避免被同样注册该 scheme 的应用抢走；
     *  - 其他地址完全交给系统按地址匹配，不再受「截图目标包名」影响。
     */
    private fun buildViewIntent(context: Context, raw: String): Intent {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val uri = Uri.parse(link)
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (uri.scheme.equals("likejz", ignoreCase = true) &&
            isPackageInstalled(context, LIKEJZ_PACKAGE)
        ) {
            val probe = Intent(Intent.ACTION_VIEW, uri).setPackage(LIKEJZ_PACKAGE)
            if (probe.resolveActivity(context.packageManager) != null) {
                intent.setPackage(LIKEJZ_PACKAGE)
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
                return "没有 App 能处理 $link"
            }
            context.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            "没有 App 能处理 $link"
        } catch (e: Exception) {
            "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        }
    }

    /** 当前快捷指令实际会被交给哪个包（用于日志与界面显示） */
    fun handlerPackage(context: Context, raw: String): String? {
        return try {
            buildViewIntent(context, raw).resolveActivity(context.packageManager)?.packageName
        } catch (_: Exception) {
            null
        }
    }

    /** 包名对应的应用名（未安装返回 null） */
    fun appLabel(context: Context, pkg: String): String? {
        if (pkg.isBlank()) return null
        return try {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            null
        }
    }

    /** 例如：likejz://ai-scan → com.zyydxs.likejz（Like记账） */
    fun describeLink(context: Context, raw: String): String {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val pkg = handlerPackage(context, link) ?: return "$link → 未匹配到应用"
        val label = appLabel(context, pkg)
        return "$link → $pkg" + (if (!label.isNullOrBlank()) "（$label）" else "")
    }

    /** 当前动作的最终导向（日志 / 界面生效提示共用） */
    fun directionLine(context: Context): String {
        return if (AppPrefs.getActionMode(context) == AppPrefs.ACTION_LINK) {
            "导向：" + describeLink(context, AppPrefs.getDeepLink(context))
        } else {
            val pkg = AppPrefs.getTargetPackage(context).trim()
            if (pkg.isEmpty()) {
                "导向：分享截图 → 系统选择器"
            } else {
                val label = appLabel(context, pkg)
                "导向：分享截图 → $pkg" + if (label != null) "（$label）" else "（未安装）"
            }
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
