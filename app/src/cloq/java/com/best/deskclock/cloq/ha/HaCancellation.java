// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.content.ContentResolver;
import android.content.Context;

import com.best.deskclock.alarms.AlarmUpdateHandler;
import com.best.deskclock.cloq.NextOccurrence;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.LogUtils;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Reports the alarms that the user cancels. Call these methods before the instances change, because
 * the event says whether the cancelled occurrence was the next one.
 */
public final class HaCancellation {
    private HaCancellation() {}

    public static void dismissedEarly(Context context, AlarmInstance instance) {
        // "Skip next" also pre-dismisses the instance, and sends its own event.
        if (!instance.mCloqSkipped) {
            report(context, resolver -> List.of(instance));
        }
    }

    public static void deleted(Context context, long alarmId) {
        report(context, resolver -> AlarmInstance.getInstancesByAlarmId(resolver, alarmId));
    }

    /** Reports the whole sync group at once, so that "was next" describes the schedule before the group changes. */
    public static void turnedOff(Context context, Alarm source) {
        report(context, resolver -> {
            List<AlarmInstance> instances = new ArrayList<>(AlarmInstance.getInstancesByAlarmId(resolver, source.id));
            if (source.syncByLabel && source.label != null && !source.label.trim().isEmpty()) {
                for (Alarm alarm : Alarm.getAlarms(resolver, null)) {
                    if (alarm.enabled && AlarmUpdateHandler.isInSyncGroup(source, alarm)) {
                        instances.addAll(AlarmInstance.getInstancesByAlarmId(resolver, alarm.id));
                    }
                }
            }
            return instances;
        });
    }

    private interface Source {
        List<AlarmInstance> read(ContentResolver resolver);
    }

    private static void report(Context context, Source source) {
        try {
            if (!HaSync.isEnabled(context)) {
                return;
            }
            ContentResolver resolver = context.getContentResolver();
            Calendar now = DataModel.getDataModel().getCalendar();
            HaSnapshot.Next next = HaSnapshot.next(resolver, now);
            for (AlarmInstance instance : source.read(resolver)) {
                if (instance.mAlarmState == AlarmInstance.FIRED_STATE || instance.mAlarmState == AlarmInstance.SNOOZE_STATE) {
                    // The alarm already rang, so this ends the ring instead of cancelling a future one.
                    HaSync.recordEvent(context, HaSync.Event.DISMISSED, instance, instance.getAlarmTime(), null);
                } else if (NextOccurrence.isUpcoming(instance, now)) {
                    HaSync.recordCancelled(context, instance, next != null && next.matches(instance));
                }
            }
        } catch (RuntimeException e) {
            // A reporting failure must not stop the user from cancelling the alarm.
            LogUtils.e("Could not report the cancelled alarm", e);
        }
    }
}
