// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.content.Context;
import android.net.Network;
import android.os.Build;

import com.best.deskclock.BuildConfig;
import com.best.deskclock.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLHandshakeException;

final class HaClient {
    private static final String SENSOR_ID = "next_alarm";

    static final class Failure extends IOException {
        final boolean retryable;
        private final int status;
        private final int message;

        Failure(boolean retryable, int message) {
            super("Home Assistant request failed");
            this.retryable = retryable;
            this.message = message;
            status = 0;
        }

        Failure(int status) {
            super("Home Assistant HTTP " + status);
            retryable = status == 408 || status == 429 || status >= 500;
            message = R.string.cloq_ha_http_error;
            this.status = status;
        }

        String display(Context context) {
            return status == 0 ? context.getString(message) : context.getString(message, status);
        }
    }

    private HaClient() {}

    static String serverUrl(String value, boolean allowHttp) {
        try {
            URI uri = URI.create(value.trim());
            if (uri.getHost() != null && uri.getUserInfo() == null && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && uri.getPort() <= 65535
                    && ("https".equalsIgnoreCase(uri.getScheme()) || (allowHttp && "http".equalsIgnoreCase(uri.getScheme())))) {
                return uri.normalize().toASCIIString().replaceFirst("/+$", "");
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid user input is shown beside the URL field.
        }
        return null;
    }

    static HaConnectionStore.Connection register(String url, String token, String deviceId)
            throws IOException, JSONException {
        JSONObject data = new JSONObject()
            .put("device_id", deviceId)
            .put("app_id", "orbin.cloq")
            .put("app_name", "Cloq")
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("device_name", "Cloq")
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("os_name", "Android")
            .put("os_version", Build.VERSION.RELEASE);
        JSONObject result = post(url + "/api/mobile_app/registrations", token, null, data);
        if (!(result.opt("webhook_id") instanceof String webhookId) || !webhookId.matches("[A-Za-z0-9_-]{1,256}")) {
            throw new Failure(false, R.string.cloq_ha_bad_registration);
        }
        return new HaConnectionStore.Connection(url, webhookId, "", "");
    }

    static void sendSnapshot(Context context, HaConnectionStore.Connection connection, JSONObject snapshot)
            throws IOException, JSONException {
        JSONObject sensor = new JSONObject()
            .put("type", "sensor")
            .put("unique_id", SENSOR_ID)
            .put("icon", "mdi:alarm")
            .put("state", snapshot.get("next_alarm"))
            .put("attributes", new JSONObject(snapshot.toString()));
        JSONObject result = webhook(context, connection, "update_sensor_states", new JSONArray().put(sensor));
        JSONObject status = result.optJSONObject(SENSOR_ID);
        if (status == null || status.optBoolean("is_disabled")) {
            throw new Failure(false, status == null ? R.string.cloq_ha_invalid_response : R.string.cloq_ha_sensor_disabled);
        }
        if (status.optBoolean("success")) {
            return;
        }
        JSONObject error = status.optJSONObject("error");
        if (error == null || !"not_registered".equals(error.optString("code"))) {
            throw new Failure(false, R.string.cloq_ha_invalid_response);
        }

        sensor.put("name", "Next alarm").put("device_class", "timestamp");
        if (!webhook(context, connection, "register_sensor", sensor).optBoolean("success")) {
            throw new Failure(false, R.string.cloq_ha_invalid_response);
        }
    }

    static void sendEvent(Context context, HaConnectionStore.Connection connection, JSONObject event)
            throws IOException, JSONException {
        JSONObject response = webhook(context, connection, "fire_event", event);
        if (response.has("error") || (response.has("success") && !response.optBoolean("success"))) {
            throw new Failure(false, R.string.cloq_ha_invalid_response);
        }
    }

    private static JSONObject webhook(Context context, HaConnectionStore.Connection connection, String type, Object data)
            throws IOException, JSONException {
        String path = "/api/webhook/" + connection.webhookId();
        JSONObject payload = new JSONObject().put("type", type).put("data", data);
        if (!connection.localUrl().isEmpty()) {
            Network wifi = HomeWifi.matchingNetwork(context, connection.homeSsid());
            if (wifi != null) {
                try {
                    return post(connection.localUrl() + path, null, wifi, payload);
                } catch (IOException e) {
                    // The configured HTTPS endpoint remains usable if local HA cannot be reached.
                }
            }
        }
        return post(connection.externalUrl() + path, null, null, payload);
    }

    private static JSONObject post(String endpoint, String token, Network network, JSONObject data) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(endpoint);
            connection = (HttpURLConnection) (network == null ? url.openConnection(Proxy.NO_PROXY)
                : network.openConnection(url, Proxy.NO_PROXY));
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(6_000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            if (token != null) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            final byte[] bytes = data.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (var out = connection.getOutputStream()) {
                out.write(bytes);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new Failure(status);
            }
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream response = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (response.size() + count > 65_536) {
                        throw new Failure(false, R.string.cloq_ha_invalid_response);
                    }
                    response.write(buffer, 0, count);
                }
                if (response.size() == 0) {
                    throw new Failure(false, R.string.cloq_ha_reconnect);
                }
                return new JSONObject(new String(response.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (SSLHandshakeException e) {
            throw new Failure(false, R.string.cloq_ha_tls_error);
        } catch (JSONException e) {
            throw new Failure(false, R.string.cloq_ha_invalid_response);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
