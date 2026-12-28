package uk.co.rebuttalchat.rebuttal.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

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
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.ui.voice.LobbyEntry;
import uk.co.rebuttalchat.rebuttal.ui.voice.LobbyEntryBuilder;
import uk.co.rebuttalchat.rebuttal.ui.voice.LobbyPeerAdapter;
import uk.co.rebuttalchat.rebuttal.ui.voice.ParticipantTile;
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
    @Nullable
    private String focusedTileKey = null;
    private final OnBackPressedCallback exitFocusBackCallback =
            new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    if (focusedTileKey != null) {
                        focusedTileKey = null;
                        setEnabled(false);
                        renderState();
                    }
                }
            };

    public static VoiceLobbyFragment newInstance(@Nullable ProfileId profileId, @NonNull RoomId roomId) {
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
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentVoiceLobbyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), exitFocusBackCallback);
        lobbyAdapter = new LobbyPeerAdapter();
        binding.rvVoicePeers.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvVoicePeers.setAdapter(lobbyAdapter);

        binding.btnJoinVoice.setOnClickListener(v ->
                repo.dispatch(new SessionAction.JoinRoom(profileId, roomId)));

        binding.btnToggleMic.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(requireContext(), R.string.voice_mic_perm_disabled, Toast.LENGTH_SHORT).show();
                return;
            }
            voiceManager.toggleMic();
        });

        binding.btnToggleCam.setOnClickListener(v -> {
            if (!voiceManager.isLocalWebcamEnabled()
                    && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(requireContext(), R.string.voice_cam_perm_disabled, Toast.LENGTH_SHORT).show();
                return;
            }
            voiceManager.toggleWebcam();
        });

        binding.btnSwitchCam.setOnClickListener(v -> voiceManager.switchCamera());

        binding.btnLeaveVoice.setOnClickListener(v ->
                repo.dispatch(new SessionAction.LeaveRoom(profileId)));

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
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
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
        focusedTileKey = null;
        exitFocusBackCallback.setEnabled(false);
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

    private void renderTiles(@NonNull List<ParticipantTile.Item> tiles) {
        binding.rvVoicePeers.setVisibility(View.GONE);
        binding.layoutVoiceTiles.setVisibility(View.VISIBLE);

        if (focusedTileKey != null) {
            boolean stillPresent = false;
            for (ParticipantTile.Item item : tiles) {
                if (focusedTileKey.equals(item.key())) {
                    stillPresent = true;
                    break;
                }
            }
            if (!stillPresent) {
                focusedTileKey = null;
            }
        }

        exitFocusBackCallback.setEnabled(focusedTileKey != null);
        List<ParticipantTile.Item> visibleTiles;
        if (focusedTileKey != null) {
            visibleTiles = new ArrayList<>(1);
            for (ParticipantTile.Item item : tiles) {
                if (focusedTileKey.equals(item.key())) {
                    visibleTiles.add(item);
                    break;
                }
            }
        } else {
            visibleTiles = tiles;
        }

        Set<String> keepKeys = new HashSet<>(visibleTiles.size());
        for (ParticipantTile.Item item : visibleTiles) {
            keepKeys.add(item.key());
        }
        Iterator<Map.Entry<String, ParticipantTile>> it = activeVoiceTileHolders.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ParticipantTile> entry = it.next();
            if (!keepKeys.contains(entry.getKey())) {
                entry.getValue().release();
                binding.layoutVoiceTiles.removeView(entry.getValue().getRoot());
                it.remove();
            }
        }

        EglBase.Context eglCtx = voiceManager.getSharedEglContext();
        for (ParticipantTile.Item item : visibleTiles) {
            final String tileKey = item.key();
            ParticipantTile holder = activeVoiceTileHolders.get(tileKey);
            if (holder == null) {
                holder = new ParticipantTile(
                        getLayoutInflater(),
                        binding.layoutVoiceTiles,
                        eglCtx,
                        item.isLivestreamTile() ? (16f / 9f) : 1f
                );
                activeVoiceTileHolders.put(tileKey, holder);
                binding.layoutVoiceTiles.addView(holder.getRoot());
            }
            holder.getRoot().setOnClickListener(v -> {
                focusedTileKey = tileKey.equals(focusedTileKey) ? null : tileKey;
                renderState();
            });
            holder.bind(item, voiceManager);
        }
        binding.layoutVoiceTiles.requestLayout();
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
            renderActiveCall(profile, state, room);
        } else {
            renderLobby(profile, state, room);
        }
    }

    private void renderActiveCall(@Nullable Profile profile, @NonNull SessionState state, @Nullable V1SharedRoom room) {
        binding.btnJoinVoice.setVisibility(View.GONE);
        binding.layoutInCallControls.setVisibility(View.VISIBLE);

        boolean serverMutedSelf = voiceManager.isLocalServerMuted();
        boolean micOn = voiceManager.isLocalMicEnabled() && !serverMutedSelf;
        binding.btnToggleMic.setContentDescription(serverMutedSelf
                ? getString(R.string.server_muted)
                : (micOn ? getString(R.string.mute) : getString(R.string.unmute)));
        binding.btnToggleMic.setIconResource(micOn ? R.drawable.ic_mic_on : R.drawable.ic_mic_off);
        binding.btnToggleMic.setEnabled(!serverMutedSelf);
        boolean camOn = voiceManager.isLocalWebcamEnabled();
        binding.btnToggleCam.setContentDescription(camOn ? getString(R.string.cam_on) : getString(R.string.cam_off));
        binding.btnToggleCam.setIconResource(camOn ? R.drawable.ic_cam_on : R.drawable.ic_cam_off);
        binding.btnSwitchCam.setVisibility(camOn ? View.VISIBLE : View.GONE);
        List<ParticipantTile.Item> tiles = new ArrayList<>();
        V1SharedUser meUser = state.myUserId != null ? state.findUser(state.myUserId) : null;
        String myName = meUser != null ? meUser.name() : getString(R.string.you);
        String myAvatar = (meUser != null && profile != null)
                ? ProfileCache.resolveServerUrl(profile, meUser.avatarOrNull())
                : null;
        String myBadge = serverMutedSelf ? getString(R.string.server_muted)
                : (voiceManager.isLocalMicEnabled() ? getString(R.string.mic_on) : getString(R.string.muted));
        VideoTrack myVideo = camOn ? voiceManager.getLocalVideoTrack() : null;
        boolean flipMirror = new ClientPreferences(requireContext()).isFlipCamera();
        boolean shouldMirrorSelf = voiceManager.isUsingFrontCamera() ^ flipMirror;
        tiles.add(new ParticipantTile.Item(
                "self",
                null,
                myName,
                myAvatar,
                myBadge,
                micOn,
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
            String name = user != null ? user.name() : getString(R.string.peer);
            String avatar = (user != null && profile != null) ? ProfileCache.resolveServerUrl(profile, user.avatarOrNull()) : null;
            boolean serverMuted = user != null && user.suppress();
            PeerMediaState pms = voiceManager.getPeerMediaState(peerId);
            boolean talking = pms != null && pms.talking && !serverMuted;
            boolean micEnabled = pms != null && pms.audio && !serverMuted;
            boolean webcam = pms != null && pms.webcam;
            String badge = serverMuted
                    ? getString(R.string.server_muted)
                    : (talking ? getString(R.string.voice_status_speaking) : (micEnabled ? "" : getString(R.string.muted)));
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
                String streamTitle = getString(R.string.voice_user_stream_title, name);
                VideoTrack slidesTrack = pms.watchingLivestream ? pms.slidesVideoTrack : null;
                tiles.add(new ParticipantTile.Item(
                        "stream_" + peerId,
                        peerId,
                        streamTitle,
                        avatar,
                        pms.watchingLivestream
                                ? getString(R.string.voice_status_live)
                                : getString(R.string.voice_status_stream),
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
    }
    private void renderLobby(@Nullable Profile profile, @NonNull SessionState state, @Nullable V1SharedRoom room) {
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
        List<PeerId> peers = room.peers();
        Map<String, LobbyEntryBuilder> grouped = new LinkedHashMap<>();
        for (PeerId peerId : peers) {
            V1SharedUser user = state.findUserByPeer(peerId);
            String key = user != null ? user.id().toString() : peerId.toString();
            String baseName = user != null ? user.name() : getString(R.string.unknown_user);
            String resolvedAvatar = (user != null && profile != null)
                    ? ProfileCache.resolveServerUrl(profile, user.avatarOrNull())
                    : null;
            PeerMediaState pms = voiceManager.getPeerMediaState(peerId);
            boolean talking = pms != null && pms.talking;
            boolean webcam = pms != null && pms.webcam;
            boolean livestreaming = pms != null && pms.livestream != null;
            grouped.computeIfAbsent(key, k -> new LobbyEntryBuilder(baseName, resolvedAvatar))
                    .recordPeer(talking, webcam, livestreaming);
        }
        String speakingLabel = getString(R.string.voice_status_speaking);
        String liveLabel = getString(R.string.voice_status_live_streaming);
        String cameraLabel = getString(R.string.voice_status_camera_on);
        String inVoiceLabel = getString(R.string.in_voice);
        List<LobbyEntry> displayList = new ArrayList<>(grouped.size());
        for (LobbyEntryBuilder b : grouped.values()) {
            displayList.add(b.build(speakingLabel, liveLabel, cameraLabel, inVoiceLabel));
        }
        lobbyAdapter.submitList(displayList);
        binding.tvVoiceEmpty.setVisibility(displayList.isEmpty() ? View.VISIBLE : View.GONE);
    }
}