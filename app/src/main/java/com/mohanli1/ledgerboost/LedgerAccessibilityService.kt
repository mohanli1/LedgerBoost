package com.mohanli1.ledgerboost

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * 记账增强的核心执行器。
 *
 * 两个触发源：
 *   ① 静音触发：背部轻敲/按键设为静音 → 铃声广播 → 还原铃声 → 延迟执行动作
 *   ② 快捷方式 / 打开应用：由 TriggerActivity 或「打开应用即触发」直接调用，不需要铃声
 * 两个动作：
 *   A. 快捷指令：打开 deep link（默认 likejz://ai-scan）
 *   B. 分享截图：takeScreenshot() → 压缩 JPEG → ACTION_SEND 定向发给记账 App
 *
 * 截屏动作只使用系统截屏接口；为显示目标 App 的失败原因，会记录 Like记账 的 Toast 文本。
 * 除检查更新外不联网；同时记录音量键与系统界面窗口，用来区分「手动静音」的误触。
 */
class LedgerAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "LedgerBoost"

        /** 静音触发冷却：防止短时间重复触发 */
        private const val COOLDOWN_MS = 1500L

        /** 防误触时间窗：铃声变化前这段时间内出现音量键 / 系统界面操作，判定为手动 */
        private const val MANUAL_KEY_WINDOW_MS = 1200L
        private const val MANUAL_UI_WINDOW_MS = 800L

        /** 发出启动请求后，等多久检查目标界面是否出现 */
        private const val LAUNCH_VERIFY_MS = 4000L

        /** Like记账 事件轨迹保留时长 */
        private const val JZ_TRACE_KEEP_MS = 60_000L

        /** 保留最近几张截图文件 */
        private const val KEEP_SHOTS = 3

        /** 记录前台来源包名的时效：超过这个时间没有新的窗口切换就不再附带 */
        private const val SOURCE_PKG_MAX_AGE_MS = 10 * 60 * 1000L

        /** 附带来源应用包名的 extra（与蜜蜂记账接收端约定；其他记账软件会忽略） */
        const val EXTRA_SOURCE_PACKAGE = "beecount_source_package"

        /** 明显不属于支付场景的应用：不附带（未知包名仍照传，由接收端白名单判断） */
        private val IGNORED_SOURCE_PACKAGES = setOf(
            "com.miui.gallery",
            "com.android.gallery3d",
            "com.miui.fileexplorer",
            "com.miui.mediaviewer",
            "com.android.documentsui",
            "com.android.fileexplorer"
        )

        /** 这些包名出现窗口变化，说明用户在系统界面里操作（音量条、控制中心、电源菜单、锁屏） */
        private val SYSTEM_UI_PACKAGES = setOf(
            "com.android.systemui",
            "miui.systemui.plugin",
            "com.miui.securitycenter",
            "com.miui.powerkeeper",
            "com.android.settings"
        )

        /** 服务实例是否存活 */
        @Volatile
        var isRunning = false
            private set

        @Volatile
        private var instance: LedgerAccessibilityService? = null

        fun addEvent(msg: String) = EventLog.add(msg)

        fun getEvents(): List<String> = EventLog.recent()

        /** 检查无障碍服务是否已启用 */
        fun isServiceEnabled(context: Context): Boolean {
            if (isRunning) return true

            try {
                val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                        as AccessibilityManager
                val enabledServices = am.getEnabledAccessibilityServiceList(
                    AccessibilityServiceInfo.FEEDBACK_ALL_MASK
                )
                val found = enabledServices.any {
                    it.resolveInfo.serviceInfo.packageName == context.packageName &&
                            it.resolveInfo.serviceInfo.name == LedgerAccessibilityService::class.java.name
                }
                if (found) return true
            } catch (_: Exception) {
            }

            try {
                val raw = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val myComponent =
                    "${context.packageName}/${LedgerAccessibilityService::class.java.name}"
                return raw.contains(myComponent)
            } catch (_: Exception) {
            }

            return false
        }

        /**
         * 快捷方式 / 打开应用入口触发。
         * @param actionOverride null=使用 App 内当前设置；"shot" / "link" 强制指定动作
         * @param sourceLabel 日志里的来源名，例如「快捷方式」「打开应用」
         * @return 服务未连接时返回 false
         */
        fun triggerFromShortcut(
            context: Context,
            actionOverride: String?,
            sourceLabel: String = "快捷方式"
        ): Boolean {
            val svc = instance ?: return false
            val action = actionOverride ?: AppPrefs.getActionMode(context)
            svc.mainHandler.post {
                addEvent("$sourceLabel 触发（${actionName(action)}）")
                svc.handleTrigger(sourceLabel, action, 0)
            }
            return true
        }

        private fun actionName(action: String): String =
            if (action == AppPrefs.ACTION_LINK) "快捷指令" else "截屏分享"
    }

    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** 最近一次稳定状态下的铃声模式，用于还原触发前的状态 */
    private var lastRingerMode = AudioManager.RINGER_MODE_NORMAL

    /** 是否是本服务自己还原铃声引起的广播 */
    private var isSelfReverting = false

    /** 自己还原铃声时设回的目标模式；只有收到同一个模式的广播才算“自还原” */
    private var restoreTargetMode = -1

    private var lastTriggerAt = 0L

    @Volatile private var lastVolumeKeyTime = 0L
    @Volatile private var lastSystemUiWindowTime = 0L
    @Volatile private var lastSystemUiPkg = ""

    /** 最近一个前台窗口的包名，只用于跳转后确认目标界面是否出现 */
    @Volatile private var lastForegroundPkg = ""

    /** 最近一次「应用窗口」包名（过滤系统界面/自身/输入法/桌面），用于附带来源应用 */
    @Volatile private var lastSourcePkg = ""
    @Volatile private var lastSourceAt = 0L

    /** 当前输入法包名：输入法弹窗也会发窗口事件，不能当成来源应用 */
    private var imePackage = ""

    /** 最近一次出现 Like记账 窗口（非 AiQuickScanActivity 跳板）的时间 */
    @Volatile private var lastLikeJzWindowAt = 0L

    /** 最近一次出现 Like记账 透明跳板 Activity 的时间（只说明 deeplink 被接收，不代表识屏成功） */
    @Volatile private var lastLikeJzJumpAt = 0L

    /** 最近一次捕获到的 Like记账 Toast 文本（失败原因） */
    @Volatile private var lastLikeJzToast = ""
    @Volatile private var lastLikeJzToastAt = 0L

    /** Like记账 窗口/跳板/提示事件轨迹，用于在 4.5 秒后输出详细诊断 */
    private data class JzTrace(val at: Long, val kind: String)
    private val likeJzTrace = ArrayDeque<JzTrace>()
    private var lastLikeJzJumpLogAt = 0L
    private var lastLikeJzWindowLogAt = 0L

    /** 正在截屏/处理，防重入 */
    @Volatile private var inFlight = false

    /** 每次触发递增，避免上一次的跳转确认覆盖新一次 */
    private var launchToken = 0

    private var ringerReceiver: BroadcastReceiver? = null
    private var pendingAction: Runnable? = null

    // ═══════════════════════════════════════════════════════════
    // 生命周期
    // ═══════════════════════════════════════════════════════════

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        instance = this
        EventLog.init(applicationContext)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        lastRingerMode = audioManager.ringerMode
        imePackage = readImePackage()

        registerRingerModeReceiver()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryFree = pm?.isIgnoringBatteryOptimizations(packageName) == true
        addEvent(
            "服务已连接，铃声=${modeName(lastRingerMode)}，电池无限制=${if (batteryFree) "是" else "否"}，" +
                    "Like记账无障碍开关=${if (ActionLauncher.isAccessibilityServiceEnabled(this, ActionLauncher.LIKEJZ_PACKAGE)) "已开" else "未开"}"
        )
        addEvent(AppPrefs.settingsLine(this))
        addEvent(ActionLauncher.directionLine(this))
    }

    override fun onUnbind(intent: Intent?): Boolean {
        addEvent("记账增强无障碍服务被解除绑定（onUnbind）")
        unregisterRingerModeReceiver()
        pendingAction?.let { mainHandler.removeCallbacks(it) }
        pendingAction = null
        isRunning = false
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        if (instance === this) instance = null
        unregisterRingerModeReceiver()
        pendingAction?.let { mainHandler.removeCallbacks(it) }
        pendingAction = null
        addEvent("记账增强无障碍服务已销毁（不影响快捷指令跳转，只影响日志确认与截屏模式）")

        // 开启了后台守护时，服务被系统回收的瞬间再尝试修复一次
        if (AppPrefs.isGuardEnabled(this)) {
            Thread {
                val r = KeepAlive.repair()
                Log.i(TAG, "onDestroy 尝试修复无障碍: code=${r.code} out=${r.out}")
            }.start()
        }
    }

    override fun onInterrupt() {
        addEvent("服务被中断")
    }

    /** 记录 Like记账 事件轨迹（60 秒内最多 120 条），用于跳转后的详细诊断 */
    private fun traceLikeJz(kind: String, now: Long = SystemClock.elapsedRealtime()) {
        likeJzTrace.addLast(JzTrace(now, kind))
        while (likeJzTrace.isNotEmpty() &&
            (now - likeJzTrace.first().at > JZ_TRACE_KEEP_MS || likeJzTrace.size > 120)
        ) {
            likeJzTrace.removeFirst()
        }
    }

    /**
     * 只记录窗口切包与音量键，用于区分「手动静音 / 系统界面操作」以及跳转确认；
     * 不读取任何窗口内容。
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Like记账 拒绝识屏时只弹 Toast（如「请先开启 Like记账无障碍服务」），vivo 上常被吞掉；
        // 这里只记录 Like记账 的 Toast 文本，用于在日志里显示它真正的拦截原因。
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            if (pkg == ActionLauncher.LIKEJZ_PACKAGE) {
                val cls = event.className?.toString().orEmpty()
                val text = event.text.joinToString(" ").trim()
                if (text.isNotEmpty() && (cls.contains("Toast", ignoreCase = true) || cls.isEmpty())) {
                    lastLikeJzToast = text
                    lastLikeJzToastAt = SystemClock.elapsedRealtime()
                    traceLikeJz("toast:$text", lastLikeJzToastAt)
                    Log.i(TAG, "Like记账 Toast: $text")
                    addEvent("Like记账 弹出提示：$text")
                }
            }
            return
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != "android") {
            lastForegroundPkg = pkg
            // 来源应用只记录真正的应用窗口：系统界面/自身/输入法不算
            if (pkg != packageName && pkg != imePackage && pkg !in SYSTEM_UI_PACKAGES) {
                lastSourcePkg = pkg
                lastSourceAt = SystemClock.elapsedRealtime()
            }
        }
        if (pkg == ActionLauncher.LIKEJZ_PACKAGE) {
            val cls = event.className?.toString().orEmpty()
            val now = SystemClock.elapsedRealtime()
            val isJumpActivity = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    cls.endsWith("AiQuickScanActivity")
            if (isJumpActivity) {
                // likejz://ai-scan 是透明跳板，启动后立即 finish；它产生的窗口事件不代表识屏成功
                lastLikeJzJumpAt = now
                traceLikeJz("jump", now)
                if (now - lastLikeJzJumpLogAt > 800) {
                    addEvent("Like记账 跳板窗口出现（AiQuickScanActivity），已交给它的无障碍服务识屏")
                    lastLikeJzJumpLogAt = now
                }
            } else {
                val label = cls.substringAfterLast('.').ifEmpty { "窗口变化" }
                lastLikeJzWindowAt = now
                traceLikeJz("window:$label", now)
                if (now - lastLikeJzWindowLogAt > 600) {
                    addEvent("Like记账 窗口事件：$label")
                    lastLikeJzWindowLogAt = now
                }
            }
        }
        if (pkg in SYSTEM_UI_PACKAGES) {
            lastSystemUiWindowTime = SystemClock.elapsedRealtime()
            lastSystemUiPkg = pkg
        }
    }

    /** 记录音量键按下（配置里声明 flagRequestFilterKeyEvents）；只观察，不拦截按键 */
    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE -> lastVolumeKeyTime = SystemClock.elapsedRealtime()
            }
        }
        return false
    }

    // ═══════════════════════════════════════════════════════════
    // 静音广播 → 触发判定
    // ═══════════════════════════════════════════════════════════

    private fun modeName(mode: Int): String = when (mode) {
        AudioManager.RINGER_MODE_SILENT -> "静音"
        AudioManager.RINGER_MODE_VIBRATE -> "振动"
        AudioManager.RINGER_MODE_NORMAL -> "响铃"
        else -> "未知($mode)"
    }

    private fun registerRingerModeReceiver() {
        ringerReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != AudioManager.RINGER_MODE_CHANGED_ACTION) return

                val extra = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
                val newMode = if (extra >= 0) extra else audioManager.ringerMode
                addEvent("铃声广播: ${modeName(lastRingerMode)} → ${modeName(newMode)} (extra=$extra)")

                // ① 当前触发源不是「静音触发」→ 只记录，不触发
                if (AppPrefs.getTriggerSource(context) != AppPrefs.SOURCE_SILENT) {
                    lastRingerMode = newMode
                    addEvent("触发源为「快捷方式/打开应用」，忽略静音变化")
                    return
                }

                // ② 本服务自己还原铃声引起的 → 丢弃（按目标模式匹配，避免把下一次轻敲误当还原）
                if (isSelfReverting) {
                    isSelfReverting = false
                    if (newMode == restoreTargetMode) {
                        lastRingerMode = newMode
                        return
                    }
                    // 模式与自己设回的目标不同 → 是真实变化（例如又轻敲了一次），继续向下判断
                }

                // ③ 触发条件：
                //   · 变成静音；
                //   · 兼容模式下变成振动也算；
                //   · 小米背部轻敲「静音」是切换式：手机本来就是静音/振动时，再轻敲会切回响铃，
                //     这种「静音/振动 → 响铃」也当作一次触发（之后再把铃声设回静音/振动）。
                val wasMuted = lastRingerMode == AudioManager.RINGER_MODE_SILENT ||
                        (lastRingerMode == AudioManager.RINGER_MODE_VIBRATE &&
                                AppPrefs.isVibrateCompatEnabled(context))
                val isSilent = newMode == AudioManager.RINGER_MODE_SILENT
                val isVibrate = newMode == AudioManager.RINGER_MODE_VIBRATE &&
                        AppPrefs.isVibrateCompatEnabled(context)
                val isBackToNormal = newMode == AudioManager.RINGER_MODE_NORMAL && wasMuted &&
                        AppPrefs.isReverseTriggerEnabled(context)
                if (!isSilent && !isVibrate && !isBackToNormal) {
                    lastRingerMode = newMode
                    return
                }

                val now = SystemClock.elapsedRealtime()

                // ④ 防误触：刚按过音量键 / 系统界面（音量条、控制中心）刚出现 → 手动静音
                if (AppPrefs.isManualGuardEnabled(context)) {
                    if (now - lastVolumeKeyTime < MANUAL_KEY_WINDOW_MS) {
                        lastRingerMode = newMode
                        addEvent("检测到音量键操作，判定为手动，忽略")
                        return
                    }
                    if (now - lastSystemUiWindowTime < MANUAL_UI_WINDOW_MS) {
                        lastRingerMode = newMode
                        addEvent("检测到系统界面(${lastSystemUiPkg})，判定为手动，忽略")
                        return
                    }
                }

                // ⑤ 冷却期
                if (now - lastTriggerAt < COOLDOWN_MS) {
                    lastRingerMode = newMode
                    addEvent("冷却期内，忽略")
                    return
                }

                // ⑥ 触发：把铃声还原到触发前的模式 → 延迟执行当前动作
                lastTriggerAt = now
                if (isBackToNormal) {
                    // 长期静音/振动下轻敲（小米 toggle 切回响铃）：触发后设回静音/振动
                    val restoreTo = lastRingerMode
                    addEvent("触发（静音触发 · 静音/振动下轻敲），还原为 ${modeName(restoreTo)}")
                    restoreRingerMode(restoreTo)
                } else {
                    val restoreTo = if (lastRingerMode == AudioManager.RINGER_MODE_SILENT) {
                        AudioManager.RINGER_MODE_NORMAL
                    } else {
                        lastRingerMode
                    }
                    addEvent("触发（静音触发），还原为 ${modeName(restoreTo)}")
                    restoreRingerMode(restoreTo)
                }
                lastRingerMode = audioManager.ringerMode

                handleTrigger(
                    source = "静音触发",
                    action = AppPrefs.getActionMode(context),
                    delayMs = AppPrefs.getDelayMs(context)
                )
            }
        }

        val filter = IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(ringerReceiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(ringerReceiver, filter)
        }
    }

    private fun unregisterRingerModeReceiver() {
        ringerReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        ringerReceiver = null
    }

    /** 还原铃声；没有勿扰权限时 setRingerMode 会抛 SecurityException */
    private fun restoreRingerMode(mode: Int) {
        isSelfReverting = true
        restoreTargetMode = mode
        try {
            audioManager.ringerMode = mode
            addEvent("铃声已还原为 ${modeName(mode)}")
            // 兜底：若铃声模式没变、系统没有回调广播，1500ms 后自动清除标记
            mainHandler.postDelayed({
                if (restoreTargetMode == mode) isSelfReverting = false
            }, 1500L)
        } catch (e: Exception) {
            isSelfReverting = false
            restoreTargetMode = -1
            addEvent("还原铃声失败: ${e.javaClass.simpleName} ${e.message}（需授予勿扰权限）")
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 统一触发入口：按当前动作分发
    // ═══════════════════════════════════════════════════════════

    private fun handleTrigger(source: String, action: String, delayMs: Int) {
        launchToken++
        addEvent("执行动作：${actionName(action)}（触发源：$source）")
        addEvent(AppPrefs.settingsLine(this))
        addEvent(ActionLauncher.directionLine(this))

        val run = Runnable {
            if (action == AppPrefs.ACTION_LINK) {
                launchDeepLink(source)
            } else {
                captureAndShare(source)
            }
        }
        pendingAction?.let { mainHandler.removeCallbacks(it) }
        pendingAction = run
        if (delayMs > 0) {
            mainHandler.postDelayed(run, delayMs.toLong())
        } else {
            mainHandler.post(run)
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 动作 A：快捷指令（deep link）
    // ═══════════════════════════════════════════════════════════

    private fun launchDeepLink(source: String) {
        val link = AppPrefs.getDeepLink(this).trim().ifBlank { AppPrefs.DEFAULT_DEEPLINK }

        val popup = PermissionChecks.backgroundPopup(this)
        if (popup.level == PermissionChecks.Level.BAD || popup.level == PermissionChecks.Level.WARN) {
            addEvent("权限检查：后台弹出界面 ${popup.text}，拉起目标 App 可能被系统拦截")
        }

        val expected = ActionLauncher.handlerPackage(this, link)
        addEvent(ActionLauncher.intentLine(this, link))

        // 只打开保存的指令，不做无障碍检测、改开主界面等额外跳转
        val err = ActionLauncher.openLink(this, link)
        if (err != null) {
            addEvent("快捷指令跳转失败：$err")
            toast("快捷指令跳转失败：$err")
            return
        }
        addEvent(
            "已发出启动请求: $link" +
                    if (expected != null) " → $expected" else "（未解析到目标应用）"
        )
        scheduleDeepLinkVerify(link, expected)
    }

    /**
     * 跳转结果确认（只记录日志，不会再自动打开任何界面）：
     *  - Like记账 的 likejz://ai-scan 只是透明跳板，真正识屏靠它自己的无障碍服务弹悬浮窗；
     *    这里根据窗口/Toast 事件记录真实结果。
     *  - 其他指令：4 秒后记录目标是否到达前台。
     */
    private var linkVerifySeq = 0

    private fun scheduleDeepLinkVerify(link: String, expectedPkg: String?) {
        val target = expectedPkg?.trim().orEmpty()
        if (target.isEmpty()) return
        val seq = ++linkVerifySeq
        val sentAt = SystemClock.elapsedRealtime()

        if (target == ActionLauncher.LIKEJZ_PACKAGE) {
            // Like记账 自身有 320ms + 1200ms 两段延迟再截屏，冷启动更慢，2 秒判断会误报
            mainHandler.postDelayed({
                if (seq != linkVerifySeq) return@postDelayed
                val toast = lastLikeJzToast.takeIf { lastLikeJzToastAt >= sentAt }
                val overlaySeen = lastLikeJzWindowAt >= sentAt
                val jumpSeen = lastLikeJzJumpAt >= sentAt
                val trace = likeJzTrace.filter { it.at >= sentAt }
                val jumpCount = trace.count { it.kind == "jump" }
                val toastCount = trace.count { it.kind.startsWith("toast:") }
                val winLabels = trace.filter { it.kind.startsWith("window:") }
                    .map { it.kind.removePrefix("window:") }.distinct()
                val detail = "（4.5 秒内观测：跳板×$jumpCount、窗口×${winLabels.size}" +
                        (if (winLabels.isNotEmpty()) "［${winLabels.take(4).joinToString("/")}］" else "") +
                        "、提示×$toastCount；当前前台=${lastForegroundPkg.ifEmpty { "未知" }}）"
                when {
                    !toast.isNullOrBlank() -> addEvent(
                        "Like记账 未完成识屏：$toast" +
                                "（这是 Like记账 自己弹出的提示，说明被它的前置检查拦下了，悬浮窗未出现）$detail"
                    )
                    overlaySeen -> addEvent("Like记账 已弹出识屏窗口$detail")
                    jumpSeen -> addEvent(
                        "已向 Like记账 发送识屏请求，但未检测到识屏悬浮窗，也没有捕获到它的提示。$detail" +
                                "常见原因：它的「自动记账」无障碍服务运行时被系统销毁/未连接、未开启「AI 悬浮识屏」或 AI 模型配置失效；" +
                                "请打开 Like记账 确认这三项，或到「Like记账 权限」重新授权并检查后台保活"
                    )
                    else -> addEvent(
                        "已向 Like记账 发送请求，但 4.5 秒内没有收到任何响应（跳板未启动）。$detail" +
                                "请确认 Like记账 能正常打开，且已允许记账增强「后台弹出界面 / 关联启动」"
                    )
                }
            }, 4500L)
            return
        }

        // 其他指令：只做 4 秒后的到达确认日志，不自动改开任何界面
        mainHandler.postDelayed({
            if (seq != linkVerifySeq) return@postDelayed
            val current = lastForegroundPkg
            if (current == target) {
                addEvent("跳转已确认：目标界面出现($target)")
            } else {
                addEvent(
                    "未检测到目标界面($target)，当前前台=${current.ifEmpty { "未知" }}：" +
                            "请允许「后台弹出界面 / 关联启动」权限，或确认目标 App 支持该入口（$link）"
                )
            }
        }, 4000L)
    }

    // ═══════════════════════════════════════════════════════════
    // 动作 B：截屏 → 压缩 → 定向分享
    // ═══════════════════════════════════════════════════════════

    private fun captureAndShare(source: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            addEvent("截屏失败：需要 Android 11 及以上")
            toast("截屏需要 Android 11+")
            return
        }
        if (inFlight) {
            addEvent("上一次截屏尚未完成，忽略")
            return
        }
        inFlight = true
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        handleScreenshot(result)
                    }

                    override fun onFailure(errorCode: Int) {
                        inFlight = false
                        addEvent("截屏失败（错误码 $errorCode，安全页面无法截屏）")
                        toast("截屏失败（错误码 $errorCode）")
                    }
                }
            )
        } catch (e: Exception) {
            inFlight = false
            addEvent("截屏调用失败: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    private fun handleScreenshot(result: AccessibilityService.ScreenshotResult) {
        val hw = result.hardwareBuffer
        var bmp: Bitmap? = null
        try {
            bmp = Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
                ?.copy(Bitmap.Config.ARGB_8888, false)
        } catch (e: Exception) {
            addEvent("截屏处理失败: ${e.javaClass.simpleName} ${e.message}")
        } finally {
            try {
                hw.close()
            } catch (_: Exception) {
            }
        }

        val bitmap = bmp
        if (bitmap == null) {
            inFlight = false
            addEvent("截屏失败：无法读取画面")
            toast("截屏失败")
            return
        }

        val maxEdge = AppPrefs.getMaxEdge(this)
        val quality = AppPrefs.getQuality(this)

        worker.execute {
            try {
                val scaled = scaleDown(bitmap, maxEdge)
                val dir = File(cacheDir, "shots").apply { mkdirs() }
                val file = File(dir, "shot_${System.currentTimeMillis()}.jpg")
                FileOutputStream(file).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                }
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
                pruneOldShots(dir)
                mainHandler.post { shareShot(file) }
            } catch (e: Exception) {
                inFlight = false
                addEvent("截屏保存失败: ${e.javaClass.simpleName} ${e.message}")
            }
        }
    }

    /** 长边超过 maxEdge 时按比例缩小，否则原样返回 */
    private fun scaleDown(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longEdge = maxOf(w, h)
        if (longEdge <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            src, (w * ratio).roundToInt().coerceAtLeast(1), (h * ratio).roundToInt().coerceAtLeast(1), true
        )
    }

    /** 只保留最近 KEEP_SHOTS 张截图 */
    private fun pruneOldShots(dir: File) {
        try {
            val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".jpg") }
                ?: return
            if (files.size <= KEEP_SHOTS) return
            files.sortedBy { it.lastModified() }
                .take(files.size - KEEP_SHOTS)
                .forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    /** 读取当前输入法包名（如 com.sohu.inputmethod.sogou/.SogouIME → com.sohu.inputmethod.sogou） */
    private fun readImePackage(): String {
        return try {
            val id = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            id?.substringBefore('/')?.takeIf { it.isNotBlank() } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    /** 最近一次应用窗口包名；过期、为空或明显非支付场景时返回 null */
    private fun currentSourcePackage(): String? {
        val pkg = lastSourcePkg
        if (pkg.isEmpty()) return null
        if (SystemClock.elapsedRealtime() - lastSourceAt > SOURCE_PKG_MAX_AGE_MS) return null
        if (!isUsefulSourcePackage(pkg)) return null
        return pkg
    }

    /** 过滤自身、系统界面、输入法、桌面、相册 / 文件管理器 */
    private fun isUsefulSourcePackage(pkg: String): Boolean {
        if (pkg == packageName) return false
        if (pkg in SYSTEM_UI_PACKAGES || pkg in IGNORED_SOURCE_PACKAGES) return false
        if (pkg == imePackage) return false
        val lower = pkg.lowercase()
        // 兜底：任何 systemui 相关进程（如 MIUI 截图预览 miui.systemui.plugin）都不作为来源
        if (lower.contains("systemui")) return false
        if (lower.contains("launcher") || lower.contains(".home") || pkg.endsWith(".home")) return false
        return true
    }

    private fun shareShot(file: File) {
        val uri: Uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (e: Exception) {
            inFlight = false
            addEvent("生成分享链接失败: ${e.javaClass.simpleName} ${e.message}")
            return
        }

        val popup = PermissionChecks.backgroundPopup(this)
        if (popup.level == PermissionChecks.Level.BAD || popup.level == PermissionChecks.Level.WARN) {
            addEvent("权限检查：后台弹出界面 ${popup.text}，拉起记账 App 可能被系统拦截")
        }

        val target = AppPrefs.getTargetPackage(this).trim()
        // 默认关闭：只有用户在设置里开启「附带来源应用」时才带包名
        val sourcePackage =
            if (AppPrefs.isSourcePackageEnabled(this)) currentSourcePackage() else null
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (sourcePackage != null) putExtra(EXTRA_SOURCE_PACKAGE, sourcePackage)
            clipData = ClipData.newRawUri("screenshot", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (target.isNotEmpty()) setPackage(target)
        }
        try {
            if (target.isNotEmpty()) {
                startActivity(send)
                addEvent(
                    "已发送给 $target: ${file.name}（${file.length() / 1024} KB）" +
                        (sourcePackage?.let { " 来源=$it" } ?: "")
                )
                scheduleLaunchVerify(file.name, target)
            } else {
                val chooser = Intent.createChooser(send, "选择记账应用").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(chooser)
                addEvent("已弹出记账应用选择器: ${file.name}（${file.length() / 1024} KB）")
            }
        } catch (e: Exception) {
            addEvent("未找到记账应用（${target.ifEmpty { "未设置" }}）或启动失败: ${e.javaClass.simpleName}")
            toast("未找到记账应用，或后台弹出被拦截")
        } finally {
            inFlight = false
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 跳转确认：4 秒后检查目标包是否到了前台
    // ═══════════════════════════════════════════════════════════

    private fun scheduleLaunchVerify(desc: String, expectedPkg: String?) {
        val target = expectedPkg?.trim().orEmpty()
        if (target.isEmpty()) return
        val token = launchToken
        mainHandler.postDelayed({
            if (token != launchToken) return@postDelayed
            val current = lastForegroundPkg
            if (current == target) {
                addEvent("跳转已确认：目标界面出现($target)")
            } else {
                addEvent(
                    "未检测到目标界面($target)，当前前台=${current.ifEmpty { "未知" }}：" +
                            "可能被「后台弹出界面」权限拦截，或目标 App 未处理该入口（$desc）"
                )
            }
        }, LAUNCH_VERIFY_MS)
    }

    private fun toast(text: String) {
        try {
            mainHandler.post {
                Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
        }
    }
}
