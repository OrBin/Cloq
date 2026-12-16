// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;

import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.alarms.AlarmStateManager;
import com.best.deskclock.alarms.AlarmVisualCache;
import com.best.deskclock.cloq.ha.HaSync;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import java.util.Calendar;
import java.util.List;

final class NextInstanceActions {
    enum Action { SKIP, UNDO_SKIP, MOVE, REVERT }

    record Options(AlarmInstance upcoming, AlarmInstance skipped) {}

    record TimeChoice(int year, int month, int day, int hour, int minute) {}

    private NextInstanceActions() {}

    static Options options(ContentResolver resolver, long alarmId) {
        List<AlarmInstance> instances = AlarmInstance.getInstancesByAlarmId(resolver, alarmId);
        Calendar now = DataModel.getDataModel().getCalendar();
        return new Options(NextOccurrence.upcoming(instances, now), NextOccurrence.skipped(instances, now));
    }

    static boolean apply(Context context, long alarmId, long instanceId, Calendar expectedTime,
                         Action action, TimeChoice choice) {
        synchronized (AlarmStateManager.class) {
            ContentResolver resolver = context.getContentResolver();
            Alarm alarm = Alarm.getAlarm(resolver, alarmId);
            if (alarm == null || !alarm.enabled || alarm.lock) {
                return false;
            }
            Options options = options(resolver, alarmId);
            AlarmInstance instance = action == Action.UNDO_SKIP ? options.skipped() : options.upcoming();
            if (instance == null || instance.mId != instanceId
                    || instance.getAlarmTime().getTimeInMillis() != expectedTime.getTimeInMillis()
                    || (action != Action.UNDO_SKIP && options.skipped() != null)) {
                return false;
            }

            SharedPreferences prefs = DeskClockApplication.getDefaultSharedPreferences(context);
            switch (action) {
                case SKIP -> {
                    instance.mCloqSkipped = true;
                    AlarmStateManager.setPreDismissState(context, prefs, instance, false);
                    HaSync.recordEvent(context, HaSync.Event.SKIPPED, instance, instance.getAlarmTime(), null);
                }
                case UNDO_SKIP -> {
                    // Restore the skipped row first. If interrupted, its earlier time takes priority.
                    instance.mCloqSkipped = false;
                    restore(context, prefs, instance);
                    if (options.upcoming() != null) {
                        AlarmStateManager.unregisterInstance(context, prefs, options.upcoming());
                        AlarmInstance.deleteInstance(resolver, options.upcoming().mId);
                    }
                    AlarmStateManager.updateNextAlarm(context);
                }
                case MOVE, REVERT -> {
                    Calendar now = DataModel.getDataModel().getCalendar();
                    Calendar original = NextOccurrence.original(instance);
                    Calendar chosen = action == Action.REVERT ? original : NextOccurrence.chosenTime(
                        alarm.getTimeZone(), choice.year(), choice.month(), choice.day(), choice.hour(), choice.minute());
                    if (!NextOccurrence.canMove(alarm, instance, chosen, now)) {
                        return false;
                    }
                    instance.mCloqOriginalWallTime = chosen.compareTo(original) == 0 ? 0 : NextOccurrence.wallTime(original);
                    instance.setAlarmTime(chosen);
                    instance.mTimeZone = alarm.timeZone;
                    restore(context, prefs, instance);
                    AlarmStateManager.updateNextAlarm(context);
                }
            }
            return true;
        }
    }

    private static void restore(Context context, SharedPreferences prefs, AlarmInstance instance) {
        instance.mAlarmState = AlarmInstance.SILENT_STATE;
        instance.updateInstance(context.getContentResolver());
        AlarmVisualCache.invalidate(instance.mAlarmId);
        AlarmStateManager.registerInstance(context, prefs, instance, false);
    }
}
