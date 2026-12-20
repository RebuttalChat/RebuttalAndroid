package uk.co.rebuttalchat.rebuttal.settings;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;


public final class ThemeManager {
    public enum ChatLayoutMode {
        BUBBLES,
        CLASSIC_LEFT
    }
    public record AppliedTheme(ThemeFamily family, boolean isLight) {
        public boolean isOutdated(Context context) {
            ClientPreferences prefs = new ClientPreferences(context);
            return family != prefs.getThemeFamily()
                    || isLight != prefs.isLightTheme();
        }
    }

    private ThemeManager() {}

    static void onThemeChanged(Context context) {
        clearGlideMemoryCache(context);
    }

    private static void clearGlideMemoryCache(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            com.bumptech.glide.Glide.get(appCtx).clearMemory();
        } else {
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .post(() -> com.bumptech.glide.Glide.get(appCtx).clearMemory());
        }
    }

    public static ChatLayoutMode getChatLayoutMode(Context context) {
        return new ClientPreferences(context).getChatLayoutMode();
    }

    public static void saveChatLayoutMode(Context context, ChatLayoutMode mode) {
        new ClientPreferences(context).setChatLayoutMode(mode);
    }

    public static AppliedTheme apply(Context context) {
        ClientPreferences prefs = new ClientPreferences(context);
        ThemeFamily family = prefs.getThemeFamily();
        boolean isLight = prefs.isLightTheme();

        context.setTheme(isLight ? family.lightStyleRes : family.darkStyleRes);
        return new AppliedTheme(family, isLight);
    }
}
