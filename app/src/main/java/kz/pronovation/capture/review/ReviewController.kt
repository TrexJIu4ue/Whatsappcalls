package kz.pronovation.capture.review

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kz.pronovation.capture.CaptureApp
import kz.pronovation.capture.storage.Review
import java.io.File

data class ReviewTask(val clipId: String? = null, val running: Boolean = false, val message: String = "")
class ReviewController(private val app: CaptureApp) {
    private val models = Models(File(app.noBackupFilesDir, "models"))
    val ready = MutableStateFlow(models.ready())
    val state = MutableStateFlow(ReviewTask())
    private var job: Job? = null

    @Synchronized private fun start(id: String?, block: suspend CoroutineScope.() -> Unit) {
        if (job?.isCompleted == false) return
        state.value = ReviewTask(id, true, "Подготовка…")
        job = app.scope.launch {
            try {
                block()
                state.value = ReviewTask(id)
            } catch (e: CancellationException) {
                state.value = ReviewTask(id, false, "Остановлено")
            } catch (e: LinkageError) {
                state.value = ReviewTask(id, false, "Локальные модели требуют совместимого процессора ARM64")
            } catch (e: Exception) {
                state.value = ReviewTask(id, false, "Не удалось завершить обработку · ${e.localizedMessage}")
            }
        }
    }
    fun download() = start(null) {
        models.prepare({ state.value = ReviewTask(null, true, it) }, { ensureActive() })
        ready.value = models.ready()
    }
    @Synchronized fun cancel() { job?.cancel() }

    fun analyze(id: String, recognizeAgain: Boolean = false) = start(id) {
        check(ready.value) { "Сначала загрузите модели" }
        val dao = app.library.reviews
        val old = dao.get(id)
        fun report(message: String) {
            ensureActive()
            check(app.status.value.call == 0L) { "Идёт звонок. Продолжите после его завершения." }
            state.value = ReviewTask(id, true, message)
        }
        val lines = if (old != null && !recognizeAgain) decodeLines(old.transcript) else {
            report("Whisper · распознаём речь")
            recognize(models.file(Model.Speech), app.library.file(id)) { report("Whisper · $it %") }.also {
                ensureActive()
                dao.save(Review(id, encodeLines(it), null))
            }
        }
        report("Qwen · читаем расшифровку")
        val card = analyzeCard(models.file(Model.Language), lines) { i, n -> report("Qwen · карточка, часть $i из $n") }
        ensureActive()
        dao.save(Review(id, encodeLines(lines), encodeFindings(card)))
    }

    fun correct(id: String, index: Int, text: String) = start(id) {
        val old = app.library.reviews.get(id) ?: return@start
        val lines = decodeLines(old.transcript).toMutableList()
        val revised = text.trim().take(1000)
        if (revised.isNotBlank() && revised != lines[index].text) {
            lines[index] = lines[index].copy(text = revised)
            app.library.reviews.save(Review(id, encodeLines(lines), null))
        }
    }
}
