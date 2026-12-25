package com.electrosat.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

/** Watches the connection, USB drives and installed apps while the launcher is on screen. */
final class DeviceStatus {
    static final class State {
        boolean wifi;
        boolean ethernet;
        boolean online;
        boolean usb;
    }

    interface Listener { void onStatus(State state); }

    private final Context context;
    private final Listener listener;
    private final Runnable onApps;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable report = this::report;
    private boolean started;

    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { soon(); }
        @Override public void onLost(Network n) { soon(); }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { soon(); }
    };
    private final BroadcastReceiver media = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { soon(); }
    };
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { onApps.run(); }
    };

    DeviceStatus(Context context, Listener listener, Runnable onApps) {
        this.context = context;
        this.listener = listener;
        this.onApps = onApps;
    }

    void start() {
        if (started) return;
        started = true;
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        try { manager.registerDefaultNetworkCallback(network); } catch (RuntimeException ignored) { }
        IntentFilter drives = new IntentFilter();
        for (String action : new String[]{Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_BAD_REMOVAL}) drives.addAction(action);
        drives.addDataScheme("file");
        register(media, drives);
        IntentFilter apps = new IntentFilter();
        for (String action : new String[]{Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_CHANGED}) apps.addAction(action);
        apps.addDataScheme("package");
        register(packages, apps);
        report();
    }

    void stop() {
        if (!started) return;
        started = false;
        handler.removeCallbacks(report);
        try { context.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network); } catch (RuntimeException ignored) { }
        for (BroadcastReceiver receiver : new BroadcastReceiver[]{media, packages}) {
            try { context.unregisterReceiver(receiver); } catch (RuntimeException ignored) { }
        }
    }

    private void register(BroadcastReceiver receiver, IntentFilter filter) {
        try {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            else context.registerReceiver(receiver, filter);
        } catch (RuntimeException ignored) { }
    }

    /** Several signals often arrive together; one report is enough. */
    private void soon() {
        handler.removeCallbacks(report);
        handler.postDelayed(report, 250L);
    }

    private void report() {
        if (!started) return;
        State state = new State();
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities now = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        if (now != null) {
            state.online = now.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            state.wifi = now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            state.ethernet = now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        }
        try {
            for (StorageVolume volume : context.getSystemService(StorageManager.class).getStorageVolumes()) {
                if (volume.isRemovable() && Environment.MEDIA_MOUNTED.equals(volume.getState())) state.usb = true;
            }
        } catch (RuntimeException ignored) { }
        listener.onStatus(state);
    }
}
