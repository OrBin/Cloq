// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/** Timing rules shared by the alarm controls, scheduling and Home Assistant. */
public final class NextOccurrence {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private NextOccurrence() {}

    public static boolean isUpcoming(AlarmInstance instance, Calendar now) {
        return instance.mAlarmState < AlarmInstance.SNOOZE_STATE && instance.getAlarmTime().after(now);
    }

    public static AlarmInstance upcoming(List<AlarmInstance> instances, Calendar now) {
        AlarmInstance next = null;
        for (AlarmInstance instance : instances) {
            if (isUpcoming(instance, now)
                    && (next == null || instance.getAlarmTime().before(next.getAlarmTime()))) {
                next = instance;
            }
        }
        return next;
    }

    public static AlarmInstance skipped(List<AlarmInstance> instances, Calendar now) {
        for (AlarmInstance instance : instances) {
            if (instance.mCloqSkipped && instance.mAlarmState == AlarmInstance.PREDISMISSED_STATE
                    && instance.getAlarmTime().after(now)) {
                return instance;
            }
        }
        return null;
    }

    // Store wall-clock fields together so floating alarms can follow the phone's time zone.
    public static long wallTime(Calendar time) {
        return copyWallTime(time, UTC).getTimeInMillis();
    }

    public static Calendar original(AlarmInstance instance) {
        if (instance.mCloqOriginalWallTime == 0) {
            return instance.getAlarmTime();
        }
        Calendar wallTime = Calendar.getInstance(UTC);
        wallTime.setTimeInMillis(instance.mCloqOriginalWallTime);
        return copyWallTime(wallTime, instance.getTimeZone());
    }

    private static Calendar copyWallTime(Calendar time, TimeZone zone) {
        Calendar result = Calendar.getInstance(zone);
        result.clear();
        result.set(time.get(Calendar.YEAR), time.get(Calendar.MONTH), time.get(Calendar.DAY_OF_MONTH),
            time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE), 0);
        return result;
    }

    public static Calendar chosenTime(TimeZone zone, int year, int month, int day, int hour, int minute) {
        Calendar chosen = Calendar.getInstance(zone);
        chosen.clear();
        chosen.setLenient(false);
        chosen.set(year, month, day, hour, minute, 0);
        try {
            chosen.getTimeInMillis();
            return chosen;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static boolean canMove(Alarm alarm, AlarmInstance instance, Calendar chosen, Calendar now) {
        return chosen != null && chosen.after(now)
            && (!alarm.daysOfWeek.isRepeating() || chosen.before(alarm.getNextAlarmTime(original(instance))));
    }

    public static Calendar nextRegularAnchor(AlarmInstance instance, Calendar now) {
        Calendar original = original(instance);
        Calendar effective = instance.getAlarmTime();
        Calendar occurrenceEnd = original.after(effective) ? original : effective;
        return now.after(occurrenceEnd) ? now : occurrenceEnd;
    }
}
