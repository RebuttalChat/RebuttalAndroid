package uk.co.rebuttalchat.rebuttal.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import androidx.annotation.NonNull;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;

public final class ClientPreferences {
    private static final String PREFS = "rebuttal_settings";
    private static final String KEY_ONBOARDING_COMPLETE = "onboarding_complete";
    private static final String KEY_CHAT_BUBBLES_ENABLED = "chat_bubbles_enabled";
    private static final String KEY_BACKGROUND_SERVICE_ENABLED = "background_service_enabled";
    private static final String KEY_NOISE_SUPPRESSION = "audio_noise_suppression";
    private static final String KEY_ECHO_CANCELLATION = "audio_echo_cancellation";
    private static final String KEY_VOICE_TRIGGER = "audio_voice_trigger";
    private static final String KEY_FLIP_CAMERA = "video_flip_camera";
    private static final String KEY_BLUR_BACKGROUND = "video_blur_background";
    private static final String KEY_STREAM_RES = "stream_max_resolution";
    private static final String KEY_STREAM_FPS = "stream_max_fps";
    private static final String KEY_HARDWARE_BLUR = "hardware_blue";
    private static final String KEY_THEME_FAMILY = "selected_theme_family";
    private static final String KEY_NIGHT_PREF = "selected_night_pref";
    private static final String KEY_CHAT_LAYOUT = "chat_layout_mode";
    private static final String KEY_SWIPE_MESSAGE_RIGHT = "swipe_message_right";
    private static final String KEY_SWIPE_MESSAGE_LEFT = "swipe_message_left";
    private static final String KEY_COMPRESS_UPLOADS = "compress_uploads_before_send";
    private static final String KEY_FONT_OVERRIDE = "font_override";
    private final SharedPreferences prefs;
    private final Context appCtx;

    @NonNull
    public FontOverride getFontOverride() {
        return FontOverride.fromName(prefs.getString(KEY_FONT_OVERRIDE, FontOverride.THEME_DEFAULT.name()));
    }

    public void setFontOverride(@NonNull FontOverride font) {
        prefs.edit().putString(KEY_FONT_OVERRIDE, font.name()).apply();
    }
    public ThemeFamily getThemeFamily() {
        String raw = prefs.getString(KEY_THEME_FAMILY, ThemeFamily.BUBBLEGUM.name());
        try {
            return ThemeFamily.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return ThemeFamily.BUBBLEGUM;
        }
    }

    public void setThemeFamily(ThemeFamily family) {
        prefs.edit().putString(KEY_THEME_FAMILY, family.name()).apply();
        ThemeManager.onThemeChanged(appCtx);
    }

    public DarkPreference getNightPreference() {
        String raw = prefs.getString(KEY_NIGHT_PREF, DarkPreference.FOLLOW_SYSTEM.name());
        try {
            return DarkPreference.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DarkPreference.FOLLOW_SYSTEM;
        }
    }

    public boolean isLightTheme() {
        DarkPreference pref = getNightPreference();
        if (pref == DarkPreference.LIGHT) {
            return true;
        }
        if (pref == DarkPreference.DARK) {
            return false;
        }

        int uiMode = appCtx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode != Configuration.UI_MODE_NIGHT_YES;
    }

    public void setNightPreference(DarkPreference pref) {
        prefs.edit().putString(KEY_NIGHT_PREF, pref.name()).apply();
        ThemeManager.onThemeChanged(appCtx);
    }

    public ChatLayoutMode getChatLayoutMode() {
        String raw = prefs.getString(KEY_CHAT_LAYOUT, ChatLayoutMode.BUBBLES.name());
        try {
            return ChatLayoutMode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return ChatLayoutMode.BUBBLES;
        }
    }

    public void setChatLayoutMode(ChatLayoutMode mode) {
        prefs.edit().putString(KEY_CHAT_LAYOUT, mode.name()).apply();
    }

    public MessageSwipeAction getSwipeMessageRight() {
        String raw = prefs.getString(KEY_SWIPE_MESSAGE_RIGHT, MessageSwipeAction.REPLY.name());
        return MessageSwipeAction.fromName(raw, MessageSwipeAction.REPLY);
    }

    public void setSwipeMessageRight(MessageSwipeAction action) {
        prefs.edit().putString(KEY_SWIPE_MESSAGE_RIGHT, action.name()).apply();
    }

    public MessageSwipeAction getSwipeMessageLeft() {
        String raw = prefs.getString(KEY_SWIPE_MESSAGE_LEFT, MessageSwipeAction.REACT.name());
        return MessageSwipeAction.fromName(raw, MessageSwipeAction.REACT);
    }

    public void setSwipeMessageLeft(MessageSwipeAction action) {
        prefs.edit().putString(KEY_SWIPE_MESSAGE_LEFT, action.name()).apply();
    }

    public boolean isCompressUploadsEnabled() {
        return prefs.getBoolean(KEY_COMPRESS_UPLOADS, true);
    }

    public void setCompressUploadsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_COMPRESS_UPLOADS, enabled).apply();
    }

    public boolean isHardwareBlur() {
        return prefs.getBoolean(KEY_HARDWARE_BLUR, true);
    }

    public void setHardwareBlur(boolean enabled) {
        prefs.edit().putBoolean(KEY_HARDWARE_BLUR, enabled).apply();
    }
    public boolean isChatBubblesEnabled() {
        return prefs.getBoolean(KEY_CHAT_BUBBLES_ENABLED, true);
    }

    public void setChatBubblesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHAT_BUBBLES_ENABLED, enabled).apply();
    }

    public ClientPreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.appCtx = context;
    }

    public boolean isBackgroundServiceEnabled() {
        return prefs.getBoolean(KEY_BACKGROUND_SERVICE_ENABLED, true);
    }

    public void setBackgroundServiceEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BACKGROUND_SERVICE_ENABLED, enabled).apply();
    }

    public boolean isOnboardingComplete() { return prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false); }
    public void setOnboardingComplete(boolean v) { prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, v).apply(); }

    public boolean isNoiseSuppression() { return prefs.getBoolean(KEY_NOISE_SUPPRESSION, true); }
    public void setNoiseSuppression(boolean v) { prefs.edit().putBoolean(KEY_NOISE_SUPPRESSION, v).apply(); }

    public boolean isEchoCancellation() { return prefs.getBoolean(KEY_ECHO_CANCELLATION, true); }
    public void setEchoCancellation(boolean v) { prefs.edit().putBoolean(KEY_ECHO_CANCELLATION, v).apply(); }

    public boolean isVoiceTrigger() { return prefs.getBoolean(KEY_VOICE_TRIGGER, true); }
    public void setVoiceTrigger(boolean v) { prefs.edit().putBoolean(KEY_VOICE_TRIGGER, v).apply(); }

    public boolean isFlipCamera() { return prefs.getBoolean(KEY_FLIP_CAMERA, true); }
    public void setFlipCamera(boolean v) { prefs.edit().putBoolean(KEY_FLIP_CAMERA, v).apply(); }

    public boolean isBlurBackground() { return prefs.getBoolean(KEY_BLUR_BACKGROUND, false); }
    public void setBlurBackground(boolean v) { prefs.edit().putBoolean(KEY_BLUR_BACKGROUND, v).apply(); }

    public int getStreamMaxResolution() { return prefs.getInt(KEY_STREAM_RES, 720); }
    public void setStreamMaxResolution(int p) { prefs.edit().putInt(KEY_STREAM_RES, p).apply(); }

    public int getStreamMaxFps() { return prefs.getInt(KEY_STREAM_FPS, 30); }
    public void setStreamMaxFps(int fps) { prefs.edit().putInt(KEY_STREAM_FPS, fps).apply(); }

    private static String roomMuteKey(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId
    ) {
        return "room_mute_until_" + profileId + "_" + roomId;
    }

    public long getRoomMuteUntilMs(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId
    ) {
        String key = roomMuteKey(profileId, roomId);
        long until = prefs.getLong(key, 0L);
        if (until > 0L && until != Long.MAX_VALUE && until <= System.currentTimeMillis()) {
            prefs.edit().remove(key).apply();
            return 0L;
        }
        return until;
    }

    public boolean isRoomMuted(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId
    ) {
        return getRoomMuteUntilMs(profileId, roomId) > 0L;
    }

    public void setRoomMuteUntilMs(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId,
            long untilEpochMs
    ) {
        String key = roomMuteKey(profileId, roomId);
        if (untilEpochMs <= 0L) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putLong(key, untilEpochMs).apply();
        }
    }
}
