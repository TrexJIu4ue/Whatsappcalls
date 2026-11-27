package kz.pronovation.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kz.pronovation.capture.R
import kz.pronovation.capture.storage.Clip
import kz.pronovation.capture.storage.WavePreview
import java.io.File
import java.io.IOException
import java.util.Locale

private val automaticTitle = Regex("""WhatsApp · \d{2}\.\d{2}\.\d{4} \d{2}:\d{2}:\d{2}""")

@Composable internal fun ClipCard(clip: Clip, date: String, file: File, inCall: Boolean, playing: Boolean,
                                  play: () -> Unit, review: () -> Unit, rename: () -> Unit,
                                  export: () -> Unit, remove: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val title = if (automaticTitle.matches(clip.title)) "WhatsApp" else clip.title
    var menu by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(enabled = !inCall, onClick = play) {
                StudioIcon(if (playing) R.drawable.studio_stop else R.drawable.studio_play, Modifier.size(19.dp),
                    if (playing) "Остановить воспроизведение" else "Слушать · $title")
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = studioType.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(date, style = technical, color = c.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { StudioIcon(R.drawable.studio_more, description = "Действия с записью") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Переименовать") }, onClick = { menu = false; rename() })
                    DropdownMenuItem(text = { Text("Экспорт WAV") }, onClick = { menu = false; export() })
                    DropdownMenuItem(text = { Text("Удалить", color = c.error) }, onClick = { menu = false; remove() })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ClipWave(file, Modifier.weight(1f).height(24.dp))
            val seconds = clip.durationMs / 1000
            Text(String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60), style = technical)
        }
        if (clip.interrupted) Text("Прерванная запись", style = studioType.bodySmall, color = c.onSurfaceVariant)
        if (clip.leftPeak == 0 || clip.rightPeak == 0)
            Text("В одном из каналов обнаружена тишина", style = studioType.bodySmall, color = c.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WAV · стерео", Modifier.weight(1f), style = technical, color = c.onSurfaceVariant)
            TextButton(onClick = review) { Text("Разбор звонка") }
        }
    }
}

@Composable private fun ClipWave(file: File, modifier: Modifier) {
    val levels by produceState<FloatArray?>(null, file) {
        value = withContext(Dispatchers.IO) { try { WavePreview.read(file) } catch (_: IOException) { null } }
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val mid = size.height / 2
        drawLine(color.copy(alpha = .28f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        val samples = levels ?: return@Canvas
        val step = size.width / samples.size
        samples.forEachIndexed { index, level ->
            val x = step * (index + .5f)
            val h = (mid - 1.dp.toPx()) * level
            if (h > 0f) drawLine(color, Offset(x, mid - h), Offset(x, mid + h), minOf(step / 2, 2.dp.toPx()), StrokeCap.Round)
        }
    }
}
