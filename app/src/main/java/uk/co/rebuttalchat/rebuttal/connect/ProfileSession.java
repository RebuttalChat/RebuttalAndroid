package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.rebuttal.UnreadEntry;

/**
 * Combination of profile, session state and connection phase
 */
public final class ProfileSession {
    public final Profile profile;
    public SessionState state = new SessionState();
    public ConnectionPhase phase = ConnectionPhase.DISCONNECTED;
    public String statusDetail = "";
    public final Map<RoomId, List<UnreadEntry>> unreadByRoom = new ConcurrentHashMap<>();
    public final Map<RoomId, Integer> catchupWatermarkByRoom = new ConcurrentHashMap<>();
    public final Map<RoomId, List<V1SharedMessageReal>> catchupBufferByRoom = new ConcurrentHashMap<>();
    public boolean initialRoomsSynced = false;

    ProfileSession(@NonNull Profile profile) {
        this.profile = profile;
    }
}
