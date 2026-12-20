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
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.zxing.BarcodeFormat;
import com.journeyapps.barcodescanner.BarcodeEncoder;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import uk.co.rebuttalchat.java.protocol.V1SharedDeviceMetadata;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.connect.ServerEndpoint;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityAccountSettingsBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityAddProfileBinding;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public class AddProfileActivity extends AppCompatActivity {
    private ActivityAddProfileBinding binding;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private final ActivityResultLauncher<ScanOptions> qrLauncher =
            registerForActivityResult(new ScanContract(), result -> {
                if (result.getContents() != null) {
                    probeAndCreateProfile(result.getContents().trim(), true);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAddProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.btnSubmitUrl.setOnClickListener(v -> {
            String raw = binding.etServerUrl.getText() == null
                    ? "" : binding.etServerUrl.getText().toString().trim();
            probeAndCreateProfile(raw, false);
        });

        binding.btnScanQr.setOnClickListener(v -> {
            ScanOptions options = new ScanOptions();
            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
            options.setPrompt("Scan an invite QR code");
            options.setBeepEnabled(false);
            qrLauncher.launch(options);
        });
    }

    private void probeAndCreateProfile(String rawInput, boolean fromQrInvite) {
        final ServerEndpoint endpoint;
        try {
            endpoint = ServerEndpoint.parse(rawInput);
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        setLoading(true);
        ioExecutor.execute(() -> {
            TlsClientFactory.ProbeResult result = TlsClientFactory.probeRoot(endpoint);
            runOnUiThread(() -> {
                setLoading(false);
                if (result instanceof TlsClientFactory.ProbeResult.TrustedCa) {
                    finalizeProfile(endpoint, fromQrInvite, null);
                } else if (result instanceof TlsClientFactory.ProbeResult.UntrustedCert untrusted) {
                    showSelfSignedWarning(endpoint, fromQrInvite, untrusted);
                } else if (result instanceof TlsClientFactory.ProbeResult.NetworkError err) {
                    Toast.makeText(this, "Could not reach server: " + err.message(), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void showSelfSignedWarning(
            ServerEndpoint endpoint,
            boolean fromQrInvite,
            TlsClientFactory.ProbeResult.UntrustedCert cert
    ) {
        String body = "The certificate for " + endpoint.authority() + " is self-signed.\n\n"
                + "Subject: " + cert.subject() + "\n"
                + "Issuer: " + cert.issuer() + "\n"
                + "Expires: " + cert.validUntil() + "\n\n"
                + "SHA-256 Fingerprint:\n" + cert.sha256Hex() + "\n\n"
                + "Only continue if you trust this server. This fingerprint will be saved and checked on all future connections.";

        new MaterialAlertDialogBuilder(this)
                .setTitle("Untrusted Server Certificate")
                .setMessage(body)
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .setPositiveButton("Trust & Continue", (d, w) ->
                        finalizeProfile(endpoint, fromQrInvite, cert.sha256Hex()))
                .show();
    }
    private void finalizeProfile(ServerEndpoint endpoint, boolean fromQrInvite, String pinnedSha256) {
        Profile profile = ProfileStore.createProfile(endpoint, fromQrInvite);
        profile.pinnedCertSha256 = pinnedSha256;

        SessionRepository repo = SessionRepository.getInstance(this);
        repo.getProfileStore().saveAndActivate(profile);
        RebuttalConnectionService.start(this);
        repo.switchProfile(profile);

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MainActivity.EXTRA_PROFILE_ID, profile.profileId.value());
        startActivity(intent);
        finish();
    }

    private void setLoading(boolean loading) {
        binding.btnSubmitUrl.setEnabled(!loading);
        binding.btnScanQr.setEnabled(!loading);
        binding.etServerUrl.setEnabled(!loading);
        binding.btnSubmitUrl.setText(loading ? "Checking..." : "Connect");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ioExecutor.shutdownNow();
    }
}
