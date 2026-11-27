package kz.pronovation.capture.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RecordingSearchTest {
    @Test
    public void findsTermsInDifferentFieldsRegardlessOfCaseAndOrder() {
        RecordingSearch search = new RecordingSearch("  27.11   ДОСТАВКА  ");

        assertTrue(search.matches("Доставка кресла", "27.11.2026 · 14:05"));
        assertFalse(search.matches("Доставка кресла", "28.11.2026 · 14:05"));
    }

    @Test
    public void requiresEveryTerm() {
        assertFalse(new RecordingSearch("доставка стола")
                .matches("Доставка кресла", "27.11.2026 · 14:05"));
    }

    @Test
    public void matchesAllRecordsForBlankQueries() {
        assertTrue(new RecordingSearch(" ").matches("Кресло", "27.11.2026 · 14:05"));
        RecordingSearch blankSearch = new RecordingSearch("\t\u00a0 ");
        assertTrue(blankSearch.isEmpty());
        assertTrue(blankSearch.matches("Кресло", "27.11.2026 · 14:05"));
        assertFalse(new RecordingSearch("Кресло").isEmpty());
    }

    @Test
    public void acceptsUnicodeWhitespaceAndTreatsPunctuationLiterally() {
        RecordingSearch search = new RecordingSearch("C++\u00a014:05");

        assertTrue(search.matches("Обсуждение C++", "27.11.2026 · 14:05"));
        assertFalse(search.matches("Обсуждение C", "27.11.2026 · 14:05"));
    }
}
