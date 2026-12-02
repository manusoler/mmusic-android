package es.mmusic.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;

final class DataUsage {
    private static final String SAVER = "metered_savings";
    private static final int METERED_BIT_RATE = 128;
    private final SharedPreferences preferences;
    private final ConnectivityManager network;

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

    boolean shouldSave() {
        return enabled() && network != null && network.isActiveNetworkMetered();
    }

    int streamBitRate() {
        return shouldSave() ? METERED_BIT_RATE : 0;
    }
}
