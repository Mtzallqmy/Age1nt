package dev.maagent.provider;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Each approved provider destination has an independently erasable key and authenticated binding. */
public final class CredentialStore {
    private final SharedPreferences preferences;
    private final String alias;
    private final byte[] binding;

    CredentialStore(Context context, ProviderApi provider, URI endpoint) throws GeneralSecurityException {
        preferences = context.getSharedPreferences("provider-credentials-v1", Context.MODE_PRIVATE);
        binding = (provider.name() + "\n" + endpoint.toASCIIString()).getBytes(StandardCharsets.UTF_8);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(binding);
        alias = "ma.provider." + Base64.encodeToString(digest, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static KeyStore keys() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }
    void save(String secret) throws GeneralSecurityException, IOException {
        KeyStore keys = keys();
        SecretKey key = (SecretKey)keys.getKey(alias, null);
        if (key == null) {
            KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key = generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(binding);
        byte[] plain = secret.getBytes(StandardCharsets.UTF_8);
        try {
            String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
            String data = Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP);
            if (!preferences.edit().putString(alias, iv + "." + data).commit()) throw new IOException();
        } finally { Arrays.fill(plain, (byte)0); }
    }
    String load() throws GeneralSecurityException, IOException {
        String value = preferences.getString(alias, null);
        if (value == null || value.length() > 2048) throw new IOException();
        String[] parts = value.split("\\.", -1);
        if (parts.length != 2) throw new IOException();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, keys().getKey(alias, null),
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        cipher.updateAAD(binding);
        byte[] plain = cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP));
        try { return new String(plain, StandardCharsets.UTF_8); }
        finally { Arrays.fill(plain, (byte)0); }
    }
    public static synchronized void eraseAll(Context context) throws GeneralSecurityException, IOException {
        KeyStore store = keys();
        for (String name : java.util.Collections.list(store.aliases())) {
            if (name.startsWith("ma.provider.")) store.deleteEntry(name);
        }
        if (!context.getSharedPreferences("provider-credentials-v1", Context.MODE_PRIVATE).edit().clear().commit())
            throw new IOException();
    }
    void erase() throws GeneralSecurityException, IOException {
        KeyStore keys = keys();
        if (keys.containsAlias(alias)) keys.deleteEntry(alias);
        if (!preferences.edit().remove(alias).commit()) throw new IOException();
    }
}
