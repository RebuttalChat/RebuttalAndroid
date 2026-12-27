package uk.co.rebuttalchat.rebuttal.settings;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;

public final class ThemeManager {

    private ThemeManager() {}

    static void onThemeChanged(@Nullable Context context) {
        clearGlideMemoryCache(context);
    }

    private static void clearGlideMemoryCache(@Nullable Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Glide.get(appCtx).clearMemory();
        } else {
            new Handler(Looper.getMainLooper())
                    .post(() -> Glide.get(appCtx).clearMemory());
        }
    }

    @NonNull
    public static ChatLayoutMode getChatLayoutMode(@NonNull Context context) {
        return new ClientPreferences(context).getChatLayoutMode();
    }

    public static void saveChatLayoutMode(@NonNull Context context, @NonNull ChatLayoutMode mode) {
        new ClientPreferences(context).setChatLayoutMode(mode);
    }

    @NonNull
    public static AppliedTheme apply(@NonNull Context context) {
        ClientPreferences prefs = new ClientPreferences(context);
        ThemeFamily family = prefs.getThemeFamily();
        boolean isLight = prefs.isLightTheme();
        FontOverride fontOverride = prefs.getFontOverride();

        context.setTheme(isLight ? family.lightStyleRes : family.darkStyleRes);
        if (fontOverride.overlayStyleRes != 0) {
            context.getTheme().applyStyle(fontOverride.overlayStyleRes, true);
        }
        return new AppliedTheme(family, isLight, fontOverride);
    }
}
