package uk.co.rebuttalchat.rebuttal.connect;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1CtsPacket;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.settings.CredentialVault;

public final class SessionRepository {
    private static volatile SessionRepository instance;
    private static final String PREF_NOTIF_MODE = "room_notif_mode";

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
    private final Map<ProfileId, String> inFlightUploadReqId = new ConcurrentHashMap<>();
    private final ExecutorService uploadExecutor =
            Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "rebuttal-http-upload");
                t.setDaemon(true);
                return t;
            });
    private final Map<String, V1SharedUpload> completedUploadByReqId =
            new ConcurrentHashMap<>();

    private final Set<String> failedUploadReqIds = ConcurrentHashMap.newKeySet();
    private final Map<ProfileId, List<String>> dismissibleWarningsByProfile = new ConcurrentHashMap<>();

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

    public ProfileSession getSession(ProfileId profileId) {
        return profileId != null ? sessions.get(profileId) : null;
    }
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

    public void setViewingRoom(ProfileId profileId, RoomId roomId) {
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

    public void setViewingRoom(RoomId roomId) {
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
        inFlightUploadReqId.remove(profileId);
        ps.initialRoomsSynced = false;
        ps.catchupWatermarkByRoom.clear();
        ps.catchupBufferByRoom.clear();

        // Retain cached rooms, users, and text messages for offline use,
        // but clear online-only connection/voice peer state.
        ps.state.myConnId = null;
        ps.state.myPeerId = null;
        ps.state.privateRoomOverview = Collections.emptyList();
        if (!ps.state.rooms.isEmpty()) {
            List<V1SharedRoom> offlineRooms = new ArrayList<>(ps.state.rooms.size());
            for (V1SharedRoom r : ps.state.rooms) {
                V1SharedRoom.Builder rb = V1SharedRoom.builder(
                        r.id(), r.type(), r.name(), List.of(), r.position(), r.members()
                );
                if (r.owner() != null) {
                    rb.owner(r.owner());
                }
                offlineRooms.add(rb.build());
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

    public void markRoomViewedUpTo(@Nullable ProfileId profileId, @Nullable RoomId roomId, long idx) {
        if (profileId == null || roomId == null || idx < 0) {
            return;
        }
        ProfileSession ps = getSession(profileId);
        if (ps != null) {
            ps.unreadByRoom.remove(roomId);
        }
        NotificationHelper.clearRoomNotification(appContext, findProfile(profileId), roomId);

        long prevSeen = roomCache.getLastSeenIdx(profileId, roomId);
        roomCache.markRoomSeenUpTo(profileId, roomId, idx);
        roomCache.markRoomNotifiedUpTo(profileId, roomId, idx);

        if (idx > prevSeen) {
            dispatch(new SessionAction.MarkSeen(
                    profileId,
                    new V1SharedMessageReference(roomId, idx)
            ));
        }
    }

    public boolean isUploadFailed(@NonNull String reqId) {
        return failedUploadReqIds.contains(reqId);
    }
    public synchronized void drivePendingOutbox(@NonNull ProfileId profileId) {
        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
        if (svc == null || getPhase(profileId) != ConnectionPhase.CONNECTED_V1) {
            return;
        }
        List<PendingAction> items = outbox.listForProfile(profileId);
        if (items.isEmpty()) {
            inFlightUploadReqId.remove(profileId);
            return;
        }
        Set<String> activeUploadMessageIds = new HashSet<>();
        for (PendingAction item : items) {
            if (item.messageReqId() != null && item.action() instanceof SessionAction.UploadFile) {
                activeUploadMessageIds.add(item.messageReqId());
            }
        }

        for (PendingAction item : items) {
            if (item.action() instanceof SessionAction.SendMessage sm
                    && activeUploadMessageIds.contains(sm.reqId())) {
                continue;
            }
            if (item.action() instanceof SessionAction.UploadFile uf) {
                if (inFlightUploadReqId.containsKey(profileId)) {
                    continue;
                }
                inFlightUploadReqId.put(profileId, uf.reqId());
                uploadExecutor.execute(() -> executeHttpUpload(profileId, item, uf));
                continue;
            }
            V1CtsPacket pkt = PacketMap.toCtsPacket(item.action());
            if (pkt != null) {
                svc.sendV1(profileId, pkt);
            }
            outbox.removeAction(profileId, item.actionId());
            dispatchEvent(new SessionEvent.PendingActionsChanged(
                    profileId,
                    outbox.listForProfile(profileId)
            ));
        }
    }

    private void executeHttpUpload(
            @NonNull ProfileId profileId,
            @NonNull PendingAction item,
            @NonNull SessionAction.UploadFile uf
    ) {
        Profile profile = findProfile(profileId);
        SessionState state = getSessionState(profileId);
        CredentialVault.SavedCredentials creds = credentialVault.getCredentials(profileId);

        if (profile == null
                || profile.authority == null
                || state.myUserId == null
                || state.myConnId == null
                || creds == null
                || creds.password() == null) {
            /* Session not ready or disconnected, keep staged in outbox for retry on reconnect */
            inFlightUploadReqId.remove(profileId, uf.reqId());
            return;
        }

        File stagedFile = outbox.getStagedFile(profileId, item.actionId());
        if (stagedFile == null || !stagedFile.isFile()) {
            /* Staged file vanished from cache, cannot recover */
            recordWarningForProfile(profileId, uf.reqId(), "Staged file missing for \"" + uf.fileName() + "\"");
            return;
        }

        String baseUrl = ServerEndpoint.parse(profile.authority).httpsBaseUrl();
        if (baseUrl.isEmpty()) {
            baseUrl = profile.authority.startsWith("http")
                    ? profile.authority
                    : "https://" + profile.authority;
        }
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        String encodedPassword = Base64.encodeToString(
                creds.password().getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP
        );

        String mimeType = (uf.mimeType() != null && !uf.mimeType().isEmpty())
                ? uf.mimeType()
                : "application/octet-stream";
        MediaType mediaType = MediaType.parse(mimeType);
        if (mediaType == null) {
            mediaType = MediaType.parse("application/octet-stream");
        }

        RequestBody fileBody = RequestBody.create(stagedFile, mediaType);
        RequestBody multipartBody = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", uf.fileName(), fileBody)
                .build();

        Request request = new Request.Builder()
                .url(baseUrl + "/upload")
                .header("X-User-Id", state.myUserId.toString())
                .header("X-Conn-Id", state.myConnId.toString())
                .header("X-Password", encodedPassword)
                .post(multipartBody)
                .build();

        OkHttpClient uploadClient = TlsClientFactory.forProfile(profile)
                .newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();

        try (Response response = uploadClient.newCall(request).execute()) {
            int code = response.code();
            String respBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                V1SharedUpload uploaded =
                        V1SharedUpload.fromJson(new JSONObject(respBody));
                onUploadReceiptReceived(profileId, uf.reqId(), uploaded);
                return;
            }

            /* Explicit server rejections -> remove from outbox and show warning */
            if ((code >= 400 && code < 500 && code != 408 && code != 429)) {
                String detail = switch (code) {
                    case 413 -> "Upload rejected: \"" + uf.fileName() + "\" exceeds server size limit (413)";
                    case 415 -> "Upload rejected: unsupported media type for \"" + uf.fileName() + "\" (415)";
                    case 401 -> "Upload rejected: unauthorized session for \"" + uf.fileName() + "\" (401)";
                    case 400 -> "Upload rejected: invalid upload request for \"" + uf.fileName() + "\" (400)";
                    default -> "Upload failed for \"" + uf.fileName() + "\" (HTTP " + code + ")";
                };
                if (!respBody.isEmpty() && respBody.length() < 200) {
                    detail = detail + ": " + respBody.trim();
                }
                recordWarningForProfile(profileId, uf.reqId(), detail);
                return;
            }

            /* Keep and try again */
            inFlightUploadReqId.remove(profileId, uf.reqId());
        } catch (IOException e) {
            /* Keep and try again */
            inFlightUploadReqId.remove(profileId, uf.reqId());
        } catch (Exception e) {
            /* Other issue. Warn and leave for later */
            recordWarningForProfile(profileId, uf.reqId(), "Upload error for \"" + uf.fileName() + "\": " + e.getMessage());
        }
    }

    public List<String> getDismissibleWarnings(@NonNull ProfileId profileId) {
        List<String> list = dismissibleWarningsByProfile.get(profileId);
        return list != null ? List.copyOf(list) : List.of();
    }

    public void dismissTopWarning(@NonNull ProfileId profileId) {
        List<String> list = dismissibleWarningsByProfile.get(profileId);
        if (list != null && !list.isEmpty()) {
            synchronized (list) {
                if (!list.isEmpty()) {
                    list.remove(0);
                }
            }
            dispatchPendingActionsChanged(findProfile(profileId));
        }
    }

    public void recordWarningForProfile(@NonNull ProfileId profileId, @Nullable String reqId, @NonNull String reason) {
        boolean abandonedEmptyMessage = false;
        if (reqId != null && !reqId.isEmpty()) {
            failedUploadReqIds.add(reqId);
            if (reqId.equals(inFlightUploadReqId.get(profileId))) {
                inFlightUploadReqId.remove(profileId);
            }
            PendingActionOutbox.UploadOutcomeResult outcome =
                    outbox.recordUploadOutcome(profileId, reqId, null, getSessionState(profileId));
            abandonedEmptyMessage = outcome.abandonedEmptyMessage();
        }

        List<String> warnings = dismissibleWarningsByProfile
                .computeIfAbsent(profileId, k -> Collections.synchronizedList(new ArrayList<>()));
        warnings.add(reason);
        if (abandonedEmptyMessage) {
            warnings.add("Message not sent because all attachments failed to upload");
        }
        Profile p = findProfile(profileId);
        if (p != null) {
            dispatchPendingActionsChanged(p);
        }
        drivePendingOutbox(profileId);
    }

    public void stageImmediateUpload(
            @NonNull SessionAction.UploadFile upload,
            @Nullable String messageReqId
    ) {
        ProfileId pid = upload.profileId();
        SessionState state = getSessionState(pid);
        if (outbox.enqueueUpload(upload, messageReqId, state)) {
            Profile p = findProfile(pid);
            if (p != null) {
                dispatchPendingActionsChanged(p);
            }
            drivePendingOutbox(pid);
        }
    }

    public void cancelStagedUpload(@NonNull ProfileId profileId, @NonNull String reqId) {
        completedUploadByReqId.remove(reqId);
        failedUploadReqIds.remove(reqId);
        if (reqId.equals(inFlightUploadReqId.get(profileId))) {
            inFlightUploadReqId.remove(profileId);
        }
        outbox.recordUploadOutcome(profileId, reqId, null, getSessionState(profileId));
        Profile p = findProfile(profileId);
        if (p != null) {
            dispatchPendingActionsChanged(p);
        }
        drivePendingOutbox(profileId);
    }

    public void submitDraftMessage(@NonNull SessionAction.SendMessage sendMessage) {
        ProfileId pid = sendMessage.profileId();
        SessionState state = getSessionState(pid);
        if (outbox.hasPendingUploadsForMessage(pid, sendMessage.reqId())) {
            outbox.enqueueMessage(sendMessage, state);
            Profile p = findProfile(pid);
            if (p != null) {
                dispatchPendingActionsChanged(p);
            }
            drivePendingOutbox(pid);
        } else {
            dispatch(sendMessage);
        }
    }

    @Nullable
    public V1SharedUpload getCompletedUpload(@NonNull String reqId) {
        return completedUploadByReqId.get(reqId);
    }

    public void onUploadReceiptReceived(
            @NonNull ProfileId profileId,
            @NonNull String reqId,
            @Nullable V1SharedUpload upload
    ) {
        if (reqId.equals(inFlightUploadReqId.get(profileId))) {
            inFlightUploadReqId.remove(profileId);
        }
        String uploadedPath = (upload != null) ? upload.path() : null;
        if (upload != null && uploadedPath != null && !uploadedPath.isEmpty()) {
            completedUploadByReqId.put(reqId, upload);
        }
        SessionState state = getSessionState(profileId);
        PendingActionOutbox.UploadOutcomeResult outcome =
                outbox.recordUploadOutcome(profileId, reqId, uploadedPath, state);
        if (outcome.found()) {
            Profile p = findProfile(profileId);
            if (p != null) {
                dispatchPendingActionsChanged(p);
            }
            drivePendingOutbox(profileId);
        }
    }

}
