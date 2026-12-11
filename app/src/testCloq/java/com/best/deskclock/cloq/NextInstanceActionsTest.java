// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.content.Context;

import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.alarms.AlarmStateManager;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlarmManager;

import java.util.Calendar;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class NextInstanceActionsTest {
    private Context context;
    private ContentResolver resolver;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        resolver = context.getContentResolver();
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
    }

    @Test
    public void repeatingSkipSchedulesSuccessorAndUndoRestoresOnlyOriginal() {
        Alarm alarm = alarm(true);
        AlarmInstance original = createInstance(alarm);
        Calendar originalTime = original.getAlarmTime();
        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.SKIP, null));

        NextInstanceActions.Options skipped = NextInstanceActions.options(resolver, alarm.id);
        assertEquals(original.mId, skipped.skipped().mId);
        assertEquals(alarm.getNextAlarmTime(originalTime).getTimeInMillis(), skipped.upcoming().getAlarmTime().getTimeInMillis());
        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.UNDO_SKIP, null));

        assertEquals(1, AlarmInstance.getInstancesByAlarmId(resolver, alarm.id).size());
        NextInstanceActions.Options restored = NextInstanceActions.options(resolver, alarm.id);
        assertNull(restored.skipped());
        assertEquals(originalTime.getTimeInMillis(), restored.upcoming().getAlarmTime().getTimeInMillis());
    }

    @Test
    public void oneTimeSkipKeepsDeleteAfterUseAlarmUntilRetirement() {
        Alarm alarm = alarm(false);
        AlarmInstance original = createInstance(alarm);
        Calendar originalTime = original.getAlarmTime();
        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.SKIP, null));
        assertNotNull(Alarm.getAlarm(resolver, alarm.id));
        assertNull(NextInstanceActions.options(resolver, alarm.id).upcoming());

        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.UNDO_SKIP, null));
        assertNotNull(NextInstanceActions.options(resolver, alarm.id).upcoming());
        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.SKIP, null));

        AlarmInstance skipped = AlarmInstance.getInstance(resolver, original.mId);
        AlarmStateManager.deleteInstanceAndUpdateParent(context, DeskClockApplication.getDefaultSharedPreferences(context),
            skipped, false);
        assertNull(Alarm.getAlarm(resolver, alarm.id));
        assertNull(AlarmInstance.getInstance(resolver, original.mId));
    }

    @Test
    public void movingAndRevertingDoNotEditTheRepeatingSchedule() {
        Alarm alarm = alarm(true);
        AlarmInstance original = createInstance(alarm);
        Calendar originalTime = original.getAlarmTime();
        Calendar movedTime = (Calendar) originalTime.clone();
        movedTime.add(Calendar.HOUR_OF_DAY, -1);
        NextInstanceActions.TimeChoice choice = new NextInstanceActions.TimeChoice(movedTime.get(Calendar.YEAR),
            movedTime.get(Calendar.MONTH), movedTime.get(Calendar.DAY_OF_MONTH), movedTime.get(Calendar.HOUR_OF_DAY),
            movedTime.get(Calendar.MINUTE));

        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, originalTime,
            NextInstanceActions.Action.MOVE, choice));
        AlarmInstance moved = AlarmInstance.getInstance(resolver, original.mId);
        assertEquals(movedTime.getTimeInMillis(), moved.getAlarmTime().getTimeInMillis());
        assertEquals(originalTime.getTimeInMillis(), NextOccurrence.original(moved).getTimeInMillis());
        assertEquals(alarm.hour, Alarm.getAlarm(resolver, alarm.id).hour);
        assertTrue(NextInstanceActions.apply(context, alarm.id, original.mId, movedTime,
            NextInstanceActions.Action.REVERT, null));
        AlarmInstance reverted = AlarmInstance.getInstance(resolver, original.mId);
        assertEquals(originalTime.getTimeInMillis(), reverted.getAlarmTime().getTimeInMillis());
        assertEquals(0, reverted.mCloqOriginalWallTime);
    }

    private Alarm alarm(boolean repeating) {
        Calendar later = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        later.setTimeInMillis(DataModel.getDataModel().getCalendar().getTimeInMillis());
        later.add(Calendar.HOUR_OF_DAY, 3);
        Alarm alarm = new Alarm(later.get(Calendar.YEAR), later.get(Calendar.MONTH), later.get(Calendar.DAY_OF_MONTH),
            later.get(Calendar.HOUR_OF_DAY), later.get(Calendar.MINUTE));
        alarm.enabled = true;
        alarm.timeZone = "UTC";
        alarm.daysOfWeek = repeating ? Weekdays.fromBits(127) : Weekdays.NONE;
        alarm.deleteAfterUse = !repeating;
        return alarm.addAlarm(resolver);
    }

    private AlarmInstance createInstance(Alarm alarm) {
        AlarmInstance instance = alarm.createInstanceAfter(DataModel.getDataModel().getCalendar());
        instance.addInstance(resolver);
        return instance;
    }
}
