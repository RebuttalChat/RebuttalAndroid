package uk.co.rebuttalchat.rebuttal.activities;

import static uk.co.rebuttalchat.rebuttal.settings.ThemeManager.getChatLayoutMode;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.MaterialAutoCompleteTextView;

import java.util.function.Consumer;
import java.util.function.ToIntFunction;

import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.RebuttalApp;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityClientSettingsBinding;
import uk.co.rebuttalchat.rebuttal.settings.ChatLayoutMode;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.DarkPreference;
import uk.co.rebuttalchat.rebuttal.settings.FontOverride;
import uk.co.rebuttalchat.rebuttal.settings.MessageSwipeAction;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;

public final class ClientSettingsActivity extends BaseThemedActivity {
    private ActivityClientSettingsBinding binding;
    private ClientPreferences clientPrefs;
    private SessionRepository repo;

    private final ActivityResultLauncher<String> micPermLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> refreshPermissionButtons());

    private final ActivityResultLauncher<String> camPermLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> refreshPermissionButtons());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        binding = ActivityClientSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        clientPrefs = new ClientPreferences(this);
        repo = SessionRepository.getInstance(this);

        applyInsets();
        binding.toolbarSettings.setNavigationOnClickListener(v -> finish());

        bindAppearanceSection();
        bindNotificationsSection();
        bindConnectionAndSetupSection();
        bindAudioAndStreamingSection();
    }

    private void applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) binding.toolbarSettings.getLayoutParams();
            lp.topMargin = bars.top;
            binding.toolbarSettings.setLayoutParams(lp);
            binding.scrollSettings.setPadding(0, 0, 0, bars.bottom);
            return windowInsets;
        });
    }

    private void bindAppearanceSection() {
        ClientPreferences pref = new ClientPreferences(this);
        ThemeFamily currentFamily = pref.getThemeFamily();
        binding.rbThemeBubblegum.setChecked(currentFamily == ThemeFamily.BUBBLEGUM);
        binding.rbThemeAccounting.setChecked(currentFamily == ThemeFamily.ACCOUNTING);
        binding.rbThemeAspiring.setChecked(currentFamily == ThemeFamily.ASPIRING_WEB_DEV);
        binding.rowThemeBubblegum.setOnClickListener(v -> selectThemeFamily(ThemeFamily.BUBBLEGUM));
        binding.rowThemeAccounting.setOnClickListener(v -> selectThemeFamily(ThemeFamily.ACCOUNTING));
        binding.rowThemeAspiring.setOnClickListener(v -> selectThemeFamily(ThemeFamily.ASPIRING_WEB_DEV));

        bindEnumDropdown(
                binding.dropdownFontOverride,
                FontOverride.values(),
                clientPrefs.getFontOverride(),
                f -> f.labelRes,
                chosen -> {
                    if (clientPrefs.getFontOverride() != chosen) {
                        clientPrefs.setFontOverride(chosen);
                        recreate();
                    }
                }
        );

        binding.toggleNightMode.setSaveEnabled(false);
        DarkPreference nightPref = pref.getNightPreference();
        int nightBtnId = switch (nightPref) {
            case LIGHT -> R.id.btn_night_light;
            case DARK -> R.id.btn_night_dark;
            case FOLLOW_SYSTEM -> R.id.btn_night_system;
        };
        binding.toggleNightMode.check(nightBtnId);
        binding.toggleNightMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            DarkPreference next = DarkPreference.FOLLOW_SYSTEM;
            if (checkedId == R.id.btn_night_light) {
                next = DarkPreference.LIGHT;
            } else if (checkedId == R.id.btn_night_dark) {
                next = DarkPreference.DARK;
            }
            if (next != clientPrefs.getNightPreference()) {
                clientPrefs.setNightPreference(next);
                recreate();
            }

        });

        ChatLayoutMode layoutMode = getChatLayoutMode(this);
        binding.toggleChatLayout.check(
                layoutMode == ChatLayoutMode.CLASSIC_LEFT
                        ? R.id.btn_layout_classic
                        : R.id.btn_layout_bubbles
        );
        binding.toggleChatLayout.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            ChatLayoutMode mode = checkedId == R.id.btn_layout_classic
                    ? ChatLayoutMode.CLASSIC_LEFT
                    : ChatLayoutMode.BUBBLES;
            ThemeManager.saveChatLayoutMode(this, mode);
        });
        bindEnumDropdown(
                binding.dropdownSwipeMessageRight,
                MessageSwipeAction.values(),
                clientPrefs.getSwipeMessageRight(),
                MessageSwipeAction::labelRes,
                clientPrefs::setSwipeMessageRight
        );
        bindEnumDropdown(
                binding.dropdownSwipeMessageLeft,
                MessageSwipeAction.values(),
                clientPrefs.getSwipeMessageLeft(),
                MessageSwipeAction::labelRes,
                clientPrefs::setSwipeMessageLeft
        );
    }

    private <T extends Enum<T>> void bindEnumDropdown(
            MaterialAutoCompleteTextView dropdown,
            T[] values,
            T current,
            ToIntFunction<T> labelResExtractor,
            Consumer<T> onSelected
    ) {
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = getString(labelResExtractor.applyAsInt(values[i]));
        }
        dropdown.setSimpleItems(labels);
        dropdown.setText(getString(labelResExtractor.applyAsInt(current)), false);
        dropdown.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < values.length) {
                onSelected.accept(values[position]);
            }
        });

    }

    private void selectThemeFamily(ThemeFamily family) {
        ClientPreferences pref = new ClientPreferences(this);
        if (family == pref.getThemeFamily()) {
            return;
        }
        pref.setThemeFamily(family);
        recreate();
    }
    private void bindNotificationsSection() {
        NotificationHelper.RoomNotifMode notifMode = repo.getRoomNotifMode();
        binding.toggleNotifMode.check(
                notifMode == NotificationHelper.RoomNotifMode.COUNT_ONLY
                        ? R.id.btn_notif_count
                        : R.id.btn_notif_latest
        );
        binding.toggleNotifMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            NotificationHelper.RoomNotifMode mode = checkedId == R.id.btn_notif_count
                    ? NotificationHelper.RoomNotifMode.COUNT_ONLY
                    : NotificationHelper.RoomNotifMode.LATEST_MESSAGE;
            repo.setRoomNotifMode(mode);
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            binding.swChatBubbles.setVisibility(View.VISIBLE);
            binding.swChatBubbles.setOnCheckedChangeListener(null);
            binding.swChatBubbles.setChecked(clientPrefs.isChatBubblesEnabled());
            binding.swChatBubbles.setOnCheckedChangeListener((b, v) -> clientPrefs.setChatBubblesEnabled(v));
        } else {
            binding.swChatBubbles.setVisibility(View.GONE);
        }

        binding.btnSystemNotifChannels.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        });
    }

    private void bindConnectionAndSetupSection() {
        binding.swBackgroundService.setOnCheckedChangeListener(null);
        binding.swBackgroundService.setChecked(clientPrefs.isBackgroundServiceEnabled());
        binding.swBackgroundService.setOnCheckedChangeListener((b, isChecked) -> {
            clientPrefs.setBackgroundServiceEnabled(isChecked);
            if (getApplication() instanceof RebuttalApp app) {
                app.onBackgroundServicePreferenceChanged(isChecked);
            }
        });

        binding.btnReplayOnboarding.setOnClickListener(v ->
                startActivity(new Intent(this, OnboardingActivity.class)));

        binding.btnPermMic.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
            }
        });

        binding.btnPermCamera.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                camPermLauncher.launch(Manifest.permission.CAMERA);
            }
        });

        binding.btnPermOverlay.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                } catch (Exception ignored) {}
            }
        });

        refreshPermissionButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionButtons();
    }

    private void refreshPermissionButtons() {
        if (binding == null) {
            return;
        }
        boolean micGranted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        binding.btnPermMic.setEnabled(!micGranted);
        binding.btnPermMic.setText(micGranted ? getString(R.string.microphone_allowed) : getString(R.string.allow_microphone));

        boolean camGranted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        binding.btnPermCamera.setEnabled(!camGranted);
        binding.btnPermCamera.setText(camGranted ? getString(R.string.camera_allowed) : getString(R.string.allow_camera));

        boolean overlayGranted = Settings.canDrawOverlays(this);
        binding.btnPermOverlay.setEnabled(!overlayGranted);
        binding.btnPermOverlay.setText(overlayGranted ? getString(R.string.voice_overlay_allowed) : getString(R.string.allow_voice_overlay));
    }

    private void bindAudioAndStreamingSection() {
        binding.swNoiseSuppression.setChecked(clientPrefs.isNoiseSuppression());
        binding.swNoiseSuppression.setOnCheckedChangeListener((b, v) -> clientPrefs.setNoiseSuppression(v));

        binding.swEchoCancellation.setChecked(clientPrefs.isEchoCancellation());
        binding.swEchoCancellation.setOnCheckedChangeListener((b, v) -> clientPrefs.setEchoCancellation(v));

        binding.swVoiceTrigger.setChecked(clientPrefs.isVoiceTrigger());
        binding.swVoiceTrigger.setOnCheckedChangeListener((b, v) -> clientPrefs.setVoiceTrigger(v));

        binding.swFlipCamera.setChecked(clientPrefs.isFlipCamera());
        binding.swFlipCamera.setOnCheckedChangeListener((b, v) -> {
            clientPrefs.setFlipCamera(v);
            VoiceSessionManager.getInstance(this).notifyPreviewSettingsChanged();
        });

        binding.swBlurBackground.setChecked(clientPrefs.isBlurBackground());
        binding.swBlurBackground.setOnCheckedChangeListener((b, v) -> {
            clientPrefs.setBlurBackground(v);
            binding.swHardwareBlur.setEnabled(v);
            VoiceSessionManager.getInstance(this).updateBlurSettings(v, clientPrefs.isHardwareBlur());
        });

        binding.swHardwareBlur.setChecked(clientPrefs.isHardwareBlur());
        binding.swHardwareBlur.setEnabled(clientPrefs.isBlurBackground());
        binding.swHardwareBlur.setOnCheckedChangeListener((b, v) -> {
            clientPrefs.setHardwareBlur(v);
            VoiceSessionManager.getInstance(this).updateBlurSettings(clientPrefs.isBlurBackground(), v);
        });

        int res = clientPrefs.getStreamMaxResolution();
        int resBtn = res == 480 ? R.id.btn_res_480 : (res == 1080 ? R.id.btn_res_1080 : R.id.btn_res_720);
        binding.toggleStreamRes.check(resBtn);
        binding.toggleStreamRes.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            int selectedRes = checkedId == R.id.btn_res_480 ? 480 : (checkedId == R.id.btn_res_1080 ? 1080 : 720);
            clientPrefs.setStreamMaxResolution(selectedRes);
            VoiceSessionManager.getInstance(this).restartCameraCaptureIfActive();
        });

        int fps = clientPrefs.getStreamMaxFps();
        binding.sliderFps.setValue(fps);
        binding.sliderFps.addOnChangeListener((slider, value, fromUser) -> {
            int val = Math.round(value);
            if (fromUser) {
                clientPrefs.setStreamMaxFps(val);
                VoiceSessionManager.getInstance(this).restartCameraCaptureIfActive();
            }
        });

    }
}