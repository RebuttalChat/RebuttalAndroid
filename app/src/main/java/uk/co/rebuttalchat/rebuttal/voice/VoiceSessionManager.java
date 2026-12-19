package uk.co.rebuttalchat.rebuttal.voice;

import android.content.Context;

import androidx.annotation.NonNull;

import uk.co.rebuttalchat.java.protocol.V1StcPacket;
import uk.co.rebuttalchat.rebuttal.connect.Profile;

public final class VoiceSessionManager {
    private final Context appContext;
    private static volatile VoiceSessionManager instance;

    public static VoiceSessionManager getInstance(Context context) {
       if (instance == null) {
            synchronized (VoiceSessionManager.class) {
                if (instance == null) {
                    instance = new VoiceSessionManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }
    private VoiceSessionManager(Context appContext) {
        this.appContext = appContext;
    }


    public void toggleMic() {
        // TODO
    }

    public boolean isLocalWebcamEnabled() {
        return false; // TODO
    }

    public void toggleWebcam() {
        // TODO
    }

    public void leaveVoiceRoom() {
        // TODO
    }

    public void onProfileDisconnected(@NonNull Profile profile) {
        // TODO
    }

    public void onPacketFromProfile(Profile profile, V1StcPacket packet) {
        // TODO
    }

    public void notifyPreviewSettingsChanged() {
        // TODO
    }

    public void updateBlurSettings(boolean enabled, boolean hardware) {
        // TODO
    }

    public void restartCameraCaptureIfActive() {
        // TODO
    }
}