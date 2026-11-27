package kz.pronovation.capture.monitor

import android.app.*
import android.content.*
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kz.pronovation.capture.*
import kz.pronovation.capture.adb.LocalAdb
import kz.pronovation.capture.ui.MainActivity
import java.io.*
import java.util.concurrent.atomic.AtomicLong

class MonitorService : Service() {
    private val app get() = application as CaptureApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var destroyed = false
    private var job: Job? = null
    @Volatile private var adb: LocalAdb? = null
    @Volatile private var inbox: RecordingInbox? = null
    @Volatile private var control: DataOutputStream? = null
    private data class Decision(val receiver: RecordingInbox, val op: Char, val id: Long)
    private val decisions = kotlinx.coroutines.channels.Channel<Decision>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private val lastEvent = AtomicLong()
    private val power by lazy { getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProNovation:call").apply { setReferenceCounted(false) } }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (d in decisions) if (inbox === d.receiver) {
                runCatching { send(d.op, d.id) }.onFailure { app.log("Команда не доставлена") }
            }
        }
        getSystemService(NotificationManager::class.java).apply {
            createNotificationChannel(NotificationChannel("monitor", "Мониторинг", NotificationManager.IMPORTANCE_LOW))
            createNotificationChannel(NotificationChannel("calls", "Согласие на запись", NotificationManager.IMPORTANCE_HIGH))
        }
    }
    private fun note(text: String, attention: Boolean = false): Notification {
        val show = Intent(this, MainActivity::class.java).setAction("active")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(this, 1, show, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, if (attention) "calls" else "monitor")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("ProNovation · WhatsApp")
            .setContentText(text).setContentIntent(open).setOngoing(!attention).setAutoCancel(attention)
            .setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
    }
    private fun state(s: Status) {
        if (destroyed) return
        app.status.value = s
        app.log(s.message)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(1, note(s.message))
        if (s.phase == Phase.CALL_DETECTED) nm.notify(2, note("Откройте звонок и получите согласие", true))
        else nm.cancel(2)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "Y" || intent?.action == "N") {
            if (job?.isActive != true) { stopSelf(); return START_NOT_STICKY }
            val id = intent.getLongExtra("id", 0)
            val op = intent.action!!.single()
            inbox?.let { receiver ->
                if (receiver.operator(op, id)) decisions.trySend(Decision(receiver, op, id))
            }
            return START_STICKY
        }
        startForeground(1, note("Подключение к телефону"))
        if (job?.isActive != true) job = scope.launch { monitor() }
        return START_STICKY
    }
    @Synchronized private fun send(op: Char, id: Long) {
        val out = control ?: throw EOFException()
        out.writeByte(op.code); out.writeLong(id); out.flush()
    }
    private suspend fun monitor() {
        var wait = 1000L
        while (currentCoroutineContext().isActive) {
            if (preferences.data.first()[monitorKey] != true) { stopSelf(); return }
            try {
                app.recovery.await()
                check(NotificationManagerCompat.from(this).areNotificationsEnabled()) { "Включите уведомления" }
                state(Status(running = true, message = "Подключение к локальному ADB"))
                session()
            } catch (ex: CancellationException) { throw ex }
              catch (ex: Exception) {
                state(Status(running = true, phase = Phase.ERROR,
                    message = "Мониторинг прерван · ${ex.message ?: ex.javaClass.simpleName}"))
            } finally {
                control = null
                runCatching { adb?.close() }
                adb = null
                if (power.isHeld) power.release()
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(15000)
        }
    }
    private suspend fun session() = coroutineScope {
        val mgr = LocalAdb(this@MonitorService)
        adb = mgr
        val stream = mgr.bridge(preferences.data.first()[portKey] ?: 0)
        val input = DataInputStream(BufferedInputStream(stream.openInputStream()))
        control = DataOutputStream(stream.openOutputStream())
        lastEvent.set(SystemClock.uptimeMillis())
        val pulse = launch {
            while (isActive) {
                if (SystemClock.uptimeMillis() - lastEvent.get() > 14000) { mgr.close(); break }
                try { send('P', 0) } catch (e: Exception) { mgr.close(); throw e }
                delay(2500)
            }
        }
        val receiver = RecordingInbox(app.library, ::state) { active ->
            if (active) power.acquire(6 * 60 * 60 * 1000L) else if (power.isHeld) power.release()
        }
        inbox = receiver
        try {
            while (isActive) {
                val type = input.readUnsignedByte().toChar()
                val id = input.readLong()
                val size = input.readInt()
                require(size in 0..8192) { "Некорректный ответ shell-рекордера" }
                val bytes = ByteArray(size); input.readFully(bytes)
                lastEvent.set(SystemClock.uptimeMillis())
                receiver.frame(type, id, bytes)
            }
        } finally {
            pulse.cancel()
            runCatching { stream.close() }
            inbox = null
            withContext(NonCancellable) { receiver.disconnected() }
        }
    }
    override fun onDestroy() {
        destroyed = true
        val old = adb
        scope.cancel()
        app.scope.launch { runCatching { old?.close() } }
        getSystemService(NotificationManager::class.java).cancel(2)
        app.status.value = Status()
        super.onDestroy()
    }
}
class BootMonitor : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as CaptureApp
        val pending = goAsync()
        app.scope.launch {
            try {
                if (app.preferences.data.first()[monitorKey] == true)
                    app.startForegroundService(Intent(app, MonitorService::class.java))
            } catch (ex: Exception) { app.log("После перезагрузки откройте приложение") }
            finally { pending.finish() }
        }
    }
}
