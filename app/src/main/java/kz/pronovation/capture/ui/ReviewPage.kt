package kz.pronovation.capture.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kz.pronovation.capture.R
import kz.pronovation.capture.CaptureApp
import kz.pronovation.capture.review.*
import kz.pronovation.capture.storage.Clip

@Composable internal fun ModelPanel(app: CaptureApp) {
    val ready by app.analysis.ready.collectAsStateWithLifecycle()
    val task by app.analysis.state.collectAsStateWithLifecycle()
    Panel {
        GroupTitle(R.drawable.studio_chip, "Модели на телефоне")
        Text(if (ready) "Whisper и Qwen готовы" else "Загрузите Whisper и Qwen · 1,31 ГБ",
            style = MaterialTheme.typography.titleMedium)
        if (!ready) {
            Text("После загрузки расшифровка и карточка работают без интернета. Записи остаются на телефоне.")
            if (task.clipId == null && task.message.isNotBlank()) Text(task.message)
            if (task.running && task.clipId == null)
                TextButton(onClick = { app.analysis.cancel() }) { Text("Приостановить загрузку") }
            else Button(enabled = !task.running, onClick = { app.analysis.download() }) { Text("Загрузить модели") }
        }
    }
}
@Composable internal fun ReviewPage(app: CaptureApp, clip: Clip, modifier: Modifier, inCall: Boolean,
                                   back: () -> Unit, playing: Boolean, stop: () -> Unit, listen: (Long) -> Unit) {
    val row by remember(clip.id) { app.library.reviews.watch(clip.id) }.collectAsStateWithLifecycle(null)
    val lines = remember(row?.transcript) { row?.let { decodeLines(it.transcript) }.orEmpty() }
    val findings = remember(row?.findings) { row?.findings?.let { decodeFindings(it) }.orEmpty() }
    val ready by app.analysis.ready.collectAsStateWithLifecycle()
    val task by app.analysis.state.collectAsStateWithLifecycle()
    var transcript by rememberSaveable(clip.id) { mutableStateOf(false) }
    var edit by rememberSaveable(clip.id) { mutableIntStateOf(-1) }
    var confirmRecognition by rememberSaveable(clip.id) { mutableStateOf(false) }
    var draft by rememberSaveable(clip.id) { mutableStateOf("") }
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick = back) { Text("‹  Записи") }; Heading(clip.title) }
        if (clip.id.endsWith("_demo")) item { Text("Учебный разговор с синтетическими голосами.") }
        if (playing) item { OutlinedButton(onClick = stop) { Text("Остановить воспроизведение") } }
        if (!ready) item { ModelPanel(app) }
        item {
            if (ready && (!task.running || task.clipId != clip.id)) Button(
                enabled = !inCall && !task.running, onClick = { app.analysis.analyze(clip.id) }) {
                Text(if (lines.isEmpty()) "Расшифровать и создать карточку" else "Сформировать карточку заново")
            }
            if (inCall) Text("Разбор доступен после завершения звонка")
            if (task.clipId == clip.id && task.message.isNotEmpty()) {
                Text(task.message)
                if (task.running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { app.analysis.cancel() }) { Text("Остановить после текущего этапа") }
                }
            }
        }
        if (lines.isNotEmpty()) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !transcript, onClick = { transcript = false }, label = { Text("Карточка") })
                FilterChip(selected = transcript, onClick = { transcript = true }, label = { Text("Расшифровка") })
            }
        }
        if (transcript && lines.isNotEmpty() && ready) item {
            TextButton(enabled = !task.running && !inCall, onClick = { confirmRecognition = true }) {
                Text("Распознать аудио заново")
            }
        }
        if (transcript) itemsIndexed(lines) { i, line ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(line.speaker, Modifier.weight(1f), style = studioType.titleMedium,
                        color = if (line.channel == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(line.time, style = technical, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(readableSpeech(line.text), style = studioType.bodyLarge)
                Row {
                    TextButton(enabled = !inCall, onClick = { listen(line.ms) }) { Text("Прослушать") }
                    TextButton(enabled = !task.running, onClick = { edit = i; draft = line.text }) { Text("Исправить") }
                }
            }
        } else if (row?.findings != null) {
            itemsIndexed(cardTitles) { field, title ->
                FindingCard(field, title, findings.filter { it.field == field }, lines, inCall, listen)
            }
        } else if (lines.isNotEmpty()) item { Text("Расшифровка сохранена. Карточка ещё не готова.") }
    }
    if (confirmRecognition) AlertDialog(onDismissRequest = { confirmRecognition = false },
        title = { Text("Распознать аудио заново?") },
        text = { Text("После распознавания новый текст заменит текущую расшифровку и ваши правки.") },
        confirmButton = { TextButton(enabled = !inCall && !task.running, onClick = {
            confirmRecognition = false
            app.analysis.analyze(clip.id, recognizeAgain = true)
        }) { Text("Распознать") } },
        dismissButton = { TextButton(onClick = { confirmRecognition = false }) { Text("Отмена") } })
    if (edit in lines.indices) AlertDialog(onDismissRequest = { edit = -1 }, title = { Text("Исправить реплику") },
        text = { OutlinedTextField(draft, { draft = it.take(1000) }, label = { Text(lines[edit].speaker) }) },
        confirmButton = { TextButton(enabled = draft.isNotBlank() && !task.running, onClick = {
            app.analysis.correct(clip.id, edit, draft); edit = -1
        }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = { edit = -1 }) { Text("Отмена") } })
}


private val fieldIcons = listOf(R.drawable.studio_wave, R.drawable.studio_mic, R.drawable.studio_check, R.drawable.studio_alert)
private val missing = listOf("Тему не удалось определить.", "Конкретную просьбу не удалось выделить.",
    "Подтверждённую договорённость не удалось выделить.", "Явных признаков эскалации не найдено.")

@Composable private fun FindingCard(field: Int, title: String, entries: List<Finding>, lines: List<Line>,
                                    inCall: Boolean, listen: (Long) -> Unit) {
    val c = MaterialTheme.colorScheme
    var expanded by rememberSaveable(entries) { mutableStateOf(false) }
    val alert = field == 3 && entries.isNotEmpty()
    val tint = when {
        alert -> c.error
        field == 2 && entries.isNotEmpty() -> c.tertiary
        field == 3 -> c.onSurfaceVariant
        else -> c.primary
    }
    val surface = if (field == 0) c.primaryContainer else c.surfaceContainer
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = surface,
        contentColor = if (field == 0) c.onPrimaryContainer else c.onSurface) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).background(tint.copy(alpha = .12f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    StudioIcon(fieldIcons[field], Modifier.size(19.dp), tint = tint)
                }
                Text(title, style = studioType.titleMedium)
            }
            if (entries.isEmpty()) Text(missing[field], style = studioType.bodyMedium, color = c.onSurfaceVariant)
            val shown = if (expanded) entries else entries.take(2)
            for (entry in shown) {
                val line = lines.getOrNull(entry.source) ?: continue
                Text(readableSpeech(entry.summary), style = if (field == 0) studioType.titleLarge else studioType.bodyLarge)
                TextButton(enabled = !inCall, onClick = { listen(line.ms) },
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    StudioIcon(R.drawable.studio_play, Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(line.time, style = technical)
                    Text(" · ${line.speaker}", style = studioType.labelMedium)
                }
            }
            if (entries.size > 2) TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Свернуть" else "Ещё · ${entries.size - 2}")
            }
        }
    }
}
