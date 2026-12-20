package uk.co.rebuttalchat.rebuttal;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Picture;
import android.graphics.drawable.PictureDrawable;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Priority;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.ResourceDecoder;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.Resource;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.load.resource.SimpleResource;
import com.bumptech.glide.load.resource.transcode.ResourceTranscoder;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;
import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGParseException;

import java.io.IOException;
import java.io.InputStream;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

@GlideModule
public final class RebuttalGlideModule extends AppGlideModule {
    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        builder.setDiskCache(new InternalCacheDiskCacheFactory(
                context, "image_cache_v2", 150L * 1024L * 1024L));

        builder.setDefaultRequestOptions(new RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.DATA));
    }
    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        ProfileStore store = new ProfileStore(context.getApplicationContext());
        OkHttpClient client = TlsClientFactory.forProfileStore(store);
        Context appCtx = context.getApplicationContext();
        SvgBitmapDecoder streamSvgDecoder = new SvgBitmapDecoder(appCtx, glide.getBitmapPool());
        registry.replace(GlideUrl.class, InputStream.class, new OkHttpLoaderFactory(client))
                .prepend(InputStream.class, Bitmap.class, streamSvgDecoder)
                .prepend(java.nio.ByteBuffer.class, Bitmap.class, new SvgByteBufferBitmapDecoder(streamSvgDecoder));
    }

    @Override
    public boolean isManifestParsingEnabled() {
        return false;
    }

    private record OkHttpLoaderFactory(
            OkHttpClient client) implements ModelLoaderFactory<GlideUrl, InputStream> {

        @NonNull
            @Override
            public ModelLoader<GlideUrl, InputStream> build(@NonNull MultiModelLoaderFactory multiFactory) {
                return new ModelLoader<>() {
                    @Override
                    public LoadData<InputStream> buildLoadData(@NonNull GlideUrl url, int width, int height, @NonNull Options options) {
                        return new LoadData<>(url, new OkHttpStreamFetcher(client, url));
                    }

                    @Override
                    public boolean handles(@NonNull GlideUrl url) {
                        return true;
                    }
                };
            }

            @Override
            public void teardown() {
            }
        }

    private static final class OkHttpStreamFetcher implements DataFetcher<InputStream> {
        private final OkHttpClient client;
        private final GlideUrl url;
        private volatile Call call;
        private ResponseBody responseBody;
        private InputStream stream;

        OkHttpStreamFetcher(OkHttpClient client, GlideUrl url) {
            this.client = client;
            this.url = url;
        }

        @Override
        public void loadData(@NonNull Priority priority, @NonNull DataCallback<? super InputStream> callback) {
            Request.Builder reqBuilder = new Request.Builder().url(url.toStringUrl());
            url.getHeaders().forEach(reqBuilder::addHeader);
            call = client.newCall(reqBuilder.build());
            call.enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call c, @NonNull IOException e) {
                    callback.onLoadFailed(e);
                }

                @Override
                public void onResponse(@NonNull Call c, @NonNull Response response) {
                    responseBody = response.body();
                    if (response.isSuccessful() && responseBody != null) {
                        stream = responseBody.byteStream();
                        callback.onDataReady(stream);
                    } else {
                        callback.onLoadFailed(new IOException("HTTP " + response.code()));
                    }
                }
            });
        }

        @Override
        public void cleanup() {
            try { if (stream != null) stream.close(); } catch (IOException ignored) {}
            if (responseBody != null) responseBody.close();
        }

        @Override
        public void cancel() {
            Call c = call;
            if (c != null) c.cancel();
        }

        @NonNull
        @Override
        public Class<InputStream> getDataClass() { return InputStream.class; }

        @NonNull
        @Override
        public DataSource getDataSource() { return DataSource.REMOTE; }
    }

    private static final class SvgBitmapDecoder implements ResourceDecoder<InputStream, Bitmap> {
        private final Context appContext;
        private final com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool bitmapPool;

        SvgBitmapDecoder(Context appContext, com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool bitmapPool) {
            this.appContext = appContext;
            this.bitmapPool = bitmapPool;
        }


        @Override
        public boolean handles(@NonNull InputStream source, @NonNull Options options) throws IOException {
            source.mark(512);
            byte[] buf = new byte[512];
            int read = source.read(buf);
            source.reset();
            if (read <= 0) {
                return false;
            }
            String head = new String(buf, 0, read, java.nio.charset.StandardCharsets.UTF_8).trim().toLowerCase();
            return head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"));
        }

        private int resolveThemeOnSurfaceColor() {
            ClientPreferences pref = new ClientPreferences(appContext);
            boolean isLight = pref.isLightTheme();
            ThemeFamily family = pref.getThemeFamily();
            int styleRes = isLight ? family.lightStyleRes : family.darkStyleRes;
            android.content.res.Resources.Theme theme = appContext.getResources().newTheme();
            theme.applyStyle(styleRes, true);
            android.util.TypedValue tv = new android.util.TypedValue();
            if (theme.resolveAttribute(R.attr.iconCurrentColor, tv, true)) {
                return tv.data;
            }
            return isLight ? android.graphics.Color.BLACK : android.graphics.Color.WHITE;
        }

        @Override
        public Resource<Bitmap> decode(@NonNull InputStream source, int width, int height, @NonNull Options options)
                throws IOException {
            try {
                SVG svg = SVG.getFromInputStream(source);

                float docW = svg.getDocumentWidth();
                float docH = svg.getDocumentHeight();
                android.graphics.RectF viewBox = svg.getDocumentViewBox();

                if (viewBox == null && docW > 0 && docH > 0) {
                    svg.setDocumentViewBox(0f, 0f, docW, docH);
                    viewBox = svg.getDocumentViewBox();
                }

                float intrinsicW = (viewBox != null && viewBox.width() > 0) ? viewBox.width() : (docW > 0 ? docW : 256f);
                float intrinsicH = (viewBox != null && viewBox.height() > 0) ? viewBox.height() : (docH > 0 ? docH : 256f);
                float aspect = intrinsicW / intrinsicH;

                int maxW = (width != com.bumptech.glide.request.target.Target.SIZE_ORIGINAL && width > 0) ? width : 256;
                int maxH = (height != com.bumptech.glide.request.target.Target.SIZE_ORIGINAL && height > 0) ? height : 256;

                int targetW;
                int targetH;
                if (maxW / (float) maxH > aspect) {
                    targetH = maxH;
                    targetW = Math.max(1, Math.round(maxH * aspect));
                } else {
                    targetW = maxW;
                    targetH = Math.max(1, Math.round(maxW / aspect));
                }

                svg.setDocumentWidth(targetW);
                svg.setDocumentHeight(targetH);
                svg.setDocumentPreserveAspectRatio(com.caverock.androidsvg.PreserveAspectRatio.LETTERBOX);

                int onSurface = resolveThemeOnSurfaceColor();
                String rgba = String.format(
                        java.util.Locale.US,
                        "rgba(%d, %d, %d, %.3f)",
                        android.graphics.Color.red(onSurface),
                        android.graphics.Color.green(onSurface),
                        android.graphics.Color.blue(onSurface),
                        android.graphics.Color.alpha(onSurface) / 255f
                );
                com.caverock.androidsvg.RenderOptions renderOpts =
                        new com.caverock.androidsvg.RenderOptions().css("svg { color: " + rgba + "; }");

                Bitmap bitmap = bitmapPool.get(targetW, targetH, Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(android.graphics.Color.TRANSPARENT);
                android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
                svg.renderToCanvas(canvas, renderOpts);
                return com.bumptech.glide.load.resource.bitmap.BitmapResource.obtain(bitmap, bitmapPool);
            } catch (SVGParseException ex) {
                throw new IOException("Cannot load SVG", ex);
            }
        }
    }
    private static final class SvgByteBufferBitmapDecoder implements ResourceDecoder<java.nio.ByteBuffer, Bitmap> {
        private final SvgBitmapDecoder streamDecoder;

        SvgByteBufferBitmapDecoder(SvgBitmapDecoder streamDecoder) {
            this.streamDecoder = streamDecoder;
        }

        @Override
        public boolean handles(@NonNull java.nio.ByteBuffer source, @NonNull Options options) throws IOException {
            return streamDecoder.handles(
                    com.bumptech.glide.util.ByteBufferUtil.toStream(source.asReadOnlyBuffer()), options);
        }

        @Override
        public Resource<Bitmap> decode(@NonNull java.nio.ByteBuffer source, int width, int height, @NonNull Options options)
                throws IOException {
            return streamDecoder.decode(
                    com.bumptech.glide.util.ByteBufferUtil.toStream(source.asReadOnlyBuffer()), width, height, options);
        }

    }

}
