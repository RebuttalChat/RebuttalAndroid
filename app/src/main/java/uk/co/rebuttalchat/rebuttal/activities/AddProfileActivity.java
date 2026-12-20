package uk.co.rebuttalchat.rebuttal.activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.connect.ServerEndpoint;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.TlsClientFactory;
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
            options.setPrompt(getString(R.string.scan_an_invite_qr_code));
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
                    Toast.makeText(this, getString(R.string.could_not_reach_server, err.message()), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void showSelfSignedWarning(
            ServerEndpoint endpoint,
            boolean fromQrInvite,
            TlsClientFactory.ProbeResult.UntrustedCert cert
    ) {
        String body = getString(R.string.certificate_self_signed_warning, endpoint.authority(), cert.subject(), cert.issuer(), cert.validUntil(), cert.sha256Hex());

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.untrusted_server_certificate)
                .setMessage(body)
                .setCancelable(false)
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(R.string.trust_continue, (d, w) ->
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
        binding.btnSubmitUrl.setText(loading ? getString(R.string.checking) : getString(R.string.connect));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ioExecutor.shutdownNow();
    }
}
