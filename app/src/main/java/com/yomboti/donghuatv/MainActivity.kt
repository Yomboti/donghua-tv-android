package com.yomboti.donghuatv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material3.*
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
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
fun serverRank(u: String): Int {
    val h = hostOf(u).lowercase()
    return when {
        h.contains("ok.ru") || h.contains("odnoklassniki") -> 0
        h.contains("rumble") -> 1
        h.contains("dailymotion") -> 2
        h.contains("embedwish") || h.contains("streamhg") || h.contains("wish") -> 3
        h.contains("bysekoze") || h.contains("filemoon") || h.contains("fmoon") -> 4
        h.contains("morencius") -> 5
        h.contains("voe") -> 9
        else -> 6
    }
}
fun sortEmbeds(list: List<String>): List<String> =
    list.distinct().sortedBy { serverRank(it) }

// ---------- Log de diagnóstico visible ----------
object Diag {
    val lines = mutableStateListOf<String>()
    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        lines.add("[$t] $msg")
        if (lines.size > 120) lines.removeAt(0)
        try { android.util.Log.d("DonghuaDiag", msg) } catch (_: Throwable) {}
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
    c.connectTimeout = 15000; c.readTimeout = 20000
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
    c.setRequestProperty("Accept-Encoding", "identity")
    c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
    c.setRequestProperty("Accept-Language", "es-CU,es;q=0.9,en;q=0.8")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    val code = c.responseCode
    val raw: ByteArray = try { c.inputStream.readBytes() } catch (e: Exception) {
        try { c.errorStream?.readBytes() ?: ByteArray(0) } catch (_: Exception) { ByteArray(0) }
    }
    val isGzip = raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
    val bodyBytes = if (isGzip) {
        try { java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(raw)).readBytes() }
        catch (e: Exception) { Diag.log("gzip ERROR ${e.message}"); raw }
    } else raw
    val body = bodyBytes.toString(Charsets.UTF_8)
    val declaredLen = try { c.contentLengthLong } catch (_: Throwable) { -1L }
    Diag.log("GET $url -> $code (${body.length} bytes) lenCabecera=$declaredLen packer=${body.split("eval(function(p,a,c,k,e,d)").size - 1}")
    val hdrs = mutableMapOf<String, String>()
    c.headerFields.forEach { (k, v) -> if (k != null && v.isNotEmpty()) hdrs[k.lowercase()] = v.joinToString(", ") }
    hdrs["__code__"] = code.toString()
    c.disconnect()
    return body to hdrs
}

suspend fun mdEmbeds(slug: String, n: Int): List<String> = withContext(Dispatchers.IO) {
    var lastOut: List<String> = emptyList()
    for (attempt in 1..3) {
        try {
            val html = httpGet(mdEpUrl(slug, n)).first
            val out = extractMdEmbeds(html)
            Diag.log("MD ep$n intento$attempt embeds=${out.size} " + out.take(2).joinToString(" | "))
            if (out.isNotEmpty()) return@withContext out
            lastOut = out
            if (attempt < 3) { Diag.log("MD ep$n pagina corta (${html.length} bytes), reintentando..."); delay(700) }
        } catch (e: Exception) { Diag.log("MD ep$n intento$attempt ERROR ${e.message}") }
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
        val cookie = cookieRaw.split(", ").map { it.substringBefore(";") }.filter { it.contains("=") }.joinToString("; ")
        val out = mutableListOf<String>()
        for (idx in 0..3) {
            try {
                val body = """{"video_id":${vid.toInt()},"server_index":$idx}"""
                val conn = URL("https://seriesdonghua.com/api/player/get-server").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.connectTimeout = 15000; conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8)")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept-Encoding", "identity")
                conn.setRequestProperty("X-CSRF-TOKEN", csrf)
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Referer", epUrl)
                if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
                conn.outputStream.use { it.write(body.toByteArray()) }
                val resp = conn.inputStream.bufferedReader().readText()
                val emb = Regex(""""embed_url"\s*:\s*"([^"]+)"""").find(resp)?.groupValues?.get(1)
                Diag.log("SD server$idx -> " + (emb?.take(70) ?: "sin embed"))
                if (emb != null) out.add(emb.replace("\\/", "/"))
                conn.disconnect()
            } catch (e: Exception) { Diag.log("SD server$idx ERROR ${e.message}") }
        }
        Diag.log("SD ep$n embeds=${out.size}")
        out
    } catch (e: Exception) { emptyList() }
}

// ---------- Main ----------
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Acc, background = Bg, surface = Panel)) {
                DonghuaApp()
            }
        }
    }
}

@Composable
fun DonghuaApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<List<SeriesItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<SeriesItem?>(null) }
    var curEp by remember { mutableStateOf(1) }
    var embedUrl by remember { mutableStateOf<String?>(null) }
    var embedList by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        catalog = loadCatalog(ctx)
        loading = false
    }

    val results = remember(query, catalog) {
        if (query.isBlank()) catalog
        else catalog.map { it to fuzzyScore(query, it.t) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }
    }

    fun openSeries(s: SeriesItem) {
        selected = s; curEp = 1
        embedUrl = null; embedList = emptyList(); status = "Elige un episodio"
    }

    suspend fun loadEpisode(s: SeriesItem, n: Int) {
        busy = true; status = "Buscando reproductor…"; embedUrl = null; embedList = emptyList()
        val embeds = mutableListOf<String>()
        if (s.md.isNotEmpty() && n <= s.mdLe) embeds += mdEmbeds(s.md, n)
        if (s.sd.isNotEmpty() && n <= s.sdLe) embeds += sdEmbeds(s.sd, n)
        if (embeds.isEmpty() && s.sd.isNotEmpty() && n <= s.sdLe) {
            Diag.log("EP sin embeds con MD+SD, reintentando SD una vez")
            embeds += sdEmbeds(s.sd, n)
        }
        if (embeds.isEmpty() && s.md.isNotEmpty() && n <= s.mdLe) {
            Diag.log("EP sin embeds, reintentando MD una vez")
            embeds += mdEmbeds(s.md, n)
        }
        val sorted = sortEmbeds(embeds)
        embedList = sorted
        embedUrl = sorted.firstOrNull()
        Diag.log("ORDER " + sorted.joinToString(" | ") { "${serverRank(it)}:${hostOf(it)}" })
        Diag.log("EP ${s.t} #$n total=${sorted.size} primero=${sorted.firstOrNull()?.take(80) ?: "NINGUNO"}")
        status = if (embeds.isEmpty()) "Sin reproductor directo: abre el episodio en el navegador." else "Reproductor listo"
        busy = false
    }

    BackHandler(selected != null) { selected = null }

    Scaffold(
        containerColor = Bg,
        topBar = {
            Surface(color = Bg) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selected != null) {
                        IconButton(onClick = { selected = null }) {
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
            } else {
                // ------- Serie: reproductor + episodios -------
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    PlayerBox(embedUrl, busy, status, s, curEp, embedList, onEpisodeEnded = {
                        if (curEp < s.le) {
                            val nxt = curEp + 1
                            Diag.log("AUTO-NEXT episodio $curEp termino -> cargando $nxt")
                            curEp = nxt
                            scope.launch { loadEpisode(s, nxt) }
                        } else {
                            Diag.log("AUTO-NEXT era el ultimo episodio")
                            status = "Serie terminada"
                        }
                    }) { url ->
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                    if (embedList.size > 1) {
                        Text("Servidor:", color = Mut, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            embedList.forEachIndexed { idx, u ->
                                FilterChip(
                                    selected = u == embedUrl,
                                    onClick = { embedUrl = u; status = "Reproductor listo" },
                                    label = { Text("Server ${idx + 1}") }
                                )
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
                        "Episodios 1–${s.le} verificados · Toca uno para cargarlo aquí, sin salir.",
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
                                    .clickable { curEp = n; scope.launch { loadEpisode(s, n) } },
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
fun PlayerBox(embedUrl: String?, busy: Boolean, status: String, s: SeriesItem, ep: Int, embeds: List<String>, onEpisodeEnded: () -> Unit = {}, openExternal: (String) -> Unit) {
    val ctx = LocalContext.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            player?.release(); player = null
            webView?.destroy(); webView = null
        }
    }
    var autoNext by remember { mutableStateOf(true) }
    var nextFiredFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(embedUrl, autoNext) {
        if (embedUrl == null || !autoNext) return@LaunchedEffect
        Diag.log("AUTO-NEXT vigilando fin de episodio (cada 2.5s)")
        while (isActive) {
            delay(2500)
            val wv = webView ?: continue
            val script = "(function(){try{var v=document.querySelector('video');if(v){if(v.ended)return 'ended';if(v.duration>0&&v.currentTime>0&&(v.duration-v.currentTime)<3)return 'ended';return 'playing';}var j=null;try{j=window.jwplayer&&jwplayer();}catch(e){}if(j){try{if(j.getState&&j.getState()==='idle')return 'ended';}catch(e){}}var dm=null;try{dm=window.DM&&DM.player;}catch(e){}if(dm&&dm.ended)return 'ended';return 'novideo';}catch(e){return 'novideo';}})()"
            wv.evaluateJavascript(script) { result ->
                val state = (result ?: "").trim().removeSurrounding("\"")
                if (state == "ended" && nextFiredFor != embedUrl) {
                    nextFiredFor = embedUrl
                    Diag.log("AUTO-NEXT fin detectado en el reproductor")
                    onEpisodeEnded()
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(Color.Black, RoundedCornerShape(16.dp))) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            if (embedUrl != null) {
                AndroidView(factory = { c ->
                    android.webkit.WebView(c).apply {
                        webView = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.setSupportZoom(true)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        @Suppress("DEPRECATION")
                        settings.setGeolocationEnabled(false)
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                        try {
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        } catch (_: Throwable) {}
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: android.webkit.WebView?, newProgress: Int) {
                                if (newProgress == 100) Diag.log("WV progress 100")
                            }
                            override fun onConsoleMessage(cm: android.webkit.ConsoleMessage?): Boolean {
                                Diag.log("WV console ${cm?.message()?.take(120)}")
                                return true
                            }
                        }
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                Diag.log("WV start ${url?.take(90)}")
                            }
                            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                Diag.log("WV finish ${url?.take(90)}")
                            }
                            @Suppress("OVERRIDE_DEPRECATION")
                            override fun onReceivedError(view: android.webkit.WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                                Diag.log("WV error $errorCode $description @ ${failingUrl?.take(90)}")
                            }
                            override fun onReceivedHttpError(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?, errorResponse: android.webkit.WebResourceResponse?) {
                                val bodyTxt = try {
                                    val st = errorResponse?.data?.readBytes()?.toString(Charsets.UTF_8) ?: ""
                                    st.replace(Regex("\\s+"), " ").take(160)
                                } catch (_: Throwable) { "" }
                                Diag.log("WV HTTP ${errorResponse?.statusCode} @ ${request?.url?.toString()?.take(90)} body=$bodyTxt")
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
                }, modifier = Modifier.fillMaxSize())
            } else {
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
        }
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("${s.t} — Episodio $ep", color = Txt, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(if (autoNext) "Siguiente automatico: SI (toca para quitar)" else "Siguiente automatico: NO (toca para poner)", color = if (autoNext) Color(0xFF8BE99B) else Mut, fontSize = 11.sp, modifier = Modifier.clickable { autoNext = !autoNext; Diag.log("AUTO-NEXT=${autoNext}") })
                Text(status, color = Mut, fontSize = 11.sp)
            }
            val fallback = embeds.firstOrNull()
                ?: (if (s.md.isNotEmpty()) mdEpUrl(s.md, ep) else sdEpUrl(s.sd, ep))
            if (ep < s.le) {
                Button(
                    onClick = { Diag.log("Boton siguiente episodio"); onEpisodeEnded() },
                    colors = ButtonDefaults.buttonColors(containerColor = Acc2),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Siguiente ep. $ep", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { openExternal(fallback) },
                colors = ButtonDefaults.buttonColors(containerColor = Acc),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Abrir en navegador", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
