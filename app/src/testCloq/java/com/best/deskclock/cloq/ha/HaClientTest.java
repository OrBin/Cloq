// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;

import androidx.preference.SwitchPreferenceCompat;

import com.best.deskclock.R;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class HaClientTest {
    @Test
    public void settingsOpenWithSyncOff() {
        try (var controller = Robolectric.buildActivity(HaSettingsActivity.class).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            var settings = (HaSettingsActivity.HaSettingsFragment) controller.get()
                .getSupportFragmentManager().findFragmentById(R.id.content_frame);
            SwitchPreferenceCompat enabled = settings.findPreference("cloq_ha_enabled");
            org.junit.Assert.assertFalse(enabled.isChecked());
        }
    }

    @Test
    public void nativeWebhookRegistersTimestampSensorAndSendsLatestPayloadAndEvents() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(json("{\"next_alarm\":{\"success\":false,\"error\":{\"code\":\"not_registered\"}}}"));
            server.enqueue(json("{\"success\":true}"));
            server.enqueue(json("{\"next_alarm\":{\"success\":true}}"));
            server.enqueue(json("{}"));
            server.start();
            // The fake uses loopback HTTP. The settings validator separately requires HTTPS for external URLs.
            var connection = new HaConnectionStore.Connection("http://localhost:" + server.getPort(),
                "test_webhook", "", "");
            JSONObject current = new JSONObject().put("next_alarm", "2026-12-13T07:00:00+02:00")
                .put("label", "Work").put("alarm_id", 8).put("modified", true);
            HaClient.sendSnapshot(context, connection, current);
            HaClient.sendSnapshot(context, connection, new JSONObject().put("next_alarm", JSONObject.NULL)
                .put("label", JSONObject.NULL).put("alarm_id", JSONObject.NULL).put("modified", false));
            JSONObject event = new JSONObject().put("event_type", "cloq_alarm_snoozed")
                .put("event_data", new JSONObject().put("snooze_until", "2026-12-13T07:10:00+02:00"));
            HaClient.sendEvent(context, connection, event);

            RecordedRequest first = server.takeRequest(1, TimeUnit.SECONDS);
            org.junit.Assert.assertNotNull(first);
            assertEquals("/api/webhook/test_webhook", first.getPath());
            assertNull(first.getHeader("Authorization"));
            assertEquals("update_sensor_states", new JSONObject(first.getBody().readUtf8()).getString("type"));

            JSONObject registered = body(server);
            JSONObject sensor = registered.getJSONObject("data");
            assertEquals("register_sensor", registered.getString("type"));
            assertEquals("timestamp", sensor.getString("device_class"));
            assertEquals("2026-12-13T07:00:00+02:00", sensor.getString("state"));
            assertEquals("Work", sensor.getJSONObject("attributes").getString("label"));

            JSONObject cleared = body(server).getJSONArray("data").getJSONObject(0);
            assertTrue(cleared.isNull("state"));
            assertTrue(cleared.getJSONObject("attributes").isNull("alarm_id"));
            JSONObject fired = body(server);
            assertEquals("fire_event", fired.getString("type"));
            assertEquals("cloq_alarm_snoozed", fired.getJSONObject("data").getString("event_type"));
        }
    }

    private static JSONObject body(MockWebServer server) throws Exception {
        RecordedRequest result = server.takeRequest(1, TimeUnit.SECONDS);
        org.junit.Assert.assertNotNull(result);
        return new JSONObject(result.getBody().readUtf8());
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }
}
