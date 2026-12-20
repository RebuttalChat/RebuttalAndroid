package uk.co.rebuttalchat.rebuttal.activities;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.provider.OpenableColumns;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.zxing.BarcodeFormat;
import com.journeyapps.barcodescanner.BarcodeEncoder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Date;
import java.util.List;

import uk.co.rebuttalchat.java.protocol.V1SharedDeviceMetadata;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityAccountSettingsBinding;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public final class AccountSettingsActivity extends AppCompatActivity
        implements SessionEventListener {

    private static final String EXTRA_PROFILE_ID = "profile_id";
    private static final String STATE_PENDING_2FA_SECRET = "pending_twofa_secret";
    private static final String STATE_PENDING_2FA_URI = "pending_twofa_uri";

    public static Intent newIntent(Context context, ProfileId profileId) {
        return new Intent(context, AccountSettingsActivity.class)
                .putExtra(EXTRA_PROFILE_ID, profileId.toString());
    }

    private ActivityAccountSettingsBinding binding;
    private SessionRepository repo;
    private ProfileId profileId;
    private Profile profile;

    @Nullable
    private String pendingTwoFactorSecret;
    @Nullable
    private String pendingTwoFactorUri;
    @Nullable
    private String pendingAvatarUploadFileName;
    private boolean initializedNameField = false;


    private final ActivityResultLauncher<String> avatarPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    uploadSelectedUri(uri, true);
                }
            });

    private final ActivityResultLauncher<String> fileUploadLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    uploadSelectedUri(uri, false);
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager.apply(this);
        boolean isLight = ThemeManager.isLightTheme(this);
        SystemBarStyle barStyle = isLight
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);

        String rawPid = getIntent().getStringExtra(EXTRA_PROFILE_ID);
        if (rawPid == null) {
            finish();
            return;
        }
        try {
            profileId = ProfileId.parse(rawPid);
        } catch (IllegalArgumentException e) {
            finish();
            return;
        }

        repo = SessionRepository.getInstance(this);
        profile = repo.findProfile(profileId);
        if (profile == null) {
            finish();
            return;
        }

        if (savedInstanceState != null) {
            pendingTwoFactorSecret = savedInstanceState.getString(STATE_PENDING_2FA_SECRET);
            pendingTwoFactorUri = savedInstanceState.getString(STATE_PENDING_2FA_URI);
        }

        binding = ActivityAccountSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applyInsets();
        binding.toolbarAccountSettings.setNavigationOnClickListener(v -> finish());
        updateToolbarSubtitle();

        bindProfileSection();
        bindTwoFactorSection();
        bindUploadsSection();

        if (pendingTwoFactorSecret != null && pendingTwoFactorUri != null) {
            renderTwoFactorChallenge(pendingTwoFactorSecret, pendingTwoFactorUri);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_PENDING_2FA_SECRET, pendingTwoFactorSecret);
        outState.putString(STATE_PENDING_2FA_URI, pendingTwoFactorUri);
    }

    @Override
    protected void onStart() {
        super.onStart();
        repo.addListener(this);
        renderState(repo.getSessionState(profileId));
        if (profile.userId != null) {
            repo.dispatch(new SessionAction.ListUploads(profileId, profile.userId));
        }
    }


    @Override
    protected void onStop() {
        repo.removeListener(this);
        super.onStop();
    }

    private void applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) binding.toolbarAccountSettings.getLayoutParams();
            lp.topMargin = bars.top;
            binding.toolbarAccountSettings.setLayoutParams(lp);
            binding.scrollAccountSettings.setPadding(0, 0, 0, Math.max(bars.bottom, ime.bottom));
            return windowInsets;
        });
    }

    private void updateToolbarSubtitle() {
        String server = profile.serverName != null ? profile.serverName : profile.authority;
        boolean online = repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1;
        binding.toolbarAccountSettings.setSubtitle(online ? server : (server + getString(R.string.offline_postfix)));
    }
    private void bindProfileSection() {
        binding.btnRemoveAvatar.setOnClickListener(v ->
                repo.dispatch(new SessionAction.SetAvatar(profileId, null)));

        binding.btnSetName.setOnClickListener(v -> {
            String nextName = textOf(binding.etDisplayName);
            if (nextName.isEmpty() || nextName.length() < 3) {
                binding.tilDisplayName.setError("Display name must be at least 3 characters long");
                return;
            }
            if (repo.getPhase(profileId)!= ConnectionPhase.CONNECTED_V1) {
                Toast.makeText(this, R.string.try_again_when_server_returns, Toast.LENGTH_SHORT).show();
                return;
            }
            binding.tilDisplayName.setError(null);
            repo.dispatch(new SessionAction.RenameUser(profileId, profile.userId, nextName));
            Toast.makeText(this, R.string.name_changed, Toast.LENGTH_SHORT).show();
        });
    }

    private void bindTwoFactorSection() {
        binding.btnStartTwofaSetup.setOnClickListener(v -> {
            if (repo.getPhase(profileId) != ConnectionPhase.CONNECTED_V1) {
                Toast.makeText(this, R.string.try_again_when_server_returns, Toast.LENGTH_SHORT).show();
                return;
            }
            binding.btnStartTwofaSetup.setEnabled(false);
            repo.dispatch(new SessionAction.BeginTwoFactorSetup(profileId));
        });


        binding.btnOpenAuthenticator.setOnClickListener(v -> {
            if (pendingTwoFactorUri == null) {
                return;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(pendingTwoFactorUri)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(
                        this,
                        R.string.no_authenticator_app_found_use_the_private_key_or_scan_with_another_device,
                        Toast.LENGTH_LONG
                ).show();
            }
        });

        binding.btnCopyTwofaSecret.setOnClickListener(v -> {
            if (pendingTwoFactorSecret == null) {
                return;
            }
            copySensitiveText("2FA Setup Key", pendingTwoFactorSecret);
            Toast.makeText(this, R.string.private_key_copied, Toast.LENGTH_SHORT).show();
        });

        binding.btnConfirmTwofaSetup.setOnClickListener(v -> {
            String code = textOf(binding.etTwofaVerifyCode);
            if (code.length() != 6) {
                binding.tilTwofaVerifyCode.setError(getString(R.string.enter_the_6_digit_code));
                return;
            }
            binding.tilTwofaVerifyCode.setError(null);
            repo.dispatch(new SessionAction.ConfirmTwoFactorSetup(profileId, code));
        });

        binding.btnDisableTwofa.setOnClickListener(v -> {
            String password = textOf(binding.etTwofaDisablePassword);
            String code = textOf(binding.etTwofaDisableCode);
            if (password.isEmpty() || password.length() <= 9) {
                binding.tilTwofaDisablePassword.setError(getString(R.string.password_length_error));
                return;
            }
            binding.tilTwofaDisablePassword.setError(null);
            if (code.length() != 6) {
                binding.tilTwofaDisableCode.setError(getString(R.string.enter_the_6_digit_code));
                return;
            }
            binding.tilTwofaDisableCode.setError(null);
            repo.dispatch(new SessionAction.DisableTwoFactor(profileId, password, code));
            binding.etTwofaDisablePassword.setText("");
            binding.etTwofaDisableCode.setText("");
        });

    }

    private void bindUploadsSection() {
        binding.btnUploadFile.setOnClickListener(v -> fileUploadLauncher.launch("image/*"));
    }

    @Override
    public void onSessionEvent(SessionEvent event) {
        if (binding == null || !profileId.equals(event.profileId())) {
            return;
        }

        if (event instanceof SessionEvent.PhaseChanged) {
            updateToolbarSubtitle();
            if (repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1
                    && profile.userId != null) {
                repo.dispatch(new SessionAction.ListUploads(profileId, profile.userId));
            }
        } else if (event instanceof SessionEvent.StateUpdated su) {
            renderState(su.state());
        } else if (event instanceof SessionEvent.TwoFactorSetupReady ready) {
            binding.btnStartTwofaSetup.setEnabled(true);
            pendingTwoFactorSecret = ready.secret();
            pendingTwoFactorUri = ready.otpauthUri();
            renderTwoFactorChallenge(ready.secret(), ready.otpauthUri());
        } else if (event instanceof SessionEvent.UploadsReady uploads) {
            if (profile.userId != null && profile.userId.equals(uploads.ownerId())) {
                if (pendingAvatarUploadFileName != null) {
                    for (int i = uploads.uploads().size() - 1; i >= 0; i--) {
                        V1SharedUpload item = uploads.uploads().get(i);
                        if (pendingAvatarUploadFileName.equals(item.fileName())) {
                            pendingAvatarUploadFileName = null;
                            repo.dispatch(new SessionAction.SetAvatar(profileId, item.path()));
                            Toast.makeText(this, R.string.avatar_updated, Toast.LENGTH_SHORT).show();
                            break;
                        }
                    }
                }
                renderUploads(uploads.uploads());
            }
        } else if (event instanceof SessionEvent.Notice notice) {
            Toast.makeText(this, notice.message(), Toast.LENGTH_LONG).show();
        }
    }

    private void renderState(SessionState state) {
        V1SharedUser me = state.myUserId != null ? state.findUser(state.myUserId) : null;
        String currentName = me != null ? me.name() : profile.userName;
        if (!initializedNameField && currentName != null) {
            binding.etDisplayName.setText(currentName);
            initializedNameField = true;
        }

        String avatarPath = me != null ? me.avatar() : null;
        String avatarUrl = ProfileCache.resolveServerUrl(profile, avatarPath);
        if (avatarUrl != null) {
            Glide.with(this)
                    .load(avatarUrl)
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .into(binding.ivAccountAvatar);
        } else {
            binding.ivAccountAvatar.setImageResource(R.drawable.ic_launcher_foreground);
        }

        boolean enabled = state.twoFactorEnabled;
        binding.tvTwofaStatus.setText(enabled
                ? getString(R.string.status_2fa_enabled)
                : getString(R.string.status_disabled));

        if (enabled) {
            pendingTwoFactorSecret = null;
            pendingTwoFactorUri = null;
            binding.btnStartTwofaSetup.setVisibility(View.GONE);
            binding.layoutTwofaSetupPanel.setVisibility(View.GONE);
            binding.layoutTwofaDisablePanel.setVisibility(View.VISIBLE);
        } else {
            binding.layoutTwofaDisablePanel.setVisibility(View.GONE);
            if (pendingTwoFactorSecret != null && pendingTwoFactorUri != null) {
                binding.btnStartTwofaSetup.setVisibility(View.GONE);
                binding.layoutTwofaSetupPanel.setVisibility(View.VISIBLE);
            } else {
                binding.btnStartTwofaSetup.setVisibility(View.VISIBLE);
                binding.btnStartTwofaSetup.setEnabled(true);
                binding.layoutTwofaSetupPanel.setVisibility(View.GONE);
            }
        }

        renderDevices(state.devices);
    }

    private void renderTwoFactorChallenge(String secret, String otpauthUri) {
        binding.btnStartTwofaSetup.setVisibility(View.GONE);
        binding.layoutTwofaDisablePanel.setVisibility(View.GONE);
        binding.layoutTwofaSetupPanel.setVisibility(View.VISIBLE);
        binding.tvTwofaSecret.setText(formatSecretGroups(secret));
        binding.etTwofaVerifyCode.setText("");

        int sizePx = Math.round(200 * getResources().getDisplayMetrics().density);
        try {
            Bitmap qr = new BarcodeEncoder().encodeBitmap(otpauthUri, BarcodeFormat.QR_CODE, sizePx, sizePx);
            binding.ivTwofaQr.setImageBitmap(qr);
        } catch (Exception ignored) {
            binding.ivTwofaQr.setImageDrawable(null);
        }
    }

    private void renderDevices(List<V1SharedDeviceMetadata> devices) {
        binding.containerDevices.removeAllViews();
        if (devices == null || devices.isEmpty()) {
            return;
        }

        for (V1SharedDeviceMetadata meta : devices) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            String thisDevice = getString(R.string.this_device_postfix);
            String deviceName = getString(R.string.device_name, meta.device().client() , meta.device().os());
            if (Boolean.TRUE.equals(meta.isCurrent())) {
                deviceName += thisDevice;
            }

            TextView title = new TextView(this);
            title.setText(deviceName);
            title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
            row.addView(title);

            String lastSeen = meta.lastSeen() != null
                    ? DateFormat.getMediumDateFormat(this).format(new Date(meta.lastSeen()))
                    : getString(R.string.unknown);
            String trustedAt = meta.trustedAt() != null ? DateFormat.getMediumDateFormat(this).format(new Date(meta.trustedAt())) : getString(R.string.unknown);

            String online = (Boolean.TRUE.equals(meta.online()) ? getString(R.string.online) : getString(R.string.offline));

            String status = getString(R.string.device_status, trustedAt, lastSeen, online);

            TextView sub = new TextView(this);
            sub.setText(status);
            sub.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            row.addView(sub);

            if (!Boolean.TRUE.equals(meta.isCurrent())) {
                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                actions.setGravity(Gravity.END);

                MaterialButton btnRevoke = new MaterialButton(
                        this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                btnRevoke.setText(R.string.revoke);
                btnRevoke.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.revoke_device)
                        .setMessage(R.string.revoke_confirm)
                        .setPositiveButton(R.string.revoke, (d, w) ->
                                repo.dispatch(new SessionAction.RevokeDevice(profileId, meta.connId())))
                        .setNegativeButton(R.string.cancel, null)
                        .show());
                actions.addView(btnRevoke);
                row.addView(actions);
            }


            binding.containerDevices.addView(row);
        }
    }

    private void renderUploads(List<V1SharedUpload> uploads) {
        binding.containerUploads.removeAllViews();
        if (uploads == null || uploads.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.no_uploaded_files);
            binding.containerUploads.addView(empty);
            return;
        }
        int thumbSizePx = dp(52);
        for (V1SharedUpload up : uploads) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));

            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setContentDescription(up.fileName());
            LinearLayout.LayoutParams thumbLp =
                    new LinearLayout.LayoutParams(thumbSizePx, thumbSizePx);
            thumb.setLayoutParams(thumbLp);

            String fullUrl = ProfileCache.resolveServerUrl(profile, up.path());
            Glide.with(this)
                    .load(fullUrl != null ? fullUrl : up.path())
                    .centerCrop()
                    .placeholder(R.drawable.ic_notification_generic)
                    .error(R.drawable.ic_notification_generic)
                    .into(thumb);
            row.addView(thumb);

            View spacer = new View(this);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
            row.addView(spacer);

            MaterialButton btnUseAvatar = new MaterialButton(
                    this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            btnUseAvatar.setText(R.string.set_avatar);
            LinearLayout.LayoutParams avatarBtnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            avatarBtnLp.setMarginEnd(dp(8));
            btnUseAvatar.setLayoutParams(avatarBtnLp);
            btnUseAvatar.setOnClickListener(v -> {
                repo.dispatch(new SessionAction.SetAvatar(profileId, up.path()));
                Toast.makeText(this, R.string.avatar_updated, Toast.LENGTH_SHORT).show();
            });
            row.addView(btnUseAvatar);

            MaterialButton btnDelete = new MaterialButton(
                    this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            btnDelete.setText(R.string.delete);
            btnDelete.setOnClickListener(v -> {
                repo.dispatch(new SessionAction.DeleteUpload(profileId, up.path(), profile.userId));
                if (profile.userId != null) {
                    repo.dispatch(new SessionAction.ListUploads(profileId, profile.userId));
                }
            });
            row.addView(btnDelete);

            binding.containerUploads.addView(row);
        }
    }
    private void uploadSelectedUri(Uri uri, boolean asAvatar) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return;
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = is.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
            }
            String fileName = resolveDisplayName(uri, asAvatar ? "avatar.png" : "upload.bin");
            String base64 = Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP);
            if (asAvatar) {
                pendingAvatarUploadFileName = fileName;
                repo.dispatch(new SessionAction.UploadFile(profileId, fileName, base64));
                Toast.makeText(this, "Uploading avatar...", Toast.LENGTH_SHORT).show();
                if (profile.userId != null) {
                    repo.dispatch(new SessionAction.ListUploads(profileId, profile.userId));
                }
            } else {
                repo.dispatch(new SessionAction.UploadFile(profileId, fileName, base64));
                Toast.makeText(this, "Upload queued/sent", Toast.LENGTH_SHORT).show();
                if (profile.userId != null) {
                    repo.dispatch(new SessionAction.ListUploads(profileId, profile.userId));
                }
            }

        } catch (Exception e) {
            Toast.makeText(this, "Failed reading file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
    private String resolveDisplayName(Uri uri, String fallback) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = cursor.getString(idx);
                    if (name != null && !name.isEmpty()) {
                        return name;
                    }
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }
    private void copyText(String label, String value) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, value));
        }
    }
    private void copySensitiveText(String label, String secret) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) {
            return;
        }
        ClipData clip = ClipData.newPlainText(label, secret);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
    }
    private static String formatSecretGroups(String secret) {
        String clean = secret.replaceAll("\s+", "");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clean.length(); i++) {
            if (i > 0 && i % 4 == 0) {
                sb.append(' ');
            }
            sb.append(clean.charAt(i));
        }
        return sb.toString();
    }
    private static String textOf(TextInputEditText et) {
        return et.getText() == null ? "" : et.getText().toString().trim();
    }
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}