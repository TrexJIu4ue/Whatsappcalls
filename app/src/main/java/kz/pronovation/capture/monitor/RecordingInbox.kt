package kz.pronovation.capture.monitor

import kz.pronovation.capture.*
import kz.pronovation.capture.storage.Library
import kz.pronovation.capture.storage.WavSink

/** One verified ADB stream. The bridge checks consent; the app checks the local
 * affirmative command again before creating a file. All frames are read in order. */
internal class RecordingInbox(
    private val library: Library,
    private val notify: (Status) -> Unit,
    private val callPower: (Boolean) -> Unit
) {
    @Volatile private var live = 0L
    @Volatile private var revoked = 0L
    @Volatile private var approved = 0L
    @Volatile private var phase = Phase.IDLE
    private var wav: WavSink? = null
    @Synchronized fun operator(op: Char, id: Long): Boolean {
        if (id == 0L || live != id || revoked == id) return false
        return when {
            op == 'Y' && phase == Phase.CALL_DETECTED && approved == 0L -> {
                approved = id
                true
            }
            op == 'N' && (phase == Phase.CALL_DETECTED || phase == Phase.RECORDING) -> {
                revoke(id)
                true
            }
            else -> false
        }
    }
    @Synchronized private fun revoke(id: Long) {
        revoked = id
        approved = 0
    }
    private fun post(next: Phase, id: Long, message: String) {
        phase = next
        notify(Status(true, true, next, id, message))
    }
    private suspend fun finish(interrupted: Boolean): Boolean {
        val sink = wav ?: return false
        wav = null
        if (library.finish(sink, interrupted) == null) return false
        post(Phase.SAVED, live, if (interrupted) "Сохранена прерванная запись" else "Запись сохранена")
        return true
    }
    suspend fun disconnected() {
        revoke(live)
        try { finish(true) } finally { callPower(false) }
    }
    suspend fun frame(type: Char, id: Long, bytes: ByteArray) {
        when (type) {
            'H' -> post(Phase.IDLE, 0, "Мониторинг WhatsApp включён")
            'P' -> Unit
            'X' -> error("Shell: " + bytes.toString(Charsets.UTF_8).take(180))
            'D' -> {
                synchronized(this) {
                    check(live == 0L && id > 0)
                    live = id
                    approved = 0
                    revoked = 0
                }
                callPower(true)
                post(Phase.CALL_DETECTED, id, "Предупредите собеседника")
            }
            'R' -> {
                synchronized(this) {
                    check(id != 0L && id == live && wav == null && phase == Phase.CALL_DETECTED)
                    // The shell's start can already be in transit when the operator withdraws.
                    if (revoked == id) return
                    check(approved == id)
                }
                wav = library.open()
                post(Phase.RECORDING, id, "Записывается разговор")
            }
            'B' -> {
                check(id == live)
                // Audio already queued before a withdrawal is discarded.
                if (approved == id) checkNotNull(wav).append(bytes)
            }
            'S','F','E' -> if (id == live) {
                revoke(id)
                if (!finish(type == 'F') && phase != Phase.SAVED) {
                    when (type) {
                        'F' -> post(Phase.ERROR, id, "Сбой аудиозахвата · проверьте оба канала")
                        'S' -> post(Phase.SKIPPED, id, "Согласие отсутствует или отозвано")
                        else -> post(Phase.IDLE, 0, "Звонок завершён")
                    }
                }
                if (type == 'E') {
                    live = 0
                    if (phase == Phase.SAVED) post(Phase.SAVED, 0, "Запись сохранена в истории")
                }
                callPower(false)
            }
            else -> error("Неизвестный ответ shell-рекордера")
        }
    }
}
