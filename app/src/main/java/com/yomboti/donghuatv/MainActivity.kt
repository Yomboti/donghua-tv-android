package com.yomboti.donghuatv

import android.app.Activity
import android.content.Intent
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max

// ---------- Modelo (mismo catálogo que la web) ----------
data class SeriesItem(
    val t: String, val sd: String, val md: String,
    val sdLe: Int, val mdLe: Int
) {
    val le: Int get() = max(sdLe, mdLe)
    val both: Boolean get() = sd.isNotEmpty() && md.isNotEmpty()
}

// ---------- Paleta TV ----------
val Bg = Color(0xFF07070F)
val Panel = Color(0xFF12121E)
val Panel2 = Color(0xFF1A1A2B)
val Line = Color(0xFF2A2A3F)
val Txt = Color(0xFFF2F2F7)
val Mut = Color(0xFF9A9AB0)
val Acc = Color(0xFFFF4D6D)
val Acc2 = Color(0xFF7C5CFF)

val GRADS = listOf(
    listOf(Color(0xFFFF4D6D), Color(0xFF7C5CFF)),
    listOf(Color(0xFFFFB347), Color(0xFFFF4D6D)),
    listOf(Color(0xFF11998E), Color(0xFF38EF7D)),
    listOf(Color(0xFF4776E6), Color(0xFF8E54E9)),
    listOf(Color(0xFFFC4A1A), Color(0xFFF7B733)),
    listOf(Color(0xFF00C9FF), Color(0xFF92FE9D)),
    listOf(Color(0xFF8E2DE2), Color(0xFFFF6A00)),
    listOf(Color(0xFF2193B0), Color(0xFF6DD5ED))
)

fun emojiFor(t: String): String {
    val x = t.lowercase()
    return when {
        "dragon" in x -> "🐉"
        "star" in x || "space" in x -> "🌌"
        "sword" in x || "blade" in x -> "⚔️"
        "demon" in x -> "😈"
        "god" in x || "king" in x -> "👑"
        "martial" in x -> "🥋"
        "magic" in x -> "🪄"
        "love" in x -> "💞"
        "immortal" in x -> "♾️"
        "movie" in x || "película" in x -> "🎬"
        else -> "📺"
    }
}

// ---------- Búsqueda difusa (mismo motor que la web) ----------
fun normStr(x: String): String {
    val lowered = x.lowercase()
    val decomposed = java.text.Normalizer.normalize(lowered, java.text.Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ")
        .trim().replace(Regex("\\s+"), " ")
}

fun lev(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var prev = IntArray(b.length + 1) { it }
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
        cur[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
        }
        val tmp = prev; prev = cur; cur = tmp
    }
    return prev[b.length]
}

fun tokenFuzzy(q: String, toks: List<String>): Int {
    var best = 999
    for (w in toks) {
        if (w.startsWith(q)) return 0
        if (w.contains(q)) return 1
        val d = lev(q, w); if (d < best) best = d
        if (w.length > 3) {
            val d2 = lev(q, w.take(max(3, q.length))); if (d2 < best) best = d2
        }
    }
    return best
}

fun fuzzyScore(query: String, title: String): Int {
    val q = normStr(query); val t = normStr(title)
    if (q.isEmpty()) return 0
    if (t.contains(q)) return 100
    val qs = q.replace(" ", ""); val ts = t.replace(" ", "")
    if (ts.contains(qs)) return 98
    val qt = q.split(" ").filter { it.length >= 2 }
    if (qt.isEmpty()) return 0
    val tt = t.split(" ")
    var ok = 0
    for (w in qt) {
        val d = tokenFuzzy(w, tt)
        val lim = when { w.length <= 4 -> 1; w.length <= 7 -> 2; else -> 3 }
        if (d <= lim || tt.any { it.contains(w) }) ok++
    }
    var score = 0
    if (ok == qt.size && ok > 0) score = maxOf(score, 85 - ok)
    if (ok > 0) score = maxOf(score, 40 + (40 * ok / qt.size))
    // subsecuencia
    var i = 0
    for (ch in ts) { if (i < qs.length && ch == qs[i]) i++ }
    if (i == qs.length) score = maxOf(score, 30)
    val dw = lev(qs, ts)
    if (dw <= max(2, qs.length / 3)) score = maxOf(score, 95 - dw * 5)
    return score
}


// Orden de servidores probado: primero los que responden 200, VOE (403) al final.
fun hostOf(u: String): String {
    val h = u.removePrefix("https://").removePrefix("http://")
    return h.substringBefore("/").substringBefore("?")
}
fun serverLabel(u: String): String {
    val h = hostOf(u).lowercase()
    return when {
        "ok.ru" in h || "odnoklassniki" in h -> "OK.ru"
        "rumble" in h -> "Rumble"
        "dailymotion" in h -> "Dailymotion"
        "embedwish" in h || "streamwish" in h || "wish" in h -> "EmbedWish"
        "bysekoze" in h || "filemoon" in h || "fmoon" in h -> "Filemoon"
        "morencius" in h -> "Morencius"
        "voe" in h -> "VOE"
        else -> h
    }
}
fun serverRank(u: String): Int {
    val h = hostOf(u).lowercase()
    return when {
        h.contains("ok.ru") || h.contains("odnoklassniki") -> 0
        h.contains("rumble") -> 1
        h.contains("dailymotion") -> 2
        h.contains("embedwish") || h.contains("streamhg") || h.contains("wish") || h.contains("vidhide") || h.contains("filelions") || h.contains("lionsflix") || h.contains("kravaxxa") || h.contains("dintezuvio") || h.contains("minochinos") -> 3
        h.contains("bysekoze") || h.contains("filemoon") || h.contains("fmoon") -> 4
        h.contains("morencius") -> 5
        h.contains("voe") -> 9
        h.contains("mp4upload") || h.contains("vidoza") || h.contains("uqload") || h.contains("vidmoly") ||
            h.contains("streamvid") || h.contains("fastream") || h.contains("streamhide") ||
            h.contains("supervideo") || h.contains("vimeos") || h.contains("goodstream") ||
            h.contains("nupload") || h.contains("mixdrop") || h.contains("wolfstream") ||
            h.contains("lulustream") || h.contains("gamovideo") || h.contains("sendvid") ||
            h.contains("vidguard") || h.contains("vidara") || h.contains("yandex") ||
            h.contains("area-documental") || h.contains("abyssplayer") || h.contains("hubcloud") ||
            h.contains("turboembed") || h.contains("streamtape") -> 2
        else -> 6
    }
}
fun sortEmbeds(list: List<String>): List<String> =
    list.distinct().sortedBy { serverRank(it) }

// ---------- Log de diagnóstico visible ----------
object Diag {
    val lines = mutableStateListOf<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        val line = "[$t] $msg"
        try { android.util.Log.d("DonghuaDiag", msg) } catch (_: Throwable) {}
        // Compose observa esta lista; escribirla en el hilo principal evita carreras con la red.
        mainHandler.post {
            lines.add(line)
            if (lines.size > 120) lines.removeAt(0)
        }
    }
    fun dump(): String = lines.joinToString("\n")
}

// ---------- Carga del catálogo ----------
suspend fun loadCatalog(ctx: android.content.Context): List<SeriesItem> = withContext(Dispatchers.IO) {
    val raw = ctx.assets.open("catalog.json").bufferedReader().readText()
    val arr = JSONArray(raw)
    val out = ArrayList<SeriesItem>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val sdLe = o.optInt("sdLe", 0)
        val mdLe = o.optInt("mdLe", 0)
        if (sdLe == 0 && mdLe == 0) continue
        val t = o.optString("t", "")
        if (t.isBlank()) continue
        out.add(SeriesItem(t, o.optString("sd", ""), o.optString("md", ""), sdLe, mdLe))
    }
    out.sortBy { it.t.lowercase() }
    out
}

// ---------- URLs de episodio ----------
fun mdEpUrl(slug: String, n: Int) = "https://www.mundodonghua.com/ver/$slug/$n"
fun sdEpUrl(slug: String, n: Int) = "https://seriesdonghua.com/$slug-episodio-$n/"

// ---------- Extracción de reproductor (misma lógica probada) ----------
fun unpackPacker(payload: String, radix: Int, words: List<String>): String {
    fun baseStr(nIn: Int): String {
        if (nIn == 0) return "0"
        val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        var n = nIn; var s = ""
        while (n > 0) { s = digits[n % radix] + s; n /= radix }
        return s
    }
    var out = payload
    for (idx in words.indices.reversed()) {
        val w = words[idx]
        if (w.isEmpty()) continue
        val tok = Regex.escape(baseStr(idx))
        out = out.replace(Regex("\\b$tok\\b"), w)
    }
    return out
}

fun extractMdEmbeds(html: String): List<String> {
    val re = Regex("""eval\(function\(p,a,c,k,e,d\)\{.*?\}\('((?:[^'\\]|\\.)*)',(\d+),(\d+),'((?:[^'\\]|\\.)*)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)
    val urls = linkedSetOf<String>()
    for (m in re.findAll(html)) {
        val payload = m.groupValues[1].replace("\\'", "'").replace("\\\\", "\\")
        val radix = m.groupValues[2].toIntOrNull() ?: continue
        val words = m.groupValues[4].split("|")
        try {
            val out = unpackPacker(payload, radix, words)
            Regex("""https?://[^\s'"<>]+""").findAll(out).forEach { urls.add(it.value) }
        } catch (_: Exception) {}
    }
    return urls.filter { it.contains("/e/") || it.contains("/embed") }
}

fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<String, Map<String, String>> {
    val c = URL(url).openConnection() as HttpURLConnection
    c.instanceFollowRedirects = true
    c.connectTimeout = 15000
    c.readTimeout = 20000
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
    c.setRequestProperty("Accept-Encoding", "identity")
    c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
    c.setRequestProperty("Accept-Language", "es-CU,es;q=0.9,en;q=0.8")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }

    try {
        val code = c.responseCode
        val declaredLen = try { c.contentLengthLong } catch (_: Throwable) { -1L }
        val transferEncoding = c.getHeaderField("Transfer-Encoding") ?: "none"
        val contentEncoding = c.getHeaderField("Content-Encoding") ?: "identity"
        val contentType = c.getHeaderField("Content-Type") ?: "unknown"
        val bytes = java.io.ByteArrayOutputStream()
        var readError: String? = null
        val input = try {
            c.inputStream
        } catch (e: Exception) {
            readError = "${e.javaClass.simpleName}: ${e.message}"
            c.errorStream
        }
        if (input != null) {
            try {
                input.use { stream ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (count > 0) bytes.write(buffer, 0, count)
                    }
                }
            } catch (e: Exception) {
                // Conserva los bytes recibidos antes de una interrupción de red.
                readError = "${e.javaClass.simpleName}: ${e.message}"
            }
        }

        val raw = bytes.toByteArray()
        val isGzip = raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        val bodyBytes = if (isGzip) {
            try { java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(raw)).readBytes() }
            catch (e: Exception) {
                Diag.log("HTTP gzip ERROR ${e.message}; bytesRaw=${raw.size}")
                raw
            }
        } else raw
        val body = bodyBytes.toString(Charsets.UTF_8)
        val hdrs = mutableMapOf<String, String>()
        c.headerFields.forEach { (k, v) ->
            if (k != null && v.isNotEmpty()) {
                // No dividir Set-Cookie por la coma que aparece en Expires.
                hdrs[k.lowercase()] = if (k.equals("set-cookie", true)) v.joinToString("\n") else v.joinToString(", ")
            }
        }
        hdrs["__code__"] = code.toString()
        Diag.log(
            "GET $url -> $code bytes=${bodyBytes.size} declared=$declaredLen " +
                "transfer=$transferEncoding encoding=$contentEncoding type=$contentType " +
                "packer=${body.split("eval(function(p,a,c,k,e,d)").size - 1}" +
                (readError?.let { " readError=$it" } ?: "")
        )
        return body to hdrs
    } finally {
        c.disconnect()
    }
}
suspend fun mdEmbeds(slug: String, n: Int): List<String> = withContext(Dispatchers.IO) {
    var lastOut: List<String> = emptyList()
    for (attempt in 1..3) {
        try {
            val page = mdEpUrl(slug, n)
            // Mundo Donghua serves different HTML to mobile clients; the upstream plugin uses a desktop Chrome UA.
            val html = httpGet(page, mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36",
                "Referer" to "https://www.mundodonghua.com/"
            )).first
            val parsed = HosterEngine.parseMundoDonghua(html, page).map { it.url }
            val out = (parsed + extractMdEmbeds(html)).distinct()
            Diag.log("MD parser Kino-adaptado ep$n intento$attempt embeds=${out.size} " + out.take(5).joinToString(" | ") { HosterEngine.label(it) })
            if (out.isNotEmpty()) return@withContext out
            lastOut = out
            if (attempt < 3) delay(900L * attempt)
        } catch (e: Exception) {
            Diag.log("MD ep$n intento$attempt ERROR ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    Diag.log("MD ep$n SIN embeds tras 3 intentos")
    lastOut
}

suspend fun sdEmbeds(slug: String, n: Int): List<String> = withContext(Dispatchers.IO) {
    try {
        var epUrl = sdEpUrl(slug, n)
        var (html, hdrs) = httpGet(epUrl)
        if (hdrs["__code__"] == "404") {
            try {
                val seriesHtml = httpGet("https://seriesdonghua.com/$slug/").first
                val real = Regex("""href="(/[^"]+-episodio-$n/)"""").find(seriesHtml)?.groupValues?.get(1)
                if (real != null) {
                    epUrl = "https://seriesdonghua.com$real"
                    Diag.log("SD ep$n slug corregido -> $epUrl")
                    val retry = httpGet(epUrl); html = retry.first; hdrs = retry.second
                } else {
                    Diag.log("SD ep$n 404 sin enlace real en la serie")
                }
            } catch (e: Exception) { Diag.log("SD ep$n fallback ERROR ${e.message}") }
        }
        val csrf = Regex("""name="csrf-token" content="([^"]+)"""").find(html)?.groupValues?.get(1) ?: run { Diag.log("SD ep$n sin CSRF"); return@withContext emptyList() }
        val vid = Regex("""data-video-id="(\d+)"""").find(html)?.groupValues?.get(1) ?: run { Diag.log("SD ep$n sin video-id"); return@withContext emptyList() }
        val cookieRaw = hdrs["set-cookie"] ?: ""
        val cookie = cookieRaw.split("\n").map { it.substringBefore(";").trim() }.filter { it.contains("=") }.joinToString("; ")
        val out = mutableListOf<String>()
        for (idx in 0..3) {
            try {
                val body = """{"video_id":${vid.toInt()},"server_index":$idx}"""
                val conn = URL("https://seriesdonghua.com/api/player/get-server").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.connectTimeout = 15000; conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept-Encoding", "identity")
                conn.setRequestProperty("X-CSRF-TOKEN", csrf)
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Referer", epUrl)
                if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
                conn.outputStream.use { it.write(body.toByteArray()) }
                val apiCode = conn.responseCode
                val apiStream = if (apiCode in 200..299) conn.inputStream else conn.errorStream
                val resp = apiStream?.bufferedReader()?.use { it.readText() } ?: ""
                if (apiCode !in 200..299) Diag.log("SD server$idx HTTP $apiCode body=${resp.take(120)}")
                val emb = Regex(""""embed_url"\s*:\s*"([^"]+)"""").find(resp)?.groupValues?.get(1)
                Diag.log("SD server$idx -> " + (emb?.take(70) ?: "sin embed"))
                if (emb != null) out.add(emb.replace("\\/", "/"))
                conn.disconnect()
            } catch (e: Exception) { Diag.log("SD server$idx ERROR ${e.message}") }
        }
        Diag.log("SD ep$n embeds=${out.size}")
        out
    } catch (e: Exception) {
        Diag.log("SD ep$n FATAL ${e.javaClass.simpleName}: ${e.message}")
        emptyList()
    }
}

fun findActivity(context: android.content.Context): Activity? {
    var current: android.content.Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

// ---------- Main ----------
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.log("APP onCreate sdk=${Build.VERSION.SDK_INT} package=$packageName")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Acc, background = Bg, surface = Panel)) {
                DonghuaApp()
            }
        }
    }
    override fun onResume() { super.onResume(); Diag.log("APP onResume") }
    override fun onPause() { Diag.log("APP onPause"); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Diag.log("APP windowFocus=$hasFocus")
    }
    override fun onDestroy() {
        Diag.log("APP onDestroy changingConfigurations=$isChangingConfigurations")
        super.onDestroy()
    }
}

@Composable
fun DonghuaApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(ctx) { findActivity(ctx) }
    val resolverRuntime = remember(activity) { activity?.let { KinoResolverRuntime(it) } }
    DisposableEffect(resolverRuntime) {
        val root = activity?.window?.decorView as? ViewGroup
        val engineView = resolverRuntime?.webView
        if (root != null && engineView != null && engineView.parent == null) {
            engineView.visibility = View.VISIBLE
            engineView.alpha = 0f
            engineView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            root.addView(engineView, FrameLayout.LayoutParams(1, 1))
            resolverRuntime.start()
        }
        onDispose {
            if (root != null && engineView != null) root.removeView(engineView)
            resolverRuntime?.close()
        }
    }
    var catalog by remember { mutableStateOf<List<SeriesItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<SeriesItem?>(null) }
    var curEp by remember { mutableStateOf(1) }
    var embedUrl by remember { mutableStateOf<String?>(null) }
    var embedList by remember { mutableStateOf<List<String>>(emptyList()) }
    var playerHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedServerUrl by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var episodeRequestId by remember { mutableIntStateOf(0) }
    var serverChecks by remember {
        mutableStateOf(
            runCatching {
                ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE)
                    .all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
            }.getOrDefault(emptyMap())
        )
    }
    var checkerVisible by remember { mutableStateOf(false) }
    var labVisible by remember { mutableStateOf(false) }

    // Guarda el último título y episodio para recuperar el punto al volver a abrir la app.
    val watchPrefs = remember(ctx) { ctx.getSharedPreferences("watch_progress", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(catalog) {
        if (catalog.isNotEmpty() && selected == null) {
            val savedTitle = watchPrefs.getString("series_title", null)
            val savedEpisode = watchPrefs.getInt("episode_number", 1).coerceAtLeast(1)
            val savedSeries = catalog.firstOrNull { it.t == savedTitle }
            if (savedSeries != null) {
                selected = savedSeries
                curEp = savedEpisode.coerceAtMost(savedSeries.le.coerceAtLeast(1))
                status = "Último episodio guardado. Pulsa el número para continuar."
                Diag.log("WATCH_RESUME ${savedSeries.t} ep=$curEp (sin reproducción automática)")
            }
        }
    }
    fun saveWatchPosition(s: SeriesItem, n: Int) {
        watchPrefs.edit().putString("series_title", s.t).putInt("episode_number", n).apply()
        Diag.log("WATCH_SAVE ${s.t} ep=$n")
    }

    LaunchedEffect(Unit) {
        try {
            catalog = loadCatalog(ctx)
            Diag.log("CATALOG loaded entries=${catalog.size}")
        } catch (e: Exception) {
            catalogError = e.message ?: e.javaClass.simpleName
            Diag.log("CATALOG ERROR ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            loading = false
        }
    }

    val results = remember(query, catalog) {
        if (query.isBlank()) catalog
        else catalog.map { it to fuzzyScore(query, it.t) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }
    }

    var episodeJob by remember { mutableStateOf<Job?>(null) }
    fun openSeries(s: SeriesItem) {
        episodeJob?.cancel()
        episodeRequestId++
        selected = s; curEp = 1
        saveWatchPosition(s, 1)
        embedUrl = null; embedList = emptyList(); playerHeaders = emptyMap(); selectedServerUrl = null; labVisible = false; status = "Elige un episodio"
    }

    suspend fun loadEpisode(s: SeriesItem, n: Int) {
        val requestId = ++episodeRequestId
        saveWatchPosition(s, n)
        busy = true
        status = "Buscando servidores y preparando reproducción…"
        selectedServerUrl = null
        checkerVisible = false
        serverChecks = runCatching {
            ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE).all
                .mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        }.getOrDefault(serverChecks)
        try {
            val embeds = mutableListOf<String>()
            val embedReferers = mutableMapOf<String, String>()
            if (s.sd.isNotEmpty() && n <= s.sdLe) {
                val found = sdEmbeds(s.sd, n)
                embeds += found
                found.forEach { embedReferers[it] = sdEpUrl(s.sd, n) }
            }
            if (s.md.isNotEmpty() && n <= s.mdLe) {
                val found = mdEmbeds(s.md, n)
                embeds += found
                found.forEach { embedReferers[it] = mdEpUrl(s.md, n) }
            }
            if (requestId != episodeRequestId) return
            val sorted = sortEmbeds(embeds)
            embedList = sorted
            var direct: DirectStream? = null
            var directCandidateUrl: String? = null
            // Run the full upstream inline resolver first; keep the previous native adapters as a fallback.
            for (url in sorted) {
                if (requestId != episodeRequestId) return
                val candidate = HosterCandidate(
                    url = url,
                    label = HosterEngine.label(url),
                    referer = embedReferers[url] ?: if (url.contains("ok.ru") || url.contains("rumble") || url.contains("dailymotion")) "https://seriesdonghua.com/" else "https://www.mundodonghua.com/"
                )
                try {
                    var chosen: DirectStream? = null
                    val resolvedAll = resolverRuntime?.let { runtime ->
                        runCatching { runtime.resolve(url, candidate.referer) }.getOrElse {
                            Diag.log("KINO RESOLVER ${candidate.label} ERROR ${it.javaClass.simpleName}: ${it.message}")
                            null
                        }
                    }
                    if (resolvedAll != null) {
                        Diag.log("KINO RESOLVER ${candidate.label} streams=${resolvedAll.streams.size} error=${resolvedAll.error ?: "none"}")
                        for (stream in resolvedAll.streams) {
                            val mime = when (stream.kind.lowercase()) {
                                "hls" -> "application/vnd.apple.mpegurl"
                                "dash" -> "application/dash+xml"
                                else -> "video/mp4"
                            }
                            val test = DirectStream(stream.url, mime, stream.headers, stream.server)
                            val probe = HosterEngine.probeMedia(test)
                            Diag.log("KINO MEDIA_PROBE ${stream.server} kind=${stream.kind} HTTP=${probe.status} ok=${probe.reachable} detail=${probe.message}")
                            if (probe.reachable) { chosen = test; break }
                        }
                    }
                    if (chosen == null) {
                        val legacy = HosterEngine.resolveDirect(candidate)
                        if (legacy != null) {
                            val probe = HosterEngine.probeMedia(legacy)
                            Diag.log("LEGACY MEDIA_PROBE ${candidate.label} HTTP=${probe.status} ok=${probe.reachable}")
                            if (probe.reachable) chosen = legacy
                        }
                    }
                    if (chosen != null) {
                        direct = chosen
                        directCandidateUrl = url
                        break
                    }
                    Diag.log("RESOLVER ${candidate.label}: sin flujo directo reproducible; conserva WebView")
                } catch (e: Exception) {
                    Diag.log("RESOLVER ${candidate.label} ERROR ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            if (requestId != episodeRequestId) return
            if (direct != null) {
                selectedServerUrl = directCandidateUrl
                embedUrl = direct.url
                playerHeaders = direct.headers + ("__mime" to direct.mimeType)
                Diag.log("RESOLVER DIRECT ${direct.server} -> ${direct.mimeType} ${direct.url.take(110)}")
                status = "Enlace multimedia directo localizado en ${direct.server}; verificando reproducción."
            } else {
                embedUrl = sorted.firstOrNull()
                playerHeaders = emptyMap()
                status = if (sorted.isEmpty()) "No se encontraron enlaces. Revisa el diagnóstico."
                    else "Servidores localizados; el reproductor integrado comprobará la reproducción."
            }
            Diag.log("ORDER " + sorted.joinToString(" | ") { "${HosterEngine.label(it)}:${hostOf(it)}" })
            Diag.log("EP ${s.t} #$n enlaces=${sorted.size} directo=${direct != null} primero=${sorted.firstOrNull()?.take(80) ?: "NINGUNO"}")
        } catch (e: Exception) {
            Diag.log("EP ${s.t} #$n ERROR ${e.javaClass.simpleName}: ${e.message}")
            if (requestId == episodeRequestId) status = "No se pudo preparar este episodio. Revisa el diagnóstico."
        } finally {
            if (requestId == episodeRequestId) busy = false
        }
    }
    fun requestEpisode(s: SeriesItem, n: Int) {
        episodeJob?.cancel()
        episodeJob = scope.launch { loadEpisode(s, n) }
    }
    BackHandler(selected != null) { if (labVisible) labVisible = false else { episodeJob?.cancel(); episodeRequestId++; selected = null } }

    Scaffold(
        containerColor = Bg,
        topBar = {
            Surface(color = Bg) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selected != null) {
                        IconButton(onClick = { if (labVisible) labVisible = false else selected = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = Txt)
                        }
                    } else {
                        Box(
                            Modifier.size(40.dp).background(Brush.linearGradient(listOf(Acc, Acc2)), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) { Text("📺", fontSize = 20.sp) }
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(if (selected == null) "DONGHUA TV" else selected!!.t, color = Txt, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(if (selected == null) "Series chinas en español · Android" else "Elige un episodio", color = Mut, fontSize = 11.sp)
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).background(Bg)) {
            val s = selected
            if (s == null) {
                // ------- Catálogo -------
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Ej.: Renegade Immortal…", color = Mut) },
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Mut) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Close, "Limpiar", tint = Mut)
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Acc2, unfocusedBorderColor = Line,
                                focusedContainerColor = Panel, unfocusedContainerColor = Panel
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {})
                        )
                    }
                    Text(
                        "Escribe el nombre aunque tenga faltas: salen los parecidos.",
                        color = Mut, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp)
                    )
                    Text(
                        if (query.isBlank()) "Mostrando ${results.size} series" else "Parecidos a “$query”: ${results.size}",
                        color = Mut, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)
                    )
                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Acc)
                                Spacer(Modifier.height(10.dp))
                                Text("Cargando catálogo…", color = Mut)
                            }
                        }
                    } else if (catalogError != null) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No se pudo abrir el catálogo", color = Txt, fontWeight = FontWeight.Bold)
                            Text(catalogError ?: "Error desconocido", color = Mut, fontSize = 12.sp)
                        }
                    } else if (results.isEmpty()) {
                        Text("Nada parecido con eso. Prueba con otra palabra.", color = Mut, modifier = Modifier.padding(16.dp))
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                            items(results.take(300)) { item ->
                                SeriesCard(item) { openSeries(item) }
                            }
                            if (results.size > 300) item {
                                Text("— ${results.size - 300} más: afina la búsqueda —", color = Mut, modifier = Modifier.padding(12.dp))
                            }
                        }
                    }
                }
            } else if (labVisible) {
                TestingLabScreen(
                    seriesTitle = s.t,
                    episode = curEp,
                    embeds = embedList,
                    runtime = resolverRuntime,
                    onBack = { labVisible = false },
                    onOpenEmbed = { url ->
                        embedUrl = url
                        selectedServerUrl = url
                        playerHeaders = emptyMap()
                        labVisible = false
                        status = "Abriendo embed original para prueba manual."
                        Diag.log("LAB WEBVIEW_OPEN host=" + hostOf(url))
                    },
                    onPlayDirect = { stream ->
                        embedUrl = stream.url
                        selectedServerUrl = stream.server
                        playerHeaders = stream.headers + ("__mime" to stream.mimeType)
                        labVisible = false
                        status = "Probando flujo directo con Media3; falta confirmar vídeo y audio."
                        Diag.log("LAB MEDIA3_OPEN server=" + stream.server + " mime=" + stream.mimeType + " url=" + stream.url.take(100))
                    }
                )
            } else {
                // ------- Serie: reproductor + episodios -------
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Episodio " + curEp + " · " + embedList.size + " servidor(es)", color = Mut, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { labVisible = true }, enabled = embedList.isNotEmpty() && !busy) {
                            Text("Laboratorio", color = Acc2, fontSize = 12.sp)
                        }
                    }
                    PlayerBox(embedUrl, busy, status, s, curEp, embedList, playerHeaders, onEpisodeEnded = {
                        if (curEp < s.le) {
                            val nxt = curEp + 1
                            Diag.log("AUTO-NEXT episodio $curEp termino -> cargando $nxt")
                            curEp = nxt
                            saveWatchPosition(s, nxt)
                            requestEpisode(s, nxt)
                        } else {
                            Diag.log("AUTO-NEXT era el ultimo episodio")
                            status = "Serie terminada"
                        }
                    }, onDirectMediaFound = { mediaUrl, headers ->
                        val originalHost = runCatching {
                            Uri.parse(embedUrl.orEmpty()).host.orEmpty().lowercase()
                        }.getOrDefault("")
                        val keepOriginal = originalHost == "rumble.com" ||
                            originalHost.endsWith(".rumble.com") ||
                            originalHost == "dailymotion.com" ||
                            originalHost.endsWith(".dailymotion.com")
                        if (keepOriginal) {
                            Diag.log("WV MEDIA CAPTURE BLOCKED host=$originalHost url=${mediaUrl.take(100)}")
                            status = "Se mantiene el reproductor original del servidor."
                        } else {
                            Diag.log("WV MEDIA CAPTURE -> ${mediaUrl.take(120)}")
                            embedUrl = mediaUrl
                            playerHeaders = headers
                            status = "Se detectó el flujo multimedia; cambiando al reproductor nativo."
                        }
                    }) { url ->
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                    if (embedList.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Servidores encontrados: ${embedList.size}", color = Mut, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { checkerVisible = !checkerVisible }) {
                                Text(if (checkerVisible) "Ocultar comprobador" else "Comprobar servidores", color = Acc2, fontSize = 12.sp)
                            }
                        }
                        if (checkerVisible) {
                            Column(
                                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Prueba cada servidor. Marca «Funciona» solo cuando veas avanzar el vídeo.", color = Mut, fontSize = 11.sp)
                                embedList.forEachIndexed { idx, u ->
                                    val key = "${s.t}|$curEp|${hostOf(u)}"
                                    val result = serverChecks[key] ?: "Sin probar"
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(HosterEngine.label(u), color = Txt, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            Text(result, color = when(result) { "Reproducción confirmada" -> Color(0xFF8BE99B); "No funciona" -> Acc; "Página abierta; vídeo no confirmado" -> Color(0xFFFFC266); else -> Mut }, fontSize = 10.sp)
                                        }
                                        TextButton(onClick = {
                                            scope.launch {
                                                val probe = HosterEngine.probe(HosterCandidate(u, HosterEngine.label(u), referer = if (u.contains("ok.ru") || u.contains("rumble") || u.contains("dailymotion")) "https://seriesdonghua.com/" else "https://www.mundodonghua.com/"))
                                                serverChecks = serverChecks + (key to probe.message)
                                                ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE).edit().putString(key, probe.message).apply()
                                                Diag.log("CHECK HTTP ep=$curEp host=${hostOf(u)} status=${probe.status} reachable=${probe.reachable}")
                                            }
                                        }) { Text("Comprobar", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            embedUrl = u
                                            selectedServerUrl = u
                                            playerHeaders = emptyMap()
                                            serverChecks = serverChecks + (key to "Página abierta; vídeo no confirmado")
                                            ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE).edit().putString(key, "Página abierta; vídeo no confirmado").apply()
                                            status = "Probando ${serverLabel(u)}: espera a ver si el vídeo avanza."
                                            Diag.log("CHECK open ep=$curEp host=${hostOf(u)}")
                                        }) { Text("Probar", fontSize = 11.sp) }
                                        if (selectedServerUrl == u) {
                                            TextButton(onClick = {
                                                serverChecks = serverChecks + (key to "Reproducción confirmada")
                                                ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE).edit().putString(key, "Reproducción confirmada").apply()
                                                status = "Reproducción confirmada en ${serverLabel(u)}"
                                                Diag.log("CHECK USER_CONFIRMED ep=$curEp host=${hostOf(u)}")
                                            }) { Text("Funciona", color = Color(0xFF8BE99B), fontSize = 10.sp) }
                                            TextButton(onClick = {
                                                serverChecks = serverChecks + (key to "No funciona")
                                                ctx.getSharedPreferences("server_checks", android.content.Context.MODE_PRIVATE).edit().putString(key, "No funciona").apply()
                                                status = "${serverLabel(u)} marcado como fallo."
                                                Diag.log("CHECK USER_FAILED ep=$curEp host=${hostOf(u)}")
                                            }) { Text("Falla", color = Acc, fontSize = 10.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (Diag.lines.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Log de diagnóstico", color = Mut, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Button(onClick = {
                                try {
                                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    val clip = android.content.ClipData.newPlainText("donghua-log", Diag.dump())
                                    cm.setPrimaryClip(clip)
                                    android.widget.Toast.makeText(ctx, "Log copiado (${Diag.dump().length} caracteres)", android.widget.Toast.LENGTH_LONG).show()
                                    Diag.log("Log copiado al portapapeles")
                                } catch (e: Exception) {
                                    Diag.log("Copiar ERROR ${e.message}")
                                }
                            }, colors = ButtonDefaults.buttonColors(containerColor = Acc), shape = RoundedCornerShape(8.dp)) { Text("Copiar log", fontSize = 11.sp, color = Color.White) }
                        }
                        Column(
                            Modifier.fillMaxWidth().height(110.dp).background(Color(0xFF0A0A14), RoundedCornerShape(10.dp))
                                .padding(8.dp).verticalScroll(rememberScrollState())
                        ) {
                            Diag.lines.forEach { Text(it, color = Color(0xFF8BE99B), fontSize = 10.sp, lineHeight = 13.sp) }
                        }
                    }
                    Text(
                        "Episodios 1–${s.le} disponibles según el catálogo · toca uno para probarlo aquí.",
                        color = Mut, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(56.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items((1..s.le).toList()) { n ->
                            val on = n == curEp && embedUrl != null
                            Box(
                                Modifier.height(48.dp)
                                    .background(if (on) Acc else Panel, RoundedCornerShape(12.dp))
                                    .clickable { curEp = n; saveWatchPosition(s, n); scope.launch { loadEpisode(s, n) } },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$n", color = if (on) Color.White else Txt, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeriesCard(item: SeriesItem, onClick: () -> Unit) {
    val grad = GRADS[((item.t.hashCode() % GRADS.size) + GRADS.size) % GRADS.size]
    Row(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(44.dp).background(Brush.linearGradient(grad), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) { Text(emojiFor(item.t), fontSize = 22.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.t, color = Txt, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
            Text(
                "Epi ${item.le} · Sub español" + if (item.both) " · ★ 2 webs" else "",
                color = Mut, fontSize = 11.sp
            )
        }
        Text("›", color = Acc, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun PlayerBox(embedUrl: String?, busy: Boolean, status: String, s: SeriesItem, ep: Int, embeds: List<String>, mediaHeaders: Map<String, String> = emptyMap(), onEpisodeEnded: () -> Unit = {}, onDirectMediaFound: (String, Map<String, String>) -> Unit = { _, _ -> }, openExternal: (String) -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var autoNext by remember { mutableStateOf(true) }
    var nextFiredFor by remember { mutableStateOf<String?>(null) }
    var capturedMediaFor by remember { mutableStateOf<String?>(null) }
    val observedMediaUrls = remember(embedUrl) { mutableSetOf<String>() }
    var playbackStarted by remember { mutableStateOf(false) }
    var pageLoading by remember { mutableStateOf(embedUrl != null) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var rendererFailed by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<android.webkit.WebChromeClient.CustomViewCallback?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    var previousSystemUi by remember { mutableIntStateOf(0) }
    var previousWindowFlags by remember { mutableIntStateOf(activity?.window?.attributes?.flags ?: 0) }
    val resolvedMime = mediaHeaders["__mime"]
    val embedHost = runCatching { Uri.parse(embedUrl.orEmpty()).host.orEmpty().lowercase() }.getOrDefault("")
    val isRumbleEmbed = embedHost == "rumble.com" || embedHost.endsWith(".rumble.com")
    val isDailymotionEmbed = embedHost == "dailymotion.com" || embedHost.endsWith(".dailymotion.com")
    val keepEmbeddedPlayer = isRumbleEmbed || isDailymotionEmbed
    val isDirectMedia = !keepEmbeddedPlayer && (resolvedMime != null || embedUrl?.substringBefore("?")?.lowercase()?.let { it.endsWith(".m3u8") || it.endsWith(".mp4") || it.endsWith(".mpd") } == true)
    val directPlayer = remember(embedUrl, mediaHeaders) {
        if (!isDirectMedia) null else {
            val requestHeaders = mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36") + mediaHeaders.filterKeys { !it.startsWith("__") }
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(requestHeaders)
            ExoPlayer.Builder(ctx)
                .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                .build()
        }
    }
    DisposableEffect(directPlayer, autoNext) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    pageLoading = false
                    Diag.log("MEDIA3 READY: flujo preparado; esperando reproducción real")
                } else if (playbackState == Player.STATE_ENDED && autoNext) {
                    Diag.log("MEDIA3 ENDED: fin multimedia confirmado")
                    onEpisodeEnded()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    playbackStarted = true
                    pageLoading = false
                    Diag.log("MEDIA3 PLAYING: reproducción activa")
                } else {
                    Diag.log("MEDIA3 PLAYING=false")
                }
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                Diag.log("MEDIA3 VIDEO_SIZE ${videoSize.width}x${videoSize.height}")
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                pageError = "Error de reproducción multimedia: ${error.errorCodeName}"
                var cause: Throwable? = error
                var httpCode: Int? = null
                var failingUri: String? = null
                var deepestCause: Throwable? = null
                while (cause != null) {
                    deepestCause = cause
                    if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                        httpCode = cause.responseCode
                        failingUri = cause.dataSpec.uri.toString()
                        break
                    }
                    cause = cause.cause
                }
                if (httpCode != null) {
                    Diag.log("MEDIA3 HTTP status=$httpCode url=${failingUri ?: "unknown"}")
                } else {
                    Diag.log("MEDIA3 ERROR ${error.errorCodeName}: ${error.message}; cause=${deepestCause?.javaClass?.simpleName}: ${deepestCause?.message}")
                }
            }
        }
        directPlayer?.addListener(listener)
        onDispose {
            directPlayer?.removeListener(listener)
            directPlayer?.release()
        }
    }
    LaunchedEffect(directPlayer, embedUrl) {
        if (directPlayer != null && embedUrl != null) {
            val mime = when (resolvedMime) {
                "application/vnd.apple.mpegurl" -> MimeTypes.APPLICATION_M3U8
                "application/dash+xml" -> MimeTypes.APPLICATION_MPD
                "video/mp4" -> MimeTypes.VIDEO_MP4
                else -> when {
                    embedUrl.substringBefore("?").endsWith(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
                    embedUrl.substringBefore("?").endsWith(".mpd", true) -> MimeTypes.APPLICATION_MPD
                    else -> MimeTypes.VIDEO_MP4
                }
            }
            directPlayer.setMediaItem(MediaItem.Builder().setUri(embedUrl).setMimeType(mime).build())
            directPlayer.prepare()
            directPlayer.playWhenReady = true
        }
    }

    val hideCustomView: () -> Unit = {
        val view = customView
        val decor = activity?.window?.decorView as? FrameLayout
        if (view != null) (view.parent as? ViewGroup)?.removeView(view)
        customView = null
        val callback = customViewCallback
        customViewCallback = null
        try { callback?.onCustomViewHidden() } catch (_: Throwable) {}
        val window = activity?.window
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if ((previousWindowFlags and WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0) {
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
            if ((previousWindowFlags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            } else {
                decor?.systemUiVisibility = previousSystemUi
            }
        }
        fullScreen = false
        Diag.log("WV fullscreen EXIT")
    }

    BackHandler(enabled = fullScreen) { hideCustomView() }

    LaunchedEffect(embedUrl, retryKey) {
        pageLoading = embedUrl != null
        pageProgress = 0
        pageError = null
        rendererFailed = false
        playbackStarted = false
        nextFiredFor = null
        capturedMediaFor = null
        if (embedUrl != null) {
            if (isDirectMedia) {
                Diag.log("MEDIA3 load started; WebView timeout disabled for direct stream")
                delay(30000)
                if (!playbackStarted) {
                    pageLoading = false
                    pageError = if (directPlayer?.playbackState == Player.STATE_READY) {
                        "Media3 preparó el flujo, pero no confirmó que comenzara la reproducción."
                    } else {
                        "Media3 no pudo preparar el flujo en 30 segundos."
                    }
                    Diag.log("MEDIA3 TIMEOUT 30000ms state=${directPlayer?.playbackState} url=${embedUrl.take(100)}")
                }
                return@LaunchedEffect
            }
            Diag.log("PLAYER page load started")
            delay(30000)
            if (pageLoading && !playbackStarted) {
                pageLoading = false
                pageError = "El reproductor web no terminó de cargar en 30 segundos. No se ha confirmado reproducción."
                Diag.log("WV TIMEOUT 30000ms url=${embedUrl.take(100)}")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val view = customView
            if (view != null) (view.parent as? ViewGroup)?.removeView(view)
            val callback = customViewCallback
            customViewCallback = null
            try { callback?.onCustomViewHidden() } catch (_: Throwable) {}
            val window = activity?.window
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if ((previousWindowFlags and WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                }
                if ((previousWindowFlags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    window.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                } else {
                    (window.decorView as? View)?.systemUiVisibility = previousSystemUi
                }
            }
        }
    }
    LaunchedEffect(embedUrl, autoNext) {
        if (embedUrl == null || isDirectMedia) return@LaunchedEffect
        Diag.log("WV vigilando reproducción, flujo multimedia y fin de episodio (cada 2.5s)")
        while (isActive) {
            delay(2500)
            val wv = webView ?: continue
            val script = """
                (function() {
                  try {
                    var state = 'waiting', src = '';
                    var v = document.querySelector('video');
                    if (v) {
                      src = v.currentSrc || v.src || '';
                      if (v.ended) state = 'ended';
                      else if (!v.paused && !v.seeking && v.readyState >= 2 && v.currentTime > 0.5) state = 'playing';
                    }
                    try {
                      var j = window.jwplayer && jwplayer();
                      if (j && j.getState) {
                        var s = j.getState();
                        if (s === 'complete') state = 'ended';
                        else if (s === 'playing') state = 'playing';
                        if (j.getPlaylistItem) {
                          var item = j.getPlaylistItem();
                          if (item && item.file && (!src || src.indexOf('blob:') === 0)) src = item.file;
                        }
                      }
                    } catch (e) {}
                    try {
                      var dm = window.DM && DM.player;
                      if (dm && dm.ended === true) state = 'ended';
                      if (dm && (dm.isPlaying === true || dm.playing === true)) state = 'playing';
                    } catch (e) {}
                    function mediaKind(raw) {
                      var u = String(raw || '').toLowerCase();
                      if (/\.m3u8(?:$|[?#])/.test(u)) return 'hls_manifest';
                      if (/\.mpd(?:$|[?#])/.test(u)) return 'dash_manifest';
                      if (/\.(mp4|m4v|webm|mov)(?:$|[?#])/.test(u)) return 'video_file';
                      if (/\.(m4s|ts|aac|m4a|mp3)(?:$|[?#])/.test(u)) return 'media_segment';
                      if (/(videoplayback|manifest|playlist|master\.json|segment|chunk)/.test(u)) return 'possible_media';
                      return '';
                    }
                    var resources = [];
                    try {
                      var entries = performance.getEntriesByType('resource') || [];
                      for (var i = Math.max(0, entries.length - 300); i < entries.length; i++) {
                        var entry = entries[i], kind = mediaKind(entry.name);
                        if (kind) resources.push({url: entry.name, kind: kind, initiator: entry.initiatorType || ''});
                      }
                    } catch (e) {}
                    if (src) resources.push({url: src, kind: src.indexOf('blob:') === 0 ? 'mse_blob' : (mediaKind(src) || 'player_source'), initiator: 'video'});
                    return JSON.stringify({state:state,src:src,resources:resources.slice(-100)});
                  } catch (e) { return JSON.stringify({state:'waiting',src:'',resources:[]}); }
                })()
            """.trimIndent()
            wv.evaluateJavascript(script) { result ->
                val decoded = runCatching { org.json.JSONTokener(result ?: "").nextValue() }.getOrNull()
                val payload = when (decoded) {
                    is String -> runCatching { org.json.JSONObject(decoded) }.getOrNull()
                    is org.json.JSONObject -> decoded
                    else -> null
                }
                val state = payload?.optString("state").orEmpty()
                val source = payload?.optString("src").orEmpty()
                if (state == "playing") playbackStarted = true

                val resources = payload?.optJSONArray("resources")
                var bestDirect: String? = null
                if (resources != null) {
                    for (i in 0 until resources.length()) {
                        val item = resources.optJSONObject(i) ?: continue
                        val url = item.optString("url")
                        val kind = item.optString("kind")
                        if (url.isBlank() || !observedMediaUrls.add(url)) continue
                        Diag.log("1DM-LIKE DETECT kind=$kind initiator=${item.optString("initiator")} url=${url.take(170)}")
                        val path = url.substringBefore("?").substringBefore("#").lowercase()
                        val direct = url.startsWith("http", true) && (
                            path.endsWith(".m3u8") || path.endsWith(".mpd") ||
                            path.endsWith(".mp4") || path.endsWith(".m4v") ||
                            path.endsWith(".webm") || path.endsWith(".mov")
                        )
                        if (direct && bestDirect == null) bestDirect = url
                    }
                }
                val sourcePath = source.substringBefore("?").substringBefore("#").lowercase()
                val directSource = if (source.startsWith("http", true) && (
                    sourcePath.endsWith(".m3u8") || sourcePath.endsWith(".mpd") ||
                    sourcePath.endsWith(".mp4") || sourcePath.endsWith(".m4v") ||
                    sourcePath.endsWith(".webm") || sourcePath.endsWith(".mov")
                )) source else bestDirect

                if (directSource != null && capturedMediaFor != embedUrl && !keepEmbeddedPlayer) {
                    capturedMediaFor = embedUrl
                    val embedPage = embedUrl ?: "https://www.mundodonghua.com/"
                    val origin = runCatching { URL(embedPage).let { "${it.protocol}://${it.host}" } }.getOrDefault("https://www.mundodonghua.com")
                    val mediaCookies = runCatching { android.webkit.CookieManager.getInstance().getCookie(directSource) }.getOrNull().orEmpty()
                    val webUserAgent = runCatching { android.webkit.WebSettings.getDefaultUserAgent(ctx) }.getOrDefault("Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
                    val capturedHeaders = mutableMapOf("Referer" to embedPage, "Origin" to origin, "User-Agent" to webUserAgent)
                    if (mediaCookies.isNotBlank()) capturedHeaders["Cookie"] = mediaCookies
                    Diag.log("1DM-LIKE DIRECT CANDIDATE referer=$embedPage origin=$origin cookie=${mediaCookies.isNotBlank()}")
                    onDirectMediaFound(directSource, capturedHeaders)
                }
                if (state == "ended" && playbackStarted && autoNext && nextFiredFor != embedUrl) {
                    nextFiredFor = embedUrl
                    Diag.log("AUTO-NEXT fin detectado después de iniciar reproducción")
                    onEpisodeEnded()
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(Color.Black, RoundedCornerShape(16.dp))) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            if (isDirectMedia && directPlayer != null) {
                AndroidView(
                    factory = { c -> PlayerView(c).apply { player = directPlayer; useController = true; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) } },
                    update = { it.player = directPlayer },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (embedUrl != null && !rendererFailed) {
                key(retryKey) {
                AndroidView(factory = { c ->
                    android.webkit.WebView(c).apply {
                        webView = this
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.setSupportZoom(true)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.setGeolocationEnabled(false)
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        try {
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        } catch (_: Throwable) {}
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: android.webkit.WebView?, newProgress: Int) {
                                pageProgress = newProgress
                                if (newProgress == 100) {
                                    pageLoading = false
                                    Diag.log("WV progress 100 (página, no confirma vídeo)")
                                }
                            }
                            override fun onConsoleMessage(cm: android.webkit.ConsoleMessage?): Boolean {
                                Diag.log("WV console ${cm?.messageLevel()?.name} L${cm?.lineNumber()} ${cm?.message()?.take(170)}")
                                return true
                            }
                            override fun onShowCustomView(
                                view: View?,
                                callback: android.webkit.WebChromeClient.CustomViewCallback?
                            ) {
                                val actualView = view
                                val window = activity?.window
                                val decor = window?.decorView as? FrameLayout
                                if (actualView == null || window == null || decor == null || customView != null) {
                                    Diag.log("WV fullscreen request rejected")
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                previousSystemUi = decor.systemUiVisibility
                                previousWindowFlags = window.attributes.flags
                                (actualView.parent as? ViewGroup)?.removeView(actualView)
                                decor.addView(actualView, FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                ))
                                customView = actualView
                                customViewCallback = callback
                                fullScreen = true
                                window.addFlags(
                                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                                )
                                if (Build.VERSION.SDK_INT >= 30) {
                                    window.insetsController?.let { controller ->
                                        controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                                        controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                    }
                                } else {
                                    decor.systemUiVisibility = (
                                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                    )
                                }
                                Diag.log("WV fullscreen ENTER: lo solicitó el servidor; Atrás lo cierra")
                            }
                            override fun onHideCustomView() { hideCustomView() }
                            override fun onCloseWindow(window: android.webkit.WebView?) {
                                Diag.log("WV popup close")
                            }
                        }
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?
                            ): android.webkit.WebResourceResponse? {
                                val mediaUrl = request?.url?.toString().orEmpty()
                                val mediaPath = mediaUrl.substringBefore("?").substringBefore("#").lowercase()
                                val accept = request?.requestHeaders?.entries
                                    ?.firstOrNull { it.key.equals("accept", true) }?.value.orEmpty().lowercase()
                                val isMedia = mediaPath.endsWith(".m3u8") || mediaPath.endsWith(".mp4") ||
                                    mediaPath.endsWith(".mpd") || mediaPath.endsWith(".m4v") ||
                                    mediaPath.endsWith(".webm") || mediaPath.endsWith(".mov") ||
                                    (mediaPath.contains("videoplayback") && accept.contains("video"))
                                if (isMedia && mediaUrl != embedUrl && !keepEmbeddedPlayer) {
                                    val requestReferer = request?.requestHeaders?.entries
                                        ?.firstOrNull { it.key.equals("referer", true) }?.value
                                    val referer = requestReferer ?: embedUrl.orEmpty()
                                    val headers = mapOf(
                                        "Referer" to referer,
                                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
                                    )
                                    Diag.log("WV NETWORK MEDIA candidate ${mediaUrl.take(130)}")
                                    Handler(Looper.getMainLooper()).post {
                                        if (capturedMediaFor != embedUrl && embedUrl != null) {
                                            capturedMediaFor = embedUrl
                                            onDirectMediaFound(mediaUrl, headers)
                                        }
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                            override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                pageLoading = true
                                pageError = null
                                Diag.log("WV start ${url?.take(90)}")
                            }
                            override fun onPageCommitVisible(view: android.webkit.WebView?, url: String?) {
                                pageLoading = false
                                Diag.log("WV page visible ${url?.take(100)}")
                            }
                            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                pageLoading = false
                                Diag.log("WV finish ${url?.take(100)} (no confirma vídeo)")
                            }
                            override fun onReceivedError(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?,
                                error: android.webkit.WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    pageLoading = false
                                    val desc = error?.description?.toString() ?: "Error de red"
                                    pageError = "No se pudo abrir el reproductor: $desc"
                                    Diag.log("WV MAIN ERROR ${error?.errorCode} $desc @ ${request.url}")
                                }
                            }
                            override fun onReceivedHttpError(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?,
                                response: android.webkit.WebResourceResponse?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    val code = response?.statusCode ?: -1
                                    pageLoading = false
                                    pageError = "El servidor respondió HTTP $code."
                                    Diag.log("WV MAIN HTTP $code @ ${request.url}")
                                }
                            }
                            override fun onRenderProcessGone(
                                view: android.webkit.WebView,
                                detail: android.webkit.RenderProcessGoneDetail
                            ): Boolean {
                                rendererFailed = true
                                pageLoading = false
                                pageError = "El proceso interno del reproductor se cerró. La aplicación sigue abierta."
                                Diag.log("WV RENDERER_GONE crashed=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}")
                                try { (view.parent as? ViewGroup)?.removeView(view) } catch (_: Throwable) {}
                                webView = null
                                try { view.destroy() } catch (_: Throwable) {}
                                return true
                            }
                        }
                        val ref = if (embedUrl.contains("ok.ru") || embedUrl.contains("rumble") || embedUrl.contains("dailymotion")) "https://seriesdonghua.com/" else "https://www.mundodonghua.com/"
                        Diag.log("WV load $embedUrl ref=$ref")
                        loadUrl(embedUrl, mapOf("Referer" to ref))
                    }
                }, update = { wv ->
                    if (wv.url != embedUrl) {
                        val ref2 = if (embedUrl.contains("ok.ru") || embedUrl.contains("rumble") || embedUrl.contains("dailymotion")) "https://seriesdonghua.com/" else "https://www.mundodonghua.com/"
                        Diag.log("WV update -> $embedUrl ref=$ref2")
                        wv.loadUrl(embedUrl, mapOf("Referer" to ref2))
                    }
                },
                onRelease = { released ->
                    if (webView === released) {
                        Diag.log("WV onRelease: liberando WebView")
                        try { released.stopLoading() } catch (_: Throwable) {}
                        released.webChromeClient = null
                        released.destroy()
                        webView = null
                    }
                },
                modifier = Modifier.fillMaxSize()
                )
                }
            } else if (embedUrl == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                        if (busy) {
                            CircularProgressIndicator(color = Acc)
                            Spacer(Modifier.height(10.dp))
                            Text("Buscando reproductor del episodio $ep…", color = Txt, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Filled.PlayArrow, null, tint = Acc, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("Toca un episodio para verlo aquí", color = Txt, fontWeight = FontWeight.Bold)
                            Text(status, color = Mut, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (embedUrl != null && pageLoading && !rendererFailed) {
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                    color = Color(0xDD11111C),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Cargando página del servidor… $pageProgress%", color = Txt, fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                }
            }
            if (embedUrl != null && pageError != null) {
                Surface(
                    modifier = Modifier.align(Alignment.Center).padding(12.dp),
                    color = Color(0xF0141422),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                ) {
                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No se pudo mostrar el reproductor", color = Txt, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(pageError ?: "", color = Mut, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                pageError = null
                                rendererFailed = false
                                retryKey++
                                pageLoading = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Acc2)
                        ) { Text("Reintentar") }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text("${s.t} · Ep. $ep", color = Txt, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(
                    status.ifBlank { if (autoNext) "Siguiente automático activado" else "Siguiente automático desactivado" },
                    color = Mut, fontSize = 10.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = { autoNext = !autoNext; Diag.log("AUTO-NEXT=${autoNext}") },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Filled.Autorenew, contentDescription = if (autoNext) "Desactivar siguiente automático" else "Activar siguiente automático",
                    tint = if (autoNext) Color(0xFF8BE99B) else Mut, modifier = Modifier.size(21.dp))
            }
            if (ep < s.le) {
                IconButton(
                    onClick = { Diag.log("Boton siguiente episodio"); onEpisodeEnded() },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Siguiente episodio", tint = Acc2, modifier = Modifier.size(24.dp))
                }
            }
            val fallback = embeds.firstOrNull()
                ?: (if (s.md.isNotEmpty()) mdEpUrl(s.md, ep) else sdEpUrl(s.sd, ep))
            IconButton(
                onClick = { openExternal(fallback) },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Filled.OpenInBrowser, contentDescription = "Abrir en navegador", tint = Acc, modifier = Modifier.size(21.dp))
            }
        }
    }
}
