package uk.co.rebuttalchat.rebuttal.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextMenu;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageUpdate;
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

    public static void showMessageMenu(
            Context ctx,
            View anchor,
            ProfileId profileId,
            RoomId roomId,
            V1SharedMessageReal msg,
            @Nullable String resolvedImageUrl
    ) {
        if (profileId == null || roomId == null || msg == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);

        PopupMenu menu = new PopupMenu(ctx, anchor);
        List<Runnable> actions = new ArrayList<>();

        String text = msg.text();
        if (text != null && !text.isEmpty()) {
            addAction(menu, actions, ctx.getString(R.string.copy_text), () -> {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Message", text));
                    Toast.makeText(ctx, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (resolvedImageUrl != null && !resolvedImageUrl.isEmpty()) {
            addAction(menu, actions, ctx.getString(R.string.open_image_in_browser), () -> {
                try {
                    ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(resolvedImageUrl)));
                } catch (Exception ignored) {}
            });
        }

        boolean isMine = state.myUserId != null && msg.userId() != null && state.myUserId.equals(msg.userId());
        if (msg.idx() != null && (isMine || state.hasPerm("changeMessage"))) {
            addAction(menu, actions, ctx.getString(R.string.edit_message), () ->
                    promptEditMessage(ctx, repo, profileId, roomId, msg));
        }

        if (msg.idx() != null && (isMine || state.hasPerm("removeMessage"))) {
            addAction(menu, actions, ctx.getString(R.string.delete_message), () ->
                    confirmAction(ctx, ctx.getString(R.string.delete_message), ctx.getString(R.string.delete_confirm), ctx.getString(R.string.delete), () ->
                            repo.dispatch(new SessionAction.DeleteMessage(
                                    profileId, roomId, msg.idx()))));
        }

        if (msg.idx() != null && state.contextMenus != null && state.contextMenus.message() != null) {
            String value = roomId + ":" + msg.idx();
            appendPluginItems(menu, actions, state, state.contextMenus.message(),
                    V1SharedContextType.MESSAGE, value, repo, profileId);
        }

        if (actions.isEmpty()) {
            return;
        }
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id >= 0 && id < actions.size()) {
                actions.get(id).run();
                return true;
            }
            return false;
        });
        menu.show();
    }

    public static void showRoomMenu(
            Context ctx,
            View anchor,
            ProfileId profileId,
            V1SharedRoom room
    ) {
        if (profileId == null || room == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);

        PopupMenu menu = new PopupMenu(ctx, anchor);
        List<Runnable> actions = new ArrayList<>();

        if (state.hasPerm("renameRoom")) {
            addAction(menu, actions, ctx.getString(R.string.rename_room), () ->
                    promptTextInput(ctx, ctx.getString(R.string.rename_room), ctx.getString(R.string.room_name), room.name(), ctx.getString(R.string.save), newName ->
                            repo.dispatch(new SessionAction.RenameRoom(
                                    profileId, room.id(), newName))));
        }

        if (state.hasPerm("removeRoom")) {
            addAction(menu, actions, ctx.getString(R.string.delete_room), () ->
                    confirmAction(ctx, ctx.getString(R.string.delete_room),
                            ctx.getString(R.string.delete_room_confirm, room.name()), ctx.getString(R.string.delete), () ->
                                    repo.dispatch(new SessionAction.DeleteRoom(
                                            profileId, room.id()))));
        }


        if (state.contextMenus != null) {
            String value = room.id().toString();
            appendPluginItems(menu, actions, state, state.contextMenus.room(),
                    V1SharedContextType.ROOM, value, repo, profileId);

            if (room.type() == V1SharedRoomType.VOICE) {
                appendPluginItems(menu, actions, state, state.contextMenus.voiceRoom(),
                        V1SharedContextType.VOICE_ROOM, value, repo, profileId);
            } else {
                appendPluginItems(menu, actions, state, state.contextMenus.textRoom(),
                        V1SharedContextType.TEXT_ROOM, value, repo, profileId);
            }
        }

        if (actions.isEmpty()) {
            return;
        }
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id >= 0 && id < actions.size()) {
                actions.get(id).run();
                return true;
            }
            return false;
        });
        menu.show();
    }

    public static void showUserMenu(
            Context ctx,
            View anchor,
            ProfileId profileId,
            V1SharedUser user,
            @Nullable Runnable onMentionRequested
    ) {
        if (profileId == null || user == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);

        PopupMenu menu = new PopupMenu(ctx, anchor);
        List<Runnable> actions = new ArrayList<>();

        if (onMentionRequested != null) {
            addAction(menu, actions, ctx.getString(R.string.mention_user, user.name()), onMentionRequested);
        }

        boolean isMe = state.myUserId != null && state.myUserId.equals(user.id());
        if (isMe || state.hasPerm("renameUser")) {
            addAction(menu, actions, ctx.getString(R.string.rename_user), () ->
                    promptTextInput(ctx, ctx.getString(R.string.rename_user), ctx.getString(R.string.display_name), user.name(), ctx.getString(R.string.save), newName ->
                            repo.dispatch(new SessionAction.RenameUser(
                                    profileId, user.id(), newName))));
        }

        if (!isMe && state.hasPerm("removeUser")) {
            addAction(menu, actions, ctx.getString(R.string.delete_user), () ->
                    confirmAction(ctx, ctx.getString(R.string.delete_user),
                            ctx.getString(R.string.delete_user_confirm, user.name() ), ctx.getString(R.string.delete), () ->
                                    repo.dispatch(new SessionAction.DeleteUser(
                                            profileId, user.id(), false))));
        }

        if (state.contextMenus != null) {
            appendPluginItems(menu, actions, state, state.contextMenus.user(),
                    V1SharedContextType.USER, user.id().toString(), repo, profileId);
        }

        if (actions.isEmpty()) {
            return;
        }
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id >= 0 && id < actions.size()) {
                actions.get(id).run();
                return true;
            }
            return false;
        });
        menu.show();
    }

    private static void appendPluginItems(
            PopupMenu menu,
            List<Runnable> actions,
            SessionState state,
            @Nullable List<V1SharedContextMenu> items,
            V1SharedContextType contextType,
            String value,
            SessionRepository repo,
            ProfileId profileId
    ) {
        if (items == null) {
            return;
        }
        for (V1SharedContextMenu item : items) {
            String perm = item.permissionRequired();
            if (perm != null && !perm.isEmpty() && !state.hasPerm(perm)) {
                continue;
            }
            addAction(menu, actions, item.label(), () ->
                    repo.dispatch(new SessionAction.TriggerContextOption(
                            profileId, contextType, item.option(), value)));
        }
    }

    private static void addAction(PopupMenu menu, List<Runnable> actions, String title, Runnable action) {
        int id = actions.size();
        actions.add(action);
        menu.getMenu().add(0, id, id, title);
    }

    private static void promptEditMessage(
            Context ctx,
            SessionRepository repo,
            ProfileId profileId,
            RoomId roomId,
            V1SharedMessageReal msg
    ) {
        promptTextInput(ctx, ctx.getString(R.string.edit_message), ctx.getString(R.string.edit_message), msg.text() != null ? msg.text() : "", ctx.getString(R.string.save), newText -> {
            V1SharedMessageUpdate.Builder b = V1SharedMessageUpdate.builder(roomId, msg.idx())
                    .text(newText);
            if (msg.img() != null) {
                b.img(msg.img());
            }
            if (msg.url() != null) {
                b.url(msg.url());
            }
            if (msg.width() != null) {
                b.width(msg.width());
            }
            if (msg.height() != null) {
                b.height(msg.height());
            }
            if (msg.userId() != null) {
                b.userId(msg.userId());
            }
            if (msg.tags() != null) {
                b.tags(msg.tags());
            }
            if (msg.type() != null) {
                b.type(msg.type());
            }
            if (msg.userName() != null) {
                b.userName(msg.userName());
            }
            repo.dispatch(new SessionAction.EditMessage(profileId, b.build()));
        });

    }
    private interface OnTextConfirmed {
        void onConfirmed(String value);
    }
    private static void promptTextInput(
            Context ctx,
            String title,
            String hint,
            String initialValue,
            String positiveLabel,
            OnTextConfirmed callback
    ) {
        int padH = Math.round(20 * ctx.getResources().getDisplayMetrics().density);
        int padTop = Math.round(12 * ctx.getResources().getDisplayMetrics().density);
        FrameLayout wrapper = new FrameLayout(ctx);
        wrapper.setPadding(padH, padTop, padH, 0);
        TextInputLayout til = new TextInputLayout(ctx);
        til.setHint(hint);
        TextInputEditText et = new TextInputEditText(til.getContext());
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setText(initialValue);
        if (initialValue != null) {
            et.setSelection(initialValue.length());
        }
        til.addView(et);
        wrapper.addView(til);
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(wrapper)
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(positiveLabel, (d, w) -> {
                    String val = et.getText() != null ? et.getText().toString().trim() : "";
                    if (!val.isEmpty()) {
                        callback.onConfirmed(val);
                    }
                })
                .show();
    }
    private static void confirmAction(
            Context ctx,
            String title,
            String message,
            String positiveLabel,
            Runnable onConfirm
    ) {
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(positiveLabel, (d, w) -> onConfirm.run())
                .show();
    }
}