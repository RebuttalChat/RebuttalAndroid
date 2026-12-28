package uk.co.rebuttalchat.rebuttal.voice;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import org.webrtc.JavaI420Buffer;
import org.webrtc.VideoFrame;
import org.webrtc.VideoProcessor;
import org.webrtc.VideoSink;
import org.webrtc.YuvConverter;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A CPU-based blur processor, used as a fallback for or opt-out from GL
 */

public final class BackgroundBlurSW implements VideoProcessor {
    private static final int MAX_WORK_DIMENSION = 192;
    private static final int BLUR_DOWNSCALE = 2;
    private static final int BLUR_RADIUS = 4;

    @Nullable
    private volatile VideoSink sink;
    private volatile boolean blurEnabled;
    private volatile boolean released = false;

    private final Segmenter segmenter;
    private final YuvConverter yuvConverter = new YuvConverter();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ExecutorService mlExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean mlBusy = new AtomicBoolean(false);

    @Nullable
    private volatile float[] cachedMask;
    private volatile int cachedMaskW = 0;
    private volatile int cachedMaskH = 0;

    @Nullable
    private Bitmap workUprightBitmap;
    @Nullable
    private Bitmap mlInputBitmap;
    @Nullable
    private Bitmap smallBitmap;
    @Nullable
    private Bitmap workBlurredBitmap;
    @Nullable
    private Canvas mlInputCanvas;
    @Nullable
    private Canvas smallCanvas;
    @Nullable
    private Canvas workBlurredCanvas;
    @Nullable
    private int[] workUprightPixels;
    @Nullable
    private int[] smallPixels;
    @Nullable
    private int[] blurScratchPixels;
    @Nullable
    private int[] workBlurredPixels;
    @Nullable
    private byte[] workBlurredY;
    @Nullable
    private byte[] workBlurredU;
    @Nullable
    private byte[] workBlurredV;

    @Nullable
    private byte[] srcYArr;
    @Nullable
    private byte[] srcUArr;
    @Nullable
    private byte[] srcVArr;
    @Nullable
    private byte[] dstYArr;
    @Nullable
    private byte[] dstUArr;
    @Nullable
    private byte[] dstVArr;

    public BackgroundBlurSW(boolean initialBlurEnabled) {
        this.blurEnabled = initialBlurEnabled;
        SelfieSegmenterOptions options = new SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
                .enableRawSizeMask()
                .build();
        this.segmenter = Segmentation.getClient(options);
    }

    public void setBlurEnabled(boolean enabled) {
        this.blurEnabled = enabled;
    }

    @Override
    public void setSink(@Nullable VideoSink sink) {
        this.sink = sink;
    }

    @Override
    public void onCapturerStarted(boolean success) {
    }

    @Override
    public void onCapturerStopped() {
    }

    @Override
    public void onFrameCaptured(VideoFrame frame) {
        VideoSink target = sink;
        if (target == null || released) {
            return;
        }

        if (!blurEnabled) {
            target.onFrame(frame);
            return;
        }

        VideoFrame processed = processFrame(frame);
        if (processed != null) {
            target.onFrame(processed);
            processed.release();
        } else {
            target.onFrame(frame);
        }
    }

    @Nullable
    private VideoFrame processFrame(@NonNull VideoFrame frame) {
        VideoFrame.Buffer buffer = frame.getBuffer();
        int srcW = buffer.getWidth();
        int srcH = buffer.getHeight();
        int rotation = frame.getRotation();

        int outW = (rotation == 90 || rotation == 270) ? srcH : srcW;
        int outH = (rotation == 90 || rotation == 270) ? srcW : srcH;

        int longSide = Math.max(outW, outH);
        float downscale = longSide > MAX_WORK_DIMENSION
                ? (float) MAX_WORK_DIMENSION / longSide
                : 1f;
        int workW = Math.max(32, (Math.round(outW * downscale) + 1) & ~1);
        int workH = Math.max(32, (Math.round(outH * downscale) + 1) & ~1);

        int scaledSrcW = (rotation == 90 || rotation == 270) ? workH : workW;
        int scaledSrcH = (rotation == 90 || rotation == 270) ? workW : workH;

        VideoFrame.Buffer tinyScaledBuf = null;
        VideoFrame.I420Buffer tinyI420 = null;
        VideoFrame.I420Buffer fullI420 = null;
        try {
            tinyScaledBuf = buffer.cropAndScale(0, 0, srcW, srcH, scaledSrcW, scaledSrcH);
            if (tinyScaledBuf == null) {
                return null;
            }
            tinyI420 = toI420Fast(tinyScaledBuf);
            if (tinyI420 == null) {
                return null;
            }

            ensureWorkingBitmaps(workW, workH);
            Bitmap uprightBmp = workUprightBitmap;
            int[] uprightPix = workUprightPixels;
            Bitmap smallBmp = smallBitmap;
            Canvas smallCvs = smallCanvas;
            int[] smallPix = smallPixels;
            int[] scratchPix = blurScratchPixels;
            Bitmap blurredBmp = workBlurredBitmap;
            Canvas blurredCvs = workBlurredCanvas;
            int[] blurredPix = workBlurredPixels;
            byte[] blurredY = workBlurredY;
            byte[] blurredU = workBlurredU;
            byte[] blurredV = workBlurredV;
            if (uprightBmp == null || uprightPix == null || smallBmp == null || smallCvs == null
                    || smallPix == null || scratchPix == null || blurredBmp == null || blurredCvs == null
                    || blurredPix == null || blurredY == null || blurredU == null || blurredV == null) {
                return null;
            }

            tinyI420ToRotatedArgb(tinyI420, scaledSrcW, scaledSrcH, rotation, uprightPix, workW, workH);
            uprightBmp.setPixels(uprightPix, 0, workW, 0, 0, workW, workH);

            scheduleAsyncSegmentation(uprightBmp, workW, workH);

            float[] maskArr = cachedMask;
            int maskW = cachedMaskW;
            int maskH = cachedMaskH;
            if (maskArr == null || maskW <= 0 || maskH <= 0) {
                return null;
            }

            int smallW = smallBmp.getWidth();
            int smallH = smallBmp.getHeight();
            smallCvs.drawBitmap(uprightBmp, null, new Rect(0, 0, smallW, smallH), paint);
            smallBmp.getPixels(smallPix, 0, smallW, 0, 0, smallW, smallH);
            boxBlur(smallPix, scratchPix, smallW, smallH);
            smallBmp.setPixels(smallPix, 0, smallW, 0, 0, smallW, smallH);

            blurredCvs.drawBitmap(smallBmp, null, new Rect(0, 0, workW, workH), paint);
            blurredBmp.getPixels(blurredPix, 0, workW, 0, 0, workW, workH);
            argbArrayToYuvArrays(blurredPix, blurredY, blurredU, blurredV, workW, workH);

            fullI420 = toI420Fast(buffer);
            if (fullI420 == null) {
                return null;
            }

            JavaI420Buffer outI420 = JavaI420Buffer.allocate(outW, outH);
            compositeBulkI420(
                    fullI420, srcW, srcH, rotation,
                    blurredY, blurredU, blurredV, workW, workH,
                    maskArr, maskW, maskH,
                    outI420, outW, outH
            );
            return new VideoFrame(outI420, 0, frame.getTimestampNs());
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (tinyI420 != null) {
                tinyI420.release();
            }
            if (tinyScaledBuf != null) {
                tinyScaledBuf.release();
            }
            if (fullI420 != null) {
                fullI420.release();
            }
        }
    }

    @Nullable
    private VideoFrame.I420Buffer toI420Fast(@NonNull VideoFrame.Buffer buf) {
        if (buf instanceof VideoFrame.TextureBuffer tex) {
            return yuvConverter.convert(tex);
        }
        return buf.toI420();
    }

    private void scheduleAsyncSegmentation(@NonNull Bitmap srcBitmap, int w, int h) {
        if (released || !mlBusy.compareAndSet(false, true)) {
            return;
        }
        Canvas inputCvs = mlInputCanvas;
        Bitmap snapshot = mlInputBitmap;
        if (inputCvs == null || snapshot == null) {
            mlBusy.set(false);
            return;
        }
        inputCvs.drawBitmap(srcBitmap, 0f, 0f, null);
        mlExecutor.execute(() -> {
            if (released) {
                mlBusy.set(false);
                return;
            }
            InputImage image = InputImage.fromBitmap(snapshot, 0);
            segmenter.process(image)
                    .addOnSuccessListener(mask -> {
                        ByteBuffer buf = mask.getBuffer();
                        int mw = mask.getWidth();
                        int mh = mask.getHeight();
                        buf.rewind();
                        FloatBuffer fb = buf.asFloatBuffer();
                        float[] arr = new float[mw * mh];
                        fb.get(arr);
                        cachedMaskW = mw;
                        cachedMaskH = mh;
                        cachedMask = arr;
                        mlBusy.set(false);
                    })
                    .addOnFailureListener(e -> mlBusy.set(false));
        });
    }

    private void ensureWorkingBitmaps(int workW, int workH) {
        if (workUprightBitmap == null || workUprightBitmap.getWidth() != workW || workUprightBitmap.getHeight() != workH) {
            if (workUprightBitmap != null) {
                workUprightBitmap.recycle();
            }
            if (mlInputBitmap != null) {
                mlInputBitmap.recycle();
            }
            if (smallBitmap != null) {
                smallBitmap.recycle();
            }
            if (workBlurredBitmap != null) {
                workBlurredBitmap.recycle();
            }

            workUprightBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888);
            workUprightPixels = new int[workW * workH];

            mlInputBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888);
            mlInputCanvas = new Canvas(mlInputBitmap);

            int smallW = Math.max(16, workW / BLUR_DOWNSCALE);
            int smallH = Math.max(16, workH / BLUR_DOWNSCALE);
            smallBitmap = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888);
            smallCanvas = new Canvas(smallBitmap);
            smallPixels = new int[smallW * smallH];
            blurScratchPixels = new int[smallW * smallH];

            workBlurredBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888);
            workBlurredCanvas = new Canvas(workBlurredBitmap);
            workBlurredPixels = new int[workW * workH];
            workBlurredY = new byte[workW * workH];
            workBlurredU = new byte[workW * workH];
            workBlurredV = new byte[workW * workH];
        }
    }

    private static void boxBlur(int[] pixels, int[] temp, int w, int h) {
        int div = BackgroundBlurSW.BLUR_RADIUS * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0;
                for (int k = -BackgroundBlurSW.BLUR_RADIUS; k <= BackgroundBlurSW.BLUR_RADIUS; k++) {
                    int sx = Math.min(w - 1, Math.max(0, x + k));
                    int p = pixels[row + sx];
                    r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF;
                    b += p & 0xFF;
                }
                temp[row + x] = 0xFF000000 | ((r / div) << 16) | ((g / div) << 8) | (b / div);
            }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                int r = 0, g = 0, b = 0;
                for (int k = -BackgroundBlurSW.BLUR_RADIUS; k <= BackgroundBlurSW.BLUR_RADIUS; k++) {
                    int sy = Math.min(h - 1, Math.max(0, y + k));
                    int p = temp[sy * w + x];
                    r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF;
                    b += p & 0xFF;
                }
                pixels[y * w + x] = 0xFF000000 | ((r / div) << 16) | ((g / div) << 8) | (b / div);
            }
        }
    }

    private static void tinyI420ToRotatedArgb(
            VideoFrame.I420Buffer i420, int srcW, int srcH, int rotation,
            int[] out, int workW, int workH
    ) {
        ByteBuffer yBuf = i420.getDataY();
        ByteBuffer uBuf = i420.getDataU();
        ByteBuffer vBuf = i420.getDataV();
        int strideY = i420.getStrideY();
        int strideU = i420.getStrideU();
        int strideV = i420.getStrideV();

        byte[] yArr = new byte[strideY * srcH];
        byte[] uArr = new byte[strideU * ((srcH + 1) >> 1)];
        byte[] vArr = new byte[strideV * ((srcH + 1) >> 1)];
        yBuf.duplicate().get(yArr, 0, Math.min(yArr.length, yBuf.remaining()));
        uBuf.duplicate().get(uArr, 0, Math.min(uArr.length, uBuf.remaining()));
        vBuf.duplicate().get(vArr, 0, Math.min(vArr.length, vBuf.remaining()));

        for (int wy = 0; wy < workH; wy++) {
            int outRow = wy * workW;
            for (int wx = 0; wx < workW; wx++) {
                int sx;
                int sy;
                if (rotation == 90) {
                    sx = wy;
                    sy = srcH - 1 - wx;
                } else if (rotation == 180) {
                    sx = srcW - 1 - wx;
                    sy = srcH - 1 - wy;
                } else if (rotation == 270) {
                    sx = srcW - 1 - wy;
                    sy = wx;
                } else {
                    sx = wx;
                    sy = wy;
                }

                int Y = (yArr[sy * strideY + sx] & 0xFF) - 16;
                int U = (uArr[(sy >> 1) * strideU + (sx >> 1)] & 0xFF) - 128;
                int V = (vArr[(sy >> 1) * strideV + (sx >> 1)] & 0xFF) - 128;
                if (Y < 0) {
                    Y = 0;
                }
                int c = 298 * Y;
                int r = (c + 409 * V + 128) >> 8;
                int g = (c - 100 * U - 208 * V + 128) >> 8;
                int b = (c + 516 * U + 128) >> 8;
                r = r < 0 ? 0 : (Math.min(r, 255));
                g = g < 0 ? 0 : (Math.min(g, 255));
                b = b < 0 ? 0 : (Math.min(b, 255));
                out[outRow + wx] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void argbArrayToYuvArrays(
            int[] argb, byte[] outY, byte[] outU, byte[] outV, int w, int h
    ) {
        int len = w * h;
        for (int i = 0; i < len; i++) {
            int p = argb[i];
            int r = (p >> 16) & 0xFF;
            int g = (p >> 8) & 0xFF;
            int b = p & 0xFF;
            int y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
            int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
            int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
            outY[i] = (byte) y;
            outU[i] = (byte) u;
            outV[i] = (byte) v;
        }
    }

    private void compositeBulkI420(
            VideoFrame.I420Buffer src, int srcW, int srcH, int rotation,
            byte[] bgYArr, byte[] bgUArr, byte[] bgVArr, int workW, int workH,
            float[] maskArr, int maskW, int maskH,
            JavaI420Buffer out, int outW, int outH
    ) {
        int srcStrideY = src.getStrideY();
        int srcStrideU = src.getStrideU();
        int srcStrideV = src.getStrideV();
        int srcYSize = srcStrideY * srcH;
        int srcUvSize = srcStrideU * ((srcH + 1) >> 1);
        int srcVSize = srcStrideV * ((srcH + 1) >> 1);

        if (srcYArr == null || srcYArr.length < srcYSize) {
            srcYArr = new byte[srcYSize];
        }
        if (srcUArr == null || srcUArr.length < srcUvSize) {
            srcUArr = new byte[srcUvSize];
        }
        if (srcVArr == null || srcVArr.length < srcVSize) {
            srcVArr = new byte[srcVSize];
        }

        ByteBuffer syBuf = src.getDataY().duplicate();
        ByteBuffer suBuf = src.getDataU().duplicate();
        ByteBuffer svBuf = src.getDataV().duplicate();
        syBuf.get(srcYArr, 0, Math.min(srcYSize, syBuf.remaining()));
        suBuf.get(srcUArr, 0, Math.min(srcUvSize, suBuf.remaining()));
        svBuf.get(srcVArr, 0, Math.min(srcVSize, svBuf.remaining()));

        int dstStrideY = out.getStrideY();
        int dstStrideU = out.getStrideU();
        int dstStrideV = out.getStrideV();
        int dstYSize = dstStrideY * outH;
        int dstUSize = dstStrideU * ((outH + 1) >> 1);
        int dstVSize = dstStrideV * ((outH + 1) >> 1);

        if (dstYArr == null || dstYArr.length < dstYSize) {
            dstYArr = new byte[dstYSize];
        }
        if (dstUArr == null || dstUArr.length < dstUSize) {
            dstUArr = new byte[dstUSize];
        }
        if (dstVArr == null || dstVArr.length < dstVSize) {
            dstVArr = new byte[dstVSize];
        }

        for (int oy = 0; oy < outH; oy++) {
            int wy = (oy * workH) / outH;
            int my = (oy * maskH) / outH;
            int workRow = wy * workW;
            int maskRow = my * maskW;
            int dstYRow = oy * dstStrideY;
            boolean isEvenRow = (oy & 1) == 0;

            for (int ox = 0; ox < outW; ox++) {
                int sx;
                int sy;
                if (rotation == 90) {
                    sx = oy;
                    sy = srcH - 1 - ox;
                } else if (rotation == 180) {
                    sx = srcW - 1 - ox;
                    sy = srcH - 1 - oy;
                } else if (rotation == 270) {
                    sx = srcW - 1 - oy;
                    sy = ox;
                } else {
                    sx = ox;
                    sy = oy;
                }

                int mx = (ox * maskW) / outW;
                float conf = maskArr[maskRow + mx];
                int fgY = srcYArr[sy * srcStrideY + sx] & 0xFF;

                if (conf >= 0.70f) {
                    dstYArr[dstYRow + ox] = (byte) fgY;
                    if (isEvenRow && (ox & 1) == 0) {
                        int srcUv = (sy >> 1) * srcStrideU + (sx >> 1);
                        int srcVv = (sy >> 1) * srcStrideV + (sx >> 1);
                        int dstUv = (oy >> 1) * dstStrideU + (ox >> 1);
                        int dstVv = (oy >> 1) * dstStrideV + (ox >> 1);
                        dstUArr[dstUv] = srcUArr[srcUv];
                        dstVArr[dstVv] = srcVArr[srcVv];
                    }
                } else {
                    int workIdx = workRow + ((ox * workW) / outW);
                    if (conf <= 0.30f) {
                        dstYArr[dstYRow + ox] = bgYArr[workIdx];
                        if (isEvenRow && (ox & 1) == 0) {
                            int dstUv = (oy >> 1) * dstStrideU + (ox >> 1);
                            int dstVv = (oy >> 1) * dstStrideV + (ox >> 1);
                            dstUArr[dstUv] = bgUArr[workIdx];
                            dstVArr[dstVv] = bgVArr[workIdx];
                        }
                    } else {
                        int fgWeight = (int) (((conf - 0.30f) / 0.40f) * 256f);
                        int invWeight = 256 - fgWeight;
                        int bgY = bgYArr[workIdx] & 0xFF;
                        dstYArr[dstYRow + ox] = (byte) ((fgY * fgWeight + bgY * invWeight) >> 8);
                        if (isEvenRow && (ox & 1) == 0) {
                            int fgU = srcUArr[(sy >> 1) * srcStrideU + (sx >> 1)] & 0xFF;
                            int fgV = srcVArr[(sy >> 1) * srcStrideV + (sx >> 1)] & 0xFF;
                            int bgU = bgUArr[workIdx] & 0xFF;
                            int bgV = bgVArr[workIdx] & 0xFF;
                            int dstUv = (oy >> 1) * dstStrideU + (ox >> 1);
                            int dstVv = (oy >> 1) * dstStrideV + (ox >> 1);
                            dstUArr[dstUv] = (byte) ((fgU * fgWeight + bgU * invWeight) >> 8);
                            dstVArr[dstVv] = (byte) ((fgV * fgWeight + bgV * invWeight) >> 8);
                        }
                    }
                }
            }
        }
        out.getDataY().duplicate().put(dstYArr, 0, Math.min(dstYSize, out.getDataY().remaining()));
        out.getDataU().duplicate().put(dstUArr, 0, Math.min(dstUSize, out.getDataU().remaining()));
        out.getDataV().duplicate().put(dstVArr, 0, Math.min(dstVSize, out.getDataV().remaining()));
    }

    public void release() {
        released = true;
        mlExecutor.shutdownNow();
        try {
            segmenter.close();
        } catch (Exception ignored) {
        }
        try {
            yuvConverter.release();
        } catch (Exception ignored) {
        }
        if (workUprightBitmap != null) {
            workUprightBitmap.recycle();
            workUprightBitmap = null;
        }
        if (mlInputBitmap != null) {
            mlInputBitmap.recycle();
            mlInputBitmap = null;
        }
        if (smallBitmap != null) {
            smallBitmap.recycle();
            smallBitmap = null;
        }
        if (workBlurredBitmap != null) {
            workBlurredBitmap.recycle();
            workBlurredBitmap = null;
        }
    }
}