package kz.pronovation.capture.review

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Line(val ms: Long, val channel: Int, val text: String) {
    val speaker get() = if (channel == 0) "Сотрудник" else "Клиент"
    val time get() = "%02d:%02d".format(ms / 60000, ms / 1000 % 60)
}

internal const val unclearSpeech = "[Неразборчиво]"
private val markup = Regex("""(?i)\[(?:музыка|шум|тишина|music|noise)]|<\|[^|<>]+\|>""")
private val spaces = Regex("""\s+""")
private val punctuationSpace = Regex("""\s+([,.!?;:])""")
private val hesitation = Regex("""(?iu)(?<![\p{L}-])(?:э(?:-э){2,}|м(?:-м){2,}|э{3,})(?:,\s*|\s+|$)""")

// A closed vocabulary makes it safe to separate a joined preposition. Other
// names, dates and numbers retain the recognizer's wording.
private val weekdays = listOf("понедельник", "вторник", "среду", "четверг", "пятницу", "субботу", "воскресенье")
private val joinedDay = Regex("""(?iu)(?<![\p{L}])(на|во|в)(${weekdays.joinToString("|")})(?![\p{L}])""")
private val dayAfterPreposition = Regex("""(?iu)(?<![\p{L}])(в|во|на)\s+([а-яё]{5,})(?![\p{L}])""")
private fun calendarSpacing(text: String): String {
    val separated = joinedDay.replace(text) { "${it.groupValues[1]} ${it.groupValues[2]}" }
    return dayAfterPreposition.replace(separated) { match ->
        val word = match.groupValues[2]
        val day = weekdays.singleOrNull { full ->
            word.length + 1 == full.length && full.indices.any { full.removeRange(it, it + 1).equals(word, true) }
        }
        if (day == null) match.value else "${match.groupValues[1]} $day"
    }
}

internal fun readableSpeech(raw: String): String {
    if ('\uFFFD' in raw) return unclearSpeech
    val text = raw.replace("[inaudible]", unclearSpeech, ignoreCase = true)
        .replace("[неразборчиво]", unclearSpeech, ignoreCase = true).replace(markup, " ").replace(hesitation, " ").replace(spaces, " ")
        .replace(punctuationSpace, "$1").trim().trimStart(',', ' ')
    if (text.none { it.isLetterOrDigit() }) return unclearSpeech
    return calendarSpacing(text).replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

private const val rate = 16000
private const val hop = 320

/** Keep nearby phrases on one channel together, including their real pauses and offsets. */
private class VoiceWindow(private val channel: Int, private val emit: (Long, Int, FloatArray) -> Unit) {
    private val audio = FloatArray(24 * rate)
    private val lead = FloatArray(6 * hop)
    private var leadCursor = 0
    private var leadCount = 0
    private var used = 0
    private var voicedEnd = 0
    private var voiced = 0
    private var origin = 0L

    fun accept(frame: FloatArray, size: Int, at: Long) {
        var power = 0.0
        for (i in 0 until size) power += frame[i] * frame[i]
        val speech = power > size * 0.000001
        if (used == 0 && !speech) {
            for (i in 0 until size) {
                lead[leadCursor] = frame[i]
                leadCursor = (leadCursor + 1) % lead.size
            }
            leadCount = minOf(lead.size, leadCount + size)
            return
        }
        if (used == 0) {
            origin = at - leadCount
            for (i in 0 until leadCount) audio[i] = lead[(leadCursor - leadCount + lead.size + i) % lead.size]
            used = leadCount
            leadCount = 0
        }
        frame.copyInto(audio, used, 0, size)
        used += size
        if (speech) { voicedEnd = used; voiced += size }
        if (used - voicedEnd >= 80 * hop || used + hop > audio.size) finish()
    }

    fun finish() {
        if (voiced >= 2 * hop) {
            val end = minOf(used, voicedEnd + 2400)
            val samples = FloatArray(maxOf(17600, end))
            audio.copyInto(samples, endIndex = end)
            emit(origin / 16, channel, samples)
        }
        used = 0
        voicedEnd = 0
        voiced = 0
    }
}

/** Decode the recorder's 48 kHz stereo PCM in 20 ms frames without splitting words at disk read boundaries. */
internal fun speechWindows(wav: File, progress: (Int) -> Unit, emit: (Long, Int, FloatArray) -> Unit) {
    RandomAccessFile(wav, "r").use { input ->
        val header = ByteArray(44).also { input.readFully(it) }
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        require(String(header, 0, 4) == "RIFF" && String(header, 8, 4) == "WAVE" &&
            String(header, 36, 4) == "data" && h.getShort(20).toInt() == 1 &&
            h.getShort(22).toInt() == 2 && h.getInt(24) == 48000 && h.getShort(34).toInt() == 16) {
            "Ожидается стереозапись ProNovation в формате WAV"
        }
        val total = (h.getInt(40).toLong() and 0xffffffffL) / 4
        require(total > 0 && input.length() >= 44 + total * 4) { "Файл записи повреждён" }
        val raw = ByteArray(48000 * 4)
        val pcm = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val tracks = Array(2) { FloatArray(hop) }
        val windows = Array(2) { VoiceWindow(it, emit) }
        var position = 0L
        while (position < total) {
            val frames = minOf(total - position, raw.size / 4L).toInt()
            input.readFully(raw, 0, frames * 4)
            for (start in 0 until frames / 3 step hop) {
                val size = minOf(hop, frames / 3 - start)
                for (ch in 0..1) {
                    val track = tracks[ch]
                    for (i in 0 until size) {
                        val j = (start + i) * 6 + ch
                        track[i] = (pcm[j] + pcm[j + 2] + pcm[j + 4]) / 98304f
                    }
                    windows[ch].accept(track, size, position / 3 + start)
                }
            }
            position += frames
            if (position < total) progress((100 * position / total).toInt())
        }
        windows.forEach { it.finish() }
        progress(100)
    }
}

internal fun recognize(model: File, wav: File, progress: (Int) -> Unit): List<Line> {
    val handle = Engines.openSpeech(model.absolutePath.toByteArray())
    val lines = mutableListOf<Line>()
    try {
        speechWindows(wav, progress) { offset, channel, samples ->
            val segments = Engines.transcribe(handle, samples).decodeToString()
            for (segment in segments.lineSequence().filter { '\t' in it }) {
                val text = readableSpeech(segment.substringAfter('\t'))
                if (text.isNotEmpty()) lines += Line(offset + segment.substringBefore('\t').toLong(), channel, text)
            }
        }
    } finally { Engines.closeSpeech(handle) }
    check(lines.isNotEmpty()) { "Whisper не распознал речь. Проверьте звук записи." }
    return lines.sortedBy { it.ms }
}
