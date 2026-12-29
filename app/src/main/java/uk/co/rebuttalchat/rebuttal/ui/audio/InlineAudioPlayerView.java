package uk.co.rebuttalchat.rebuttal.ui.audio;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

import java.io.File;
import java.util.Locale;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.ViewInlineAudioPlayerBinding;

public final class InlineAudioPlayerView extends LinearLayout {
    private static final float[] SPEEDS = {1.0f, 1.25f, 1.5f, 2.0f, 0.75f};
    private static final String[] SPEED_LABELS = {"1×", "1.25×", "1.5×", "2×", "0.75×"};

    @Nullable
    private static InlineAudioPlayerView currentlyPlayingView = null;
    @Nullable
    private static MediaPlayer sharedPlayer = null;
    @NonNull
    private static String playingUrl = "";
    private static int sharedSpeedIndex = 0;

    private final ViewInlineAudioPlayerBinding binding;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private String audioUrl = "";
    @Nullable
    private Integer knownDurationSec;
    private int speedIndex = 0;
    private boolean isPlaying = false;
    private int durationMs = 0;
    private int positionMs = 0;

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (isPlaying && sharedPlayer != null && currentlyPlayingView == InlineAudioPlayerView.this) {
                try {
                    if (sharedPlayer.isPlaying()) {
                        positionMs = sharedPlayer.getCurrentPosition();
                        int d = sharedPlayer.getDuration();
                        if (d > 0) {
                            durationMs = d;
                        }
                        updateTimeAndWaveform();
                        uiHandler.postDelayed(this, 60L);
                        return;
                    }
                } catch (IllegalStateException ignored) {}
            }
            isPlaying = false;
            binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_play);
        }
    };

    public InlineAudioPlayerView(@NonNull Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(
                Math.round(8 * density),
                Math.round(6 * density),
                Math.round(8 * density),
                Math.round(6 * density)
        );
        setBackgroundColor(MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorSurfaceContainerLow, 0x22000000));

        binding = ViewInlineAudioPlayerBinding.inflate(LayoutInflater.from(context), this);

        binding.btnAudioPlay.setOnClickListener(v -> togglePlayPause());
        binding.btnAudioSpeed.setOnClickListener(v -> cycleSpeed());
        binding.waveformAudio.setOnScrubListener(ratio -> {
            int total = getEffectiveDurationMs();
            if (total > 0) {
                int seekMs = Math.round(ratio * total);
                positionMs = seekMs;
                if (currentlyPlayingView == this && sharedPlayer != null) {
                    try {
                        sharedPlayer.seekTo(seekMs);
                    } catch (IllegalStateException ignored) {}
                }
                updateTimeAndWaveform();
            }
        });
    }

    public void bind(@NonNull String url, @Nullable Integer durationSeconds) {
        if (!this.audioUrl.equals(url)) {
            if (currentlyPlayingView == this) {
                currentlyPlayingView = null;
                uiHandler.removeCallbacks(progressTick);
            }
            this.audioUrl = url;
            this.knownDurationSec = durationSeconds;
            this.speedIndex = 0;
            this.isPlaying = false;
            this.positionMs = 0;
            this.durationMs = (durationSeconds != null && durationSeconds > 0) ? durationSeconds * 1000 : 0;
            binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_play);
            binding.btnAudioSpeed.setText(SPEED_LABELS[0]);
        } else {
            this.knownDurationSec = durationSeconds;
            if (this.durationMs <= 0 && durationSeconds != null && durationSeconds > 0) {
                this.durationMs = durationSeconds * 1000;
            }
        }

        if (!url.isEmpty() && url.equals(playingUrl)) {
            currentlyPlayingView = this;
            this.speedIndex = sharedSpeedIndex;
            binding.btnAudioSpeed.setText(SPEED_LABELS[this.speedIndex]);
            MediaPlayer mp = sharedPlayer;
            if (mp != null) {
                try {
                    int d = mp.getDuration();
                    if (d > 0) {
                        this.durationMs = d;
                    }
                    this.positionMs = mp.getCurrentPosition();
                    this.isPlaying = mp.isPlaying();
                } catch (IllegalStateException ignored) {
                    this.isPlaying = false;
                }
            } else {
                this.isPlaying = true;
            }
            binding.btnAudioPlay.setIconResource(this.isPlaying ? R.drawable.ic_audio_pause : R.drawable.ic_audio_play);
            uiHandler.removeCallbacks(progressTick);
            if (this.isPlaying && mp != null) {
                uiHandler.post(progressTick);
            }
        }

        float[] cachedBars = AudioClipCache.getCachedWaveform(url);
        binding.waveformAudio.setBars(
                cachedBars != null ? cachedBars : AudioClipCache.fallbackWaveformBars(AudioClipCache.BAR_COUNT));
        updateTimeAndWaveform();

        if (cachedBars == null) {
            final String targetUrl = url;
            AudioClipCache.loadWaveformAsync(getContext().getApplicationContext(), targetUrl, bars ->
                    uiHandler.post(() -> {
                        if (targetUrl.equals(this.audioUrl)) {
                            binding.waveformAudio.setBars(bars);
                        }
                    }));
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        uiHandler.removeCallbacks(progressTick);
        if (currentlyPlayingView == this) {
            currentlyPlayingView = null;
        }
        super.onDetachedFromWindow();
    }

    private void togglePlayPause() {
        if (currentlyPlayingView == this && sharedPlayer != null) {
            try {
                if (sharedPlayer.isPlaying()) {
                    sharedPlayer.pause();
                    isPlaying = false;
                    binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_play);
                    uiHandler.removeCallbacks(progressTick);
                    return;
                } else {
                    applyPlaybackSpeed(sharedPlayer, SPEEDS[speedIndex]);
                    sharedPlayer.start();
                    isPlaying = true;
                    binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_pause);
                    uiHandler.removeCallbacks(progressTick);
                    uiHandler.post(progressTick);
                    return;
                }
            } catch (IllegalStateException ignored) {
                stopSharedPlayback();
            }
        }

        stopSharedPlayback();
        currentlyPlayingView = this;
        playingUrl = this.audioUrl;
        sharedSpeedIndex = this.speedIndex;

        final String targetUrl = this.audioUrl;
        final int startSeekMs = this.positionMs;
        AudioClipCache.fetchAudioFileAsync(
                getContext().getApplicationContext(),
                targetUrl,
                localFile -> uiHandler.post(() -> startPreparedPlayback(targetUrl, localFile, startSeekMs)),
                () -> uiHandler.post(() -> {
                    if (targetUrl.equals(playingUrl)) {
                        stopSharedPlayback();
                    }
                })
        );
    }

    private void startPreparedPlayback(@NonNull String targetUrl, @NonNull File localFile, int startSeekMs) {
        if (!targetUrl.equals(playingUrl)) {
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(getContext().getApplicationContext(), Uri.fromFile(localFile));
            mp.setOnPreparedListener(prepared -> {
                if (!targetUrl.equals(playingUrl)) {
                    prepared.release();
                    return;
                }
                sharedPlayer = prepared;
                int d = prepared.getDuration();
                if (d > 0) {
                    InlineAudioPlayerView active = currentlyPlayingView;
                    if (active != null && targetUrl.equals(active.audioUrl)) {
                        active.durationMs = d;
                    }
                }
                if (startSeekMs > 0 && d > 0 && startSeekMs < d) {
                    prepared.seekTo(startSeekMs);
                }
                applyPlaybackSpeed(prepared, SPEEDS[sharedSpeedIndex]);
                prepared.start();

                InlineAudioPlayerView active = currentlyPlayingView;
                if (active != null && targetUrl.equals(active.audioUrl)) {
                    active.isPlaying = true;
                    active.binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_pause);
                    active.updateTimeAndWaveform();
                    active.uiHandler.removeCallbacks(active.progressTick);
                    active.uiHandler.post(active.progressTick);
                }
            });
            mp.setOnCompletionListener(completed -> {
                InlineAudioPlayerView active = currentlyPlayingView;
                playingUrl = "";
                if (active != null && targetUrl.equals(active.audioUrl)) {
                    active.isPlaying = false;
                    active.positionMs = 0;
                    active.binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_play);
                    active.uiHandler.removeCallbacks(active.progressTick);
                    active.updateTimeAndWaveform();
                }
            });
            mp.setOnErrorListener((player, what, extra) -> {
                stopSharedPlayback();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            stopSharedPlayback();
        }
    }
    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        sharedSpeedIndex = speedIndex;
        binding.btnAudioSpeed.setText(SPEED_LABELS[speedIndex]);
        if (currentlyPlayingView == this && sharedPlayer != null) {
            applyPlaybackSpeed(sharedPlayer, SPEEDS[speedIndex]);
        }
    }
    private static void applyPlaybackSpeed(@NonNull MediaPlayer mp, float speed) {
        try {
            PlaybackParams params = mp.getPlaybackParams();
            params.setSpeed(speed);
            mp.setPlaybackParams(params);
        } catch (Exception ignored) {}
    }
    private static void stopSharedPlayback() {
        playingUrl = "";
        InlineAudioPlayerView prev = currentlyPlayingView;
        currentlyPlayingView = null;
        if (prev != null) {
            prev.isPlaying = false;
            prev.binding.btnAudioPlay.setIconResource(R.drawable.ic_audio_play);
            prev.uiHandler.removeCallbacks(prev.progressTick);
        }
        MediaPlayer mp = sharedPlayer;
        sharedPlayer = null;
        if (mp != null) {
            try {
                if (mp.isPlaying()) {
                    mp.stop();
                }
            } catch (Exception ignored) {}
            try {
                mp.release();
            } catch (Exception ignored) {}
        }
    }
    private int getEffectiveDurationMs() {
        if (durationMs > 0) {
            return durationMs;
        }
        return (knownDurationSec != null && knownDurationSec > 0) ? knownDurationSec * 1000 : 0;
    }
    private void updateTimeAndWaveform() {
        int totalMs = getEffectiveDurationMs();
        String cur = formatDurationSec(positionMs / 1000);
        String total = totalMs > 0 ? formatDurationSec(totalMs / 1000) : "";
        binding.tvAudioTime.setText(!total.isEmpty() ? (cur + " / " + total) : cur);
        float progress = totalMs > 0
                ? Math.min(1f, Math.max(0f, (float) positionMs / (float) totalMs))
                : 0f;
        binding.waveformAudio.setProgress(progress);
    }
    @NonNull
    public static String formatDurationSec(int totalSeconds) {
        if (totalSeconds < 0) {
            return "";
        }
        int mins = totalSeconds / 60;
        int secs = totalSeconds % 60;
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }
}