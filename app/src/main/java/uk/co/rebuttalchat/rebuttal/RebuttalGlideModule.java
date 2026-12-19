package uk.co.rebuttalchat.rebuttal;

import android.content.Context;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Priority;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;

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

@GlideModule
public final class RebuttalGlideModule extends AppGlideModule {
    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        builder.setDiskCache(new InternalCacheDiskCacheFactory(
                context, 150L * 1024L * 1024L));
        builder.setDefaultRequestOptions(new RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.ALL));
    }
    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        ProfileStore store = new ProfileStore(context.getApplicationContext());
        OkHttpClient client = TlsClientFactory.forProfileStore(store);
        registry.replace(GlideUrl.class, InputStream.class, new OkHttpLoaderFactory(client));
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
}
