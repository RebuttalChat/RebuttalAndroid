package uk.co.rebuttalchat.rebuttal.glide;

import android.util.Log;

import androidx.annotation.NonNull;

import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;

import java.io.IOException;
import java.io.InputStream;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class OkHttpStreamFetcher implements DataFetcher<InputStream> {
    private final OkHttpClient client;
    private final GlideUrl url;
    private volatile Call call;
    private ResponseBody responseBody;
    private InputStream stream;

    public OkHttpStreamFetcher(@NonNull OkHttpClient client, @NonNull GlideUrl url) {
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
                Log.e("GlideFetch", "Failed: " + url, e);
                callback.onLoadFailed(e);
            }

            @Override
            public void onResponse(@NonNull Call c, @NonNull Response response) {
                Log.e("GlideFetch", "onResponse");

                ResponseBody body = response.body();
                if (response.isSuccessful() && body != null) {
                    responseBody = body;
                    stream = body.byteStream();
                    callback.onDataReady(stream);
                } else {
                    if (body != null) {
                        body.close();
                    }
                    callback.onLoadFailed(new IOException("HTTP " + response.code()));
                }
            }
        });
    }

    @Override
    public void cleanup() {
        try {
            if (stream != null) {
                stream.close();
            }
        } catch (IOException ignored) {
        }
        if (responseBody != null) {
            responseBody.close();
        }
    }

    @Override
    public void cancel() {
        Call c = call;
        if (c != null) {
            c.cancel();
        }
    }

    @NonNull
    @Override
    public Class<InputStream> getDataClass() {
        return InputStream.class;
    }

    @NonNull
    @Override
    public DataSource getDataSource() {
        return DataSource.REMOTE;
    }
}
