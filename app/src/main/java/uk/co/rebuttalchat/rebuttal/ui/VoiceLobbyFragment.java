package uk.co.rebuttalchat.rebuttal.ui;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import org.jspecify.annotations.NonNull;

import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;

public final class VoiceLobbyFragment extends Fragment
        implements SessionEventListener {
    private static final String ARG_PROFILE_ID = "profile_id";
    private static final String ARG_ROOM_ID = "room_id";

    private ProfileId profileId;
    private RoomId roomId;
    private SessionRepository repo;
    private VoiceSessionManager voiceManager;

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
    public void onSessionEvent(SessionEvent event) {

    }
}
