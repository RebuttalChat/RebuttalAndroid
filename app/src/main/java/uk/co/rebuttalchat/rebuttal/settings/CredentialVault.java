package uk.co.rebuttalchat.rebuttal.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import uk.co.rebuttalchat.rebuttal.ProfileId;


public final class CredentialVault {
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "rebuttal_credential_vault_aes256";
    private static final String PREFS_NAME = "rebuttal_encrypted_vault_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    public record SavedCredentials(String email, String password) {}

    private final SharedPreferences prefs;

    public CredentialVault(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public synchronized void saveCredentials(ProfileId profileId, String email, String password) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("email", email);
            obj.put("password", password);
            putSecret("creds_" + profileId, obj.toString());
        } catch (Exception e) {
            throw new RuntimeException("Failed to encrypt profile credentials", e);
        }
    }

    public synchronized SavedCredentials getCredentials(ProfileId profileId) {
        String raw = getSecret("creds_" + profileId);
        if (raw == null) {
            return null;
        }
        try {
            JSONObject obj = new JSONObject(raw);
            return new SavedCredentials(obj.getString("email"), obj.getString("password"));
        } catch (Exception e) {
            return null;
        }
    }

    public synchronized void deleteCredentials(ProfileId profileId) {
        prefs.edit().remove("creds_" + profileId).apply();
    }

    public synchronized void putSecret(String key, String plaintext) {
        if (plaintext == null) {
            prefs.edit().remove(key).apply();
            return;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey());
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[1 + iv.length + ciphertext.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(ciphertext, 0, combined, 1 + iv.length, ciphertext.length);

            String encoded = Base64.encodeToString(combined, Base64.NO_WRAP);
            prefs.edit().putString(key, encoded).apply();
        } catch (Exception e) {
            throw new RuntimeException("Encryption failed for key: " + key, e);
        }
    }

    public synchronized String getSecret(String key) {
        String encoded = prefs.getString(key, null);
        if (encoded == null) {
            return null;
        }
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            int ivLen = combined[0] & 0xFF;
            byte[] iv = new byte[ivLen];
            byte[] ciphertext = new byte[combined.length - 1 - ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            System.arraycopy(combined, 1 + ivLen, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static SecretKey getOrCreateSecretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);
        KeyStore.Entry existing = ks.getEntry(KEY_ALIAS, null);
        if (existing instanceof KeyStore.SecretKeyEntry ske) {
            return ske.getSecretKey();
        }

        KeyGenerator keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        keyGen.init(spec);
        return keyGen.generateKey();
    }
}
