// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class HaConnectionStore {
    record Connection(String externalUrl, String webhookId, String localUrl, String homeSsid) {}

    private static final String ALIAS = "cloq-home-assistant";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final String CONNECTION_KEY = "connection";

    private HaConnectionStore() {}

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences("cloq_ha_credentials", Context.MODE_PRIVATE);
    }

    static synchronized Connection read(Context context) throws IOException {
        String encrypted = preferences(context).getString(CONNECTION_KEY, null);
        if (encrypted == null) {
            return null;
        }
        try {
            byte[] payload = Base64.decode(encrypted, Base64.NO_WRAP);
            if (payload.length <= IV_BYTES) {
                throw new GeneralSecurityException("Invalid credential length");
            }
            SecretKey key = key(false);
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, payload, 0, IV_BYTES));
            byte[] clear = cipher.doFinal(payload, IV_BYTES, payload.length - IV_BYTES);
            try {
                JSONObject json = new JSONObject(new String(clear, StandardCharsets.UTF_8));
                return new Connection(json.getString("external_url"), json.getString("webhook_id"),
                    json.optString("local_url"), json.optString("home_ssid"));
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        } catch (GeneralSecurityException | IllegalArgumentException | JSONException e) {
            throw new IOException("Home Assistant credentials are unavailable", e);
        }
    }

    static synchronized void write(Context context, Connection connection) throws IOException {
        try {
            JSONObject json = new JSONObject()
                .put("external_url", connection.externalUrl())
                .put("webhook_id", connection.webhookId())
                .put("local_url", connection.localUrl())
                .put("home_ssid", connection.homeSsid());
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            byte[] iv = cipher.getIV();
            if (iv.length != IV_BYTES) {
                throw new GeneralSecurityException("Unexpected IV length");
            }
            byte[] clear = json.toString().getBytes(StandardCharsets.UTF_8);
            byte[] encrypted;
            try {
                encrypted = cipher.doFinal(clear);
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
            byte[] payload = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
            System.arraycopy(encrypted, 0, payload, IV_BYTES, encrypted.length);
            if (!preferences(context).edit().putString(CONNECTION_KEY, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) {
                throw new IOException("Home Assistant credentials could not be saved");
            }
        } catch (GeneralSecurityException | JSONException e) {
            throw new IOException("Home Assistant credentials could not be saved", e);
        }
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(ALIAS, null) instanceof SecretKey existing) {
            return existing;
        }
        if (!create) {
            throw new GeneralSecurityException("Missing credential key");
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
        return generator.generateKey();
    }
}
