package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;

public final class ContextMenuHelper {
    private ContextMenuHelper() {}

    public static void showRoomMenu(
            @NonNull Context ctx,
            @NonNull View anchor,
            @Nullable ProfileId profileId,
            @Nullable V1SharedRoom room
    ) {
        if (profileId == null || room == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);
        PopupMenuBuilder menu = new PopupMenuBuilder(ctx, anchor);

        if (state.hasPerm("renameRoom")) {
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

        if (state.hasPerm("removeRoom")) {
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
            boolean isPrivate = room.owner() != null;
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
