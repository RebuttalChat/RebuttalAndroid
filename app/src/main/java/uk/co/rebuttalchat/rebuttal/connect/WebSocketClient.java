package uk.co.rebuttalchat.rebuttal.connect;

import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.V0CtsLogin;
import uk.co.rebuttalchat.java.protocol.V0CtsLoginTwoFactor;
import uk.co.rebuttalchat.java.protocol.V0CtsSignup;
import uk.co.rebuttalchat.java.protocol.V0SharedDevice;
import uk.co.rebuttalchat.java.protocol.V0SharedDeviceType;
import uk.co.rebuttalchat.java.protocol.V0StcConnectPacket;
import uk.co.rebuttalchat.java.protocol.V0StcLoginChallenge;
import uk.co.rebuttalchat.java.protocol.V0StcPacket;
import uk.co.rebuttalchat.java.protocol.V0StcRefreshNow;
import uk.co.rebuttalchat.java.protocol.V1StcLogin;
import uk.co.rebuttalchat.java.protocol.V1StcPacket;

public final class WebSocketClient {
    private final AtomicReference<WebSocket> socketRef =
            new AtomicReference<>(null);
    private static final String TAG = "V0SessionClient";
    private final AtomicBoolean disconnectedNotified = new AtomicBoolean(false);


    private final Profile profile;
    private final ProfileStore store;
    private final WebSocketClientListener listener;
    private final OkHttpClient httpClient;

    private volatile boolean switchedToV1 = false;
    private Runnable lastAuthAttempt;

    public WebSocketClient(Profile profile, ProfileStore store, WebSocketClientListener listener) {
        this.profile = profile;
        this.store = store;
        this.listener = listener;
        this.httpClient = TlsClientFactory.forProfile(profile);
    }

    public void connect() {
        disconnectedNotified.set(false);
        try {
            switchedToV1 = false;
            ServerEndpoint ep = ServerEndpoint.parse(profile.authority);
            Request req = new Request.Builder()
                    .url(ep.wssIpcUrl())
                    .build();
            WebSocket newSocket = httpClient.newWebSocket(req, new WebSocketListener() {
                @Override
                public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
                    if (socketRef.get() == webSocket) {
                        listener.onSocketOpened();
                    }
                }

                @Override
                public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
                    if (socketRef.get() == webSocket) {
                        handleIncoming(text);
                    }
                }

                @Override
                public void onClosing(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                    notifyDisconnected(webSocket, code, reason);
                }

                @Override
                public void onClosed(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                    notifyDisconnected(webSocket, code, reason);
                }

                @Override
                public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, Response response) {
                    boolean matched = socketRef.compareAndSet(webSocket, null);
                    String extra = response != null ? " (HTTP " + response.code() + ")" : "";
                    String detail = t.getMessage() != null ? t.getMessage() : t.toString();
                    if (matched) {
                        listener.onServerError(t.getClass().getSimpleName() + ": " + detail + extra);
                    }
                }
            });
            WebSocket previous = socketRef.getAndSet(newSocket);
            if (previous != null) {
                previous.close(1000, "Replaced by new connection");
            }
        } catch (Exception e) {
            listener.onServerError(e.getClass().getSimpleName() + ": " + e.getMessage());
        }

    }

    public void submitLogin(@NonNull String email, @NonNull String password) {
        lastAuthAttempt = () -> {
            V0CtsLogin pkt = V0CtsLogin.builder(
                    password,
                    "v1",
                    email,
                    profile.connId,
                    deviceTuple()
            ).build();
            sendJson(pkt.toJson());
        };
        lastAuthAttempt.run();
    }

    public void submitSignup(String userName, String email, String password, String inviteCode) {
        final String effectiveInvite = (inviteCode == null || inviteCode.isEmpty()) ? "sign_up" : inviteCode;
        profile.userName = userName;
        store.save(profile);

        lastAuthAttempt = () -> {
            V0CtsSignup pkt = V0CtsSignup.builder(
                    userName,
                    password,
                    effectiveInvite,
                    email,
                    profile.connId,
                    deviceTuple()
            ).build();
            sendJson(pkt.toJson());
        };
        lastAuthAttempt.run();
    }

    public void submitTwoFactor(String code) {
        V0CtsLoginTwoFactor pkt = V0CtsLoginTwoFactor.builder(code).build();
        sendJson(pkt.toJson());
    }

    public void sendV1(JSONObject packetJson) {
        WebSocket current = socketRef.get();
        if (current != null && switchedToV1) {
            current.send(packetJson.toString());
        }
    }

    public void close() {
        WebSocket old = socketRef.getAndSet(null);
        if (old != null) {
            Log.w("RebuttalConn", "WebSocketClient.close() called!", new Exception("close() caller stacktrace"));
            old.close(1000, "Client closing");
        }
    }

    public void cancelNow() {
        WebSocket old = socketRef.getAndSet(null);
        if (old != null) {
            old.cancel();
        }
    }

    private void handleIncoming(String raw) {
        try {
            JSONObject obj = new JSONObject(raw);
            String type = obj.optString("type");

            if (!switchedToV1 || "connect".equals(type) || "login_challenge".equals(type) || "refresh_now".equals(type)) {
                V0StcPacket pkt = V0StcPacket.fromJson(obj);
                if (pkt instanceof V0StcConnectPacket conn) {
                    if (!conn.protocols().contains("v1")) {
                        listener.onServerError("Server does not offer protocol v1: " + conn.protocols());
                        return;
                    }
                    String safeIcon = validateIconUrl(conn.icon());
                    profile.serverName = conn.name();
                    profile.serverMotd = conn.message();
                    profile.serverIconUrl = safeIcon;
                    store.save(profile);
                    listener.onConnectedV0(
                            conn.name(),
                            conn.message(),
                            safeIcon != null ? safeIcon : "",
                            conn.protocols()
                    );
                } else if (pkt instanceof V0StcLoginChallenge challenge) {
                    switchedToV1 = false;
                    switch (challenge.reason()) {
                        case RETRY_NEW_CONN_ID -> {
                            profile.connId = ConnId.random();
                            store.save(profile);
                            if (lastAuthAttempt != null) {
                                lastAuthAttempt.run();
                            }
                        }
                        case TWO_FACTOR_REQUIRED -> {
                            profile.authState = Profile.AuthState.TWO_FACTOR_REQUIRED;
                            store.save(profile);
                            listener.onTwoFactorRequired(challenge.requireMessage());
                        }
                    }
                } else if (pkt instanceof V0StcRefreshNow) {
                    switchedToV1 = false;
                    profile.authState = Profile.AuthState.NOT_LOGGED_IN;
                    profile.startInSignUp = false;
                    profile.pendingInviteCode = null;
                    store.save(profile);
                    listener.onRefreshNow();
                }
                return;
            }

            V1StcPacket pkt = V1StcPacket.fromJson(obj);
            if (pkt instanceof V1StcLogin login) {
                if (login.success()) {
                    profile.userId = login.userId();
                    profile.connId = login.connId();
                    profile.authState = Profile.AuthState.AUTHENTICATED;
                    profile.pendingInviteCode = null;
                    profile.startInSignUp = false;
                    store.save(profile);
                    listener.onAuthenticatedV1(login);
                } else {
                    switchedToV1 = false;
                    listener.onServerError("Login failed (success=false)");
                }
            } else {
                listener.onV1Packet(pkt);
            }
        } catch (Exception e) {
            Log.e("RebuttalConn", "Protocol error on RX: " + raw, e);
            listener.onServerError("Protocol error: " + e.getMessage());
        }
    }

    @Nullable
    private String validateIconUrl(String rawIcon) {
        if (rawIcon == null || rawIcon.isEmpty()) {
            return null;
        }
        try {
            ServerEndpoint ep = ServerEndpoint.parse(profile.authority);
            String resolved = ep.resolveHttpsAsset(rawIcon);
            Uri iconUri = Uri.parse(resolved);
            Uri baseUri = Uri.parse(ep.httpsBaseUrl());
            String baseHost = baseUri.getHost();
            if (baseHost == null) {
                return null;
            }
            if (!"https".equalsIgnoreCase(iconUri.getScheme())) {
                return null;
            }
            if (!baseHost.equalsIgnoreCase(iconUri.getHost())) {
                return null;
            }
            if (baseUri.getPort() != iconUri.getPort()) {
                return null;
            }
            return resolved;
        } catch (Exception e) {
            return null;
        }
    }

    private void sendJson(JSONObject obj) {
        String raw = obj.toString();
        String t = obj.optString("type");
        WebSocket current = socketRef.get();
        if (current != null) {
            if ("login".equals(t) || "signup".equals(t) || "login_two_factor".equals(t)) {
                switchedToV1 = true;
            }
            if (!current.send(raw)) {
                listener.onServerError("Socket send queue closed");
            }
        } else {
            listener.onServerError("Socket is null");
        }
    }

    private static V0SharedDevice deviceTuple() {
        return V0SharedDevice.builder(
                "Android",
                "RebuttalAndroid",
                V0SharedDeviceType.MOBILE
        ).build();
    }
    private void notifyDisconnected(WebSocket ws, int code, String reason) {
        if (socketRef.compareAndSet(ws, null)) {
            listener.onDisconnected(code, reason);
        }
    }
    public void shutdown() {
        close();
        ExecutorService exec = httpClient.dispatcher().executorService();
        exec.execute(() -> {
            try {
                httpClient.connectionPool().evictAll();
            } catch (Exception ignored) {
            }
        });
        exec.shutdown();
    }
}
