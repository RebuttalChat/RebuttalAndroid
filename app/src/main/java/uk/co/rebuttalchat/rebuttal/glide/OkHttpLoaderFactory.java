package uk.co.rebuttalchat.rebuttal.glide;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;

import java.io.InputStream;

import okhttp3.OkHttpClient;

public record OkHttpLoaderFactory(@NonNull OkHttpClient client)
        implements ModelLoaderFactory<GlideUrl, InputStream> {

    @NonNull
    @Override
    public ModelLoader<GlideUrl, InputStream> build(@NonNull MultiModelLoaderFactory multiFactory) {
        return new ModelLoader<>() {
            @Override
            public LoadData<InputStream> buildLoadData(
                    @NonNull GlideUrl url, int width, int height, @NonNull Options options) {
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
