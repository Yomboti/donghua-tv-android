package com.yomboti.donghuatv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class LabServerResult(
    val url: String,
    val label: String,
    val page: String = "Pendiente",
    val kino: String = "Pendiente",
    val legacy: String = "Pendiente",
    val media: String = "Sin flujo directo",
    val stream: DirectStream? = null,
    val running: Boolean = false
)

@Composable
fun TestingLabScreen(
    seriesTitle: String,
    episode: Int,
    embeds: List<String>,
    runtime: KinoResolverRuntime?,
    onBack: () -> Unit,
    onOpenEmbed: (String) -> Unit,
    onPlayDirect: (DirectStream) -> Unit
) {
    val scope = rememberCoroutineScope()
    val rows = remember { mutableStateListOf<LabServerResult>() }
    var running by remember { mutableStateOf(false) }
    var includePageProbe by remember { mutableStateOf(true) }
    var includeKino by remember { mutableStateOf(true) }
    var includeLegacy by remember { mutableStateOf(true) }
    var includeMediaProbe by remember { mutableStateOf(true) }
    var batchFinished by remember { mutableStateOf(false) }

    fun update(index: Int, transform: (LabServerResult) -> LabServerResult) {
        if (index in rows.indices) rows[index] = transform(rows[index])
    }

    fun runBatch() {
        if (running || embeds.isEmpty()) return
        running = true
        batchFinished = false
        rows.clear()
        rows.addAll(embeds.distinct().map {
            LabServerResult(it, HosterEngine.label(it), running = true)
        })
        scope.launch {
            Diag.log("LAB START serie=$seriesTitle ep=$episode servers=${rows.size} kino=$includeKino legacy=$includeLegacy")
            for (index in rows.indices) {
                val url = rows[index].url
                val label = rows[index].label
                val referer = if (url.contains("ok.ru") || url.contains("rumble") || url.contains("dailymotion"))
                    "https://seriesdonghua.com/" else "https://www.mundodonghua.com/"
                val candidate = HosterCandidate(url, label, referer = referer)
                if (includePageProbe) {
                    val p = HosterEngine.probe(candidate)
                    update(index) { it.copy(page = "${p.status ?: "—"} · ${p.message}") }
                    Diag.log("LAB PAGE $label HTTP=${p.status} reachable=${p.reachable}")
                } else update(index) { it.copy(page = "Omitido por configuración") }

                var best: DirectStream? = null
                if (includeKino) {
                    val resolved = runCatching {
                        runtime?.resolve(url, referer)
                    }.getOrElse {
                        Diag.log("LAB KINO $label ERROR ${it.javaClass.simpleName}: ${it.message}")
                        null
                    }
                    if (resolved == null) {
                        update(index) { it.copy(kino = if (runtime == null) "Motor Kino no disponible" else "Error de resolución") }
                    } else {
                        val streams = resolved.streams
                        update(index) {
                            it.copy(kino = "${streams.size} flujo(s) · ${resolved.error ?: "sin error"}")
                        }
                        Diag.log("LAB KINO $label streams=${streams.size} error=${resolved.error ?: "none"}")
                        if (includeMediaProbe) {
                            for (stream in streams.take(5)) {
                                val mime = when (stream.kind.lowercase()) {
                                    "hls" -> "application/vnd.apple.mpegurl"
                                    "dash" -> "application/dash+xml"
                                    else -> "video/mp4"
                                }
                                val direct = DirectStream(stream.url, mime, stream.headers, stream.server)
                                val p = HosterEngine.probeMedia(direct)
                                Diag.log("LAB KINO_MEDIA $label kind=${stream.kind} HTTP=${p.status} valid=${p.reachable} ${p.message}")
                                if (p.reachable && best == null) best = direct
                            }
                        }
                    }
                } else update(index) { it.copy(kino = "Omitido por configuración") }

                if (includeLegacy) {
                    val legacy = runCatching { HosterEngine.resolveDirect(candidate) }.getOrNull()
                    if (legacy == null) {
                        update(index) { it.copy(legacy = "Sin extractor nativo para este host") }
                    } else if (includeMediaProbe) {
                        val p = HosterEngine.probeMedia(legacy)
                        update(index) {
                            it.copy(legacy = "Enlace extraído", media = "${p.status ?: "—"} · ${p.message}",
                                stream = if (p.reachable && best == null) legacy else it.stream)
                        }
                        if (p.reachable && best == null) best = legacy
                        Diag.log("LAB LEGACY $label HTTP=${p.status} valid=${p.reachable} ${p.message}")
                    } else {
                        update(index) { it.copy(legacy = "Enlace extraído; prueba multimedia desactivada", stream = legacy) }
                        if (best == null) best = legacy
                    }
                } else update(index) { it.copy(legacy = "Omitido por configuración") }

                if (best != null) {
                    update(index) { it.copy(media = "Flujo candidato validado; reproducción real pendiente", stream = best) }
                } else if (includeMediaProbe && includeKino) {
                    update(index) { it.copy(media = if (it.media == "Sin flujo directo") "Ningún flujo superó la prueba inicial" else it.media) }
                }
                update(index) { it.copy(running = false) }
            }
            running = false
            batchFinished = true
            Diag.log("LAB END serie=$seriesTitle ep=$episode")
        }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Volver", color = Acc2) }
            Spacer(Modifier.weight(1f))
            Text("LABORATORIO", color = Acc, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Text(seriesTitle, color = Txt, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Episodio $episode · ${embeds.size} servidor(es) detectado(s)", color = Mut, fontSize = 12.sp)
        Text(
            "Ejecuta las rutas de resolución en serie para evitar saturar los servidores. La prueba HTTP no demuestra que el vídeo se reproduzca.",
            color = Mut, fontSize = 11.sp
        )
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Constructor de pruebas", color = Txt, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includePageProbe, { includePageProbe = it }, colors = CheckboxDefaults.colors(checkedColor = Acc))
                    Text("HTTP del servidor", color = Txt, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeKino, { includeKino = it }, colors = CheckboxDefaults.colors(checkedColor = Acc))
                    Text("Kino Resolver · extractores integrados", color = Txt, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeLegacy, { includeLegacy = it }, colors = CheckboxDefaults.colors(checkedColor = Acc))
                    Text("Extractores nativos de respaldo", color = Txt, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeMediaProbe, { includeMediaProbe = it }, colors = CheckboxDefaults.colors(checkedColor = Acc))
                    Text("Validación inicial HLS / MP4 / DASH", color = Txt, fontSize = 12.sp)
                }
                Button(
                    onClick = { runBatch() },
                    enabled = !running && embeds.isNotEmpty() && (includePageProbe || includeKino || includeLegacy),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Acc)
                ) {
                    Text(if (running) "Ejecutando batería…" else "EJECUTAR TODAS LAS PRUEBAS")
                }
                if (batchFinished) Text("Batería terminada. Abre cada embed o flujo para confirmar vídeo y audio.", color = Color(0xFFFFC266), fontSize = 11.sp)
            }
        }

        if (embeds.isEmpty()) {
            Text("Primero carga un episodio para detectar sus servidores.", color = Mut)
        }
        rows.forEachIndexed { index, row ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.label, color = Txt, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (row.running) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Acc)
                    }
                    Text(row.url, color = Mut, fontSize = 9.sp, maxLines = 2)
                    Text("HTTP: ${row.page}", color = Mut, fontSize = 10.sp)
                    Text("Kino: ${row.kino}", color = Mut, fontSize = 10.sp)
                    Text("Nativo: ${row.legacy}", color = Mut, fontSize = 10.sp)
                    Text("Media: ${row.media}", color = if (row.stream != null) Color(0xFFFFC266) else Mut, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onOpenEmbed(row.url) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp)) {
                            Text("Abrir WebView", fontSize = 10.sp)
                        }
                        if (row.stream != null) {
                            Button(onClick = { onPlayDirect(row.stream) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Acc2)) {
                                Text("Probar Media3", fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
