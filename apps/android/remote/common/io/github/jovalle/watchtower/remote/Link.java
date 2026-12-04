package io.github.jovalle.watchtower.remote;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

public final class Link implements AutoCloseable {
    public static final int PORT = 35141;
    public static final int PING = 0;
    public static final int WATCHTOWER = 1;
    public static final int PLEX = 2;
    private static final String ALIAS = "watchtower-remote-tls";
    private static final int TIMEOUT_MS = 2500;

    private final SSLSocket socket;
    private final DataInputStream input;
    private final DataOutputStream output;

    @FunctionalInterface
    public interface Forwarder {
        boolean launch(int target) throws IOException;
    }

    private Link(SSLSocket socket) throws IOException {
        this.socket = socket;
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(socket.getOutputStream());
    }

    public static synchronized KeyStore identity() throws Exception {
        // app_process does not install the provider that Android installs for APK processes.
        if (java.security.Security.getProvider("AndroidKeyStore") == null) {
            Class<?> provider;
            try {
                provider = Class.forName("android.security.keystore2.AndroidKeyStoreProvider");
            } catch (ClassNotFoundException legacyAndroid) {
                provideLegacyApplicationContext();
                provider = Class.forName("android.security.keystore.AndroidKeyStoreProvider");
            }
            provider.getMethod("install").invoke(null);
        }

        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", "AndroidKeyStore");
            KeyGenParameterSpec parameters = new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                .build();
            generator.initialize(parameters);
            generator.generateKeyPair();
        }
        return store;
    }

    @SuppressWarnings("deprecation")
    private static void provideLegacyApplicationContext() throws Exception {
        // Android 11's keystore reads ActivityThread.currentApplication().
        Looper.prepareMainLooper();
        Class<?> threadType = Class.forName("android.app.ActivityThread");
        Object thread = threadType.getMethod("systemMain").invoke(null);
        Context system = (Context) threadType.getMethod("getSystemContext").invoke(thread);
        Application application = new Application();
        Method attach = Application.class.getDeclaredMethod("attach", Context.class);
        attach.setAccessible(true);
        attach.invoke(application, system.createPackageContext("com.android.shell", 0));
        Field initial = threadType.getDeclaredField("mInitialApplication");
        initial.setAccessible(true);
        initial.set(thread, application);
    }

    public static String certificate(KeyStore identity) throws GeneralSecurityException {
        return Base64.getEncoder().encodeToString(identity.getCertificate(ALIAS).getEncoded());
    }

    public static SSLContext context(KeyStore identity, Path peerPath) throws Exception {
        return context(identity, new String(Files.readAllBytes(peerPath), StandardCharsets.US_ASCII));
    }

    public static SSLContext context(KeyStore identity, String certificate) throws Exception {
        PrivateKey key = (PrivateKey) identity.getKey(ALIAS, null);
        X509Certificate own = (X509Certificate) identity.getCertificate(ALIAS);
        byte[] encoded = Base64.getDecoder().decode(certificate.trim());
        X509Certificate peer = (X509Certificate) CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(encoded));
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(new KeyManager[]{new DeviceKey(key, own)}, new TrustManager[]{new PeerPin(peer)}, null);
        return context;
    }

    public static Link connect(SSLContext context, String host) throws IOException {
        SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket();
        try {
            socket.connect(new InetSocketAddress(host, PORT), TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(TIMEOUT_MS);
            socket.startHandshake();
            return new Link(socket);
        } catch (IOException error) {
            socket.close();
            throw error;
        }
    }

    public static SSLServerSocket listen(SSLContext context) throws IOException {
        SSLServerSocket listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        try {
            listener.setReuseAddress(true);
            listener.setNeedClientAuth(true);
            listener.bind(new InetSocketAddress(PORT), 2);
            return listener;
        } catch (IOException error) {
            listener.close();
            throw error;
        }
    }

    public static Link accept(SSLServerSocket listener) throws IOException {
        SSLSocket socket = (SSLSocket) listener.accept();
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(TIMEOUT_MS * 2);
            socket.startHandshake();
            return new Link(socket);
        } catch (IOException error) {
            socket.close();
            throw error;
        }
    }

    public synchronized boolean request(int action) throws IOException {
        if (action < PING || action > PLEX) throw new IllegalArgumentException("Unknown remote action");
        output.writeByte(action);
        output.flush();
        int result = input.readUnsignedByte();
        if (result > 1) throw new IOException("Invalid remote response");
        return result == 1;
    }

    public void serve(Forwarder launch) throws IOException {
        int action;
        while ((action = input.read()) != -1) {
            if (action == PING) {
                output.writeByte(1);
            } else if (action == WATCHTOWER || action == PLEX) {
                output.writeByte(launch.launch(action) ? 1 : 0);
            } else {
                throw new IOException("Unknown remote action");
            }
            output.flush();
        }
    }

    @Override public void close() throws IOException {
        socket.close();
    }

    private static final class PeerPin implements X509TrustManager {
        private final X509Certificate peer;

        PeerPin(X509Certificate peer) { this.peer = peer; }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            verify(chain);
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            verify(chain);
        }

        private void verify(X509Certificate[] chain) throws CertificateException {
            if (chain == null || chain.length != 1 || !MessageDigest.isEqual(peer.getEncoded(), chain[0].getEncoded())) {
                throw new CertificateException("Unpaired Watchtower remote device");
            }
        }

        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[]{peer}; }
    }

    private static final class DeviceKey extends X509ExtendedKeyManager {
        private final PrivateKey key;
        private final X509Certificate own;

        DeviceKey(PrivateKey key, X509Certificate own) {
            this.key = key;
            this.own = own;
        }

        @Override public String[] getClientAliases(String type, Principal[] issuers) {
            return "EC".equals(type) ? new String[]{ALIAS} : null;
        }

        @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) {
            for (String type : types) if ("EC".equals(type)) return ALIAS;
            return null;
        }

        @Override public String[] getServerAliases(String type, Principal[] issuers) {
            return getClientAliases(type, issuers);
        }

        @Override public String chooseServerAlias(String type, Principal[] issuers, Socket socket) {
            return "EC".equals(type) ? ALIAS : null;
        }

        @Override public X509Certificate[] getCertificateChain(String alias) {
            return ALIAS.equals(alias) ? new X509Certificate[]{own} : null;
        }

        @Override public PrivateKey getPrivateKey(String alias) { return ALIAS.equals(alias) ? key : null; }
    }
}
