package kz.pronovation.capture.adb

import android.content.Context
import android.os.Build
import com.jemcik.jemrec.adb.AdbIdentity
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import io.github.muntashirakon.adb.android.AdbMdns
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Adapted from JemRec AdbTransport. All public operations run on an IO dispatcher. */
class LocalAdb(private val ctx: Context) : AbsAdbConnectionManager() {
    private val identity = AdbIdentity.getOrCreate(ctx)
    init { setApi(Build.VERSION.SDK_INT); setTimeout(8, TimeUnit.SECONDS) }
    override fun getPrivateKey(): PrivateKey = identity.privateKey
    override fun getCertificate(): Certificate = identity.certificate
    override fun getDeviceName() = "ProNovation Call Capture"
    fun pairLocal(port: Int, code: String) {
        require(port in 1..65535 && code.matches(Regex("[0-9]{6}")))
        check(pair("127.0.0.1", port, code)) { "Сопряжение отклонено" }
    }
    private fun discover(): Int {
        val found = CountDownLatch(1)
        val port = AtomicInteger(-1)
        val mdns = AdbMdns(ctx, AdbMdns.SERVICE_TYPE_TLS_CONNECT) { _, p ->
            if (p > 0 && port.compareAndSet(-1,p)) found.countDown()
        }
        mdns.start()
        try { found.await(4, TimeUnit.SECONDS) } finally { mdns.stop() }
        return port.get()
    }
    fun bridge(manualPort: Int): AdbStream {
        val port = if (manualPort > 0) manualPort else discover()
        check(port in 1..65535) { "Порт ADB не найден. Укажите порт подключения из настроек Android." }
        check(connect("127.0.0.1", port) || isConnected) { "Android отклонил подключение" }
        // This path comes from PackageManager, never from user input.
        val apk = ctx.applicationInfo.sourceDir
        require(apk.matches(Regex("[A-Za-z0-9_./=+~-]+")))
        return openStream("exec:CLASSPATH='$apk' exec app_process /system/bin com.jemcik.jemrec.shell.CallBridge 2>/dev/null")
    }
}
