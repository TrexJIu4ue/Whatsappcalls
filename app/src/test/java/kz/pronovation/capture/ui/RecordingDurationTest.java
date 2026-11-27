package kz.pronovation.capture.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RecordingDurationTest {
    @Test
    public void usesMinutesAndSecondsBelowOneHour() {
        assertEquals("0:00", RecordingDuration.format(0));
        assertEquals("1:02", RecordingDuration.format(62_999));
        assertEquals("59:59", RecordingDuration.format(3_599_999));
    }

    @Test
    public void includesHoursFromOneHourOnward() {
        assertEquals("1:00:00", RecordingDuration.format(3_600_000));
        assertEquals("1:01:01", RecordingDuration.format(3_661_000));
        assertEquals("100:00:00", RecordingDuration.format(360_000_000));
    }

    @Test
    public void clampsNegativeDurationsToZero() {
        assertEquals("0:00", RecordingDuration.format(-1_000));
    }
}
