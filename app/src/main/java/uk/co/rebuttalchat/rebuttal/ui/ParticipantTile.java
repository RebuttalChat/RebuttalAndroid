package uk.co.rebuttalchat.rebuttal.ui;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;

import org.webrtc.EglBase;
import org.webrtc.RendererCommon;
import org.webrtc.VideoTrack;

import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.ItemVoiceTileBinding;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;

public final class ParticipantTile {
    public record Item(
            String key,
            @Nullable PeerId peerId,
            String title,
            @Nullable String avatarUrl,
            String badgeText,
            boolean isSpeaking,
            boolean mirrorVideo,
            @Nullable VideoTrack videoTrack,
            boolean isLivestreamTile,
            boolean isWatchingStream
    ) {}

    public final ItemVoiceTileBinding binding;
    private final boolean eglInitialized;
    private final float defaultVideoAspect;
    private float videoAspect;
    private int lastRowHeightPx = 0;
    @Nullable private VideoTrack boundTrack;

    public ParticipantTile(
            LayoutInflater inflater,
            ViewGroup parent,
            @Nullable EglBase.Context eglCtx,
            float defaultVideoAspect
    ) {
        this.binding = ItemVoiceTileBinding.inflate(inflater, parent, false);
        this.defaultVideoAspect = defaultVideoAspect;
        this.videoAspect = defaultVideoAspect;
        if (eglCtx != null) {
            binding.surfaceTileVideo.init(eglCtx, new RendererCommon.RendererEvents() {
                @Override
                public void onFirstFrameRendered() {}

                @Override
                public void onFrameResolutionChanged(int videoWidth, int videoHeight, int rotation) {
                    int w = (rotation == 90 || rotation == 270) ? videoHeight : videoWidth;
                    int h = (rotation == 90 || rotation == 270) ? videoWidth : videoHeight;
                    if (w > 0 && h > 0) {
                        float nextAspect = (float) w / (float) h;
                        if (Math.abs(nextAspect - videoAspect) > 0.01f) {
                            videoAspect = nextAspect;
                            binding.getRoot().post(() -> applyAspectSize(lastRowHeightPx, true));
                        }
                    }
                }
            });
            binding.surfaceTileVideo.setZOrderMediaOverlay(true);
            binding.surfaceTileVideo.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT);
            binding.surfaceTileVideo.setEnableHardwareScaler(true);
            this.eglInitialized = true;

        } else {
            this.eglInitialized = false;
        }
    }

    public View getRoot() {
        return binding.getRoot();
    }

    public void bind(Item item, int rowHeightPx, VoiceSessionManager voiceManager) {
        binding.tvTileName.setText(item.title());
        binding.tvTileBadge.setText(item.badgeText());
        binding.tvTileBadge.setVisibility(item.badgeText().isEmpty() ? View.GONE : View.VISIBLE);

        int strokeColor = item.isSpeaking()
                ? MaterialColors.getColor(getRoot(), androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
                : MaterialColors.getColor(getRoot(), com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY);
        int strokeWidthPx = Math.round((item.isSpeaking() ? 2.5f : 1f) * getRoot().getResources().getDisplayMetrics().density);
        binding.cardVoiceTile.setStrokeColor(strokeColor);
        binding.cardVoiceTile.setStrokeWidth(strokeWidthPx);

        boolean hasVideo = item.videoTrack() != null && eglInitialized;
        if (hasVideo) {
            binding.layoutTileAvatar.setVisibility(View.GONE);
            binding.surfaceTileVideo.setVisibility(View.VISIBLE);
            binding.surfaceTileVideo.setMirror(item.mirrorVideo());
            if (boundTrack != item.videoTrack()) {
                unbindTrack();
                videoAspect = defaultVideoAspect;
                try {
                    item.videoTrack().addSink(binding.surfaceTileVideo);
                    boundTrack = item.videoTrack();
                } catch (IllegalStateException ignored) {
                    boundTrack = null;
                }
            }
        } else {
            unbindTrack();
            binding.surfaceTileVideo.setVisibility(View.GONE);
            binding.layoutTileAvatar.setVisibility(View.VISIBLE);
            if (item.avatarUrl() != null && !item.avatarUrl().isEmpty()) {
                Glide.with(binding.ivTileAvatar)
                        .load(item.avatarUrl())
                        .circleCrop()
                        .placeholder(R.drawable.ic_launcher_foreground)
                        .into(binding.ivTileAvatar);
            } else {
                binding.ivTileAvatar.setImageResource(R.drawable.ic_launcher_foreground);
            }
        }

        if (item.isLivestreamTile() && item.peerId() != null) {
            binding.btnTileStreamAction.setVisibility(View.VISIBLE);
            binding.btnTileStreamAction.setText(item.isWatchingStream() ? "Stop Watching" : "Watch Stream");
            binding.btnTileStreamAction.setOnClickListener(v ->
                    voiceManager.setWatchingLivestream(item.peerId(), !item.isWatchingStream()));
        } else {
            binding.btnTileStreamAction.setVisibility(View.GONE);
            binding.btnTileStreamAction.setOnClickListener(null);
        }
        applyAspectSize(rowHeightPx, hasVideo);

    }

    private void applyAspectSize(int rowHeightPx, boolean hasVideo) {
        if (rowHeightPx <= 0) {
            return;
        }
        this.lastRowHeightPx = rowHeightPx;
        float aspect = hasVideo ? videoAspect : 1.0f;
        int widthPx = Math.round(rowHeightPx * aspect);
        ViewGroup.LayoutParams lp = getRoot().getLayoutParams();
        if (lp != null && (lp.width != widthPx || lp.height != rowHeightPx)) {
            lp.width = widthPx;
            lp.height = rowHeightPx;
            getRoot().setLayoutParams(lp);
        }
    }

    public void unbindTrack() {
        if (boundTrack != null) {
            try {
                boundTrack.removeSink(binding.surfaceTileVideo);
            } catch (Exception ignored) {}
            boundTrack = null;
        }
    }

    public void release() {
        unbindTrack();
        if (eglInitialized) {
            try {
                binding.surfaceTileVideo.release();
            } catch (Exception ignored) {}
        }
    }
}
