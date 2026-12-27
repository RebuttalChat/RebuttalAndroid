package uk.co.rebuttalchat.rebuttal.connect;


import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextMenuCollection;
import uk.co.rebuttalchat.java.protocol.V1SharedDeviceMetadata;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedServerConfig;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;

/**
 * In memory state of a profile + connection
 */
public final class SessionState {
    /* Holds our user after login */
    public UserId myUserId;
    /* Holds our device ID */
    public ConnId myConnId;
    /* After login, our temporary Peer ID*/
    public PeerId myPeerId;
    /* Cached list of rooms on server */
    public List<V1SharedRoom> rooms = Collections.emptyList();
    /* Cached list of users on server */
    public List<V1SharedUser> users = Collections.emptyList();
    /* Our cached permissions */
    public Set<String> permissions = Collections.emptySet();
    /* Cache of group names to permission list */
    public Map<String, List<String>> groups = Collections.emptyMap();
    /* Cache of server provided context menus */
    public V1SharedContextMenuCollection contextMenus;
    /* Cached list of our devices */
    public List<V1SharedDeviceMetadata> devices = Collections.emptyList();
    public volatile List<V1SharedUpload> myUploads = List.of();
    public volatile boolean uploadsLoaded = false;
    /* Cached last known 2FA state */
    public boolean twoFactorEnabled = false;
    /* Cached entire server config, if permitted */
    public V1SharedServerConfig serverConfig;
    public RoomId viewingRoomId;
    /* Per-room map of UserId -> highest seen message idx (populated by V1StcUpdateSeen) */
    public final Map<RoomId, Map<UserId, Long>> seenByRoomAndUser = new ConcurrentHashMap<>();
    /* Admin-only overview of all private rooms on server (populated by V1StcPrivateRoomOverview) */
    public List<V1SharedRoom> privateRoomOverview = Collections.emptyList();

    public void updateUserSeen(@NonNull RoomId roomId, @NonNull UserId userId, long idx) {
        Map<UserId, Long> perUser = seenByRoomAndUser.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());
        perUser.merge(userId, idx, Math::max);
    }

    public long getUserSeenIdx(@NonNull RoomId roomId, @NonNull UserId userId) {
        Map<UserId, Long> perUser = seenByRoomAndUser.get(roomId);
        Long idx = perUser != null ? perUser.get(userId) : null;
        return idx != null ? idx : -1;
    }

    public void setPrivateRoomOverview(@NonNull List<V1SharedRoom> inRooms) {
        List<V1SharedRoom> sorted = new ArrayList<>(inRooms);
        sorted.sort(Comparator.comparingInt(V1SharedRoom::position));
        this.privateRoomOverview = Collections.unmodifiableList(sorted);
    }

    public boolean isPublicSeenEnabled() {
        if (myUserId == null) {
            return true;
        }
        V1SharedUser me = findUser(myUserId);
        return me == null || me.publicSeen();
    }

    public void setRooms(@NonNull List<V1SharedRoom> inRooms) {
        List<V1SharedRoom> sorted = new ArrayList<>(inRooms);
        sorted.sort(Comparator.comparingInt(V1SharedRoom::position));
        this.rooms = Collections.unmodifiableList(sorted);
    }

    public void setUsers(@NonNull List<V1SharedUser> inUsers) {
        List<V1SharedUser> visible = new ArrayList<>();
        for (V1SharedUser u : inUsers) {
            if (!u.hidden()) {
                visible.add(u);
            }
        }
        visible.sort((a, b) -> {
            if (a.status() != b.status()) {
                return a.status() ? -1 : 1;
            }
            return a.name().compareToIgnoreCase(b.name());
        });
        this.users = Collections.unmodifiableList(visible);
    }

    public void setPermissions(@NonNull List<String> perms) {
        this.permissions = Set.copyOf(perms);
    }

    public boolean hasPerm(@NonNull String perm) {
        return permissions.contains(perm);
    }

    public V1SharedRoom findRoom(@NonNull RoomId roomId) {
        for (V1SharedRoom r : rooms) {
            if (r.id().equals(roomId)) {
                return r;
            }
        }
        return null;
    }

    public V1SharedUser findUser(@NonNull UserId userId) {
        for (V1SharedUser u : users) {
            if (u.id().equals(userId)) {
                return u;
            }
        }
        return null;
    }

    public String findUserName(@NonNull UserId userId) {
        V1SharedUser u = findUser(userId);
        return u != null ? u.name() : "Someone";
    }

    public V1SharedUser findUserByPeer(@NonNull PeerId peerId) {
        for (V1SharedUser u : users) {
            if (u.peers() != null && u.peers().contains(peerId)) {
                return u;
            }
        }
        return null;
    }

    public String findUserNameByPeer(@NonNull PeerId peerId) {
        V1SharedUser u = findUserByPeer(peerId);
        return u != null ? u.name() : "Someone";
    }

    @NonNull
    public String resolveRoomName(@NonNull V1SharedRoom room) {
        if (room.name() != null && !room.name().trim().isEmpty()) {
            return room.name();
        }
        List<UserId> members = room.members();
        if (members != null && !members.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (UserId memberId : members) {
                if (memberId == null || (myUserId != null && memberId.equals(myUserId))) {
                    continue;
                }
                String resolved = findUserName(memberId);
                if (resolved != null && !resolved.isEmpty()) {
                    names.add(resolved);
                }
            }
            if (!names.isEmpty()) {
                return String.join(", ", names);
            }
        }
        return "Direct Message";
    }
}
