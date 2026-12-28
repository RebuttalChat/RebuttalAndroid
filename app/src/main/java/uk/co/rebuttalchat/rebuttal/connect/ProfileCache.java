package uk.co.rebuttalchat.rebuttal.connect;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextMenuCollection;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedReacts;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;

/**
 * A disk/pref cache of enough information
 * to keep the UI interactive while disconnected.
 * Helps deal with the problem in webapp and rust clients
 * where server going down makes the entire app unusable.
 */
public final class ProfileCache {
    private static final String PREFS = "rebuttal_cache";
    /* Max messages per room to keep in recent cache */
    private static final int MAX_CACHED_MESSAGES_PER_ROOM = 1_500;
    /* Limit write regularity */
    private static final long DISK_FLUSH_DEBOUNCE_MS = 1_200L;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private final Context appContext;
    private final SharedPreferences prefs;
    /* If user wants to send attachments while offline, keep a copy on disk */
    private final File offlineMsgDir;

    private final CopyOnWriteArrayList<RoomMessageListener> messageListeners = new CopyOnWriteArrayList<>();
    private final Map<String, List<V1SharedMessageReal>> memoryMessages = new ConcurrentHashMap<>();

    /* Used to debounce room save-to-disk */
    private final Map<String, Runnable> pendingFlushes = new ConcurrentHashMap<>();
    private final ExecutorService diskIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rebuttal-room-cache-io");
        t.setDaemon(true);
        return t;
    });

    public ProfileCache(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.offlineMsgDir = new File(appContext.getFilesDir(), "offline_msgs");
        if (!offlineMsgDir.exists()) {
            offlineMsgDir.mkdirs();
        }
    }

    private static String cacheKey(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return profileId + "_" + roomId;
    }

    public void addMessageListener(RoomMessageListener listener) {
        messageListeners.addIfAbsent(listener);
    }

    public void removeMessageListener(RoomMessageListener listener) {
        messageListeners.remove(listener);
    }

    public List<CachedRoom> getRooms(@NonNull ProfileId profileId) {
        String raw = prefs.getString("rooms_" + profileId, null);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        try {
            JSONArray arr = new JSONArray(raw);
            List<CachedRoom> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                RoomId id = RoomId.of(UUID.fromString(o.getString("id")));
                String name = o.optString("name", "Room");
                V1SharedRoomType type = "VOICE".equalsIgnoreCase(o.optString("type"))
                        ? V1SharedRoomType.VOICE
                        : V1SharedRoomType.TEXT;
                int pos = o.optInt("position", i);
                UserId owner = o.has("owner") && !o.isNull("owner")
                        ? UserId.of(UUID.fromString(o.getString("owner")))
                        : null;
                List<UserId> members = List.of();
                JSONArray membersArr = o.optJSONArray("members");
                if (membersArr != null && membersArr.length() > 0) {
                    List<UserId> parsed = new ArrayList<>(membersArr.length());
                    for (int m = 0; m < membersArr.length(); m++) {
                        parsed.add(UserId.of(UUID.fromString(membersArr.getString(m))));
                    }
                    members = List.copyOf(parsed);
                }
                out.add(new CachedRoom(id, name, type, pos, owner, members));
            }
            out.sort(Comparator.comparingInt(CachedRoom::position));
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }
    public boolean hasCachedRooms(@NonNull ProfileId profileId) {
        return prefs.contains("rooms_" + profileId);
    }
    public RoomDiff updateRooms(@NonNull ProfileId profileId, @NonNull List<V1SharedRoom> liveRooms) {
        boolean hadPrior = hasCachedRooms(profileId);
        List<CachedRoom> prior = getRooms(profileId);
        Map<RoomId, CachedRoom> priorMap = new HashMap<>();
        for (CachedRoom r : prior) {
            priorMap.put(r.id(), r);
        }

        List<CachedRoom> next = new ArrayList<>(liveRooms.size());
        Set<RoomId> nextIds = new HashSet<>();
        List<CachedRoom> added = new ArrayList<>();

        for (V1SharedRoom r : liveRooms) {
            int pos = r.position();
            CachedRoom cr = new CachedRoom(r.id(), r.name(), r.type(), pos, r.ownerOrNull(), r.members());
            next.add(cr);
            nextIds.add(r.id());
            if (hadPrior && !priorMap.containsKey(r.id())) {
                added.add(cr);
            }
        }
        next.sort(Comparator.comparingInt(CachedRoom::position));

        List<CachedRoom> removed = new ArrayList<>();
        if (hadPrior) {
            for (CachedRoom old : prior) {
                if (!nextIds.contains(old.id())) {
                    removed.add(old);
                }
            }
        }

        JSONArray arr = createNextRooms(next);
        SharedPreferences.Editor ed = prefs.edit().putString("rooms_" + profileId, arr.toString());
        for (CachedRoom rem : removed) {
            ed.remove("seen_" + profileId + "_" + rem.id());
            ed.remove("notif_" + profileId + "_" + rem.id());
            deleteCachedMessages(profileId, rem.id());
        }
        ed.apply();

        return new RoomDiff(added, removed);
    }

    @NonNull
    private static JSONArray createNextRooms(List<CachedRoom> next) {
        JSONArray arr = new JSONArray();
        for (CachedRoom cr : next) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", cr.id().toString());
                o.put("name", cr.name());
                o.put("type", cr.type() == V1SharedRoomType.VOICE ? "VOICE" : "TEXT");
                o.put("position", cr.position());
                if (cr.owner() != null) {
                    o.put("owner", cr.owner().toString());
                }
                if (!cr.members().isEmpty()) {
                    JSONArray membersArr = new JSONArray();
                    for (UserId memberId : cr.members()) {
                        membersArr.put(memberId.toString());
                    }
                    o.put("members", membersArr);
                }
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr;
    }

    public long getLastSeenIdx(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return prefs.getLong("seen_" + profileId + "_" + roomId, -1);
    }

    public void markRoomSeenUpTo(@NonNull ProfileId profileId, @NonNull RoomId roomId, long idx) {
        if (idx < 0) {
            return;
        }
        String key = "seen_" + profileId + "_" + roomId;
        long current = prefs.getLong(key, -1);
        if (idx > current) {
            prefs.edit().putLong(key, idx).apply();
        }
    }

    public long getLastNotifiedIdx(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return prefs.getLong("notif_" + profileId + "_" + roomId, -1);
    }

    public void markRoomNotifiedUpTo(@NonNull ProfileId profileId, @NonNull RoomId roomId, long idx) {
        if (idx < 0) {
            return;
        }
        String key = "notif_" + profileId + "_" + roomId;
        long current = prefs.getLong(key, -1);
        if (idx > current) {
            prefs.edit().putLong(key, idx).apply();
        }
    }
    public long getHighWaterIdx(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return Math.max(getLastSeenIdx(profileId, roomId), getLastNotifiedIdx(profileId, roomId));
    }

    public Set<RoomId> getActiveVoiceRooms(@NonNull ProfileId profileId) {
        Set<String> saved = prefs.getStringSet("voice_active_" + profileId, null);
        if (saved == null || saved.isEmpty()) {
            return new HashSet<>();
        }
        Set<RoomId> out = new HashSet<>(saved.size());
        for (String s : saved) {
            try {
                out.add(RoomId.parse(s));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    public void setActiveVoiceRooms(@NonNull ProfileId profileId, @NonNull Set<RoomId> activeRoomIds) {
        Set<String> raw = new HashSet<>(activeRoomIds.size());
        for (RoomId rid : activeRoomIds) {
            raw.add(rid.toString());
        }
        prefs.edit().putStringSet("voice_active_" + profileId, raw).apply();
    }


    public void clearProfile(@NonNull ProfileId profileId) {
        SharedPreferences.Editor ed = prefs.edit();
        String suffix = "_" + profileId;
        String seenPrefix = "seen_" + profileId + "_";
        String notifPrefix = "notif_" + profileId + "_";
        for (String k : prefs.getAll().keySet()) {
            if (k.endsWith(suffix) || k.startsWith(seenPrefix) || k.startsWith(notifPrefix)) {
                ed.remove(k);
            }
        }
        ed.apply();
        String prefix = profileId + "_";
        for (String k : new ArrayList<>(memoryMessages.keySet())) {
            if (k.startsWith(prefix)) {
                memoryMessages.remove(k);
            }
        }
        for (String k : new ArrayList<>(pendingFlushes.keySet())) {
            if (k.startsWith(prefix)) {
                Runnable r = pendingFlushes.remove(k);
                if (r != null) {
                    MAIN_HANDLER.removeCallbacks(r);
                }
            }
        }
        diskIo.execute(() -> {
            File[] files = offlineMsgDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.getName().startsWith(prefix)) {
                        f.delete();
                    }
                }
            }
        });
    }

    public void setServerIconUrl(@NonNull ProfileId profileId, @NonNull String rawIconUrl) {
        prefs.edit().putString("icon_" + profileId, rawIconUrl).apply();
    }

    public void updateUsers(@NonNull ProfileId profileId, @NonNull List<V1SharedUser> users) {
        JSONArray arr = new JSONArray();
        for (V1SharedUser u : users) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", u.id().toString());
                o.put("name", u.name());
                String avatar = u.avatarOrNull();
                if (avatar != null && !avatar.isEmpty()) {
                    o.put("avatar", avatar);
                }
                o.put("public_seen", u.publicSeen());
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString("users_" + profileId, arr.toString()).apply();
    }

    @Nullable
    public String getUserName(@NonNull ProfileId profileId, @NonNull UserId userId) {
        JSONObject userObj = findCachedUserJson(profileId, userId);
        return userObj != null ? userObj.optString("name") : null;
    }

    @Nullable
    public String getUserAvatarUrl(@NonNull Profile profile, @NonNull UserId userId) {
        JSONObject userObj = findCachedUserJson(profile.profileId, userId);
        if (userObj == null) {
            return null;
        }
        return resolveServerUrl(profile, userObj.optString("avatar"));
    }

    @Nullable
    public String getServerIconUrl(@NonNull Profile profile) {
        String raw = prefs.getString("icon_" + profile.profileId, profile.serverIconUrl);
        return resolveServerUrl(profile, raw);
    }

    public void updatePermissions(@NonNull ProfileId profileId, @NonNull List<String> perms) {
        prefs.edit().putStringSet("perms_" + profileId, new HashSet<>(perms)).apply();
    }

    public void updateContextMenus(@NonNull ProfileId profileId, @NonNull V1SharedContextMenuCollection menus) {
        prefs.edit().putString("ctx_menus_" + profileId, menus.toJson().toString()).apply();
    }

    public void hydrateSessionState(@NonNull Profile profile, @NonNull SessionState state) {
        if (state.myUserId == null && profile.userId != null) {
            state.myUserId = profile.userId;
        }
        if (state.permissions.isEmpty()) {
            Set<String> cachedPerms = prefs.getStringSet("perms_" + profile.profileId, null);
            if (cachedPerms != null && !cachedPerms.isEmpty()) {
                state.setPermissions(new ArrayList<>(cachedPerms));
            }
        }
        if (state.contextMenus == null) {
            String rawMenus = prefs.getString("ctx_menus_" + profile.profileId, null);
            if (rawMenus != null && !rawMenus.isEmpty()) {
                try {
                    state.contextMenus = V1SharedContextMenuCollection.fromJson(new JSONObject(rawMenus));
                } catch (Exception ignored) {
                }
            }
        }
        if (state.rooms.isEmpty()) {
            List<CachedRoom> cached = getRooms(profile.profileId);
            if (!cached.isEmpty()) {
                List<V1SharedRoom> restoredRooms = new ArrayList<>(cached.size());
                for (CachedRoom cr : cached) {
                    V1SharedRoom.Builder rb = V1SharedRoom.builder(
                            cr.id(), cr.type(), cr.name(), List.of(), cr.position(), cr.members());
                    if (cr.owner() != null) {
                        rb.owner(cr.owner());
                    }
                    restoredRooms.add(rb.build());
                }
                state.setRooms(restoredRooms);
            }
        }
        if (state.users.isEmpty()) {
            String rawUsers = prefs.getString("users_" + profile.profileId, null);
            if (rawUsers != null && !rawUsers.isEmpty()) {
                try {
                    JSONArray arr = new JSONArray(rawUsers);
                    List<V1SharedUser> restoredUsers = new ArrayList<>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        UserId uid = UserId.of(UUID.fromString(o.getString("id")));
                        String name = o.optString("name", "User");
                        String avatar = o.has("avatar") ? o.optString("avatar") : null;
                        boolean publicSeen = o.optBoolean("public_seen", true);
                        V1SharedUser.Builder ub = V1SharedUser.builder(uid, List.of(), name, false, false, false, publicSeen);
                        if (avatar != null && !avatar.isEmpty()) {
                            ub.avatar(avatar);
                        }
                        restoredUsers.add(ub.build());
                    }
                    state.setUsers(restoredUsers);
                } catch (Exception ignored) {
                }
            }
        }
        if (state.myUploads.isEmpty()) {
            List<V1SharedUpload> cachedUploads = getUploads(profile.profileId);
            if (!cachedUploads.isEmpty()) {
                state.myUploads = cachedUploads;
                state.uploadsLoaded = true;
            }
        }
    }

    public void updateUploads(@NonNull Profile profile, @NonNull List<V1SharedUpload> uploads) {
        JSONArray arr = new JSONArray();
        for (V1SharedUpload u : uploads) {
            try {
                JSONObject o = new JSONObject();
                o.put("path", u.path());
                String thumbnail = u.thumbnailOrNull();
                if (thumbnail != null) {
                    o.put("thumbnail", thumbnail);
                }
                o.put("mimeType", u.mimeType());
                o.put("fileName", u.fileName());
                o.put("userId", u.userId().toString());
                o.put("uploadedAt", u.uploadedAt());

                Long size = u.sizeOrNull();
                if (size != null) {
                    o.put("size", size);
                }

                Double duration = u.durationOrNull();
                if (duration != null) {
                    o.put("duration", duration);
                }
                arr.put(o);

                String thumbPath = (thumbnail != null && !thumbnail.isEmpty())
                        ? thumbnail
                        : u.path();
                if (!thumbPath.isEmpty()) {
                    String resolvedThumb = resolveServerUrl(profile, thumbPath);
                    Glide.with(appContext).downloadOnly().load(resolvedThumb).submit();
                }
            } catch (Exception ignored) {}
        }
        prefs.edit().putString("uploads_" + profile.profileId.value(), arr.toString()).apply();
    }

    @NonNull
    public List<V1SharedUpload> getUploads(@NonNull ProfileId profileId) {
        String raw = prefs.getString("uploads_" + profileId.value(), null);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        try {
            JSONArray arr = new JSONArray(raw);
            List<V1SharedUpload> list = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!o.has("userId") || !o.has("uploadedAt")) {
                    continue;
                }
                String path = o.optString("path", "");
                String thumbnail = o.isNull("thumbnail") ? null : o.getString("thumbnail");
                String mimeType = o.optString("mimeType", "");
                String fileName = o.optString("fileName", "");
                UserId userId = UserId.parse(o.getString("userId"));
                Long uploadedAt = o.getLong("uploadedAt");
                Long size = o.has("size") ? o.getLong("size") : null;
                Double duration = o.has("duration") ? o.getDouble("duration") : null;

                list.add(V1SharedUpload.builder(path, mimeType, fileName, userId, uploadedAt)
                        .thumbnail(thumbnail)
                        .size(size)
                        .duration(duration)
                        .build());
            }
            return Collections.unmodifiableList(list);
        } catch (Exception e) {
            return List.of();
        }
    }

    public synchronized void cacheRoomMessages(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId,
            @NonNull List<V1SharedMessageReal> incoming,
            @Nullable Long segment
    ) {
        if (incoming.isEmpty()) {
            return;
        }
        String key = cacheKey(profileId, roomId);
        Map<Long, V1SharedMessageReal> byIdx = new LinkedHashMap<>();
        for (V1SharedMessageReal existing : getCachedRoomMessages(profileId, roomId)) {
            byIdx.put(existing.ref().idx(), existing);
        }
        for (V1SharedMessageReal msg : incoming) {
            if (msg != null) {
                byIdx.put(msg.ref().idx(), msg);
            }
        }
        List<V1SharedMessageReal> sorted = new ArrayList<>(byIdx.values());
        sorted.sort(Comparator.comparingLong(m -> m.ref().idx()));
        if (sorted.size() > MAX_CACHED_MESSAGES_PER_ROOM) {
            sorted = new ArrayList<>(sorted.subList(sorted.size() - MAX_CACHED_MESSAGES_PER_ROOM, sorted.size()));
        }

        List<V1SharedMessageReal> snapshot = List.copyOf(sorted);
        memoryMessages.put(key, snapshot);
        scheduleDiskFlush(profileId, roomId, key, snapshot);

        MAIN_HANDLER.post(() -> {
            for (RoomMessageListener l : messageListeners) {
                l.onRoomMessagesUpdated(profileId, roomId, snapshot, segment);
            }
        });
    }

    private void scheduleDiskFlush(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId,
            @NonNull String key,
            @NonNull List<V1SharedMessageReal> snapshot
    ) {
        Runnable prev = pendingFlushes.remove(key);
        if (prev != null) {
            MAIN_HANDLER.removeCallbacks(prev);
        }
        Runnable task = () -> {
            pendingFlushes.remove(key);
            diskIo.execute(() -> writeRoomFileAtomic(profileId, roomId, snapshot));
        };
        pendingFlushes.put(key, task);
        MAIN_HANDLER.postDelayed(task, DISK_FLUSH_DEBOUNCE_MS);
    }

    private void writeRoomFileAtomic(@NonNull ProfileId profileId, @NonNull RoomId roomId, @NonNull List<V1SharedMessageReal> snapshot) {
        try {
            JSONArray arr = new JSONArray();
            for (V1SharedMessageReal m : snapshot) {
                arr.put(m.toJson());
            }
            File target = roomMessageFile(profileId, roomId);
            File tmp = new File(offlineMsgDir, target.getName() + ".tmp");
            Files.write(tmp.toPath(), arr.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception ignored) {
        }
    }

    public synchronized List<V1SharedMessageReal> getCachedRoomMessages(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        String key = cacheKey(profileId, roomId);
        List<V1SharedMessageReal> inMem = memoryMessages.get(key);
        if (inMem != null) {
            return inMem;
        }
        File f = roomMessageFile(profileId, roomId);
        if (!f.exists()) {
            memoryMessages.put(key, List.of());
            return List.of();
        }
        try {
            String raw = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(raw);
            List<V1SharedMessageReal> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                out.add(V1SharedMessageReal.fromJson(arr.getJSONObject(i)));
            }
            List<V1SharedMessageReal> immutable = List.copyOf(out);
            memoryMessages.put(key, immutable);
            return immutable;
        } catch (Exception e) {
            return List.of();
        }
    }

    public synchronized Map<UserId, String> updateMessageReacts(
            @NonNull ProfileId profileId,
            @NonNull V1SharedMessageReference ref,
            @NonNull V1SharedReacts reacts
    ) {
        RoomId roomId = ref.roomId();
        List<V1SharedMessageReal> current = getCachedRoomMessages(profileId, roomId);
        if (current.isEmpty()) {
            return Collections.emptyMap();
        }
        long targetIdx = ref.idx();
        boolean changed = false;
        Map<UserId, String> positiveAdditions = new LinkedHashMap<>();
        List<V1SharedMessageReal> updated = new ArrayList<>(current.size());
        for (V1SharedMessageReal m : current) {
            if (m.ref().idx() == targetIdx) {
                Map<UserId, String> prevEntries = (m.reacts() != null && m.reacts().entries() != null)
                        ? m.reacts().entries()
                        : Collections.emptyMap();
                Map<UserId, String> nextEntries = (reacts.entries() != null)
                        ? reacts.entries()
                        : Collections.emptyMap();
                for (Map.Entry<UserId, String> entry : nextEntries.entrySet()) {
                    String emoji = entry.getValue();
                    if (emoji != null && !emoji.isEmpty() && !emoji.equals(prevEntries.get(entry.getKey()))) {
                        positiveAdditions.put(entry.getKey(), emoji);
                    }
                }
                updated.add(new V1SharedMessageReal(
                        m.ref(),
                        m.text(),
                        m.url(),
                        m.userId(),
                        m.tags(),
                        m.attachment(),
                        m.reply(),
                        reacts,
                        m.type(),
                        m.userName(),
                        m.img(),
                        m.createdAt(),
                        m.editedAt()
                ));
                changed = true;
            } else {
                updated.add(m);
            }
        }

        if (!changed) {
            return Collections.emptyMap();
        }
        String key = cacheKey(profileId, roomId);
        List<V1SharedMessageReal> snapshot = List.copyOf(updated);
        memoryMessages.put(key, snapshot);
        scheduleDiskFlush(profileId, roomId, key, snapshot);

        MAIN_HANDLER.post(() -> {
            for (RoomMessageListener l : messageListeners) {
                l.onRoomMessagesUpdated(profileId, roomId, snapshot, null);
            }
        });
        return positiveAdditions;
    }

    public synchronized void deleteCachedMessages(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        String key = cacheKey(profileId, roomId);
        memoryMessages.remove(key);
        Runnable prev = pendingFlushes.remove(key);
        if (prev != null) {
            MAIN_HANDLER.removeCallbacks(prev);
        }
        diskIo.execute(() -> {
            File f = roomMessageFile(profileId, roomId);
            if (f.exists()) {
                f.delete();
            }
        });
    }

    private File roomMessageFile(@NonNull ProfileId profileId, @NonNull RoomId roomId) {
        return new File(offlineMsgDir, profileId + "_" + roomId + ".json");
    }

    @Nullable
    private JSONObject findCachedUserJson(@NonNull ProfileId profileId, @NonNull UserId userId) {
        String raw = prefs.getString("users_" + profileId, null);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String target = userId.toString();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (target.equalsIgnoreCase(o.optString("id"))) {
                    return o;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Nullable
    public static String resolveServerUrl(@NonNull Profile profile, @Nullable String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return null;
        }
        if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) {
            return rawPath;
        }
        if (profile.authority == null || profile.authority.isEmpty()) {
            return null;
        }
        String base = ServerEndpoint.parse(profile.authority).httpsBaseUrl();
        if (base.isEmpty()) {
            base = profile.authority.startsWith("http")
                    ? profile.authority
                    : "https://" + profile.authority;
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return rawPath.startsWith("/") ? base + rawPath : base + "/" + rawPath;
    }
}
