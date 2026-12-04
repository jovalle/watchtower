package io.github.jovalle.watchtower.remote.bootstrap;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.android.AdbMdns;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.conscrypt.Conscrypt;

final class LocalAdb {
    private static final String TAG = "WatchtowerBootstrap";
    private static final String LOOPBACK = "127.0.0.1";
    private static final String WIRELESS = "adb_wifi_enabled";
    private static final String BOOT_COMMAND = "shell:sh /data/local/tmp/watchtower-remote/boot";
    private static final String STARTED = "WATCHTOWER_REMOTE_STARTED";
    private static final String WRAPPING_KEY = "watchtower-bootstrap-adb";
    private static final byte[] KEY_CONTEXT = "watchtower bootstrap adb v1".getBytes(StandardCharsets.US_ASCII);
    private static final int NONCE_SIZE = 12;

    private LocalAdb() {}

    static void pair(Context context, int port, String code) throws Exception {
        Log.i(TAG, "Resolving the local Wireless Debugging pairing service");
        int advertised = localPort(context, AdbMdns.SERVICE_TYPE_TLS_PAIRING, port, 4_000);
        Manager manager = new Manager(loadIdentity(context, true));
        Log.i(TAG, "Pairing with the local Android ADB daemon");
        if (!manager.pair(LOOPBACK, advertised, code)) throw new IOException("Pairing rejected");
    }

    static void startCapture(Context context) throws Exception {
        // The TV retains normal Android pairing, network approval, and authorization expiry.
        if (!Bootstrap.enabled(context)) throw new IOException("Startup is disabled");
        Manager manager = new Manager(loadIdentity(context, false));
        if (Settings.Global.getInt(context.getContentResolver(), WIRELESS, 0) == 0
            && !Settings.Global.putInt(context.getContentResolver(), WIRELESS, 1)) {
            throw new IOException("Wireless Debugging is unavailable");
        }
        int port = localPort(context, AdbMdns.SERVICE_TYPE_TLS_CONNECT, 0, 7_000);
        try {
            Log.i(TAG, "Connecting to paired local ADB");
            if (!manager.connect(LOOPBACK, port)) throw new IOException("Local ADB connection unavailable");
            if (!Bootstrap.enabled(context)) throw new IOException("Startup is disabled");
            Log.i(TAG, "Starting the Sony remote helper over local ADB");
            try (AdbStream stream = manager.openStream(BOOT_COMMAND)) {
                InputStream response = stream.openInputStream();
                byte[] bytes = new byte[256];
                StringBuilder stdout = new StringBuilder();
                for (int count; (count = response.read(bytes)) > 0 && stdout.length() < 4096;) {
                    stdout.append(new String(bytes, 0, count, StandardCharsets.US_ASCII));
                    for (String line : stdout.toString().split("\\r?\\n")) {
                        if (STARTED.equals(line)) return;
                    }
                }
                throw new IOException("Remote helper did not confirm startup");
            }
        } finally {
            manager.disconnect();
        }
    }

    private static int localPort(Context context, String service, int expected, long timeout)
        throws IOException, InterruptedException {
        CountDownLatch result = new CountDownLatch(1);
        AtomicInteger found = new AtomicInteger();
        // AdbMdns filters to services on the device's own interface. All sockets still use loopback.
        AdbMdns discovery = new AdbMdns(context, service, (address, port) -> {
            if (address != null && port > 0 && port <= 65535 && (expected == 0 || expected == port)
                && found.compareAndSet(0, port)) {
                result.countDown();
            }
        });
        discovery.start();
        try {
            if (!result.await(timeout, TimeUnit.MILLISECONDS)) throw new IOException("Local ADB port unavailable");
            return found.get();
        } finally {
            discovery.stop();
        }
    }

    private static synchronized Identity loadIdentity(Context context, boolean create) throws Exception {
        SharedPreferences preferences = context.getSharedPreferences("adb", Context.MODE_PRIVATE);
        String sealed = preferences.getString("identity", null);
        String encodedCertificate = preferences.getString("certificate", null);
        if (sealed != null && encodedCertificate != null) {
            byte[] encrypted = Base64.decode(sealed, Base64.NO_WRAP);
            if (encrypted.length <= NONCE_SIZE + 16) throw new IOException("Invalid stored pairing key");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(false), new GCMParameterSpec(128, encrypted, 0, NONCE_SIZE));
            cipher.updateAAD(KEY_CONTEXT);
            byte[] clear = cipher.doFinal(encrypted, NONCE_SIZE, encrypted.length - NONCE_SIZE);
            try {
                PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(clear));
                Certificate certificate = CertificateFactory.getInstance("X.509").generateCertificate(
                    new ByteArrayInputStream(Base64.decode(encodedCertificate, Base64.NO_WRAP)));
                return new Identity(key, certificate);
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        }
        if (!create) throw new IOException("ADB pairing key unavailable");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair identity = generator.generateKeyPair();
        X500Name name = new X500Name("CN=Watchtower Remote Startup");
        long now = System.currentTimeMillis();
        Certificate certificate = new JcaX509CertificateConverter().getCertificate(
            new JcaX509v3CertificateBuilder(name, new BigInteger(128, new SecureRandom()).setBit(127),
                new Date(now - TimeUnit.DAYS.toMillis(1)), new Date(now + TimeUnit.DAYS.toMillis(3650)),
                name, identity.getPublic()).build(new JcaContentSignerBuilder("SHA256withRSA")
                    .build(identity.getPrivate())));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(true));
        cipher.updateAAD(KEY_CONTEXT);
        byte[] clear = identity.getPrivate().getEncoded();
        try {
            byte[] encrypted = cipher.doFinal(clear);
            byte[] nonce = cipher.getIV();
            if (nonce.length != NONCE_SIZE) throw new IOException("Unexpected encryption nonce");
            byte[] combined = Arrays.copyOf(nonce, nonce.length + encrypted.length);
            System.arraycopy(encrypted, 0, combined, nonce.length, encrypted.length);
            if (!preferences.edit().putString("identity", Base64.encodeToString(combined, Base64.NO_WRAP))
                .putString("certificate", Base64.encodeToString(certificate.getEncoded(), Base64.NO_WRAP)).commit()) {
                throw new IOException("Could not save the encrypted pairing identity");
            }
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
        return new Identity(identity.getPrivate(), certificate);
    }

    private static SecretKey wrappingKey(boolean create) throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        SecretKey key = (SecretKey) keys.getKey(WRAPPING_KEY, null);
        if (key != null) return key;
        if (!create) throw new IOException("Pairing key protection unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(WRAPPING_KEY,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }

    private record Identity(PrivateKey privateKey, Certificate certificate) {}

    private static final class Manager extends AbsAdbConnectionManager {
        private final Identity identity;

        Manager(Identity identity) {
            if (!Conscrypt.isAvailable()) throw new IllegalStateException("Bundled Conscrypt unavailable");
            this.identity = identity;
            setApi(Build.VERSION.SDK_INT);
            setTimeout(4, TimeUnit.SECONDS);
            setThrowOnUnauthorised(true);
        }

        @Override protected PrivateKey getPrivateKey() { return identity.privateKey(); }
        @Override protected Certificate getCertificate() { return identity.certificate(); }
        @Override protected String getDeviceName() { return "Watchtower-Remote-Startup"; }
    }
}
