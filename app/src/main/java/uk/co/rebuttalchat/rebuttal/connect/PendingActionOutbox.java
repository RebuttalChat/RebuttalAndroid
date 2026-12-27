package uk.co.rebuttalchat.rebuttal.connect;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedGroupChange;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageUpdate;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.ProfileId;

public final class PendingActionOutbox {
    private static final String PREFS = "rebuttal_pending_outbox";
    private static final String UPLOAD_STAGE_DIR = "pending_uploads";
    private static final int MAX_PENDING_PER_PROFILE = 100;
    public record UploadOutcomeResult(boolean found, boolean abandonedEmptyMessage) {}

    private final SharedPreferences prefs;
    private final File uploadStageRoot;

    public PendingActionOutbox(Context context) {
        Context appCtx = context.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.uploadStageRoot = new File(appCtx.getCacheDir(), UPLOAD_STAGE_DIR);
    }

    public synchronized boolean enqueueUpload(
            @NonNull SessionAction.UploadFile upload,
            @Nullable String messageReqId,
            @Nullable SessionState state
    ) {
        ProfileId profileId = upload.profileId();
        String actionId = UUID.randomUUID().toString();
        SessionAction normalized = stageBinaryPayloadIfNeeded(profileId, actionId, upload);
        if (normalized == null) {
            return false;
        }
        List<PendingAction> current = new ArrayList<>(listForProfile(profileId));
        current.add(new PendingAction(
                actionId,
                describe(normalized, state),
                normalized,
                System.currentTimeMillis(),
                messageReqId
        ));
        saveList(profileId, current);
        return true;
    }

    public synchronized boolean enqueueMessage(
            @NonNull SessionAction.SendMessage sendMessage,
            @Nullable SessionState state
    ) {
        ProfileId profileId = sendMessage.profileId();
        List<PendingAction> current = new ArrayList<>(listForProfile(profileId));
        current.add(new PendingAction(
                UUID.randomUUID().toString(),
                describe(sendMessage, state),
                sendMessage,
                System.currentTimeMillis(),
                sendMessage.reqId()
        ));
        saveList(profileId, current);
        return true;
    }

    public synchronized UploadOutcomeResult recordUploadOutcome(
            @NonNull ProfileId profileId,
            @NonNull String uploadReqId,
            @Nullable String uploadedPath,
            @Nullable SessionState state
    ) {
        List<PendingAction> current = new ArrayList<>(listForProfile(profileId));
        String linkedMessageReqId = null;
        String completedActionId = null;

        for (int i = 0; i < current.size(); i++) {
            PendingAction item = current.get(i);
            if (item.action() instanceof SessionAction.UploadFile uf && uploadReqId.equals(uf.reqId())) {
                linkedMessageReqId = item.messageReqId();
                completedActionId = item.actionId();
                current.remove(i);
                break;
            }
        }
        if (completedActionId == null) {
            return new UploadOutcomeResult(false, false);
        }
        deleteStagedFile(profileId, completedActionId);

        boolean abandonedEmptyMessage = false;
        if (linkedMessageReqId != null) {
            boolean anyUploadsRemain = false;
            for (PendingAction item : current) {
                if (linkedMessageReqId.equals(item.messageReqId())
                        && item.action() instanceof SessionAction.UploadFile) {
                    anyUploadsRemain = true;
                    break;
                }
            }

            for (int i = 0; i < current.size(); i++) {
                PendingAction item = current.get(i);
                if (linkedMessageReqId.equals(item.messageReqId())
                        && item.action() instanceof SessionAction.SendMessage sm) {
                    List<String> updatedAtts = new ArrayList<>(sm.attachments());
                    if (uploadedPath != null && !uploadedPath.isEmpty()) {
                        updatedAtts.add(uploadedPath);
                    }

                    if (!anyUploadsRemain && sm.text().trim().isEmpty() && updatedAtts.isEmpty()) {
                        current.remove(i);
                        abandonedEmptyMessage = true;
                    } else {
                        SessionAction.SendMessage updatedMsg = new SessionAction.SendMessage(
                                sm.profileId(),
                                sm.roomId(),
                                sm.text(),
                                sm.linkUrls(),
                                sm.mentionedUserIds(),
                                updatedAtts,
                                sm.replies(),
                                sm.reqId()
                        );
                        current.set(i, new PendingAction(
                                item.actionId(),
                                describe(updatedMsg, state),
                                updatedMsg,
                                item.createdAtMs(),
                                linkedMessageReqId
                        ));
                    }
                    break;
                }
            }
        }

        saveList(profileId, current);
        return new UploadOutcomeResult(true, abandonedEmptyMessage);
    }

    public synchronized boolean hasPendingUploadsForMessage(@NonNull ProfileId profileId, @NonNull String messageReqId) {
        for (PendingAction item : listForProfile(profileId)) {
            if (messageReqId.equals(item.messageReqId()) && item.action() instanceof SessionAction.UploadFile) {
                return true;
            }
        }
        return false;
    }

    public synchronized boolean enqueueIfAllowed(@NonNull SessionAction action, @Nullable SessionState state) {
        if (action.profileId() == null || !action.isQueueableOffline()) {
            return false;
        }
        ProfileId profileId = action.profileId();
        String actionId = UUID.randomUUID().toString();
        SessionAction normalized = stageBinaryPayloadIfNeeded(profileId, actionId, action);
        if (normalized == null) {
            return false;
        }
        String summary = describe(normalized, state);

        List<PendingAction> current = new ArrayList<>(listForProfile(profileId));
        if (current.size() >= MAX_PENDING_PER_PROFILE) {
            PendingAction evicted = current.remove(0);
            deleteStagedFile(profileId, evicted.actionId());
        }
        current.add(new PendingAction(
                actionId,
                summary,
                normalized,
                System.currentTimeMillis()
        ));
        saveList(profileId, current);
        return true;
    }

    @Nullable
    public synchronized File getStagedFile(@NonNull ProfileId profileId, @NonNull String actionId) {
        File target = stagedFileFor(profileId, actionId);
        return target.isFile() ? target : null;
    }

    public synchronized List<PendingAction> listForProfile(@NonNull ProfileId profileId) {
        String raw = prefs.getString(keyFor(profileId), null);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        try {
            JSONArray arr = new JSONArray(raw);
            List<PendingAction> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                SessionAction action = actionFromJson(profileId, o.getJSONObject("action"));
                if (action != null) {
                    String msgReqId = o.has("msg_req_id") && !o.isNull("msg_req_id")
                            ? o.getString("msg_req_id") : null;
                    out.add(new PendingAction(
                            o.getString("id"),
                            o.getString("desc"),
                            action,
                            o.optLong("ts", 0L),
                            msgReqId
                    ));
                }
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    public synchronized int getCount(@NonNull ProfileId profileId) {
        return listForProfile(profileId).size();
    }

    public synchronized boolean removeAction(@NonNull ProfileId profileId, @NonNull String actionId) {
        deleteStagedFile(profileId, actionId);
        List<PendingAction> current = new ArrayList<>(listForProfile(profileId));
        boolean removed = current.removeIf(a -> actionId.equals(a.actionId()));
        if (removed) {
            saveList(profileId, current);
        }
        return removed;
    }

    public synchronized void clearProfile(@NonNull ProfileId profileId) {
        File dir = new File(uploadStageRoot, profileId.toString());
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    f.delete();
                }
            }
            dir.delete();
        }
        prefs.edit().remove(keyFor(profileId)).apply();
    }


    private static String keyFor(@NonNull ProfileId profileId) {
        return "outbox_" + profileId.value();
    }

    private void saveList(@NonNull ProfileId profileId, @NonNull List<PendingAction> items) {
        if (items.isEmpty()) {
            prefs.edit().remove(keyFor(profileId)).apply();
            return;
        }
        JSONArray arr = new JSONArray();
        for (PendingAction a : items) {
            try {
                JSONObject actionObj = actionToJson(a.action());
                if (actionObj == null) {
                    continue;
                }
                JSONObject o = new JSONObject();
                o.put("id", a.actionId());
                o.put("desc", a.description());
                o.put("action", actionObj);
                o.put("ts", a.createdAtMs());
                if (a.messageReqId() != null) {
                    o.put("msg_req_id", a.messageReqId());
                }
                arr.put(o);

            } catch (Exception ignored) {}
        }
        prefs.edit().putString(keyFor(profileId), arr.toString()).apply();
    }
    public static String describe(SessionAction action, @Nullable SessionState state) {
        if (action instanceof SessionAction.SendMessage msg) {
            String roomLabel = resolveRoomLabel(state, msg.roomId());
            String preview = msg.text().trim();
            if (preview.length() > 36) {
                preview = preview.substring(0, 36) + "…";
            }
            String attachNote = !msg.attachments().isEmpty()
                    ? " [+" + msg.attachments().size() + " attachment" + (msg.attachments().size() == 1 ? "" : "s") + "]"
                    : "";
            return "Send message in " + roomLabel + attachNote + (preview.isEmpty() ? "" : ": \"" + preview + "\"");
        }
        if (action instanceof SessionAction.EditMessage upd) {
            return "Edit message #" + upd.update().ref().idx() + " in " + resolveRoomLabel(state, upd.update().ref().roomId());
        }
        if (action instanceof SessionAction.ReactMessage rm) {
            return (rm.reaction().isEmpty() ? "Remove reaction on #" : "React " + rm.reaction() + " on #")
                    + rm.ref().idx() + " in " + resolveRoomLabel(state, rm.ref().roomId());
        }
        if (action instanceof SessionAction.MarkSeen ms) {
            return "Mark " + resolveRoomLabel(state, ms.ref().roomId()) + " seen up to #" + ms.ref().idx();
        }
        if (action instanceof SessionAction.SetPublicSeen ps) {
            return ps.publicSeen() ? "Enable public read receipts" : "Disable public read receipts";
        }
        if (action instanceof SessionAction.InvitePrivateRoom ipr) {
            return "Invite " + ipr.userIds().size() + " user(s) to " + resolveRoomLabel(state, ipr.roomId());
        }

        if (action instanceof SessionAction.DeleteMessage rem) {
            return "Delete message #" + rem.messageIdx() + " in " + resolveRoomLabel(state, rem.roomId());
        }
        if (action instanceof SessionAction.CreateRoom cr) {
            return "Create " + cr.type().wireValue() + " room \"" + cr.name() + "\"";
        }
        if (action instanceof SessionAction.RenameRoom ur) {
            return "Rename " + resolveRoomLabel(state, ur.roomId()) + " to \"" + ur.newName() + "\"";
        }
        if (action instanceof SessionAction.DeleteRoom rr) {
            return "Delete room " + resolveRoomLabel(state, rr.roomId());
        }
        if (action instanceof SessionAction.RenameUser uu) {
            return "Rename " + resolveUserLabel(state, uu.userId()) + " to \"" + uu.newName() + "\"";
        }
        if (action instanceof SessionAction.DeleteUser ru) {
            String userLabel = resolveUserLabel(state, ru.userId());
            return ru.withVengeance()
                    ? "Delete user " + userLabel + " (with all content)"
                    : "Delete user " + userLabel;
        }
        if (action instanceof SessionAction.SetServerMute sm) {
            return (sm.muted() ? "Server mute " : "Server unmute ") + resolveUserLabel(state, sm.userId());
        }
        if (action instanceof SessionAction.CreateGroup cg) {
            return "Create group \"" + cg.groupName() + "\"";
        }
        if (action instanceof SessionAction.UpdateGroupPermissions ug) {
            return "Update permissions for group \"" + ug.groupName() + "\"";
        }
        if (action instanceof SessionAction.DeleteGroup rg) {
            return "Delete group \"" + rg.groupName() + "\"";
        }
        if (action instanceof SessionAction.SetUserGroup sug) {
            return "Assign " + resolveUserLabel(state, sug.userId()) + " to group \"" + sug.groupName() + "\"";
        }
        if (action instanceof SessionAction.CreateInvite inv) {
            return "Create invite for group \"" + inv.groupName() + "\"";
        }
        if (action instanceof SessionAction.SetAvatar) {
            return "Update profile avatar";
        }
        if (action instanceof SessionAction.SetServerImage) {
            return "Update server icon";
        }
        if (action instanceof SessionAction.SetServerName sn) {
            return "Rename server to \"" + sn.name() + "\"";
        }
        if (action instanceof SessionAction.SetServerMotd) {
            return "Update server MOTD";
        }
        if (action instanceof SessionAction.SetGravatarFallback) {
            return "Update Gravatar fallback";
        }
        if (action instanceof SessionAction.SetInfiniteSignup) {
            return "Update open signup setting";
        }
        if (action instanceof SessionAction.SetExternalAddress) {
            return "Update external server address";
        }
        if (action instanceof SessionAction.SetPluginEnabled pe) {
            return (pe.enabled() ? "Enable" : "Disable") + " plugin \"" + pe.pluginName() + "\"";
        }
        if (action instanceof SessionAction.SetStorageBackend st) {
            return "Set storage backend to \"" + st.storage() + "\"";
        }
        if (action instanceof SessionAction.UploadFile uf) {
            return "Upload file \"" + uf.fileName() + "\"";
        }
        if (action instanceof SessionAction.DeleteUpload du) {
            return "Delete upload \"" + du.path() + "\"";
        }

        if (action instanceof SessionAction.TriggerContextOption co) {
            return "Run plugin action \"" + co.option() + "\"";
        }
        return "Pending action";
    }

    @Nullable
    private static JSONObject actionToJson(SessionAction action) throws JSONException {
        JSONObject o = new JSONObject();
        if (action instanceof SessionAction.SendMessage m) {
            o.put("kind", "send_message");
            o.put("room_id", m.roomId().toString());
            o.put("text", m.text());
            o.put("req_id", m.reqId());
            JSONArray urls = new JSONArray();
            for (String u : m.linkUrls()) {
                urls.put(u);
            }
            o.put("urls", urls);
            JSONArray tags = new JSONArray();
            for (UserId uid : m.mentionedUserIds()) {
                tags.put(uid.toString());
            }
            o.put("tags", tags);
            JSONArray atts = new JSONArray();
            for (String att : m.attachments()) {
                atts.put(att);
            }
            o.put("attachments", atts);
            JSONArray replies = new JSONArray();
            for (V1SharedMessageReference ref : m.replies()) {
                replies.put(ref.toJson());
            }
            o.put("replies", replies);
        } else if (action instanceof SessionAction.UploadFile uf) {
            o.put("kind", "upload_file");
            o.put("file_name", uf.fileName());
            o.put("mime_type", uf.mimeType());
            o.put("req_id", uf.reqId());
        } else if (action instanceof SessionAction.ReactMessage rm) {
            o.put("kind", "react_message");
            o.put("ref", rm.ref().toJson());
            o.put("reaction", rm.reaction());
        } else if (action instanceof SessionAction.MarkSeen ms) {
            o.put("kind", "mark_seen");
            o.put("ref", ms.ref().toJson());
        } else if (action instanceof SessionAction.SetPublicSeen ps) {
            o.put("kind", "set_public_seen");
            o.put("value", ps.publicSeen());
        } else if (action instanceof SessionAction.InvitePrivateRoom ipr) {
            o.put("kind", "invite_private_room");
            o.put("room_id", ipr.roomId().toString());
            JSONArray users = new JSONArray();
            for (UserId uid : ipr.userIds()) {
                users.put(uid.toString());
            }
            o.put("user_ids", users);
        }
        else if (action instanceof SessionAction.EditMessage e) {
            o.put("kind", "edit_message");
            o.put("update", e.update().toJson());
        } else if (action instanceof SessionAction.DeleteMessage d) {
            o.put("kind", "delete_message");
            o.put("room_id", d.roomId().toString());
            o.put("idx", d.messageIdx());
        } else if (action instanceof SessionAction.CreateRoom cr) {
            o.put("kind", "create_room");
            o.put("room_type", cr.type().wireValue());
            o.put("name", cr.name());
            o.put("position", cr.position());
        } else if (action instanceof SessionAction.RenameRoom rr) {
            o.put("kind", "rename_room");
            o.put("room_id", rr.roomId().toString());
            o.put("name", rr.newName());
            o.put("position", rr.position());
        }
        else if (action instanceof SessionAction.DeleteRoom dr) {
            o.put("kind", "delete_room");
            o.put("room_id", dr.roomId().toString());
        } else if (action instanceof SessionAction.RenameUser ru) {
            o.put("kind", "rename_user");
            o.put("user_id", ru.userId().toString());
            o.put("name", ru.newName());
        } else if (action instanceof SessionAction.DeleteUser du) {
            o.put("kind", "delete_user");
            o.put("user_id", du.userId().toString());
            o.put("vengeance", du.withVengeance());
        } else if (action instanceof SessionAction.SetServerMute sm) {
            o.put("kind", "server_mute");
            o.put("user_id", sm.userId().toString());
            o.put("muted", sm.muted());
        } else if (action instanceof SessionAction.CreateGroup cg) {
            o.put("kind", "create_group");
            o.put("group_name", cg.groupName());
        } else if (action instanceof SessionAction.UpdateGroupPermissions ug) {
            o.put("kind", "update_group");
            o.put("group_name", ug.groupName());
            JSONArray arr = new JSONArray();
            for (V1SharedGroupChange ch : ug.changes()) {
                arr.put(ch.toJson());
            }
            o.put("changes", arr);
        } else if (action instanceof SessionAction.DeleteGroup dg) {
            o.put("kind", "delete_group");
            o.put("group_name", dg.groupName());
        } else if (action instanceof SessionAction.SetUserGroup sug) {
            o.put("kind", "set_user_group");
            o.put("user_id", sug.userId().toString());
            o.put("group_name", sug.groupName());
        } else if (action instanceof SessionAction.CreateInvite inv) {
            o.put("kind", "create_invite");
            o.put("group_name", inv.groupName());
        } else if (action instanceof SessionAction.SetAvatar sa) {
            o.put("kind", "set_avatar");
            if (sa.uploadPath() != null) {
                o.put("path", sa.uploadPath());
            }
        } else if (action instanceof SessionAction.SetServerImage si) {
            o.put("kind", "set_server_image");
            if (si.uploadPath() != null) {
                o.put("path", si.uploadPath());
            }
        } else if (action instanceof SessionAction.SetServerName sn) {
            o.put("kind", "set_server_name");
            o.put("name", sn.name());
        } else if (action instanceof SessionAction.SetServerMotd sm) {
            o.put("kind", "set_server_motd");
            o.put("motd", sm.motd());
        } else if (action instanceof SessionAction.SetGravatarFallback gf) {
            o.put("kind", "set_gravatar_fallback");
            o.put("fallback", gf.fallback());
        } else if (action instanceof SessionAction.SetInfiniteSignup is) {
            o.put("kind", "set_infinite_signup");
            if (is.defaultGroupName() != null) {
                o.put("group_name", is.defaultGroupName());
            }
        } else if (action instanceof SessionAction.SetExternalAddress ea) {
            o.put("kind", "set_external_address");
            if (ea.domain() != null) {
                o.put("domain", ea.domain());
            }
            if (ea.port() != null) {
                o.put("port", ea.port());
            }
        } else if (action instanceof SessionAction.SetPluginEnabled pe) {
            o.put("kind", "set_plugin_enabled");
            o.put("plugin_name", pe.pluginName());
            o.put("enabled", pe.enabled());
        } else if (action instanceof SessionAction.SetStorageBackend sb) {
            o.put("kind", "set_storage_backend");
            o.put("storage", sb.storage());
        } else if (action instanceof SessionAction.DeleteUpload du) {
            o.put("kind", "delete_upload");
            o.put("path", du.path());
            if (du.targetUserId() != null) {
                o.put("user_id", du.targetUserId().toString());
            }
        } else if (action instanceof SessionAction.TriggerContextOption co) {
            o.put("kind", "context_option");
            o.put("context", co.context().wireValue());
            o.put("option", co.option());
            o.put("value", co.targetValue());
        } else {
            return null;
        }
        return o;
    }


    @Nullable
    private static SessionAction actionFromJson(ProfileId profileId, JSONObject o) throws Exception {
        String kind = o.getString("kind");
        return switch (kind) {
            case "send_message" -> {
                JSONArray urlsArr = o.optJSONArray("urls");
                List<String> urls = new ArrayList<>();
                if (urlsArr != null) {
                    for (int i = 0; i < urlsArr.length(); i++) {
                        urls.add(urlsArr.getString(i));
                    }
                } else if (!o.isNull("url") && o.has("url")) {
                    urls.add(o.getString("url"));
                }
                JSONArray tagsArr = o.optJSONArray("tags");
                List<UserId> tags = new ArrayList<>();
                if (tagsArr != null) {
                    for (int i = 0; i < tagsArr.length(); i++) {
                        tags.add(UserId.parse(tagsArr.getString(i)));
                    }
                }
                JSONArray attsArr = o.optJSONArray("attachments");
                List<String> atts = new ArrayList<>();
                if (attsArr != null) {
                    for (int i = 0; i < attsArr.length(); i++) {
                        String path = attsArr.optString(i, null);
                        if (path != null && !path.isEmpty()) {
                            atts.add(path);
                        }
                    }
                }
                JSONArray repliesArr = o.optJSONArray("replies");
                List<V1SharedMessageReference> replies = new ArrayList<>();
                if (repliesArr != null) {
                    for (int i = 0; i < repliesArr.length(); i++) {
                        replies.add(V1SharedMessageReference.fromJson(repliesArr.getJSONObject(i)));
                    }
                }
                yield new SessionAction.SendMessage(
                        profileId,
                        RoomId.parse(o.getString("room_id")),
                        o.getString("text"),
                        urls,
                        tags,
                        atts,
                        replies,
                        o.optString("req_id", UUID.randomUUID().toString())
                );
            }
            case "upload_file" -> new SessionAction.UploadFile(
                    profileId,
                    o.getString("file_name"),
                    o.optString("mime_type", "application/octet-stream"),
                    null,
                    o.optString("req_id", UUID.randomUUID().toString())
            );
            case "react_message" -> new SessionAction.ReactMessage(
                    profileId,
                    V1SharedMessageReference.fromJson(o.getJSONObject("ref")),
                    o.getString("reaction")
            );
            case "mark_seen" -> new SessionAction.MarkSeen(
                    profileId,
                    V1SharedMessageReference.fromJson(o.getJSONObject("ref"))
            );
            case "set_public_seen" -> new SessionAction.SetPublicSeen(
                    profileId,
                    o.getBoolean("value")
            );
            case "invite_private_room" -> {
                JSONArray usersArr = o.getJSONArray("user_ids");
                List<UserId> users = new ArrayList<>(usersArr.length());
                for (int i = 0; i < usersArr.length(); i++) {
                    users.add(UserId.parse(usersArr.getString(i)));
                }
                yield new SessionAction.InvitePrivateRoom(
                        profileId,
                        RoomId.parse(o.getString("room_id")),
                        users
                );
            }
            case "edit_message" -> new SessionAction.EditMessage(
                    profileId,
                    V1SharedMessageUpdate.fromJson(o.getJSONObject("update"))
            );
            case "delete_message" -> new SessionAction.DeleteMessage(
                    profileId,
                    RoomId.parse(o.getString("room_id")),
                    o.getLong("idx")
            );
            case "create_room" -> new SessionAction.CreateRoom(
                    profileId,
                    "voice".equalsIgnoreCase(o.getString("room_type")) ? V1SharedRoomType.VOICE : V1SharedRoomType.TEXT,
                    o.getString("name"),
                    o.getInt("position")
            );
            case "rename_room" -> new SessionAction.RenameRoom(
                    profileId,
                    RoomId.parse(o.getString("room_id")),
                    o.getString("name"),
                    o.optInt("position", 0)
            );
            case "delete_room" -> new SessionAction.DeleteRoom(
                    profileId,
                    RoomId.parse(o.getString("room_id"))
            );
            case "rename_user" -> new SessionAction.RenameUser(
                    profileId,
                    UserId.parse(o.getString("user_id")),
                    o.getString("name")
            );
            case "delete_user" -> new SessionAction.DeleteUser(
                    profileId,
                    UserId.parse(o.getString("user_id")),
                    o.optBoolean("vengeance", false)
            );
            case "server_mute" -> new SessionAction.SetServerMute(
                    profileId,
                    UserId.parse(o.getString("user_id")),
                    o.optBoolean("muted", false)
            );
            case "create_group" -> new SessionAction.CreateGroup(profileId, o.getString("group_name"));
            case "update_group" -> {
                JSONArray arr = o.getJSONArray("changes");
                List<V1SharedGroupChange> changes = new ArrayList<>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    changes.add(V1SharedGroupChange.fromJson(arr.getJSONObject(i)));
                }
                yield new SessionAction.UpdateGroupPermissions(profileId, o.getString("group_name"), changes);
            }
            case "delete_group" -> new SessionAction.DeleteGroup(profileId, o.getString("group_name"));
            case "set_user_group" -> new SessionAction.SetUserGroup(
                    profileId,
                    UserId.parse(o.getString("user_id")),
                    o.getString("group_name")
            );
            case "create_invite" -> new SessionAction.CreateInvite(profileId, o.getString("group_name"));
            case "set_avatar" -> new SessionAction.SetAvatar(profileId, o.has("path") ? o.optString("path") : null);
            case "set_server_image" -> new SessionAction.SetServerImage(profileId, o.has("path") ? o.optString("path") : null);
            case "set_server_name" -> new SessionAction.SetServerName(profileId, o.getString("name"));
            case "set_server_motd" -> new SessionAction.SetServerMotd(profileId, o.getString("motd"));
            case "set_gravatar_fallback" -> new SessionAction.SetGravatarFallback(profileId, o.getString("fallback"));
            case "set_infinite_signup" -> new SessionAction.SetInfiniteSignup(
                    profileId,
                    o.has("group_name") ? o.optString("group_name") : null
            );
            case "set_external_address" -> new SessionAction.SetExternalAddress(
                    profileId,
                    o.has("domain") ? o.optString("domain") : null,
                    o.has("port") ? o.getInt("port") : null
            );
            case "set_plugin_enabled" -> new SessionAction.SetPluginEnabled(
                    profileId,
                    o.getString("plugin_name"),
                    o.getBoolean("enabled")
            );
            case "set_storage_backend" -> new SessionAction.SetStorageBackend(profileId, o.getString("storage"));
            case "delete_upload" -> new SessionAction.DeleteUpload(
                    profileId,
                    o.getString("path"),
                    o.has("user_id") ? UserId.parse(o.getString("user_id")) : null
            );
            case "context_option" -> new SessionAction.TriggerContextOption(
                    profileId,
                    parseContextType(o.getString("context")),
                    o.getString("option"),
                    o.getString("value")
            );
            default -> null;
        };
    }
    private static V1SharedContextType parseContextType(String wire) {
        for (V1SharedContextType t : V1SharedContextType.values()) {
            if (t.wireValue().equalsIgnoreCase(wire)) {
                return t;
            }
        }
        return V1SharedContextType.USER;
    }

    private static String resolveRoomLabel(@Nullable SessionState state, @Nullable RoomId roomId) {
        if (roomId == null) {
            return "room";
        }
        if (state != null) {
            V1SharedRoom r = state.findRoom(roomId);
            if (r != null && r.name() != null) {
                return "#" + r.name();
            }
        }
        return "room";
    }
    private static String resolveUserLabel(@Nullable SessionState state, @Nullable UserId userId) {
        if (userId == null) {
            return "user";
        }
        if (state != null) {
            return state.findUserName(userId);
        }
        return "user";
    }
    @Nullable
    private SessionAction stageBinaryPayloadIfNeeded(ProfileId profileId, String actionId, SessionAction action) {
        if (action instanceof SessionAction.UploadFile u) {
            if (u.stagedPath() == null || u.stagedPath().isEmpty()) {
                return null;
            }
            File src = new File(u.stagedPath());
            if (!src.isFile() || !adoptStagedFile(profileId, actionId, src)) {
                return null;
            }
            return new SessionAction.UploadFile(profileId, u.fileName(), u.mimeType(), null, u.reqId());
        }
        return action;
    }

    private boolean adoptStagedFile(ProfileId profileId, String actionId, File src) {
        File target = stagedFileFor(profileId, actionId);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        if (src.renameTo(target)) {
            return true;
        }
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            src.delete();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
    private File stagedFileFor(ProfileId profileId, String actionId) {
        return new File(new File(uploadStageRoot, profileId.toString()), actionId + ".bin");
    }

    private void deleteStagedFile(ProfileId profileId, String actionId) {
        File target = stagedFileFor(profileId, actionId);
        if (target.exists()) {
            target.delete();
        }
    }

}