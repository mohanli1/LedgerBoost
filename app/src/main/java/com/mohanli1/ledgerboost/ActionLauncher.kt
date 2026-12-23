package com.mohanli1.ledgerboost

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager

/**
 * 跳转只做两件事：
 *  1. 快捷指令模式：按保存的指令地址打开 deep link；
 *  2. 分享截图模式：按保存的目标包名发送截图（留空则弹系统选择器）。
 * 不做任何自动改道、兜底打开主页或按其它设置推断目标的行为。
 */
object ActionLauncher {

    const val LIKEJZ_PACKAGE = "com.zyydxs.likejz"

    /**
     * 构造打开已保存指令的 Intent。
     * likejz:// 是 Like记账 的专用协议，显式指定它的包名，避免系统把指令交给同样注册了
     * 该协议的其他应用（例如蜜蜂记账）；其他指令原样交给系统按地址匹配。
     */
    fun buildLinkIntent(raw: String): Intent {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val uri = Uri.parse(link)
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (uri.scheme.equals("likejz", ignoreCase = true)) {
                setPackage(LIKEJZ_PACKAGE)
            }
        }
    }

    /** 打开已保存的指令；成功返回 null，失败返回错误描述 */
    fun openLink(context: Context, raw: String): String? {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val intent = buildLinkIntent(link)
        val resolved = try {
            intent.resolveActivity(context.packageManager)
        } catch (_: Exception) {
            null
        }
        if (resolved == null) {
            return if (Uri.parse(link).scheme.equals("likejz", ignoreCase = true) &&
                !isPackageInstalled(context, LIKEJZ_PACKAGE)
            ) {
                "未安装 Like记账（$LIKEJZ_PACKAGE）"
            } else {
                "没有 App 能处理 $link"
            }
        }
        return try {
            context.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            "没有 App 能处理 $link"
        } catch (e: Exception) {
            "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        }
    }

    /** 当前指令实际会被交给哪个包（仅用于界面显示与日志） */
    fun handlerPackage(context: Context, raw: String): String? {
        return try {
            buildLinkIntent(raw).resolveActivity(context.packageManager)?.packageName
        } catch (_: Exception) {
            null
        }
    }

    /** 日志用：完整描述这次要发出的 Intent */
    fun intentLine(context: Context, raw: String): String {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        val pkg = buildLinkIntent(link).`package`
        val resolved = handlerPackage(context, link)
        return "Intent：ACTION_VIEW $link" +
                "，指定包名=${pkg ?: "无"}" +
                "，系统解析=${resolved ?: "无"}"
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
            "导向：快捷指令 " + describeLink(context, AppPrefs.getDeepLink(context))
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

    /** 是否存在能处理该快捷指令的 Activity（用于界面状态检查） */
    fun canOpenLink(context: Context, raw: String): Boolean {
        return try {
            buildLinkIntent(raw).resolveActivity(context.packageManager) != null
        } catch (_: Exception) {
            false
        }
    }

    /** 快捷指令是否指向 Like记账（界面用来提示它的无障碍/AI 模型前置条件） */
    fun isLikeJzLink(context: Context, raw: String): Boolean {
        val link = raw.trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }
        if (Uri.parse(link).scheme.equals("likejz", ignoreCase = true)) return true
        return handlerPackage(context, link) == LIKEJZ_PACKAGE
    }

    /** 目标 App 的无障碍服务是否已在系统设置里启用（仅用于提示） */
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
