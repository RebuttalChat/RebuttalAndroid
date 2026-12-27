package uk.co.rebuttalchat.rebuttal.activities;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.button.MaterialButton;

import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.RebuttalApp;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.ui.onboarding.OnboardingPagerAdapter;

public class OnboardingActivity extends BaseThemedActivity implements OnboardingPagerAdapter.Callbacks {
    private static final String STATE_PAGE = "onboarding_page";

    private ViewPager2 viewPager;
    private MaterialButton btnBack;
    private MaterialButton btnNext;
    private TextView tvStepIndicator;

    @Nullable
    private OnboardingPagerAdapter.PermissionsViews permissionsViews;

    private final ActivityResultLauncher<String> notifPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    refreshNotificationButtonState());

    private final ActivityResultLauncher<String> micPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    refreshVoicePermissionButtons());

    private final ActivityResultLauncher<String> camPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    refreshVoicePermissionButtons());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        viewPager = findViewById(R.id.view_pager);
        btnBack = findViewById(R.id.btn_back);
        btnNext = findViewById(R.id.btn_next);
        tvStepIndicator = findViewById(R.id.tv_step_indicator);
        View bottomBar = findViewById(R.id.bottom_nav_bar);

        final int basePadH = bottomBar.getPaddingLeft();
        final int basePadTop = bottomBar.getPaddingTop();
        final int basePadBottom = bottomBar.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.onboarding_root), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            viewPager.setPadding(0, bars.top, 0, 0);
            bottomBar.setPadding(basePadH, basePadTop, basePadH, basePadBottom + bars.bottom);
            return windowInsets;
        });

        viewPager.setAdapter(new OnboardingPagerAdapter(new ClientPreferences(this), this));

        int restoredPage = savedInstanceState != null ? savedInstanceState.getInt(STATE_PAGE, 0) : 0;
        viewPager.setCurrentItem(restoredPage, false);
        updateNavControls(restoredPage);

        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                updateNavControls(position);
            }
        });

        btnBack.setOnClickListener(v -> {
            int cur = viewPager.getCurrentItem();
            if (cur > 0) {
                viewPager.setCurrentItem(cur - 1, true);
            }
        });

        btnNext.setOnClickListener(v -> {
            int cur = viewPager.getCurrentItem();
            if (cur < 2) {
                viewPager.setCurrentItem(cur + 1, true);
            } else {
                completeOnboarding();
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                int cur = viewPager.getCurrentItem();
                if (cur > 0) {
                    viewPager.setCurrentItem(cur - 1, true);
                } else {
                    finish();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAllPermissionStates();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_PAGE, viewPager.getCurrentItem());
    }

    @Override
    public void onThemeChanged() {
        recreate();
    }

    @Override
    public void onRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    @Override
    public void onBackgroundServiceToggled(boolean enabled) {
        if (getApplication() instanceof RebuttalApp app) {
            app.onBackgroundServicePreferenceChanged(enabled);
        }
    }

    @Override
    public void onOpenServiceChannelSettings() {
        NotificationHelper.buildServiceNotification(this, 0, 0);
        Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, NotificationHelper.CHANNEL_SERVICE);
        try {
            startActivity(intent);
        } catch (Exception fallback) {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    @Override
    public void onChatBubblesToggled(boolean enabled) {
        refreshBubbleButtonState();
    }

    @Override
    public void onOpenBubbleSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            try {
                startActivity(intent);
                return;
            } catch (Exception ignored) {
            }
        }
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    @Override
    public void onRequestMicPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
        }
    }

    @Override
    public void onRequestCamPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            camPermLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    @Override
    public void onRequestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onPermissionsPageBound(@NonNull OnboardingPagerAdapter.PermissionsViews views) {
        this.permissionsViews = views;
        refreshAllPermissionStates();
    }

    private void updateNavControls(int position) {
        btnBack.setVisibility(position == 0 ? View.INVISIBLE : View.VISIBLE);
        tvStepIndicator.setText(getString(R.string.onboarding_step_indicator, position + 1, 3));
        btnNext.setText(position == 2 ? R.string.onboard_get_started : R.string.onboard_next);
    }

    private void completeOnboarding() {
        new ClientPreferences(this).setOnboardingComplete(true);
        Profile active = SessionRepository.getInstance(this).getProfileStore().getActive();
        Intent next = active == null
                ? new Intent(this, AddProfileActivity.class)
                : new Intent(this, MainActivity.class);
        startActivity(next);
        finish();
    }

    private void refreshAllPermissionStates() {
        refreshNotificationButtonState();
        refreshBubbleButtonState();
        refreshVoicePermissionButtons();
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshNotificationButtonState() {
        if (permissionsViews == null) {
            return;
        }
        boolean granted = hasNotificationPermission();
        permissionsViews.btnGrantNotif().setEnabled(!granted);
        permissionsViews.btnGrantNotif().setText(granted
                ? R.string.onboard_notifications_enabled
                : R.string.onboard_enable_notifications);
    }

    private boolean areSystemBubblesAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm != null && nm.getBubblePreference() != NotificationManager.BUBBLE_PREFERENCE_NONE;
    }
    private void refreshBubbleButtonState() {
        if (permissionsViews == null) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            permissionsViews.btnBubbleSettings().setVisibility(View.GONE);
            return;
        }
        boolean allowed = areSystemBubblesAllowed();
        boolean appOptIn = permissionsViews.switchBubbles().isChecked();
        permissionsViews.btnBubbleSettings().setVisibility(View.VISIBLE);
        permissionsViews.btnBubbleSettings().setEnabled(!allowed && appOptIn);
        permissionsViews.btnBubbleSettings().setText(allowed
                ? R.string.onboard_bubbles_allowed
                : R.string.onboard_bubbles_open_settings);
    }
    private void refreshVoicePermissionButtons() {
        if (permissionsViews == null) {
            return;
        }
        boolean micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        permissionsViews.btnGrantMic().setEnabled(!micGranted);
        permissionsViews.btnGrantMic().setText(micGranted
                ? R.string.onboard_mic_enabled
                : R.string.onboard_enable_mic);
        boolean camGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        permissionsViews.btnGrantCam().setEnabled(!camGranted);
        permissionsViews.btnGrantCam().setText(camGranted
                ? R.string.onboard_cam_enabled
                : R.string.onboard_enable_cam);
        boolean overlayGranted = Settings.canDrawOverlays(this);
        permissionsViews.btnGrantOverlay().setEnabled(!overlayGranted);
        permissionsViews.btnGrantOverlay().setText(overlayGranted
                ? R.string.onboard_overlay_enabled
                : R.string.onboard_allow_overlay);
    }
}