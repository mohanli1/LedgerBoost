package com.mohanli1.ledgerboost

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Base64
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.ShizukuBinderWrapper
import java.util.concurrent.TimeUnit

/**
 * 保活核心：
 *  - Root 方式：su 启动一个脱离 App 的 shell 守护脚本，每 10 秒检查无障碍是否还在，
 *    不在就重新写入 Settings.Secure 并让系统重新绑定服务。
 *  - Shizuku 方式：以 shell(uid 2000) 身份执行同样的脚本和一次性修复。
 *
 * 所有方法都会阻塞执行，请放到 IO 线程调用。
 */
object KeepAlive {

    const val COMPONENT =
        "com.mohanli1.ledgerboost/com.mohanli1.ledgerboost.LedgerAccessibilityService"

    private const val GUARD_PATH = "/data/local/tmp/ledgerboost_guard.sh"
    private const val SETTINGS = "/system/bin/settings"

    data class ShellResult(val code: Int, val out: String)

    data class GuardResult(
        val ok: Boolean,
        val mode: String,   // "root" / "shizuku" / ""
        val message: String
    )

    @Volatile
    private var shizukuGuardProcess: IRemoteProcess? = null

    // ═══════════════════════════════════════════════════════════
    // 状态检测
    // ═══════════════════════════════════════════════════════════

    /** Shizuku / MonetSU 通用：binder 已连接即可 */
    fun isShizukuAlive(): Boolean = Privilege.isAlive()

    @Volatile
    private var probeOk = false

    @Volatile
    private var probeAt = 0L

    /**
     * 授权是否真正可用。
     * 先看 API 结果；若 API 说未授权但 binder 还活着，就实际试跑一条命令做探针，
     * 避免 MonetSU / Shizuku 授权记录不同步时「显示未授权但其实能用」。
     */
    fun isShizukuGranted(): Boolean {
        if (Privilege.isGranted()) {
            probeOk = true
            probeAt = SystemClock.elapsedRealtime()
            return true
        }
        return probeShizuku(false)
    }

    /** 探针：binder 活着时实际执行 echo，成功就认为有权限（12 秒缓存，避免频繁起进程） */
    fun probeShizuku(force: Boolean): Boolean {
        if (!Privilege.isAlive()) {
            probeOk = false
            probeAt = 0L
            return false
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && probeAt != 0L && now - probeAt < 12_000L) return probeOk
        val r = runShizukuRaw("echo ledgerboost_ok", 2500L)
        probeOk = r.code == 0 && r.out.contains("ledgerboost_ok")
        probeAt = now
        return probeOk
    }

    /** 授权诊断文本（写入日志用） */
    fun shizukuDiagnostics(): String {
        val probe = probeShizuku(true)
        return "授权诊断：${Privilege.diagnose()}，执行探针=${if (probe) "可用" else "不可用"}"
    }

    fun requestShizukuPermission(requestCode: Int) = Privilege.requestPermission(requestCode)

    fun hasRoot(): Boolean = try {
        val r = runRoot("id -u", 5000)
        r.code == 0 && r.out.trim() == "0"
    } catch (_: Throwable) {
        false
    }

    // ═══════════════════════════════════════════════════════════
    // 执行命令
    // ═══════════════════════════════════════════════════════════

    private fun runRoot(cmd: String, timeoutMs: Long): ShellResult {
        return try {
            val process = ProcessBuilder("su", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val out = StringBuilder()
            val reader = Thread {
                try {
                    process.inputStream.bufferedReader().use { r ->
                        out.append(r.readText())
                    }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }
            reader.start()
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroy()
                return ShellResult(-1, out.toString().trim() + "\n(timeout)")
            }
            reader.join(500)
            ShellResult(process.exitValue(), out.toString().trim())
        } catch (t: Throwable) {
            ShellResult(-1, t.message ?: "su 不可用")
        }
    }

    private fun runShizuku(cmd: String): ShellResult = runShizukuRaw(cmd, 8000L)

    /** 通过 binder 直接执行命令；不检查 API 授权缓存，是否允许由服务端决定 */
    private fun runShizukuRaw(cmd: String, timeoutMs: Long): ShellResult {
        if (!Privilege.isAlive()) return ShellResult(-1, "Shizuku / MonetSU binder 未连接")
        return try {
            val binder = Privilege.getBinder() ?: return ShellResult(-1, "Shizuku / MonetSU binder 不可用")
            val service = IShizukuService.Stub.asInterface(ShizukuBinderWrapper(binder))
            val proc = service.newProcess(arrayOf("sh", "-c", cmd), null, null)
            val input = ParcelFileDescriptor.AutoCloseInputStream(proc.getInputStream())
            val error = ParcelFileDescriptor.AutoCloseInputStream(proc.getErrorStream())
            val outSb = StringBuilder()
            val errSb = StringBuilder()
            val t1 = Thread {
                try {
                    input.bufferedReader().use { r -> outSb.append(r.readText()) }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }
            val t2 = Thread {
                try {
                    error.bufferedReader().use { r -> errSb.append(r.readText()) }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }
            t1.start()
            t2.start()
            var code = -1
            val waiter = Thread {
                try {
                    code = proc.waitFor()
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true }
            waiter.start()
            waiter.join(timeoutMs)
            if (waiter.isAlive) {
                try { proc.destroy() } catch (_: Throwable) {}
                code = -1
            }
            t1.join(800)
            t2.join(800)
            val text = outSb.toString().ifBlank { errSb.toString() }
            ShellResult(code, text.trim())
        } catch (t: Throwable) {
            ShellResult(-1, t.message ?: "Shizuku 执行失败")
        }
    }

    /** 优先 root，其次 shizuku */
    private fun exec(cmd: String): ShellResult {
        return when {
            hasRoot() -> runRoot(cmd, 10000)
            isShizukuGranted() -> runShizuku(cmd)
            else -> ShellResult(-1, "未获取 Root 或 Shizuku 授权")
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 脚本
    // ═══════════════════════════════════════════════════════════

    /** 用 § 代替 $，避免 Kotlin 字符串模板干扰 shell 变量 */
    private val guardScript: String
        get() = """
            #!/system/bin/sh
            COMP="$COMPONENT"
            PIDFILE="/data/local/tmp/ledgerboost_guard_§(id -u).pid"
            if [ -f "§PIDFILE" ]; then
              OLD=§(cat "§PIDFILE" 2>/dev/null)
              if [ -n "§OLD" ] && kill -0 "§OLD" 2>/dev/null; then
                exit 0
              fi
            fi
            echo §§ > "§PIDFILE"
            while true; do
              CUR=§($SETTINGS get secure enabled_accessibility_services 2>/dev/null)
              case "§CUR" in
                *"§COMP"*) ;;
                *)
                  if [ -z "§CUR" ] || [ "§CUR" = "null" ]; then
                    $SETTINGS put secure enabled_accessibility_services "§COMP" >/dev/null 2>&1
                  else
                    $SETTINGS put secure enabled_accessibility_services "§CUR:§COMP" >/dev/null 2>&1
                  fi
                  ;;
              esac
              EN=§($SETTINGS get secure accessibility_enabled 2>/dev/null)
              if [ "§EN" != "1" ]; then
                $SETTINGS put secure accessibility_enabled 1 >/dev/null 2>&1
              fi
              sleep 10
            done
        """.trimIndent().replace("§", "$") + "\n"

    private val repairScript: String
        get() = """
            COMP="$COMPONENT"
            CUR=§($SETTINGS get secure enabled_accessibility_services 2>/dev/null)
            case "§CUR" in
              *"§COMP"*) ;;
              *)
                if [ -z "§CUR" ] || [ "§CUR" = "null" ]; then
                  $SETTINGS put secure enabled_accessibility_services "§COMP"
                else
                  $SETTINGS put secure enabled_accessibility_services "§CUR:§COMP"
                fi
                ;;
            esac
            $SETTINGS put secure accessibility_enabled 1
            echo OK
        """.trimIndent().replace("§", "$") + "\n"

    private fun b64(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun writeScriptCmd(script: String): String =
        "echo '${b64(script)}' | base64 -d > $GUARD_PATH && chmod 755 $GUARD_PATH"

    private fun runScriptCmd(script: String): String =
        "echo '${b64(script)}' | base64 -d | sh"

    // ═══════════════════════════════════════════════════════════
    // 对外功能
    // ═══════════════════════════════════════════════════════════

    /** 用 shell 给指定包授予 WRITE_SECURE_SETTINGS（Like记账 高级保活接口需要） */
    fun grantWriteSecureSettings(pkg: String): ShellResult {
        val safe = pkg.replace(Regex("[^A-Za-z0-9._]"), "")
        if (safe.isEmpty()) return ShellResult(-1, "包名无效")
        return exec("pm grant $safe android.permission.WRITE_SECURE_SETTINGS")
    }

    /** 查询指定包是否已授予 WRITE_SECURE_SETTINGS */
    fun hasWriteSecureSettings(pkg: String): Boolean {
        val safe = pkg.replace(Regex("[^A-Za-z0-9._]"), "")
        if (safe.isEmpty()) return false
        val r = exec("dumpsys package $safe | grep WRITE_SECURE_SETTINGS")
        return r.code == 0 && r.out.contains("granted=true")
    }

    /** 一次性修复：重新把本服务写进已启用的无障碍列表 */
    fun repair(): ShellResult = exec(runScriptCmd(repairScript))

    /** 启动后台守护：优先 root，其次 Shizuku */
    fun startGuard(): GuardResult {
        // 先清理旧守护，保证新脚本生效
        stopGuardInternal()

        if (hasRoot()) {
            val startPart = "if command -v setsid >/dev/null 2>&1; then " +
                "(setsid sh $GUARD_PATH >/dev/null 2>&1 </dev/null &); " +
                "else (sh $GUARD_PATH >/dev/null 2>&1 </dev/null &); fi"
            val cmd = writeScriptCmd(guardScript) + " && " + startPart + " ; echo STARTED"
            val r = runRoot(cmd, 10000)
            val ok = r.code == 0 && r.out.contains("STARTED")
            return GuardResult(ok, if (ok) "root" else "", r.out.ifBlank { "root 启动失败" })
        }

        if (isShizukuGranted()) {
            val w = runShizuku(writeScriptCmd(guardScript))
            if (w.code != 0) {
                return GuardResult(false, "", "写入守护脚本失败: ${w.out}")
            }
            return try {
                val binder = Privilege.getBinder()
                    ?: return GuardResult(false, "", "Shizuku / MonetSU binder 不可用")
                val service = IShizukuService.Stub.asInterface(ShizukuBinderWrapper(binder))
                shizukuGuardProcess = service.newProcess(
                    arrayOf("sh", GUARD_PATH), null, null
                )
                GuardResult(true, "shizuku", "Shizuku 守护已启动")
            } catch (t: Throwable) {
                GuardResult(false, "", "Shizuku 启动失败: ${t.message}")
            }
        }

        return GuardResult(false, "", "未获取 Root 或 Shizuku 授权")
    }

    /** 停止后台守护 */
    fun stopGuard(): ShellResult {
        val r = stopGuardInternal()
        try {
            shizukuGuardProcess?.destroy()
        } catch (_: Throwable) {
        }
        shizukuGuardProcess = null
        return r
    }

    private fun stopGuardInternal(): ShellResult {
        val killCmd = "for f in /data/local/tmp/ledgerboost_guard_*.pid; do " +
            "[ -f \"\$f\" ] || continue; " +
            "kill \$(cat \"\$f\" 2>/dev/null) 2>/dev/null; rm -f \"\$f\" 2>/dev/null; " +
            "done; pkill -f ledgerboost_guard.sh 2>/dev/null; echo STOPPED"
        return exec(killCmd)
    }

    /** 当前是否有守护进程存活 */
    fun isGuardRunning(): Boolean {
        val cmd = "for f in /data/local/tmp/ledgerboost_guard_*.pid; do " +
            "[ -f \"\$f\" ] || continue; " +
            "p=\$(cat \"\$f\" 2>/dev/null); " +
            "[ -n \"\$p\" ] && kill -0 \"\$p\" 2>/dev/null && { echo RUNNING; exit 0; }; " +
            "done; echo STOPPED"
        return exec(cmd).out.contains("RUNNING")
    }
}
