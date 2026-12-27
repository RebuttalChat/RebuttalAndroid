package uk.co.rebuttalchat.rebuttal;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;

import java.io.InputStream;
import java.nio.ByteBuffer;

import okhttp3.OkHttpClient;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;
import uk.co.rebuttalchat.rebuttal.glide.OkHttpLoaderFactory;
import uk.co.rebuttalchat.rebuttal.glide.SvgBitmapDecoder;
import uk.co.rebuttalchat.rebuttal.glide.SvgByteBufferBitmapDecoder;

@GlideModule
public final class RebuttalGlideModule extends AppGlideModule {
    private static final String DISK_CACHE_DIR = "image_cache_v2";
    private static final long DISK_CACHE_BYTES = 150L * 1024L * 1024L;

    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        builder.setDiskCache(new InternalCacheDiskCacheFactory(
                context, DISK_CACHE_DIR, DISK_CACHE_BYTES));

        builder.setDefaultRequestOptions(new RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.DATA));
    }

    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        Context appCtx = context.getApplicationContext();
        ProfileStore store = new ProfileStore(appCtx);
        OkHttpClient client = TlsClientFactory.forProfileStore(store);
        SvgBitmapDecoder streamSvgDecoder = new SvgBitmapDecoder(appCtx, glide.getBitmapPool());

        registry.replace(GlideUrl.class, InputStream.class, new OkHttpLoaderFactory(client))
                .prepend(InputStream.class, Bitmap.class, streamSvgDecoder)
                .prepend(ByteBuffer.class, Bitmap.class, new SvgByteBufferBitmapDecoder(streamSvgDecoder));
    }

    @Override
    public boolean isManifestParsingEnabled() {
        return false;
    }
}
