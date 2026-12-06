package es.mmusic.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import org.json.JSONObject;

final class ConnectionStore {
    private static final String KEY = "mmusic.credentials";
    private final SharedPreferences preferences;
    private String cachedRevision;
    private Navidrome cachedAccount;

    ConnectionStore(Context context) {
        preferences = context.getSharedPreferences("connection", Context.MODE_PRIVATE);
    }

    String revision() {
        return preferences.getString("server", null);
    }

    synchronized Navidrome load() throws Exception {
        String encoded = revision();
        if (encoded == null) return null;
        if (encoded.equals(cachedRevision)) return cachedAccount;
        byte[] iv = Base64.decode(preferences.getString("iv", ""), Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, iv));
        byte[] data = cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP));
        JSONObject account = new JSONObject(new String(data, StandardCharsets.UTF_8));
        Navidrome decoded = new Navidrome(account.getString("url"), account.getString("user"),
                account.getString("password"));
        cachedRevision = encoded;
        cachedAccount = decoded;
        return decoded;
    }

    void save(Navidrome api, String password) throws Exception {
        JSONObject account = new JSONObject()
                .put("url", api.server).put("user", api.user).put("password", password);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        byte[] data = cipher.doFinal(account.toString().getBytes(StandardCharsets.UTF_8));
        if (!preferences.edit().putString("server", Base64.encodeToString(data, Base64.NO_WRAP))
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)).commit()) {
            throw new java.io.IOException("No se pudo guardar la conexión.");
        }
    }

    /** Removes the saved server, user and password, and the Keystore key that encrypted them. */
    synchronized void forget() throws Exception {
        cachedRevision = null;
        cachedAccount = null;
        if (!preferences.edit().clear().commit()) throw new java.io.IOException("No se pudo borrar la conexión.");
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        store.deleteEntry(KEY);
    }

    private SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(KEY, null);
        if (existing != null) return existing;
        if (!create) throw new GeneralSecurityException("Key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
