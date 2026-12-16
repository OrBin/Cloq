// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class HomeWifi {
    private HomeWifi() {}

    static boolean hasLocationPermission(Context context) {
        return granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
            && (Build.VERSION.SDK_INT < 29 || granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION));
    }

    static boolean hasLocalNetworkPermission(Context context) {
        return Build.VERSION.SDK_INT < 37 || granted(context, Manifest.permission.ACCESS_LOCAL_NETWORK);
    }

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Nullable
    @SuppressWarnings("deprecation")
    static Network matchingNetwork(Context context, String homeSsid) {
        if (homeSsid.isEmpty() || !hasLocationPermission(context) || !hasLocalNetworkPermission(context)) {
            return null;
        }
        LocationManager location = context.getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28 && !location.isLocationEnabled()) {
            return null;
        }
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                return networkWithSsid(manager, homeSsid);
            }
            // Older Android versions expose the connected Wi-Fi name through WifiManager.
            Network network = manager.getActiveNetwork();
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return null;
            }
            WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
            WifiInfo info = wifi.getConnectionInfo();
            return matches(info, homeSsid) && network.equals(manager.getActiveNetwork()) ? network : null;
        } catch (SecurityException e) {
            return null;
        }
    }

    @RequiresApi(31)
    private static Network networkWithSsid(ConnectivityManager manager, String homeSsid) {
        CountDownLatch connected = new CountDownLatch(1);
        AtomicReference<Network> match = new AtomicReference<>();
        NetworkRequest request = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
        var callback = new ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                if (capabilities.getTransportInfo() instanceof WifiInfo info && matches(info, homeSsid)) {
                    match.set(network);
                    connected.countDown();
                } else {
                    match.updateAndGet(current -> network.equals(current) ? null : current);
                }
            }

            @Override
            public void onLost(Network network) {
                match.updateAndGet(current -> network.equals(current) ? null : current);
            }
        };
        manager.registerNetworkCallback(request, callback);
        try {
            return connected.await(500, TimeUnit.MILLISECONDS) ? match.get() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            manager.unregisterNetworkCallback(callback);
        }
    }

    private static boolean matches(WifiInfo info, String expectedSsid) {
        String ssid = info == null ? null : info.getSSID();
        if (ssid == null || WifiManager.UNKNOWN_SSID.equals(ssid)) {
            return false;
        }
        if (ssid.length() >= 2 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
            ssid = ssid.substring(1, ssid.length() - 1);
        }
        return expectedSsid.equals(ssid);
    }
}
