package com.mohanli1.ledgerboost

import android.content.Context

/**
 * 全局配置：界面、快捷方式入口与无障碍服务读写同一份 SharedPreferences。
 *
 * 两个维度互相独立：
 *  - 触发源：静音触发（背部轻敲/按键设为静音） / 快捷方式·打开应用（背部轻敲、AI 键直接打开本应用或快捷方式）
 *  - 动作：  快捷指令（deep link 跳转） / 分享截图（截屏后 ACTION_SEND）
 */
object AppPrefs {

    const val DEFAULT_TARGET_PACKAGE = "com.zyydxs.likejz"
    const val DEFAULT_DEEPLINK = "likejz://ai-scan"

    const val SOURCE_SILENT = "silent"
    const val SOURCE_SHORTCUT = "shortcut"

    const val ACTION_SHOT = "shot"
    const val ACTION_LINK = "link"

    private const val PREFS_NAME = "ledgerboost_config"
    private const val KEY_TRIGGER_SOURCE = "trigger_source"
    private const val KEY_ACTION_MODE = "action_mode"
    private const val KEY_LAUNCH_TRIGGER = "launch_trigger"
    private const val KEY_VIBRATE_COMPAT = "vibrate_compat"
    private const val KEY_MANUAL_GUARD = "manual_guard"
    private const val KEY_SOURCE_PACKAGE = "source_package_enabled"
    private const val KEY_REVERSE_TRIGGER = "reverse_trigger"
    private const val KEY_DELAY_MS = "screenshot_delay_ms"
    private const val KEY_MAX_EDGE = "max_long_edge"
    private const val KEY_QUALITY = "jpeg_quality"
    private const val KEY_DEEP_LINK = "deep_link"
    private const val KEY_TARGET_PACKAGE = "target_package"
    private const val KEY_GUARD_ENABLED = "guard_enabled"
    private const val KEY_GUARD_MODE = "guard_mode"
    private const val KEY_ONBOARDED = "onboarded"
    private const val KEY_HIDE_RECENTS = "hide_recents"
    private const val KEY_NOTICE_SHOWN = "first_run_notice_shown"
    private const val KEY_NOTIFY_KEEPALIVE = "notify_keepalive"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ── 触发源：shortcut = 快捷方式/打开应用（默认），silent = 静音广播触发 ──
    fun getTriggerSource(context: Context): String =
        prefs(context).getString(KEY_TRIGGER_SOURCE, SOURCE_SHORTCUT) ?: SOURCE_SHORTCUT

    fun setTriggerSource(context: Context, source: String) {
        prefs(context).edit().putString(KEY_TRIGGER_SOURCE, source).apply()
    }

    // ── 动作：link = 快捷指令（默认），shot = 截屏分享 ──
    fun getActionMode(context: Context): String =
        prefs(context).getString(KEY_ACTION_MODE, ACTION_LINK) ?: ACTION_LINK

    fun setActionMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_ACTION_MODE, mode).apply()
    }

    // ── 打开应用即触发：AI 键只能绑定「打开应用」时使用 ──
    fun isLaunchTriggerEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAUNCH_TRIGGER, false)

    fun setLaunchTriggerEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LAUNCH_TRIGGER, enabled).apply()
    }

    // ── 兼容模式：变成「振动」也算触发（部分机型静音动作实际落到振动） ──
    fun isVibrateCompatEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VIBRATE_COMPAT, true)

    fun setVibrateCompatEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VIBRATE_COMPAT, enabled).apply()
    }

    // ── 防误触：音量键 / 系统界面操作导致的静音不算触发 ──
    fun isManualGuardEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MANUAL_GUARD, true)

    fun setManualGuardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MANUAL_GUARD, enabled).apply()
    }

    // ── 附带来源应用：截屏分享时把前台应用包名带给接收方（默认关闭） ──
    fun isSourcePackageEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SOURCE_PACKAGE, false)

    fun setSourcePackageEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SOURCE_PACKAGE, enabled).apply()
    }

    // ── 静音/振动下轻敲也触发：小米背部轻敲「静音」是切换式，已静音时再敲会切回响铃 ──
    fun isReverseTriggerEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REVERSE_TRIGGER, false)

    fun setReverseTriggerEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REVERSE_TRIGGER, enabled).apply()
    }

    // ── 动作延迟：等系统音量条消失，避免截进系统弹窗 ──
    fun getDelayMs(context: Context): Int =
        prefs(context).getInt(KEY_DELAY_MS, 150).coerceIn(0, 1000)

    fun setDelayMs(context: Context, ms: Int) {
        prefs(context).edit().putInt(KEY_DELAY_MS, ms.coerceIn(0, 1000)).apply()
    }

    // ── 压缩长边 ──
    fun getMaxEdge(context: Context): Int =
        prefs(context).getInt(KEY_MAX_EDGE, 1600).coerceIn(320, 4096)

    fun setMaxEdge(context: Context, edge: Int) {
        prefs(context).edit().putInt(KEY_MAX_EDGE, edge.coerceIn(320, 4096)).apply()
    }

    // ── JPEG 质量 ──
    fun getQuality(context: Context): Int =
        prefs(context).getInt(KEY_QUALITY, 85).coerceIn(30, 100)

    fun setQuality(context: Context, quality: Int) {
        prefs(context).edit().putInt(KEY_QUALITY, quality.coerceIn(30, 100)).apply()
    }

    // ── 快捷指令 deep link ──
    fun getDeepLink(context: Context): String =
        prefs(context).getString(KEY_DEEP_LINK, DEFAULT_DEEPLINK) ?: DEFAULT_DEEPLINK

    fun setDeepLink(context: Context, link: String) {
        prefs(context).edit().putString(KEY_DEEP_LINK, link).apply()
    }

    // ── 目标记账 App 包名（仅用于截图分享；空 = 弹系统选择器；默认 Like记账） ──
    fun getTargetPackage(context: Context): String =
        prefs(context).getString(KEY_TARGET_PACKAGE, DEFAULT_TARGET_PACKAGE) ?: DEFAULT_TARGET_PACKAGE

    fun setTargetPackage(context: Context, pkg: String) {
        prefs(context).edit().putString(KEY_TARGET_PACKAGE, pkg.trim()).apply()
    }

    // ── 后台守护（Shizuku / Root） ──
    fun isGuardEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GUARD_ENABLED, false)

    fun setGuardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GUARD_ENABLED, enabled).apply()
    }

    fun getGuardMode(context: Context): String =
        prefs(context).getString(KEY_GUARD_MODE, "") ?: ""

    fun setGuardMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_GUARD_MODE, mode).apply()
    }

    /** 给界面用的组合摘要，例如「背部轻敲·静音 → 分享截图」 */
    fun summary(context: Context): String {
        val src = if (getTriggerSource(context) == SOURCE_SILENT) "静音触发" else "快捷方式 / 打开应用"
        val act = if (getActionMode(context) == ACTION_LINK) "快捷指令" else "分享截图"
        return "$src → $act"
    }

    // ── 通知栏保活（无需 Shizuku） ──
    fun isNotifyKeepAliveEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFY_KEEPALIVE, false)

    fun setNotifyKeepAlive(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIFY_KEEPALIVE, enabled).apply()
    }

    /** 当前保存的全部配置，供日志排查使用 */
    fun settingsLine(context: Context): String {
        val src = if (getTriggerSource(context) == SOURCE_SILENT) "静音触发" else "快捷方式 / 打开应用"
        val act = if (getActionMode(context) == ACTION_LINK) "快捷指令" else "分享截图"
        val link = getDeepLink(context).trim().ifBlank { DEFAULT_DEEPLINK }
        val pkg = getTargetPackage(context).trim().ifBlank { "留空（系统选择）" }
        val reverse = if (isReverseTriggerEnabled(context)) "开" else "关"
        return "设置：触发方式=$src，动作=$act，快捷指令=$link，目标包名=$pkg，静音下轻敲=$reverse"
    }

    // ── 首次启动引导 ──
    fun isOnboarded(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDED, false)

    fun setOnboarded(context: Context, done: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDED, done).apply()
    }

    // ── 隐藏后台多任务卡片：从最近任务列表里排除本应用 ──
    fun isHideRecentsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_RECENTS, false)

    fun setHideRecentsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_RECENTS, enabled).apply()
    }

    // ── 首次打开必读弹窗是否已确认 ──
    fun isNoticeShown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTICE_SHOWN, false)

    fun setNoticeShown(context: Context, shown: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTICE_SHOWN, shown).apply()
    }
}
