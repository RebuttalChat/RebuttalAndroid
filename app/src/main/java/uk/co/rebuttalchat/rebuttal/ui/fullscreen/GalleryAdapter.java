package uk.co.rebuttalchat.rebuttal.ui.fullscreen;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.MediaController;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;
import uk.co.rebuttalchat.rebuttal.databinding.ItemFullscreenImagePageBinding;

final class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.PageViewHolder> {

    private final Context ctx;
    private final Dialog dialog;
    private final ViewPager2 viewPager;
    private final List<GalleryItem> items;
    private final ExecutorService videoFetchExecutor;
    private final AtomicReference<VideoView> activeVideoRef;
    private volatile OkHttpClient videoHttpClient;

    GalleryAdapter(
            @NonNull Context ctx,
            @NonNull Dialog dialog,
            @NonNull ViewPager2 viewPager,
            @NonNull List<GalleryItem> items,
            @NonNull ExecutorService videoFetchExecutor,
            @NonNull AtomicReference<VideoView> activeVideoRef
    ) {
        this.ctx = ctx;
        this.dialog = dialog;
        this.viewPager = viewPager;
        this.items = items;
        this.videoFetchExecutor = videoFetchExecutor;
        this.activeVideoRef = activeVideoRef;
    }

    @NonNull
    @Override
    public PageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new PageViewHolder(ItemFullscreenImagePageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull PageViewHolder holder, int position) {
        GalleryItem item = items.get(position);
        holder.binding.vvPageVideo.stopPlayback();
        holder.binding.vvPageVideo.setVisibility(View.GONE);
        holder.binding.pbPageLoading.setVisibility(View.GONE);
        holder.binding.tivPageImage.setVisibility(View.VISIBLE);
        holder.binding.tivPageImage.setImageDrawable(null);
        holder.binding.tivPageImage.resetZoom();

        if (item.isVideo()) {
            bindVideoPage(holder, item);
            return;
        }
        bindImagePage(holder, item);
    }

    private void bindVideoPage(@NonNull PageViewHolder holder, @NonNull GalleryItem item) {
        viewPager.setUserInputEnabled(true);
        holder.binding.tivPageImage.setVisibility(View.GONE);
        holder.binding.vvPageVideo.setVisibility(View.VISIBLE);
        holder.binding.pbPageLoading.setVisibility(View.VISIBLE);

        MediaController controller = new MediaController(ctx) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        dialog.dismiss();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        controller.setAnchorView(holder.binding.vvPageVideo);
        holder.binding.vvPageVideo.setMediaController(controller);

        holder.binding.vvPageVideo.setOnPreparedListener(mp -> {
            holder.binding.pbPageLoading.setVisibility(View.GONE);
            mp.setLooping(false);
            activeVideoRef.set(holder.binding.vvPageVideo);
            holder.binding.vvPageVideo.start();
        });
        holder.binding.vvPageVideo.setOnErrorListener((mp, what, extra) -> {
            holder.binding.pbPageLoading.setVisibility(View.GONE);
            return true;
        });

        videoFetchExecutor.execute(() -> {
            try {
                File cacheDir = new File(ctx.getCacheDir(), "video_preview");
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs();
                }
                String ext = item.mimeType().toLowerCase(Locale.ROOT).contains("webm") ? ".webm" : ".mp4";
                File cachedVideo = new File(cacheDir, Integer.toHexString(item.imageUrl().hashCode()) + ext);
                if (!cachedVideo.exists() || cachedVideo.length() == 0L) {
                    OkHttpClient client = getOrCreateVideoClient();
                    Request req = new Request.Builder().url(item.imageUrl()).build();
                    try (Response resp = client.newCall(req).execute()) {
                        if (!resp.isSuccessful() || resp.body() == null) {
                            throw new IOException("HTTP " + resp.code());
                        }
                        File tmpFile = new File(cacheDir, cachedVideo.getName() + ".tmp");
                        try (InputStream in = resp.body().byteStream();
                             FileOutputStream out = new FileOutputStream(tmpFile)) {
                            byte[] buf = new byte[8192];
                            int len;
                            while ((len = in.read(buf)) != -1) {
                                out.write(buf, 0, len);
                            }
                        }
                        if (!tmpFile.renameTo(cachedVideo)) {
                            throw new IOException("Failed to finalize cached video");
                        }
                    }
                }

                holder.binding.vvPageVideo.post(() -> {
                    int currentPos = holder.getBindingAdapterPosition();
                    if (dialog.isShowing()
                            && currentPos != RecyclerView.NO_POSITION
                            && items.get(currentPos).imageUrl().equals(item.imageUrl())) {
                        holder.binding.vvPageVideo.setVideoURI(Uri.fromFile(cachedVideo));
                    }
                });
            } catch (Exception e) {
                holder.binding.pbPageLoading.post(() -> holder.binding.pbPageLoading.setVisibility(View.GONE));
            }
        });
    }

    private void bindImagePage(@NonNull PageViewHolder holder, @NonNull GalleryItem item) {
        RequestBuilder<Drawable> request = Glide.with(ctx).load(item.imageUrl());
        if (item.thumbnailUrl() != null && !item.thumbnailUrl().isEmpty()) {
            request = request.thumbnail(Glide.with(ctx).load(item.thumbnailUrl()));
        }

        request.into(new CustomTarget<Drawable>() {
            @Override
            public void onResourceReady(
                    @NonNull Drawable resource,
                    @Nullable Transition<? super Drawable> transition
            ) {
                holder.binding.tivPageImage.setImageDrawable(resource);
                holder.binding.tivPageImage.resetZoom();
            }

            @Override
            public void onLoadCleared(@Nullable Drawable placeholder) {
                holder.binding.tivPageImage.setImageDrawable(null);
            }

            @Override
            public void onLoadFailed(@Nullable Drawable errorDrawable) {
                if (holder.binding.tivPageImage.getDrawable() == null) {
                    holder.binding.tivPageImage.setImageResource(R.drawable.bg_image_placeholder);
                }
            }
        });

        holder.binding.tivPageImage.setOnClickListener(v -> {
            if (!holder.binding.tivPageImage.isZoomed()) {
                dialog.dismiss();
            }
        });
        holder.binding.tivPageImage.setOnTouchImageViewListener(() ->
                viewPager.setUserInputEnabled(!holder.binding.tivPageImage.isZoomed()));
    }

    @NonNull
    private OkHttpClient getOrCreateVideoClient() {
        OkHttpClient client = videoHttpClient;
        if (client == null) {
            client = TlsClientFactory.forProfileStore(SessionRepository.getInstance(ctx).getProfileStore());
            videoHttpClient = client;
        }
        return client;
    }

    @Override
    public void onViewRecycled(@NonNull PageViewHolder holder) {
        holder.binding.vvPageVideo.stopPlayback();
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class PageViewHolder extends RecyclerView.ViewHolder {
        final ItemFullscreenImagePageBinding binding;

        PageViewHolder(@NonNull ItemFullscreenImagePageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}