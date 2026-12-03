package com.example.chartbot

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Api {
    /** owner/repo/branch - the build workflow replaces this with the real repository. */
    const val REPO_PATH = "VijinKumar/QuotexSignals/main"

    private val parts: List<String> get() = REPO_PATH.split("/")
    val repo: String get() = parts[0] + "/" + parts[1]
    val branch: String get() = parts[2]

    fun raw(path: String): String =
        "https://raw.githubusercontent.com/$REPO_PATH/$path?t=${System.currentTimeMillis()}"

    fun get(url: String, token: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 10000
        if (token != null) {
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Reads a repo file as JSON. With a token it uses the contents API (always fresh); otherwise the cached raw URL. */
    fun readJson(path: String, token: String?): JSONObject {
        if (!token.isNullOrEmpty()) {
            val meta = JSONObject(get("https://api.github.com/repos/$repo/contents/$path?ref=$branch", token))
            val txt = String(Base64.decode(meta.getString("content").replace("\n", ""), Base64.DEFAULT))
            return JSONObject(txt)
        }
        return JSONObject(get(raw(path)))
    }

    /** Writes signal-bot/control.json through the GitHub contents API (needs a token with Contents: read & write). */
    fun writeControl(token: String, ctl: JSONObject) {
        val api = "https://api.github.com/repos/$repo/contents/signal-bot/control.json"
        val sha = JSONObject(get("$api?ref=$branch", token)).getString("sha")
        val body = JSONObject()
            .put("message", "app control [skip ci]")
            .put("content", Base64.encodeToString(ctl.toString(2).toByteArray(), Base64.NO_WRAP))
            .put("sha", sha)
            .put("branch", branch)
        val c = URL(api).openConnection() as HttpURLConnection
        c.requestMethod = "PUT"
        c.doOutput = true
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
        } finally {
            c.disconnect()
        }
    }
}
