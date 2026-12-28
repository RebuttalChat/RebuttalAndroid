package uk.co.rebuttalchat.rebuttal.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityMainBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.ui.AppViewportState;
import uk.co.rebuttalchat.rebuttal.ui.ContextMenuHelper;
import uk.co.rebuttalchat.rebuttal.ui.CreateRoomDialog;
import uk.co.rebuttalchat.rebuttal.ui.PendingActionsDialog;
import uk.co.rebuttalchat.rebuttal.ui.ProfileSwitcher;
import uk.co.rebuttalchat.rebuttal.ui.RoomDragReorderHelper;
import uk.co.rebuttalchat.rebuttal.ui.RoomListAdapter;
import uk.co.rebuttalchat.rebuttal.ui.SurfaceKind;
import uk.co.rebuttalchat.rebuttal.ui.TextRoomFragment;
import uk.co.rebuttalchat.rebuttal.ui.UserListAdapter;
import uk.co.rebuttalchat.rebuttal.ui.VoiceLobbyFragment;
import uk.co.rebuttalchat.rebuttal.ui.windows.CustomWindowManager;
import uk.co.rebuttalchat.rebuttal.ui.windows.OpenWindowsAdapter;

public class MainActivity extends BaseThemedActivity implements SessionEventListener {
    public static final String EXTRA_PROFILE_ID = "profile_id";
    public static final String EXTRA_ROOM_ID = "room_id";
    public static final String EXTRA_IMAGE_URI = "image_uri";
    public static final String EXTRA_MESSAGE_IDX = "message_idx";

    private ActivityMainBinding binding;
    private SessionRepository repo;
    private ProfileStore profileStore;
    private Profile activeProfile;

    private RoomId pendingDestinationRoomId;
    private Uri pendingSharedImageUri;
    private int pendingTargetMessageIdx = -1;

    private final String viewportSurfaceKey = "main:" + System.identityHashCode(this);
    private ProfileId displayedProfileId;
    private RoomId displayedRoomId;

    private boolean isSignUpMode = false;
    private boolean isTwoFactorStep = false;

    private RoomListAdapter roomAdapter;
    private RoomListAdapter privateRoomAdapter;
    private UserListAdapter userAdapter;
    private CustomWindowManager customWindowManager;
    private OpenWindowsAdapter openWindowsAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        repo = SessionRepository.getInstance(this);
        super.onCreate(savedInstanceState);

        /* If it's a new user, Onboard them! */
        if (!new ClientPreferences(this).isOnboardingComplete()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }
        /* We have no servers to connect to! Add Server */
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

        /* Room list */
        roomAdapter = new RoomListAdapter(room -> {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            switchToRoom(room.id());
        });
        binding.rvRooms.setLayoutManager(new LinearLayoutManager(this));
        binding.rvRooms.setAdapter(roomAdapter);
        roomAdapter.setOnRoomLongClickListener((anchor, room) ->
                ContextMenuHelper.showRoomMenu(this, anchor, activeProfile.profileId, room, () -> {
                    roomAdapter.notifyDataSetChanged();
                    privateRoomAdapter.notifyDataSetChanged();
                }));
        RoomDragReorderHelper.attach(
                binding.rvRooms, roomAdapter, repo, () -> activeProfile != null ? activeProfile.profileId : null);

        /* Private room list */
        privateRoomAdapter = new RoomListAdapter(room -> {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            switchToRoom(room.id());
        });
        binding.rvPrivateRooms.setLayoutManager(new LinearLayoutManager(this));
        binding.rvPrivateRooms.setAdapter(privateRoomAdapter);
        privateRoomAdapter.setOnRoomLongClickListener((anchor, room) ->
                ContextMenuHelper.showRoomMenu(this, anchor, activeProfile.profileId, room));
        RoomDragReorderHelper.attach(
                binding.rvPrivateRooms, privateRoomAdapter, repo, () -> activeProfile != null ? activeProfile.profileId : null);

        binding.btnAddRoom.setOnClickListener(v ->
                CreateRoomDialog.show(this, repo, activeProfile.profileId, false, roomAdapter.getItemCount()));
        binding.btnAddPrivateRoom.setOnClickListener(v ->
                CreateRoomDialog.show(this, repo, activeProfile.profileId, true, 0));

        /* User list */
        userAdapter = new UserListAdapter(user -> {
            binding.drawerLayout.closeDrawer(GravityCompat.END);
            Fragment current = getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
            if (current instanceof TextRoomFragment textFragment) {
                textFragment.tagUser(user);
            }
        });
        binding.rvUsers.setLayoutManager(new LinearLayoutManager(this));
        binding.rvUsers.setAdapter(userAdapter);
        userAdapter.setOnUserLongClickListener((anchor, user) -> {
            Fragment current = getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
            Runnable mentionAction = (current instanceof TextRoomFragment textFragment)
                    ? () -> {
                binding.drawerLayout.closeDrawer(GravityCompat.END);
                textFragment.tagUser(user);
            }
                    : null;
            ContextMenuHelper.showUserMenu(this, anchor, activeProfile.profileId, user, mentionAction);
        });

        /* Window list */
        customWindowManager = new CustomWindowManager(this);
        customWindowManager.setOnWindowsChangedListener(this::refreshOpenWindowsList);

        openWindowsAdapter = new OpenWindowsAdapter(win -> {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            customWindowManager.reopenWindow(win.profileId(), win.windowId());
        });
        binding.rvOpenWindows.setLayoutManager(new LinearLayoutManager(this));
        binding.rvOpenWindows.setAdapter(openWindowsAdapter);
        refreshOpenWindowsList();

        binding.tvServerName.setText(activeProfile.serverName);
        binding.topAppBar.setTitle(activeProfile.serverName);
        binding.tvConnectServerName.setText(activeProfile.serverName);
        if (activeProfile.serverMotd != null) {
            binding.tvConnectMotd.setText(activeProfile.serverMotd);
        }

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
            if (activeProfile != null) {
                startActivity(ServerSettingsActivity.newIntent(MainActivity.this, activeProfile.profileId));
            }
        });

        setupAuthForm();
        setupProfileSwitcher();

        if (savedInstanceState == null) {
            consumeLaunchExtras(getIntent());
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumeLaunchExtras(intent);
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
    protected void onStart() {
        super.onStart();
        repo.addListener(this);
        if (displayedProfileId != null && displayedRoomId != null) {
            AppViewportState.getInstance().setSurfaceRoom(
                    viewportSurfaceKey,
                    SurfaceKind.ACTIVITY,
                    displayedProfileId,
                    displayedRoomId
            );
        }
        ProfileId pid = activeProfile.profileId;
        onSessionEvent(new SessionEvent.PhaseChanged(pid, repo.getPhase(pid), repo.getLastStatusDetail(pid)));
        onSessionEvent(new SessionEvent.StateUpdated(pid, repo.getSessionState(pid)));
    }

    @Override
    protected void onStop() {
        AppViewportState.getInstance().clearSurface(viewportSurfaceKey);
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    public void onSessionEvent(@NonNull SessionEvent event) {
        if (binding == null || activeProfile == null) {
            return;
        }
        ProfileId eventPid = event.profileId();
        if (event instanceof SessionEvent.CustomWindowOpened opened) {
            if (customWindowManager != null) {
                Profile target = repo.findProfile(eventPid);
                if (target != null) {
                    customWindowManager.presentWindow(target, opened.window());
                }
            }
            return;
        }
        if (event instanceof SessionEvent.CustomWindowClosed closed) {
            if (customWindowManager != null) {
                customWindowManager.closeWindow(eventPid, closed.windowId());
            }
            return;
        }
        if (!eventPid.equals(activeProfile.profileId)) {
            return;
        }
        if (event instanceof SessionEvent.PhaseChanged pc) {
            Profile fresh = repo.findProfile(eventPid);
            if (fresh != null) {
                activeProfile = fresh;
            }
            updateDrawerServerHeader(activeProfile);
            binding.tvConnectServerName.setText(activeProfile.serverName);
            if (activeProfile.serverMotd != null) {
                binding.tvConnectMotd.setText(activeProfile.serverMotd);
            }
            binding.tvConnectStatus.setText(pc.statusDetail());
            boolean isAuthenticatedSession = (activeProfile.authState == Profile.AuthState.AUTHENTICATED);
            switch (pc.phase()) {
                case CONNECTING_SOCKET, AUTHENTICATING, DISCONNECTED -> {
                    if (isAuthenticatedSession) {
                        showPostLoginState();
                    } else {
                        showPreLoginState();
                        binding.btnAuthSubmit.setEnabled(false);
                    }
                }
                case AWAITING_CREDENTIALS -> {
                    showPreLoginState();
                    isSignUpMode = activeProfile.startInSignUp;
                    isTwoFactorStep = false;
                    updateAuthFormVisibility();
                    binding.btnAuthSubmit.setEnabled(true);
                }
                case TWO_FACTOR_REQUIRED -> {
                    showPreLoginState();
                    isTwoFactorStep = true;
                    updateAuthFormVisibility();
                    binding.btnAuthSubmit.setEnabled(true);
                }
                case CONNECTED_V1 -> {
                    binding.cardWsError.setVisibility(View.GONE);
                    binding.emptyCenterPlaceholder.setText(R.string.loading_rooms);
                    showPostLoginState();
                }
            }
            updateDisconnectedBanner();
        } else if (event instanceof SessionEvent.PendingActionsChanged) {
            updateDisconnectedBanner();
        } else if (event instanceof SessionEvent.PrivateRoomReceipt prr) {
            binding.drawerLayout.closeDrawer(GravityCompat.END);
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            pendingDestinationRoomId = prr.roomId();
            switchToRoom(prr.roomId());
        } else if (event instanceof SessionEvent.StateUpdated su) {
            Profile fresh = repo.findProfile(eventPid);
            if (fresh != null) {
                activeProfile = fresh;
                updateDrawerServerHeader(fresh);
            }
            SessionState state = su.state();
            boolean canCreateRoom = state.hasPerm("createRoom");
            boolean canCreatePrivate = state.hasPerm("createPrivateRoom");
            boolean canRenameRoom = state.hasPerm("renameRoom");
            binding.btnAddRoom.setVisibility(canCreateRoom ? View.VISIBLE : View.GONE);
            binding.btnAddPrivateRoom.setVisibility(canCreatePrivate ? View.VISIBLE : View.GONE);
            List<V1SharedRoom> publicRooms = new ArrayList<>();
            List<V1SharedRoom> privateRooms = new ArrayList<>();
            for (V1SharedRoom r : state.rooms) {
                if (r.owner() != null) {
                    privateRooms.add(r);
                } else {
                    publicRooms.add(r);
                }
            }
            Comparator<V1SharedRoom> byPos =
                    Comparator.comparingInt(r -> r.position() != null ? r.position() : 0);
            publicRooms.sort(byPos);
            privateRooms.sort(byPos);
            roomAdapter.setSessionState(activeProfile.profileId, state);
            privateRoomAdapter.setSessionState(activeProfile.profileId, state);
            roomAdapter.setCanReorder(canRenameRoom);
            privateRoomAdapter.setCanReorder(canRenameRoom);
            roomAdapter.submitList(publicRooms);
            privateRoomAdapter.submitList(privateRooms);
            userAdapter.submitList(state.users);
            boolean canShowRooms = repo.getPhase(activeProfile.profileId) == ConnectionPhase.CONNECTED_V1
                    || activeProfile.authState == Profile.AuthState.AUTHENTICATED;
            if (canShowRooms) {
                ensureAnyRoomSelected();
            }
        } else if (event instanceof SessionEvent.ConnectionError err) {
            if (err.error() != null) {
                showWsError("Server error: " + err.error());
            } else if (err.closeCode() != null) {
                String desc = describeCloseCode(err.closeCode(), err.closeReason());
                if (binding.cardWsError.getVisibility() == View.VISIBLE) {
                    binding.tvWsError.setText(binding.tvWsError.getText() + "\n" + desc);
                } else {
                    showWsError(desc);
                }
            }
        }
    }

    private void updateDisconnectedBanner() {
        if (binding == null || activeProfile == null) {
            return;
        }
        ProfileId pid = activeProfile.profileId;
        boolean isAuthed = activeProfile.authState == Profile.AuthState.AUTHENTICATED;
        boolean isConnected = repo.getPhase(pid) == ConnectionPhase.CONNECTED_V1;
        int pendingCount = repo.getOutbox().getCount(pid);
        List<String> warnings = repo.getDismissibleWarnings(pid);
        if (isAuthed && !warnings.isEmpty()) {
            binding.bannerDisconnected.setVisibility(View.VISIBLE);
            binding.tvDisconnectedBanner.setText(getString(R.string.upload_failed_banner, warnings.get(0)));
            binding.tvPendingActionsBadge.setText(R.string.dismiss);
            binding.bannerDisconnected.setOnClickListener(v -> repo.dismissTopWarning(pid));
        } else if (isAuthed && (!isConnected || pendingCount > 0)) {
            binding.bannerDisconnected.setVisibility(View.VISIBLE);
            binding.tvDisconnectedBanner.setText(
                    isConnected ? R.string.sending_backlog : R.string.connection_lost
            );
            binding.tvPendingActionsBadge.setText(pendingCount > 0 ? (pendingCount + " pending") : "");
            binding.bannerDisconnected.setOnClickListener(v ->
                    PendingActionsDialog.show(this, repo, pid, this::updateDisconnectedBanner));
        } else {
            binding.bannerDisconnected.setVisibility(View.GONE);
        }
    }

    private void showPreLoginState() {
        binding.scrollPreLogin.setVisibility(View.VISIBLE);
        binding.emptyCenterPlaceholder.setVisibility(View.GONE);
    }

    private void showPostLoginState() {
        binding.scrollPreLogin.setVisibility(View.GONE);
        boolean hasSelectedRoom = activeProfile != null
                && repo.getSessionState(activeProfile.profileId).viewingRoomId != null;
        binding.emptyCenterPlaceholder.setVisibility(hasSelectedRoom ? View.GONE : View.VISIBLE);
        binding.roomFragmentContainer.setVisibility(hasSelectedRoom ? View.VISIBLE : View.GONE);
    }

    private void updateAuthFormVisibility() {
        binding.tilAuth2fa.setVisibility(isTwoFactorStep ? View.VISIBLE : View.GONE);
        binding.tilAuthUsername.setVisibility(!isTwoFactorStep && isSignUpMode ? View.VISIBLE : View.GONE);
        binding.tilAuthInvite.setVisibility(!isTwoFactorStep && isSignUpMode ? View.VISIBLE : View.GONE);
        binding.tilAuthEmail.setVisibility(!isTwoFactorStep ? View.VISIBLE : View.GONE);
        binding.tilAuthPassword.setVisibility(!isTwoFactorStep ? View.VISIBLE : View.GONE);
        if (isTwoFactorStep) {
            binding.btnAuthSubmit.setText(R.string.verify_2fa_code);
            binding.btnAuthToggleMode.setText(R.string.back_to_login);
        } else if (isSignUpMode) {
            binding.btnAuthSubmit.setText(R.string.sign_up);
            binding.btnAuthToggleMode.setText(R.string.log_in_arrow);
        } else {
            binding.btnAuthSubmit.setText(R.string.log_in);
            binding.btnAuthToggleMode.setText(R.string.sign_up_arrow);
        }
    }

    private void updateDrawerServerHeader(@Nullable Profile profile) {
        if (profile == null) {
            binding.tvServerName.setText(R.string.no_server);
            Glide.with(binding.ivServerIcon).clear(binding.ivServerIcon);
            binding.ivServerIcon.setImageResource(R.drawable.ic_launcher_foreground);
            return;
        }
        String serverTitle = (profile.serverName != null && !profile.serverName.isEmpty())
                ? profile.serverName
                : profile.authority;
        binding.tvServerName.setText(serverTitle);
        String iconUrl = repo.getRoomCache().getServerIconUrl(profile);
        Glide.with(binding.ivServerIcon)
                .load(iconUrl)
                .placeholder(R.drawable.ic_launcher_foreground)
                .fallback(R.drawable.ic_launcher_foreground)
                .error(R.drawable.ic_launcher_foreground)
                .fitCenter()
                .into(binding.ivServerIcon);
    }

    private void showWsError(@NonNull String message) {
        binding.cardWsError.setVisibility(View.VISIBLE);
        binding.tvWsError.setText(message);
    }

    @NonNull
    private static String describeCloseCode(int code, @Nullable String reason) {
        String label = switch (code) {
            case 1000 -> "Normal closure";
            case 3001 -> "Invalid protocol packet";
            case 3002 -> "Authentication error";
            case 3003 -> "Session replaced";
            case 3004 -> "Session revoked";
            case 3005 -> "Server error";
            default -> "Socket closed";
        };
        String suffix = (reason != null && !reason.isEmpty()) ? (": " + reason) : "";
        return "Close " + code + " (" + label + ")" + suffix;
    }

    private void renderRoom(@NonNull V1SharedRoom room) {
        ProfileId boundProfileId = activeProfile.profileId;
        displayedProfileId = boundProfileId;
        displayedRoomId = room.id();
        AppViewportState.getInstance().setSurfaceRoom(
                viewportSurfaceKey,
                SurfaceKind.ACTIVITY,
                boundProfileId,
                room.id()
        );
        NotificationHelper.clearRoomNotification(this, activeProfile, room.id());
        SessionState st = repo.getSessionState(boundProfileId);
        binding.topAppBar.setTitle(st != null ? st.resolveRoomName(room) : room.name());
        binding.emptyCenterPlaceholder.setVisibility(View.GONE);
        binding.roomFragmentContainer.setVisibility(View.VISIBLE);
        binding.drawerLayout.closeDrawer(GravityCompat.START);
        if (room.type() == V1SharedRoomType.VOICE) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.room_fragment_container, VoiceLobbyFragment.newInstance(boundProfileId, room.id()))
                    .commit();
        } else {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.room_fragment_container, TextRoomFragment.newInstance(boundProfileId, room.id()))
                    .commit();
        }
    }

    private void applyProfileAuthDefaults(@NonNull Profile profile) {
        isSignUpMode = profile.startInSignUp;
        isTwoFactorStep = false;
        binding.etAuthInvite.setText(profile.pendingInviteCode != null ? profile.pendingInviteCode : "");
        binding.cardWsError.setVisibility(View.GONE);
        updateAuthFormVisibility();
    }

    private void setupProfileSwitcher() {
        binding.btnSwitchProfile.setOnClickListener(v -> {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
            ProfileSwitcher sheet = new ProfileSwitcher();
            sheet.setCallbacks(new ProfileSwitcher.Callbacks() {
                @Override
                public void onProfileSelected(Profile profile) {
                    pendingDestinationRoomId = null;
                    activeProfile = profile;
                    profileStore.saveAndActivate(profile);
                    applyProfileAuthDefaults(profile);
                    Fragment existing =
                            getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
                    if (existing != null) {
                        getSupportFragmentManager().beginTransaction().remove(existing).commitNow();
                    }
                    binding.roomFragmentContainer.setVisibility(View.GONE);
                    binding.emptyCenterPlaceholder.setVisibility(View.VISIBLE);
                    binding.emptyCenterPlaceholder.setText(R.string.connecting);
                    roomAdapter.submitList(List.of());
                    privateRoomAdapter.submitList(List.of());
                    userAdapter.submitList(List.of());
                    String headerTitle = profile.serverName != null ? profile.serverName : profile.authority;
                    binding.topAppBar.setTitle(headerTitle);
                    refreshOpenWindowsList();
                    ProfileId pid = profile.profileId;
                    repo.ensureConnected(profile);
                    onSessionEvent(new SessionEvent.PhaseChanged(pid, repo.getPhase(pid), repo.getLastStatusDetail(pid)));
                    onSessionEvent(new SessionEvent.StateUpdated(pid, repo.getSessionState(pid)));
                }

                @Override
                public void onProfileLoggedOut(Profile profile) {
                    repo.dispatch(new SessionAction.Logout(profile.profileId));
                    recreate();
                }

                @Override
                public void onProfileDeleted(Profile profile) {
                    Profile next = profileStore.getActive();
                    if (next == null) {
                        startActivity(new Intent(MainActivity.this, AddProfileActivity.class));
                        finish();
                    } else {
                        recreate();
                    }
                }

                @Override
                public void onAddProfileRequested() {
                    startActivity(new Intent(MainActivity.this, AddProfileActivity.class));
                }
            });
            sheet.show(getSupportFragmentManager(), "profile_switcher");
        });
    }

    private void setupAuthForm() {
        applyProfileAuthDefaults(activeProfile);
        isSignUpMode = activeProfile.startInSignUp;
        if (activeProfile.pendingInviteCode != null) {
            binding.etAuthInvite.setText(activeProfile.pendingInviteCode);
        }
        updateAuthFormVisibility();
        binding.btnAuthToggleMode.setOnClickListener(v -> {
            isTwoFactorStep = false;
            isSignUpMode = !isSignUpMode;
            updateAuthFormVisibility();
        });
        binding.btnAuthSubmit.setOnClickListener(v -> {
            binding.cardWsError.setVisibility(View.GONE);
            binding.tilAuthEmail.setError(null);
            binding.tilAuthPassword.setError(null);
            ProfileId pid = activeProfile.profileId;
            if (isTwoFactorStep) {
                String code = textOf(binding.etAuth2fa);
                if (code.isEmpty()) {
                    binding.tilAuthEmail.setError("2FA is required");
                    return;
                }
                repo.dispatch(new SessionAction.SubmitTwoFactor(pid, code));
                return;
            }
            String email = textOf(binding.etAuthEmail);
            String password = textOf(binding.etAuthPassword);
            if (email.isEmpty()) {
                binding.tilAuthEmail.setError("Email is required");
                return;
            }
            if (password.length() < 10) {
                binding.tilAuthPassword.setError("Password must be at least 10 characters");
                return;
            }
            if (isSignUpMode) {
                String userName = textOf(binding.etAuthUsername);
                if (userName.isEmpty()) {
                    binding.tilAuthPassword.setError("Display name is required");
                    return;
                }
                repo.dispatch(new SessionAction.Signup(pid, userName, email, password, textOf(binding.etAuthInvite)));
            } else {
                repo.dispatch(new SessionAction.Login(pid, email, password));
            }
        });
    }

    @NonNull
    private static String textOf(@NonNull TextInputEditText et) {
        return et.getText() == null ? "" : et.getText().toString().trim();
    }

    private void consumeLaunchExtras(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }
        UUID pidUuid = extractUuidExtra(intent, EXTRA_PROFILE_ID);
        UUID ridUuid = extractUuidExtra(intent, EXTRA_ROOM_ID);
        Uri imageUri = IntentCompat.getParcelableExtra(intent, EXTRA_IMAGE_URI, Uri.class);
        int messageIdx = intent.getIntExtra(EXTRA_MESSAGE_IDX, -1);
        ProfileId profileId = pidUuid != null ? ProfileId.of(pidUuid) : null;
        RoomId roomId = ridUuid != null ? RoomId.of(ridUuid) : null;
        if (profileId == null && roomId == null && imageUri == null) {
            return;
        }
        if (roomId != null) {
            pendingDestinationRoomId = roomId;
        }
        if (imageUri != null) {
            pendingSharedImageUri = imageUri;
        }
        if (messageIdx >= 0) {
            pendingTargetMessageIdx = messageIdx;
        }
        switchToProfile(profileId);
        switchToRoom(roomId);
    }

    @Nullable
    private static UUID extractUuidExtra(@NonNull Intent intent, @NonNull String key) {
        UUID uuid = IntentCompat.getSerializableExtra(intent, key, UUID.class);
        if (uuid != null) {
            return uuid;
        }
        ProfileId profileId = IntentCompat.getSerializableExtra(intent, key, ProfileId.class);
        if (profileId != null) {
            return profileId.value();
        }
        String str = intent.getStringExtra(key);
        if (str != null && !str.isEmpty()) {
            try {
                return UUID.fromString(str);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    private void switchToProfile(@Nullable ProfileId targetId) {
        if (targetId == null) {
            return;
        }
        Profile target = repo.findProfile(targetId);
        if (target == null) {
            return;
        }
        if (activeProfile != null && activeProfile.profileId.equals(target.profileId)) {
            return;
        }
        if (activeProfile != null) {
            repo.setViewingRoom(activeProfile.profileId, null);
        }
        displayedProfileId = null;
        displayedRoomId = null;
        AppViewportState.getInstance().clearSurface(viewportSurfaceKey);
        activeProfile = target;
        profileStore.saveAndActivate(target);
        applyProfileAuthDefaults(target);
        updateDrawerServerHeader(target);
        Fragment existing =
                getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
        if (existing != null) {
            getSupportFragmentManager().beginTransaction().remove(existing).commitNow();
        }
        binding.roomFragmentContainer.setVisibility(View.GONE);
        binding.emptyCenterPlaceholder.setVisibility(View.VISIBLE);
        binding.emptyCenterPlaceholder.setText(R.string.connecting);
        binding.topAppBar.setTitle(target.serverName != null ? target.serverName : target.authority);
        roomAdapter.submitList(List.of());
        privateRoomAdapter.submitList(List.of());
        userAdapter.submitList(List.of());

        ProfileId pid = target.profileId;
        repo.ensureConnected(target);
        onSessionEvent(new SessionEvent.PhaseChanged(pid, repo.getPhase(pid), repo.getLastStatusDetail(pid)));
        onSessionEvent(new SessionEvent.StateUpdated(pid, repo.getSessionState(pid)));
        ensureAnyRoomSelected();
    }


    private void switchToRoom(@Nullable RoomId targetRoomId) {
        if (targetRoomId == null || activeProfile == null) {
            return;
        }
        SessionState state = repo.getSessionState(activeProfile.profileId);
        if (state == null) {
            return;
        }
        V1SharedRoom targetRoom = state.findRoom(targetRoomId);
        if (targetRoom == null) {
            return;
        }
        Uri pendingUri = null;
        int targetMsgIdx = -1;
        if (targetRoom.id().equals(pendingDestinationRoomId)) {
            pendingDestinationRoomId = null;
            pendingUri = pendingSharedImageUri;
            pendingSharedImageUri = null;
            targetMsgIdx = pendingTargetMessageIdx;
            pendingTargetMessageIdx = -1;
        }
        boolean alreadyOpen = activeProfile.profileId.equals(displayedProfileId)
                && targetRoomId.equals(displayedRoomId)
                && getSupportFragmentManager().findFragmentById(R.id.room_fragment_container) != null;
        if (!alreadyOpen) {
            renderRoom(targetRoom);
        } else {
            binding.drawerLayout.closeDrawer(GravityCompat.START);
        }
        if (pendingUri != null || targetMsgIdx >= 0) {
            getSupportFragmentManager().executePendingTransactions();
            Fragment f = getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
            if (f instanceof TextRoomFragment textFrag) {
                if (pendingUri != null) {
                    textFrag.attachImageUri(pendingUri);
                }
                if (targetMsgIdx >= 0) {
                    textFrag.scrollToMessageIdx(targetMsgIdx);
                }
            }
        }
    }

    private void ensureAnyRoomSelected() {
        if (activeProfile == null) {
            return;
        }
        SessionState state = repo.getSessionState(activeProfile.profileId);
        if (state == null || state.rooms.isEmpty()) {
            return;
        }
        if (pendingDestinationRoomId != null && state.findRoom(pendingDestinationRoomId) != null) {
            switchToRoom(pendingDestinationRoomId);
            return;
        }
        Fragment current =
                getSupportFragmentManager().findFragmentById(R.id.room_fragment_container);
        boolean currentStillValid = current != null
                && activeProfile.profileId.equals(displayedProfileId)
                && displayedRoomId != null
                && state.findRoom(displayedRoomId) != null;
        if (currentStillValid) {
            return;
        }
        for (V1SharedRoom r : state.rooms) {
            if (r.type() == V1SharedRoomType.TEXT) {
                renderRoom(r);
                return;
            }
        }
    }

    private void refreshOpenWindowsList() {
        if (openWindowsAdapter == null || customWindowManager == null || activeProfile == null) {
            return;
        }
        openWindowsAdapter.submitList(customWindowManager.getWindowsForProfile(activeProfile.profileId));
    }

    @Override
    protected void onDestroy() {
        if (customWindowManager != null) {
            customWindowManager.dismissAll();
        }
        super.onDestroy();
    }

    @Override
    protected void onThemeUpdated() {
        if (binding != null) {
            Glide.with(this).clear(binding.ivServerIcon);
        }
        Glide.get(this).clearMemory();
    }
}