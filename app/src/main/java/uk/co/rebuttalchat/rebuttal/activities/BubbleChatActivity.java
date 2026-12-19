package uk.co.rebuttalchat.rebuttal.activities;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.ui.AppViewportState;
import uk.co.rebuttalchat.rebuttal.ui.SurfaceKind;

public class BubbleChatActivity extends AppCompatActivity {
    public static final String EXTRA_PROFILE_ID = "profile_id";
    public static final String EXTRA_ROOM_ID = "room_id";

    private final String viewportSurfaceKey = "bubble:" + System.identityHashCode(this);
    private ProfileId profileId;
    private RoomId roomId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_bubble_chat);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        String rawPid = getIntent().getStringExtra(EXTRA_PROFILE_ID);
        String rawRid = getIntent().getStringExtra(EXTRA_ROOM_ID);
        if (rawPid != null && rawRid != null) {
            try {
                profileId = ProfileId.parse(rawPid);
                roomId = RoomId.parse(rawRid);
            } catch (IllegalArgumentException ignored) {}
        }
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
    }

    @Override
    protected void onStop() {
        AppViewportState.getInstance().clearSurface(viewportSurfaceKey);
        super.onStop();
    }
}