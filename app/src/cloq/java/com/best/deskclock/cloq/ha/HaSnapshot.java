// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.content.ContentResolver;

import com.best.deskclock.cloq.NextOccurrence;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

final class HaSnapshot {
    private HaSnapshot() {}

    record Next(Calendar time, Long alarmId, String label, boolean modified) {
        boolean matches(AlarmInstance instance) {
            return Objects.equals(alarmId, instance.mAlarmId)
                && time.getTimeInMillis() == instance.getAlarmTime().getTimeInMillis();
        }
    }

    static JSONObject read(ContentResolver resolver, Calendar now) throws JSONException {
        Next next = next(resolver, now);
        return new JSONObject()
            .put("next_alarm", next == null ? JSONObject.NULL : timestamp(next.time()))
            .put("label", next == null || next.label() == null ? JSONObject.NULL : next.label())
            .put("alarm_id", next == null || next.alarmId() == null ? JSONObject.NULL : next.alarmId())
            .put("modified", next != null && next.modified());
    }

    /** The occurrence that the Home Assistant sensor reports, or null if nothing is scheduled. */
    static Next next(ContentResolver resolver, Calendar now) {
        List<AlarmInstance> instances = AlarmInstance.getInstances(resolver, null);
        AlarmInstance scheduled = NextOccurrence.upcoming(instances, now);
        Next next = scheduled == null ? null : new Next(scheduled.getAlarmTime(), scheduled.mAlarmId, scheduled.mLabel,
            scheduled.mCloqOriginalWallTime != 0);

        // A repeating alarm normally gets its next instance when disarmed. Publish its next
        // wake-up while it is firing or snoozed as well, using the same schedule and pause rules.
        Set<Long> hasFutureInstance = new HashSet<>();
        for (AlarmInstance instance : instances) {
            if (NextOccurrence.isUpcoming(instance, now)) {
                hasFutureInstance.add(instance.mAlarmId);
            }
        }
        for (AlarmInstance instance : instances) {
            if (instance.mAlarmId == null || hasFutureInstance.contains(instance.mAlarmId)
                    || (instance.mAlarmState != AlarmInstance.FIRED_STATE && instance.mAlarmState != AlarmInstance.SNOOZE_STATE)) {
                continue;
            }
            Alarm alarm = Alarm.getAlarm(resolver, instance.mAlarmId);
            if (alarm == null || !alarm.enabled || !alarm.daysOfWeek.isRepeating()) {
                continue;
            }
            Calendar following = alarm.getNextAlarmTime(NextOccurrence.nextRegularAnchor(instance, now));
            if (next == null || following.before(next.time())) {
                next = new Next(following, alarm.id, alarm.label, false);
            }
        }
        return next;
    }

    static String timestamp(Calendar time) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT);
        format.setTimeZone(time.getTimeZone());
        String value = format.format(time.getTime());
        int minutes = value.length() - 2;
        return value.substring(0, minutes) + ":" + value.substring(minutes);
    }
}
