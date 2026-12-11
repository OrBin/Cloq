// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.base.BaseSettingsScreenFragment;
import com.best.deskclock.settings.PermissionsManagementActivity;
import com.best.deskclock.uicomponents.CollapsingToolbarBaseActivity;
import com.best.deskclock.utils.PermissionUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONException;

import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;

public final class HaSettingsActivity extends CollapsingToolbarBaseActivity {
    @Override
    protected String getActivityTitle() {
        return getString(R.string.cloq_ha_title);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) {
            getSupportFragmentManager().beginTransaction().replace(R.id.content_frame, new HaSettingsFragment()).commit();
        }
    }

    public static final class HaSettingsFragment extends BaseSettingsScreenFragment {
        private SwitchPreferenceCompat enabled;
        private Preference connectionPreference;
        private Preference local;
        private Preference wifi;
        private Preference test;
        private Preference status;
        private Preference battery;
        private SharedPreferences delivery;
        private HaConnectionStore.Connection connection;
        private boolean busy;

        private final SharedPreferences.OnSharedPreferenceChangeListener statusListener = (prefs, key) -> refreshStatus();

        private final ActivityResultLauncher<String[]> permissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), results -> refresh());

        @Override
        protected String getFragmentTitle() {
            return getString(R.string.cloq_ha_title);
        }

        @Override
        protected boolean shouldShowSearchMenu() {
            return false;
        }

        @Override
        public void onCreate(Bundle state) {
            super.onCreate(state);
            addPreferencesFromResource(R.xml.cloq_ha_settings);
            delivery = HaSync.preferences(requireContext());
            enabled = findPreference("cloq_ha_enabled");
            connectionPreference = findPreference("cloq_ha_connection");
            local = findPreference("cloq_ha_local");
            wifi = findPreference("cloq_ha_wifi");
            test = findPreference("cloq_ha_test");
            status = findPreference("cloq_ha_status");
            battery = findPreference("cloq_ha_battery");
            Preference samsung = findPreference("cloq_ha_samsung");
            samsung.setVisible("samsung".equalsIgnoreCase(Build.MANUFACTURER));
            samsung.setOnPreferenceClickListener(p -> {
                openSamsungBatterySettings();
                return true;
            });
            enabled.setOnPreferenceChangeListener((p, value) -> {
                if (Boolean.TRUE.equals(value) && connection == null) {
                    showConnectionDialog();
                    return false;
                }
                Context app = requireContext().getApplicationContext();
                update(() -> HaSync.setEnabled(app, Boolean.TRUE.equals(value)));
                return false;
            });
            connectionPreference.setOnPreferenceClickListener(p -> {
                showConnectionDialog();
                return true;
            });
            local.setOnPreferenceClickListener(p -> {
                showLocalDialog();
                return true;
            });
            wifi.setOnPreferenceClickListener(p -> {
                requestWifiPermissions();
                return true;
            });
            test.setOnPreferenceClickListener(p -> {
                if (queueTest(requireContext().getApplicationContext())) {
                    Toast.makeText(requireContext(), R.string.cloq_ha_test_queued, Toast.LENGTH_SHORT).show();
                }
                return true;
            });
            battery.setOnPreferenceClickListener(p -> {
                startActivity(new Intent(requireContext(), PermissionsManagementActivity.class));
                return true;
            });
            refresh();
        }

        @Override
        public void onResume() {
            super.onResume();
            delivery.registerOnSharedPreferenceChangeListener(statusListener);
            loadConnection();
        }

        @Override
        public void onPause() {
            delivery.unregisterOnSharedPreferenceChangeListener(statusListener);
            super.onPause();
        }

        private void loadConnection() {
            Context app = requireContext().getApplicationContext();
            AppExecutors.getDiskIO().execute(() -> {
                HaConnectionStore.Connection stored = null;
                try {
                    stored = HaConnectionStore.read(app);
                } catch (IOException e) {
                    delivery.edit().putString(HaSync.LAST_ERROR, app.getString(R.string.cloq_ha_reconnect)).apply();
                }
                HaConnectionStore.Connection loaded = stored;
                AppExecutors.getMainThread().post(() -> {
                    if (isAdded() && !busy) {
                        connection = loaded;
                        refresh();
                    }
                });
            });
        }

        private void refresh() {
            if (!isAdded()) {
                return;
            }
            Context context = requireContext();
            boolean syncing = delivery.getBoolean(HaSync.ENABLED, false);
            enabled.setChecked(syncing);
            enabled.setEnabled(!busy);
            connectionPreference.setEnabled(!busy);
            connectionPreference.setSummary(busy ? getString(R.string.cloq_ha_working)
                : connection == null ? getString(R.string.cloq_ha_unconfigured) : connection.externalUrl());
            local.setEnabled(connection != null && !busy);
            boolean hasLocal = connection != null && !connection.localUrl().isEmpty();
            local.setSummary(hasLocal ? getString(R.string.cloq_ha_local_configured, connection.localUrl(), connection.homeSsid())
                : getString(R.string.cloq_ha_local_off));
            wifi.setVisible(hasLocal);
            boolean locationGranted = HomeWifi.hasLocationPermission(context);
            boolean networkGranted = HomeWifi.hasLocalNetworkPermission(context);
            wifi.setSummary(!locationGranted ? R.string.cloq_ha_wifi_needed
                : !networkGranted ? R.string.cloq_ha_lan_needed : R.string.cloq_ha_wifi_allowed);
            wifi.setEnabled(!locationGranted || !networkGranted);
            test.setEnabled(syncing && connection != null && !busy);
            refreshStatus();

            StringBuilder batteryStatus = new StringBuilder(getString(PermissionUtils.isIgnoringBatteryOptimizations(context)
                ? R.string.cloq_ha_battery_exempt : R.string.cloq_ha_battery_limited));
            if (Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager.class).isBackgroundRestricted()) {
                batteryStatus.append('\n').append(getString(R.string.cloq_ha_background_restricted));
            }
            if (Build.VERSION.SDK_INT >= 24 && context.getSystemService(ConnectivityManager.class).getRestrictBackgroundStatus()
                    == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) {
                batteryStatus.append('\n').append(getString(R.string.cloq_ha_data_saver));
            }
            if (Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager.class).canScheduleExactAlarms()) {
                batteryStatus.append('\n').append(getString(R.string.cloq_ha_exact_alarm));
            }
            battery.setSummary(batteryStatus);
        }

        private void refreshStatus() {
            if (!isAdded()) {
                return;
            }
            long last = delivery.getLong(HaSync.LAST_SUCCESS, 0);
            String time = last == 0 ? getString(R.string.cloq_ha_never) : DateFormat.getDateTimeInstance().format(new Date(last));
            String error = delivery.getString(HaSync.LAST_ERROR, null);
            boolean testPending = delivery.getLong(HaSync.TEST_REQUEST, 0) != delivery.getLong(HaSync.TEST_SENT, 0);
            String detail = error != null ? error : testPending ? getString(R.string.cloq_ha_test_pending) : null;
            status.setSummary(detail == null ? time : getString(R.string.cloq_ha_last_result, time, detail));
        }

        private void showConnectionDialog() {
            Context context = requireContext();
            Context app = context.getApplicationContext();
            LinearLayout fields = fields(context);
            EditText url = field(fields, R.string.cloq_ha_external_url,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            EditText token = field(fields, R.string.cloq_ha_token,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            token.setSaveEnabled(false);
            if (Build.VERSION.SDK_INT >= 26) {
                token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            }
            if (connection != null) {
                url.setText(connection.externalUrl());
            }
            var dialog = new MaterialAlertDialogBuilder(context).setTitle(R.string.cloq_ha_connect)
                .setMessage(R.string.cloq_ha_token_help).setView(fields)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cloq_ha_connect, null).show();
            dialog.setOnDismissListener(d -> token.getText().clear());
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String server = HaClient.serverUrl(url.getText().toString(), false);
                if (server == null) {
                    url.setError(getString(R.string.cloq_ha_bad_url));
                    return;
                }
                String accessToken = token.getText().toString().trim();
                if (accessToken.isEmpty()) {
                    token.setError(getString(R.string.cloq_ha_token_required));
                    return;
                }
                HaConnectionStore.Connection previous = connection;
                dialog.dismiss();
                update(() -> {
                    HaConnectionStore.Connection registered;
                    try {
                        registered = HaClient.register(server, accessToken, HaSync.deviceId(app));
                    } catch (HaClient.Failure failure) {
                        throw failure;
                    } catch (IOException e) {
                        throw new HaClient.Failure(true, R.string.cloq_ha_network_error);
                    }
                    if (previous != null && server.equals(previous.externalUrl())) {
                        registered = new HaConnectionStore.Connection(server, registered.webhookId(),
                            previous.localUrl(), previous.homeSsid());
                    }
                    HaConnectionStore.write(app, registered);
                    HaSync.setEnabled(app, true);
                });
            });
        }

        private void showLocalDialog() {
            Context context = requireContext();
            Context app = context.getApplicationContext();
            HaConnectionStore.Connection current = connection;
            LinearLayout fields = fields(context);
            EditText url = field(fields, R.string.cloq_ha_local_url,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            EditText ssid = field(fields, R.string.cloq_ha_ssid, InputType.TYPE_CLASS_TEXT);
            url.setText(current.localUrl());
            ssid.setText(current.homeSsid());
            var dialog = new MaterialAlertDialogBuilder(context).setTitle(R.string.cloq_ha_local)
                .setMessage(R.string.cloq_ha_local_help).setView(fields)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).show();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String text = url.getText().toString().trim();
                String network = ssid.getText().toString();
                String server = text.isEmpty() ? "" : HaClient.serverUrl(text, true);
                if (server == null || (server.isEmpty() && !network.isEmpty())) {
                    url.setError(getString(R.string.cloq_ha_bad_url));
                    return;
                }
                if (!server.isEmpty() && network.isEmpty()) {
                    ssid.setError(getString(R.string.cloq_ha_ssid_required));
                    return;
                }
                dialog.dismiss();
                update(() -> {
                    HaConnectionStore.Connection stored = HaConnectionStore.read(app);
                    if (stored == null || !current.webhookId().equals(stored.webhookId())) {
                        throw new IOException("Home Assistant connection changed");
                    }
                    HaConnectionStore.write(app, new HaConnectionStore.Connection(stored.externalUrl(), stored.webhookId(),
                        server, network));
                    queueTest(app);
                });
            });
        }

        private void requestWifiPermissions() {
            Context context = requireContext();
            boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
            var dialog = new MaterialAlertDialogBuilder(context).setTitle(R.string.cloq_ha_allow_wifi)
                .setNegativeButton(android.R.string.cancel, null);
            if (!fine) {
                dialog.setMessage(R.string.cloq_ha_wifi_disclosure)
                    .setPositiveButton(R.string.cloq_ha_continue, (d, w) -> permissions.launch(new String[] {
                        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION
                    }))
                    .setNeutralButton(R.string.cloq_ha_app_info, (d, w) -> openAppInfo());
            } else if (Build.VERSION.SDK_INT == 29 && !HomeWifi.hasLocationPermission(context)) {
                dialog.setMessage(R.string.cloq_ha_wifi_disclosure)
                    .setPositiveButton(R.string.cloq_ha_continue, (d, w) -> permissions.launch(new String[] {
                        Manifest.permission.ACCESS_BACKGROUND_LOCATION
                    }));
            } else if (!HomeWifi.hasLocationPermission(context)) {
                dialog.setMessage(getString(R.string.cloq_ha_wifi_disclosure) + "\n\n"
                    + getString(R.string.cloq_ha_wifi_background))
                    .setPositiveButton(R.string.cloq_ha_app_info, (d, w) -> openAppInfo());
            } else if (Build.VERSION.SDK_INT >= 37) {
                dialog.setMessage(R.string.cloq_ha_lan_needed)
                    .setPositiveButton(R.string.cloq_ha_continue, (d, w) -> permissions.launch(new String[] {
                        Manifest.permission.ACCESS_LOCAL_NETWORK
                    }))
                    .setNeutralButton(R.string.cloq_ha_app_info, (d, w) -> openAppInfo());
            }
            dialog.show();
        }

        private void openAppInfo() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", requireContext().getPackageName(), null)));
        }

        private void openSamsungBatterySettings() {
            try {
                startActivity(new Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                    .setPackage("com.samsung.android.lool").putExtra("activity_type", 2));
            } catch (ActivityNotFoundException | SecurityException e) {
                openAppInfo();
            }
        }

        private boolean queueTest(Context app) {
            try {
                HaSync.sendTest(app);
                return true;
            } catch (RuntimeException e) {
                delivery.edit().putString(HaSync.LAST_ERROR, app.getString(R.string.cloq_ha_storage_error)).apply();
                return false;
            }
        }

        private void update(SettingsOperation operation) {
            busy = true;
            refresh();
            Context app = requireContext().getApplicationContext();
            AppExecutors.getDiskIO().execute(() -> {
                String error = null;
                try {
                    operation.run();
                } catch (HaClient.Failure e) {
                    error = e.display(app);
                } catch (IOException | JSONException | RuntimeException e) {
                    error = app.getString(R.string.cloq_ha_storage_error);
                }
                if (error != null) {
                    delivery.edit().putString(HaSync.LAST_ERROR, error).apply();
                }
                AppExecutors.getMainThread().post(() -> {
                    busy = false;
                    if (isAdded()) {
                        loadConnection();
                    }
                });
            });
        }

        private static LinearLayout fields(Context context) {
            LinearLayout fields = new LinearLayout(context);
            fields.setOrientation(LinearLayout.VERTICAL);
            int inset = Math.round(24 * context.getResources().getDisplayMetrics().density);
            fields.setPadding(inset, 0, inset, 0);
            return fields;
        }

        private static EditText field(LinearLayout fields, int hint, int type) {
            EditText edit = new EditText(fields.getContext());
            edit.setHint(hint);
            edit.setSingleLine(true);
            edit.setInputType(type);
            fields.addView(edit);
            return edit;
        }

        private interface SettingsOperation {
            void run() throws IOException, JSONException;
        }
    }
}
