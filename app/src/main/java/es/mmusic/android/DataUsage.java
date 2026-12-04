package es.mmusic.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;

final class DataUsage {
    private static final String SAVER = "metered_savings";
    private static final String METERED_BIT_RATE = "metered_bit_rate";
    private final SharedPreferences preferences;
    private final ConnectivityManager network;

    enum MeteredQuality {
        LOW(96), STANDARD(128), HIGH(192);

        final int kbps;

        MeteredQuality(int kbps) { this.kbps = kbps; }
    }

    DataUsage(Context context) {
        preferences = context.getSharedPreferences("data_usage", Context.MODE_PRIVATE);
        network = context.getSystemService(ConnectivityManager.class);
    }

    boolean enabled() {
        return preferences.getBoolean(SAVER, false);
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
        return enabled() && network != null && network.isActiveNetworkMetered();
    }

    int streamBitRate() {
        return shouldSave() ? meteredQuality().kbps : 0;
    }

    void observeChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void stopObservingChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
