package kz.pronovation.capture

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kz.pronovation.capture.storage.Library

val Context.preferences by preferencesDataStore("operator")
val themeKey = stringPreferencesKey("theme")
val portKey = intPreferencesKey("port")
val monitorKey = booleanPreferencesKey("monitor")
enum class Phase(val label: String) {
    IDLE("Ожидание звонка"), CALL_DETECTED("Звонок обнаружен"),
    RECORDING("Идёт запись"), SAVED("Запись сохранена"), SKIPPED("Запись остановлена"), ERROR("Ошибка")
}
data class Status(val connected: Boolean = false, val running: Boolean = false,
    val phase: Phase = Phase.IDLE, val call: Long = 0, val message: String = "Мониторинг выключен")
class CaptureApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val library by lazy { Library(this) }
    val analysis by lazy { kz.pronovation.capture.review.ReviewController(this) }
    val status = MutableStateFlow(Status())
    val diagnostics = MutableStateFlow(emptyList<String>())
    lateinit var recovery: Deferred<Unit>
    override fun onCreate() {
        super.onCreate()
        recovery = scope.async { library.recover() }
    }
    fun log(message: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        diagnostics.update { (listOf("$t  $message") + it).take(50) }
    }
}
