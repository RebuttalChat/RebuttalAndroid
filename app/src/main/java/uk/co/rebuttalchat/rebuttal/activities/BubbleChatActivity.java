package uk.co.rebuttalchat.rebuttal.activities;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.divider.MaterialDivider;

import java.util.UUID;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;
import uk.co.rebuttalchat.rebuttal.ui.AppViewportState;
import uk.co.rebuttalchat.rebuttal.ui.SurfaceKind;
import uk.co.rebuttalchat.rebuttal.ui.TextRoomFragment;

public class BubbleChatActivity extends AppCompatActivity {
    private static final String TAG = "BubbleChatActivity";
    public static final String EXTRA_PROFILE_ID = "profile_id";
    public static final String EXTRA_ROOM_ID = "room_id";

    private final String viewportSurfaceKey = "bubble:" + System.identityHashCode(this);
    private SessionRepository repo;
    private ProfileId profileId;
    private RoomId roomId;
    private int fragmentContainerId;
    private TextView tvRoomTitle;
    private TextView tvAccountSubtitle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        boolean isLight = ThemeManager.isLightTheme(this);
        SystemBarStyle barStyle = isLight
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);

        repo = SessionRepository.getInstance(this);
        if (!parseTargetFromIntent(getIntent())) {
            finish();
            return;
        }

        Profile profile = repo.findProfile(profileId);
        if (profile == null) {
            Log.w(TAG, "Profile not found for bubble: " + profileId);
            finish();
            return;
        }
        NotificationHelper.clearRoomPingsNotification(this, profile, roomId);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(MaterialColors.getColor(
                this, android.R.attr.colorBackground, Color.BLACK));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = dp(14);
        int padV = dp(8);
        header.setPadding(padH, padV, padH, padV);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvRoomTitle = new TextView(this);
        tvRoomTitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        tvRoomTitle.setMaxLines(1);
        titleCol.addView(tvRoomTitle);

        tvAccountSubtitle = new TextView(this);
        tvAccountSubtitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        tvAccountSubtitle.setTextColor(MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
        tvAccountSubtitle.setMaxLines(1);
        titleCol.addView(tvAccountSubtitle);

        MaterialButton btnExpand = new MaterialButton(
                this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnExpand.setText(R.string.bubble_open_in_app);
        btnExpand.setOnClickListener(v -> {
            Intent full = new Intent(this, MainActivity.class);
            full.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            full.putExtra(MainActivity.EXTRA_PROFILE_ID, profileId.value());
            full.putExtra(MainActivity.EXTRA_ROOM_ID, roomId.value());
            startActivity(full);
        });

        header.addView(titleCol);
        header.addView(btnExpand);
        root.addView(header);
        root.addView(new MaterialDivider(this));

        fragmentContainerId = View.generateViewId();
        FrameLayout fragmentContainer = new FrameLayout(this);
        fragmentContainer.setId(fragmentContainerId);
        fragmentContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(fragmentContainer);

        setContentView(root);

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            header.setPadding(padH + bars.left, padV + bars.top, padH + bars.right, padV);
            fragmentContainer.setPadding(bars.left, 0, bars.right, Math.max(bars.bottom, ime.bottom));
            return insets;
        });

        updateHeaderLabels(profile);

        if (savedInstanceState == null) {
            mountRoomFragment();
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (parseTargetFromIntent(intent)) {
            Profile profile = repo.findProfile(profileId);
            if (profile != null) {
                AppViewportState.getInstance().setSurfaceRoom(
                        viewportSurfaceKey,
                        SurfaceKind.BUBBLE,
                        profileId,
                        roomId
                );
                updateHeaderLabels(profile);
                mountRoomFragment();
            }
        }
    }

    private boolean parseTargetFromIntent(@Nullable Intent intent) {
        if (intent == null) {
            return false;
        }
        UUID rawProfile = IntentCompat.getSerializableExtra(intent, EXTRA_PROFILE_ID, UUID.class);
        UUID rawRoom = IntentCompat.getSerializableExtra(intent, EXTRA_ROOM_ID, UUID.class);
        if (rawProfile == null || rawRoom == null) {
            return false;
        }
        this.profileId = ProfileId.of(rawProfile);
        this.roomId = RoomId.of(rawRoom);
        return true;
    }


    private void mountRoomFragment() {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(fragmentContainerId, TextRoomFragment.newInstance(profileId, roomId, true))
                .commit();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (profileId != null && roomId != null) {
            AppViewportState.getInstance().setSurfaceRoom(
                    viewportSurfaceKey,
                    SurfaceKind.BUBBLE,
                    profileId,
                    roomId
            );
        }
        Profile profile = repo.findProfile(profileId);
        if (profile != null) {
            updateHeaderLabels(profile);
            if (repo.getPhase(profileId) == ConnectionPhase.DISCONNECTED) {
                RebuttalConnectionService.start(this);
            }
        }
    }

    @Override
    protected void onStop() {
        AppViewportState.getInstance().clearSurface(viewportSurfaceKey);
        super.onStop();
    }

    private void updateHeaderLabels(Profile profile) {
        SessionState state = repo.getSessionState(profileId);
        V1SharedRoom room = state.findRoom(roomId);
        String roomLabel = room != null ? room.name() : getString(R.string.app_name);
        String serverLabel = profile.serverName != null ? profile.serverName : profile.authority;
        String acctLabel = (profile.userName != null && !profile.userName.isEmpty())
                ? (profile.userName + " @ " + serverLabel)
                : serverLabel;
        tvRoomTitle.setText(roomLabel);
        tvAccountSubtitle.setText(acctLabel);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}