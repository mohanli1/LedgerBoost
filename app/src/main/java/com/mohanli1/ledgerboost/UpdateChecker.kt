package com.mohanli1.ledgerboost

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 开源仓库与版本信息（仓库名需与 Gitee / GitHub 上保持一致） */
object AboutInfo {
    const val VERSION_FALLBACK = "1.2.10"
    const val REPO_URL = "https://github.com/mohanli1/LedgerBoost"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"
    const val REPO_LABEL = "github.com/mohanli1/LedgerBoost"

    /** 国内镜像（Gitee） */
    const val GITEE_URL = "https://gitee.com/mohanli1/LedgerBoost"
    const val GITEE_LABEL = "gitee.com/mohanli1/LedgerBoost"
    const val FEEDBACK_EMAIL = "mohanlii@qq.com"
    const val GITEE_ISSUES_URL = "$GITEE_URL/issues"
    private const val GITEE_TAG_PAGE = "$GITEE_URL/releases/tag"

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/mohanli1/LedgerBoost/releases/latest"
    private const val GITEE_LATEST_RELEASE_API =
        "https://gitee.com/api/v5/repos/mohanli1/LedgerBoost/releases/latest"

    internal fun latestReleaseApi() = LATEST_RELEASE_API
    internal fun giteeLatestReleaseApi() = GITEE_LATEST_RELEASE_API
    internal fun giteeTagPage(tag: String) = "$GITEE_TAG_PAGE/$tag"
}

/** 解析出的新版本信息：版本号、发布页、APK 附件地址、更新说明、来源、APK 的 SHA-256（发布说明中整行声明，缺失为 null） */
data class UpdateInfo(
    val version: String,
    val pageUrl: String,
    val apkUrl: String?,
    val notes: String,
    val source: String,
    val sha256: String? = null
)

sealed class UpdateResult {
    data class Newer(val info: UpdateInfo) : UpdateResult()
    data object Latest : UpdateResult()
    data class Failed(val reason: String) : UpdateResult()
}

/**
 * 通过 Gitee / GitHub Releases 检查新版本，不依赖第三方服务。
 * 优先查 Gitee（国内直连更稳），失败或没有 Release 时再回退到 GitHub。
 */
object UpdateChecker {

    fun currentVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
            ?: AboutInfo.VERSION_FALLBACK
    } catch (_: Throwable) {
        AboutInfo.VERSION_FALLBACK
    }

    fun check(context: Context): UpdateResult {
        val gitee = checkGitee(context)
        if (gitee !is UpdateResult.Failed) return gitee
        val github = checkGithub(context)
        if (github !is UpdateResult.Failed) return github
        return UpdateResult.Failed("${gitee.reason}；${github.reason}")
    }

    private fun checkGitee(context: Context): UpdateResult {
        return when (val f = fetchJson(AboutInfo.giteeLatestReleaseApi(), context, github = false)) {
            is Fetch.Err -> UpdateResult.Failed("Gitee：${f.reason}")
            is Fetch.Ok -> try {
                val json = JSONObject(f.body)
                val tag = json.optString("tag_name").trim()
                val page = AboutInfo.giteeTagPage(tag.ifBlank { "latest" })
                parseResult(json, tag, page, "Gitee", context)
            } catch (_: Exception) {
                UpdateResult.Failed("Gitee：数据解析失败")
            }
        }
    }

    private fun checkGithub(context: Context): UpdateResult {
        return when (val f = fetchJson(AboutInfo.latestReleaseApi(), context, github = true)) {
            is Fetch.Err -> UpdateResult.Failed("GitHub：${f.reason}")
            is Fetch.Ok -> try {
                val json = JSONObject(f.body)
                val tag = json.optString("tag_name").trim()
                val page = json.optString("html_url").ifBlank { AboutInfo.RELEASES_URL }
                parseResult(json, tag, page, "GitHub", context)
            } catch (_: Exception) {
                UpdateResult.Failed("GitHub：数据解析失败")
            }
        }
    }

    private fun parseResult(
        json: JSONObject,
        tagRaw: String,
        pageUrl: String,
        source: String,
        context: Context
    ): UpdateResult {
        val version = tagRaw.trim().removePrefix("v").removePrefix("V")
        if (version.isBlank()) return UpdateResult.Failed("Release 信息不完整")
        val body = json.optString("body")
        val notes = body.trim().take(1200)
        val info = UpdateInfo(
            version = version,
            pageUrl = pageUrl,
            apkUrl = pickApkAsset(json),
            notes = notes,
            source = source,
            sha256 = parseSha256(body)
        )
        return if (isNewer(version, currentVersion(context))) {
            UpdateResult.Newer(info)
        } else {
            UpdateResult.Latest
        }
    }

    /** 从 Release 的 assets 里找 APK 附件下载地址 */
    private fun pickApkAsset(json: JSONObject): String? {
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            val url = a.optString("browser_download_url")
            if (url.isNotBlank() && name.endsWith(".apk", ignoreCase = true)) return url
        }
        return null
    }

    private sealed class Fetch {
        data class Ok(val body: String) : Fetch()
        data class Err(val reason: String) : Fetch()
    }

    private fun fetchJson(url: String, context: Context, github: Boolean): Fetch {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty(
                    "Accept",
                    if (github) "application/vnd.github+json" else "application/json"
                )
                setRequestProperty("User-Agent", "LedgerBoost/${currentVersion(context)}")
            }
            try {
                val code = conn.responseCode
                if (code == 404) return Fetch.Err("仓库还没有发布 Release")
                if (code != 200) return Fetch.Err("HTTP $code")
                Fetch.Ok(conn.inputStream.bufferedReader().use { it.readText() })
            } finally {
                conn.disconnect()
            }
        } catch (_: java.net.UnknownHostException) {
            Fetch.Err("无法连接网络")
        } catch (_: java.net.SocketTimeoutException) {
            Fetch.Err("连接超时")
        } catch (_: Exception) {
            Fetch.Err("网络不可用")
        }
    }

    /**
     * 从 Release 正文解析 APK 的 SHA-256：只认整行 `SHA-256: <64 位 hex>`，
     * 避免误取正文里证书指纹等其他哈希；hex 大小写均可，统一转小写。缺失返回 null。
     */
    fun parseSha256(body: String): String? =
        Regex("""(?m)^SHA-256: ([0-9a-fA-F]{64})\s*$""")
            .find(body)?.groupValues?.get(1)?.lowercase()

    /** 比较 x.y.z 版本号，remote 更新时返回 true */
    fun isNewer(remote: String, current: String): Boolean {
        fun parse(v: String) = v.trim().removePrefix("v")
            .substringBefore("-")
            .split(".")
            .map { it.toIntOrNull() ?: 0 }
        val a = parse(remote)
        val b = parse(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
