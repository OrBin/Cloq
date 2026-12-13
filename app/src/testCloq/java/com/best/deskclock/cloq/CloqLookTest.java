// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.text.format.DateUtils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "en-rUS")
public class CloqLookTest {
    private final Context context = RuntimeEnvironment.getApplication();

    private static long at(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getDefault(), Locale.US);
        c.clear();
        c.set(2026, Calendar.DECEMBER, day, hour, minute);
        return c.getTimeInMillis();
    }

    @Test
    public void remainingSpellsOutDaysHoursAndMinutes() {
        long delta = DateUtils.DAY_IN_MILLIS + 6 * DateUtils.HOUR_IN_MILLIS + 59 * DateUtils.MINUTE_IN_MILLIS;
        assertEquals("1 day 6 hours 59 minutes", CloqLook.remaining(context, delta));
    }

    @Test
    public void titleCountsHoursOnTheSameDay() {
        assertEquals("In 6 hr., 8:00 AM", CloqLook.nextAlarmTitle(context, at(14, 8, 0), at(14, 1, 1)));
    }

    @Test
    public void titleSaysTomorrowAcrossMidnight() {
        assertEquals("Tomorrow, 8:00 AM", CloqLook.nextAlarmTitle(context, at(15, 8, 0), at(14, 22, 0)));
    }

    @Test
    public void titleWithoutAFutureAlarmSaysNoneScheduled() {
        assertEquals("No scheduled alarms", CloqLook.nextAlarmTitle(context, 0, at(14, 8, 0)));
    }
}
