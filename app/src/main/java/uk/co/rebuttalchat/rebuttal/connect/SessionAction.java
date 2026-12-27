package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;
import java.util.Map;

import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedGroupChange;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageUpdate;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.ProfileId;

/**
 * Actions that UI may perform on a Profile
 */
public sealed interface SessionAction {
    ProfileId profileId();

    default boolean isQueueableOffline() {
        return false;
    }

    record Connect(@NonNull ProfileId profileId) implements SessionAction {}
    record Login(@NonNull ProfileId profileId, @NonNull String email, @NonNull String password) implements SessionAction {}
    record Signup(@NonNull ProfileId profileId, @NonNull String userName, @NonNull String email, @NonNull String password, @Nullable String inviteCode) implements SessionAction {}
    record SubmitTwoFactor(@NonNull ProfileId profileId, @NonNull String code) implements SessionAction {}
    record Logout(@NonNull ProfileId profileId) implements SessionAction {}
    record DeleteProfile(@NonNull ProfileId profileId) implements SessionAction {}

    record SendMessage(
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId,
            @NonNull String text,
            @NonNull List<String> linkUrls,
            @NonNull List<UserId> mentionedUserIds,
            @NonNull List<String> attachments,
            @NonNull List<V1SharedMessageReference> replies,
            @NonNull String reqId
    ) implements SessionAction {
        @Override
        public boolean isQueueableOffline() {
            return true;
        }
    }

    record EditMessage(@NonNull ProfileId profileId, @NonNull V1SharedMessageUpdate update) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteMessage(@NonNull ProfileId profileId, @NonNull RoomId roomId, long messageIdx) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record FetchMessageHistory(@NonNull ProfileId profileId, @NonNull RoomId roomId, @Nullable Long segment) implements SessionAction {}

    record CreateRoom(@NonNull ProfileId profileId, @NonNull V1SharedRoomType type, @NonNull String name, int position) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record RenameRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId, @NonNull String newName, int position) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record RenameUser(@NonNull ProfileId profileId, @NonNull UserId userId, @NonNull String newName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteUser(@NonNull ProfileId profileId, @NonNull UserId userId, boolean withVengeance) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerMute(@NonNull ProfileId profileId, @NonNull UserId userId, boolean muted) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record CreateGroup(@NonNull ProfileId profileId, @NonNull String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record UpdateGroupPermissions(@NonNull ProfileId profileId, @NonNull String groupName, @NonNull List<V1SharedGroupChange> changes) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteGroup(@NonNull ProfileId profileId, @NonNull String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetUserGroup(@NonNull ProfileId profileId, @NonNull UserId userId, @NonNull String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record CreateInvite(@NonNull ProfileId profileId, @NonNull String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetAvatar(@NonNull ProfileId profileId, @Nullable String uploadPath) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerImage(@NonNull ProfileId profileId, @Nullable String uploadPath) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerName(@NonNull ProfileId profileId, @NonNull String name) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerMotd(@NonNull ProfileId profileId, @NonNull String motd) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetGravatarFallback(@NonNull ProfileId profileId, @NonNull String fallback) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetInfiniteSignup(@NonNull ProfileId profileId, @Nullable String defaultGroupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetExternalAddress(@NonNull ProfileId profileId, @Nullable String domain, @Nullable Integer port) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetPluginEnabled(@NonNull ProfileId profileId, @NonNull String pluginName, boolean enabled) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetStorageBackend(@NonNull ProfileId profileId, @NonNull String storage) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record BeginTwoFactorSetup(@NonNull ProfileId profileId) implements SessionAction {}
    record ConfirmTwoFactorSetup(@NonNull ProfileId profileId, @NonNull String code) implements SessionAction {}
    record DisableTwoFactor(@NonNull ProfileId profileId, @NonNull String password, @NonNull String code) implements SessionAction {}
    record RevokeDevice(@NonNull ProfileId profileId, @NonNull ConnId connId) implements SessionAction {}
    record ChangePassword(@NonNull ProfileId profileId, @NonNull String oldPassword, @NonNull String newPassword, @Nullable String twoFactorCode) implements SessionAction {}
    record DeleteAccount(@NonNull ProfileId profileId, @NonNull String password, @Nullable String twoFactorCode) implements SessionAction {}
    record UploadFile(
            ProfileId profileId,
            String fileName,
            String mimeType,
            @Nullable String stagedPath,
            String reqId
    ) implements SessionAction {
        public UploadFile(ProfileId profileId, String fileName, @Nullable String stagedPath, String reqId) {
            this(profileId, fileName, "application/octet-stream", stagedPath, reqId);
        }

        @Override
        public boolean isQueueableOffline() { return true; }
    }
    record ReactMessage(@NonNull ProfileId profileId, @NonNull V1SharedMessageReference ref, @NonNull String reaction) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record MarkSeen(@NonNull ProfileId profileId, @NonNull V1SharedMessageReference ref) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetPublicSeen(@NonNull ProfileId profileId, boolean publicSeen) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record CreatePrivateRoom(
            @NonNull ProfileId profileId,
            @NonNull V1SharedRoomType type,
            @Nullable String name,
            @NonNull List<UserId> members,
            @NonNull String reqId
    ) implements SessionAction {}

    record InvitePrivateRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId, @NonNull List<UserId> userIds) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record LeavePrivateRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId, @NonNull UserId userId) implements SessionAction {}

    record ListUploads(@NonNull ProfileId profileId, @Nullable UserId targetUserId) implements SessionAction {}
    record DeleteUpload(@NonNull ProfileId profileId, @NonNull String path, @Nullable UserId targetUserId) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record TriggerContextOption(@NonNull ProfileId profileId, @NonNull V1SharedContextType context, @NonNull String option, @NonNull String targetValue) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SubmitWindowInput(@NonNull ProfileId profileId, @NonNull String windowId, @NonNull String inputId, @NonNull String value, @NonNull Map<String, String> allInputs) implements SessionAction {}

    record JoinRoom(@NonNull ProfileId profileId, @NonNull RoomId roomId) implements SessionAction {}
    record LeaveRoom(@NonNull ProfileId profileId) implements  SessionAction {}
}
