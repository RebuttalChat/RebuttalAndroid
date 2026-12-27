package uk.co.rebuttalchat.rebuttal.ui.fullscreen;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

public record GalleryItem(
        @NonNull String imageUrl,
        @Nullable String thumbnailUrl,
        @NonNull String mimeType,
        @NonNull String senderName,
        @Nullable String senderAvatarUrl,
        long createdAtMs
) {
    public boolean isVideo() {
        return mimeType.toLowerCase(Locale.ROOT).startsWith("video/");
    }

    public boolean isAudio() {
        return mimeType.toLowerCase(Locale.ROOT).startsWith("audio/");
    }
}