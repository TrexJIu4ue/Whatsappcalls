package kz.pronovation.capture.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Подготавливает запрос для поиска в истории записей. */
public final class RecordingSearch {
    private static final Pattern WHITESPACE = Pattern.compile("\\p{IsWhite_Space}+");
    private final List<Pattern> terms = new ArrayList<>();

    /**
     * Разбивает запрос на слова, которые будут искаться без учёта регистра.
     *
     * @param query строка, введённая пользователем
     */
    public RecordingSearch(String query) {
        for (String term : WHITESPACE.split(query)) {
            if (!term.isEmpty()) {
                terms.add(Pattern.compile(term, Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            }
        }
    }

    /**
     * Проверяет, есть ли в запросе хотя бы одно слово.
     *
     * @return true, если запрос пуст или состоит только из пробельных символов
     */
    public boolean isEmpty() {
        return terms.isEmpty();
    }

    /**
     * Ищет каждое слово запроса в названии или дате записи.
     *
     * @param title название записи
     * @param displayedDate дата и время в том виде, в котором их видит пользователь
     * @return true, если найдено каждое слово или запрос пуст
     */
    public boolean matches(String title, String displayedDate) {
        for (Pattern term : terms) {
            if (!term.matcher(title).find() && !term.matcher(displayedDate).find()) {
                return false;
            }
        }
        return true;
    }
}
