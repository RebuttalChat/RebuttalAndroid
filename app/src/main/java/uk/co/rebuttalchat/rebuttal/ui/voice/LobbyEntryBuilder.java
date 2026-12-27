package uk.co.rebuttalchat.rebuttal.ui.voice;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class LobbyEntryBuilder {
    private final String baseName;
    @Nullable
    private final String avatarUrl;
    private int count = 0;
    private boolean anyTalking = false;
    private boolean anyWebcam = false;
    private boolean anyLivestream = false;

    public LobbyEntryBuilder(@NonNull String baseName, @Nullable String avatarUrl) {
        this.baseName = baseName;
        this.avatarUrl = avatarUrl;
    }

    public void recordPeer(boolean talking, boolean webcam, boolean livestreaming) {
        count++;
        if (talking) {
            anyTalking = true;
        }
        if (webcam) {
            anyWebcam = true;
        }
        if (livestreaming) {
            anyLivestream = true;
        }
    }

    @NonNull
    public LobbyEntry build(
            @NonNull String speakingLabel,
            @NonNull String liveLabel,
            @NonNull String cameraLabel,
            @NonNull String defaultVoiceLabel
    ) {
        String label = count > 1 ? (baseName + " (" + count + ")") : baseName;
        String status;
        if (anyTalking) {
            status = speakingLabel;
        } else if (anyLivestream) {
            status = liveLabel;
        } else if (anyWebcam) {
            status = cameraLabel;
        } else {
            status = defaultVoiceLabel;
        }
        return new LobbyEntry(label, avatarUrl, status);
    }
}
