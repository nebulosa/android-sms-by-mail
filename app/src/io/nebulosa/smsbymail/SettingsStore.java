package io.nebulosa.smsbymail;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Disk;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** The settings in one file, encrypted with a key that never leaves the Android Keystore. */
final class SettingsStore {
    static final class Unreadable extends Exception {
        private static final long serialVersionUID = 1;

        Unreadable(Exception cause) {
            super(cause);
        }
    }

    private static final String KEY = "settings";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV = 12;

    private final File file;
    private Config loaded;

    SettingsStore(File file) {
        this.file = file;
    }

    synchronized Config load() throws Unreadable {
        if (loaded == null) {
            try {
                loaded = Config.parse(file.exists() ? decrypt() : "");
            } catch (GeneralSecurityException | IOException | Config.BadConfig e) {
                throw new Unreadable(e);
            }
        }
        return loaded;
    }

    /** When they were last saved, 0 if never. */
    long savedAt() {
        return file.lastModified();
    }

    synchronized void save(Config config) throws GeneralSecurityException, IOException {
        Disk.write(file, close(config.toText(true).getBytes(StandardCharsets.UTF_8)));
        loaded = config;
    }

    private String decrypt() throws GeneralSecurityException, IOException {
        return new String(open(Files.readAllBytes(file.toPath())), StandardCharsets.UTF_8);
    }

    static byte[] close(byte[] plain) throws GeneralSecurityException, IOException {
        Cipher c = Cipher.getInstance(CIPHER);
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] sealed = c.doFinal(plain);
        byte[] all = Arrays.copyOf(c.getIV(), IV + sealed.length);
        System.arraycopy(sealed, 0, all, IV, sealed.length);
        return all;
    }

    static byte[] open(byte[] all) throws GeneralSecurityException, IOException {
        if (all.length < IV) {
            throw new IOException("settings file cut short");
        }
        Cipher c = Cipher.getInstance(CIPHER);
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, IV));
        return c.doFinal(all, IV, all.length - IV);
    }

    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey key = (SecretKey) ks.getKey(KEY, null);
        if (key != null) {
            return key;
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }
}
