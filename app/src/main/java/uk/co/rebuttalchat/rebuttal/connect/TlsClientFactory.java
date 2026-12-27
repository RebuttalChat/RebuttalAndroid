package uk.co.rebuttalchat.rebuttal.connect;

import android.annotation.SuppressLint;

import java.io.IOException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

public final class TlsClientFactory {

    public sealed interface ProbeResult permits ProbeResult.TrustedCa, ProbeResult.UntrustedCert, ProbeResult.NetworkError {
        record TrustedCa() implements ProbeResult {}
        record UntrustedCert(String sha256Hex, String subject, String issuer, String validUntil) implements ProbeResult {}
        record NetworkError(String message) implements ProbeResult {}
    }

    private TlsClientFactory() {}

    /**
     * Connects to server to check for an SSL cert
     */
    public static ProbeResult probeRoot(ServerEndpoint endpoint) {
        X509TrustManager systemTm = getSystemTrustManager();
        AtomicReference<X509Certificate> rejectedLeaf = new AtomicReference<>();

        @SuppressLint("CustomX509TrustManager") X509TrustManager capturingTm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                systemTm.checkClientTrusted(chain, authType);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                try {
                    systemTm.checkServerTrusted(chain, authType);
                } catch (CertificateException e) {
                    if (chain != null && chain.length > 0) {
                        rejectedLeaf.set(chain[0]);
                    }
                    throw e;
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return systemTm.getAcceptedIssuers();
            }
        };

        OkHttpClient probeClient = buildClient(capturingTm, endpoint.authority());
        Request req = new Request.Builder()
                .url(endpoint.httpsBaseUrl() + "/")
                .head()
                .build();

        try (Response ignored = probeClient.newCall(req).execute()) {
            return new ProbeResult.TrustedCa();
        } catch (IOException e) {
            X509Certificate leaf = rejectedLeaf.get();
            if (leaf != null) {
                return new ProbeResult.UntrustedCert(
                        sha256Hex(leaf),
                        leaf.getSubjectX500Principal().getName(),
                        leaf.getIssuerX500Principal().getName(),
                        leaf.getNotAfter().toString()
                );
            }
            return new ProbeResult.NetworkError(e.getMessage() != null ? e.getMessage() : "Connection failed");
        }
    }

    /**
     * Builds an OkHttpClient for image loading, based on this server
     */
    public static OkHttpClient forProfileStore(ProfileStore store) {
        X509TrustManager systemTm = getSystemTrustManager();
        HostnameVerifier defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier();

        @SuppressLint("CustomX509TrustManager") X509TrustManager multiPinTm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                systemTm.checkClientTrusted(chain, authType);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                try {
                    systemTm.checkServerTrusted(chain, authType);
                } catch (CertificateException sysEx) {
                    if (chain == null || chain.length == 0) {
                        throw sysEx;
                    }
                    String actualPin = sha256Hex(chain[0]);
                    for (Profile p : store.listAll()) {
                        if (p.pinnedCertSha256 != null && p.pinnedCertSha256.equalsIgnoreCase(actualPin)) {
                            return;
                        }
                    }
                    throw sysEx;
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return systemTm.getAcceptedIssuers();
            }
        };

        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{multiPinTm}, new SecureRandom());

            return new OkHttpClient.Builder()
                    .protocols(List.of(Protocol.HTTP_1_1))
                    .sslSocketFactory(sslContext.getSocketFactory(), multiPinTm)
                    .hostnameVerifier((hostname, session) -> {
                        if (defaultVerifier.verify(hostname, session)) {
                            return true;
                        }
                        for (Profile p : store.listAll()) {
                            if (p.pinnedCertSha256 == null || p.pinnedCertSha256.isEmpty() || p.authority == null) {
                                continue;
                            }
                            String host = p.authority.contains(":")
                                    ? p.authority.substring(0, p.authority.indexOf(':'))
                                    : p.authority;
                            if (host.equalsIgnoreCase(hostname)) {
                                return true;
                            }
                        }
                        return false;
                    })
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .pingInterval(120, TimeUnit.MILLISECONDS)
                    .build();
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize Glide TLS client", e);
        }
    }


    /**
     * Builds an OkHttpClient for this profile. System CA for most, opt-in self-signed otherwise
     */
    public static OkHttpClient forProfile(Profile profile) {
        if (profile.pinnedCertSha256 == null || profile.pinnedCertSha256.isEmpty()) {
            return buildClient(getSystemTrustManager(), profile.authority);
        }

        final String expectedPin = profile.pinnedCertSha256;
        @SuppressLint("CustomX509TrustManager") X509TrustManager pinnedTm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("Client certificates not supported");
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new CertificateException("Empty server certificate chain");
                }
                String actualPin = sha256Hex(chain[0]);
                if (!expectedPin.equalsIgnoreCase(actualPin)) {
                    throw new CertificateException(
                            "Pinned self-signed certificate changed! Expected " + expectedPin + " but got " + actualPin);
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };

        return buildClient(pinnedTm, profile.authority);
    }

    private static OkHttpClient buildClient(X509TrustManager tm, String expectedAuthority) {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{tm}, new SecureRandom());

            String expectedHost = expectedAuthority.contains(":")
                    ? expectedAuthority.substring(0, expectedAuthority.indexOf(':'))
                    : expectedAuthority;

            return new OkHttpClient.Builder()
                    .protocols(List.of(Protocol.HTTP_1_1))
                    .sslSocketFactory(sslContext.getSocketFactory(), tm)
                    .hostnameVerifier((hostname, session) -> expectedHost.equalsIgnoreCase(hostname))
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(0, TimeUnit.MILLISECONDS)
                    .pingInterval(120, TimeUnit.SECONDS)
                    .build();

        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize TLS client", e);
        }
    }

    private static X509TrustManager getSystemTrustManager() {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            for (TrustManager tm : tmf.getTrustManagers()) {
                if (tm instanceof X509TrustManager x509) {
                    return x509;
                }
            }
            throw new IllegalStateException("No system X509TrustManager found");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static String sha256Hex(X509Certificate cert) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            StringBuilder sb = new StringBuilder(digest.length * 3);
            for (int i = 0; i < digest.length; i++) {
                if (i > 0) {
                    sb.append(':');
                }
                sb.append(String.format("%02X", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
