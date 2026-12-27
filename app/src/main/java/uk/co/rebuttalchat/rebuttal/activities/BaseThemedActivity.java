package uk.co.rebuttalchat.rebuttal.activities;


import android.graphics.Color;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import uk.co.rebuttalchat.rebuttal.settings.AppliedTheme;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public abstract class BaseThemedActivity extends AppCompatActivity {
    private AppliedTheme appliedTheme;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        appliedTheme = ThemeManager.apply(this);
        SystemBarStyle barStyle = appliedTheme.isLight()
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedTheme != null && appliedTheme.isOutdated(this)) {
            onThemeUpdated();
            recreate();
        }
    }

    protected void onThemeUpdated() {
    }
}