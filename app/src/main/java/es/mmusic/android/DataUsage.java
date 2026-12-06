package es.mmusic.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;

import java.util.HashMap;
import java.util.Map;

final class DataUsage {
    private static final String SAVER = "metered_savings";
    private static final String METERED_BIT_RATE = "metered_bit_rate";
    private final SharedPreferences preferences;
    private final ConnectivityManager network;
    private final Context context;
    private final Map<SharedPreferences.OnSharedPreferenceChangeListener, BroadcastReceiver> systemWatchers = new HashMap<>();

    enum MeteredQuality {
        LOW(96), STANDARD(128), HIGH(192);

        final int kbps;

        MeteredQuality(int kbps) { this.kbps = kbps; }
    }

    DataUsage(Context context) {
        preferences = context.getSharedPreferences("data_usage", Context.MODE_PRIVATE);
        network = context.getSystemService(ConnectivityManager.class);
        this.context = context.getApplicationContext();
    }

    boolean enabled() {
        return preferences.getBoolean(SAVER, false);
    }

    /** Android's own Data Saver is on and MMusic is not exempt from it. */
    boolean systemSaver() {
        return network != null
                && network.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
    }

    /** Saving applies on metered networks: chosen in Ajustes, or asked for by Android's Data Saver. */
    boolean active() {
        return enabled() || systemSaver();
    }

    void setEnabled(boolean enabled) {
        preferences.edit().putBoolean(SAVER, enabled).apply();
    }

    MeteredQuality meteredQuality() {
        int saved = preferences.getInt(METERED_BIT_RATE, MeteredQuality.STANDARD.kbps);
        for (MeteredQuality quality : MeteredQuality.values()) {
            if (quality.kbps == saved) return quality;
        }
        return MeteredQuality.STANDARD;
    }

    void setMeteredQuality(MeteredQuality quality) {
        preferences.edit().putInt(METERED_BIT_RATE, quality.kbps).apply();
    }

    boolean shouldSave() {
        return active() && network != null && network.isActiveNetworkMetered();
    }

    int streamBitRate() {
        return shouldSave() ? meteredQuality().kbps : 0;
    }

    /** Calls {@code listener} when the setting in Ajustes or Android's Data Saver changes. */
    void observeChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
        if (systemWatchers.containsKey(listener)) return;
        BroadcastReceiver watcher = new BroadcastReceiver() {
            @Override public void onReceive(Context ignored, Intent intent) {
                listener.onSharedPreferenceChanged(preferences, null);
            }
        };
        // A protected system broadcast, delivered only to receivers registered at run time.
        context.registerReceiver(watcher, new IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED));
        systemWatchers.put(listener, watcher);
    }

    void stopObservingChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
        BroadcastReceiver watcher = systemWatchers.remove(listener);
        if (watcher != null) context.unregisterReceiver(watcher);
    }
}
