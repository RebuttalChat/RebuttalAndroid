package uk.co.rebuttalchat.rebuttal.voice;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import org.webrtc.GlShader;
import org.webrtc.GlTextureFrameBuffer;
import org.webrtc.GlUtil;
import org.webrtc.RendererCommon;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.TextureBufferImpl;
import org.webrtc.VideoFrame;
import org.webrtc.VideoProcessor;
import org.webrtc.VideoSink;
import org.webrtc.YuvConverter;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On-GPU background bluring.
 */
public final class BackgroundBlurGL implements VideoProcessor {
    private static final int MAX_WORK_DIMENSION = 192;
    private static final int MAX_BLUR_DIMENSION = 240;


    private static final String VERTEX_SHADER =
            """
                    varying vec2 vTexCoord;
                    attribute vec4 aPos;
                    attribute vec4 aTexCoord;
                    uniform mat4 uTexMatrix;
                    void main() {
                      gl_Position = aPos;
                      vTexCoord = (uTexMatrix * aTexCoord).xy;
                    }
                    """;

    private static final String PASS_OES_FRAG =
            """
                    #extension GL_OES_EGL_image_external : require
                    precision mediump float;
                    varying vec2 vTexCoord;
                    uniform samplerExternalOES sTex;
                    void main() {
                      gl_FragColor = texture2D(sTex, vTexCoord);
                    }
                    """;

    private static final String PASS_2D_FRAG =
            "precision mediump float;\n" +
                    "varying vec2 vTexCoord;\n" +
                    "uniform sampler2D sTex;\n" +
                    "void main() {\n" +
                    "  gl_FragColor = texture2D(sTex, vTexCoord);\n" +
                    "}\n";

    private static final String BLUR_FRAG =
            """
                    precision mediump float;
                    varying vec2 vTexCoord;
                    uniform sampler2D sTex;
                    uniform vec2 uStep;
                    void main() {
                      vec4 sum = texture2D(sTex, vTexCoord) * 0.227027;
                      sum += texture2D(sTex, vTexCoord + uStep * 1.384615) * 0.316216;
                      sum += texture2D(sTex, vTexCoord - uStep * 1.384615) * 0.316216;
                      sum += texture2D(sTex, vTexCoord + uStep * 3.230769) * 0.070270;
                      sum += texture2D(sTex, vTexCoord - uStep * 3.230769) * 0.070270;
                      gl_FragColor = sum;
                    }
                    """;

    private static final String COMPOSITE_FRAG =
            """
                    precision mediump float;
                    varying vec2 vTexCoord;
                    uniform sampler2D sSharp;
                    uniform sampler2D sBlur;
                    uniform sampler2D sMask;
                    void main() {
                      vec4 sharp = texture2D(sSharp, vTexCoord);
                      vec4 blur = texture2D(sBlur, vTexCoord);
                      float conf = texture2D(sMask, vec2(vTexCoord.x, 1.0 - vTexCoord.y)).r;
                      float alpha = smoothstep(0.30, 0.70, conf);
                      gl_FragColor = mix(blur, sharp, alpha);
                    }
                    """;


    private static final FloatBuffer FULL_RECT_VERTICES = GlUtil.createFloatBuffer(new float[]{
            -1.0f, -1.0f,
            1.0f, -1.0f,
            -1.0f, 1.0f,
            1.0f, 1.0f
    });

    private static final FloatBuffer FULL_RECT_TEX_COORDS = GlUtil.createFloatBuffer(new float[]{
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            1.0f, 1.0f
    });

    private static final float[] IDENTITY_MATRIX = new float[]{
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
    };

    public interface FallbackListener {
        void onHardwareBlurUnsupported();
    }

    private final SurfaceTextureHelper surfaceTextureHelper;
    private final YuvConverter yuvConverter = new YuvConverter();
    private final Segmenter segmenter;
    private final ExecutorService mlExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean mlBusy = new AtomicBoolean(false);
    @Nullable
    private final BackgroundBlurSW cpuFallback;
    @Nullable
    private final FallbackListener fallbackListener;
    private final AtomicBoolean fallbackNotified = new AtomicBoolean(false);

    @Nullable
    private volatile VideoSink sink;
    private volatile boolean blurEnabled;
    private volatile boolean released = false;


    @Nullable
    private volatile byte[] pendingMaskBytes;
    private volatile int pendingMaskW = 0;
    private volatile int pendingMaskH = 0;
    private volatile boolean maskDirty = false;

    @Nullable
    private GlShader oesCopyShader;
    @Nullable
    private GlShader copy2dShader;
    @Nullable
    private GlShader blurShader;
    @Nullable
    private GlShader compositeShader;

    @Nullable
    private GlTextureFrameBuffer uprightFbo;
    @Nullable
    private GlTextureFrameBuffer blurFboA;
    @Nullable
    private GlTextureFrameBuffer blurFboB;
    @Nullable
    private GlTextureFrameBuffer outputFboA;
    @Nullable
    private GlTextureFrameBuffer outputFboB;
    private boolean useSecondOutputFbo = false;
    private volatile boolean glFailed = false;
    private int maskTextureId = 0;

    private int uploadedMaskW = 0;
    private int uploadedMaskH = 0;

    @Nullable
    private Bitmap workUprightBitmap;
    @Nullable
    private Bitmap mlInputBitmap;
    @Nullable
    private Canvas mlInputCanvas;
    @Nullable
    private int[] workUprightPixels;

    public BackgroundBlurGL(
            SurfaceTextureHelper surfaceTextureHelper,
            boolean initialBlurEnabled,
            @Nullable BackgroundBlurSW cpuFallback,
            @Nullable FallbackListener fallbackListener
    ) {
        this.surfaceTextureHelper = surfaceTextureHelper;
        this.blurEnabled = initialBlurEnabled;
        this.cpuFallback = cpuFallback;
        this.fallbackListener = fallbackListener;
        SelfieSegmenterOptions options = new SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
                .enableRawSizeMask()
                .build();
        this.segmenter = Segmentation.getClient(options);
    }

    private void triggerCpuFallback(VideoFrame frame, VideoSink target) {
        if (cpuFallback != null) {
            cpuFallback.setBlurEnabled(true);
            cpuFallback.setSink(target);
            cpuFallback.onFrameCaptured(frame);
        } else {
            target.onFrame(frame);
        }
        if (fallbackListener != null && fallbackNotified.compareAndSet(false, true)) {
            fallbackListener.onHardwareBlurUnsupported();
        }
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

        if (glFailed || !(frame.getBuffer() instanceof VideoFrame.TextureBuffer tex)) {
            triggerCpuFallback(frame, target);
            return;
        }

        VideoFrame processed = processTextureFrame(frame, tex);
        if (processed != null) {
            target.onFrame(processed);
            processed.release();
        } else if (glFailed) {
            triggerCpuFallback(frame, target);
        } else {
            target.onFrame(frame);
        }
    }


    @Nullable
    private VideoFrame processTextureFrame(VideoFrame frame, VideoFrame.TextureBuffer tex) {
        int srcW = tex.getWidth();
        int srcH = tex.getHeight();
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

        VideoFrame.Buffer tinyBuf = null;
        VideoFrame.I420Buffer tinyI420 = null;
        try {
            tinyBuf = tex.cropAndScale(0, 0, srcW, srcH, scaledSrcW, scaledSrcH);
            if (tinyBuf instanceof VideoFrame.TextureBuffer tinyTex) {
                tinyI420 = yuvConverter.convert(tinyTex);
            } else if (tinyBuf != null) {
                tinyI420 = tinyBuf.toI420();
            }
            if (tinyI420 != null) {
                ensureWorkBitmaps(workW, workH);
                int[] pixels = workUprightPixels;
                Bitmap uprightBmp = workUprightBitmap;
                if (pixels != null && uprightBmp != null) {
                    tinyI420ToRotatedArgb(tinyI420, scaledSrcW, scaledSrcH, rotation, pixels, workW, workH);
                    uprightBmp.setPixels(pixels, 0, workW, 0, 0, workW, workH);
                    scheduleAsyncSegmentation(uprightBmp);
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (tinyI420 != null) {
                tinyI420.release();
            }
            if (tinyBuf != null) {
                tinyBuf.release();
            }
        }

        if (glFailed) {
            return null;
        }

        GlTextureFrameBuffer targetOutputFbo;
        try {
            ensureGlResources(outW, outH);

            byte[] maskBytes = pendingMaskBytes;
            if (maskDirty && maskBytes != null && pendingMaskW > 0 && pendingMaskH > 0) {
                uploadMaskTexture(maskBytes, pendingMaskW, pendingMaskH);
                maskDirty = false;
            }
            if (uploadedMaskW <= 0 || uploadedMaskH <= 0) {
                return null;
            }

            GlTextureFrameBuffer upright = uprightFbo;
            GlTextureFrameBuffer blurA = blurFboA;
            GlTextureFrameBuffer blurB = blurFboB;
            GlShader oesShader = oesCopyShader;
            GlShader copyShader = copy2dShader;
            GlShader blur = blurShader;
            GlShader composite = compositeShader;
            targetOutputFbo = useSecondOutputFbo ? outputFboB : outputFboA;
            if (upright == null || blurA == null || blurB == null || targetOutputFbo == null
                    || oesShader == null || copyShader == null || blur == null || composite == null) {
                return null;
            }
            useSecondOutputFbo = !useSecondOutputFbo;

            Matrix renderMatrix = new Matrix(tex.getTransformMatrix());
            renderMatrix.preTranslate(0.5f, 0.5f);
            renderMatrix.preRotate(rotation);
            renderMatrix.preTranslate(-0.5f, -0.5f);
            float[] glTexMatrix = RendererCommon.convertMatrixFromAndroidGraphicsMatrix(renderMatrix);

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, upright.getFrameBufferId());
            GLES20.glViewport(0, 0, outW, outH);
            if (tex.getType() == VideoFrame.TextureBuffer.Type.OES) {
                oesShader.useProgram();
                GLES20.glUniformMatrix4fv(oesShader.getUniformLocation("uTexMatrix"), 1, false, glTexMatrix, 0);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex.getTextureId());
                drawQuad(oesShader);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
            } else {
                copyShader.useProgram();
                GLES20.glUniformMatrix4fv(copyShader.getUniformLocation("uTexMatrix"), 1, false, glTexMatrix, 0);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex.getTextureId());
                drawQuad(copyShader);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            }
            int smallW = blurA.getWidth();
            int smallH = blurA.getHeight();
            // Downsample
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurA.getFrameBufferId());
            GLES20.glViewport(0, 0, smallW, smallH);
            copyShader.useProgram();
            GLES20.glUniformMatrix4fv(copyShader.getUniformLocation("uTexMatrix"), 1, false, IDENTITY_MATRIX, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, upright.getTextureId());
            drawQuad(copyShader);
            // Horz Blur
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurB.getFrameBufferId());
            GLES20.glViewport(0, 0, smallW, smallH);
            blur.useProgram();
            GLES20.glUniformMatrix4fv(blur.getUniformLocation("uTexMatrix"), 1, false, IDENTITY_MATRIX, 0);
            GLES20.glUniform2f(blur.getUniformLocation("uStep"), 1.5f / smallW, 0f);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurA.getTextureId());
            drawQuad(blur);
            // Vert Blur
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurA.getFrameBufferId());
            GLES20.glViewport(0, 0, smallW, smallH);
            blur.useProgram();
            GLES20.glUniformMatrix4fv(blur.getUniformLocation("uTexMatrix"), 1, false, IDENTITY_MATRIX, 0);
            GLES20.glUniform2f(blur.getUniformLocation("uStep"), 0f, 1.5f / smallH);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurB.getTextureId());
            drawQuad(blur);
            // Composite blur over
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetOutputFbo.getFrameBufferId());
            GLES20.glViewport(0, 0, outW, outH);
            composite.useProgram();
            GLES20.glUniformMatrix4fv(composite.getUniformLocation("uTexMatrix"), 1, false, IDENTITY_MATRIX, 0);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, upright.getTextureId());
            GLES20.glUniform1i(composite.getUniformLocation("sSharp"), 0);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurA.getTextureId());
            GLES20.glUniform1i(composite.getUniformLocation("sBlur"), 1);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId);
            GLES20.glUniform1i(composite.getUniformLocation("sMask"), 2);

            drawQuad(composite);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        } catch (RuntimeException e) {
            glFailed = true;
            return null;
        }

        Matrix outTransform = new Matrix();

        TextureBufferImpl outTexBuffer = new TextureBufferImpl(
                outW,
                outH,
                VideoFrame.TextureBuffer.Type.RGB,
                targetOutputFbo.getTextureId(),
                outTransform,
                surfaceTextureHelper.getHandler(),
                yuvConverter,
                null
        );
        return new VideoFrame(outTexBuffer, 0, frame.getTimestampNs());
    }

    private void drawQuad(GlShader shader) {
        int posLoc = shader.getAttribLocation("aPos");
        int texLoc = shader.getAttribLocation("aTexCoord");
        GLES20.glEnableVertexAttribArray(posLoc);
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, FULL_RECT_VERTICES);
        GLES20.glEnableVertexAttribArray(texLoc);
        GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 0, FULL_RECT_TEX_COORDS);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(posLoc);
        GLES20.glDisableVertexAttribArray(texLoc);
    }

    private void ensureGlResources(int outW, int outH) {
        if (oesCopyShader == null) {
            oesCopyShader = new GlShader(VERTEX_SHADER, PASS_OES_FRAG);
            copy2dShader = new GlShader(VERTEX_SHADER, PASS_2D_FRAG);
            blurShader = new GlShader(VERTEX_SHADER, BLUR_FRAG);
            compositeShader = new GlShader(VERTEX_SHADER, COMPOSITE_FRAG);
            int[] texIds = new int[1];
            GLES20.glGenTextures(1, texIds, 0);
            maskTextureId = texIds[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        }
        GlTextureFrameBuffer upright = uprightFbo;
        GlTextureFrameBuffer blurA = blurFboA;
        GlTextureFrameBuffer blurB = blurFboB;
        GlTextureFrameBuffer outA = outputFboA;
        GlTextureFrameBuffer outB = outputFboB;
        if (upright == null || blurA == null || blurB == null || outA == null || outB == null) {
            upright = new GlTextureFrameBuffer(GLES20.GL_RGBA);
            blurA = new GlTextureFrameBuffer(GLES20.GL_RGBA);
            blurB = new GlTextureFrameBuffer(GLES20.GL_RGBA);
            outA = new GlTextureFrameBuffer(GLES20.GL_RGBA);
            outB = new GlTextureFrameBuffer(GLES20.GL_RGBA);
            uprightFbo = upright;
            blurFboA = blurA;
            blurFboB = blurB;
            outputFboA = outA;
            outputFboB = outB;
        }

        if (upright.getWidth() != outW || upright.getHeight() != outH) {
            upright.setSize(outW, outH);
            outA.setSize(outW, outH);
            outB.setSize(outW, outH);
            int longSide = Math.max(outW, outH);
            float scale = longSide > MAX_BLUR_DIMENSION
                    ? (float) MAX_BLUR_DIMENSION / longSide
                    : 1f;
            int smallW = Math.max(16, Math.round(outW * scale));
            int smallH = Math.max(16, Math.round(outH * scale));
            blurA.setSize(smallW, smallH);
            blurB.setSize(smallW, smallH);
        }
    }

    private void uploadMaskTexture(byte[] maskBytes, int mw, int mh) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        ByteBuffer buf = ByteBuffer.allocateDirect(maskBytes.length).order(ByteOrder.nativeOrder());
        buf.put(maskBytes).position(0);
        if (uploadedMaskW != mw || uploadedMaskH != mh) {
            GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE,
                    mw, mh, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf
            );
            uploadedMaskW = mw;
            uploadedMaskH = mh;
        } else {
            GLES20.glTexSubImage2D(
                    GLES20.GL_TEXTURE_2D, 0, 0, 0,
                    mw, mh, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf
            );
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void ensureWorkBitmaps(int workW, int workH) {
        if (workUprightBitmap == null || workUprightBitmap.getWidth() != workW || workUprightBitmap.getHeight() != workH) {
            if (workUprightBitmap != null) {
                workUprightBitmap.recycle();
            }
            if (mlInputBitmap != null) {
                mlInputBitmap.recycle();
            }
            workUprightBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888);
            workUprightPixels = new int[workW * workH];
            mlInputBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888);
            mlInputCanvas = new Canvas(mlInputBitmap);
        }
    }

    private void scheduleAsyncSegmentation(@NonNull Bitmap srcBitmap) {
        if (released || !mlBusy.compareAndSet(false, true)) {
            return;
        }
        Canvas canvas = mlInputCanvas;
        Bitmap inputBmp = mlInputBitmap;
        if (canvas == null || inputBmp == null) {
            mlBusy.set(false);
            return;
        }
        canvas.drawBitmap(srcBitmap, 0f, 0f, null);
        final InputImage image = InputImage.fromBitmap(inputBmp, 0);
        mlExecutor.execute(() -> {
            if (released) {
                mlBusy.set(false);
                return;
            }
            segmenter.process(image)
                    .addOnSuccessListener(mask -> {
                        ByteBuffer buf = mask.getBuffer();
                        int mw = mask.getWidth();
                        int mh = mask.getHeight();
                        buf.rewind();
                        FloatBuffer fb = buf.asFloatBuffer();
                        int count = mw * mh;
                        byte[] bytes = new byte[count];
                        for (int i = 0; i < count; i++) {
                            int v = Math.round(fb.get(i) * 255f);
                            bytes[i] = (byte) (v < 0 ? 0 : (Math.min(v, 255)));
                        }
                        pendingMaskW = mw;
                        pendingMaskH = mh;
                        pendingMaskBytes = bytes;
                        maskDirty = true;
                        mlBusy.set(false);
                    })
                    .addOnFailureListener(e -> mlBusy.set(false));
        });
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

    public void release() {
        released = true;
        mlExecutor.shutdownNow();
        try {
            segmenter.close();
        } catch (Exception ignored) {
        }
        surfaceTextureHelper.getHandler().post(() -> {
            if (oesCopyShader != null) {
                oesCopyShader.release();
                oesCopyShader = null;
            }
            if (copy2dShader != null) {
                copy2dShader.release();
                copy2dShader = null;
            }
            if (blurShader != null) {
                blurShader.release();
                blurShader = null;
            }
            if (compositeShader != null) {
                compositeShader.release();
                compositeShader = null;
            }
            if (uprightFbo != null) {
                uprightFbo.release();
                uprightFbo = null;
            }
            if (blurFboA != null) {
                blurFboA.release();
                blurFboA = null;
            }
            if (blurFboB != null) {
                blurFboB.release();
                blurFboB = null;
            }
            if (outputFboA != null) {
                outputFboA.release();
                outputFboA = null;
            }
            if (outputFboB != null) {
                outputFboB.release();
                outputFboB = null;
            }
            if (maskTextureId != 0) {
                GLES20.glDeleteTextures(1, new int[]{maskTextureId}, 0);
                maskTextureId = 0;
            }
            try {
                yuvConverter.release();
            } catch (Exception ignored) {
            }
        });
        if (workUprightBitmap != null) {
            workUprightBitmap.recycle();
            workUprightBitmap = null;
        }
        if (mlInputBitmap != null) {
            mlInputBitmap.recycle();
            mlInputBitmap = null;
        }
    }
}