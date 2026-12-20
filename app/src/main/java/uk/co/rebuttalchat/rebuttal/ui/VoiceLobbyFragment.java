package uk.co.rebuttalchat.rebuttal.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.webrtc.EglBase;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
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
import uk.co.rebuttalchat.rebuttal.databinding.FragmentVoiceLobbyBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemUserBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.voice.PeerMediaState;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;
import uk.co.rebuttalchat.rebuttal.voice.VoiceStateListener;

public final class VoiceLobbyFragment extends Fragment
        implements SessionEventListener, VoiceStateListener {
    private static final String ARG_PROFILE_ID = "profile_id";
    private static final String ARG_ROOM_ID = "room_id";
    private FragmentVoiceLobbyBinding binding;
    private SessionRepository repo;
    private VoiceSessionManager voiceManager;
    private ProfileId profileId;
    private RoomId roomId;
    private LobbyPeerAdapter lobbyAdapter;
    private final Map<String, ParticipantTile> activeVoiceTileHolders = new LinkedHashMap<>();

    public static VoiceLobbyFragment newInstance(ProfileId profileId, RoomId roomId) {
        VoiceLobbyFragment f = new VoiceLobbyFragment();
        Bundle args = new Bundle();
        if (profileId != null) {
            args.putString(ARG_PROFILE_ID, profileId.toString());
        }
        args.putString(ARG_ROOM_ID, roomId.toString());
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = SessionRepository.getInstance(requireContext());
        voiceManager = VoiceSessionManager.getInstance(requireContext());
        Bundle args = requireArguments();
        roomId = RoomId.of(UUID.fromString(args.getString(ARG_ROOM_ID)));
        profileId = ProfileId.parse(args.getString(ARG_PROFILE_ID));
    }

    @Override
    public View onCreateView(@androidx.annotation.NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentVoiceLobbyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@androidx.annotation.NonNull View view, @Nullable Bundle savedInstanceState) {
        lobbyAdapter = new LobbyPeerAdapter();
        binding.rvVoicePeers.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvVoicePeers.setAdapter(lobbyAdapter);

        binding.btnJoinVoice.setOnClickListener(v -> {
            repo.dispatch(new SessionAction.JoinRoom(profileId, roomId));
        });

        binding.btnToggleMic.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(requireContext(), "Microphone permission disabled in Client Settings", Toast.LENGTH_SHORT).show();
                return;
            }
            voiceManager.toggleMic();
        });

        binding.btnToggleCam.setOnClickListener(v -> {
            if (!voiceManager.isLocalWebcamEnabled()
                    && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(requireContext(), "Camera permission disabled in Client Settings", Toast.LENGTH_SHORT).show();
                return;
            }
            voiceManager.toggleWebcam();
        });

        binding.btnSwitchCam.setOnClickListener(v -> voiceManager.switchCamera());

        binding.btnLeaveVoice.setOnClickListener(v -> {
            repo.dispatch(new SessionAction.LeaveRoom(profileId));
        });

        renderState();
    }

    @Override
    public void onStart() {
        super.onStart();
        repo.addListener(this);
        voiceManager.addListener(this);
        repo.setViewingRoom(profileId, roomId);
        renderState();
    }

    @Override
    public void onStop() {
        clearActiveTiles();
        repo.setViewingRoom(profileId, null);
        voiceManager.removeListener(this);
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    public void onSessionEvent(SessionEvent event) {
        if (binding == null || profileId == null) {
            return;
        }
        if (event instanceof SessionEvent.PhaseChanged pc && pc.profileId().equals(profileId)) {
            renderState();
        } else if (event instanceof SessionEvent.StateUpdated su && su.profileId().equals(profileId)) {
            renderState();
        }
    }


    @Override
    public void onVoiceSessionChanged() {
        if (binding != null) {
            renderState();
        }
    }

    private void clearActiveTiles() {
        for (ParticipantTile th : activeVoiceTileHolders.values()) {
            th.release();
        }
        activeVoiceTileHolders.clear();
        if (binding != null) {
            binding.layoutVoiceTiles.removeAllViews();
            binding.layoutVoiceTiles.setVisibility(View.GONE);
            binding.rvVoicePeers.setVisibility(View.VISIBLE);
        }
    }

    private void renderTiles(List<ParticipantTile.Item> tiles) {
        binding.rvVoicePeers.setVisibility(View.GONE);
        binding.layoutVoiceTiles.setVisibility(View.VISIBLE);

        int count = tiles.size();
        int rowHeightDp = count <= 2 ? 210 : (count <= 4 ? 168 : 136);
        int rowHeightPx = Math.round(rowHeightDp * getResources().getDisplayMetrics().density);

        Set<String> keepKeys = new HashSet<>(tiles.size());
        for (ParticipantTile.Item item : tiles) {
            keepKeys.add(item.key());
        }
        Iterator<Map.Entry<String, ParticipantTile>> it = activeVoiceTileHolders.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ParticipantTile> entry = it.next();
            if (!keepKeys.contains(entry.getKey())) {
                entry.getValue().release();
                binding.layoutVoiceTiles.removeView(entry.getValue().binding.getRoot());
                it.remove();
            }
        }
        EglBase.Context eglCtx = voiceManager.getSharedEglContext();
        for (ParticipantTile.Item item : tiles) {
            ParticipantTile holder = activeVoiceTileHolders.get(item.key());
            if (holder == null) {
                holder = new ParticipantTile(
                        getLayoutInflater(),
                        binding.layoutVoiceTiles,
                        eglCtx,
                        item.isLivestreamTile() ? (16f / 9f) : 1f
                );
                activeVoiceTileHolders.put(item.key(), holder);
                binding.layoutVoiceTiles.addView(holder.getRoot());
            }
            holder.bind(item, rowHeightPx, voiceManager);
        }
    }

    private void renderState() {
        if (binding == null || profileId == null) {
            return;
        }

        boolean isConnected = repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1;
        boolean joinedThisRoom = voiceManager.isInVoiceRoom(profileId, roomId);

        if (!isConnected) {
            clearActiveTiles();
            lobbyAdapter.submitList(List.of());
            binding.tvVoiceEmpty.setVisibility(View.VISIBLE);
            binding.btnJoinVoice.setVisibility(View.VISIBLE);
            binding.btnJoinVoice.setEnabled(false);
            binding.btnJoinVoice.setAlpha(0.55f);
            binding.layoutInCallControls.setVisibility(View.GONE);
            return;
        }

        Profile profile = repo.findProfile(profileId);
        SessionState state = repo.getSessionState(profileId);
        V1SharedRoom room = state.findRoom(roomId);

        if (joinedThisRoom) {
            binding.btnJoinVoice.setVisibility(View.GONE);
            binding.layoutInCallControls.setVisibility(View.VISIBLE);
            boolean micOn = voiceManager.isLocalMicEnabled() && !voiceManager.isLocalServerMuted();
            binding.btnToggleMic.setContentDescription(voiceManager.isLocalServerMuted()
                    ? getString(R.string.server_muted)
                    : (micOn ? getString(R.string.mute) : getString(R.string.unmute)));
            binding.btnToggleMic.setIconResource(micOn ? R.drawable.ic_mic_on : R.drawable.ic_mic_off);
            binding.btnToggleMic.setEnabled(!voiceManager.isLocalServerMuted());

            boolean camOn = voiceManager.isLocalWebcamEnabled();
            binding.btnToggleCam.setContentDescription(camOn ? getString(R.string.cam_on) : getString(R.string.cam_off));
            binding.btnToggleCam.setIconResource(camOn ? R.drawable.ic_cam_on : R.drawable.ic_cam_off);
            binding.btnSwitchCam.setVisibility(camOn ? View.VISIBLE : View.GONE);

            List<ParticipantTile.Item> tiles = new ArrayList<>();

            V1SharedUser meUser = state.myUserId != null ? state.findUser(state.myUserId) : null;
            String myName = (meUser != null ? meUser.name() : getString(R.string.you));
            String myAvatar = meUser != null ? ProfileCache.resolveServerUrl(profile, meUser.avatar()) : null;
            boolean myTalking = voiceManager.isLocalMicEnabled() && !voiceManager.isLocalServerMuted();
            String myBadge = voiceManager.isLocalServerMuted() ? getString(R.string.server_muted)
                    : (voiceManager.isLocalMicEnabled() ? getString(R.string.mic_on) : getString(R.string.muted));
            VideoTrack myVideo = voiceManager.isLocalWebcamEnabled() ? voiceManager.getLocalVideoTrack() : null;
            boolean flipMirror = new ClientPreferences(requireContext()).isFlipCamera();
            boolean shouldMirrorSelf = voiceManager.isUsingFrontCamera() ^ flipMirror;
            tiles.add(new ParticipantTile.Item(
                    "self",
                    null,
                    myName,
                    myAvatar,
                    myBadge,
                    myTalking,
                    shouldMirrorSelf,
                    myVideo,
                    false,
                    false
            ));


            PeerId localPeerId = voiceManager.getLocalPeerId();
            List<PeerId> peers = (room != null && room.peers() != null) ? room.peers() : List.of();
            for (PeerId peerId : peers) {
                if (peerId == null || peerId.equals(localPeerId)) {
                    continue;
                }
                V1SharedUser user = state.findUserByPeer(peerId);
                String name = user != null ? user.name() : "Peer";
                String avatar = user != null ? ProfileCache.resolveServerUrl(profile, user.avatar()) : null;
                boolean serverMuted = user != null && Boolean.TRUE.equals(user.suppress());

                PeerMediaState pms = voiceManager.getPeerMediaState(peerId);
                boolean talking = pms != null && pms.talking && !serverMuted;
                boolean micEnabled = pms != null && pms.audio && !serverMuted;
                boolean webcam = pms != null && pms.webcam;
                String badge = serverMuted ? "Server Muted" : (talking ? "Speaking" : (micEnabled ? "" : "Muted"));
                VideoTrack mainTrack = (webcam && pms != null) ? pms.mainVideoTrack : null;

                tiles.add(new ParticipantTile.Item(
                        "peer_" + peerId,
                        peerId,
                        name,
                        avatar,
                        badge,
                        talking,
                        false,
                        mainTrack,
                        false,
                        false
                ));

                if (pms != null && pms.livestream != null) {
                    String streamTitle = name + "'s Stream";
                    VideoTrack slidesTrack = pms.watchingLivestream ? pms.slidesVideoTrack : null;
                    tiles.add(new ParticipantTile.Item(
                            "stream_" + peerId,
                            peerId,
                            streamTitle,
                            avatar,
                            pms.watchingLivestream ? "LIVE" : "Stream",
                            false,
                            false,
                            slidesTrack,
                            true,
                            pms.watchingLivestream
                    ));
                }
            }

            renderTiles(tiles);
            binding.tvVoiceEmpty.setVisibility(View.GONE);
            return;
        }

        /* Not joined this room, show a lobby for it */
        clearActiveTiles();
        binding.layoutInCallControls.setVisibility(View.GONE);
        binding.btnJoinVoice.setVisibility(View.VISIBLE);
        binding.btnJoinVoice.setEnabled(true);
        binding.btnJoinVoice.setAlpha(1.0f);

        if (room == null) {
            lobbyAdapter.submitList(List.of());
            binding.tvVoiceEmpty.setVisibility(View.VISIBLE);
            return;
        }

        List<PeerId> peers = room.peers() != null ? room.peers() : List.of();
        Map<String, LobbyEntryBuilder> grouped = new LinkedHashMap<>();
        for (PeerId peerId : peers) {
            V1SharedUser user = state.findUserByPeer(peerId);
            String key = user != null ? user.id().toString() : peerId.toString();
            String baseName = user != null ? user.name() : "Unknown User";
            String rawAvatar = user != null ? user.avatar() : null;
            String resolvedAvatar = ProfileCache.resolveServerUrl(profile, rawAvatar);

            PeerMediaState pms = voiceManager.getPeerMediaState(peerId);
            boolean talking = pms != null && pms.talking;
            boolean webcam = pms != null && pms.webcam;
            boolean livestreaming = pms != null && pms.livestream != null;

            LobbyEntryBuilder entry = grouped.computeIfAbsent(key, k -> new LobbyEntryBuilder(baseName, resolvedAvatar));
            entry.count++;
            if (talking) {
                entry.anyTalking = true;
            }
            if (webcam) {
                entry.anyWebcam = true;
            }
            if (livestreaming) {
                entry.anyLivestream = true;
            }
        }

        List<LobbyEntry> displayList = new ArrayList<>(grouped.size());
        for (LobbyEntryBuilder b : grouped.values()) {
            String label = b.count > 1 ? (b.baseName + " (" + b.count + ")") : b.baseName;
            String status = b.anyTalking ? "Speaking"
                    : (b.anyLivestream ? "Live streaming"
                    : (b.anyWebcam ? "Camera on" : getString(R.string.in_voice)));
            displayList.add(new LobbyEntry(label, b.avatar, status));
        }

        lobbyAdapter.submitList(displayList);
        binding.tvVoiceEmpty.setVisibility(displayList.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private static final class LobbyEntryBuilder {
        final String baseName;
        final String avatar;
        int count = 0;
        boolean anyTalking = false;
        boolean anyWebcam = false;
        boolean anyLivestream = false;

        LobbyEntryBuilder(String baseName, String avatar) {
            this.baseName = baseName;
            this.avatar = avatar;
        }
    }

    private record LobbyEntry(String displayName, String avatarUrl, String statusText) {
    }

    private static final class LobbyPeerAdapter extends RecyclerView.Adapter<LobbyPeerAdapter.VH> {
        private List<LobbyEntry> items = List.of();

        void submitList(List<LobbyEntry> list) {
            this.items = list;
            notifyDataSetChanged();
        }

        @androidx.annotation.NonNull
        @Override
        public VH onCreateViewHolder(@androidx.annotation.NonNull ViewGroup parent, int viewType) {
            return new VH(ItemUserBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            LobbyEntry entry = items.get(position);
            holder.b.tvUserName.setText(entry.displayName());
            if (entry.avatarUrl() != null && !entry.avatarUrl().isEmpty()) {
                Glide.with(holder.b.ivUserAvatar)
                        .load(entry.avatarUrl())
                        .circleCrop()
                        .placeholder(R.drawable.ic_launcher_foreground)
                        .into(holder.b.ivUserAvatar);
            } else {
                holder.b.ivUserAvatar.setImageResource(R.drawable.ic_launcher_foreground);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final ItemUserBinding b;

            VH(ItemUserBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }
}