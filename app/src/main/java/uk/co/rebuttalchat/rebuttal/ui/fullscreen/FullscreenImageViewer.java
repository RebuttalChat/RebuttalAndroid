package uk.co.rebuttalchat.rebuttal.ui.fullscreen;

import android.app.Dialog;
import android.content.Context;
import android.text.format.DateUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.DialogImageViewerBinding;

public final class FullscreenImageViewer {
    private FullscreenImageViewer() {}

    public static void show(
            @NonNull Context ctx,
            @NonNull List<GalleryItem> rawItems,
            int initialIndex
    ) {
        if (rawItems.isEmpty()) {
            return;
        }
        List<GalleryItem> itemsNewestFirst = new ArrayList<>(rawItems.size());
        int adjustedStart = 0;
        for (int i = 0; i < rawItems.size(); i++) {
            GalleryItem candidate = rawItems.get(i);
            if (candidate.isAudio()) {
                continue;
            }
            if (i <= initialIndex) {
                adjustedStart = itemsNewestFirst.size();
            }
            itemsNewestFirst.add(candidate);
        }
        if (itemsNewestFirst.isEmpty()) {
            return;
        }
        int clampedStart = Math.max(0, Math.min(itemsNewestFirst.size() - 1, adjustedStart));

        Dialog dialog = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        DialogImageViewerBinding binding = DialogImageViewerBinding.inflate(LayoutInflater.from(ctx));
        dialog.setContentView(binding.getRoot());
        dialog.setCancelable(true);
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dialog.dismiss();
                return true;
            }
            return false;
        });

        ExecutorService videoFetchExecutor = Executors.newSingleThreadExecutor();
        AtomicReference<VideoView> activeVideoRef = new AtomicReference<>();

        dialog.setOnDismissListener(d -> {
            VideoView vv = activeVideoRef.getAndSet(null);
            if (vv != null) {
                vv.stopPlayback();
            }
            videoFetchExecutor.shutdownNow();
        });

        binding.btnCloseImageViewer.setOnClickListener(v -> dialog.dismiss());

        GalleryAdapter pagerAdapter = new GalleryAdapter(
                ctx, dialog, binding.vpFullscreenImages, itemsNewestFirst, videoFetchExecutor, activeVideoRef);
        binding.vpFullscreenImages.setAdapter(pagerAdapter);
        updateHeader(binding, itemsNewestFirst, clampedStart);

        binding.vpFullscreenImages.post(() -> {
            binding.vpFullscreenImages.setCurrentItem(clampedStart, false);
            updateHeader(binding, itemsNewestFirst, clampedStart);
        });
        binding.vpFullscreenImages.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                VideoView prev = activeVideoRef.getAndSet(null);
                if (prev != null) {
                    prev.pause();
                }
                binding.vpFullscreenImages.setUserInputEnabled(true);
                updateHeader(binding, itemsNewestFirst, position);
            }
        });
        dialog.show();
    }

    private static void updateHeader(
            @NonNull DialogImageViewerBinding binding,
            @NonNull List<GalleryItem> items,
            int pos
    ) {
        Context ctx = binding.getRoot().getContext();
        GalleryItem item = items.get(pos);

        binding.tvViewerSenderName.setText(item.senderName());
        if (item.senderAvatarUrl() != null && !item.senderAvatarUrl().isEmpty()) {
            Glide.with(binding.ivViewerSenderAvatar)
                    .load(item.senderAvatarUrl())
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .error(R.drawable.ic_launcher_foreground)
                    .into(binding.ivViewerSenderAvatar);
        } else {
            binding.ivViewerSenderAvatar.setImageResource(R.drawable.ic_launcher_foreground);
        }

        long ts = item.createdAtMs();
        String formattedTs = ts > 0L
                ? DateUtils.formatDateTime(
                ctx,
                ts,
                DateUtils.FORMAT_SHOW_DATE
                        | DateUtils.FORMAT_SHOW_TIME
                        | DateUtils.FORMAT_ABBREV_MONTH
        )
                : "";
        binding.tvViewerTimestamp.setText(formattedTs);

        binding.tvImageCounter.setText(
                ctx.getString(R.string.image_gallery_counter, pos + 1, items.size())
        );
    }
}