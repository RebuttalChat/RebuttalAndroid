package uk.co.rebuttalchat.rebuttal.voice;


import android.Manifest;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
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
    private static final String VIEWPORT_SURFACE_KEY = "voice_overlay";
    public static final String EXTRA_VOICE_PROFILE_ID = "extra_voice_profile_id";
    public static final String EXTRA_VOICE_ROOM_ID = "extra_voice_room_id";

    private static final int REMOTE_CARD_WIDTH_DP = 148;
    private static final int SELF_CARD_WIDTH_DP = 120;
    private static final int CARD_GAP_DP = 6;
    private static final int CARD_HEIGHT_DP = 180;
    private static final int CONTROLS_HEIGHT_DP = 40;
    private static final int CONTROLS_TOP_MARGIN_DP = 6;

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private LinearLayout rootContainer;
    private SurfaceViewRenderer videoRenderer;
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
    private boolean rendererInitialized = false;
    @Nullable private VideoTrack attachedTrack;


    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        if (!Settings.canDrawOverlays(this)) {
            Log.e("Overlay", "Cannot start. not permitted");
            stopSelf();
            return;
        }
        voiceManager = VoiceSessionManager.getInstance(this);
        repo = SessionRepository.getInstance(this);
        if (!voiceManager.isInVoiceRoom()) {
            Log.e("Overlay", "Started but not in a room");
            stopSelf();
            return;
        }
        Log.i("Overlay", "Started");
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        int cardWidthPx = dp(REMOTE_CARD_WIDTH_DP);
        int cardHeightPx = dp(CARD_HEIGHT_DP);
        int totalHeightPx = cardHeightPx + dp(CONTROLS_TOP_MARGIN_DP + CONTROLS_HEIGHT_DP);

        layoutParams = new WindowManager.LayoutParams(
                cardWidthPx,
                totalHeightPx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        layoutParams.gravity = Gravity.TOP | Gravity.START;
        layoutParams.x = dp(16);
        layoutParams.y = dp(120);

        ThemeManager.apply(this);
        buildOverlayView(cardWidthPx, cardHeightPx);
        windowManager.addView(rootContainer, layoutParams);

        voiceManager.addListener(this);
        AppViewportState.getInstance().addListener(this);
        refreshContent();
    }

    private FrameLayout createCardFrame() {
        FrameLayout card = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE61C1B1F);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x55FFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setElevation(dp(8));
        return card;
    }

    private TextView createOverlayBadge(String initialText) {
        TextView badge = new TextView(this);
        badge.setText(initialText);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setSingleLine(true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundColor(0x88000000);
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        return badge;
    }

    private ImageButton createOverlayActionButton(
            @DrawableRes int iconRes,
            @StringRes int descRes,
            int fillColor
    ) {
        ImageButton btn = new ImageButton(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0x44FFFFFF);
        btn.setBackground(bg);
        btn.setImageResource(iconRes);
        btn.setColorFilter(Color.WHITE);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(8), dp(8), dp(8), dp(8));
        btn.setContentDescription(getString(descRes));
        return btn;
    }

    private void buildOverlayView(int widthPx, int heightPx) {
        rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout cardsRow = new LinearLayout(this);
        cardsRow.setOrientation(LinearLayout.HORIZONTAL);

        // Left pane: Remote active speaker webcam or avatar
        FrameLayout remotePane = createCardFrame();
        videoRenderer = new SurfaceViewRenderer(this);
        videoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
        videoRenderer.setZOrderMediaOverlay(true);
        videoRenderer.setVisibility(View.GONE);
        remotePane.addView(videoRenderer, new FrameLayout.LayoutParams(widthPx, heightPx));

        avatarView = new ImageView(this);
        avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int avatarSize = dp(72);
        FrameLayout.LayoutParams avatarLp = new FrameLayout.LayoutParams(avatarSize, avatarSize);
        avatarLp.gravity = Gravity.CENTER;
        avatarLp.bottomMargin = dp(12);
        remotePane.addView(avatarView, avatarLp);

        nameBadge = createOverlayBadge("In Voice");
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        badgeLp.gravity = Gravity.BOTTOM;
        remotePane.addView(nameBadge, badgeLp);
        cardsRow.addView(remotePane, new LinearLayout.LayoutParams(widthPx, heightPx));

        // Right pane: Local self webcam preview (visible only when local webcam is switched on)
        int selfWidthPx = dp(SELF_CARD_WIDTH_DP);
        selfPane = createCardFrame();
        selfPane.setVisibility(View.GONE);

        selfVideoRenderer = new SurfaceViewRenderer(this);
        selfVideoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
        selfVideoRenderer.setZOrderMediaOverlay(true);
        selfVideoRenderer.setMirror(true);
        selfPane.addView(selfVideoRenderer, new FrameLayout.LayoutParams(selfWidthPx, heightPx));

        TextView selfBadge = createOverlayBadge("You");
        FrameLayout.LayoutParams selfBadgeLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        selfBadgeLp.gravity = Gravity.BOTTOM;
        selfPane.addView(selfBadge, selfBadgeLp);

        LinearLayout.LayoutParams selfLp =
                new LinearLayout.LayoutParams(selfWidthPx, heightPx);
        selfLp.leftMargin = dp(CARD_GAP_DP);
        cardsRow.addView(selfPane, selfLp);

        rootContainer.addView(cardsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                heightPx
        ));

        // Bottom control bar: Mic, Cam, Switch Cam, Leave
        LinearLayout controlsBar = new LinearLayout(this);
        controlsBar.setOrientation(LinearLayout.HORIZONTAL);
        controlsBar.setGravity(Gravity.CENTER_VERTICAL);

        int btnHeightPx = dp(CONTROLS_HEIGHT_DP);
        int btnGapPx = dp(4);

        btnOverlayMic = createOverlayActionButton(R.drawable.ic_mic_on, R.string.mute, 0xE62B2930);
        btnOverlayMic.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                returnToVoiceRoom();
                return;
            }
            voiceManager.toggleMic();
        });
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(0, btnHeightPx, 1f);
        micLp.rightMargin = btnGapPx;
        controlsBar.addView(btnOverlayMic, micLp);

        btnOverlayCam = createOverlayActionButton(R.drawable.ic_cam_off, R.string.cam_off, 0xE62B2930);
        btnOverlayCam.setOnClickListener(v -> {
            if (!voiceManager.isLocalWebcamEnabled()
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                returnToVoiceRoom();
                return;
            }
            voiceManager.toggleWebcam();
        });
        LinearLayout.LayoutParams camLp = new LinearLayout.LayoutParams(0, btnHeightPx, 1f);
        camLp.rightMargin = btnGapPx;
        controlsBar.addView(btnOverlayCam, camLp);

        btnOverlaySwitchCam = createOverlayActionButton(R.drawable.ic_switch_camera, R.string.switch_camera, 0xE62B2930);
        btnOverlaySwitchCam.setVisibility(View.GONE);
        btnOverlaySwitchCam.setOnClickListener(v -> voiceManager.switchCamera());
        LinearLayout.LayoutParams switchLp = new LinearLayout.LayoutParams(0, btnHeightPx, 1f);
        switchLp.rightMargin = btnGapPx;
        controlsBar.addView(btnOverlaySwitchCam, switchLp);

        ImageButton btnOverlayLeave = createOverlayActionButton(R.drawable.ic_leave_call, R.string.leave, 0xE68C1D18);
        btnOverlayLeave.setOnClickListener(v -> {
            ProfileId activePid = voiceManager.getActiveProfileId();
            if (activePid!=null) {
                repo.dispatch(new SessionAction.LeaveRoom(activePid));
            }
        });
        LinearLayout.LayoutParams leaveLp = new LinearLayout.LayoutParams(0, btnHeightPx, 1f);
        controlsBar.addView(btnOverlayLeave, leaveLp);

        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                btnHeightPx
        );
        controlsLp.topMargin = dp(CONTROLS_TOP_MARGIN_DP);
        rootContainer.addView(controlsBar, controlsLp);

        attachDragAndLongPress(cardsRow);
    }

    private void attachDragAndLongPress(View target) {
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        final long longPressMs = ViewConfiguration.getLongPressTimeout();

        target.setOnTouchListener(new View.OnTouchListener() {
            int initialX;
            int initialY;
            float initialTouchX;
            float initialTouchY;
            boolean moved;
            final Runnable longPressTask = () -> {
                if (!moved) {
                    returnToVoiceRoom();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        initialX = layoutParams.x;
                        initialY = layoutParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        moved = false;
                        handler.removeCallbacks(longPressTask);
                        handler.postDelayed(longPressTask, longPressMs);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        int dx = Math.round(event.getRawX() - initialTouchX);
                        int dy = Math.round(event.getRawY() - initialTouchY);
                        if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                            moved = true;
                            handler.removeCallbacks(longPressTask);
                        }
                        layoutParams.x = initialX + dx;
                        layoutParams.y = initialY + dy;
                        if (windowManager != null && rootContainer != null) {
                            windowManager.updateViewLayout(rootContainer, layoutParams);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longPressTask);
                        return true;
                    }
                }
                return false;
            }
        });
    }

    private void returnToVoiceRoom() {
        ProfileId profileId = voiceManager.getActiveProfileId();
        RoomId roomId = voiceManager.getActiveVoiceRoomId();
        if (profileId == null || roomId == null) {
            stopSelf();
            return;
        }
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_VOICE_PROFILE_ID, profileId.toString())
                .putExtra(EXTRA_VOICE_ROOM_ID, roomId.toString());
        startActivity(intent);
        stopSelf();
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

        int targetWindowWidth = showSelf
                ? dp(REMOTE_CARD_WIDTH_DP + CARD_GAP_DP + SELF_CARD_WIDTH_DP)
                : dp(REMOTE_CARD_WIDTH_DP);
        if (layoutParams.width != targetWindowWidth) {
            layoutParams.width = targetWindowWidth;
            try {
                windowManager.updateViewLayout(rootContainer, layoutParams);
            } catch (Exception ignored) {}
        }

        if (showSelf) {
            if (!selfRendererInitialized && selfVideoRenderer != null) {
                EglBase.Context eglCtx = voiceManager.getSharedEglContext();
                if (eglCtx != null) {
                    selfVideoRenderer.init(eglCtx, null);
                    selfRendererInitialized = true;
                }
            }
            if (selfVideoRenderer != null) {
                boolean flipMirror = new ClientPreferences(this).isFlipCamera();
                selfVideoRenderer.setMirror(voiceManager.isUsingFrontCamera() ^ flipMirror);
            }
            selfPane.setVisibility(View.VISIBLE);
            if (attachedSelfTrack != localTrack && selfRendererInitialized) {
                detachSelfVideoTrack();
                try {
                    localTrack.addSink(selfVideoRenderer);
                    attachedSelfTrack = localTrack;
                } catch (IllegalStateException ignored) {
                    attachedSelfTrack = null;
                }
            }
        } else {
            detachSelfVideoTrack();
            selfPane.setVisibility(View.GONE);
        }
    }

    private void detachSelfVideoTrack() {
        if (attachedSelfTrack != null && selfVideoRenderer != null) {
            try {
                attachedSelfTrack.removeSink(selfVideoRenderer);
            } catch (Exception ignored) {}
            attachedSelfTrack = null;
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

        boolean lookingAtThisVoiceRoomInApp =
                AppViewportState.getInstance().isVoiceRoomDisplayedInActivity(profileId, roomId);
        if (lookingAtThisVoiceRoomInApp) {
            AppViewportState.getInstance().clearSurface(VIEWPORT_SURFACE_KEY);
            detachVideoTrack();
            detachSelfVideoTrack();
            if (rootContainer.getVisibility() != View.GONE) {
                rootContainer.setVisibility(View.GONE);
            }
            return;
        }

        AppViewportState.getInstance().setSurfaceRoom(
                VIEWPORT_SURFACE_KEY,
                SurfaceKind.OVERLAY,
                profileId,
                roomId
        );
        if (rootContainer.getVisibility() != View.VISIBLE) {
            rootContainer.setVisibility(View.VISIBLE);
        }

        updateSelfCameraPane();


        Profile profile = repo.findProfile(profileId);
        SessionState state = repo.getSessionState(profileId);
        PeerId targetPeerId = voiceManager.resolveOverlayTargetPeerId();

        if (targetPeerId == null) {
            detachVideoTrack();
            videoRenderer.setVisibility(View.GONE);
            avatarView.setVisibility(View.VISIBLE);
            avatarView.setImageResource(android.R.drawable.sym_def_app_icon);
            nameBadge.setText(R.string.in_voice);
            return;
        }

        V1SharedUser user = state.findUserByPeer(targetPeerId);
        String displayName = user != null ? user.name() : "Peer";
        nameBadge.setText(displayName);

        PeerMediaState pms = voiceManager.getPeerMediaState(targetPeerId);
        VideoTrack track = (pms != null && pms.webcam) ? pms.mainVideoTrack : null;

        if (track != null) {
            ensureRendererInitialized();
            avatarView.setVisibility(View.GONE);
            videoRenderer.setVisibility(View.VISIBLE);
            if (attachedTrack != track) {
                detachVideoTrack();
                try {
                    track.addSink(videoRenderer);
                    attachedTrack = track;
                } catch (IllegalStateException ignored) {
                    attachedTrack = null;
                }
            }

        } else {
            detachVideoTrack();
            videoRenderer.setVisibility(View.GONE);
            avatarView.setVisibility(View.VISIBLE);
            String avatarUrl = (user != null && user.avatar() != null)
                    ? ProfileCache.resolveServerUrl(profile, user.avatar())
                    : null;
            if (avatarUrl != null && !avatarUrl.isEmpty()) {
                Glide.with(this)
                        .load(avatarUrl)
                        .circleCrop()
                        .placeholder(android.R.drawable.sym_def_app_icon)
                        .into(avatarView);
            } else {
                avatarView.setImageResource(android.R.drawable.sym_def_app_icon);
            }
        }
    }

    private void ensureRendererInitialized() {
        if (rendererInitialized || videoRenderer == null) {
            return;
        }
        EglBase.Context eglContext = voiceManager.getSharedEglContext();
        if (eglContext != null) {
            videoRenderer.init(eglContext, null);
            rendererInitialized = true;
        }
    }
    private void detachVideoTrack() {
        if (attachedTrack != null && videoRenderer != null) {
            try {
                attachedTrack.removeSink(videoRenderer);
            } catch (Exception ignored) {}
            attachedTrack = null;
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
        detachVideoTrack();
        detachSelfVideoTrack();
        if (rendererInitialized && videoRenderer != null) {
            try {
                videoRenderer.release();
            } catch (Exception ignored) {}
            rendererInitialized = false;
        }
        if (selfRendererInitialized && selfVideoRenderer != null) {
            try {
                selfVideoRenderer.release();
            } catch (Exception ignored) {}
            selfRendererInitialized = false;
        }

        if (windowManager != null && rootContainer != null) {
            try {
                windowManager.removeView(rootContainer);
            } catch (Exception ignored) {}
            rootContainer = null;
        }
        super.onDestroy();
    }
    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

}