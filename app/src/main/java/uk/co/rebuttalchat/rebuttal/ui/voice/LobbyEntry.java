package uk.co.rebuttalchat.rebuttal.ui.voice;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public record LobbyEntry(
        @NonNull String displayName,
        @Nullable String avatarUrl,
        @NonNull String statusText
) {}
