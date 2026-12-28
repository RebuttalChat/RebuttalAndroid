package uk.co.rebuttalchat.rebuttal.ui.audio;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;

public final class AudioClipCache {
    public static final int BAR_COUNT = 60;

    private static final Map<String, float[]> WAVEFORM_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, File> FILE_CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "rebuttal-audio-waveform");
        t.setDaemon(true);
        return t;
    });

    private AudioClipCache() {}

    @Nullable
    public static float[] getCachedWaveform(@NonNull String url) {
        return WAVEFORM_CACHE.get(url);
    }

    @NonNull
    public static float[] fallbackWaveformBars(int count) {
        float[] bars = new float[count];
        for (int i = 0; i < count; i++) {
            bars[i] = (float) (0.25 + 0.55 * Math.abs(Math.sin(i * 0.42) * Math.cos(i * 0.17)));
        }
        return bars;
    }

    public static void loadWaveformAsync(
            @NonNull Context appCtx,
            @NonNull String url,
            @NonNull Consumer<float[]> onReady
    ) {
        EXECUTOR.execute(() -> {
            try {
                File localFile = ensureLocalAudioFile(appCtx, url);
                float[] bars = extractWaveformBars(localFile, BAR_COUNT);
                WAVEFORM_CACHE.put(url, bars);
                onReady.accept(bars);
            } catch (Exception ignored) {
                WAVEFORM_CACHE.put(url, fallbackWaveformBars(BAR_COUNT));
            }
        });
    }

    public static void fetchAudioFileAsync(
            @NonNull Context appCtx,
            @NonNull String url,
            @NonNull Consumer<File> onSuccess,
            @NonNull Runnable onFailure
    ) {
        EXECUTOR.execute(() -> {
            try {
                onSuccess.accept(ensureLocalAudioFile(appCtx, url));
            } catch (Exception e) {
                onFailure.run();
            }
        });
    }

    @NonNull
    private static File ensureLocalAudioFile(@NonNull Context appCtx, @NonNull String url) throws IOException {
        File cached = FILE_CACHE.get(url);
        if (cached != null && cached.isFile() && cached.length() > 0L) {
            return cached;
        }
        File dir = new File(appCtx.getCacheDir(), "audio_clips");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File target = new File(dir, Integer.toHexString(url.hashCode()) + ".audio");
        if (target.isFile() && target.length() > 0L) {
            FILE_CACHE.put(url, target);
            return target;
        }
        OkHttpClient client = TlsClientFactory.forProfileStore(
                SessionRepository.getInstance(appCtx).getProfileStore());
        Request req = new Request.Builder().url(url).build();
        try (Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new IOException("HTTP " + resp.code());
            }
            File tmp = new File(dir, target.getName() + ".tmp");
            try (InputStream in = resp.body().byteStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
            if (!tmp.renameTo(target)) {
                throw new IOException("Failed to finalize audio cache file");
            }
            FILE_CACHE.put(url, target);
            return target;
        }
    }

    @NonNull
    private static float[] extractWaveformBars(@NonNull File file, int barCount) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(file.getAbsolutePath());
            int audioTrack = -1;
            MediaFormat format = null;
            String mime = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String trackMime = f.getString(MediaFormat.KEY_MIME);
                if (trackMime != null && trackMime.startsWith("audio/")) {
                    audioTrack = i;
                    format = f;
                    mime = trackMime;
                    break;
                }
            }
            if (audioTrack < 0 || format == null || mime == null) {
                return fallbackWaveformBars(barCount);
            }
            extractor.selectTrack(audioTrack);
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? Math.max(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                    : 1;
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    : 44100;
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION)
                    : 0L;
            long estimatedTotalFrames = durationUs > 0
                    ? Math.max(barCount, (durationUs * sampleRate) / 1_000_000L)
                    : sampleRate * 30L;
            long framesPerBar = Math.max(1L, estimatedTotalFrames / barCount);

            float[] peaks = new float[barCount];
            long frameCursor = 0L;
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean sawInputEos = false;
            boolean sawOutputEos = false;
            while (!sawOutputEos) {
                if (!sawInputEos) {
                    int inIdx = codec.dequeueInputBuffer(10_000L);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        if (inBuf != null) {
                            int sampleSize = extractor.readSampleData(inBuf, 0);
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                sawInputEos = true;
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.getSampleTime(), 0);
                                extractor.advance();
                            }
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10_000L);
                if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        ShortBuffer shorts = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                        int sampleCount = shorts.remaining();
                        for (int s = 0; s < sampleCount; s += channels) {
                            short pcm = shorts.get(s);
                            float amp = Math.abs(pcm / 32768f);
                            int barIdx = (int) Math.min(barCount - 1, frameCursor / framesPerBar);
                            if (amp > peaks[barIdx]) {
                                peaks[barIdx] = amp;
                            }
                            frameCursor++;
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true;
                    }
                }
            }

            float maxPeak = 0f;
            for (float p : peaks) {
                if (p > maxPeak) {
                    maxPeak = p;
                }
            }
            float[] normalized = new float[barCount];
            for (int i = 0; i < barCount; i++) {
                normalized[i] = maxPeak > 0f ? Math.max(0.12f, peaks[i] / maxPeak) : 0.15f;
            }
            return normalized;
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {}
                try {
                    codec.release();
                } catch (Exception ignored) {}
            }
            extractor.release();
        }
    }
}
