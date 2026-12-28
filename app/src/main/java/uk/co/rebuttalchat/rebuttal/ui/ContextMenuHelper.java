package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.DialogManageMembersBinding;

public final class ContextMenuHelper {
    private ContextMenuHelper() {}

    public static void showRoomMenu(
            @NonNull Context ctx,
            @NonNull View anchor,
            @Nullable ProfileId profileId,
            @Nullable V1SharedRoom room
    ) {
        showRoomMenu(ctx, anchor, profileId, room, null);
    }

    public static void showRoomMenu(
            @NonNull Context ctx,
            @NonNull View anchor,
            @Nullable ProfileId profileId,
            @Nullable V1SharedRoom room,
            @Nullable Runnable onNotificationStateChanged
    ) {
        if (profileId == null || room == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);
        PopupMenuBuilder menu = new PopupMenuBuilder(ctx, anchor);

        menu.add(ctx.getString(R.string.room_notifications), () ->
                RoomNotificationsSheet.show(ctx, profileId, room, onNotificationStateChanged));

        UserId owner = room.ownerOrNull();
        boolean isPrivate = owner != null;
        boolean isOwner = isPrivate && state.myUserId != null && state.myUserId.equals(owner);
        boolean isMember = isPrivate && state.myUserId != null && (isOwner || room.members().contains(state.myUserId));

        if (isOwner || state.hasPerm("renameRoom")) {
            menu.add(ctx.getString(R.string.rename_room), () ->
                    PopupMenuBuilder.promptTextInput(
                            ctx,
                            ctx.getString(R.string.rename_room),
                            ctx.getString(R.string.room_name),
                            room.name(),
                            ctx.getString(R.string.save),
                            newName -> repo.dispatch(new SessionAction.RenameRoom(
                                    profileId, room.id(), newName, room.position()))
                    ));
        }

        if (isPrivate) {
            if (isMember) {
                menu.add(ctx.getString(R.string.manage_members), () ->
                        showManagePrivateRoomMembersDialog(ctx, repo, profileId, state, room, isOwner));
            }
            if (isMember && state.myUserId != null) {
                UserId myId = state.myUserId;
                menu.add(ctx.getString(R.string.leave_room), () ->
                        PopupMenuBuilder.confirmAction(
                                ctx,
                                ctx.getString(R.string.leave_room),
                                ctx.getString(R.string.leave_room_confirm, room.name()),
                                ctx.getString(R.string.leave_room),
                                () -> repo.dispatch(new SessionAction.LeavePrivateRoom(profileId, room.id(), myId))
                        ));
            }
        } else if (state.hasPerm("removeRoom")) {
            menu.add(ctx.getString(R.string.delete_room), () ->
                    PopupMenuBuilder.confirmAction(
                            ctx,
                            ctx.getString(R.string.delete_room),
                            ctx.getString(R.string.delete_room_confirm, room.name()),
                            ctx.getString(R.string.delete),
                            () -> repo.dispatch(new SessionAction.DeleteRoom(profileId, room.id()))
                    ));
        }

        if (state.contextMenus != null) {
            String value = room.id().toString();
            if (room.type() == V1SharedRoomType.VOICE) {
                menu.appendPluginItems(
                        state,
                        isPrivate ? state.contextMenus.privateVoiceRoom() : state.contextMenus.voiceRoom(),
                        isPrivate ? V1SharedContextType.PRIVATE_VOICE_ROOM : V1SharedContextType.VOICE_ROOM,
                        value,
                        repo,
                        profileId
                );
            } else {
                menu.appendPluginItems(
                        state,
                        isPrivate ? state.contextMenus.privateTextRoom() : state.contextMenus.textRoom(),
                        isPrivate ? V1SharedContextType.PRIVATE_TEXT_ROOM : V1SharedContextType.TEXT_ROOM,
                        value,
                        repo,
                        profileId
                );
            }
        }

        menu.showIfNotEmpty();
    }

    private static void showManagePrivateRoomMembersDialog(
            @NonNull Context ctx,
            @NonNull SessionRepository repo,
            @NonNull ProfileId profileId,
            @NonNull SessionState state,
            @NonNull V1SharedRoom room,
            boolean isOwner
    ) {
        DialogManageMembersBinding b = DialogManageMembersBinding.inflate(LayoutInflater.from(ctx));

        Set<UserId> currentMembers = new HashSet<>(room.members());
        UserId owner = room.ownerOrNull();
        if (owner != null) {
            currentMembers.add(owner);
        }

        Set<UserId> selectedUsers = new HashSet<>(currentMembers);
        List<V1SharedUser> candidates = new ArrayList<>();
        for (V1SharedUser u : state.users) {
            if (u.id().equals(owner)) {
                continue;
            }
            if (!isOwner && currentMembers.contains(u.id())) {
                continue;
            }
            candidates.add(u);
        }

        if (candidates.isEmpty()) {
            b.tvManageMembersEmpty.setVisibility(View.VISIBLE);
        } else {
            for (V1SharedUser u : candidates) {
                MaterialCheckBox cb = new MaterialCheckBox(ctx);
                cb.setText(u.name());
                cb.setChecked(currentMembers.contains(u.id()));
                cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    if (isChecked) {
                        selectedUsers.add(u.id());
                    } else {
                        selectedUsers.remove(u.id());
                    }
                });
                b.layoutManageMemberCheckboxes.addView(cb);
            }
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.manage_members)
                .setView(b.getRoot())
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(R.string.save, (d, w) -> {
                    List<UserId> toInvite = new ArrayList<>();
                    for (UserId uid : selectedUsers) {
                        if (!currentMembers.contains(uid)) {
                            toInvite.add(uid);
                        }
                    }
                    if (!toInvite.isEmpty()) {
                        repo.dispatch(new SessionAction.InvitePrivateRoom(profileId, room.id(), toInvite));
                    }
                    if (isOwner) {
                        for (UserId uid : currentMembers) {
                            if (!uid.equals(room.ownerOrNull()) && !selectedUsers.contains(uid)) {
                                repo.dispatch(new SessionAction.LeavePrivateRoom(profileId, room.id(), uid));
                            }
                        }
                    }
                })
                .show();
    }

    public static void showUserMenu(
            @NonNull Context ctx,
            @NonNull View anchor,
            @Nullable ProfileId profileId,
            @Nullable V1SharedUser user,
            @Nullable Runnable onMentionRequested
    ) {
        if (profileId == null || user == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);
        PopupMenuBuilder menu = new PopupMenuBuilder(ctx, anchor);

        if (onMentionRequested != null) {
            menu.add(ctx.getString(R.string.mention_user, user.name()), onMentionRequested);
        }

        boolean isMe = state.myUserId != null && state.myUserId.equals(user.id());
        if (!isMe && state.hasPerm("createPrivateRoom")) {
            menu.add(ctx.getString(R.string.direct_message), () ->
                    repo.dispatch(new SessionAction.CreatePrivateRoom(
                            profileId,
                            V1SharedRoomType.TEXT,
                            null,
                            List.of(user.id()),
                            UUID.randomUUID().toString()
                    )));
            menu.add(ctx.getString(R.string.direct_call), () ->
                    repo.dispatch(new SessionAction.CreatePrivateRoom(
                            profileId,
                            V1SharedRoomType.VOICE,
                            null,
                            List.of(user.id()),
                            UUID.randomUUID().toString()
                    )));
        }

        if (isMe || state.hasPerm("renameUser")) {
            menu.add(ctx.getString(R.string.rename_user), () ->
                    PopupMenuBuilder.promptTextInput(
                            ctx,
                            ctx.getString(R.string.rename_user),
                            ctx.getString(R.string.display_name),
                            user.name(),
                            ctx.getString(R.string.save),
                            newName -> repo.dispatch(new SessionAction.RenameUser(
                                    profileId, user.id(), newName))
                    ));
        }

        if (!isMe && state.hasPerm("removeUser")) {
            menu.add(ctx.getString(R.string.delete_user), () ->
                    PopupMenuBuilder.confirmAction(
                            ctx,
                            ctx.getString(R.string.delete_user),
                            ctx.getString(R.string.delete_user_confirm, user.name()),
                            ctx.getString(R.string.delete),
                            () -> repo.dispatch(new SessionAction.DeleteUser(profileId, user.id(), false))
                    ));
        }

        if (state.contextMenus != null) {
            menu.appendPluginItems(state, state.contextMenus.user(), V1SharedContextType.USER, user.id().toString(), repo, profileId);
        }

        menu.showIfNotEmpty();
    }
}
