package uk.co.rebuttalchat.rebuttal.activities;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;

import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.RebuttalApp;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.DarkPreference;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;


public class OnboardingActivity extends AppCompatActivity {
    private static final String STATE_PAGE = "onboarding_page";

    private ViewPager2 viewPager;
    private MaterialButton btnBack;
    private MaterialButton btnNext;
    private TextView tvStepIndicator;
    private MaterialButton btnGrantNotifRef;
    private MaterialButton btnBubbleSettingsRef;
    private MaterialSwitch switchBubblesRef;
    private MaterialButton btnGrantMicRef;
    private MaterialButton btnGrantCamRef;
    private MaterialButton btnGrantOverlayRef;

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
        ThemeManager.apply(this);
        boolean isLight = ThemeManager.isLightTheme(this);
        SystemBarStyle barStyle = isLight
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        viewPager = findViewById(R.id.view_pager);
        btnBack = findViewById(R.id.btn_back);
        btnNext = findViewById(R.id.btn_next);
        tvStepIndicator = findViewById(R.id.tv_step_indicator);
        View bottomBar = findViewById(R.id.bottom_nav_bar);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.onboarding_root), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            viewPager.setPadding(0, bars.top, 0, 0);
            bottomBar.setPadding(
                    dp(20), dp(14), dp(20), dp(14) + bars.bottom);
            return windowInsets;
        });

        viewPager.setAdapter(new OnboardingPagerAdapter());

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
        refreshNotificationButtonState();
        refreshBubbleButtonState();
        refreshVoicePermissionButtons();
    }


    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_PAGE, viewPager.getCurrentItem());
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

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshNotificationButtonState() {
        if (btnGrantNotifRef == null) {
            return;
        }
        boolean granted = hasNotificationPermission();
        btnGrantNotifRef.setEnabled(!granted);
        btnGrantNotifRef.setText(granted ? "Notifications Enabled" : "Enable Notifications");
    }

    private void openServiceChannelSettings() {
        NotificationHelper.buildServiceNotification(this, 0, 0);
        Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        intent.putExtra(Settings.EXTRA_CHANNEL_ID, NotificationHelper.CHANNEL_SERVICE);
        try {
            startActivity(intent);
        } catch (Exception fallback) {
            Intent appSettings = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            appSettings.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(appSettings);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class OnboardingPagerAdapter extends RecyclerView.Adapter<OnboardingPagerAdapter.PageHolder> {
        @Override
        public int getItemViewType(int position) {
            return position;
        }

        @NonNull
        @Override
        public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ScrollView scroll = new ScrollView(parent.getContext());
            scroll.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            scroll.setFillViewport(true);

            LinearLayout container = new LinearLayout(parent.getContext());
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(24), dp(28), dp(24), dp(24));

            if (viewType == 0) {
                buildWelcomePage(container);
            } else if (viewType == 1) {
                buildThemePage(container);
            } else {
                buildPermissionsPage(container);
            }

            scroll.addView(container);
            return new PageHolder(scroll);
        }

        @Override
        public void onBindViewHolder(@NonNull PageHolder holder, int position) {}

        @Override
        public int getItemCount() {
            return 3;
        }

        private void buildWelcomePage(LinearLayout root) {
            root.setGravity(Gravity.CENTER_VERTICAL);

            ImageView icon = new ImageView(OnboardingActivity.this);
            icon.setImageResource(R.mipmap.ic_launcher_round);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(88), dp(88));
            iconLp.bottomMargin = dp(24);
            icon.setLayoutParams(iconLp);
            root.addView(icon);

            TextView title = new TextView(OnboardingActivity.this);
            title.setText(R.string.onboard_welcome);
            title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
            root.addView(title);

            TextView subtitle = new TextView(OnboardingActivity.this);
            subtitle.setText(R.string.onboard_welcome_2);
            subtitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            subtitle.setTextColor(MaterialColors.getColor(
                    OnboardingActivity.this, androidx.appcompat.R.attr.colorPrimary, Color.GRAY));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(8);
            subLp.bottomMargin = dp(20);
            subtitle.setLayoutParams(subLp);
            root.addView(subtitle);

            TextView body = new TextView(OnboardingActivity.this);
            body.setText(R.string.onboard_blurb);
            body.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
            body.setLineSpacing(0f, 1.25f);
            root.addView(body);
        }
        private void buildThemePage(LinearLayout root) {
            TextView title = new TextView(OnboardingActivity.this);
            title.setText(R.string.onboard_choose_your_theme);
            title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
            root.addView(title);
            TextView note = new TextView(OnboardingActivity.this);
            note.setText(R.string.onboard_theme);
            note.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            note.setTextColor(MaterialColors.getColor(
                    OnboardingActivity.this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
            LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            noteLp.topMargin = dp(8);
            noteLp.bottomMargin = dp(20);
            note.setLayoutParams(noteLp);
            root.addView(note);
            ThemeFamily currentFamily = ThemeManager.getSavedFamily(OnboardingActivity.this);
            addThemeCard(root, ThemeFamily.BUBBLEGUM,
                    getString(R.string.bubblegum_desc), R.drawable.swatch_bubblegum,
                    currentFamily == ThemeFamily.BUBBLEGUM);
            addThemeCard(root, ThemeFamily.ACCOUNTING,
                    getString(R.string.accounting_desc), R.drawable.swatch_accounting,
                    currentFamily == ThemeFamily.ACCOUNTING);
            addThemeCard(root, ThemeFamily.ASPIRING_WEB_DEV,
                    getString(R.string.aspiringwebdev_desc), R.drawable.swatch_aspiringwebdev,
                    currentFamily == ThemeFamily.ASPIRING_WEB_DEV);
            TextView modeLabel = new TextView(OnboardingActivity.this);
            modeLabel.setText(R.string.onboard_appearance_mode);
            modeLabel.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
            LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            modeLp.topMargin = dp(16);
            modeLp.bottomMargin = dp(8);
            modeLabel.setLayoutParams(modeLp);
            root.addView(modeLabel);
            ClientPreferences prefs = new ClientPreferences(OnboardingActivity.this);
            RadioGroup group = new RadioGroup(OnboardingActivity.this);
            group.setSaveEnabled(false);
            group.setOrientation(RadioGroup.VERTICAL);
            DarkPreference currentNight = prefs.getNightPreference();
            int initialCheckedId = View.NO_ID;
            for (DarkPreference pref : DarkPreference.values()) {
                RadioButton rb = new RadioButton(OnboardingActivity.this);
                rb.setSaveEnabled(false);
                rb.setText(pref.displayName);
                int id = View.generateViewId();
                rb.setId(id);
                rb.setTag(pref);
                group.addView(rb);
                if (pref == currentNight) {
                    initialCheckedId = id;
                }
            }
            if (initialCheckedId != View.NO_ID) {
                group.check(initialCheckedId);
            }
            group.setOnCheckedChangeListener((g, checkedId) -> {
                View checkedView = g.findViewById(checkedId);
                if (checkedView != null && checkedView.getTag() instanceof DarkPreference pref) {
                    if (prefs.getNightPreference() != pref) {
                        prefs.setNightPreference(pref);
                        recreate();
                    }
                }
            });
            root.addView(group);
        }
        private void addThemeCard(
                LinearLayout parent,
                ThemeFamily family,
                String description,
                int swatchRes,
                boolean selected
        ) {
            MaterialCardView card = new MaterialCardView(OnboardingActivity.this);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(12);
            card.setLayoutParams(cardLp);
            card.setRadius(dp(14));
            card.setStrokeWidth(selected ? dp(2) : dp(1));
            int primary = MaterialColors.getColor(
                    OnboardingActivity.this, androidx.appcompat.R.attr.colorPrimary, Color.BLUE);
            int outline = MaterialColors.getColor(
                    OnboardingActivity.this, com.google.android.material.R.attr.colorOutlineVariant, Color.LTGRAY);
            card.setStrokeColor(selected ? primary : outline);
            LinearLayout row = new LinearLayout(OnboardingActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            ImageView swatch = new ImageView(OnboardingActivity.this);
            swatch.setImageResource(swatchRes);
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(36), dp(36));
            swLp.rightMargin = dp(14);
            swatch.setLayoutParams(swLp);
            row.addView(swatch);
            LinearLayout textCol = new LinearLayout(OnboardingActivity.this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView name = new TextView(OnboardingActivity.this);
            name.setText(family.displayName);
            name.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            textCol.addView(name);
            TextView desc = new TextView(OnboardingActivity.this);
            desc.setText(description);
            desc.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            textCol.addView(desc);
            row.addView(textCol);
            card.addView(row);
            card.setOnClickListener(v -> {
                if (ThemeManager.getSavedFamily(OnboardingActivity.this) != family) {
                    ThemeManager.saveFamily(OnboardingActivity.this, family);
                    recreate();
                }
            });
            parent.addView(card);
        }
        private void buildPermissionsPage(LinearLayout root) {
            TextView title = new TextView(OnboardingActivity.this);
            title.setText(R.string.onboard_sync_header);
            title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
            root.addView(title);

            MaterialButton grantBtn = new MaterialButton(OnboardingActivity.this);
            btnGrantNotifRef = grantBtn;
            refreshNotificationButtonState();
            grantBtn.setOnClickListener(v -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                }
            });
            addInfoCard(root,
                    getString(R.string.onboard_notifications_header),
                    getString(R.string.onboard_notifications),
                    grantBtn);

            ClientPreferences clientPrefs = new ClientPreferences(OnboardingActivity.this);

            LinearLayout serviceActions = new LinearLayout(OnboardingActivity.this);
            serviceActions.setOrientation(LinearLayout.VERTICAL);

            MaterialSwitch bgSwitch =
                    new MaterialSwitch(OnboardingActivity.this);
            bgSwitch.setText(R.string.onboard_bg_service_toggle);
            bgSwitch.setChecked(clientPrefs.isBackgroundServiceEnabled());

            MaterialButton hideServiceBtn = new MaterialButton(
                    OnboardingActivity.this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            hideServiceBtn.setText(R.string.onboard_service_notification_header);
            hideServiceBtn.setEnabled(clientPrefs.isBackgroundServiceEnabled());
            hideServiceBtn.setOnClickListener(v -> openServiceChannelSettings());

            bgSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                clientPrefs.setBackgroundServiceEnabled(isChecked);
                hideServiceBtn.setEnabled(isChecked);
                if (getApplication() instanceof RebuttalApp app) {
                    app.onBackgroundServicePreferenceChanged(isChecked);
                }
            });

            serviceActions.addView(bgSwitch);
            serviceActions.addView(hideServiceBtn);

            addInfoCard(root,
                    getString(R.string.onboard_sync_service_header),
                    getString(R.string.onboard_sync_service),
                    serviceActions);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                LinearLayout bubbleActions = new LinearLayout(OnboardingActivity.this);
                bubbleActions.setOrientation(LinearLayout.VERTICAL);

                MaterialSwitch bubbleSwitch =
                        new MaterialSwitch(OnboardingActivity.this);
                bubbleSwitch.setText(R.string.onboard_bubbles_toggle);
                bubbleSwitch.setChecked(clientPrefs.isChatBubblesEnabled());
                switchBubblesRef = bubbleSwitch;

                MaterialButton bubbleSettingsBtn = new MaterialButton(
                        OnboardingActivity.this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                btnBubbleSettingsRef = bubbleSettingsBtn;
                bubbleSettingsBtn.setOnClickListener(v -> openBubbleSettings());

                bubbleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    clientPrefs.setChatBubblesEnabled(isChecked);
                    refreshBubbleButtonState();
                });

                refreshBubbleButtonState();
                bubbleActions.addView(bubbleSwitch);
                bubbleActions.addView(bubbleSettingsBtn);

                addInfoCard(root,
                        getString(R.string.onboard_bubbles_header),
                        getString(R.string.onboard_bubbles),
                        bubbleActions);
            }

            MaterialButton micBtn = new MaterialButton(OnboardingActivity.this);
            btnGrantMicRef = micBtn;
            micBtn.setOnClickListener(v -> {
                if (ContextCompat.checkSelfPermission(OnboardingActivity.this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
                }
            });
            addInfoCard(root,
                    getString(R.string.microphone),
                    getString(R.string.microphone_reason),
                    micBtn);

            MaterialButton camBtn = new MaterialButton(OnboardingActivity.this);
            btnGrantCamRef = camBtn;
            camBtn.setOnClickListener(v -> {
                if (ContextCompat.checkSelfPermission(OnboardingActivity.this, Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
                    camPermLauncher.launch(Manifest.permission.CAMERA);
                }
            });
            addInfoCard(root,
                    getString(R.string.camera),
                    getString(R.string.camera_reason),
                    camBtn);

            MaterialButton overlayBtn = new MaterialButton(OnboardingActivity.this);
            btnGrantOverlayRef = overlayBtn;
            overlayBtn.setOnClickListener(v -> {
                if (!Settings.canDrawOverlays(OnboardingActivity.this)) {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                    } catch (Exception ignored) {}
                }
            });
            addInfoCard(root,
                    getString(R.string.draw_over),
                    getString(R.string.draw_over_reason),
                    overlayBtn);

            refreshVoicePermissionButtons();
        }


        private void addInfoCard(LinearLayout parent, String heading, String bodyText, View actionView) {
            MaterialCardView card = new MaterialCardView(OnboardingActivity.this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(12);
            card.setLayoutParams(lp);
            card.setRadius(dp(14));
            LinearLayout col = new LinearLayout(OnboardingActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(16), dp(14), dp(16), dp(14));
            TextView title = new TextView(OnboardingActivity.this);
            title.setText(heading);
            title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            col.addView(title);
            TextView body = new TextView(OnboardingActivity.this);
            body.setText(bodyText);
            body.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            body.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyLp.topMargin = dp(6);
            body.setLayoutParams(bodyLp);
            col.addView(body);
            if (actionView != null) {
                LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                actLp.topMargin = dp(10);
                actionView.setLayoutParams(actLp);
                col.addView(actionView);
            }
            card.addView(col);
            parent.addView(card);
        }
        static final class PageHolder extends RecyclerView.ViewHolder {
            PageHolder(@NonNull View itemView) {
                super(itemView);
            }
        }
        private void updateNavControls(int position) {
            btnBack.setVisibility(position == 0 ? View.INVISIBLE : View.VISIBLE);
            tvStepIndicator.setText(getString(R.string.onboarding_step_indicator, position + 1, 3));
            btnNext.setText(position == 2 ? R.string.onboard_get_started : R.string.onboarding_next);
        }

        private void refreshNotificationButtonState() {
            if (btnGrantNotifRef == null) {
                return;
            }
            boolean granted = hasNotificationPermission();
            btnGrantNotifRef.setEnabled(!granted);
            btnGrantNotifRef.setText(granted
                    ? R.string.onboard_notifications_enabled
                    : R.string.onboard_enable_notifications);
        }

    }

    private boolean areSystemBubblesAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return nm.getBubblePreference() != NotificationManager.BUBBLE_PREFERENCE_NONE;
        }
        return false;
    }

    private void refreshBubbleButtonState() {
        if (btnBubbleSettingsRef == null) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            btnBubbleSettingsRef.setVisibility(View.GONE);
            return;
        }
        boolean allowed = areSystemBubblesAllowed();
        boolean appOptIn = switchBubblesRef == null || switchBubblesRef.isChecked();
        btnBubbleSettingsRef.setVisibility(View.VISIBLE);
        btnBubbleSettingsRef.setEnabled(!allowed && appOptIn);
        btnBubbleSettingsRef.setText(allowed
                ? R.string.onboard_bubbles_allowed
                : R.string.onboard_bubbles_open_settings);
    }

    private void refreshVoicePermissionButtons() {
        if (btnGrantMicRef != null) {
            boolean granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
            btnGrantMicRef.setEnabled(!granted);
            btnGrantMicRef.setText(granted ? "Microphone Enabled" : "Enable Microphone");
        }
        if (btnGrantCamRef != null) {
            boolean granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED;
            btnGrantCamRef.setEnabled(!granted);
            btnGrantCamRef.setText(granted ? "Camera Enabled" : "Enable Camera");
        }
        if (btnGrantOverlayRef != null) {
            boolean granted = Settings.canDrawOverlays(this);
            btnGrantOverlayRef.setEnabled(!granted);
            btnGrantOverlayRef.setText(granted ? "Overlay Enabled" : "Allow Floating Overlay");
        }
    }

    private void openBubbleSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            try {
                startActivity(intent);
                return;
            } catch (Exception ignored) {}
        }
        Intent fallback = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        fallback.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        startActivity(fallback);
    }
}