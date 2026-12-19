package uk.co.rebuttalchat.rebuttal.settings;

import android.content.Context;
import android.content.SharedPreferences;


public final class ClientPreferences {
    private static final String PREFS = "rebuttal_settings";
    private static final String KEY_CHAT_BUBBLES_ENABLED = "chat_bubbles_enabled";
    private static final String KEY_THEME_FAMILY = "selected_theme_family";
    private static final String KEY_NIGHT_PREF = "selected_night_pref";
    private static final String KEY_CHAT_LAYOUT = "chat_layout_mode";
    private final SharedPreferences prefs;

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
    }

    public DarkPreference getNightPreference() {
        String raw = prefs.getString(KEY_NIGHT_PREF, DarkPreference.FOLLOW_SYSTEM.name());
        try {
            return DarkPreference.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DarkPreference.FOLLOW_SYSTEM;
        }
    }

    public void setNightPreference(DarkPreference pref) {
        prefs.edit().putString(KEY_NIGHT_PREF, pref.name()).apply();
    }

    public ThemeManager.ChatLayoutMode getChatLayoutMode() {
        String raw = prefs.getString(KEY_CHAT_LAYOUT, ThemeManager.ChatLayoutMode.BUBBLES.name());
        try {
            return ThemeManager.ChatLayoutMode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return ThemeManager.ChatLayoutMode.BUBBLES;
        }
    }

    public void setChatLayoutMode(ThemeManager.ChatLayoutMode mode) {
        prefs.edit().putString(KEY_CHAT_LAYOUT, mode.name()).apply();
    }

    public boolean isChatBubblesEnabled() {
        return prefs.getBoolean(KEY_CHAT_BUBBLES_ENABLED, true);
    }

    public void setChatBubblesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHAT_BUBBLES_ENABLED, enabled).apply();
    }

    public ClientPreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
