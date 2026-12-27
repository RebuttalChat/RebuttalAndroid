package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;
import java.util.List;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedCustomWindow;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.rebuttal.ProfileId;

/**
 * Callbacks UI may listen for from Profiles
 */
public sealed interface SessionEvent {
    ProfileId profileId();

    record PhaseChanged(ProfileId profileId, ConnectionPhase phase, String statusDetail) implements SessionEvent {}
    record ConnectionError(ProfileId profileId, @Nullable String error, @Nullable Integer closeCode, @Nullable String closeReason) implements SessionEvent {}

    record StateUpdated(ProfileId profileId, SessionState state) implements SessionEvent {}
    record PendingActionsChanged(ProfileId profileId, List<PendingAction> pending) implements SessionEvent {}

    record InviteGenerated(ProfileId profileId, String inviteCode) implements SessionEvent {}
    record TwoFactorSetupReady(ProfileId profileId, String secret, String otpauthUri) implements SessionEvent {}
    record UploadsReady(ProfileId profileId, UserId ownerId, List<V1SharedUpload> uploads) implements SessionEvent {}
    record CustomWindowOpened(ProfileId profileId, V1SharedCustomWindow window) implements SessionEvent {}
    record CustomWindowClosed(ProfileId profileId, String windowId) implements SessionEvent {}
    record Notice(ProfileId profileId, String message, @Nullable String reqId) implements SessionEvent {}
    record UploadReceipt(ProfileId profileId, String reqId, @Nullable V1SharedUpload upload) implements SessionEvent {}
    record MessageReceipt(ProfileId profileId, String reqId, @Nullable V1SharedMessageReference ref) implements SessionEvent {}
    record PrivateRoomReceipt(ProfileId profileId, String reqId, @Nullable RoomId roomId) implements SessionEvent {}
}
