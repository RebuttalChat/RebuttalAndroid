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

    private ThemeManager() {}

    public static ThemeFamily getSavedFamily(Context context) {
        return new ClientPreferences(context).getThemeFamily();
    }

    public static void saveFamily(Context context, ThemeFamily family) {
        new ClientPreferences(context).setThemeFamily(family);
    }

    public static DarkPreference getNightPreference(Context context) {
        return new ClientPreferences(context).getNightPreference();
    }

    public static void saveNightPreference(Context context, DarkPreference pref) {
        new ClientPreferences(context).setNightPreference(pref);
    }

    public static ChatLayoutMode getChatLayoutMode(Context context) {
        return new ClientPreferences(context).getChatLayoutMode();
    }

    public static void saveChatLayoutMode(Context context, ChatLayoutMode mode) {
        new ClientPreferences(context).setChatLayoutMode(mode);
    }

    public static boolean isLightTheme(Context context) {
        DarkPreference pref = getNightPreference(context);
        if (pref == DarkPreference.LIGHT) {
            return true;
        }
        if (pref == DarkPreference.DARK) {
            return false;
        }

        int uiMode = Resources.getSystem().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode != Configuration.UI_MODE_NIGHT_YES;
    }

    public static void apply(Activity activity) {
        ThemeFamily family = getSavedFamily(activity);
        boolean isLight = isLightTheme(activity);
        activity.setTheme(isLight ? family.lightStyleRes : family.darkStyleRes);
    }

}
