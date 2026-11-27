package kz.pronovation.capture.review

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal enum class Model(val label: String, val filename: String, val revision: String, val repo: String, val size: Long, val digest: String) {
    Speech("Whisper Small", "ggml-small-q5_1.bin", "5359861c739e955e79d9a303bcbc70fb988958b1",
        "ggerganov/whisper.cpp", 190085487, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"),
    Language("Qwen 2.5 1.5B", "qwen2.5-1.5b-instruct-q4_k_m.gguf", "91cad51170dc346986eccefdc2dd33a9da36ead9",
        "Qwen/Qwen2.5-1.5B-Instruct-GGUF", 1117320736, "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e");
}

internal class Models(val folder: File) {
    fun file(model: Model) = File(folder, model.filename)
    fun ready() = Model.entries.all { file(it).length() == it.size }
    fun prepare(progress: (String) -> Unit, checkActive: () -> Unit) {
        check(folder.isDirectory || folder.mkdirs()) { "Не удалось создать папку моделей" }
        for (model in Model.entries) {
            val output = file(model)
            if (output.length() == model.size) continue
            val partial = File(folder, model.filename + ".part")
            if (partial.length() > model.size) check(partial.delete())
            if (partial.length() < model.size) {
                val from = partial.length()
                check(folder.usableSpace > model.size - from + 32_000_000) { "Недостаточно места для ${model.label}" }
                val url = URL("https://huggingface.co/${model.repo}/resolve/${model.revision}/${model.filename}")
                val http = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25000
                    readTimeout = 40000
                    setRequestProperty("Accept-Encoding", "identity")
                    if (from > 0) setRequestProperty("Range", "bytes=$from-")
                }
                try {
                    val status = http.responseCode
                    val append = status == 206
                    check(status == 200 || append) { "Сервер моделей вернул HTTP $status" }
                    if (append) check(http.getHeaderField("Content-Range")?.startsWith("bytes $from-") == true)
                    var count = if (append) from else 0L
                    var previous = -1
                    http.inputStream.buffered().use { input ->
                        FileOutputStream(partial, append).use { target ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                checkActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                count += n
                                check(count <= model.size) { "Размер файла модели не совпал" }
                                target.write(buffer, 0, n)
                                val percent = (count * 100 / model.size).toInt()
                                if (percent != previous) { progress("${model.label} · $percent %"); previous = percent }
                            }
                        }
                    }
                } finally { http.disconnect() }
            }
            check(partial.length() == model.size) { "Загрузка прервана. Нажмите «Загрузить модели» для продолжения." }
            progress("Проверяем ${model.label}")
            val sha = MessageDigest.getInstance("SHA-256")
            partial.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    checkActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    sha.update(buffer, 0, n)
                }
            }
            if (sha.digest().joinToString("") { "%02x".format(it) } != model.digest) {
                partial.delete()
                error("Контрольная сумма ${model.label} не совпала. Повторите загрузку.")
            }
            check(partial.renameTo(output)) { "Не удалось сохранить проверенную модель" }
        }
    }
}
