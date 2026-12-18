package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;
import java.util.List;
import java.util.Map;

import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedGroupChange;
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

    record Connect(ProfileId profileId) implements SessionAction {}
    record Login(ProfileId profileId, String email, String password) implements SessionAction {}
    record Signup(ProfileId profileId, String userName, String email, String password, @Nullable String inviteCode) implements SessionAction {}
    record SubmitTwoFactor(ProfileId profileId, String code) implements SessionAction {}
    record Logout(ProfileId profileId) implements SessionAction {}
    record DeleteProfile(ProfileId profileId) implements SessionAction {}

    record SendMessage(
            ProfileId profileId,
            RoomId roomId,
            String text,
            @Nullable String linkUrl,
            List<UserId> mentionedUserIds,
            @Nullable String attachmentFileName,
            @Nullable String attachmentBase64
    ) implements SessionAction {
        @Override
        public boolean isQueueableOffline() {
            return true;
        }
    }

    record EditMessage(ProfileId profileId, V1SharedMessageUpdate update) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteMessage(ProfileId profileId, RoomId roomId, int messageIdx) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record FetchMessageHistory(ProfileId profileId, RoomId roomId, @Nullable Integer segment) implements SessionAction {}

    record CreateRoom(ProfileId profileId, V1SharedRoomType type, String name, int position) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record RenameRoom(ProfileId profileId, RoomId roomId, String newName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteRoom(ProfileId profileId, RoomId roomId) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record RenameUser(ProfileId profileId, UserId userId, String newName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteUser(ProfileId profileId, UserId userId, boolean withVengeance) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerMute(ProfileId profileId, UserId userId, boolean muted) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record CreateGroup(ProfileId profileId, String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record UpdateGroupPermissions(ProfileId profileId, String groupName, List<V1SharedGroupChange> changes) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record DeleteGroup(ProfileId profileId, String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetUserGroup(ProfileId profileId, UserId userId, String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record CreateInvite(ProfileId profileId, String groupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    // --- Server & Profile Settings (Offline-Queueable) ---
    record SetAvatar(ProfileId profileId, @Nullable String uploadPath) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerImage(ProfileId profileId, @Nullable String uploadPath) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerName(ProfileId profileId, String name) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetServerMotd(ProfileId profileId, String motd) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetGravatarFallback(ProfileId profileId, String fallback) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetInfiniteSignup(ProfileId profileId, @Nullable String defaultGroupName) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetExternalAddress(ProfileId profileId, @Nullable String domain, @Nullable Integer port) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetPluginEnabled(ProfileId profileId, String pluginName, boolean enabled) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SetStorageBackend(ProfileId profileId, String storage) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record BeginTwoFactorSetup(ProfileId profileId) implements SessionAction {}
    record ConfirmTwoFactorSetup(ProfileId profileId, String code) implements SessionAction {}
    record DisableTwoFactor(ProfileId profileId, String password, String code) implements SessionAction {}
    record RevokeDevice(ProfileId profileId, ConnId connId) implements SessionAction {}
    record ChangePassword(ProfileId profileId, String oldPassword, String newPassword, @Nullable String twoFactorCode) implements SessionAction {}
    record DeleteAccount(ProfileId profileId, String password, @Nullable String twoFactorCode) implements SessionAction {}

    record UploadFile(ProfileId profileId, String fileName, String base64Data) implements SessionAction {
        @Override
        public boolean isQueueableOffline() {
            return true;
        }
    }

    record ListUploads(ProfileId profileId, @Nullable UserId targetUserId) implements SessionAction {}
    record DeleteUpload(ProfileId profileId, String path, @Nullable UserId targetUserId) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record TriggerContextOption(ProfileId profileId, V1SharedContextType context, String option, String targetValue) implements SessionAction {
        @Override public boolean isQueueableOffline() { return true; }
    }

    record SubmitWindowInput(ProfileId profileId, String windowId, String inputId, String value, Map<String, String> allInputs) implements SessionAction {}
}
