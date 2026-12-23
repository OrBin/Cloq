// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentHostCallback;

import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.alarms.AlarmFragment;
import com.best.deskclock.alarms.AlarmStateManager;
import com.best.deskclock.alarms.AlarmTimeClickHandler;
import com.best.deskclock.alarms.AlarmUpdateHandler;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.controller.HandleApiCalls;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class HaCancellationTest {
    private Context context;
    private ContentResolver resolver;
    private SharedPreferences prefs;
    private AlarmUpdateHandler updates;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        resolver = context.getContentResolver();
        prefs = DeskClockApplication.getDefaultSharedPreferences(context);
        updates = new AlarmUpdateHandler(context, prefs, Typeface.DEFAULT, null, null, false);
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        HaSync.preferences(context).edit().putBoolean(HaSync.ENABLED, true).putString(HaSync.GENERATION, "test").commit();
    }

    @Test
    public void earlyDismissSendsOneCancelAndRegistrationSendsNothing() throws Exception {
        Alarm alarm = alarm(3, true, "Work");
        AlarmInstance instance = instance(alarm);
        AlarmStateManager.setPreDismissState(context, prefs, instance, true);

        JSONObject event = onlyEvent("cloq_alarm_cancelled");
        assertEquals(alarm.id, event.getLong("alarm_id"));
        assertEquals("Work", event.getString("label"));
        assertEquals(HaSnapshot.timestamp(instance.getAlarmTime()), event.getString("alarm_time"));
        assertTrue(event.has("event_id"));
        assertTrue(event.has("occurred_at"));
        assertTrue(event.getBoolean("was_next"));

        AlarmStateManager.registerInstance(context, prefs, AlarmInstance.getInstance(resolver, instance.mId), true);
        AlarmStateManager.fixAlarmInstances(context, prefs);
        AlarmStateManager.deleteInstanceAndUpdateParent(context, prefs,
            AlarmInstance.getInstance(resolver, instance.mId), false);
        assertEquals(1, events().size());
    }

    @Test
    public void dismissIntentCancelsAnUpcomingAlarm() throws Exception {
        Alarm alarm = alarm(3, true, "Work");
        instance(alarm);
        AppExecutors.getDiskIO().submit(() -> HandleApiCalls.dismissAlarm(context, prefs, alarm)).get();
        assertTrue(onlyEvent("cloq_alarm_cancelled").getBoolean("was_next"));
    }

    @Test
    public void skippedOccurrenceSendsNoCancel() throws Exception {
        AlarmInstance instance = instance(alarm(3, true, "Work"));
        instance.mCloqSkipped = true;
        AlarmStateManager.setPreDismissState(context, prefs, instance, false);
        assertTrue(events().isEmpty());
    }

    @Test
    public void deleteOfALaterAlarmIsNotTheNextOne() throws Exception {
        instance(alarm(3, true, "First"));
        Alarm later = alarm(5, true, "Later");
        instance(later);
        updates.asyncDeleteAlarm(later);
        waitForDisk();

        JSONObject event = onlyEvent("cloq_alarm_cancelled");
        assertEquals(later.id, event.getLong("alarm_id"));
        assertFalse(event.getBoolean("was_next"));
        assertNull(Alarm.getAlarm(resolver, later.id));
    }

    @Test
    public void deleteOfTheEarliestAlarmIsTheNextOne() throws Exception {
        instance(alarm(5, true, "Later"));
        Alarm first = alarm(3, false, "First");
        instance(first);
        updates.asyncDeleteAlarm(first);
        waitForDisk();
        assertTrue(onlyEvent("cloq_alarm_cancelled").getBoolean("was_next"));
    }

    @Test
    public void followingRingOfASnoozedAlarmCountsAsNext() throws Exception {
        AlarmInstance snoozed = instance(alarm(3, true, "Snoozed"));
        snooze(snoozed);
        Alarm later = alarm(40, false, "Later");
        instance(later);
        updates.asyncDeleteAlarm(later);
        waitForDisk();
        assertFalse(onlyEvent("cloq_alarm_cancelled").getBoolean("was_next"));
    }

    @Test
    public void editsAndDisabledAlarmsSendNothing() throws Exception {
        Alarm alarm = alarm(3, true, "Work");
        instance(alarm);
        alarm.minutes = (alarm.minutes + 1) % 60;
        updates.asyncUpdateAlarm(alarm, false, false);
        alarm.label = "New label";
        updates.asyncUpdateAlarm(alarm, false, true);
        waitForDisk();
        assertTrue(events().isEmpty());

        Alarm disabled = alarm(4, true, "Off");
        disabled.enabled = false;
        disabled.updateAlarm(resolver);
        updates.asyncDeleteAlarm(disabled);
        waitForDisk();
        assertTrue(events().isEmpty());
    }

    @Test
    public void toggleOffReportsTheWholeSyncGroupAgainstTheOriginalSchedule() throws Exception {
        Alarm toggled = syncedAlarm(3);
        instance(toggled);
        Alarm second = syncedAlarm(5);
        instance(second);
        instance(alarm(7, true, "Other"));

        clickHandler().setAlarmEnabled(toggled, false);
        waitForGroup();

        List<JSONObject> events = events();
        assertEquals(2, events.size());
        assertCancelled(events.get(0), toggled, true);
        assertCancelled(events.get(1), second, false);
        assertFalse(Alarm.getAlarm(resolver, second.id).enabled);
    }

    @Test
    public void toggleOffFindsTheNextAlarmElsewhereInTheSyncGroup() throws Exception {
        Alarm next = syncedAlarm(3);
        instance(next);
        Alarm toggled = syncedAlarm(5);
        instance(toggled);

        clickHandler().setAlarmEnabled(toggled, false);
        waitForGroup();

        List<JSONObject> events = events();
        assertEquals(2, events.size());
        assertCancelled(events.get(0), toggled, false);
        assertCancelled(events.get(1), next, true);
    }

    @Test
    public void toggleOnSendsNothing() throws Exception {
        Alarm alarm = alarm(3, true, "Work");
        alarm.enabled = false;
        alarm.updateAlarm(resolver);
        clickHandler().setAlarmEnabled(alarm, true);
        waitForDisk();
        assertTrue(events().isEmpty());
        assertEquals(1, AlarmInstance.getInstancesByAlarmId(resolver, alarm.id).size());
    }

    @Test
    public void cancellingASnoozedAlarmIsADismiss() throws Exception {
        Alarm deleted = alarm(3, true, "Deleted");
        snooze(instance(deleted));
        updates.asyncDeleteAlarm(deleted);
        waitForDisk();
        assertEquals(deleted.id, onlyEvent("cloq_alarm_dismissed").getLong("alarm_id"));

        clearEvents();
        Alarm toggled = alarm(3, true, "Toggled");
        snooze(instance(toggled));
        clickHandler().setAlarmEnabled(toggled, false);
        waitForDisk();
        assertEquals(toggled.id, onlyEvent("cloq_alarm_dismissed").getLong("alarm_id"));

        clearEvents();
        Alarm dismissed = alarm(3, true, "Dismissed");
        AlarmInstance snoozed = instance(dismissed);
        snooze(snoozed);
        AlarmStateManager.setPreDismissState(context, prefs, snoozed, true);
        AlarmStateManager.deleteInstanceAndUpdateParent(context, prefs, snoozed, false);
        assertEquals(dismissed.id, onlyEvent("cloq_alarm_dismissed").getLong("alarm_id"));
    }

    private Alarm syncedAlarm(int hours) {
        Alarm alarm = alarm(hours, true, "Group");
        alarm.syncByLabel = true;
        alarm.updateAlarm(resolver);
        return alarm;
    }

    private Alarm alarm(int hours, boolean repeating, String label) {
        Calendar time = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        time.setTimeInMillis(DataModel.getDataModel().getCalendar().getTimeInMillis());
        time.add(Calendar.HOUR_OF_DAY, hours);
        Alarm alarm = new Alarm(time.get(Calendar.YEAR), time.get(Calendar.MONTH), time.get(Calendar.DAY_OF_MONTH),
            time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE));
        alarm.enabled = true;
        alarm.timeZone = "UTC";
        alarm.label = label;
        alarm.daysOfWeek = repeating ? Weekdays.fromBits(127) : Weekdays.NONE;
        return alarm.addAlarm(resolver);
    }

    private AlarmInstance instance(Alarm alarm) {
        AlarmInstance instance = alarm.createInstanceAfter(DataModel.getDataModel().getCalendar());
        instance.addInstance(resolver);
        return instance;
    }

    private void snooze(AlarmInstance instance) {
        Calendar ring = DataModel.getDataModel().getCalendar();
        ring.add(Calendar.MINUTE, 10);
        instance.setAlarmTime(ring);
        instance.mAlarmState = AlarmInstance.SNOOZE_STATE;
        instance.updateInstance(resolver);
    }

    private AlarmTimeClickHandler clickHandler() {
        AlarmFragment fragment = new AlarmFragment();
        // The handler needs a context from the fragment, but no view.
        ReflectionHelpers.setField(fragment, "mHost", new FragmentHostCallback<Context>(
                context, new Handler(Looper.getMainLooper()), 0) {
            @Nullable
            @Override
            public Context onGetHost() {
                return context;
            }
        });
        return new AlarmTimeClickHandler(fragment, updates, new AlarmTimeClickHandler.Config("", null, 0), null);
    }

    private static void waitForDisk() throws Exception {
        AppExecutors.getDiskIO().submit(() -> {}).get();
    }

    private static void waitForGroup() throws Exception {
        // The group update queues more disk work two times.
        for (int round = 0; round < 3; round++) {
            waitForDisk();
        }
    }

    private static void assertCancelled(@NonNull JSONObject event, Alarm alarm, boolean wasNext) throws Exception {
        assertEquals("cloq_alarm_cancelled", event.getString("event_type"));
        assertEquals(alarm.id, event.getJSONObject("event_data").getLong("alarm_id"));
        assertEquals(wasNext, event.getJSONObject("event_data").getBoolean("was_next"));
    }

    private JSONObject onlyEvent(String type) throws Exception {
        List<JSONObject> events = events();
        assertEquals(1, events.size());
        assertEquals(type, events.get(0).getString("event_type"));
        return events.get(0).getJSONObject("event_data");
    }

    private void clearEvents() {
        HaSync.preferences(context).edit().remove("events").commit();
    }

    private List<JSONObject> events() throws Exception {
        JSONArray stored = new JSONArray(HaSync.preferences(context).getString("events", "[]"));
        List<JSONObject> events = new ArrayList<>();
        for (int index = 0; index < stored.length(); index++) {
            events.add(stored.getJSONObject(index).getJSONObject("payload"));
        }
        return events;
    }
}
