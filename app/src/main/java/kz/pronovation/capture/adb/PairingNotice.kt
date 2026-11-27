package kz.pronovation.capture.adb

import android.app.*
import android.content.*
import android.os.IBinder
import kotlinx.coroutines.*

/** Two direct replies on one notification, to keep Android's pairing dialog visible. */
internal object PairingNotice {
    const val CHANNEL = "wireless_pairing"
    const val ID = 41
    const val REPLY = "reply"
    const val PORT = "port"
    private const val FLAGS = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT

    fun begin(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Сопряжение ADB", NotificationManager.IMPORTANCE_DEFAULT))
        check(manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE) {
            "Разрешите уведомления «Сопряжение ADB» в настройках приложения."
        }
        if (PairingService.busy) return
        // Invalidate an outstanding second step when the operator starts again.
        PendingIntent.getForegroundService(context, ID, pinIntent(context), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT)?.cancel()
        askPort(context)
    }
    private fun pinIntent(context: Context) = Intent(context, PairingService::class.java).setAction("kz.pronovation.PAIR")
    fun port(value: String) = value.trim().takeIf { it.matches(Regex("[0-9]{1,5}")) }?.toIntOrNull()?.takeIf { it in 1..65535 }
    fun code(value: String) = value.trim().takeIf { it.matches(Regex("[0-9]{6}")) }
    fun result(intent: Intent) = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString().orEmpty()

    private fun builder(context: Context, message: String) = Notification.Builder(context, CHANNEL)
        .setContentTitle("ProNovation · Сопряжение ADB").setContentText(message)
        .setStyle(Notification.BigTextStyle().bigText(message)).setSmallIcon(android.R.drawable.ic_menu_manage)
        .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_SECRET)

    private fun ask(context: Context, message: String, label: String, pending: PendingIntent) {
        val reply = RemoteInput.Builder(REPLY).setLabel(label).build()
        val action = Notification.Action.Builder(null, label, pending).addRemoteInput(reply)
            .setAuthenticationRequired(true).build()
        show(context, builder(context,message).setTimeoutAfter(300_000).addAction(action).build())
    }
    fun askPort(context: Context, invalid: Boolean = false, expired: Boolean = false) {
        val text = if (invalid) "Введите число от 1 до 65535."
            else if (expired) "Сопряжение не удалось. Заново откройте окно с кодом Android и введите новый порт."
            else "Откройте «Беспроводная отладка» → «Сопряжение с помощью кода». Введите цифры после двоеточия из этого окна."
        val pending = PendingIntent.getBroadcast(context, ID, Intent(context, PairingPortReceiver::class.java), FLAGS)
        ask(context, text, "Ввести порт", pending)
    }
    fun askCode(context: Context, port: Int, message: String = "Введите шестизначный код из того же окна Android.") {
        val pending = PendingIntent.getForegroundService(context, ID, pinIntent(context).putExtra(PORT, port), FLAGS)
        ask(context, message, "Ввести код", pending)
    }
    fun status(context: Context, message: String) = builder(context,message).build()
    fun show(context: Context, notification: Notification) {
        context.getSystemService(NotificationManager::class.java).notify(ID, notification)
    }
}
class PairingPortReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val port = PairingNotice.port(PairingNotice.result(intent))
        if (port == null) PairingNotice.askPort(context, true) else PairingNotice.askCode(context, port)
    }
}
class PairingService : Service() {
    companion object { var busy = false; private set }
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(PairingNotice.ID, PairingNotice.status(this,"Идёт сопряжение…"))
        if (busy) return START_NOT_STICKY
        val port = intent?.getIntExtra(PairingNotice.PORT, 0) ?: 0
        val code = intent?.let { PairingNotice.code(PairingNotice.result(it)) }
        if (port !in 1..65535 || code == null) {
            stopForeground(STOP_FOREGROUND_DETACH)
            if (port in 1..65535) PairingNotice.askCode(this,port,"Код должен состоять из шести цифр.")
            else PairingNotice.askPort(this,true)
            stopSelf()
            return START_NOT_STICKY
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val client = LocalAdb(applicationContext)
                    try { client.pairLocal(port,code) } finally { client.close() }
                }.isSuccess
            }
            stopForeground(STOP_FOREGROUND_DETACH)
            if (ok) PairingNotice.show(this@PairingService,PairingNotice.status(this@PairingService,
                "Телефон сопряжён. Включите мониторинг на экране «Обзор»."))
            else PairingNotice.askPort(this@PairingService, expired = true)
            busy = false
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.cancel(); busy = false; super.onDestroy() }
}
