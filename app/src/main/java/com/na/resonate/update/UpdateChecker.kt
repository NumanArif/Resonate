package com.na.resonate.update

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import java.io.IOException
import java.io.InputStream
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.schabi.newpipe.BuildConfig

object UpdateChecker {
    private const val MAX_REDIRECTS = 5
    private const val MANIFEST_ASSET = "update.json"
    private const val MAX_JSON_BYTES = 256 * 1024L

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun isTrustedUrl(url: String): Boolean {
        val parsed = Request.Builder().url(url).build().url
        if (!parsed.isHttps) return false
        val host = parsed.host
        return host == "api.github.com" ||
            host == "github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    @Throws(IOException::class)
    fun open(url: String, accept: String? = null): Response {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            if (!isTrustedUrl(current)) throw IOException("Untrusted host")
            val builder = Request.Builder().url(current)
            if (accept != null) builder.header("Accept", accept)
            val response = client.newCall(builder.build()).execute()
            if (response.isRedirect) {
                val location = response.header("Location")
                response.close()
                current = response.request.url.resolve(location ?: throw IOException("Bad redirect"))
                    ?.toString() ?: throw IOException("Bad redirect")
            } else {
                if (!response.isSuccessful) {
                    response.close()
                    throw IOException("HTTP ${response.code}")
                }
                return response
            }
        }
        throw IOException("Too many redirects")
    }

    private fun readJson(url: String, accept: String?): JsonObject {
        open(url, accept).use { response ->
            val body = response.body
            if (body.contentLength() > MAX_JSON_BYTES) throw IOException("Response too large")
            val stream: InputStream = body.byteStream()
            return JsonParser.`object`().from(stream)
        }
    }

    @Throws(IOException::class)
    fun fetchLatest(): ReleaseInfo? {
        val release = readJson(
            "https://api.github.com/repos/${BuildConfig.RESONATE_UPDATE_REPO}/releases/latest",
            "application/vnd.github+json"
        )
        val assets = release.getArray("assets")
        val urls = HashMap<String, String>()
        for (i in 0 until assets.size) {
            val asset = assets.getObject(i)
            urls[asset.getString("name")] = asset.getString("browser_download_url")
        }
        val manifestUrl = urls[MANIFEST_ASSET] ?: return null
        val manifest = readJson(manifestUrl, null)
        val apkName = manifest.getString("apk")
        val apkUrl = urls[apkName] ?: return null
        val sha256 = manifest.getString("sha256").lowercase()
        if (!sha256.matches(Regex("[0-9a-f]{64}"))) return null
        return ReleaseInfo(
            versionCode = manifest.getInt("versionCode"),
            versionName = manifest.getString("versionName"),
            apkUrl = apkUrl,
            sha256 = sha256
        )
    }

    fun isNewer(info: ReleaseInfo) = info.versionCode > BuildConfig.VERSION_CODE
}
