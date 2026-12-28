package uk.co.rebuttalchat.rebuttal.activities;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.CachedRoom;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.databinding.ActivityShareTargetBinding;
import uk.co.rebuttalchat.rebuttal.ui.ShareTargetAdapter;
import uk.co.rebuttalchat.rebuttal.ui.ShareTargetRow;


public final class ShareTargetActivity extends BaseThemedActivity implements SessionEventListener {

    private ActivityShareTargetBinding binding;
    private ProfileStore profileStore;
    private SessionRepository repo;
    private Uri sharedImageUri;
    private ShareTargetAdapter adapter;

    private final Map<ProfileId, List<CachedRoom>> roomsByProfileId = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        binding = ActivityShareTargetBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        repo = SessionRepository.getInstance(this);
        profileStore = repo.getProfileStore();
        ProfileCache roomCache = repo.getRoomCache();

        Intent intent = getIntent();
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            sharedImageUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class);
        }
        if (sharedImageUri == null) {
            finish();
            return;
        }

        applyInsets();
        binding.toolbarShare.setNavigationOnClickListener(v -> finish());
        Glide.with(binding.ivSharePreview).load(sharedImageUri).centerCrop().into(binding.ivSharePreview);

        adapter = new ShareTargetAdapter(roomCache, this::launchMainWithShare);
        binding.rvShareTargets.setLayoutManager(new LinearLayoutManager(this));
        binding.rvShareTargets.setAdapter(adapter);

        for (Profile p : profileStore.listAll()) {
            if (roomCache.hasCachedRooms(p.profileId)) {
                roomsByProfileId.put(p.profileId, filterCachedTextRooms(roomCache.getRooms(p.profileId)));
            }
            List<V1SharedRoom> liveRooms = repo.getSessionState(p.profileId).rooms;
            if (!liveRooms.isEmpty()) {
                roomsByProfileId.put(p.profileId, filterLiveTextRooms(liveRooms));
            } else if (p.authState == Profile.AuthState.AUTHENTICATED) {
                repo.ensureConnected(p);
            }
        }

        rebuildList();
    }

    private void applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) binding.toolbarShare.getLayoutParams();
            lp.topMargin = bars.top;
            binding.toolbarShare.setLayoutParams(lp);
            binding.rvShareTargets.setPadding(0, 0, 0, bars.bottom);
            return windowInsets;
        });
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
        if (event instanceof SessionEvent.StateUpdated updated) {
            ProfileId pid = updated.profileId();
            if (!updated.state().rooms.isEmpty()) {
                roomsByProfileId.put(pid, filterLiveTextRooms(updated.state().rooms));
                rebuildList();
            }
        }
    }

    private static List<CachedRoom> filterCachedTextRooms(@NonNull List<CachedRoom> all) {
        List<CachedRoom> textRooms = new ArrayList<>();
        for (CachedRoom r : all) {
            if (r.type() == V1SharedRoomType.TEXT) {
                textRooms.add(r);
            }
        }
        return textRooms;
    }

    private static List<CachedRoom> filterLiveTextRooms(@NonNull List<V1SharedRoom> all) {
        List<CachedRoom> textRooms = new ArrayList<>();
        for (V1SharedRoom r : all) {
            if (r.type() == V1SharedRoomType.TEXT) {
                textRooms.add(new CachedRoom(
                        r.id(),
                        r.name(),
                        r.type(),
                        r.position(),
                        r.ownerOrNull(),
                        r.members()
                ));
            }
        }
        return textRooms;
    }

    private void rebuildList() {
        List<ShareTargetRow> rows = new ArrayList<>();
        for (Profile p : profileStore.listAll()) {
            List<CachedRoom> rooms = roomsByProfileId.get(p.profileId);
            if (p.authState != Profile.AuthState.AUTHENTICATED && rooms == null) {
                continue;
            }
            String namePostfix = getString(R.string.share_title_postfix, p.userName);
            String title = (p.serverName != null ? p.serverName : p.authority) + namePostfix;
            boolean isLoading = rooms == null;

            rows.add(new ShareTargetRow.ProfileHeader(p, title, isLoading));
            if (rooms != null) {
                if (rooms.isEmpty()) {
                    rows.add(new ShareTargetRow.InfoNote(getString(R.string.no_text_rooms_available)));
                } else {
                    for (CachedRoom r : rooms) {
                        rows.add(new ShareTargetRow.RoomTarget(p, r));
                    }
                }
            }
        }
        adapter.submit(rows);
    }

    private void launchMainWithShare(@NonNull Profile p, @NonNull CachedRoom room) {
        Intent mainIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(MainActivity.EXTRA_PROFILE_ID, p.profileId.value())
                .putExtra(MainActivity.EXTRA_ROOM_ID, room.id().value())
                .putExtra(MainActivity.EXTRA_IMAGE_URI, sharedImageUri);
        mainIntent.setClipData(ClipData.newRawUri("", sharedImageUri));
        startActivity(mainIntent);
        finish();
    }

    @Override
    protected void onThemeUpdated() {
        if (binding != null) {
            binding.rvShareTargets.setAdapter(null);
        }
        Glide.get(this).clearMemory();
    }
}