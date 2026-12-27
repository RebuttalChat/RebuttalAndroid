package uk.co.rebuttalchat.rebuttal.ui.onboarding;

import android.graphics.Color;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.DarkPreference;
import uk.co.rebuttalchat.rebuttal.settings.FontOverride;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;

public final class OnboardingPagerAdapter extends RecyclerView.Adapter<OnboardingPageViewHolder> {

    public interface Callbacks {
        void onThemeChanged();
        void onRequestNotificationPermission();
        void onBackgroundServiceToggled(boolean enabled);
        void onOpenServiceChannelSettings();
        void onChatBubblesToggled(boolean enabled);
        void onOpenBubbleSettings();
        void onRequestMicPermission();
        void onRequestCamPermission();
        void onRequestOverlayPermission();
        void onPermissionsPageBound(@NonNull PermissionsViews views);
    }

    public record PermissionsViews(
            MaterialButton btnGrantNotif,
            MaterialButton btnBubbleSettings,
            MaterialSwitch switchBubbles,
            MaterialButton btnGrantMic,
            MaterialButton btnGrantCam,
            MaterialButton btnGrantOverlay
    ) {}

    private static final int PAGE_WELCOME = 0;
    private static final int PAGE_THEME = 1;
    private static final int PAGE_PERMISSIONS = 2;

    private final ClientPreferences prefs;
    private final Callbacks callbacks;

    public OnboardingPagerAdapter(@NonNull ClientPreferences prefs, @NonNull Callbacks callbacks) {
        this.prefs = prefs;
        this.callbacks = callbacks;
    }

    @Override
    public int getItemViewType(int position) {
        return position;
    }

    @NonNull
    @Override
    public OnboardingPageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == PAGE_WELCOME) {
            return new OnboardingPageViewHolder(
                    inflater.inflate(R.layout.page_onboarding_welcome, parent, false));
        }
        if (viewType == PAGE_THEME) {
            View root = inflater.inflate(R.layout.page_onboarding_theme, parent, false);
            bindThemePage(root, inflater);
            return new OnboardingPageViewHolder(root);
        }
        View root = inflater.inflate(R.layout.page_onboarding_permissions, parent, false);
        bindPermissionsPage(root);
        return new OnboardingPageViewHolder(root);
    }

    @Override
    public void onBindViewHolder(@NonNull OnboardingPageViewHolder holder, int position) {
    }

    @Override
    public int getItemCount() {
        return 3;
    }

    private void bindThemePage(@NonNull View root, @NonNull LayoutInflater inflater) {
        LinearLayout cardContainer = root.findViewById(R.id.theme_cards_container);
        ThemeFamily currentFamily = prefs.getThemeFamily();

        addThemeCard(cardContainer, inflater, ThemeFamily.BUBBLEGUM,
                R.string.bubblegum_desc, R.drawable.swatch_bubblegum,
                currentFamily == ThemeFamily.BUBBLEGUM);
        addThemeCard(cardContainer, inflater, ThemeFamily.ACCOUNTING,
                R.string.accounting_desc, R.drawable.swatch_accounting,
                currentFamily == ThemeFamily.ACCOUNTING);
        addThemeCard(cardContainer, inflater, ThemeFamily.ASPIRING_WEB_DEV,
                R.string.aspiringwebdev_desc, R.drawable.swatch_aspiringwebdev,
                currentFamily == ThemeFamily.ASPIRING_WEB_DEV);

        RadioGroup group = root.findViewById(R.id.rg_night_mode);
        DarkPreference currentNight = prefs.getNightPreference();
        int initialCheckedId = View.NO_ID;

        for (DarkPreference nightPref : DarkPreference.values()) {
            RadioButton rb = new RadioButton(root.getContext());
            rb.setSaveEnabled(false);
            rb.setText(nightPref.displayName);
            int id = View.generateViewId();
            rb.setId(id);
            rb.setTag(nightPref);
            group.addView(rb);
            if (nightPref == currentNight) {
                initialCheckedId = id;
            }
        }

        if (initialCheckedId != View.NO_ID) {
            group.check(initialCheckedId);
        }
        group.setOnCheckedChangeListener((g, checkedId) -> {
            View checkedView = g.findViewById(checkedId);
            if (checkedView != null && checkedView.getTag() instanceof DarkPreference nightPref) {
                if (prefs.getNightPreference() != nightPref) {
                    prefs.setNightPreference(nightPref);
                    callbacks.onThemeChanged();
                }
            }
        });

        MaterialAutoCompleteTextView fontDropdown = root.findViewById(R.id.dropdown_font_override);
        FontOverride[] fontOptions = FontOverride.values();
        String[] fontLabels = new String[fontOptions.length];
        for (int i = 0; i < fontOptions.length; i++) {
            fontLabels[i] = root.getContext().getString(fontOptions[i].labelRes);
        }
        ArrayAdapter<String> fontAdapter = new ArrayAdapter<>(
                root.getContext(), R.layout.item_dropdown_option, fontLabels);
        fontDropdown.setAdapter(fontAdapter);
        fontDropdown.setText(root.getContext().getString(prefs.getFontOverride().labelRes), false);
        fontDropdown.setOnItemClickListener((parent, view, position, id) -> {
            FontOverride chosen = fontOptions[position];
            if (prefs.getFontOverride() != chosen) {
                prefs.setFontOverride(chosen);
                callbacks.onThemeChanged();
            }
        });
    }

    private void addThemeCard(
            @NonNull ViewGroup parent,
            @NonNull LayoutInflater inflater,
            @NonNull ThemeFamily family,
            @StringRes int descRes,
            @DrawableRes int swatchRes,
            boolean selected
    ) {
        MaterialCardView card = (MaterialCardView) inflater.inflate(
                R.layout.item_onboarding_theme_card, parent, false);

        ImageView swatch = card.findViewById(R.id.iv_theme_swatch);
        TextView name = card.findViewById(R.id.tv_theme_name);
        TextView desc = card.findViewById(R.id.tv_theme_desc);

        swatch.setImageResource(swatchRes);
        name.setText(family.displayName);
        desc.setText(descRes);

        float density = parent.getResources().getDisplayMetrics().density;
        card.setStrokeWidth(Math.round((selected ? 2f : 1f) * density));
        int strokeAttr = selected
                ? androidx.appcompat.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOutlineVariant;
        card.setStrokeColor(MaterialColors.getColor(card, strokeAttr, Color.GRAY));

        card.setOnClickListener(v -> {
            if (prefs.getThemeFamily() != family) {
                prefs.setThemeFamily(family);
                callbacks.onThemeChanged();
            }
        });

        parent.addView(card);
    }

    private void bindPermissionsPage(@NonNull View root) {
        MaterialButton btnGrantNotif = root.findViewById(R.id.btn_grant_notif);
        btnGrantNotif.setOnClickListener(v -> callbacks.onRequestNotificationPermission());

        MaterialSwitch switchBgService = root.findViewById(R.id.switch_bg_service);
        MaterialButton btnHideService = root.findViewById(R.id.btn_hide_service_notif);
        boolean bgEnabled = prefs.isBackgroundServiceEnabled();
        switchBgService.setChecked(bgEnabled);
        btnHideService.setEnabled(bgEnabled);
        btnHideService.setOnClickListener(v -> callbacks.onOpenServiceChannelSettings());
        switchBgService.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setBackgroundServiceEnabled(isChecked);
            btnHideService.setEnabled(isChecked);
            callbacks.onBackgroundServiceToggled(isChecked);
        });

        View cardBubbles = root.findViewById(R.id.card_bubbles);
        MaterialSwitch switchBubbles = root.findViewById(R.id.switch_bubbles);
        MaterialButton btnBubbleSettings = root.findViewById(R.id.btn_bubble_settings);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cardBubbles.setVisibility(View.VISIBLE);
            switchBubbles.setChecked(prefs.isChatBubblesEnabled());
            btnBubbleSettings.setOnClickListener(v -> callbacks.onOpenBubbleSettings());
            switchBubbles.setOnCheckedChangeListener((buttonView, isChecked) -> {
                prefs.setChatBubblesEnabled(isChecked);
                callbacks.onChatBubblesToggled(isChecked);
            });
        } else {
            cardBubbles.setVisibility(View.GONE);
        }

        MaterialButton btnGrantMic = root.findViewById(R.id.btn_grant_mic);
        btnGrantMic.setOnClickListener(v -> callbacks.onRequestMicPermission());

        MaterialButton btnGrantCam = root.findViewById(R.id.btn_grant_cam);
        btnGrantCam.setOnClickListener(v -> callbacks.onRequestCamPermission());

        MaterialButton btnGrantOverlay = root.findViewById(R.id.btn_grant_overlay);
        btnGrantOverlay.setOnClickListener(v -> callbacks.onRequestOverlayPermission());

        callbacks.onPermissionsPageBound(new PermissionsViews(
                btnGrantNotif, btnBubbleSettings, switchBubbles,
                btnGrantMic, btnGrantCam, btnGrantOverlay
        ));
    }
}
