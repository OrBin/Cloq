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
import java.util.Set;

final class HaSnapshot {
    private HaSnapshot() {}

    static JSONObject read(ContentResolver resolver, Calendar now) throws JSONException {
        List<AlarmInstance> instances = AlarmInstance.getInstances(resolver, null);
        AlarmInstance scheduled = NextOccurrence.upcoming(instances, now);
        Calendar nextTime = scheduled == null ? null : scheduled.getAlarmTime();
        Long alarmId = scheduled == null ? null : scheduled.mAlarmId;
        String label = scheduled == null ? null : scheduled.mLabel;
        boolean modified = scheduled != null && scheduled.mCloqOriginalWallTime != 0;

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
            if (nextTime == null || following.before(nextTime)) {
                nextTime = following;
                alarmId = alarm.id;
                label = alarm.label;
                modified = false;
            }
        }

        return new JSONObject()
            .put("next_alarm", nextTime == null ? JSONObject.NULL : timestamp(nextTime))
            .put("label", label == null ? JSONObject.NULL : label)
            .put("alarm_id", alarmId == null ? JSONObject.NULL : alarmId)
            .put("modified", modified);
    }

    static String timestamp(Calendar time) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT);
        format.setTimeZone(time.getTimeZone());
        String value = format.format(time.getTime());
        int minutes = value.length() - 2;
        return value.substring(0, minutes) + ":" + value.substring(minutes);
    }
}
