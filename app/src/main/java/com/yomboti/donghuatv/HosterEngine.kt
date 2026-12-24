package com.yomboti.donghuatv
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
data class HosterCandidate(
    val url: String,
    val label: String,
    val sourceId: String = "",
    val referer: String = ""
)
data class DirectStream(
    val url: String,
    val mimeType: String,
    val headers: Map<String, String>,
    val server: String
)
data class ServerProbe(
    val status: Int?,
    val message: String,
    val reachable: Boolean
)
/**
 * Android adaptation of the public Apache-2.0 MundoDonghua plugin parsing approach
 * and the inline StreamWish/VidHide extractors from Kino Resolver.
 * JavaScript-gated hosters deliberately remain embedded WebView candidates.
 */
object HosterEngine {
    private const val MD = "https://www.mundodonghua.com/"
    private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private const val MAX_HTML = 2 * 1024 * 1024
    private val packerCall = Regex("""\}\s*\(\s*'((?:\\'|[^'])*)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'((?:\\'|[^'])*)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)
    private val alpha = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    fun label(url: String): String {
        val h = runCatching { URL(url).host.lowercase(Locale.ROOT).removePrefix("www.") }.getOrDefault(url)
        return when {
            "ok.ru" in h || "odnoklassniki" in h -> "OK.ru"
            "rumble" in h -> "Rumble"
            "dailymotion" in h -> "Dailymotion"
            listOf("embedwish", "streamwish", "hlswish", "strwish", "wishembed", "hglink", "vibuxer", "wishfast", "flaswish", "obeywish", "cdnwish", "playerwish", "streamhg", "cybervynx").any { it in h } -> "StreamWish / EmbedWish"
            listOf("vidhide", "filelions", "lionsflix", "kravaxxa", "dintezuvio", "minochinos").any { it in h } -> "VidHide"
            "morencius" in h -> "Morencius"
            listOf("bysekoze", "filemoon", "fmoon", "moonplayer").any { it in h } -> "Filemoon"
            "voe" in h -> "VOE"
            "streamtape" in h || "strtape" in h || "stape" in h -> "StreamTape"
            "mp4upload" in h -> "MP4Upload"
            "vidoza" in h || "videzz" in h -> "Vidoza"
            "uqload" in h -> "UQLoad"
            "vidmoly" in h -> "VidMoly"
            "streamvid" in h || "vidstreamz" in h -> "StreamVid"
            "fastream" in h -> "Fastream"
            "streamhide" in h || "playhide" in h || "guccihide" in h -> "StreamHide"
            "supervideo" in h -> "SuperVideo"
            "vimeos" in h -> "Vimeos"
            "goodstream" in h -> "GoodStream"
            "nupload" in h -> "Nupload"
            "mixdrop" in h -> "MixDrop"
            "wolfstream" in h || "aparat.cam" in h -> "WolfStream"
            "lulu" in h -> "LuluStream"
            "gamovideo" in h -> "GamoVideo"
            "dood" in h -> "DoodStream"
            "hexload" in h -> "Hexload"
            "savefiles" in h || "streamhls" in h -> "SaveFiles"
            "rpmvid" in h -> "RPMVid"
            "sendvid" in h -> "SendVid"
            "vidguard" in h || "listeamed" in h || "vembed" in h -> "VidGuard"
            "vidara" in h -> "Vidara"
            "disk.yandex" in h || "yadi.sk" in h -> "Yandex Disk"
            "area-documental" in h -> "Área Documental"
            "abyssplayer" in h -> "Abyss"
            "hubcloud" in h -> "HubCloud"
            "turboembed" in h || "vidhigh-play" in h -> "TurboEmbed"
            else -> h
        }
    }
    fun parseMundoDonghua(html: String, pageUrl: String = MD): List<HosterCandidate> {
        val out = linkedMapOf<String, HosterCandidate>()
        for (match in packerCall.findAll(html)) {
            val payload = match.groupValues[1].replace("\\'", "'")
            val radix = match.groupValues[2].toIntOrNull() ?: continue
            val keys = match.groupValues[4].split("|")
            val decoded = runCatching { unpack(payload, radix, keys) }.getOrNull() ?: continue
            val id = Regex("""\x24\(["']#?([a-zA-Z0-9_-]+?)(?:_tab)?["']\)""")
                .find(decoded)?.groupValues?.get(1) ?: Regex("""id\s*=\s*["']([a-zA-Z0-9_-]+)["']""").find(decoded)?.groupValues?.get(1).orEmpty()
            val iframe = Regex("""<iframe\s+[^>]*src=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE).find(decoded)?.groupValues?.get(1)
            val file = Regex("""file\s*:\s*["']([^"']+)["']""").find(decoded)?.groupValues?.get(1)
            val raw = iframe ?: file ?: continue
            val absolute = absolute(raw, pageUrl) ?: continue
            if (!absolute.startsWith("http")) continue
            val candidate = HosterCandidate(absolute, label(absolute), id, pageUrl)
            out.putIfAbsent(absolute, candidate)
        }
        if (out.isEmpty()) {
            val iframeRe = Regex("""<(?:iframe|source)[^>]+(?:src|data-src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            iframeRe.findAll(html).forEach { m ->
                val absolute = absolute(m.groupValues[1], pageUrl) ?: return@forEach
                if (absolute.startsWith("http")) out.putIfAbsent(absolute, HosterCandidate(absolute, label(absolute), referer = pageUrl))
            }
        }
        return out.values.toList()
    }
    private fun unpackPage(source: String): String {
        return packerCall.findAll(source).mapNotNull { match ->
            val payload = match.groupValues[1].replace("\\'", "'")
            val radix = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val words = match.groupValues[4].split("|")
            runCatching { unpack(payload, radix, words) }.getOrNull()
        }.joinToString("\n")
    }

    private fun unpack(payload: String, radix: Int, words: List<String>): String {
        require(radix in 2..62)
        fun number(token: String): Int {
            var value = 0L
            token.forEach { ch ->
                val digit = alpha.indexOf(ch)
                if (digit < 0 || digit >= radix) return -1
                value = value * radix + digit
                if (value > Int.MAX_VALUE) return -1
            }
            return value.toInt()
        }
        return Regex("""\b[0-9a-zA-Z]+\b""").replace(payload) { m ->
            val index = number(m.value)
            if (index >= 0 && index < words.size && words[index].isNotEmpty()) words[index] else m.value
        }
    }
    private fun absolute(raw: String, base: String): String? = runCatching { URL(URL(base), raw.replace("\\/", "/")).toString() }.getOrNull()
    suspend fun resolveDirect(candidate: HosterCandidate): DirectStream? = withContext(Dispatchers.IO) {
        val host = runCatching { URL(candidate.url).host.lowercase(Locale.ROOT) }.getOrDefault("")
        val isWish = listOf("embedwish", "streamwish", "hlswish", "strwish", "wishembed", "hglink", "vibuxer", "wishfast", "flaswish", "obeywish", "cdnwish", "playerwish", "streamhg", "cybervynx").any { host.contains(it) }
        val isHide = listOf("vidhide", "filelions", "lionsflix", "kravaxxa", "dintezuvio", "minochinos", "morencius").any { host.contains(it) }
        if (!isWish && !isHide) return@withContext null
        val origin = runCatching { URL(candidate.url).let { "${it.protocol}://${it.host}" } }.getOrDefault(candidate.referer)
        val html = requestText(candidate.url, mapOf("Referer" to (origin + "/"), "User-Agent" to DESKTOP_UA)) ?: return@withContext null
        val scan = html + "\n" + unpackPage(html)
        val keys = if (isWish) listOf("hls4", "hls2", "hls3") else listOf("hls4", "hls2")
        var found: String? = null
        for (key in keys) {
            val pattern = Regex("""["']${key}["']\s*:\s*["']([^"']+)["']""")
            val m = pattern.find(scan)
            if (m != null) { found = m.groupValues[1].replace("\\/", "/"); break }
        }
        if (found == null) found = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(scan)?.groupValues?.get(1)
        val media = found?.let { absolute(it, origin) } ?: return@withContext null
        DirectStream(
            url = media,
            mimeType = "application/vnd.apple.mpegurl",
            headers = buildMap {
                put("User-Agent", DESKTOP_UA)
                put("Referer", origin + "/")
                if (isWish) put("Origin", origin)
            },
            server = candidate.label
        )
    }
    suspend fun probeMedia(stream: DirectStream): ServerProbe = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(stream.url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 10000
            c.readTimeout = 10000
            c.requestMethod = "GET"
            c.setRequestProperty("Range", "bytes=0-2047")
            c.setRequestProperty("Accept", "application/vnd.apple.mpegurl, application/x-mpegURL, video/*, audio/*, */*")
            stream.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            try {
                val code = c.responseCode
                val contentType = (c.getHeaderField("Content-Type") ?: "unknown").substringBefore(";").trim().lowercase(Locale.ROOT)
                val input = if (code >= 400) c.errorStream else c.inputStream
                val out = ByteArrayOutputStream()
                input?.use { source ->
                    val buffer = ByteArray(512)
                    var total = 0
                    while (total < 2048) {
                        val n = source.read(buffer, 0, minOf(buffer.size, 2048 - total))
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        total += n
                    }
                }
                val prefix = out.toByteArray()
                val text = prefix.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                val lower = text.take(512).lowercase(Locale.ROOT)
                val isHtml = lower.startsWith("<!doctype html") || lower.startsWith("<html") || lower.contains("<html")
                val isHls = text.startsWith("#EXTM3U")
                val mediaMime = contentType.startsWith("video/") ||
                    contentType.startsWith("audio/") ||
                    contentType.contains("mpegurl") ||
                    contentType.contains("dash+xml") ||
                    contentType == "application/mp4"
                val binaryPayload = prefix.take(32).any { it == 0.toByte() }
                val successfulHttp = code in 200..299
                val validMediaResponse = successfulHttp && !isHtml && (isHls || mediaMime || (contentType == "application/octet-stream" && binaryPayload))
                val detail = when {
                    code == 404 -> "HTTP 404: enlace inexistente o caducado"
                    code == 403 || code == 401 -> "HTTP $code: acceso bloqueado; no se considera flujo válido"
                    !successfulHttp -> "HTTP $code: respuesta no válida para vídeo"
                    isHtml -> "HTTP $code pero devolvió HTML/página de error, no el vídeo"
                    isHls -> "Manifiesto HLS válido (HTTP $code)"
                    mediaMime -> "Respuesta multimedia $contentType (HTTP $code)"
                    binaryPayload -> "Respuesta binaria compatible (HTTP $code, $contentType)"
                    else -> "HTTP $code pero el contenido no parece un manifiesto ni un archivo multimedia ($contentType)"
                }
                ServerProbe(code, detail, validMediaResponse)
            } finally { c.disconnect() }
        }.getOrElse { e ->
            ServerProbe(null, "CDN no verificable: ${e.javaClass.simpleName}: ${e.message ?: "sin respuesta"}", false)
        }
    }

    suspend fun probe(candidate: HosterCandidate): ServerProbe = withContext(Dispatchers.IO) {
        val result = runCatching {
            val c = URL(candidate.url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 9000
            c.readTimeout = 9000
            c.requestMethod = "GET"
            c.setRequestProperty("Range", "bytes=0-1023")
            c.setRequestProperty("User-Agent", DESKTOP_UA)
            c.setRequestProperty("Referer", candidate.referer.ifBlank { MD })
            c.setRequestProperty("Accept", "*/*")
            try {
                val code = c.responseCode
                val reachable = code in 200..299
                ServerProbe(code, when {
                    code in 200..299 -> "Página responde (HTTP $code); reproducción aún sin confirmar"
                    code == 404 -> "HTTP 404: página o embed no encontrado"
                    code == 401 || code == 403 -> "HTTP $code: acceso bloqueado; no se marca como disponible"
                    else -> "Respuesta HTTP $code"
                }, reachable)
            } finally { c.disconnect() }
        }.getOrElse { e ->
            ServerProbe(null, "No verificable: ${e.javaClass.simpleName}: ${e.message ?: "sin respuesta"}", false)
        }
        result
    }
    private fun requestText(url: String, headers: Map<String, String>): String? {
        val c = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        c.instanceFollowRedirects = true
        c.connectTimeout = 12000
        c.readTimeout = 15000
        c.setRequestProperty("Accept-Encoding", "gzip")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return try {
            if (c.responseCode !in 200..299) return null
            val input = c.inputStream
            val bytes = input.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0 || total >= MAX_HTML) break
                    val take = minOf(n, MAX_HTML - total)
                    out.write(buffer, 0, take)
                    total += take
                }
                out.toByteArray()
            }
            val decoded = if (c.contentEncoding?.contains("gzip", true) == true) {
                java.util.zip.GZIPInputStream(bytes.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else bytes.toString(Charsets.UTF_8)
            decoded
        } catch (_: Exception) { null } finally { c.disconnect() }
    }
}