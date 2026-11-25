package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class RegressionScheduleTest {

    @Test
    void normalizesFiveFieldCronToSixFields() {
        assertEquals("0 0 2 * * *", RegressionSchedule.normalize("0 2 * * *"));
        assertEquals("0 */5 * * * *", RegressionSchedule.normalize("  */5   *  * * * "));
    }

    @Test
    void rejectsMalformedCron() {
        assertThrows(ApiException.class, () -> RegressionSchedule.normalize("* * *"));
        assertThrows(ApiException.class, () -> RegressionSchedule.normalize("not a cron"));
    }

    @Test
    void computesNextRunInTimezone() {
        Instant base = Instant.parse("2026-11-23T00:00:00Z");
        Instant next = RegressionSchedule.next("0 0 2 * * *", "Asia/Shanghai", base);
        assertNotNull(next);
        assertEquals(Instant.parse("2026-11-23T18:00:00Z"), next);
    }

    @Test
    void acceptsEmptyCronForManualOnlyPlans() {
        assertNull(RegressionSchedule.normalize("  "));
        assertNull(RegressionSchedule.next(null, "Asia/Shanghai", Instant.now()));
    }
}
