package uk.co.rebuttalchat.rebuttal.settings;

import android.content.Context;
import androidx.annotation.NonNull;

public record AppliedTheme(
        @NonNull ThemeFamily family,
        boolean isLight,
        @NonNull FontOverride fontOverride
) {
    public boolean isOutdated(@NonNull Context context) {
        ClientPreferences prefs = new ClientPreferences(context);
        return family != prefs.getThemeFamily()
                || isLight != prefs.isLightTheme()
                || fontOverride != prefs.getFontOverride();
    }
}
