// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.text.format.DateUtils;

import com.best.deskclock.data.Weekdays;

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
    public void remainingUsesShortUnits() {
        long delta = DateUtils.DAY_IN_MILLIS + 6 * DateUtils.HOUR_IN_MILLIS + 59 * DateUtils.MINUTE_IN_MILLIS;
        assertEquals("1 day 6 h 59 min", CloqLook.remaining(context, delta));
    }

    @Test
    public void titleWithinADayShowsTimeAndHoursLeft() {
        assertEquals("Next: 8:00 AM · in 6 h", CloqLook.nextAlarmTitle(context, at(14, 8, 0), at(14, 1, 1)));
        assertEquals("Next: 8:00 AM · in 10 h", CloqLook.nextAlarmTitle(context, at(15, 8, 0), at(14, 22, 0)));
    }

    @Test
    public void titleBeyondADayShowsTheWeekday() {
        assertEquals("Next: Wed 8:00 AM", CloqLook.nextAlarmTitle(context, at(16, 8, 0), at(14, 22, 0)));
    }

    @Test
    public void titleWithoutAFutureAlarmSaysNoneSet() {
        assertEquals("No alarms set", CloqLook.nextAlarmTitle(context, 0, at(14, 8, 0)));
    }

    @Test
    public void daysCollapseRunsOfThreeOrMore() {
        Weekdays.Order sundayFirst = Weekdays.Order.SUN_TO_SAT;
        assertEquals("Sun–Thu", CloqLook.days(context, Weekdays.fromCalendarDays(
            Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY), sundayFirst));
        assertEquals("Mon, Wed, Fri", CloqLook.days(context, Weekdays.fromCalendarDays(
            Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.FRIDAY), sundayFirst));
        assertEquals("Fri, Sat", CloqLook.days(context, Weekdays.fromCalendarDays(
            Calendar.FRIDAY, Calendar.SATURDAY), sundayFirst));
        assertEquals("Every day", CloqLook.days(context, Weekdays.fromBits(0x7F), sundayFirst));
    }
}
