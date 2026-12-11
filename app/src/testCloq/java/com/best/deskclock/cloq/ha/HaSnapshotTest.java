// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;

import com.best.deskclock.cloq.NextOccurrence;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class HaSnapshotTest {
    @Test
    public void snoozedRepeatingAlarmReportsFollowingWakeUp() throws Exception {
        ContentResolver resolver = RuntimeEnvironment.getApplication().getContentResolver();
        TimeZone zone = TimeZone.getTimeZone("Asia/Jerusalem");
        Calendar now = NextOccurrence.chosenTime(zone, 2026, Calendar.DECEMBER, 12, 7, 5);
        Calendar snooze = NextOccurrence.chosenTime(zone, 2026, Calendar.DECEMBER, 12, 7, 10);
        Alarm alarm = new Alarm(2026, Calendar.DECEMBER, 12, 7, 0);
        alarm.label = "Work";
        alarm.enabled = true;
        alarm.timeZone = zone.getID();
        alarm.daysOfWeek = Weekdays.fromBits(127);
        alarm = alarm.addAlarm(resolver);
        AlarmInstance instance = alarm.createInstanceAfter(now);
        instance.setAlarmTime(snooze);
        instance.mAlarmState = AlarmInstance.SNOOZE_STATE;
        instance.addInstance(resolver);

        JSONObject snapshot = HaSnapshot.read(resolver, now);
        assertEquals("2026-12-13T07:00:00+02:00", snapshot.getString("next_alarm"));
        assertEquals(alarm.id, snapshot.getLong("alarm_id"));
        assertEquals("Work", snapshot.getString("label"));

        AlarmInstance.deleteInstance(resolver, instance.mId);
        JSONObject empty = HaSnapshot.read(resolver, now);
        assertTrue(empty.isNull("next_alarm"));
        assertTrue(empty.isNull("alarm_id"));
        assertTrue(empty.isNull("label"));
    }

    @Test
    public void requiresHttpsForRemoteAndRejectsCredentialsEmbeddedInUrl() {
        assertEquals("https://ha.example", HaClient.serverUrl("https://ha.example/", false));
        assertEquals("http://homeassistant.local:8123", HaClient.serverUrl("http://homeassistant.local:8123/", true));
        org.junit.Assert.assertNull(HaClient.serverUrl("http://ha.example", false));
        org.junit.Assert.assertNull(HaClient.serverUrl("https://user:secret@ha.example", false));
        org.junit.Assert.assertNull(HaClient.serverUrl("https://ha.example/#fragment", false));
    }
}
