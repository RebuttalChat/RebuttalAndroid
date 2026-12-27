package uk.co.rebuttalchat.rebuttal.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.StyleRes;

import uk.co.rebuttalchat.rebuttal.R;

public enum FontOverride {
    THEME_DEFAULT(R.string.font_override_theme_default, 0),
    SANS_SERIF(R.string.font_override_sans_serif, R.style.ThemeOverlay_Rebuttal_Font_SansSerif),
    SERIF(R.string.font_override_serif, R.style.ThemeOverlay_Rebuttal_Font_Serif),
    MONOSPACE(R.string.font_override_monospace, R.style.ThemeOverlay_Rebuttal_Font_Monospace),
    CURSIVE(R.string.font_override_cursive, R.style.ThemeOverlay_Rebuttal_Font_Cursive);

    @StringRes
    public final int labelRes;

    @StyleRes
    public final int overlayStyleRes;

    FontOverride(@StringRes int labelRes, @StyleRes int overlayStyleRes) {
        this.labelRes = labelRes;
        this.overlayStyleRes = overlayStyleRes;
    }

    @NonNull
    public static FontOverride fromName(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return THEME_DEFAULT;
        }
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException e) {
            return THEME_DEFAULT;
        }
    }
}
