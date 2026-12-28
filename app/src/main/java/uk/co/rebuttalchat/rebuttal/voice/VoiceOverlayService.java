package uk.co.rebuttalchat.rebuttal.voice;

import android.Manifest;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;

import org.webrtc.EglBase;
import org.webrtc.RendererCommon;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoTrack;

import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.activities.MainActivity;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;
import uk.co.rebuttalchat.rebuttal.ui.AppViewportState;
import uk.co.rebuttalchat.rebuttal.ui.SurfaceKind;
import uk.co.rebuttalchat.rebuttal.ui.ViewportListener;

public class VoiceOverlayService extends Service implements VoiceStateListener, ViewportListener {
    private static final String TAG = "VoiceOverlayService";
    private static final String VIEWPORT_SURFACE_KEY = "voice_overlay";

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private View rootContainer;
    private SurfaceViewRenderer remoteVideoRenderer;
    private ImageView avatarView;
    private TextView nameBadge;

    private FrameLayout selfPane;
    private SurfaceViewRenderer selfVideoRenderer;
    private boolean selfRendererInitialized = false;
    @Nullable private VideoTrack attachedSelfTrack;

    private ImageButton btnOverlayMic;
    private ImageButton btnOverlayCam;
    private ImageButton btnOverlaySwitchCam;

    private VoiceSessionManager voiceManager;
    private SessionRepository repo;
    private boolean remoteRendererInitialized = false;
    @Nullable private VideoTrack attachedRemoteTrack;

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        if (!Settings.canDrawOverlays(this)) {
            Log.e(TAG, "Cannot start. not permitted");
            stopSelf();
            return;
        }
        voiceManager = VoiceSessionManager.getInstance(this);
        repo = SessionRepository.getInstance(this);
        if (!voiceManager.isInVoiceRoom()) {
            Log.e(TAG, "Started but not in a room");
            stopSelf();
            return;
        }

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Resources res = getResources();
        int cardWidthPx = res.getDimensionPixelSize(R.dimen.voice_overlay_remote_width);
        int totalHeightPx = res.getDimensionPixelSize(R.dimen.voice_overlay_card_height)
                + res.getDimensionPixelSize(R.dimen.voice_overlay_controls_margin_top)
                + res.getDimensionPixelSize(R.dimen.voice_overlay_controls_height);

        layoutParams = new WindowManager.LayoutParams(
                cardWidthPx,
                totalHeightPx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        layoutParams.gravity = Gravity.TOP | Gravity.START;
        layoutParams.x = res.getDimensionPixelOffset(R.dimen.voice_overlay_initial_x);
        layoutParams.y = res.getDimensionPixelOffset(R.dimen.voice_overlay_initial_y);

        ThemeManager.apply(this);
        inflateAndBindOverlay();
        windowManager.addView(rootContainer, layoutParams);

        voiceManager.addListener(this);
        AppViewportState.getInstance().addListener(this);
        refreshContent();
    }

    private void inflateAndBindOverlay() {
        rootContainer = LayoutInflater.from(this).inflate(R.layout.overlay_voice_pip, null);

        remoteVideoRenderer = rootContainer.findViewById(R.id.overlay_remote_video);
        remoteVideoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
        remoteVideoRenderer.setZOrderMediaOverlay(true);

        avatarView = rootContainer.findViewById(R.id.overlay_remote_avatar);
        nameBadge = rootContainer.findViewById(R.id.overlay_name_badge);

        selfPane = rootContainer.findViewById(R.id.overlay_self_pane);
        selfVideoRenderer = rootContainer.findViewById(R.id.overlay_self_video);
        selfVideoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
        selfVideoRenderer.setZOrderMediaOverlay(true);
        selfVideoRenderer.setMirror(true);

        btnOverlayMic = rootContainer.findViewById(R.id.btn_overlay_mic);
        btnOverlayMic.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                returnToVoiceRoom();
                return;
            }
            voiceManager.toggleMic();
        });

        btnOverlayCam = rootContainer.findViewById(R.id.btn_overlay_cam);
        btnOverlayCam.setOnClickListener(v -> {
            if (!voiceManager.isLocalWebcamEnabled()
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                returnToVoiceRoom();
                return;
            }
            voiceManager.toggleWebcam();
        });

        btnOverlaySwitchCam = rootContainer.findViewById(R.id.btn_overlay_switch_cam);
        btnOverlaySwitchCam.setOnClickListener(v -> voiceManager.switchCamera());

        ImageButton btnOverlayLeave = rootContainer.findViewById(R.id.btn_overlay_leave);
        btnOverlayLeave.setOnClickListener(v -> {
            ProfileId activePid = voiceManager.getActiveProfileId();
            if (activePid != null) {
                repo.dispatch(new SessionAction.LeaveRoom(activePid));
            }
        });

        View cardsRow = rootContainer.findViewById(R.id.overlay_cards_row);
        cardsRow.setOnTouchListener(new OverlayDragTouchListener(
                this, windowManager, layoutParams, rootContainer, handler, this::returnToVoiceRoom
        ));
    }

    private void returnToVoiceRoom() {
        ProfileId profileId = voiceManager.getActiveProfileId();
        RoomId roomId = voiceManager.getActiveVoiceRoomId();
        if (profileId == null || roomId == null) {
            return;
        }
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_PROFILE_ID, profileId.value())
                .putExtra(MainActivity.EXTRA_ROOM_ID, roomId.value());
        startActivity(intent);
    }

    @Override
    public void onViewportChanged() {
        handler.post(this::refreshContent);
    }

    @Override
    public void onVoiceSessionChanged() {
        handler.post(() -> {
            if (!voiceManager.isInVoiceRoom()) {
                stopSelf();
                return;
            }
            refreshContent();
        });
    }

    private void updateOverlayControls() {
        if (btnOverlayMic == null || btnOverlayCam == null || btnOverlaySwitchCam == null) {
            return;
        }
        boolean serverMuted = voiceManager.isLocalServerMuted();
        boolean micOn = voiceManager.isLocalMicEnabled() && !serverMuted;
        btnOverlayMic.setImageResource(micOn ? R.drawable.ic_mic_on : R.drawable.ic_mic_off);
        btnOverlayMic.setContentDescription(serverMuted
                ? getString(R.string.server_muted)
                : (micOn ? getString(R.string.mute) : getString(R.string.unmute)));
        btnOverlayMic.setEnabled(!serverMuted);
        btnOverlayMic.setAlpha(serverMuted ? 0.45f : 1.0f);

        boolean camOn = voiceManager.isLocalWebcamEnabled();
        btnOverlayCam.setImageResource(camOn ? R.drawable.ic_cam_on : R.drawable.ic_cam_off);
        btnOverlayCam.setContentDescription(camOn
                ? getString(R.string.cam_on)
                : getString(R.string.cam_off));
        btnOverlaySwitchCam.setVisibility(camOn ? View.VISIBLE : View.GONE);
    }

    private void updateSelfCameraPane() {
        updateOverlayControls();
        if (selfPane == null || windowManager == null || layoutParams == null) {
            return;
        }
        VideoTrack localTrack = voiceManager.isLocalWebcamEnabled() ? voiceManager.getLocalVideoTrack() : null;
        boolean showSelf = localTrack != null;

        Resources res = getResources();
        int remoteW = res.getDimensionPixelSize(R.dimen.voice_overlay_remote_width);
        int targetWindowWidth = showSelf
                ? remoteW + res.getDimensionPixelSize(R.dimen.voice_overlay_card_gap)
                + res.getDimensionPixelSize(R.dimen.voice_overlay_self_width)
                : remoteW;
        if (layoutParams.width != targetWindowWidth) {
            layoutParams.width = targetWindowWidth;
            try {
                windowManager.updateViewLayout(rootContainer, layoutParams);
            } catch (Exception ignored) {
            }
        }
        if (showSelf) {
            selfRendererInitialized = ensureRendererInitialized(selfVideoRenderer, selfRendererInitialized);
            if (selfVideoRenderer != null) {
                boolean flipMirror = new ClientPreferences(this).isFlipCamera();
                selfVideoRenderer.setMirror(voiceManager.isUsingFrontCamera() ^ flipMirror);
            }
            selfPane.setVisibility(View.VISIBLE);
            if (attachedSelfTrack != localTrack && selfRendererInitialized) {
                detachSelfVideoTrack();
                attachedSelfTrack = attachTrack(localTrack, selfVideoRenderer);
            }
        } else {
            detachSelfVideoTrack();
            selfPane.setVisibility(View.GONE);
        }
    }
    private void refreshContent() {
        if (rootContainer == null) {
            return;
        }
        ProfileId profileId = voiceManager.getActiveProfileId();
        RoomId roomId = voiceManager.getActiveVoiceRoomId();
        if (profileId == null || roomId == null) {
            AppViewportState.getInstance().clearSurface(VIEWPORT_SURFACE_KEY);
            return;
        }
        if (AppViewportState.getInstance().isRoomDisplayedInActivity(profileId, roomId)) {
            AppViewportState.getInstance().clearSurface(VIEWPORT_SURFACE_KEY);
            detachRemoteVideoTrack();
            detachSelfVideoTrack();
            rootContainer.setVisibility(View.GONE);
            return;
        }
        AppViewportState.getInstance().setSurfaceRoom(
                VIEWPORT_SURFACE_KEY, SurfaceKind.OVERLAY, profileId, roomId
        );
        rootContainer.setVisibility(View.VISIBLE);
        updateSelfCameraPane();
        Profile profile = repo.findProfile(profileId);
        SessionState state = repo.getSessionState(profileId);
        PeerId targetPeerId = voiceManager.resolveOverlayTargetPeerId();
        if (targetPeerId == null) {
            detachRemoteVideoTrack();
            remoteVideoRenderer.setVisibility(View.GONE);
            avatarView.setVisibility(View.VISIBLE);
            avatarView.setImageResource(R.drawable.ic_launcher_foreground);
            nameBadge.setText(R.string.in_voice);
            return;
        }
        V1SharedUser user = state.findUserByPeer(targetPeerId);
        nameBadge.setText(user != null ? user.name() : getString(R.string.peer));
        PeerMediaState pms = voiceManager.getPeerMediaState(targetPeerId);
        VideoTrack track = (pms != null && pms.webcam) ? pms.mainVideoTrack : null;
        if (track != null) {
            remoteRendererInitialized = ensureRendererInitialized(remoteVideoRenderer, remoteRendererInitialized);
            avatarView.setVisibility(View.GONE);
            remoteVideoRenderer.setVisibility(View.VISIBLE);
            if (attachedRemoteTrack != track && remoteRendererInitialized) {
                detachRemoteVideoTrack();
                attachedRemoteTrack = attachTrack(track, remoteVideoRenderer);
            }
        } else {
            detachRemoteVideoTrack();
            remoteVideoRenderer.setVisibility(View.GONE);
            avatarView.setVisibility(View.VISIBLE);
            String avatar = user != null ? user.avatarOrNull() : null;
            String avatarUrl = (profile != null && avatar != null && !avatar.isEmpty())
                    ? ProfileCache.resolveServerUrl(profile, avatar)
                    : null;
            if (avatarUrl != null && !avatarUrl.isEmpty()) {
                Glide.with(this)
                        .load(avatarUrl)
                        .circleCrop()
                        .placeholder(R.drawable.ic_launcher_foreground)
                        .into(avatarView);
            } else {
                avatarView.setImageResource(R.drawable.ic_launcher_foreground);
            }
        }
    }
    private boolean ensureRendererInitialized(@Nullable SurfaceViewRenderer renderer, boolean alreadyInitialized) {
        if (alreadyInitialized || renderer == null) {
            return alreadyInitialized;
        }
        EglBase.Context eglContext = voiceManager.getSharedEglContext();
        if (eglContext != null) {
            renderer.init(eglContext, null);
            return true;
        }
        return false;
    }
    @Nullable
    private static VideoTrack attachTrack(@NonNull VideoTrack track, @NonNull SurfaceViewRenderer renderer) {
        try {
            track.addSink(renderer);
            return track;
        } catch (IllegalStateException ignored) {
            return null;
        }
    }
    private void detachRemoteVideoTrack() {
        if (attachedRemoteTrack != null && remoteVideoRenderer != null) {
            try {
                attachedRemoteTrack.removeSink(remoteVideoRenderer);
            } catch (Exception ignored) {
            }
            attachedRemoteTrack = null;
        }
    }
    private void detachSelfVideoTrack() {
        if (attachedSelfTrack != null && selfVideoRenderer != null) {
            try {
                attachedSelfTrack.removeSink(selfVideoRenderer);
            } catch (Exception ignored) {
            }
            attachedSelfTrack = null;
        }
    }
    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        AppViewportState.getInstance().removeListener(this);
        AppViewportState.getInstance().clearSurface(VIEWPORT_SURFACE_KEY);
        if (voiceManager != null) {
            voiceManager.removeListener(this);
        }
        detachRemoteVideoTrack();
        detachSelfVideoTrack();
        if (remoteRendererInitialized && remoteVideoRenderer != null) {
            try {
                remoteVideoRenderer.release();
            } catch (Exception ignored) {
            }
            remoteRendererInitialized = false;
        }
        if (selfRendererInitialized && selfVideoRenderer != null) {
            try {
                selfVideoRenderer.release();
            } catch (Exception ignored) {
            }
            selfRendererInitialized = false;
        }
        if (windowManager != null && rootContainer != null) {
            try {
                windowManager.removeView(rootContainer);
            } catch (Exception ignored) {
            }
            rootContainer = null;
        }
        super.onDestroy();
    }
    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}