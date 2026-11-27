package kz.pronovation.capture.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import kz.pronovation.capture.R
import kz.pronovation.capture.CaptureApp
import kz.pronovation.capture.storage.Clip
import androidx.compose.ui.platform.LocalConfiguration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

@Composable internal fun History(app: CaptureApp, modifier: Modifier, inCall: Boolean, error: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val library = app.library
    val clips by remember { library.dao.all() }.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(app).build() }
    DisposableEffect(player) {
        val listener = object: Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) playing = null }
            override fun onPlayerError(ex: PlaybackException) { playing = null; error("Ошибка воспроизведения · ${ex.errorCodeName}") }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(inCall) { if (inCall) { player.stop(); playing = null } }
    var edit by remember { mutableStateOf<Clip?>(null) }
    var remove by remember { mutableStateOf<Clip?>(null) }
    var name by remember { mutableStateOf("") }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val id = exportId; exportId = null
        if (uri != null && id != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                checkNotNull(app.contentResolver.openOutputStream(uri,"wt")).use { out -> library.file(id).inputStream().use { it.copyTo(out) } }
            } }.onFailure { error("Экспорт не выполнен · ${it.message}") }
        }
    }
    var reviewId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = clips.firstOrNull { it.id == reviewId }
    BackHandler(reviewId != null) { reviewId = null }
    if (selected != null) {
        ReviewPage(app, selected, modifier, inCall, { reviewId = null }, playing == selected.id,
            { player.stop(); playing = null }) { ms ->
            if (!inCall) {
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(library.file(selected.id))), ms)
                player.prepare()
                player.play()
                playing = selected.id
            }
        }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val zone = TimeZone.getDefault()
    val dates = remember(clips, locale, zone) {
        val format = SimpleDateFormat("dd.MM.yyyy · HH:mm", locale).apply { timeZone = zone }
        clips.associate { it.id to format.format(Date(it.created)) }
    }
    val search = remember(query) { RecordingSearch(query) }
    val visible = remember(clips, dates, search) {
        clips.filter { search.matches(it.title, dates.getValue(it.id)) }
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { StudioBrand(); Heading("Записи") }
        }
        item {
            OutlinedTextField(query, { query = it }, label = { Text("Поиск по названию или дате") },
                leadingIcon = { StudioIcon(R.drawable.studio_search) }, shape = MaterialTheme.shapes.large,
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        if (visible.isEmpty()) item { Text(if (search.isEmpty()) "Записей пока нет" else "Совпадений нет") }
        if (clips.none { it.id.endsWith("_demo") } && search.isEmpty()) item {
            OutlinedButton(onClick = { scope.launch {
                runCatching { withContext(Dispatchers.IO) { app.recovery.await(); library.demo() } }
                    .onSuccess { reviewId = it }.onFailure { error("Не удалось открыть демозвонок") }
            } }) { Text("Попробовать на демозвонке") }
        }
        items(visible,key = { it.id }) { clip ->
            ClipCard(clip, dates.getValue(clip.id), library.file(clip.id), inCall, playing == clip.id,
                play = {
                    if (playing == clip.id) { player.stop(); playing = null }
                    else {
                        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(library.file(clip.id))))
                        player.prepare()
                        player.play()
                        playing = clip.id
                    }
                },
                review = { reviewId = clip.id },
                rename = { edit = clip; name = clip.title },
                export = {
                    exportId = clip.id
                    export.launch(clip.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_") + ".wav")
                },
                remove = { remove = clip })
        }
    }
    edit?.let { clip ->
        AlertDialog(onDismissRequest = {edit = null}, title = {Text("Название записи")},
            text = {OutlinedTextField(name,{name = it.take(100)},singleLine = true)},
            confirmButton = {TextButton(enabled = name.isNotBlank(),onClick = {
                scope.launch { runCatching { library.dao.rename(clip.id,name.trim()) }.onFailure { error("Не удалось переименовать запись") }; edit = null }
            }) { Text("Сохранить") }}, dismissButton = {TextButton(onClick = {edit = null}) {Text("Отмена")}})
    }
    remove?.let { clip ->
        AlertDialog(onDismissRequest = {remove = null},title = {Text("Удалить запись?")},text = {Text(clip.title)},
            confirmButton = {TextButton(onClick = {
                if (playing == clip.id) { player.stop(); playing = null }
                scope.launch { runCatching { withContext(Dispatchers.IO) { library.delete(clip) } }.onFailure { error("Не удалось удалить запись") }; remove = null }
            }) {Text("Удалить")}},dismissButton = {TextButton(onClick = {remove = null}) {Text("Отмена")}})
    }
}
