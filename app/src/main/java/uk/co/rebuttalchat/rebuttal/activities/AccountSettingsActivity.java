package uk.co.rebuttalchat.rebuttal.activities;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public class AccountSettingsActivity extends AppCompatActivity {
    private static final String EXTRA_PROFILE_ID = "profile_id";
    private static final String STATE_PENDING_2FA_SECRET = "pending_2fa_secret";
    private static final String STATE_PENDING_2FA_URI = "pending_2fa_uri";

    public static Intent newIntent(Context context, ProfileId profileId) {
        return new Intent(context, AccountSettingsActivity.class)
                .putExtra(EXTRA_PROFILE_ID, profileId.value());
    }
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_account_settings);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }
}