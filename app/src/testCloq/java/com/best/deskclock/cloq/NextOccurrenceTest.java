// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.best.deskclock.data.Weekdays;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class NextOccurrenceTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");

    @Test
    public void skipAndUndoChangeNextOccurrence() {
        Calendar now = at(UTC, Calendar.DECEMBER, 12, 5, 0);
        AlarmInstance saturday = instance(at(UTC, Calendar.DECEMBER, 12, 7, 0));
        AlarmInstance sunday = instance(at(UTC, Calendar.DECEMBER, 13, 7, 0));

        saturday.mAlarmState = AlarmInstance.PREDISMISSED_STATE;
        saturday.mCloqSkipped = true;
        assertSame(saturday, NextOccurrence.skipped(List.of(sunday, saturday), now));
        assertSame(sunday, NextOccurrence.upcoming(List.of(saturday, sunday), now));
        assertNull(NextOccurrence.skipped(List.of(saturday), at(UTC, Calendar.DECEMBER, 12, 7, 0)));
        assertNull(NextOccurrence.upcoming(List.of(saturday), now));

        saturday.mAlarmState = AlarmInstance.SILENT_STATE;
        saturday.mCloqSkipped = false;
        assertNull(NextOccurrence.skipped(List.of(sunday, saturday), now));
        assertSame(saturday, NextOccurrence.upcoming(List.of(sunday, saturday), now));
    }

    @Test
    public void earlyOneOffConsumesTheOriginalOccurrenceAndCanRevert() {
        Alarm alarm = repeating(UTC, 7, 0);
        Calendar now = at(UTC, Calendar.DECEMBER, 12, 5, 0);
        Calendar original = alarm.getNextAlarmTime(now);
        AlarmInstance instance = instance(original);
        instance.mCloqOriginalWallTime = NextOccurrence.wallTime(original);
        Calendar earlier = at(UTC, Calendar.DECEMBER, 12, 6, 0);

        assertTrue(NextOccurrence.canMove(alarm, instance, earlier, now));
        instance.setAlarmTime(earlier);

        Calendar following = alarm.getNextAlarmTime(NextOccurrence.nextRegularAnchor(instance, earlier));
        assertEquals(at(UTC, Calendar.DECEMBER, 13, 7, 0).getTimeInMillis(), following.getTimeInMillis());
        assertFalse(NextOccurrence.canMove(alarm, instance, following, now));

        Calendar revert = NextOccurrence.original(instance);
        assertTrue(NextOccurrence.canMove(alarm, instance, revert, now));
        assertEquals(original.getTimeInMillis(), revert.getTimeInMillis());
        assertFalse(NextOccurrence.canMove(alarm, instance, revert, following));
    }

    @Test
    public void explicitDateCanMoveAcrossMidnight() {
        Alarm alarm = repeating(UTC, 0, 30);
        Calendar now = at(UTC, Calendar.DECEMBER, 12, 22, 0);
        Calendar original = alarm.getNextAlarmTime(now);
        AlarmInstance instance = instance(original);
        Calendar previousEvening = at(UTC, Calendar.DECEMBER, 12, 23, 45);

        assertEquals(13, original.get(Calendar.DAY_OF_MONTH));
        assertTrue(NextOccurrence.canMove(alarm, instance, previousEvening, now));
        instance.mCloqOriginalWallTime = NextOccurrence.wallTime(original);
        instance.setAlarmTime(previousEvening);

        Calendar following = alarm.getNextAlarmTime(NextOccurrence.nextRegularAnchor(instance, previousEvening));
        assertEquals(at(UTC, Calendar.DECEMBER, 14, 0, 30).getTimeInMillis(), following.getTimeInMillis());
    }

    @Test
    public void dstGapIsRejectedAndFollowingDayKeepsItsWallTime() {
        assertNull(NextOccurrence.chosenTime(NEW_YORK, 2026, Calendar.MARCH, 8, 2, 30));
        Alarm alarm = repeating(NEW_YORK, 7, 0);
        Calendar original = at(NEW_YORK, Calendar.MARCH, 7, 7, 0);
        AlarmInstance instance = instance(original);
        instance.mCloqOriginalWallTime = NextOccurrence.wallTime(original);
        Calendar moved = at(NEW_YORK, Calendar.MARCH, 7, 8, 0);
        instance.setAlarmTime(moved);

        Calendar following = alarm.getNextAlarmTime(NextOccurrence.nextRegularAnchor(instance, moved));
        assertEquals(at(NEW_YORK, Calendar.MARCH, 8, 7, 0).getTimeInMillis(), following.getTimeInMillis());
        assertEquals(23 * 60 * 60 * 1000L, following.getTimeInMillis() - original.getTimeInMillis());
    }

    @Test
    public void snoozeDoesNotBecomeTheNextScheduledWakeUp() {
        Calendar now = at(UTC, Calendar.DECEMBER, 12, 5, 0);
        AlarmInstance snoozed = instance(at(UTC, Calendar.DECEMBER, 12, 5, 10));
        snoozed.mAlarmState = AlarmInstance.SNOOZE_STATE;
        AlarmInstance scheduled = instance(at(UTC, Calendar.DECEMBER, 12, 6, 0));
        assertSame(scheduled, NextOccurrence.upcoming(List.of(snoozed, scheduled), now));
    }

    private static Calendar at(TimeZone zone, int month, int day, int hour, int minute) {
        return NextOccurrence.chosenTime(zone, 2026, month, day, hour, minute);
    }

    private static AlarmInstance instance(Calendar time) {
        AlarmInstance instance = new AlarmInstance(time);
        instance.mTimeZone = time.getTimeZone().getID();
        return instance;
    }

    private static Alarm repeating(TimeZone zone, int hour, int minute) {
        Alarm alarm = new Alarm();
        alarm.timeZone = zone.getID();
        alarm.hour = hour;
        alarm.minutes = minute;
        alarm.daysOfWeek = Weekdays.fromBits(127);
        return alarm;
    }
}
