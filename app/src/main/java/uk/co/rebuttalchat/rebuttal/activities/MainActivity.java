package uk.co.rebuttalchat.rebuttal.activities;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityMainBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public class MainActivity extends AppCompatActivity implements SessionEventListener {
    private ActivityMainBinding binding;
    private SessionRepository repo;
    private ProfileStore profileStore;
    private Profile activeProfile;
    private ThemeFamily appliedFamily;
    private boolean appliedLight;

    private RoomId pendingDestinationRoomId;
    private Uri pendingSharedImageUri;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        repo = SessionRepository.getInstance(this);

        appliedFamily = ThemeManager.getSavedFamily(this);
        appliedLight = ThemeManager.isLightTheme(this);
        SystemBarStyle barStyle = appliedLight
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);

        /* If it's a new user, Onboard them! */
        if (!new ClientPreferences(this).isOnboardingComplete()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }
        /* We have no servers to connect to! Add Server */
        repo = SessionRepository.getInstance(this);
        profileStore = repo.getProfileStore();
        activeProfile = profileStore.getActive();
        if (activeProfile == null) {
            startActivity(new Intent(this, AddProfileActivity.class));
            finish();
            return;
        }


        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applySystemBarInsets();

        // Buttons to open side panels
        binding.topAppBar.setNavigationOnClickListener(v ->
                binding.drawerLayout.openDrawer(GravityCompat.START));
        binding.topAppBar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_open_right_drawer) {
                binding.drawerLayout.openDrawer(GravityCompat.END);
                return true;
            }
            return false;
        });

        binding.tvServerName.setText(activeProfile.serverName);
        binding.topAppBar.setTitle(activeProfile.serverName);
        binding.tvConnectServerName.setText(activeProfile.serverName);
        if (activeProfile.serverMotd != null) {
            binding.tvConnectMotd.setText(activeProfile.serverMotd);
        }


        binding.rvRooms.setLayoutManager(new LinearLayoutManager(this));
        binding.rvOpenWindows.setLayoutManager(new LinearLayoutManager(this));
        binding.rvUsers.setLayoutManager(new LinearLayoutManager(this));

        binding.topAppBar.setNavigationOnClickListener(v ->
                binding.drawerLayout.openDrawer(GravityCompat.START));
        binding.topAppBar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_open_right_drawer) {
                binding.drawerLayout.openDrawer(GravityCompat.END);
                return true;
            }
            return false;
        });

        binding.btnClientSettings.setOnClickListener(v -> {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            startActivity(new Intent(MainActivity.this, ClientSettingsActivity.class));
        });
        binding.btnAccountSettings.setOnClickListener(v -> {
            binding.drawerLayout.closeDrawer(GravityCompat.END);
            if (activeProfile != null) {
                startActivity(AccountSettingsActivity.newIntent(MainActivity.this, activeProfile.profileId));
            }
        });
        binding.btnServerSettings.setOnClickListener(v -> {
            binding.drawerLayout.closeDrawer(GravityCompat.END);
            if (activeProfile!=null){
                startActivity(ServerSettingsActivity.newIntent(MainActivity.this, activeProfile.profileId));
            }
        });

    }

    private void applySystemBarInsets() {
        final int drawerPadPx = Math.round(12 * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());

            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) binding.topAppBar.getLayoutParams();
            lp.topMargin = bars.top;
            binding.topAppBar.setLayoutParams(lp);

            int bottomInset = Math.max(bars.bottom, ime.bottom);
            binding.centerPaneContainer.setPadding(0, 0, 0, bottomInset);

            binding.leftDrawer.setPadding(
                    drawerPadPx, bars.top + drawerPadPx, drawerPadPx, bars.bottom + drawerPadPx);
            binding.rightDrawer.setPadding(
                    drawerPadPx, bars.top + drawerPadPx, drawerPadPx, bars.bottom + drawerPadPx);
            return windowInsets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedFamily != ThemeManager.getSavedFamily(this)
                || appliedLight != ThemeManager.isLightTheme(this)) {
            recreate();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        repo.addListener(this);
    }


    @Override
    protected void onStop() {
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    public void onSessionEvent(@NonNull SessionEvent event) {
        if (binding == null || activeProfile == null) {
            return;
        }
        ProfileId eventPid = event.profileId();
        // TODO
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }


}