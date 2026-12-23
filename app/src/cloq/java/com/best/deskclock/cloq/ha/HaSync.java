// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.WorkManager;

import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.DeviceUtils;
import com.best.deskclock.utils.LogUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class HaSync {
    static final String STATE_WORK = "cloq-ha-state";
    static final String EVENT_WORK = "cloq-ha-events";
    static final String GENERATION = "generation";
    static final String ENABLED = "enabled";
    static final String LAST_SUCCESS = "last_sync";
    static final String LAST_ERROR = "last_error";
    static final String LAST_SNAPSHOT = "last_snapshot";
    static final String TEST_REQUEST = "test_request";
    static final String TEST_SENT = "test_sent";
    private static final String EVENTS = "events";
    private static final String DEVICE_ID = "device_id";
    private static final long EVENT_AGE_MS = TimeUnit.MINUTES.toMillis(15);
    private static final int MAX_EVENTS = 32;

    public enum Event {
        STARTED("cloq_alarm_started"),
        SNOOZED("cloq_alarm_snoozed"),
        DISMISSED("cloq_alarm_dismissed"),
        SKIPPED("cloq_alarm_skipped"),
        CANCELLED("cloq_alarm_cancelled");

        final String type;

        Event(String type) {
            this.type = type;
        }
    }

    private HaSync() {}

    static SharedPreferences preferences(Context context) {
        Context app = context.getApplicationContext();
        Context storage = Build.VERSION.SDK_INT >= 24 ? app.createDeviceProtectedStorageContext() : app;
        return storage.getSharedPreferences("cloq_ha_delivery", Context.MODE_PRIVATE);
    }

    @SuppressLint("ApplySharedPref") // Persist the device ID before handing it to Home Assistant.
    static synchronized String deviceId(Context context) {
        SharedPreferences prefs = preferences(context);
        String current = prefs.getString(DEVICE_ID, null);
        if (current != null) {
            return current;
        }
        String id = UUID.randomUUID().toString();
        if (!prefs.edit().putString(DEVICE_ID, id).commit()) {
            throw new IllegalStateException("Could not store the Cloq device ID");
        }
        return id;
    }

    @SuppressLint("ApplySharedPref") // Persist the generation before scheduling any work for it.
    static synchronized void setEnabled(Context context, boolean enabled) {
        boolean saved = preferences(context).edit()
            .putBoolean(ENABLED, enabled)
            .putString(GENERATION, UUID.randomUUID().toString())
            .remove(LAST_SNAPSHOT).remove(TEST_REQUEST).remove(TEST_SENT)
            .remove(EVENTS).remove(LAST_ERROR).remove(LAST_SUCCESS).commit();
        if (!saved) {
            throw new IllegalStateException("Could not store the Cloq delivery settings");
        }
        if (enabled) {
            requestState(context, false, 0);
        } else {
            WorkManager manager = WorkManager.getInstance(context.getApplicationContext());
            manager.cancelUniqueWork(STATE_WORK);
            manager.cancelUniqueWork(EVENT_WORK);
        }
    }

    public static void alarmChanged(Context context) {
        try {
            requestState(context, false, 5);
        } catch (RuntimeException e) {
            LogUtils.e("Could not schedule Cloq sync", e);
        }
    }

    static void sendTest(Context context) {
        requestState(context, true, 0);
    }

    private static synchronized void requestState(Context context, boolean force, int delaySeconds) {
        SharedPreferences prefs = preferences(context);
        if (!prefs.getBoolean(ENABLED, false) || !DeviceUtils.isUserUnlocked(context)) {
            return;
        }
        if (force) {
            prefs.edit().putLong(TEST_REQUEST, prefs.getLong(TEST_REQUEST, 0) + 1).apply();
        }
        enqueue(context, STATE_WORK, delaySeconds);
    }

    public static void resume(Context context) {
        // An unlock or fresh foreground launch reads the database again, including Direct Boot changes.
        try {
            synchronized (HaSync.class) {
                requestState(context, false, 5);
                if (preferences(context).getBoolean(ENABLED, false) && DeviceUtils.isUserUnlocked(context)
                        && nextEvent(context) != null) {
                    enqueue(context, EVENT_WORK, 0);
                }
            }
        } catch (RuntimeException | JSONException e) {
            LogUtils.e("Could not resume Cloq delivery", e);
        }
    }

    static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    public static void recordEvent(Context context, Event type, AlarmInstance instance,
                                   Calendar scheduledTime, Calendar snoozeUntil) {
        record(context, type, instance, scheduledTime, snoozeUntil, null);
    }

    static void recordCancelled(Context context, AlarmInstance instance, boolean wasNext) {
        record(context, Event.CANCELLED, instance, instance.getAlarmTime(), null, wasNext);
    }

    @SuppressLint("ApplySharedPref") // Workers can run immediately and the alarm process can exit after this transition.
    private static synchronized void record(Context context, Event type, AlarmInstance instance,
                                            Calendar scheduledTime, Calendar snoozeUntil, Boolean wasNext) {
        try {
            if (!isEnabled(context)) {
                return;
            }
            SharedPreferences prefs = preferences(context);
            Calendar now = Calendar.getInstance();
            JSONObject data = new JSONObject()
                .put("event_id", UUID.randomUUID().toString())
                .put("alarm_id", instance.mAlarmId == null ? JSONObject.NULL : instance.mAlarmId)
                .put("label", instance.mLabel)
                .put("alarm_time", HaSnapshot.timestamp(scheduledTime))
                .put("occurred_at", HaSnapshot.timestamp(now));
            if (snoozeUntil != null) {
                data.put("snooze_until", HaSnapshot.timestamp(snoozeUntil));
            }
            if (wasNext != null) {
                data.put("was_next", wasNext);
            }
            JSONObject payload = new JSONObject().put("event_type", type.type).put("event_data", data);
            JSONArray events = freshEvents(prefs, now.getTimeInMillis());
            if (events.length() >= MAX_EVENTS) {
                events.remove(0);
            }
            events.put(new JSONObject().put("time", now.getTimeInMillis()).put("payload", payload));
            if (!prefs.edit().putString(EVENTS, events.toString()).commit()) {
                throw new IllegalStateException("Could not store the Cloq alarm event");
            }
            if (DeviceUtils.isUserUnlocked(context)) {
                enqueue(context, EVENT_WORK, 0);
            }
        } catch (RuntimeException | JSONException e) {
            LogUtils.e("Could not queue Cloq alarm event", e);
        }
    }

    static synchronized JSONObject nextEvent(Context context) throws JSONException {
        SharedPreferences prefs = preferences(context);
        JSONArray events = freshEvents(prefs, System.currentTimeMillis());
        prefs.edit().putString(EVENTS, events.toString()).apply();
        JSONObject first = events.optJSONObject(0);
        return first == null ? null : first.getJSONObject("payload");
    }

    @SuppressLint("ApplySharedPref") // Persist the acknowledgement before the worker completes.
    static synchronized void acknowledgeEvent(Context context, String generation, JSONObject event) throws JSONException {
        if (!isCurrent(context, generation)) {
            return;
        }
        SharedPreferences prefs = preferences(context);
        JSONArray events = freshEvents(prefs, System.currentTimeMillis());
        JSONObject first = events.optJSONObject(0);
        String sentId = event.getJSONObject("event_data").getString("event_id");
        if (first != null && sentId.equals(first.getJSONObject("payload").getJSONObject("event_data").getString("event_id"))) {
            events.remove(0);
        }
        prefs.edit().putString(EVENTS, events.toString()).commit();
    }

    private static JSONArray freshEvents(SharedPreferences prefs, long now) throws JSONException {
        JSONArray stored = new JSONArray(prefs.getString(EVENTS, "[]"));
        JSONArray fresh = new JSONArray();
        for (int index = 0; index < stored.length(); index++) {
            JSONObject entry = stored.getJSONObject(index);
            long age = now - entry.getLong("time");
            if (age >= 0 && age < EVENT_AGE_MS) {
                fresh.put(entry);
            }
        }
        return fresh;
    }

    static synchronized boolean isCurrent(Context context, String generation) {
        SharedPreferences prefs = preferences(context);
        return prefs.getBoolean(ENABLED, false) && generation.equals(prefs.getString(GENERATION, ""));
    }

    private static void enqueue(Context context, String work, int delaySeconds) {
        Constraints.Builder constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED);
        if (Build.VERSION.SDK_INT >= 28) {
            // A connected home Wi-Fi can reach HA even when its internet link is down.
            constraints.setRequiredNetworkRequest(new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build(), NetworkType.CONNECTED);
        }
        OneTimeWorkRequest.Builder request = new OneTimeWorkRequest.Builder(HaWorker.class)
            .setInputData(new Data.Builder().putString("work", work)
                .putString(GENERATION, preferences(context).getString(GENERATION, "")).build())
            .setConstraints(constraints.build())
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS);
        if (EVENT_WORK.equals(work) && Build.VERSION.SDK_INT >= 31) {
            request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST);
        }
        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniqueWork(work, ExistingWorkPolicy.REPLACE, request.build());
    }
}
