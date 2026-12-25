/*
 * Portions Copyright (C) 2012 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreSpi.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.security.keystore;

import android.atl.ATLKeystore;
import android.atl.ATLLoadedApp;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import javax.crypto.SecretKey;

/**
 * The secret keys of one package. {@link ATLKeystore} stores each as the length of the algorithm's
 * name (4 bytes, big-endian), the name in UTF-8 and the key.
 *
 * @hide
 */
public class AndroidKeyStoreSpi extends KeyStoreSpi {
    public static final String NAME = "AndroidKeyStore";

    private static final int KM_ERROR_UNSUPPORTED_KEY_SIZE = -6;
    private static final int KM_ERROR_HARDWARE_TYPE_UNAVAILABLE = -68;

    private static final String[] HMAC_ALGORITHMS = {
        KeyProperties.KEY_ALGORITHM_HMAC_SHA1,
        KeyProperties.KEY_ALGORITHM_HMAC_SHA224,
        KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
        KeyProperties.KEY_ALGORITHM_HMAC_SHA384,
        KeyProperties.KEY_ALGORITHM_HMAC_SHA512,
    };
    /** Of the HMAC_ALGORITHMS, in their order. */
    private static final String[] HMAC_DIGESTS = {
        KeyProperties.DIGEST_SHA1,
        KeyProperties.DIGEST_SHA224,
        KeyProperties.DIGEST_SHA256,
        KeyProperties.DIGEST_SHA384,
        KeyProperties.DIGEST_SHA512,
    };

    private String mPackageName;

    static void store(String packageName, String alias, String algorithm, byte[] material)
            throws KeyStoreException {
        final byte[] name = algorithm.getBytes(StandardCharsets.UTF_8);
        ATLKeystore.put(packageName, alias, ByteBuffer.allocate(4 + name.length + material.length)
                .putInt(name.length).put(name).put(material).array());
    }

    /** Null when there is no such entry, or none that can be read. */
    private ATLKeystore.Entry entry(String alias) {
        if (alias == null) {
            throw new NullPointerException("alias == null");
        }
        try {
            return ATLKeystore.get(mPackageName, alias);
        } catch (KeyStoreException e) {
            Log.w(NAME, "can't read " + alias, e);
            return null;
        }
    }

    @Override
    public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException,
            UnrecoverableKeyException {
        if (alias == null) {
            throw new NullPointerException("alias == null");
        }
        try {
            final ATLKeystore.Entry entry = ATLKeystore.get(mPackageName, alias);
            if (entry == null) {
                return null;
            }
            final ByteBuffer blob = ByteBuffer.wrap(entry.blob);
            final int length = blob.getInt();
            if (length < 0 || length > blob.remaining()) {
                throw new BufferUnderflowException();
            }
            final byte[] name = new byte[length];
            blob.get(name);
            final byte[] material = new byte[blob.remaining()];
            blob.get(material);
            return new AndroidKeyStoreSecretKey(mPackageName, alias,
                    new String(name, StandardCharsets.UTF_8), material);
        } catch (KeyStoreException | BufferUnderflowException e) {
            throw (UnrecoverableKeyException) new UnrecoverableKeyException(
                    "Failed to obtain information about key").initCause(e);
        }
    }

    @Override
    public Certificate[] engineGetCertificateChain(String alias) {
        if (alias == null) {
            throw new NullPointerException("alias == null");
        }
        return null;
    }

    @Override
    public Certificate engineGetCertificate(String alias) {
        if (alias == null) {
            throw new NullPointerException("alias == null");
        }
        return null;
    }

    @Override
    public Date engineGetCreationDate(String alias) {
        final ATLKeystore.Entry entry = entry(alias);
        return entry != null && entry.createdMs != -1 ? new Date(entry.createdMs) : null;
    }

    /* Copyright (C) 2012 The Android Open Source Project */
    @Override
    public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain)
            throws KeyStoreException {
        if ((password != null) && (password.length > 0)) {
            throw new KeyStoreException("entries cannot be protected with passwords");
        }

        if (key instanceof PrivateKey) {
            throw noPrivateKeys();
        } else if (key instanceof SecretKey) {
            setSecretKeyEntry(alias, (SecretKey) key, null);
        } else {
            throw new KeyStoreException("Only PrivateKey and SecretKey are supported");
        }
    }

    private static KeyStoreException noPrivateKeys() {
        return new KeyStoreException("Failed to store private key: not supported");
    }

    private void setSecretKeyEntry(String entryAlias, SecretKey key,
            KeyStore.ProtectionParameter param) throws KeyStoreException {
        if ((param != null) && (!(param instanceof KeyProtection))) {
            throw new KeyStoreException(
                    "Unsupported protection parameter class: " + param.getClass().getName()
                    + ". Supported: " + KeyProtection.class.getName());
        }
        KeyProtection params = (KeyProtection) param;

        if (key instanceof AndroidKeyStoreSecretKey) {
            // KeyStore-backed secret key. It cannot be duplicated into another entry and cannot
            // overwrite its own entry.
            String keyEntryAlias = ((AndroidKeyStoreSecretKey) key).getAlias();
            if (!entryAlias.equals(keyEntryAlias)) {
                throw new KeyStoreException("Can only replace KeyStore-backed keys with same"
                        + " alias: " + entryAlias + " != " + keyEntryAlias);
            }
            // This is the entry where this key is already stored. No need to do anything.
            if (params != null) {
                throw new KeyStoreException("Modifying KeyStore-backed key using protection"
                        + " parameters not supported");
            }
            return;
        }

        if (params == null) {
            throw new KeyStoreException(
                    "Protection parameters must be specified when importing a symmetric key");
        }

        // Not a KeyStore-backed secret key -- import its key material into keystore.
        String keyExportFormat = key.getFormat();
        if (keyExportFormat == null) {
            throw new KeyStoreException(
                    "Only secret keys that export their key material are supported");
        } else if (!"RAW".equals(keyExportFormat)) {
            throw new KeyStoreException(
                    "Unsupported secret key material export format: " + keyExportFormat);
        }
        byte[] keyMaterial = key.getEncoded();
        if (keyMaterial == null) {
            throw new KeyStoreException("Key did not export its key material despite supporting"
                    + " RAW format export");
        }

        String algorithm;
        boolean validSize;
        if (KeyProperties.KEY_ALGORITHM_AES.equalsIgnoreCase(key.getAlgorithm())) {
            algorithm = KeyProperties.KEY_ALGORITHM_AES;
            validSize = keyMaterial.length == 16 || keyMaterial.length == 24
                    || keyMaterial.length == 32;
        } else {
            int hmac = 0;
            while (!HMAC_ALGORITHMS[hmac].equalsIgnoreCase(key.getAlgorithm())) {
                if (++hmac == HMAC_ALGORITHMS.length) {
                    throw new KeyStoreException(new IllegalArgumentException(
                            "Unsupported secret key algorithm: " + key.getAlgorithm()));
                }
            }
            algorithm = HMAC_ALGORITHMS[hmac];
            validSize = keyMaterial.length >= 8;
            // JCA HMAC key algorithm implies a digest (e.g., HmacSHA256 key algorithm
            // implies SHA-256 digest).
            if (params.isDigestsSpecified() && (params.getDigests().length != 1
                    || !HMAC_DIGESTS[hmac].equalsIgnoreCase(params.getDigests()[0]))) {
                throw new KeyStoreException("Unsupported digests specification: "
                        + Arrays.asList(params.getDigests()) + ". Only " + HMAC_DIGESTS[hmac]
                        + " supported for HMAC key algorithm " + key.getAlgorithm());
            }
        }

        if (((params.getPurposes() & KeyProperties.PURPOSE_ENCRYPT) != 0)
                && (params.isRandomizedEncryptionRequired())) {
            for (String blockMode : params.getBlockModes()) {
                if (KeyProperties.BLOCK_MODE_ECB.equalsIgnoreCase(blockMode)) {
                    throw new KeyStoreException(
                            "Randomized encryption (IND-CPA) required but may be violated by"
                            + " block mode: " + blockMode
                            + ". See KeyProtection documentation.");
                }
            }
        }
        if (params.getSignaturePaddings().length > 0) {
            throw new KeyStoreException("Signature paddings not supported for symmetric keys");
        }
        if (params.isStrongBoxBacked()) {
            throw importFailed(KM_ERROR_HARDWARE_TYPE_UNAVAILABLE);
        }
        if (!validSize) {
            throw importFailed(KM_ERROR_UNSUPPORTED_KEY_SIZE);
        }
        store(mPackageName, entryAlias, algorithm, keyMaterial);
    }

    private static KeyStoreException importFailed(int errorCode) {
        return new KeyStoreException("Failed to import secret key. Keystore error code: "
                + errorCode);
    }

    @Override
    public void engineSetKeyEntry(String alias, byte[] userKey, Certificate[] chain)
            throws KeyStoreException {
        throw new KeyStoreException("Operation not supported because key encoding is unknown");
    }

    @Override
    public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
        if (engineIsKeyEntry(alias)) {
            throw new KeyStoreException("Entry exists and is not a trusted certificate");
        }

        // We can't set something to null.
        if (cert == null) {
            throw new NullPointerException("cert == null");
        }
        throw new KeyStoreException("Couldn't insert certificate: not supported");
    }

    @Override
    public void engineDeleteEntry(String alias) throws KeyStoreException {
        if (alias == null) {
            throw new NullPointerException("alias == null");
        }
        try {
            ATLKeystore.delete(mPackageName, alias);
        } catch (KeyStoreException e) {
            throw new KeyStoreException("Failed to delete entry: " + alias, e);
        }
    }

    private String[] aliases() {
        try {
            return ATLKeystore.aliases(mPackageName);
        } catch (KeyStoreException e) {
            Log.w(NAME, "can't list the entries", e);
            return new String[0];
        }
    }

    @Override
    public Enumeration<String> engineAliases() {
        return Collections.enumeration(Arrays.asList(aliases()));
    }

    @Override
    public boolean engineContainsAlias(String alias) {
        return entry(alias) != null;
    }

    @Override
    public int engineSize() {
        return aliases().length;
    }

    @Override
    public boolean engineIsKeyEntry(String alias) {
        return entry(alias) != null;
    }

    @Override
    public boolean engineIsCertificateEntry(String alias) {
        return false;
    }

    @Override
    public String engineGetCertificateAlias(Certificate cert) {
        return null;
    }

    @Override
    public void engineStore(OutputStream stream, char[] password) throws IOException,
            NoSuchAlgorithmException, CertificateException {
        throw new UnsupportedOperationException("Can not serialize AndroidKeyStore to OutputStream");
    }

    @Override
    public void engineLoad(InputStream stream, char[] password) throws IOException,
            NoSuchAlgorithmException, CertificateException {
        if (stream != null) {
            throw new IllegalArgumentException("InputStream not supported");
        }

        if (password != null) {
            throw new IllegalArgumentException("password not supported");
        }
        mPackageName = ATLLoadedApp.ofCurrentThreadOrThrow().pkg.packageName;
    }

    @Override
    public void engineLoad(KeyStore.LoadStoreParameter param) throws IOException,
            NoSuchAlgorithmException, CertificateException {
        if (param != null) {
            throw new IllegalArgumentException(
                    "Unsupported param type: " + param.getClass());
        }
        mPackageName = ATLLoadedApp.ofCurrentThreadOrThrow().pkg.packageName;
    }

    @Override
    public void engineSetEntry(String alias, KeyStore.Entry entry,
            KeyStore.ProtectionParameter param) throws KeyStoreException {
        if (entry == null) {
            throw new KeyStoreException("entry == null");
        }

        if (entry instanceof KeyStore.TrustedCertificateEntry) {
            engineSetCertificateEntry(alias,
                    ((KeyStore.TrustedCertificateEntry) entry).getTrustedCertificate());
        } else if (entry instanceof KeyStore.PrivateKeyEntry) {
            throw noPrivateKeys();
        } else if (entry instanceof KeyStore.SecretKeyEntry) {
            setSecretKeyEntry(alias, ((KeyStore.SecretKeyEntry) entry).getSecretKey(), param);
        } else {
            throw new KeyStoreException(
                    "Entry must be a PrivateKeyEntry, SecretKeyEntry or TrustedCertificateEntry"
                    + "; was " + entry);
        }
    }
}
