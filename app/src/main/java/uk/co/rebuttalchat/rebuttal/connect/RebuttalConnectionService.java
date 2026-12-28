package uk.co.rebuttalchat.rebuttal.connect;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;


import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1CtsGetMessages;
import uk.co.rebuttalchat.java.protocol.V1CtsListUploads;
import uk.co.rebuttalchat.java.protocol.V1CtsPacket;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.java.protocol.V1StcCloseCustomWindow;
import uk.co.rebuttalchat.java.protocol.V1StcInvite;
import uk.co.rebuttalchat.java.protocol.V1StcLogin;
import uk.co.rebuttalchat.java.protocol.V1StcMessageReacts;
import uk.co.rebuttalchat.java.protocol.V1StcMessageReceipt;
import uk.co.rebuttalchat.java.protocol.V1StcPacket;
import uk.co.rebuttalchat.java.protocol.V1StcPresentCustomWindow;
import uk.co.rebuttalchat.java.protocol.V1StcPrivateRoomOverview;
import uk.co.rebuttalchat.java.protocol.V1StcPrivateRoomReceipt;
import uk.co.rebuttalchat.java.protocol.V1StcSeen;
import uk.co.rebuttalchat.java.protocol.V1StcSendMessage;
import uk.co.rebuttalchat.java.protocol.V1StcTwoFactorSetupChallenge;
import uk.co.rebuttalchat.java.protocol.V1StcTwoFactorStatus;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateDevices;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateGroups;
import uk.co.rebuttalchat.java.protocol.V1StcUpdatePerms;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateRooms;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateServer;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateText;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateUploads;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateUsers;
import uk.co.rebuttalchat.java.protocol.V1StcWarning;
import uk.co.rebuttalchat.java.protocol.V1StcWelcome;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.UnreadEntry;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.CredentialVault;
import uk.co.rebuttalchat.rebuttal.ui.AppViewportState;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;


public final class RebuttalConnectionService extends Service {
    public static final String ACTION_VOICE_TOGGLE_MIC = "uk.co.rebuttalchat.ACTION_VOICE_TOGGLE_MIC";
    public static final String ACTION_VOICE_TOGGLE_CAM = "uk.co.rebuttalchat.ACTION_VOICE_TOGGLE_CAM";
    public static final String ACTION_VOICE_LEAVE = "uk.co.rebuttalchat.ACTION_VOICE_LEAVE";

    private static final long WATERMARK_FIRST_EVER_SYNC = -1;
    private static final long WATERMARK_NEWLY_ADDED_ROOM = -2;
    private static volatile RebuttalConnectionService instance;
    private final Map<ProfileId, ManagedConnection> connections = new ConcurrentHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ProfileStore profileStore;
    private CredentialVault credentialVault;
    private ProfileCache roomCache;
    private PendingActionOutbox pendingOutbox;
    private SessionRepository repo;

    private long activeNetworkHandle = -1L;

    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;


    public static void start(Context context) {
        Context appCtx = context.getApplicationContext();
        Intent intent = new Intent(appCtx, RebuttalConnectionService.class);
        ContextCompat.startForegroundService(appCtx, intent);
    }

    @Nullable
    public static RebuttalConnectionService getInstance() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        repo = SessionRepository.getInstance(this);
        profileStore = repo.getProfileStore();
        credentialVault = repo.getCredentialVault();
        roomCache = repo.getRoomCache();
        pendingOutbox = repo.getOutbox();

        startForegroundCompat();
        registerNetworkCallback();
        syncAllProfiles();
    }
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundCompat();
        syncAllProfiles();
        if (intent != null && intent.getAction() != null) {
            VoiceSessionManager vm = VoiceSessionManager.getInstance(this);
            switch (intent.getAction()) {
                case ACTION_VOICE_TOGGLE_MIC -> {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED) {
                        vm.toggleMic();
                    }
                }
                case ACTION_VOICE_TOGGLE_CAM -> {
                    if (vm.isLocalWebcamEnabled()
                            || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                        vm.toggleWebcam();
                    }
                }
                case ACTION_VOICE_LEAVE -> {
                    ProfileId activePid = vm.getActiveProfileId();
                    if (activePid != null) {
                        repo.dispatch(new SessionAction.LeaveRoom(activePid));
                    }
                } }
        }
        return START_STICKY;
    }


    @Override
    public void onDestroy() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
            networkCallback = null;
        }
        handler.removeCallbacksAndMessages(null);
        for (ManagedConnection mc : connections.values()) {
            mc.autoReconnect = false;
            if (mc.client != null) {
                mc.client.shutdown();
            }
        }
        connections.clear();
        instance = null;
        super.onDestroy();
    }

    private void registerNetworkCallback() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                handler.post(() -> {
                    long handle = network.getNetworkHandle();
                    boolean networkSwitched = (activeNetworkHandle != -1L && activeNetworkHandle != handle);
                    activeNetworkHandle = handle;

                    NetworkCapabilities caps = connectivityManager != null
                            ? connectivityManager.getNetworkCapabilities(network)
                            : null;
                    if (!hasUsableUplink(caps)) {
                        return;
                    }

                    for (ManagedConnection mc : connections.values()) {
                        if (!mc.autoReconnect) {
                            continue;
                        }
                        if (networkSwitched && mc.session.phase != ConnectionPhase.DISCONNECTED) {
                            if (mc.client != null) {
                                mc.client.cancelNow();
                                mc.client.shutdown();
                                mc.client = null;
                            }
                            mc.reconnectAttempt = 0;
                            connectProfile(mc);
                        } else if (mc.session.phase == ConnectionPhase.DISCONNECTED) {
                            mc.reconnectAttempt = 0;
                            connectProfile(mc);
                        }
                    }
                });
            }

            @Override
            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities caps) {
                handler.post(() -> {
                    if (!hasUsableUplink(caps)) {
                        disconnectAllForLostNetwork();
                    } else {
                        for (ManagedConnection mc : connections.values()) {
                            if (mc.autoReconnect && mc.session.phase == ConnectionPhase.DISCONNECTED) {
                                mc.reconnectAttempt = 0;
                                connectProfile(mc);
                            }
                        }
                    }
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
                handler.post(() -> {
                    long lostHandle = network.getNetworkHandle();
                    if (lostHandle == activeNetworkHandle) {
                        activeNetworkHandle = -1L;
                    }
                    Network active = connectivityManager != null ? connectivityManager.getActiveNetwork() : null;
                    boolean isSameDyingNetwork = (active != null && active.getNetworkHandle() == lostHandle);
                    NetworkCapabilities caps = (active != null && !isSameDyingNetwork)
                            ? connectivityManager.getNetworkCapabilities(active)
                            : null;
                    if (!hasUsableUplink(caps)) {
                        disconnectAllForLostNetwork();
                    }
                });
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception e) {
            Log.e("Rebuttal Conn", "Failed to register network callback", e);
        }
    }

    private static boolean hasUsableUplink(@Nullable NetworkCapabilities caps) {
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return false;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        }
        return true;
    }

    private void disconnectAllForLostNetwork() {
        for (ManagedConnection mc : connections.values()) {
            if (mc.pendingReconnect != null) {
                handler.removeCallbacks(mc.pendingReconnect);
                mc.pendingReconnect = null;
            }
            if (mc.session.phase != ConnectionPhase.DISCONNECTED) {
                if (mc.client != null) {
                    mc.client.cancelNow();
                    mc.client.shutdown();
                    mc.client = null;
                }
                VoiceSessionManager.getInstance(this).onProfileDisconnected(mc.profile);
                repo.markProfileDisconnected(mc.profile.profileId, "No network");
                refreshServiceNotification();
            }
        }
    }


    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startForegroundCompat() {
        updateForegroundTypes(false, false);
    }

    public void updateVoiceForegroundState(boolean inVoiceCall, boolean withCamera) {
        updateForegroundTypes(inVoiceCall, withCamera);
    }

    private void updateForegroundTypes(boolean inVoiceCall, boolean withCamera) {
        int total = connections.size();
        int connected = 0;
        for (ManagedConnection mc : connections.values()) {
            if (mc.session.phase == ConnectionPhase.CONNECTED_V1) {
                connected++;
            }
        }

        Notification notif = NotificationHelper.buildServiceNotification(this, connected, total);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING;
            if (inVoiceCall
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            if (inVoiceCall && withCamera
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED) {
                types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            }
            try {
                startForeground(NotificationHelper.SERVICE_NOTIF_ID, notif, types);
            } catch (SecurityException ignored) {
                try {
                    startForeground(
                            NotificationHelper.SERVICE_NOTIF_ID,
                            notif,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                    );
                } catch (Exception ignored2) {}
            }
        } else {
            startForeground(NotificationHelper.SERVICE_NOTIF_ID, notif);
        }
    }

    private void refreshServiceNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        int total = connections.size();
        int connected = 0;
        for (ManagedConnection mc : connections.values()) {
            if (mc.session.phase == ConnectionPhase.CONNECTED_V1) {
                connected++;
            }
        }

        nm.notify(
                NotificationHelper.SERVICE_NOTIF_ID,
                NotificationHelper.buildServiceNotification(this, connected, total)
        );
    }

    public synchronized void syncAllProfiles() {
        List<Profile> all = profileStore.listAll();
        Set<ProfileId> validIds = new HashSet<>();
        for (Profile p : all) {
            validIds.add(p.profileId);
            ManagedConnection mc = connections.computeIfAbsent(
                    p.profileId,
                    k -> new ManagedConnection(repo.getOrCreateSession(p))
            );
            if (mc.session.phase == ConnectionPhase.DISCONNECTED && mc.autoReconnect) {
                connectProfile(mc);
            }
        }
        for (ProfileId existingId : new HashSet<>(connections.keySet())) {
            if (!validIds.contains(existingId)) {
                ManagedConnection removed = connections.remove(existingId);
                if (removed != null) {
                    removed.autoReconnect = false;
                    if (removed.client != null) {
                        removed.client.shutdown();
                    }
                }
            }
        }
        refreshServiceNotification();
    }

    public ManagedConnection getConnection(@NonNull ProfileId profileId) {
        return connections.get(profileId);
    }

    public synchronized void connectProfile(@NonNull Profile profile) {
        ManagedConnection mc = connections.computeIfAbsent(
                profile.profileId,
                k -> new ManagedConnection(repo.getOrCreateSession(profile))
        );
        mc.autoReconnect = true;
        if (mc.session.phase == ConnectionPhase.DISCONNECTED) {
            connectProfile(mc);
        }
    }

    private synchronized void connectProfile(@NonNull ManagedConnection mc) {
        if (mc.client != null) {
            mc.client.shutdown();
            mc.client = null;
        }
        roomCache.hydrateSessionState(mc.profile, mc.session.state);
        mc.session.initialRoomsSynced = false;
        mc.session.catchupWatermarkByRoom.clear();
        mc.session.catchupBufferByRoom.clear();
        updatePhase(mc, ConnectionPhase.CONNECTING_SOCKET, "Connecting...");
        final WebSocketClient[] holder = new WebSocketClient[1];
        WebSocketClient client = new WebSocketClient(mc.profile, profileStore, new WebSocketClientListener() {
            @Override
            public void onSocketOpened() {
                if (mc.client != holder[0]) {
                    return;
                }
                updatePhase(mc, ConnectionPhase.CONNECTING_SOCKET, "Connecting...");
            }

            @Override
            public void onConnectedV0(@NonNull String serverName, @NonNull String motd, @NonNull String iconUrl, @NonNull List<String> protocols) {
                if (mc.client != holder[0]) {
                    return;
                }
                if (!serverName.isEmpty()) {
                    mc.profile.serverName = serverName;
                }
                if (!motd.isEmpty()) {
                    mc.profile.serverMotd = motd;
                }
                mc.profile.serverIconUrl = iconUrl;
                roomCache.setServerIconUrl(mc.profile.profileId, iconUrl);
                profileStore.save(mc.profile);

                CredentialVault.SavedCredentials saved = credentialVault.getCredentials(mc.profile.profileId);
                if (saved != null) {
                    updatePhase(mc, ConnectionPhase.AUTHENTICATING, "Login as " + saved.email() + "...");
                    mc.client.submitLogin(saved.email(), saved.password());
                } else {
                    updatePhase(mc, ConnectionPhase.AWAITING_CREDENTIALS, "Connected");
                }
            }


            @Override
            public void onTwoFactorRequired(@NonNull String message) {
                if (mc.client != holder[0]) {
                    return;
                }
                updatePhase(mc, ConnectionPhase.TWO_FACTOR_REQUIRED, message);
            }

            @Override
            public void onAuthenticatedV1(@NonNull V1StcLogin loginPacket) {
                if (mc.client != holder[0]) {
                    return;
                }
                mc.reconnectAttempt = 0;
                if (mc.pendingEmail != null && mc.pendingPassword != null) {
                    credentialVault.saveCredentials(mc.profile.profileId, mc.pendingEmail, mc.pendingPassword);
                    mc.pendingEmail = null;
                    mc.pendingPassword = null;
                }
                if (mc.profile.authState != Profile.AuthState.AUTHENTICATED) {
                    mc.profile.authState = Profile.AuthState.AUTHENTICATED;
                    mc.profile.userId = loginPacket.userId();
                    profileStore.save(mc.profile);
                }
                mc.session.state.myUserId = loginPacket.userId();
                mc.session.state.myConnId = loginPacket.connId();
                mc.session.state.myPeerId = loginPacket.peerId();
                updatePhase(mc, ConnectionPhase.CONNECTED_V1, "Connected");
                Log.d("UPLOADS_DEBUG", "onAuthenticatedV1: requesting V1CtsListUploads(null) for myUserId=" + mc.session.state.myUserId);
                sendV1(mc.profile.profileId, new V1CtsListUploads(null));
                flushPendingOutbox(mc);
                repo.dispatchStateUpdated(mc.profile, mc.session.state);
            }

            @Override
            public void onV1Packet(@NonNull V1StcPacket packet) {
                if (mc.client != holder[0]) {
                    return;
                }
                applyV1State(mc, packet);
                VoiceSessionManager.getInstance(RebuttalConnectionService.this)
                        .onPacketFromProfile(mc.profile, packet);
                emitDomainEventForPacket(mc.profile, packet);
            }


            @Override
            public void onServerError(@NonNull String message) {
                if (mc.client != holder[0]) {
                    return;
                }
                boolean failedDuringAuth = (mc.session.phase == ConnectionPhase.AUTHENTICATING
                        || mc.session.phase == ConnectionPhase.TWO_FACTOR_REQUIRED);
                if (failedDuringAuth) {
                    revokeSession(mc);
                }
                VoiceSessionManager.getInstance(RebuttalConnectionService.this).onProfileDisconnected(mc.profile);
                repo.markProfileDisconnected(mc.profile.profileId, "Error");
                refreshServiceNotification();
                repo.dispatchConnectionError(mc.profile, message, null, null);
                if (mc.autoReconnect) {
                    scheduleReconnect(mc);
                }
            }


            @Override
            public void onRefreshNow() {
                if (mc.client != holder[0]) {
                    return;
                }
                credentialVault.deleteCredentials(mc.profile.profileId);
                mc.pendingPassword = null;
                updatePhase(mc, ConnectionPhase.AWAITING_CREDENTIALS, "Please log in");
            }

            @Override
            public void onDisconnected(int code, @NonNull String reason) {
                if (mc.client != holder[0]) {
                    return;
                }
                boolean authRejected = (code == 3002 || code == 3004
                        || mc.session.phase == ConnectionPhase.AUTHENTICATING
                        || mc.session.phase == ConnectionPhase.TWO_FACTOR_REQUIRED);
                if (authRejected) {
                    revokeSession(mc);
                }
                VoiceSessionManager.getInstance(RebuttalConnectionService.this).onProfileDisconnected(mc.profile);
                repo.markProfileDisconnected(mc.profile.profileId, "Disconnected (" + code + ")");
                refreshServiceNotification();
                repo.dispatchConnectionError(mc.profile, null, code, reason);
                if (mc.autoReconnect) {
                    scheduleReconnect(mc);
                }
            }

        });
        holder[0] = client;
        mc.client = client;
        client.connect();

    }

    private void scheduleReconnect(@NonNull ManagedConnection mc) {
        if (mc.pendingReconnect != null) {
            handler.removeCallbacks(mc.pendingReconnect);
        }
        long delayMs = Math.min(60_000L, 3_000L * (1L << Math.min(mc.reconnectAttempt++, 4)));
        mc.pendingReconnect = () -> {
            mc.pendingReconnect = null;
            if (mc.autoReconnect && mc.session.phase == ConnectionPhase.DISCONNECTED) {
                connectProfile(mc);
            }
        };

        handler.postDelayed(mc.pendingReconnect, delayMs);
    }

    public void submitLogin(@NonNull ProfileId profileId, @NonNull String email, @NonNull String password) {
        ManagedConnection mc = connections.get(profileId);
        if (mc == null || mc.client == null) {
            return;
        }
        mc.pendingEmail = email;
        mc.pendingPassword = password;
        updatePhase(mc, ConnectionPhase.AUTHENTICATING, "Logging in...");
        mc.client.submitLogin(email, password);
    }

    public void submitSignup(@NonNull ProfileId profileId, @NonNull String userName, @NonNull String email, @NonNull String password, @Nullable String inviteCode) {
        ManagedConnection mc = connections.get(profileId);
        if (mc == null || mc.client == null) {
            return;
        }
        mc.pendingEmail = email;
        mc.pendingPassword = password;
        updatePhase(mc, ConnectionPhase.AUTHENTICATING, "Creating account...");
        mc.client.submitSignup(userName, email, password, inviteCode);
    }

    public void submitTwoFactor(@NonNull ProfileId profileId, @NonNull String code) {
        ManagedConnection mc = connections.get(profileId);
        if (mc == null || mc.client == null) {
            return;
        }
        updatePhase(mc, ConnectionPhase.AUTHENTICATING, "Verifying 2FA code...");
        mc.client.submitTwoFactor(code);
    }

    public void sendV1(@NonNull ProfileId profileId, @NonNull V1CtsPacket packet) {
        ManagedConnection mc = connections.get(profileId);
        if (mc != null && mc.client != null && mc.session.phase == ConnectionPhase.CONNECTED_V1) {
            mc.client.sendV1(packet.toJson());
        }
    }

    private void flushPendingOutbox(@NonNull ManagedConnection mc) {
        if (mc.client == null) {
            return;
        }
        repo.drivePendingOutbox(mc.profile.profileId);
    }

    private void emitDomainEventForPacket(@NonNull Profile profile, @NonNull V1StcPacket packet) {
        ProfileId pid = profile.profileId;
        if (packet instanceof V1StcPresentCustomWindow present) {
            repo.dispatchEvent(new SessionEvent.CustomWindowOpened(pid, present.window()));
        } else if (packet instanceof V1StcCloseCustomWindow close) {
            repo.dispatchEvent(new SessionEvent.CustomWindowClosed(pid, close.windowId()));
        } else if (packet instanceof V1StcInvite inv) {
            repo.dispatchEvent(new SessionEvent.InviteGenerated(pid, inv.inviteCode()));
        } else if (packet instanceof V1StcTwoFactorSetupChallenge tf) {
            repo.dispatchEvent(new SessionEvent.TwoFactorSetupReady(pid, tf.secret(), tf.otpauthUri()));
        } else if (packet instanceof V1StcMessageReceipt msgRec) {
            repo.dispatchEvent(new SessionEvent.MessageReceipt(pid, msgRec.reqId(), msgRec.ref()));
        } else if (packet instanceof V1StcPrivateRoomReceipt prRec) {
            repo.dispatchEvent(new SessionEvent.PrivateRoomReceipt(pid, prRec.reqId(), prRec.roomId()));
        } else if (packet instanceof V1StcWarning warn) {
            repo.recordWarningForProfile(pid, warn.reqId(), warn.reason());
            repo.dispatchEvent(new SessionEvent.Notice(pid, warn.reason(), warn.reqId()));
        }
    }

    private void revokeSession(@NonNull ManagedConnection mc) {
        credentialVault.deleteCredentials(mc.profile.profileId);
        if (pendingOutbox != null) {
            pendingOutbox.clearProfile(mc.profile.profileId);
        }
        mc.pendingPassword = null;
        mc.profile.authState = Profile.AuthState.NOT_LOGGED_IN;
        mc.profile.userId = null;
        profileStore.save(mc.profile);
        mc.session.state = new SessionState();
        mc.autoReconnect = false;
        repo.dispatchPendingActionsChanged(mc.profile);
        repo.dispatchStateUpdated(mc.profile, mc.session.state);
    }

    public void logoutProfile(@NonNull Profile profile) {
        credentialVault.deleteCredentials(profile.profileId);
        if (pendingOutbox != null) {
            pendingOutbox.clearProfile(profile.profileId);
        }

        profile.authState = Profile.AuthState.NOT_LOGGED_IN;
        profile.userId = null;
        profile.connId = ConnId.random();
        profileStore.save(profile);
        VoiceSessionManager.getInstance(this).onProfileDisconnected(profile);
        ManagedConnection mc = connections.get(profile.profileId);
        if (mc != null) {
            mc.autoReconnect = false;
            if (mc.client != null) {
                mc.client.shutdown();
                mc.client = null;
            }
            repo.markProfileDisconnected(profile.profileId, "Disconnected");
            refreshServiceNotification();
        }
    }

    private void updatePhase(@NonNull ManagedConnection mc, @NonNull ConnectionPhase phase, @NonNull String detail) {
        mc.session.phase = phase;
        mc.session.statusDetail = detail;
        refreshServiceNotification();
        repo.dispatchPhaseChanged(mc.profile, phase, detail);
    }
    private void applyV1State(@NonNull ManagedConnection mc, @NonNull V1StcPacket packet) {
        SessionState state = mc.session.state;
        if (packet instanceof V1StcUpdateRooms r) {
            handleRoomsUpdated(mc, r);
        } else if (packet instanceof V1StcSendMessage sent) {
            handleIncomingMessageNotification(mc, sent);
        } else if (packet instanceof V1StcUpdateText textBatch) {
            handleUpdateTextCatchup(mc, textBatch);
        } else if (packet instanceof V1StcUpdateUsers u) {
            state.setUsers(u.userList());
            roomCache.updateUsers(mc.profile.profileId, u.userList());
            for (V1SharedUser user : u.userList()) {
                if (user.id().equals(mc.profile.userId)) {
                    mc.profile.userName = user.name();
                    profileStore.save(mc.profile);
                    break;
                }
            }
        } else if (packet instanceof V1StcUpdatePerms p) {
            state.setPermissions(p.perms());
            roomCache.updatePermissions(mc.profile.profileId, p.perms());
        } else if (packet instanceof V1StcUpdateGroups g) {
            state.groups = g.groups().entries();
        } else if (packet instanceof V1StcWelcome w) {
            state.contextMenus = w.contextMenus();
            roomCache.updateContextMenus(mc.profile.profileId, w.contextMenus());
        } else if (packet instanceof V1StcTwoFactorStatus tf) {
            state.twoFactorEnabled = tf.enabled();
        } else if (packet instanceof V1StcUpdateDevices d) {
            state.devices = d.devices();
        } else if (packet instanceof V1StcUpdateUploads up) {
            boolean isOwnUploads = up.userId() == null
                    || (state.myUserId != null && state.myUserId.equals(up.userId()));
            Log.d("UPLOADS_DEBUG", "V1StcUpdateUploads received: userId=" + up.userId()
                    + " myUserId=" + state.myUserId
                    + " isOwnUploads=" + isOwnUploads
                    + " count=" + (up.uploads() != null ? up.uploads().size() : -1));
            if (isOwnUploads) {
                List<V1SharedUpload> list = up.uploads() != null ? List.copyOf(up.uploads()) : List.of();
                state.myUploads = list;
                state.uploadsLoaded = true;
                roomCache.updateUploads(mc.profile, list);
            }
            repo.dispatchEvent(new SessionEvent.UploadsReady(
                    mc.profile.profileId, up.userId(), up.uploads() != null ? up.uploads() : List.of()));
        } else if (packet instanceof V1StcMessageReacts react) {
            handleMessageReactsUpdated(mc, react);
        } else if (packet instanceof V1StcSeen seen) {
            handleUpdateSeen(mc, seen);
        } else if (packet instanceof V1StcPrivateRoomOverview overview) {
            state.setPrivateRoomOverview(overview.rooms());
        } else if (packet instanceof V1StcUpdateServer srv) {
            mc.profile.serverName = srv.name();
            mc.profile.serverMotd = srv.message();
            mc.profile.serverIconUrl = srv.img();
            roomCache.setServerIconUrl(mc.profile.profileId, srv.img() != null ? srv.img() : "");
            profileStore.save(mc.profile);
        }
        repo.dispatchStateUpdated(mc.profile, state);
    }

    private void handleMessageReactsUpdated(@NonNull ManagedConnection mc, @NonNull V1StcMessageReacts react) {
        ProfileId profileId = mc.profile.profileId;
        Map<UserId, String> additions = roomCache.updateMessageReacts(profileId, react.ref(), react.value());
        if (additions.isEmpty() || mc.session.phase != ConnectionPhase.CONNECTED_V1) {
            return;
        }
        RoomId roomId = react.ref().roomId();
        if (AppViewportState.getInstance().isRoomActivelyViewed(profileId, roomId)
                || new ClientPreferences(this).isRoomMuted(profileId, roomId)) {
            return;
        }
        SessionState state = mc.session.state;
        V1SharedRoom room = state.findRoom(roomId);
        if (room == null){
            Log.e("REACT", "handling reacts for null room");
            return;
        }
        String roomName = state.resolveRoomName(room);
        for (Map.Entry<UserId, String> entry : additions.entrySet()) {
            UserId reactorId = entry.getKey();
            if (reactorId == null || reactorId.equals(state.myUserId)) {
                continue;
            }
            String reactorName = state.findUserName(reactorId);
            if (reactorName == null || reactorName.isEmpty()) {
                reactorName = roomCache.getUserName(profileId, reactorId);
            }
            if (reactorName == null || reactorName.isEmpty()) {
                reactorName = getString(R.string.unknown_user);
            }
            NotificationHelper.notifyRoomReact(
                    this,
                    mc.profile,
                    roomId,
                    roomName,
                    reactorId,
                    reactorName,
                    entry.getValue(),
                    react.ref().idx()
            );
        }
    }

    private void handleUpdateSeen(@NonNull ManagedConnection mc, @NonNull V1StcSeen seen) {
        RoomId roomId = seen.ref().roomId();
        long idx = seen.ref().idx();
        mc.session.state.updateUserSeen(roomId, seen.userId(), idx);
        UserId selfId = mc.session.state.myUserId != null
                ? mc.session.state.myUserId
                : mc.profile.userId;
        if (seen.userId().equals(selfId)) {
            roomCache.markRoomSeenUpTo(mc.profile.profileId, roomId, idx);
            roomCache.markRoomNotifiedUpTo(mc.profile.profileId, roomId, idx);
            List<UnreadEntry> queue = mc.session.unreadByRoom.get(roomId);
            if (queue != null) {
                queue.removeIf(e -> e.idx() <= idx);
                if (queue.isEmpty()) {
                    mc.session.unreadByRoom.remove(roomId);
                }
            }
            if (!mc.session.unreadByRoom.containsKey(roomId)) {
                NotificationHelper.clearRoomNotification(this, mc.profile, roomId);
            }
        }
    }

    private void handleRoomsUpdated(@NonNull ManagedConnection mc, @NonNull V1StcUpdateRooms r) {
        ProfileId profileId = mc.profile.profileId;
        SessionState state = mc.session.state;
        List<V1SharedRoom> previousInMemoryRooms = state.rooms;
        Set<RoomId> previousVoiceActive = roomCache.getActiveVoiceRooms(profileId);
        RoomDiff diff = roomCache.updateRooms(profileId, r.roomList());
        state.setRooms(r.roomList());
        Set<RoomId> addedIds = new HashSet<>();
        for (CachedRoom added : diff.added()) {
            addedIds.add(added.id());
            NotificationHelper.notifyRoomAdded(this, mc.profile, added.id(), added.name());
            if (added.type() == V1SharedRoomType.TEXT && mc.session.initialRoomsSynced) {
                mc.session.catchupWatermarkByRoom.put(added.id(), WATERMARK_NEWLY_ADDED_ROOM);
                mc.session.catchupBufferByRoom.put(added.id(), new ArrayList<>());
                sendV1(profileId, new V1CtsGetMessages(null, added.id()));
            }
        }
        for (CachedRoom removed : diff.removed()) {
            mc.session.unreadByRoom.remove(removed.id());
            mc.session.catchupWatermarkByRoom.remove(removed.id());
            mc.session.catchupBufferByRoom.remove(removed.id());
            NotificationHelper.clearRoomNotification(this, mc.profile, removed.id());
            NotificationHelper.notifyRoomRemoved(this, mc.profile, removed.id(), removed.name());
        }
        Set<RoomId> currentVoiceActive = new HashSet<>();
        for (V1SharedRoom room : r.roomList()) {
            if (room.type() == V1SharedRoomType.VOICE
                    && room.peers() != null && !room.peers().isEmpty()) {
                currentVoiceActive.add(room.id());
            }
        }
        checkVoiceRoomsStarted(mc, previousInMemoryRooms, previousVoiceActive, r.roomList());
        roomCache.setActiveVoiceRooms(profileId, currentVoiceActive);
        if (!mc.session.initialRoomsSynced) {
            mc.session.initialRoomsSynced = true;
            for (V1SharedRoom room : r.roomList()) {
                if (room.type() != V1SharedRoomType.TEXT) {
                    continue;
                }
                long watermark = addedIds.contains(room.id())
                        ? WATERMARK_NEWLY_ADDED_ROOM
                        : roomCache.getHighWaterIdx(profileId, room.id());
                mc.session.catchupWatermarkByRoom.put(room.id(), watermark);
                mc.session.catchupBufferByRoom.put(room.id(), new ArrayList<>());
                sendV1(profileId, new V1CtsGetMessages(null, room.id()));
            }
        }
    }

    private void handleUpdateTextCatchup(@NonNull ManagedConnection mc, @NonNull V1StcUpdateText textBatch) {
        RoomId roomId = textBatch.roomId();
        Long watermark = mc.session.catchupWatermarkByRoom.get(roomId);
        List<V1SharedMessageReal> messages = textBatch.messages();
        ProfileId profileId = mc.profile.profileId;
        if (messages != null && !messages.isEmpty()) {
            roomCache.cacheRoomMessages(profileId, roomId, messages, textBatch.segment());
        }

        long batchMaxIdx = -1;
        Long batchMinIdx = null;
        assert messages != null;
        for (V1SharedMessageReal m : messages) {
            long idx = m.ref().idx();
            if (idx > batchMaxIdx) {
                batchMaxIdx = idx;
            }
            if (batchMinIdx == null || idx < batchMinIdx) {
                batchMinIdx = idx;
            }
        }
        if (isViewingRoomNow(mc, roomId) && batchMaxIdx >= 0) {
            roomCache.markRoomSeenUpTo(profileId, roomId, batchMaxIdx);
            roomCache.markRoomNotifiedUpTo(profileId, roomId, batchMaxIdx);
        }
        if (watermark == null) {
            return;
        }
        if (watermark == WATERMARK_FIRST_EVER_SYNC) {
            mc.session.catchupWatermarkByRoom.remove(roomId);
            mc.session.catchupBufferByRoom.remove(roomId);
            if (batchMaxIdx >= 0) {
                roomCache.markRoomNotifiedUpTo(profileId, roomId, batchMaxIdx);
            }
            return;
        }
        List<V1SharedMessageReal> buffer =
                mc.session.catchupBufferByRoom.computeIfAbsent(roomId, k -> new ArrayList<>());


        for (V1SharedMessageReal m : messages) {
            if (m.ref().idx() > watermark) {
                buffer.add(m);
            }
        }
        long segment = textBatch.segment() != null ? textBatch.segment() : 0;
        boolean needOlderSegment = batchMinIdx != null
                && batchMinIdx > (watermark + 1)
                && segment > 0;
        if (needOlderSegment) {
            sendV1(profileId, new V1CtsGetMessages(segment - 1, roomId));
            return;
        }
        mc.session.catchupWatermarkByRoom.remove(roomId);
        mc.session.catchupBufferByRoom.remove(roomId);
        if (buffer.isEmpty()) {
            return;
        }
        buffer.sort(Comparator.comparingLong(m -> m.ref().idx()));
        List<V1SharedMessageReal> fresh = new ArrayList<>();
        long highestDeliveredIdx = Math.max(watermark, roomCache.getHighWaterIdx(profileId, roomId));
        for (V1SharedMessageReal msg : buffer) {
            long idx = msg.ref().idx();
            if (idx <= highestDeliveredIdx) {
                continue;
            }
            highestDeliveredIdx = idx;
            fresh.add(msg);
        }
        notifyForNewMessages(mc, roomId, fresh);
    }

    private void checkVoiceRoomsStarted(
            @NonNull ManagedConnection mc,
            @NonNull List<V1SharedRoom> oldRooms,
            @NonNull Set<RoomId> cachedActiveVoiceIds,
            @NonNull List<V1SharedRoom> newRooms
    ) {
        SessionState state = mc.session.state;
        if (oldRooms.isEmpty() && !roomCache.hasCachedRooms(mc.profile.profileId)) {
            return;
        }
        for (V1SharedRoom next : newRooms) {
            if (next.type() != V1SharedRoomType.VOICE) {
                continue;
            }
            List<PeerId> nextPeers = next.peers() != null ? next.peers() : List.of();
            if (nextPeers.isEmpty()) {
                continue;
            }
            if (!wasActiveBefore(oldRooms, cachedActiveVoiceIds, next)) {
                PeerId firstPeer = nextPeers.get(0);
                V1SharedUser starterUser = state.findUserByPeer(firstPeer);
                boolean isOwnAccount = firstPeer.equals(state.myPeerId)
                        || (starterUser != null && starterUser.id().equals(state.myUserId));
                boolean isRoomMuted = new ClientPreferences(this)
                        .isRoomMuted(mc.profile.profileId, next.id());
                if (!isOwnAccount && !isRoomMuted && !isViewingRoomNow(mc, next.id())) {
                    String starterName = starterUser != null ? starterUser.name() : "Someone";
                    NotificationHelper.notifyVoiceStarted(this, mc.profile, next.id(), next.name(), starterName);
                }
            }
        }
    }

    private static boolean wasActiveBefore(@NonNull List<V1SharedRoom> oldRooms, @NonNull Set<RoomId> cachedActiveVoiceIds, V1SharedRoom next) {
        boolean wasActiveBefore;
        if (!oldRooms.isEmpty()) {
            int prevCount = 0;
            for (V1SharedRoom prev : oldRooms) {
                if (prev.id().equals(next.id())) {
                    prevCount = prev.peers() != null ? prev.peers().size() : 0;
                    break;
                }
            }
            wasActiveBefore = prevCount > 0;
        } else {
            wasActiveBefore = cachedActiveVoiceIds.contains(next.id());
        }
        return wasActiveBefore;
    }

    private boolean isViewingRoomNow(ManagedConnection mc, RoomId roomId) {
        return AppViewportState.getInstance().isRoomActivelyViewed(mc.profile.profileId, roomId);
    }

    private void handleIncomingMessageNotification(ManagedConnection mc, V1StcSendMessage sent) {
        V1SharedMessageReal real = sent.message();
        if (real == null) {
            return;
        }
        ProfileId profileId = mc.profile.profileId;
        RoomId roomId = real.ref().roomId();
        roomCache.cacheRoomMessages(profileId, roomId, List.of(real), null);
        notifyForNewMessages(mc, roomId, List.of(real));
    }

    private void notifyForNewMessages(
            @NonNull ManagedConnection mc,
            @NonNull RoomId roomId,
            @NonNull List<V1SharedMessageReal> messages
    ) {
        if (messages.isEmpty()) {
            return;
        }
        ProfileId profileId = mc.profile.profileId;
        SessionState state = mc.session.state;

        long highestIdx = -1;
        for (V1SharedMessageReal m : messages) {
            long idx = m.ref().idx();
            if (idx > highestIdx) {
                highestIdx = idx;
            }
        }

        AppViewportState viewport = AppViewportState.getInstance();
        if (viewport.isRoomActivelyViewed(profileId, roomId)) {
            if (highestIdx >= 0) {
                if (viewport.isRoomDisplayedInActivity(profileId, roomId)) {
                    repo.markRoomViewedUpTo(profileId, roomId, highestIdx);
                } else {
                    roomCache.markRoomNotifiedUpTo(profileId, roomId, highestIdx);
                }
            }
            return;
        }

        if (highestIdx >= 0) {
            roomCache.markRoomNotifiedUpTo(profileId, roomId, highestIdx);
        }

        if (new ClientPreferences(this).isRoomMuted(profileId, roomId)) {
            return;
        }
        V1SharedRoom room = state.findRoom(roomId);
        if(room == null){
            Log.e("NOTIF", "Unknown room in notifications");
            return;
        }
        String roomName = state.resolveRoomName(room);
        List<UnreadEntry> pingEntries = new ArrayList<>();
        UnreadEntry latestOther = null;
        int otherCount = 0;

        long lastSeenIdx = roomCache.getLastSeenIdx(profileId, roomId);
        for (V1SharedMessageReal msg : messages) {
            if (msg.ref().idx() <= lastSeenIdx) {
                continue;
            }
            if (msg.userId() != null && msg.userId().equals(state.myUserId)) {
                continue;
            }
            if (!enqueueMessageNotification(mc, roomId, msg)) {
                continue;
            }
            List<UnreadEntry> queue = mc.session.unreadByRoom.get(roomId);
            if (queue == null || queue.isEmpty()) {
                continue;
            }
            UnreadEntry entry = queue.get(queue.size() - 1);
            otherCount++;
            latestOther = entry;

            boolean isMention = state.myUserId != null
                    && msg.tags() != null
                    && msg.tags().contains(state.myUserId);
            if (isMention) {
                pingEntries.add(entry);
            }
        }

        if (latestOther != null) {
            NotificationHelper.notifyRoomLatest(
                    this, mc.profile, roomId, roomName, latestOther, otherCount, repo.getRoomNotifMode());
        }
        if (!pingEntries.isEmpty()) {
            NotificationHelper.notifyRoomPings(this, mc.profile, roomId, roomName, pingEntries);
        }
    }

    @Nullable
    private static String resolveFirstMediaPreviewPath(@NonNull V1SharedMessageReal real) {
        List<V1SharedUpload> atts = real.attachment();
        if (atts == null || atts.isEmpty()) {
            return null;
        }
        for (V1SharedUpload att : atts) {
            if (att == null) {
                continue;
            }
            String mime = att.mimeType() != null ? att.mimeType().toLowerCase(Locale.ROOT) : "";
            if (mime.startsWith("audio/")) {
                continue;
            }
            if (att.thumbnail() != null && !att.thumbnail().isEmpty()) {
                return att.thumbnail();
            }
            if (mime.startsWith("image/") && att.path() != null && !att.path().isEmpty()) {
                return att.path();
            }
        }

        return null;
    }

    private boolean enqueueMessageNotification(ManagedConnection mc, RoomId roomId, V1SharedMessageReal real) {
        if (real == null) {
            return false;
        }
        SessionState state = mc.session.state;
        if (real.userId() != null && real.userId().equals(state.myUserId)) {
            return false;
        }
        String senderName = (real.userName() != null && !real.userName().isEmpty())
                ? real.userName()
                : (real.userId() != null ? state.findUserName(real.userId()) : "System");
        if (senderName == null || senderName.isEmpty()) {
            senderName = roomCache.getUserName(mc.profile.profileId, real.userId());
        }

        if (senderName == null || senderName.isEmpty()) {
            senderName = "System";
        }
        boolean isWebhook = real.userId() == null && real.img() != null && !real.img().isEmpty();
        String webhookAvatar = isWebhook ? real.img() : null;
        String preview = (real.text() != null && !real.text().isEmpty())
                ? real.text()
                : (!real.attachment().isEmpty() ? "[Attachment]" : (!real.url().isEmpty() ? real.url().get(0) : "[Message]"));
        String mediaPreviewPath = resolveFirstMediaPreviewPath(real);
        boolean isMention = state.myUserId != null
                && real.tags() != null
                && real.tags().contains(state.myUserId);
        List<UnreadEntry> queue =
                mc.session.unreadByRoom.computeIfAbsent(roomId, k -> new CopyOnWriteArrayList<>());

        queue.add(new UnreadEntry(
                real.ref().idx(),
                real.userId(),
                webhookAvatar,
                senderName,
                preview,
                mediaPreviewPath,
                System.currentTimeMillis(),
                isMention
        ));
        return true;
    }

    public synchronized void removeProfile(Profile profile) {
        if (profile == null) {
            return;
        }
        credentialVault.deleteCredentials(profile.profileId);
        if (pendingOutbox != null) {
            pendingOutbox.clearProfile(profile.profileId);
        }

        roomCache.clearProfile(profile.profileId);
        ManagedConnection mc = connections.remove(profile.profileId);
        if (mc != null) {
            mc.autoReconnect = false;
            if (mc.client != null) {
                mc.client.shutdown();
                mc.client = null;
            }
        }
        profileStore.remove(profile.profileId);
        refreshServiceNotification();
    }

}
