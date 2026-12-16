// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.best.deskclock.R;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.utils.DeviceUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class HaWorker extends Worker {
    // REPLACE can cancel a worker while its HTTP request is in flight. The replacement waits
    // for that request to finish, then reads the latest state instead of sending out of order.
    private static final Object STATE_DELIVERY = new Object();
    private static final Object EVENT_DELIVERY = new Object();

    public HaWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        String generation = getInputData().getString(HaSync.GENERATION);
        if (generation == null || !DeviceUtils.isUserUnlocked(context)) {
            return Result.success();
        }

        boolean eventWork = HaSync.EVENT_WORK.equals(getInputData().getString("work"));
        synchronized (eventWork ? EVENT_DELIVERY : STATE_DELIVERY) {
            if (isStopped() || !HaSync.isCurrent(context, generation)) {
                return Result.success();
            }
            HaConnectionStore.Connection connection;
            try {
                connection = HaConnectionStore.read(context);
            } catch (IOException e) {
                return fail(generation, context.getString(R.string.cloq_ha_reconnect), false);
            }
            if (connection == null) {
                return fail(generation, context.getString(R.string.cloq_ha_reconnect), false);
            }
            try {
                if (eventWork) {
                    sendEvents(context, connection, generation);
                } else {
                    sendLatest(context, connection, generation);
                }
                return Result.success();
            } catch (HaClient.Failure e) {
                return fail(generation, e.display(context), e.retryable);
            } catch (IOException e) {
                return fail(generation, context.getString(R.string.cloq_ha_network_error), true);
            } catch (JSONException | RuntimeException e) {
                return fail(generation, context.getString(R.string.cloq_ha_invalid_response), false);
            }
        }
    }

    @SuppressLint("ApplySharedPref") // Persist the sent state before WorkManager marks delivery as complete.
    private void sendLatest(Context context, HaConnectionStore.Connection connection, String generation)
            throws IOException, JSONException {
        SharedPreferences prefs = HaSync.preferences(context);
        long test = prefs.getLong(HaSync.TEST_REQUEST, 0);
        JSONObject snapshot = HaSnapshot.read(context.getContentResolver(), DataModel.getDataModel().getCalendar());
        String fingerprint = UUID.nameUUIDFromBytes(snapshot.toString().getBytes(StandardCharsets.UTF_8)).toString();
        boolean changed = !fingerprint.equals(prefs.getString(HaSync.LAST_SNAPSHOT, ""));
        if ((!changed && test == prefs.getLong(HaSync.TEST_SENT, 0)) || isStopped()
                || !HaSync.isCurrent(context, generation)) {
            return;
        }
        HaClient.sendSnapshot(context, connection, snapshot);
        synchronized (HaSync.class) {
            if (HaSync.isCurrent(context, generation)) {
                prefs.edit().putString(HaSync.LAST_SNAPSHOT, fingerprint).putLong(HaSync.TEST_SENT, test)
                    .putLong(HaSync.LAST_SUCCESS, System.currentTimeMillis()).remove(HaSync.LAST_ERROR).commit();
            }
        }
    }

    private void sendEvents(Context context, HaConnectionStore.Connection connection, String generation)
            throws IOException, JSONException {
        while (!isStopped() && HaSync.isCurrent(context, generation)) {
            JSONObject event = HaSync.nextEvent(context);
            if (event == null || isStopped() || !HaSync.isCurrent(context, generation)) {
                return;
            }
            HaClient.sendEvent(context, connection, event);
            HaSync.acknowledgeEvent(context, generation, event);
        }
    }

    private Result fail(String generation, String message, boolean retryable) {
        Context context = getApplicationContext();
        synchronized (HaSync.class) {
            if (!HaSync.isCurrent(context, generation)) {
                return Result.success();
            }
            HaSync.preferences(context).edit().putString(HaSync.LAST_ERROR, message).apply();
        }
        return retryable ? Result.retry() : Result.failure();
    }
}
