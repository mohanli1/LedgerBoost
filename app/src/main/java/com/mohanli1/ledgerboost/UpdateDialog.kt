package com.mohanli1.ledgerboost

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 每次进程启动只自动检查一次更新，避免反复弹窗 */
object UpdateAutoCheck {
    @Volatile
    var checkedThisProcess: Boolean = false
}

/** 应用内下载与安装更新（APK 存在 cacheDir/updates/） */
object UpdateInstaller {
    private const val APK_MIME = "application/vnd.android.package-archive"

    private fun updatesDir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    /** 安装包按版本分文件，避免旧版本缓存被误当成新版本直接安装 */
    private fun apkFile(ctx: Context, version: String): File =
        File(updatesDir(ctx), "update-${version.trim()}.apk")

    fun hasDownloaded(ctx: Context, version: String): Boolean = try {
        val f = apkFile(ctx, version)
        f.exists() && f.length() > 0
    } catch (_: Exception) {
        false
    }

    /** 清除所有已下载的安装包（含旧版本遗留的 update.apk） */
    fun clearCache(ctx: Context) {
        try {
            updatesDir(ctx).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    fun canInstall(ctx: Context): Boolean = try {
        ctx.packageManager.canRequestPackageInstalls()
    } catch (_: Exception) {
        true
    }

    fun openInstallPermission(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(ctx, "无法打开安装权限设置", Toast.LENGTH_LONG).show()
        }
    }

    /** 计算文件 SHA-256（小写 hex），读取失败返回 null */
    fun sha256Of(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        null
    }

    /** 校验文件哈希与发布说明声明一致；声明缺失或不一致均视为不通过 */
    fun verifySha256(file: File, expectedSha256: String?): Boolean {
        if (expectedSha256.isNullOrBlank()) return false
        return sha256Of(file)?.equals(expectedSha256.trim(), ignoreCase = true) == true
    }

    /** 下载 APK 到应用缓存目录并校验 SHA-256；onProgress 在主线程回调 0..100 */
    fun download(
        ctx: Context,
        url: String,
        version: String,
        expectedSha256: String?,
        onProgress: (Int) -> Unit
    ): File {
        var target = URL(url)
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (target.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 LedgerBoost/${UpdateChecker.currentVersion(ctx)}"
                )
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("下载重定向无效")
                if (++redirects > 5) throw IllegalStateException("重定向次数过多")
                target = URL(target, location)
                continue
            }
            if (code != 200) {
                conn.disconnect()
                throw IllegalStateException("下载失败（HTTP $code）")
            }
            break
        }
        val total = conn.contentLengthLong
        val dest = apkFile(ctx, version)
        val part = File(dest.parentFile, dest.name + ".part")
        var written = 0L
        var lastPct = -1
        try {
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        written += n
                        if (total > 0) {
                            val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { part.delete() }
            throw e
        } finally {
            conn.disconnect()
        }
        if (written <= 0L) {
            runCatching { part.delete() }
            throw IllegalStateException("下载内容为空")
        }
        if (!verifySha256(part, expectedSha256)) {
            runCatching { part.delete() }
            throw IllegalStateException("安装包校验失败（SHA-256 不一致），已删除，请重试或改用浏览器下载")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
        onProgress(100)
        return dest
    }

    /** 调起系统安装器；安装前复验缓存包 SHA-256；没有安装未知应用权限时会先跳到授权页 */
    fun install(ctx: Context, version: String, expectedSha256: String?): Boolean {
        val file = apkFile(ctx, version)
        if (!file.exists() || file.length() == 0L) return false
        if (!verifySha256(file, expectedSha256)) {
            runCatching { file.delete() }
            Toast.makeText(ctx, "安装包校验失败（SHA-256 不一致），已删除缓存，请重新下载", Toast.LENGTH_LONG).show()
            return false
        }
        if (!canInstall(ctx)) {
            Toast.makeText(ctx, "请先允许「安装未知应用」，返回后再点安装", Toast.LENGTH_LONG).show()
            openInstallPermission(ctx)
            return false
        }
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                clipData = android.content.ClipData.newRawUri("update", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            Toast.makeText(ctx, "无法打开系统安装器", Toast.LENGTH_LONG).show()
            false
        }
    }
}

/** 更新弹窗：只提示，不自动下载；可选浏览器打开下载页或 App 内下载并安装 */
@Composable
fun UpdateDialog(
    info: UpdateInfo,
    currentVersion: String,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var downloading by remember { mutableStateOf(false) }
    var percent by remember { mutableStateOf(0) }
    var downloaded by remember { mutableStateOf(UpdateInstaller.hasDownloaded(ctx, info.version)) }
    var installingHint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    val primary = MiuixTheme.colorScheme.primary
    val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val surface = MiuixTheme.colorScheme.surface
    val errColor = Color(0xFFFF3B30)

    fun openBrowser() {
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(info.pageUrl))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(ctx, "没有可打开链接的浏览器，可直接用 App 内下载", Toast.LENGTH_LONG).show()
        }
    }

    fun startInApp() {
        if (downloading) return
        installingHint = ""
        // 发布说明没有声明 SHA-256 时不走应用内安装，避免装上无法校验的安装包
        if (info.sha256.isNullOrBlank()) {
            error = "该版本未提供 SHA-256 校验值，为安全起见请改用「浏览器下载」到发布页获取安装包"
            return
        }
        // 同一版本已下载过（比如授权安装权限后返回）直接安装，安装前会复验哈希
        if (downloaded && UpdateInstaller.hasDownloaded(ctx, info.version)) {
            error = ""
            if (UpdateInstaller.install(ctx, info.version, info.sha256)) {
                installingHint = "已打开系统安装器，按提示覆盖安装即可"
            } else {
                downloaded = UpdateInstaller.hasDownloaded(ctx, info.version)
            }
            return
        }
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            error = "该版本没有找到 APK 附件，请改用「浏览器下载」到发布页选择安装包"
            return
        }
        error = ""
        UpdateInstaller.clearCache(ctx)
        downloading = true
        percent = 0
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    UpdateInstaller.download(ctx, url, info.version, info.sha256) { p ->
                        mainHandler.post {
                            percent = p
                        }
                    }
                }
                downloading = false
                downloaded = true
                if (UpdateInstaller.install(ctx, info.version, info.sha256)) {
                    installingHint = "下载完成，已打开系统安装器"
                } else {
                    installingHint = "已下载完成。允许安装权限后返回，再点「安装更新」"
                }
            } catch (e: Exception) {
                downloading = false
                error = e.message?.takeIf { it.isNotBlank() } ?: "下载失败，请重试或改用浏览器下载"
            }
        }
    }

    /** 清除缓存并重新下载当前版本安装包 */
    fun redownload() {
        if (downloading) return
        UpdateInstaller.clearCache(ctx)
        downloaded = false
        error = ""
        installingHint = ""
        startInApp()
    }

    Dialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(surface)
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Text(
                text = "发现新版本",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "v${info.version}",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "当前 v$currentVersion · 更新来源 ${info.source}",
                fontSize = 12.sp,
                color = summaryColor
            )

            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = info.notes,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                }
            }

            if (downloading) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(primary)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "正在下载安装包… $percent%",
                    fontSize = 12.sp,
                    color = summaryColor
                )
            }

            if (installingHint.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = installingHint,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = AboutOkColor
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = error,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = errColor
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UpdatePillButton(
                    text = "浏览器下载",
                    primary = false,
                    onClick = { openBrowser() },
                    modifier = Modifier.weight(1f)
                )
                UpdatePillButton(
                    text = when {
                        downloading -> "下载中 $percent%"
                        downloaded -> "安装更新"
                        else -> "App 内下载"
                    },
                    primary = true,
                    enabled = !downloading,
                    onClick = { startInApp() },
                    modifier = Modifier.weight(1f)
                )
            }
            if (downloaded && !downloading) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "重新下载安装包",
                    fontSize = 13.sp,
                    color = primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { redownload() }
                        .padding(vertical = 8.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (downloading) "下载中，请稍候…" else "稍后再说",
                fontSize = 13.sp,
                color = summaryColor,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !downloading) { onDismiss() }
                    .padding(vertical = 8.dp)
            )
        }
    }
}

private val AboutOkColor = Color(0xFF34C759)

@Composable
private fun UpdatePillButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    primary && enabled -> MiuixTheme.colorScheme.primary
                    primary -> MiuixTheme.colorScheme.primary.copy(alpha = 0.4f)
                    else -> MiuixTheme.colorScheme.surfaceContainerHigh
                }
            )
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) Color.White else MiuixTheme.colorScheme.onSurface
        )
    }
}
