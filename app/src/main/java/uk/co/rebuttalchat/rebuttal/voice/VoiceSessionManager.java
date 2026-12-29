package uk.co.rebuttalchat.rebuttal.voice;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraEnumerationAndroid;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpTransceiver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1CtsPacket;
import uk.co.rebuttalchat.java.protocol.V1CtsPeerDeviceState;
import uk.co.rebuttalchat.java.protocol.V1CtsPeerVideo;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.java.protocol.V1StcJoinRoom;
import uk.co.rebuttalchat.java.protocol.V1StcLeaveRoom;
import uk.co.rebuttalchat.java.protocol.V1StcPacket;
import uk.co.rebuttalchat.java.protocol.V1StcPeerDeviceState;
import uk.co.rebuttalchat.java.protocol.V1StcPeerVideo;
import uk.co.rebuttalchat.java.protocol.V1StcServerMute;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateRooms;
import uk.co.rebuttalchat.java.protocol.V1StcUpdateUsers;
import uk.co.rebuttalchat.java.protocol.V1StcVoiceSessionEnded;
import uk.co.rebuttalchat.java.protocol.V1StcVoiceSessionStarted;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;

public final class VoiceSessionManager {
    private final Context appContext;
    private static volatile VoiceSessionManager instance;
    private static final Object WEBRTC_INIT_LOCK = new Object();
    private static volatile boolean webRtcGlobalsInitialized = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<VoiceStateListener> listeners = new CopyOnWriteArrayList<>();
    @Nullable private volatile ProfileId activeProfileId;
    @Nullable private volatile RoomId activeVoiceRoomId;
    private volatile boolean sessionJoined = false;
    private volatile PeerId localPeerId;

    private boolean localMicEnabled = true;
    private boolean localWebcamEnabled = false;
    private boolean localServerMuted = false;
    private boolean isUsingFrontCamera = true;

    @Nullable
    private PeerId lastSpokenPeerId;
    @Nullable private PeerId lastWebcamSpeakerPeerId;

    private final Map<PeerId, PeerMediaState> peerStates = new ConcurrentHashMap<>();
    private final Map<PeerId, PeerSession> peerConnections = new ConcurrentHashMap<>();
    private final Set<UserId> suppressedUsers = ConcurrentHashMap.newKeySet();

    @Nullable private EglBase rootEglBase;
    @Nullable private PeerConnectionFactory factory;
    @Nullable private AudioSource localAudioSource;
    @Nullable private AudioTrack localAudioTrack;
    @Nullable private SurfaceTextureHelper surfaceTextureHelper;
    @Nullable private CameraVideoCapturer videoCapturer;
    @Nullable private VideoSource localVideoSource;
    @Nullable private VideoTrack localVideoTrack;
    @Nullable private VideoTrack localSlidesVideoTrack;
    @Nullable private BackgroundBlurSW cpuBlurProcessor;
    @Nullable private BackgroundBlurGL glBlurProcessor;


    interface VoiceTransport {
        SessionState getSessionState(@NonNull ProfileId profileId);
        void sendVoicePacket(@NonNull ProfileId profileId, @NonNull V1CtsPacket packet);
        void dispatch(@NonNull SessionAction action);
        boolean hasRecordAudioPermission();
        void syncForegroundService(boolean inVoiceRoom, boolean camActive);
        void setOverlayVisible(boolean visible);
        void configureAudioMode(boolean inCall);
    }

    private final VoiceTransport transport;

    public static VoiceSessionManager getInstance(Context context) {
        if (instance == null) {
            synchronized (VoiceSessionManager.class) {
                if (instance == null) {
                    Context app = context.getApplicationContext();
                    instance = new VoiceSessionManager(app);
                }
            }
        }
        return instance;
    }

    private VoiceSessionManager(Context appContext) {
        this.appContext = appContext;
        this.transport = createDefaultTransport();
    }

    VoiceSessionManager(
            Context appContext,
            VoiceTransport transport,
            @Nullable PeerConnectionFactory testFactory,
            @Nullable AudioTrack testAudioTrack,
            @Nullable VideoTrack testVideoTrack,
            @Nullable VideoTrack testSlidesTrack) {
        this.appContext = appContext;
        this.transport = transport;
        this.factory = testFactory;
        this.localAudioTrack = testAudioTrack;
        this.localVideoTrack = testVideoTrack;
        this.localSlidesVideoTrack = testSlidesTrack;
    }
    private VoiceTransport createDefaultTransport() {
   return new VoiceTransport() {
            @Override
            public SessionState getSessionState(@NonNull ProfileId profileId) {
                return SessionRepository.getInstance(appContext).getSessionState(profileId);
            }

            @Override
            public void sendVoicePacket(@NonNull ProfileId profileId, @NonNull V1CtsPacket packet) {
                SessionRepository.getInstance(appContext).sendVoicePacket(profileId, packet);
            }

            @Override
            public void dispatch(@NonNull SessionAction action) {
                SessionRepository.getInstance(appContext).dispatch(action);
            }

            @Override
            public boolean hasRecordAudioPermission() {
                return ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED;
            }

            @Override
            public void syncForegroundService(boolean inVoiceRoom, boolean camActive) {
                RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
                if (svc != null) {
                    svc.updateVoiceForegroundState(inVoiceRoom, camActive);
                }
            }

            @Override
            public void setOverlayVisible(boolean visible) {
                VoiceSessionManager.this.setOverlayVisible(visible);
            }


            @Override
            public void configureAudioMode(boolean inCall) {
                AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.setMode(inCall ? AudioManager.MODE_IN_COMMUNICATION : AudioManager.MODE_NORMAL);
                    setSpeakerphoneCompat(am, inCall);
                }
            }
        };
    }

    public synchronized void toggleMic() {
        ProfileId profileId = activeProfileId;
        if (!isSessionJoined() || profileId == null) {
            return;
        }
        if (localAudioTrack == null) {
            startLocalAudio();
        }
        localMicEnabled = !localMicEnabled;
        boolean effectiveTalking = localMicEnabled && !localServerMuted;
        if (localAudioTrack != null) {
            localAudioTrack.setEnabled(effectiveTalking);
            for (PeerSession ps : peerConnections.values()) {
                for (RtpTransceiver tr : ps.pc.getTransceivers()) {
                    if (tr.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO
                            && tr.getSender().track() == null) {
                        tr.getSender().setTrack(localAudioTrack, false);
                    }
                }
            }
        }
        transport.sendVoicePacket(
                profileId,
                V1CtsPeerDeviceState.builder()
                        .audio(localMicEnabled)
                        .talking(effectiveTalking)
                        .build()
        );
        notifyListeners();
    }

    public synchronized void toggleWebcam() {
        ProfileId profileId = activeProfileId;
        if (!isSessionJoined() || profileId == null) {
            return;
        }
        localWebcamEnabled = !localWebcamEnabled;
        if (localWebcamEnabled) {
            startCameraCapture();
        } else {
            stopCameraCapture();
        }
        if (localVideoTrack != null) {
            localVideoTrack.setEnabled(localWebcamEnabled);
        }
        for (PeerSession ps : peerConnections.values()) {
            if (ps.isImpolite) {
                createAndSendOffer(ps);
            } else {
                JSONObject reneg = new JSONObject();
                try {
                    reneg.put("renegotiate", "main");
                } catch (Exception ignored) {}
                transport.sendVoicePacket(
                        profileId,
                        V1CtsPeerVideo.builder(ps.remotePeerId, reneg).build()
                );
            }
        }
        syncServiceForegroundState();
        transport.sendVoicePacket(
                profileId,
                V1CtsPeerDeviceState.builder()
                        .webcam(localWebcamEnabled)
                        .build()
        );
        notifyListeners();
    }

    public synchronized void switchCamera() {
        if (videoCapturer == null) {
            return;
        }
        videoCapturer.switchCamera(new CameraVideoCapturer.CameraSwitchHandler() {
            @Override
            public void onCameraSwitchDone(boolean isFront) {
                isUsingFrontCamera = isFront;
                notifyListeners();
            }

            @Override
            public void onCameraSwitchError(String errorDescription) {}
        });
    }
    @Nullable public ProfileId getActiveProfileId() { return activeProfileId; }
    @Nullable public RoomId getActiveVoiceRoomId() { return activeVoiceRoomId; }
    @Nullable public PeerId getLocalPeerId() { return localPeerId; }
    @Nullable public VideoTrack getLocalVideoTrack() { return localVideoTrack; }
    public List<PeerMediaState> getRemotePeerStates() {
        return new ArrayList<>(peerStates.values());
    }

    public boolean isLocalMicEnabled() { return localMicEnabled; }
    public boolean isLocalWebcamEnabled() { return localWebcamEnabled; }
    public boolean isLocalServerMuted() { return localServerMuted; }
    public boolean isUsingFrontCamera() { return isUsingFrontCamera; }



    public synchronized void onProfileDisconnected(@Nullable Profile profile) {
        if (profile == null || activeProfileId == null) {
            return;
        }
        if (profile.profileId.equals(activeProfileId)) {
            teardownInternal();
            notifyListeners();
        }
    }
    public synchronized void onPacketFromProfile(Profile sourceProfile, V1StcPacket packet) {
        if (sourceProfile == null) {
            return;
        }
        if (packet instanceof V1StcVoiceSessionStarted || sourceProfile.profileId.equals(activeProfileId)) {
            Log.i("RebuttalVoice", "RX pkt=" + packet.getClass().getSimpleName()
                    + " activeVoiceRoomId=" + activeVoiceRoomId
                    + " localPeerId=" + localPeerId);
        }
        if (packet instanceof V1StcVoiceSessionStarted started) {
            handleSessionStarted(sourceProfile, started.roomId());
            return;
        }
        if (!sourceProfile.profileId.equals(activeProfileId) || activeVoiceRoomId == null) {
            return;
        }
        if (packet instanceof V1StcVoiceSessionEnded ended && ended.roomId().equals(activeVoiceRoomId)) {
            handleSessionEnded(sourceProfile);
        } else if (packet instanceof V1StcJoinRoom joined && joined.roomId().equals(activeVoiceRoomId)) {
            if (!joined.peerId().equals(localPeerId)) {
                peerStates.computeIfAbsent(joined.peerId(), PeerMediaState::new);
                if (sessionJoined) {
                    ensurePeerConnection(joined.peerId());
                }
                notifyListeners();
            }
        } else if (packet instanceof V1StcLeaveRoom left && left.roomId().equals(activeVoiceRoomId)) {
            if (left.peerId().equals(localPeerId)) {
                teardownInternal();
            } else {
                removePeer(left.peerId());
            }
            notifyListeners();
        } else if (packet instanceof V1StcPeerDeviceState pds) {
            if (!pds.peerId().equals(localPeerId)) {
                PeerMediaState pms = peerStates.computeIfAbsent(pds.peerId(), PeerMediaState::new);
                pms.webcam = pds.webcam();
                pms.audio = pds.audio();
                pms.livestream = pds.livestream();
                pms.talking = pds.talking();
                if (pms.livestream == null) {
                    pms.watchingLivestream = false;
                }
                if (pms.talking) {
                    lastSpokenPeerId = pds.peerId();
                    if (pms.webcam) {
                        lastWebcamSpeakerPeerId = pds.peerId();
                    }
                }
                notifyListeners();
            }
        } else if (packet instanceof V1StcPeerVideo pv) {
            handleIncomingPeerVideo(pv);
        } else if (packet instanceof V1StcUpdateUsers uu) {
            suppressedUsers.clear();
            for (V1SharedUser u : uu.userList()) {
                if (u.suppress()) {
                    suppressedUsers.add(u.id());
                }
            }
            applySuppressFlags(sourceProfile.profileId);
            notifyListeners();
        } else if (packet instanceof V1StcServerMute sm) {
            if (sm.message()) {
                suppressedUsers.add(sm.userId());
            } else {
                suppressedUsers.remove(sm.userId());
            }
            applySuppressFlags(sourceProfile.profileId);
            notifyListeners();
        } else if (packet instanceof V1StcUpdateRooms ur && sessionJoined) {
            V1SharedRoom room = null;
            for (V1SharedRoom r : ur.roomList()) {
                if (r.id().equals(activeVoiceRoomId)) {
                    room = r;
                    break;
                }
            }
            if (room == null) {
                teardownInternal();
                notifyListeners();
            } else {
                syncPeersFromRoom(room);
            }
        }
    }


    public void notifyPreviewSettingsChanged() {
        notifyListeners();
    }

    public synchronized void updateBlurSettings(boolean blurEnabled, boolean hardwareBlur) {
        if (cpuBlurProcessor != null) {
            cpuBlurProcessor.setBlurEnabled(blurEnabled && !hardwareBlur);
        }
        if (glBlurProcessor != null) {
            glBlurProcessor.setBlurEnabled(blurEnabled && hardwareBlur);
        }
        if (localVideoSource != null && cpuBlurProcessor != null && glBlurProcessor != null) {
            localVideoSource.setVideoProcessor(hardwareBlur ? glBlurProcessor : cpuBlurProcessor);
        }
    }


    public synchronized void restartCameraCaptureIfActive() {
        if (!isSessionJoined() || !localWebcamEnabled) {
            return;
        }
        stopCameraCapture();
        startCameraCapture();
        if (localVideoTrack != null) {
            localVideoTrack.setEnabled(localWebcamEnabled);
        }
        notifyListeners();
    }

    public boolean isSessionJoined() {
        return isInVoiceRoom() && sessionJoined;
    }

    public boolean isInVoiceRoom() {
        return activeProfileId != null && activeVoiceRoomId != null;
    }

    public boolean isInVoiceRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return profileId.equals(activeProfileId) && roomId.equals(activeVoiceRoomId);
    }

    private void notifyListeners() {
        mainHandler.post(() -> {
            syncServiceForegroundState();
            for (VoiceStateListener l : listeners) {
                l.onVoiceSessionChanged();
            }
        });
    }

    private void startCameraCapture() {
        if (factory == null || localVideoSource == null || surfaceTextureHelper == null) {
            initPersistentLocalVideoTrack();
        }
        if (videoCapturer != null || localVideoSource == null || surfaceTextureHelper == null) {
            return;
        }
        ClientPreferences prefs = new ClientPreferences(appContext);

        Camera2Enumerator enumerator = new Camera2Enumerator(appContext);
        String chosenDevice = null;
        for (String name : enumerator.getDeviceNames()) {
            if (enumerator.isFrontFacing(name)) {
                chosenDevice = name;
                isUsingFrontCamera = true;
                break;
            }
        }
        if (chosenDevice == null && enumerator.getDeviceNames().length > 0) {
            chosenDevice = enumerator.getDeviceNames()[0];
            isUsingFrontCamera = enumerator.isFrontFacing(chosenDevice);
        }

        if (chosenDevice == null) {
            localWebcamEnabled = false;
            return;
        }
        videoCapturer = enumerator.createCapturer(chosenDevice, null);
        if (videoCapturer == null) {
            localWebcamEnabled = false;
            return;
        }

        int shortSideLimit = prefs.getStreamMaxResolution();
        int longSideLimit = shortSideLimit >= 1080 ? 1920 : (shortSideLimit >= 720 ? 1280 : 640);

        int bestWidth = longSideLimit;
        int bestHeight = shortSideLimit;
        int bestArea = -1;

        List<CameraEnumerationAndroid.CaptureFormat> formats =
                enumerator.getSupportedFormats(chosenDevice);
        if (formats != null) {
            for (CameraEnumerationAndroid.CaptureFormat fmt : formats) {
                int fmtShort = Math.min(fmt.width, fmt.height);
                int fmtLong = Math.max(fmt.width, fmt.height);
                if (fmtShort <= shortSideLimit && fmtLong <= longSideLimit) {
                    int area = fmt.width * fmt.height;
                    if (area > bestArea) {
                        bestArea = area;
                        bestWidth = fmt.width;
                        bestHeight = fmt.height;
                    }
                }
            }
        }
        int fps = Math.max(1, prefs.getStreamMaxFps());

        videoCapturer.initialize(surfaceTextureHelper, appContext, localVideoSource.getCapturerObserver());
        videoCapturer.startCapture(bestWidth, bestHeight, fps);
    }

    private void stopCameraCapture() {
        if (videoCapturer != null) {
            try {
                videoCapturer.stopCapture();
                videoCapturer.dispose();
            } catch (Exception ignored) {}
            videoCapturer = null;
        }
    }

    private void createAndSendOffer(PeerSession session) {
        session.makingOffer = true;
        session.pc.createOffer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sdp) {
                session.pc.setLocalDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        session.makingOffer = false;
                        ProfileId profileId = activeProfileId;
                        if (profileId == null) {
                            return;
                        }
                        String rawSdp = sdp.description != null ? sdp.description : "";
                        String taggedSdp = tagVideoSections(rawSdp);
                        transport.sendVoicePacket(
                                profileId,
                                V1CtsPeerVideo.builder(
                                        session.remotePeerId,
                                        Map.of(
                                                "type", "offer",
                                                "sdp", taggedSdp != null ? taggedSdp : rawSdp
                                        )
                                ).build()
                        );
                    }
                    @Override
                    public void onSetFailure(String err) {
                        session.makingOffer = false;
                        Log.e("RebuttalVoice", "createAndSendOffer setLocalDescription failed: " + err);
                    }
                }, sdp);
            }
            @Override
            public void onCreateFailure(String err) {
                session.makingOffer = false;
                Log.e("RebuttalVoice", "createAndSendOffer createOffer failed: " + err);
            }
        }, new MediaConstraints());
    }

    private void sendPeerVideoCommand(@Nullable PeerId toPeer, @NonNull String command) {
        ProfileId profileId = activeProfileId;
        if (profileId == null || toPeer == null) {
            return;
        }
        V1CtsPeerVideo pkt = V1CtsPeerVideo.builder(toPeer, command).build();
        Log.i("RebuttalVoice", "TX peer_video to=" + toPeer + " json=" + pkt.toJson());
        transport.sendVoicePacket(profileId, pkt);
    }

    private void syncServiceForegroundState() {
        RebuttalConnectionService svc = RebuttalConnectionService.getInstance();
        boolean inCall = isSessionJoined();
        if (svc != null) {
            svc.updateVoiceForegroundState(inCall, localWebcamEnabled);
        }
        ProfileId profileId = activeProfileId;
        RoomId roomId = activeVoiceRoomId;
        if (inCall && profileId != null && roomId != null) {
            SessionRepository repo = SessionRepository.getInstance(appContext);
            Profile profile = repo.findProfile(profileId);
            if (profile == null) {
                return;
            }
            SessionState state = repo.getSessionState(profileId);
            V1SharedRoom room = state.findRoom(roomId);
            String roomName = room != null ? room.name() : appContext.getString(R.string.voice_room_nameless);
            int participantCount = (room != null && !room.peers().isEmpty())
                    ? room.peers().size()
                    : (peerStates.size() + 1);
            NotificationHelper.updateActiveCallNotification(
                    appContext,
                    profile,
                    roomId,
                    roomName,
                    participantCount,
                    localMicEnabled,
                    localServerMuted,
                    localWebcamEnabled
            );
        } else {
            NotificationHelper.cancelActiveCallNotification(appContext);
        }
    }
    private static JSONObject jsonObj(String key, String value) {
        JSONObject obj = new JSONObject();
        try { obj.put(key, value); } catch (Exception ignored) {}
        return obj;
    }
    private synchronized void teardownInternal() {
        this.activeProfileId = null;
        this.activeVoiceRoomId = null;
        this.sessionJoined = false;
        this.localPeerId = null;
        this.localWebcamEnabled = false;
        this.isUsingFrontCamera = true;
        this.lastSpokenPeerId = null;
        this.lastWebcamSpeakerPeerId = null;

        for (PeerSession ps : peerConnections.values()) {
            try {
                ps.pc.close();
                ps.pc.dispose();
            } catch (Exception ignored) {}
        }
        peerConnections.clear();
        peerStates.clear();
        releasePersistentLocalVideo();
        if (localAudioTrack != null) {
            try { localAudioTrack.dispose(); } catch (Exception ignored) {}
            localAudioTrack = null;
        }
        if (localAudioSource != null) {
            try { localAudioSource.dispose(); } catch (Exception ignored) {}
            localAudioSource = null;
        }

        AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            am.setMode(AudioManager.MODE_NORMAL);
            setSpeakerphoneCompat(am, false);
        }

        syncServiceForegroundState();
        appContext.stopService(new Intent(appContext, VoiceOverlayService.class));
    }

    private void handleSessionStarted(@NonNull Profile profile, @NonNull RoomId roomId) {
        if (isInVoiceRoom()
                && (!profile.profileId.equals(activeProfileId) || !roomId.equals(activeVoiceRoomId))) {
            ProfileId prevProfileId = this.activeProfileId;
            if (prevProfileId != null && !prevProfileId.equals(profile.profileId)) {
                transport.dispatch(new SessionAction.LeaveRoom(prevProfileId));
            }
            setOverlayVisible(false);
            teardownInternal();
        }

        SessionState state = transport.getSessionState(profile.profileId);
        boolean hasMicPerm = transport.hasRecordAudioPermission();

        this.activeProfileId = profile.profileId;
        this.activeVoiceRoomId = roomId;
        this.localPeerId = state.myPeerId;
        this.localMicEnabled = hasMicPerm;
        this.localWebcamEnabled = false;
        this.localServerMuted = false;
        this.lastSpokenPeerId = null;
        this.lastWebcamSpeakerPeerId = null;
        peerStates.clear();
        suppressedUsers.clear();
        for (V1SharedUser u : state.users) {
            if (u.suppress()) {
                suppressedUsers.add(u.id());
            }
        }

        this.sessionJoined = true;
        transport.syncForegroundService(isInVoiceRoom(), localWebcamEnabled || localSlidesVideoTrack != null);
        transport.setOverlayVisible(true);

        transport.configureAudioMode(true);
        ensureWebRtcInitialized();
        startLocalAudio();
        initPersistentLocalVideoTrack();

        boolean effectiveTalking = localMicEnabled && !localServerMuted;
        transport.sendVoicePacket(
                profile.profileId,
                V1CtsPeerDeviceState.builder()
                        .webcam(localWebcamEnabled)
                        .audio(localMicEnabled)
                        .talking(effectiveTalking)
                        .build()
        );

        V1SharedRoom room = state.findRoom(activeVoiceRoomId);
        if (room != null) {
            syncPeersFromRoom(room);
        }
        notifyListeners();
    }

    private static void setSpeakerphoneCompat(@NonNull AudioManager am, boolean on) {
        return; // TEST
       /*  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!on) {
                am.clearCommunicationDevice();
                return;
            }
            AudioDeviceInfo builtinSpeaker = null;
            for (AudioDeviceInfo device : am.getAvailableCommunicationDevices()) {
                int type = device.getType();
                if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    builtinSpeaker = device;
                } else if (type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    am.clearCommunicationDevice();
                    return;
                }
            }
            if (builtinSpeaker != null) {
                am.setCommunicationDevice(builtinSpeaker);
            }
        } else {
            setLegacySpeakerphone(am, on);
        }*/
    }


    @SuppressWarnings("deprecation")
    private static void setLegacySpeakerphone(@NonNull AudioManager am, boolean on) {
        am.setSpeakerphoneOn(on);
    }

    private void handleSessionEnded(Profile sourceProfile) {
        setOverlayVisible(false);
        teardownInternal();
        notifyListeners();
    }
    private void syncPeersFromRoom(V1SharedRoom room) {
        Set<PeerId> currentRemotePeers = new HashSet<>();
        for (PeerId pid : room.peers()) {
            if (!pid.equals(localPeerId)) {
                currentRemotePeers.add(pid);
                peerStates.computeIfAbsent(pid, PeerMediaState::new);
                ensurePeerConnection(pid);
            }
        }
        for (PeerId existing : new ArrayList<>(peerConnections.keySet())) {
            if (!currentRemotePeers.contains(existing)) {
                removePeer(existing);
            }
        }
    }
    private void removePeer(PeerId remotePeerId) {
        PeerMediaState pms = peerStates.remove(remotePeerId);
        if (pms != null) {
            pms.mainVideoTrack = null;
            pms.slidesVideoTrack = null;
            pms.remoteAudioTrack = null;
        }
        PeerSession removed = peerConnections.remove(remotePeerId);
        if (removed != null) {
            try {
                removed.pc.close();
                removed.pc.dispose();
            } catch (Exception ignored) {}
        }

        if (remotePeerId.equals(lastSpokenPeerId)) {
            lastSpokenPeerId = null;
        }
        if (remotePeerId.equals(lastWebcamSpeakerPeerId)) {
            lastWebcamSpeakerPeerId = null;
        }
    }
    private void applySuppressFlags(@NonNull ProfileId profileId) {
        SessionState st = transport.getSessionState(profileId);
        localServerMuted = st.myUserId != null && suppressedUsers.contains(st.myUserId);
        if (localAudioTrack != null) {
            localAudioTrack.setEnabled(localMicEnabled && !localServerMuted);
        }
        for (PeerMediaState pms : peerStates.values()) {
            V1SharedUser user = st.findUserByPeer(pms.peerId);
            boolean suppressed = user != null && suppressedUsers.contains(user.id());
            if (pms.remoteAudioTrack != null) {
                pms.remoteAudioTrack.setEnabled(!suppressed);
            }
        }
    }
    private synchronized void ensureWebRtcInitialized() {
        if (factory != null) {
            return;
        }
        synchronized (WEBRTC_INIT_LOCK) {
            if (!webRtcGlobalsInitialized) {
                PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(appContext)
                                .createInitializationOptions()
                );
                webRtcGlobalsInitialized = true;
            }
        }
        if (rootEglBase == null) {
            rootEglBase = EglBase.create();
        }
        EglBase.Context eglCtx = rootEglBase.getEglBaseContext();
        factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(eglCtx, true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglCtx))
                .createPeerConnectionFactory();
    }

    private void ensurePeerConnection(PeerId remotePeerId) {
        if (factory == null ||localPeerId == null) {
            return;
        }
        if (peerConnections.containsKey(remotePeerId)) {
            Log.d("RebuttalVoice", "ensurePeerConnection skipped: already exists for remote=" + remotePeerId);
            return;
        }
        boolean isImpolite = localPeerId.toString().compareTo(remotePeerId.toString()) > 0;
List<String> stun = List.of("stun:stun1.l.google.com:19302","stun:stun4.l.google.com:19302");
        List<PeerConnection.IceServer> iceServers = List.of(
                PeerConnection.IceServer.builder(stun).createIceServer()
        );
        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        PeerSession[] holder = new PeerSession[1];
        PeerConnection pc = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override
            public void onSignalingChange(PeerConnection.SignalingState state) {}
            @Override
            public void onIceConnectionChange(PeerConnection.IceConnectionState state) {}
            @Override
            public void onIceConnectionReceivingChange(boolean b) {}
            @Override
            public void onIceGatheringChange(PeerConnection.IceGatheringState state) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) {
                    sendIceCandidate(remotePeerId, "", null, null);
                }
            }
            @Override
            public void onIceCandidate(IceCandidate candidate) {
                sendIceCandidate(remotePeerId, candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex);
            }
            @Override
            public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
            @Override
            public void onAddStream(MediaStream stream) {}
            @Override
            public void onRemoveStream(MediaStream stream) {}
            @Override
            public void onDataChannel(DataChannel dc) {}
            @Override
            public void onRenegotiationNeeded() {}
            @Override
            public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {}

            @Override
            public void onTrack(RtpTransceiver transceiver) {
                if (transceiver == null || transceiver.getReceiver() == null) {
                    return;
                }
                MediaStreamTrack track = transceiver.getReceiver().track();
                PeerMediaState pms = peerStates.computeIfAbsent(remotePeerId, PeerMediaState::new);
                if (track instanceof AudioTrack at) {
                    pms.remoteAudioTrack = at;
                    ProfileId profileId = activeProfileId;
                    if (profileId != null) {
                        applySuppressFlags(profileId);
                    }
                } else if (track instanceof VideoTrack vt) {
                    PeerSession ps = holder[0];
                    String mid = transceiver.getMid();
                    String role = (ps != null && mid != null) ? ps.midToRole.get(mid) : null;
                    if ("slides".equals(role)) {
                        pms.slidesVideoTrack = vt;
                    } else if ("main".equals(role)) {
                        pms.mainVideoTrack = vt;
                    } else {
                        int videoIndex = 0;
                        if (ps != null) {
                            for (RtpTransceiver t : ps.pc.getTransceivers()) {
                                if (t.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                                    if (t == transceiver || t.getReceiver() == transceiver.getReceiver()) {
                                        break;
                                    }
                                    videoIndex++;
                                }
                            }
                        }
                        if (videoIndex == 0) {
                            pms.mainVideoTrack = vt;
                        } else if (videoIndex == 1) {
                            pms.slidesVideoTrack = vt;
                        }
                    }
                    notifyListeners();

                }
            }


        });
        if (pc == null) {
            Log.e("RebuttalVoice", "ensurePeerConnection aborted: createPeerConnection returned null for remote=" + remotePeerId);
            return;
        }
        PeerSession session = new PeerSession(remotePeerId, isImpolite, pc);
        holder[0] = session;
        peerConnections.put(remotePeerId, session);
        Log.i("RebuttalVoice", "ensurePeerConnection created remote=" + remotePeerId
                + " local=" + localPeerId
                + " isImpolite=" + isImpolite
                + " localAudioTrack=" + (localAudioTrack != null));
        if (isImpolite) {

            RtpTransceiver.RtpTransceiverInit init = new RtpTransceiver.RtpTransceiverInit(
                    RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
            RtpTransceiver audioTr = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, init);
            if (localAudioTrack != null) {
                audioTr.getSender().setTrack(localAudioTrack, false);
                audioTr.getSender().setStreams(List.of("rebuttal_stream"));
            }
            PeerMediaState pms = peerStates.computeIfAbsent(remotePeerId, PeerMediaState::new);
            if (audioTr.getReceiver().track() instanceof AudioTrack remoteAt) {
                pms.remoteAudioTrack = remoteAt;
            }

            RtpTransceiver mainVideoTr = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, init);
            if (localVideoTrack != null) {
                mainVideoTr.getSender().setTrack(localVideoTrack, false);
                mainVideoTr.getSender().setStreams(List.of("rebuttal_stream"));
            }
            if (mainVideoTr.getReceiver().track() instanceof VideoTrack remoteVt) {
                pms.mainVideoTrack = remoteVt;
            }

            createAndSendOffer(session);
        }

    }
    private void sendIceCandidate(@Nullable PeerId toPeer, @NonNull String candidate, @Nullable String sdpMid, @Nullable Integer sdpMLineIndex) {
        ProfileId profileId = activeProfileId;
        if (profileId == null || toPeer == null) {
            return;
        }
        JSONObject payload = new JSONObject();
        try {
            payload.put("candidate", candidate);
            payload.put("sdpMid", sdpMid == null ? JSONObject.NULL : sdpMid);
            payload.put("sdpMLineIndex", sdpMLineIndex == null ? JSONObject.NULL : sdpMLineIndex);
        } catch (Exception ignored) {}
        transport.sendVoicePacket(
                profileId,
                V1CtsPeerVideo.builder(toPeer, payload).build()
        );
    }
    private void handleIncomingPeerVideo(V1StcPeerVideo pv) {
        if (localPeerId != null && !pv.to().equals(localPeerId)) {
            return;
        }
        PeerId fromPeer = pv.from();
        peerStates.computeIfAbsent(fromPeer, PeerMediaState::new);
        ensurePeerConnection(fromPeer);
        PeerSession session = peerConnections.get(fromPeer);
        if (session == null) {
            return;
        }
        Object rawPayload = pv.payload();
        if (rawPayload instanceof String str) {
            if ("stream_on".equals(str)) {
                handleStreamOnRequest(session);
                notifyListeners();
            } else if ("stream_off".equals(str)) {
                detachSlidesTrackFromPeer(session);
                notifyListeners();
            }
            return;
        }
        JSONObject obj;
        if (rawPayload instanceof JSONObject jsonObj) {
            obj = jsonObj;
        } else if (rawPayload instanceof Map<?, ?> map) {
            obj = new JSONObject(map);
        } else {
            Log.w("RebuttalVoice", "handleIncomingPeerVideo: unexpected payload type="
                    + rawPayload.getClass().getName()
                    + " from=" + fromPeer);
            return;
        }

        if (obj.has("renegotiate")) {
            String role = obj.optString("renegotiate", "main");
            if (session.isImpolite) {
                if ("slides".equals(role) && countVideoTransceivers(session.pc) < 2) {
                    session.pc.addTransceiver(
                            MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                            new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
                    );
                }
                createAndSendOffer(session);
            }
            return;
        }
        if (obj.has("candidate")) {
            String candStr = obj.optString("candidate", "");
            if (candStr.isEmpty()) {
                return;
            }
            String sdpMid = obj.isNull("sdpMid") ? null : obj.optString("sdpMid");
            int sdpMLineIndex = obj.optInt("sdpMLineIndex", 0);
            IceCandidate ice = new IceCandidate(sdpMid, sdpMLineIndex, candStr);
            if (!session.remoteDescriptionSet) {
                session.pendingIce.add(ice);
            } else {
                session.pc.addIceCandidate(ice);
            }
            return;
        }
        String sdpType = obj.optString("type", "");
        String sdpText = obj.optString("sdp", "");
        if ("offer".equals(sdpType)) {
            boolean glare = session.makingOffer
                    || session.pc.signalingState() != PeerConnection.SignalingState.STABLE;
            if (glare && session.isImpolite) {
                return;
            }
            parseSdpContentRoles(sdpText, session.midToRole);
            SessionDescription remoteOffer = new SessionDescription(SessionDescription.Type.OFFER, sdpText);
            Runnable applyOffer = () -> session.pc.setRemoteDescription(new SimpleSdpObserver() {
                @Override
                public void onSetSuccess() {
                    session.remoteDescriptionSet = true;
                    drainPendingIce(session);
                    bindLocalTracksToTransceivers(session);
                    session.pc.createAnswer(new SimpleSdpObserver() {
                        @Override
                        public void onCreateSuccess(SessionDescription answer) {
                            session.pc.setLocalDescription(new SimpleSdpObserver() {
                                @Override
                                public void onSetSuccess() {
                                    ProfileId profileId = activeProfileId;
                                    if (profileId == null) {
                                        return;
                                    }
                                    String rawSdp = answer.description != null ? answer.description : "";
                                    String taggedSdp = tagVideoSections(rawSdp);
                                    JSONObject reply = new JSONObject();
                                    try {
                                        reply.put("type", "answer");
                                        reply.put("sdp", taggedSdp != null ? taggedSdp : rawSdp);
                                    } catch (Exception ignored) {}
                                    transport.sendVoicePacket(
                                            profileId,
                                            V1CtsPeerVideo.builder(fromPeer, reply).build()
                                    );
                                }
                                @Override
                                public void onSetFailure(String err) {
                                    Log.e("RebuttalVoice", "setLocalDescription(answer) failed for " + fromPeer + ": " + err);
                                }
                            }, answer);
                        }
                        @Override
                        public void onCreateFailure(String err) {
                            Log.e("RebuttalVoice", "createAnswer failed for " + fromPeer + ": " + err);
                        }
                    }, new MediaConstraints());
                }
            }, remoteOffer);
            if (glare) {
                session.pc.setLocalDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        applyOffer.run();
                    }
                }, new SessionDescription(SessionDescription.Type.ROLLBACK, ""));
            } else {
                applyOffer.run();
            }
        } else if ("answer".equals(sdpType)) {
            parseSdpContentRoles(sdpText, session.midToRole);
            SessionDescription remoteAnswer = new SessionDescription(SessionDescription.Type.ANSWER, sdpText);
            session.pc.setRemoteDescription(new SimpleSdpObserver() {
                @Override
                public void onSetSuccess() {
                    session.remoteDescriptionSet = true;
                    drainPendingIce(session);
                }
            }, remoteAnswer);
        }


    }
    private static void parseSdpContentRoles(String sdp, Map<String, String> outMidToRole) {
        if (sdp == null) {
            return;
        }
        String currentMid = null;
        boolean inVideo = false;
        for (String rawLine : sdp.split("\\r?\\n")) {
            if (rawLine.startsWith("m=")) {
                inVideo = rawLine.startsWith("m=video");
                currentMid = null;
            } else if (inVideo && rawLine.startsWith("a=mid:")) {
                currentMid = rawLine.substring(6).trim();
            } else if (inVideo && currentMid != null && rawLine.startsWith("a=content:")) {
                outMidToRole.put(currentMid, rawLine.substring(10).trim());
            }
        }
    }
    private static void drainPendingIce(PeerSession session) {
        for (IceCandidate c : session.pendingIce) {
            session.pc.addIceCandidate(c);
        }
        session.pendingIce.clear();
    }

    private void initPersistentLocalVideoTrack() {
        PeerConnectionFactory pcf = factory;
        EglBase egl = rootEglBase;
        if (pcf == null || egl == null || localVideoTrack != null) {
            return;
        }
        SurfaceTextureHelper helper = SurfaceTextureHelper.create("RebuttalCapture", egl.getEglBaseContext());
        VideoSource videoSource = pcf.createVideoSource(false);
        if (helper == null || videoSource == null) {
            if (helper != null) {
                helper.dispose();
            }
            if (videoSource != null) {
                videoSource.dispose();
            }
            return;
        }
        surfaceTextureHelper = helper;
        localVideoSource = videoSource;

        ClientPreferences prefs = new ClientPreferences(appContext);
        boolean blurOn = prefs.isBlurBackground();
        boolean hwBlur = prefs.isHardwareBlur();
        BackgroundBlurSW swBlur = new BackgroundBlurSW(blurOn && !hwBlur);
        BackgroundBlurGL glBlur = new BackgroundBlurGL(
                helper,
                blurOn && hwBlur,
                swBlur,
                () -> mainHandler.post(() -> {
                    ClientPreferences p = new ClientPreferences(appContext);
                    p.setHardwareBlur(false);
                    updateBlurSettings(p.isBlurBackground(), false);
                })
        );
        cpuBlurProcessor = swBlur;
        glBlurProcessor = glBlur;

        videoSource.setVideoProcessor(hwBlur ? glBlur : swBlur);
        VideoTrack track = pcf.createVideoTrack("rebuttal_video_main", videoSource);
        if (track != null) {
            track.setEnabled(localWebcamEnabled);
            localVideoTrack = track;
        }
    }
    @Nullable
    private static String tagVideoSections(String sdp) {
        if (sdp == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        int videoIndex = -1;
        boolean sectionHasContent = false;
        String pendingMid = null;
        for (String line : sdp.split("\\r?\\n")) {
            if (line.startsWith("m=")) {
                if (pendingMid != null && !sectionHasContent && (videoIndex == 0 || videoIndex == 1)) {
                    out.append(videoIndex == 0 ? "a=content:main\r\n" : "a=content:slides\r\n");
                }
                pendingMid = null;
                sectionHasContent = false;
                if (line.startsWith("m=video")) {
                    videoIndex++;
                }
            } else if (line.startsWith("a=mid:")) {
                pendingMid = line;
            } else if (line.startsWith("a=content:")) {
                sectionHasContent = true;
            }
            out.append(line).append("\r\n");
        }
        if (pendingMid != null && !sectionHasContent && (videoIndex == 0 || videoIndex == 1)) {
            out.append(videoIndex == 0 ? "a=content:main\r\n" : "a=content:slides\r\n");
        }
        return out.toString();
    }
    private void releasePersistentLocalVideo() {
        stopCameraCapture();
        VideoTrack trackToDispose = localVideoTrack;
        localVideoTrack = null;
        if (trackToDispose != null) {
            try { trackToDispose.dispose(); } catch (Exception ignored) {}
        }
        if (localVideoSource != null) {
            try { localVideoSource.setVideoProcessor(null); } catch (Exception ignored) {}
            try { localVideoSource.dispose(); } catch (Exception ignored) {}
            localVideoSource = null;
        }
        if (cpuBlurProcessor != null) {
            try { cpuBlurProcessor.release(); } catch (Exception ignored) {}
            cpuBlurProcessor = null;
        }
        if (glBlurProcessor != null) {
            try { glBlurProcessor.release(); } catch (Exception ignored) {}
            glBlurProcessor = null;
        }
        if (surfaceTextureHelper != null) {
            try { surfaceTextureHelper.dispose(); } catch (Exception ignored) {}
            surfaceTextureHelper = null;
        }
    }

    private void startLocalAudio() {
        if (factory == null) {
            return;
        }
        if (localAudioTrack != null) {
            localAudioTrack.setEnabled(localMicEnabled && !localServerMuted);
            return;
        }
        if (ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ClientPreferences prefs = new ClientPreferences(appContext);
        String aec = Boolean.toString(prefs.isEchoCancellation());
        String ns = Boolean.toString(prefs.isNoiseSuppression());

        MediaConstraints audioConstraints = new MediaConstraints();
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation", aec));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation2", aec));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googDAEchoCancellation", aec));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", ns));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression2", ns));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "true"));
        audioConstraints.mandatory.add(new MediaConstraints.KeyValuePair("googHighpassFilter", "true"));

        localAudioSource = factory.createAudioSource(audioConstraints);
        localAudioTrack = factory.createAudioTrack("rebuttal_audio", localAudioSource);
        localAudioTrack.setEnabled(localMicEnabled && !localServerMuted);
    }
    private void handleStreamOnRequest(PeerSession session) {
        if (localSlidesVideoTrack == null) {
            return;
        }
        RtpTransceiver slidesTr = getVideoTransceiverAt(session.pc, 1);
        if (slidesTr != null) {
            slidesTr.getSender().setTrack(localSlidesVideoTrack, false);
            slidesTr.getSender().setStreams(List.of("rebuttal_stream"));
            if (slidesTr.getDirection() == RtpTransceiver.RtpTransceiverDirection.INACTIVE
                    || slidesTr.getDirection() == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY) {
                slidesTr.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
                if (session.isImpolite) {
                    createAndSendOffer(session);
                } else {
                    ProfileId profileId = activeProfileId;
                    if (profileId != null) {
                        JSONObject reneg = new JSONObject();
                        try {
                            reneg.put("renegotiate", "slides");
                        } catch (Exception ignored) {}
                        transport.sendVoicePacket(
                                profileId,
                                V1CtsPeerVideo.builder(session.remotePeerId, reneg).build()
                        );
                    }

                }
            }
        } else if (session.isImpolite) {
            RtpTransceiver newSlidesTr = session.pc.addTransceiver(
                    MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                    new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
            );
            newSlidesTr.getSender().setTrack(localSlidesVideoTrack, false);
            newSlidesTr.getSender().setStreams(List.of("rebuttal_stream"));
            createAndSendOffer(session);
        } else {
            ProfileId profileId = activeProfileId;
            if (profileId != null) {
                JSONObject reneg = new JSONObject();
                try {
                    reneg.put("renegotiate", "slides");
                } catch (Exception ignored) {}
                transport.sendVoicePacket(
                        profileId,
                        V1CtsPeerVideo.builder(session.remotePeerId, reneg).build()
                );
            }

        }
    }
    private static void detachSlidesTrackFromPeer(PeerSession session) {
        RtpTransceiver slidesTr = getVideoTransceiverAt(session.pc, 1);
        if (slidesTr != null) {
            slidesTr.getSender().setTrack(null, false);
        }
    }
    private void bindLocalTracksToTransceivers(PeerSession session) {
        int videoIdx = 0;
        for (RtpTransceiver tr : session.pc.getTransceivers()) {
            if (tr.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) {
                tr.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
                if (localAudioTrack != null) {
                    tr.getSender().setTrack(localAudioTrack, false);
                    tr.getSender().setStreams(List.of("rebuttal_stream"));
                }
            } else if (tr.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                if (videoIdx == 0) {
                    tr.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
                    if (localVideoTrack != null) {
                        tr.getSender().setTrack(localVideoTrack, false);
                        tr.getSender().setStreams(List.of("rebuttal_stream"));
                    }
                } else if (videoIdx == 1) {
                    tr.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
                    if (localSlidesVideoTrack != null) {
                        tr.getSender().setTrack(localSlidesVideoTrack, false);
                        tr.getSender().setStreams(List.of("rebuttal_stream"));
                    }
                }
                videoIdx++;
            }

        }
    }
    private static int countVideoTransceivers(PeerConnection pc) {
        int count = 0;
        for (RtpTransceiver tr : pc.getTransceivers()) {
            if (tr.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                count++;
            }
        }
        return count;
    }

    @Nullable
    private static RtpTransceiver getVideoTransceiverAt(PeerConnection pc, int targetVideoIndex) {
        int videoIdx = 0;
        for (RtpTransceiver tr : pc.getTransceivers()) {
            if (tr.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                if (videoIdx == targetVideoIndex) {
                    return tr;
                }
                videoIdx++;
            }
        }
        return null;
    }
    public void addListener(VoiceStateListener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(VoiceStateListener listener) {
        listeners.remove(listener);
    }

    @Nullable
    public EglBase.Context getSharedEglContext() {
        ensureWebRtcInitialized();
        return rootEglBase != null ? rootEglBase.getEglBaseContext() : null;
    }
    @Nullable
    public PeerId resolveOverlayTargetPeerId() {
        if (lastWebcamSpeakerPeerId != null) {
            PeerMediaState pms = peerStates.get(lastWebcamSpeakerPeerId);
            if (pms != null && pms.webcam) {
                return lastWebcamSpeakerPeerId;
            }
        }
        for (PeerMediaState pms : peerStates.values()) {
            if (pms.webcam) {
                return pms.peerId;
            }
        }
        if (lastSpokenPeerId != null && peerStates.containsKey(lastSpokenPeerId)) {
            return lastSpokenPeerId;
        }
        for (PeerMediaState pms : peerStates.values()) {
            return pms.peerId;
        }
        return null;
    }

    @Nullable
    public PeerMediaState getPeerMediaState(PeerId peerId) {
        return peerId != null ? peerStates.get(peerId) : null;
    }

    private void setOverlayVisible(boolean visible) {
        boolean inRoom = isInVoiceRoom();
        boolean canDraw = Settings.canDrawOverlays(appContext);
        Log.i("Overlay", "setOverlayVisible visible=" + visible + " isInVoiceRoom=" + inRoom + " canDrawOverlays=" + canDraw);
        if (!visible || !inRoom) {
            try {
                appContext.stopService(new Intent(appContext, VoiceOverlayService.class));
            } catch (Exception ignored) {}
            return;
        }
        if (canDraw) {
            try {
                appContext.startService(new Intent(appContext, VoiceOverlayService.class));
            } catch (Exception e) {
                Log.w("Overlay", "Unable to start VoiceOverlayService", e);
            }
        }
    }

    public synchronized void setWatchingLivestream(PeerId broadcasterPeerId, boolean watch) {
        if (!isSessionJoined() || activeProfileId == null || broadcasterPeerId == null) {
            return;
        }
        PeerMediaState pms = peerStates.get(broadcasterPeerId);
        if (pms == null) {
            return;
        }
        pms.watchingLivestream = watch;
        sendPeerVideoCommand(broadcasterPeerId, watch ? "stream_on" : "stream_off");
        notifyListeners();
    }
}