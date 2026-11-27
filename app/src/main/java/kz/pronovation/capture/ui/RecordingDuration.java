package kz.pronovation.capture.ui;

import java.util.Locale;

/** Форматирует длительность для карточек записей. */
public final class RecordingDuration {
    private RecordingDuration() {}

    /**
     * Отбрасывает доли секунды и добавляет часы для записей от одного часа.
     *
     * @param durationMs длительность в миллисекундах. Отрицательные значения считаются нулём
     * @return строка в формате M:SS или H:MM:SS
     */
    public static String format(long durationMs) {
        long totalSeconds = Math.max(0, durationMs) / 1_000;
        long hours = totalSeconds / 3_600;
        long minutes = (totalSeconds / 60) % 60;
        long seconds = totalSeconds % 60;

        if (hours == 0) {
            return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
        }
        return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
    }
}
