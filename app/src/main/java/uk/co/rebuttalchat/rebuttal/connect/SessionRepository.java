package uk.co.rebuttalchat.rebuttal.connect;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1CtsPacket;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.UnreadEntry;
import uk.co.rebuttalchat.rebuttal.settings.CredentialVault;

public final class SessionRepository {
    private static volatile SessionRepository instance;
    private static final String PREF_NOTIF_MODE = "room_notif_mode";



    public interface SessionEventListener {
        void onSessionEvent(SessionEvent event);
    }

    public static SessionRepository getInstance(Context context) {
        if (instance == null) {
            synchronized (SessionRepository.class) {
                if (instance == null) {
                    instance = new SessionRepository(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private final Context appContext;
    private final ProfileStore profileStore;
    private final CredentialVault credentialVault;
    private final ProfileCache roomCache;
    private final PendingActionOutbox outbox;
    private final Map<ProfileId, ProfileSession> sessions = new ConcurrentHashMap<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<SessionEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> openBubbleRooms = ConcurrentHashMap.newKeySet();

    private Profile activeProfile;
    private boolean appInForeground = false;

    private SessionRepository(Context appContext) {
        this.appContext = appContext;
        this.profileStore = new ProfileStore(appContext);
        this.credentialVault = new CredentialVault(appContext);
        this.roomCache = new ProfileCache(appContext);
        this.outbox = new PendingActionOutbox(appContext);
        for (Profile p : profileStore.listAll()) {
            ProfileSession ps = new ProfileSession(p);
            roomCache.hydrateSessionState(p, ps.state);
            sessions.put(p.profileId, ps);
        }
        this.activeProfile = profileStore.getActive();
    }

    public ProfileStore getProfileStore() { return profileStore; }
    public CredentialVault getCredentialVault() { return credentialVault; }
    public ProfileCache getRoomCache() { return roomCache; }
    public PendingActionOutbox getOutbox() { return outbox; }
    public Profile getActiveProfile() { return activeProfile; }

    public synchronized ProfileSession getOrCreateSession(Profile profile) {
        ProfileSession existing = sessions.get(profile.profileId);
        if (existing != null) {
            return existing;
        }
        ProfileSession created = new ProfileSession(profile);
        roomCache.hydrateSessionState(profile, created.state);
        sessions.put(profile.profileId, created);
        return created;
    }

    @Nullable
    public ProfileSession getSession(ProfileId profileId) {
        return profileId != null ? sessions.get(profileId) : null;
    }
    public boolean isAppInForeground() { return appInForeground; }

    public NotificationHelper.RoomNotifMode getRoomNotifMode() {
        String raw = appContext.getSharedPreferences("rebuttal_settings", Context.MODE_PRIVATE)
                .getString(PREF_NOTIF_MODE, NotificationHelper.RoomNotifMode.LATEST_MESSAGE.name());
        try {
            return NotificationHelper.RoomNotifMode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return NotificationHelper.RoomNotifMode.LATEST_MESSAGE;
        }
    }

    public void setRoomNotifMode(NotificationHelper.RoomNotifMode mode) {
        appContext.getSharedPreferences("rebuttal_settings", Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_NOTIF_MODE, mode.name())
                .apply();
    }

    public void addListener(SessionEventListener listener) { listeners.addIfAbsent(listener); }
    public void removeListener(SessionEventListener listener) { listeners.remove(listener); }

    @Nullable
    public Profile findProfile(ProfileId profileId) {
        if (profileId == null) {
            return null;
        }
        ProfileSession ps = sessions.get(profileId);
        if (ps != null) {
            return ps.profile;
        }
        if (activeProfile != null && activeProfile.profileId.equals(profileId)) {
            return activeProfile;
        }
        for (Profile p : profileStore.listAll()) {
            if (p.profileId.equals(profileId)) {
                return getOrCreateSession(p).profile;
            }
        }
        return null;
    }

    public SessionState getSessionState(ProfileId profileId) {
        Profile p = findProfile(profileId);
        if (p != null) {
            return getOrCreateSession(p).state;
        }
        return new SessionState();
    }

    public SessionState getSessionState() {
        return activeProfile != null ? getSessionState(activeProfile.profileId) : new SessionState();
    }

    public ConnectionPhase getPhase(ProfileId profileId) {
        ProfileSession ps = getSession(profileId);
        return ps != null ? ps.phase : ConnectionPhase.DISCONNECTED;
    }

    public ConnectionPhase getPhase() {
        return activeProfile != null ? getPhase(activeProfile.profileId) : ConnectionPhase.DISCONNECTED;
    }

    public String getLastStatusDetail(ProfileId profileId) {
        ProfileSession ps = getSession(profileId);
        return ps != null ? ps.statusDetail : "";
    }

    public String getLastStatusDetail() {
        return activeProfile != null ? getLastStatusDetail(activeProfile.profileId) : "";
    }

    public void setViewingRoom(@Nullable ProfileId profileId, @Nullable RoomId roomId) {
        ProfileSession ps = getSession(profileId);
        if (ps == null) {
            return;
        }

        ps.state.viewingRoomId = roomId;
        if (roomId != null && appInForeground) {
            ps.unreadByRoom.remove(roomId);
            NotificationHelper.clearRoomNotification(appContext, ps.profile, roomId);
        }
    }

    public void setViewingRoom(@Nullable RoomId roomId) {
        if (activeProfile != null) {
            setViewingRoom(activeProfile.profileId, roomId);
        }
    }

    public void setBubbleRoomOpen(ProfileId profileId, RoomId roomId, boolean open) {
        if (profileId == null || roomId == null) {
            return;
        }
        String key = bubbleKey(profileId, roomId);
        if (open) {
            openBubbleRooms.add(key);
            ProfileSession ps = getSession(profileId);
            if (ps != null) {
                ps.unreadByRoom.remove(roomId);
            }
        } else {
            openBubbleRooms.remove(key);
        }
    }

    public boolean isRoomActivelyViewed(ProfileId profileId, RoomId roomId) {
        if (profileId == null || roomId == null) {
            return false;
        }
        if (openBubbleRooms.contains(bubbleKey(profileId, roomId))) {
            return true;
        }
        if (!appInForeground || activeProfile == null || !activeProfile.profileId.equals(profileId)) {
            return false;
        }
        ProfileSession ps = getSession(profileId);
        return ps != null && roomId.equals(ps.state.viewingRoomId);
    }

    private static String bubbleKey(ProfileId profileId, RoomId roomId) {
        return profileId + ":" + roomId;
    }

    public void setAppInForeground(boolean inForeground) {
        this.appInForeground = inForeground;
        if (inForeground && activeProfile != null) {
            ProfileSession ps = getSession(activeProfile.profileId);
            if (ps != null && ps.state.viewingRoomId != null) {
                ps.unreadByRoom.remove(ps.state.viewingRoomId);
                NotificationHelper.clearRoomNotification(appContext, ps.profile, ps.state.viewingRoomId);
            }
        }
    }

    public void ensureConnected(Profile profile) {
        if (profile == null) {
            return;
        }
        this.activeProfile = profile;
        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
        if (svc != null) {
            svc.connectProfile(profile);
        } else {
            RebuttalConnectionService.start(appContext);
        }
    }

    public void switchProfile(Profile profile) {
        if (profile == null) {
            return;
        }
        if (this.activeProfile != null && !this.activeProfile.profileId.equals(profile.profileId)) {
            setViewingRoom(this.activeProfile.profileId, null);
        }
        ProfileSession ps = getOrCreateSession(profile);
        this.activeProfile = ps.profile;
        dispatchPhaseChanged(ps.profile, ps.phase, ps.statusDetail);
        dispatchStateUpdated(ps.profile, ps.state);

        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
        if (svc != null) {
            svc.connectProfile(ps.profile);
        } else {
            RebuttalConnectionService.start(appContext);
        }
    }

    public void markProfileDisconnected(ProfileId profileId, String detail) {
        ProfileSession ps = getSession(profileId);
        if (ps == null) {
            return;
        }
        ps.phase = ConnectionPhase.DISCONNECTED;
        ps.statusDetail = detail;
        ps.initialRoomsSynced = false;
        ps.catchupWatermarkByRoom.clear();
        ps.catchupBufferByRoom.clear();

        // Retain cached rooms, users, and text messages for offline use,
        // but clear online-only connection/voice peer state.
        ps.state.myConnId = null;
        ps.state.myPeerId = null;
        if (!ps.state.rooms.isEmpty()) {
            List<V1SharedRoom> offlineRooms = new ArrayList<>(ps.state.rooms.size());
            for (V1SharedRoom r : ps.state.rooms) {
                offlineRooms.add(new V1SharedRoom(r.id(), r.type(), r.name(), List.of(), r.position()));
            }
            ps.state.setRooms(offlineRooms);
        }
        dispatchPhaseChanged(ps.profile, ps.phase, ps.statusDetail);
        dispatchStateUpdated(ps.profile, ps.state);
    }

    public void dispatch(SessionAction action) {
        if (action == null || action.profileId() == null) {
            return;
        }
        ProfileId profileId = action.profileId();
        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();

        if (action instanceof SessionAction.Connect) {
            Profile p = findProfile(profileId);
            if (p != null) {
                ensureConnected(p);
            }
            return;
        }
        if (action instanceof SessionAction.Login login) {
            if (svc != null) {
                svc.submitLogin(profileId, login.email(), login.password());
            }
            return;
        }
        if (action instanceof SessionAction.Signup signup) {
            if (svc != null) {
                svc.submitSignup(profileId, signup.userName(), signup.email(), signup.password(), signup.inviteCode());
            }
            return;
        }
        if (action instanceof SessionAction.SubmitTwoFactor twoFactor) {
            if (svc != null) {
                svc.submitTwoFactor(profileId, twoFactor.code());
            }
            return;
        }
        if (action instanceof SessionAction.Logout) {
            Profile p = findProfile(profileId);
            if (svc != null && p != null) {
                svc.logoutProfile(p);
            }
            return;
        }
        if (action instanceof SessionAction.DeleteProfile) {
            Profile p = findProfile(profileId);
            sessions.remove(profileId);
            if (p == null) {
                return;
            }
            if (svc != null) {
                svc.removeProfile(p);
            } else {
                credentialVault.deleteCredentials(profileId);
                roomCache.clearProfile(profileId);
                outbox.clearProfile(profileId);
                profileStore.remove(profileId);
            }
            if (activeProfile != null && activeProfile.profileId.equals(profileId)) {
                activeProfile = profileStore.getActive();
                if (activeProfile != null) {
                    switchProfile(activeProfile);
                }
            }
            return;
        }

        V1CtsPacket pkt = PacketMap.toCtsPacket(action);
        if (pkt == null) {
            return;
        }

        if (svc != null && getPhase(profileId) == ConnectionPhase.CONNECTED_V1) {
            svc.sendV1(profileId, pkt);
            return;
        }

        SessionState state = getSessionState(profileId);
        if (outbox.enqueueIfAllowed(action, state)) {
            dispatchEvent(new SessionEvent.PendingActionsChanged(
                    action.profileId(),
                    outbox.listForProfile(action.profileId())
            ));
        }
    }

    // Dedicated for VoiceSessionManager only
    public void sendVoicePacket(ProfileId profileId, V1CtsPacket packet) {
        if (profileId == null || packet == null) {
            return;
        }
        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
        if (svc != null) {
            svc.sendV1(profileId, packet);
        }
    }
    void dispatchEvent(SessionEvent event) {
        mainHandler.post(() -> {
            for (SessionEventListener l : listeners) {
                l.onSessionEvent(event);
            }
        });
    }

    void dispatchPhaseChanged(Profile profile, ConnectionPhase phase, String detail) {
        dispatchEvent(new SessionEvent.PhaseChanged(profile.profileId, phase, detail));
    }

    void dispatchStateUpdated(Profile profile, SessionState state) {
        dispatchEvent(new SessionEvent.StateUpdated(profile.profileId, state));
    }

    void dispatchConnectionError(Profile profile, String error, Integer closeCode, String closeReason) {
        dispatchEvent(new SessionEvent.ConnectionError(profile.profileId, error, closeCode, closeReason));
    }

    void dispatchPendingActionsChanged(Profile profile) {
        ProfileId pid = profile.profileId;
        dispatchEvent(new SessionEvent.PendingActionsChanged(
                pid,
                new PendingActionOutbox(appContext).listForProfile(pid)
        ));
    }



}
