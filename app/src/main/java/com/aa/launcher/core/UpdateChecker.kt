package com.aa.launcher.core

import android.os.SystemClock
import com.aa.launcher.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * アップデートの確認。このプロジェクトの GitHub Releases にある最新の公開版 (下書きとプレリリースは除く) と、
 * 入っている版の番号を比べる。確認するのは設定の「バージョン」「アップデート」を開いたときだけで、
 * 送るのは GitHub への問い合わせ (版番号を読むだけ) だけ。個人の情報は何も送らない。
 */
object UpdateChecker {
    const val REPOSITORY = "Plpp555/liquid-OS-Android-launcher"
    const val RELEASES_URL = "https://github.com/$REPOSITORY/releases"
    private const val LATEST_API = "https://api.github.com/repos/$REPOSITORY/releases/latest"

    /** 同じ結果を使い回す時間。画面を行き来するたびに問い合わせない。 */
    private const val CACHE_MS = 10 * 60_000L

    sealed interface State {
        data object Idle : State
        data object Checking : State

        /** 最新。[latest] は Releases の最新の版 (まだ公開版がなければ null)。 */
        data class Latest(val latest: String?) : State

        /** 新しい公開版がある。[url] はその版のページ。 */
        data class Available(val version: String, val url: String, val notes: String, val date: String?) : State

        data object Failed : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()
    private var checkedAt = 0L

    /** 入っている版の番号 (テスト版・Island 版の接尾辞を除いたもの)。 */
    val currentVersion: String get() = BuildConfig.VERSION_NAME.substringBefore('-')

    /** 確認する。[force] が false なら、少し前の結果があればそれを使う。 */
    suspend fun check(force: Boolean = false): Unit = mutex.withLock {
        val now = SystemClock.elapsedRealtime()
        val last = _state.value
        val fresh = (last is State.Latest || last is State.Available) && now - checkedAt < CACHE_MS
        if (!force && fresh) return@withLock
        _state.value = State.Checking
        val result = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrDefault(State.Failed) }
        if (result !is State.Failed) checkedAt = SystemClock.elapsedRealtime()
        _state.value = result
    }

    private fun fetch(): State {
        val connection = URL(LATEST_API).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "LiqLass-Launcher-update-check")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return State.Latest(null) // まだ公開版がない
                else -> return State.Failed
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val latest = json.text("tag_name").trim().removePrefix("v").removePrefix("V")
            if (parse(latest) == null) return State.Failed
            if (!isNewer(latest, currentVersion)) return State.Latest(latest)
            // 開く先は GitHub のページだけにする (想定外の URL が返っても Releases の一覧を開く)
            val url = json.text("html_url").takeIf { it.startsWith("https://github.com/$REPOSITORY/") } ?: RELEASES_URL
            return State.Available(
                version = latest,
                url = url,
                notes = cleanNotes(json.text("body")),
                date = json.text("published_at").takeIf { it.length >= 10 }?.take(10),
            )
        } finally {
            connection.disconnect()
        }
    }

    /** JSON の文字列 (null や無いときは空)。 */
    private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

    /** "1.2.3" → [1, 2, 3]。数字でなければ null。 */
    private fun parse(version: String): List<Int>? {
        val parts = version.split('.')
        if (parts.isEmpty() || parts.size > 4) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /** [latest] が [current] より新しいか (足りない桁は 0)。 */
    internal fun isNewer(latest: String, current: String): Boolean {
        val a = parse(latest) ?: return false
        val b = parse(current) ?: return true
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** リリースの本文 (Markdown) を、画面に出せる素の文章にする。長すぎるときは切る。 */
    private fun cleanNotes(body: String): String {
        val text = body.replace("\r\n", "\n")
            .lines()
            .joinToString("\n") { line ->
                line.trimEnd()
                    .replace(Regex("^#{1,6}\\s*"), "")
                    .replace(Regex("^\\s*[-*]\\s+"), "• ")
                    .replace("**", "")
                    .replace("`", "")
            }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (text.length > 2000) text.take(2000).trimEnd() + "…" else text
    }
}
