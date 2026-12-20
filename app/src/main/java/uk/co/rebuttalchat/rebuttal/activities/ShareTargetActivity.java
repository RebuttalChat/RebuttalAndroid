package uk.co.rebuttalchat.rebuttal.activities;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public final class ShareTargetActivity extends AppCompatActivity implements SessionEventListener {

    private ActivityShareTargetBinding binding;

    static final class HeaderVH extends RecyclerView.ViewHolder {
        final View divider;
        final TextView title;
        final TextView status;
        final ImageView icon;

        HeaderVH(View v) {
            super(v);
            divider = v.findViewById(R.id.divider_profile_top);
            title = v.findViewById(R.id.tv_share_server_title);
            status = v.findViewById(R.id.tv_share_server_status);
            icon = v.findViewById(R.id.iv_share_server_icon);
        }
    }

    private ProfileStore profileStore;
    private ProfileCache roomCache;
    private SessionRepository repo;
    private Uri sharedImageUri;
    private ShareTargetAdapter adapter;

    private final Map<ProfileId, List<CachedRoom>> roomsByProfileId = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        boolean isLight = ThemeManager.isLightTheme(this);
        SystemBarStyle barStyle = isLight
                ? SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                : SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);
        super.onCreate(savedInstanceState);

        binding = ActivityShareTargetBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        repo = SessionRepository.getInstance(this);
        profileStore = repo.getProfileStore();
        roomCache = repo.getRoomCache();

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

        adapter = new ShareTargetAdapter();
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
    public void onSessionEvent(SessionEvent event) {
        if (event instanceof SessionEvent.StateUpdated updated) {
            ProfileId pid = updated.profileId();
            if (!updated.state().rooms.isEmpty()) {
                roomsByProfileId.put(pid, filterLiveTextRooms(updated.state().rooms));
                rebuildList();
            }
        }
    }


    private static List<CachedRoom> filterCachedTextRooms(List<CachedRoom> all) {
        List<CachedRoom> textRooms = new ArrayList<>();
        for (CachedRoom r : all) {
            if (r.type() == V1SharedRoomType.TEXT) {
                textRooms.add(r);
            }
        }
        return textRooms;
    }

    private static List<CachedRoom> filterLiveTextRooms(List<V1SharedRoom> all) {
        List<CachedRoom> textRooms = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            V1SharedRoom r = all.get(i);
            if (r.type() == V1SharedRoomType.TEXT) {
                int pos = r.position() != null ? r.position() : i;
                textRooms.add(new CachedRoom(r.id(), r.name(), r.type(), pos));
            }
        }
        return textRooms;
    }

    private void rebuildList() {
        List<Row> rows = new ArrayList<>();
        for (Profile p : profileStore.listAll()) {
            List<CachedRoom> rooms = roomsByProfileId.get(p.profileId);
            if (p.authState != Profile.AuthState.AUTHENTICATED && rooms == null) {
                continue;
            }
            String namePostfix = getString(R.string.share_title_postfix, p.userName);
            String title = (p.serverName != null ? p.serverName : p.authority) + namePostfix;
            boolean isLoading = rooms == null;

            rows.add(new Row.ProfileHeader(p, title, isLoading));
            if (rooms != null) {
                if (rooms.isEmpty()) {
                    rows.add(new Row.InfoNote(getString(R.string.no_text_rooms_available)));
                } else {
                    for (CachedRoom r : rooms) {
                        rows.add(new Row.RoomTarget(p, r));
                    }
                }
            }
        }
        adapter.submit(rows);
    }

    private void launchMainWithShare(Profile p, CachedRoom room) {
        Intent mainIntent = new Intent(this, MainActivity.class);
        mainIntent.setClipData(ClipData.newRawUri("", sharedImageUri));
        mainIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        mainIntent.putExtra(MainActivity.EXTRA_PROFILE_ID, p.profileId.value());
        mainIntent.putExtra(MainActivity.EXTRA_ROOM_ID, room.id().value());
        mainIntent.putExtra(MainActivity.EXTRA_IMAGE_URI, sharedImageUri);
        startActivity(mainIntent);
        finish();
    }

    private sealed interface Row permits Row.ProfileHeader, Row.RoomTarget, Row.InfoNote {
        record ProfileHeader(Profile profile, String label, boolean loading) implements Row {}
        record RoomTarget(Profile profile, CachedRoom room) implements Row {}
        record InfoNote(String text) implements Row {}
    }

    private final class ShareTargetAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 1;
        private static final int TYPE_ROOM = 2;
        private static final int TYPE_NOTE = 3;

        private List<Row> items = List.of();

        void submit(List<Row> rows) {
            this.items = rows;
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            Row r = items.get(position);
            if (r instanceof Row.ProfileHeader) {
                return TYPE_HEADER;
            }
            if (r instanceof Row.RoomTarget) {
                return TYPE_ROOM;
            }
            return TYPE_NOTE;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                View v = inf.inflate(R.layout.item_share_profile_header, parent, false);
                return new HeaderVH(v);
            } else if (viewType == TYPE_ROOM) {
                View v = inf.inflate(R.layout.item_room, parent, false);
                RoomVH vh = new RoomVH(v);
                vh.itemView.setOnClickListener(clicked -> {
                    int pos = vh.getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && items.get(pos) instanceof Row.RoomTarget rt) {
                        launchMainWithShare(rt.profile(), rt.room());
                    }
                });
                return vh;
            } else {
                View v = inf.inflate(android.R.layout.simple_list_item_1, parent, false);
                return new SimpleVH(v);
            }
        }


        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Row row = items.get(position);
            if (row instanceof Row.ProfileHeader h && holder instanceof HeaderVH hvh) {
                hvh.divider.setVisibility(position == 0 ? View.GONE : View.VISIBLE);
                hvh.title.setText(h.label());
                hvh.status.setText(R.string.connecting);
                hvh.status.setVisibility(h.loading() ? View.VISIBLE : View.GONE);

                Glide.with(hvh.icon)
                        .load(roomCache.getServerIconUrl(h.profile()))
                        .placeholder(R.drawable.ic_launcher_foreground)
                        .fallback(R.drawable.ic_launcher_foreground)
                        .error(R.drawable.ic_launcher_foreground)
                        .circleCrop()
                        .into(hvh.icon);
            } else if (row instanceof Row.RoomTarget rt && holder instanceof RoomVH rvh) {
                rvh.name.setText(rt.room().name());
            } else if (row instanceof Row.InfoNote note && holder instanceof SimpleVH svh) {
                svh.text.setText(note.text());
            }
        }


        @Override
        public int getItemCount() { return items.size(); }
        static final class SimpleVH extends RecyclerView.ViewHolder {
            final TextView text;
            SimpleVH(View v) {
                super(v);
                text = v.findViewById(android.R.id.text1);
                text.setAlpha(0.65f);
            }
        }
        static final class RoomVH extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name;
            RoomVH(View v) {
                super(v);
                icon = v.findViewById(R.id.iv_room_icon);
                name = v.findViewById(R.id.tv_room_name);
                icon.setImageResource(R.drawable.ic_room_text);
            }
        }

    }
}