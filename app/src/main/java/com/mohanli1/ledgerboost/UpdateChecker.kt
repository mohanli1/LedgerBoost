package com.mohanli1.ledgerboost

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 开源仓库与版本信息（推送仓库后请保持地址一致） */
object AboutInfo {
    const val VERSION_FALLBACK = "1.0.8"
    const val REPO_URL = "https://github.com/mohanli1/LedgerBoost"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"
    const val REPO_LABEL = "github.com/mohanli1/LedgerBoost"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/mohanli1/LedgerBoost/releases/latest"

    internal fun latestReleaseApi() = LATEST_RELEASE_API
}

sealed class UpdateResult {
    data class Newer(val version: String, val url: String) : UpdateResult()
    data object Latest : UpdateResult()
    data class Failed(val reason: String) : UpdateResult()
}

/** 通过 GitHub Releases 检查新版本，不依赖第三方服务 */
object UpdateChecker {

    fun currentVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
            ?: AboutInfo.VERSION_FALLBACK
    } catch (_: Throwable) {
        AboutInfo.VERSION_FALLBACK
    }

    fun check(context: Context): UpdateResult {
        return try {
            val conn = (URL(AboutInfo.latestReleaseApi()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "LedgerBoost/${currentVersion(context)}")
            }
            try {
                val code = conn.responseCode
                if (code == 404) return UpdateResult.Failed("仓库还没有发布 Release")
                if (code != 200) return UpdateResult.Failed("HTTP $code")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim().removePrefix("v")
                val url = json.optString("html_url").ifBlank { AboutInfo.RELEASES_URL }
                when {
                    tag.isBlank() -> UpdateResult.Failed("Release 信息不完整")
                    isNewer(tag, currentVersion(context)) -> UpdateResult.Newer(tag, url)
                    else -> UpdateResult.Latest
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: java.net.UnknownHostException) {
            UpdateResult.Failed("无法连接网络")
        } catch (_: java.net.SocketTimeoutException) {
            UpdateResult.Failed("连接超时")
        } catch (_: Exception) {
            UpdateResult.Failed("网络不可用")
        }
    }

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
