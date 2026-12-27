package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageUpdate;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.SheetEmojiPickerBinding;
import uk.co.rebuttalchat.rebuttal.ui.PopupMenuBuilder;

public final class MessageContextMenuHelper {
    private MessageContextMenuHelper() {}

    public static void showMessageMenu(
            @NonNull Context ctx,
            @NonNull View anchor,
            @Nullable ProfileId profileId,
            @Nullable RoomId roomId,
            @Nullable V1SharedMessageReal msg,
            @Nullable Consumer<V1SharedMessageReal> onReplyRequested
    ) {
        if (profileId == null || roomId == null || msg == null) {
            return;
        }
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);
        PopupMenuBuilder menu = new PopupMenuBuilder(ctx, anchor);

        if (onReplyRequested != null) {
            menu.add(ctx.getString(R.string.reply_to_message), () -> onReplyRequested.accept(msg));
        }

        String text = msg.text();
        if (text != null && !text.isEmpty()) {
            menu.add(ctx.getString(R.string.copy_text), () -> {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Message", text));
                    Toast.makeText(ctx, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show();
                }
            });
        }

        V1SharedMessageReference ref = msg.ref();
        menu.add(ctx.getString(R.string.add_reaction), () ->
                showEmojiReactionPicker(ctx, repo, profileId, ref));

        String myReaction = (state.myUserId != null && msg.reacts() != null)
                ? msg.reacts().entries().get(state.myUserId)
                : null;
        if (myReaction != null && !myReaction.isEmpty()) {
            menu.add(ctx.getString(R.string.remove_reaction), () ->
                    repo.dispatch(new SessionAction.ReactMessage(profileId, ref, "")));
        }

        boolean isMine = state.myUserId != null && msg.userId() != null && state.myUserId.equals(msg.userId());
        if (isMine || state.hasPerm("changeMessage")) {
            menu.add(ctx.getString(R.string.edit_message), () ->
                    promptEditMessage(ctx, repo, profileId, msg));
        }

        if (isMine || state.hasPerm("removeMessage")) {
            menu.add(ctx.getString(R.string.delete_message), () ->
                    PopupMenuBuilder.confirmAction(
                            ctx,
                            ctx.getString(R.string.delete_message),
                            ctx.getString(R.string.delete_confirm),
                            ctx.getString(R.string.delete),
                            () -> repo.dispatch(new SessionAction.DeleteMessage(profileId, ref.roomId(), ref.idx()))
                    ));
        }

        if (state.contextMenus != null && state.contextMenus.message() != null) {
            String value = ref.roomId() + ":" + ref.idx();
            menu.appendPluginItems(state, state.contextMenus.message(), V1SharedContextType.MESSAGE, value, repo, profileId);
        }

        menu.showIfNotEmpty();
    }

    private static void promptEditMessage(
            @NonNull Context ctx,
            @NonNull SessionRepository repo,
            @NonNull ProfileId profileId,
            @NonNull V1SharedMessageReal msg
    ) {
        PopupMenuBuilder.promptTextInput(
                ctx,
                ctx.getString(R.string.edit_message),
                ctx.getString(R.string.edit_message),
                msg.text() != null ? msg.text() : "",
                ctx.getString(R.string.save),
                newText -> {
                    V1SharedMessageUpdate.Builder b = V1SharedMessageUpdate.builder(msg.ref()).text(newText);
                    if (msg.url() != null) {
                        b.url(msg.url());
                    }
                    if (msg.tags() != null) {
                        b.tags(msg.tags());
                    }
                    if (msg.attachment() != null) {
                        List<String> attachmentPaths = new ArrayList<>(msg.attachment().size());
                        for (V1SharedUpload upload : msg.attachment()) {
                            if (upload.path() != null && !upload.path().isEmpty()) {
                                attachmentPaths.add(upload.path());
                            }
                        }
                        b.attachment(attachmentPaths);
                    }
                    if (msg.reply() != null) {
                        b.reply(msg.reply());
                    }
                    repo.dispatch(new SessionAction.EditMessage(profileId, b.build()));
                }
        );
    }

    public static void showEmojiReactionPicker(
            @NonNull Context ctx,
            @NonNull SessionRepository repo,
            @NonNull ProfileId profileId,
            @NonNull V1SharedMessageReference ref
    ) {
        SheetEmojiPickerBinding b = SheetEmojiPickerBinding.inflate(LayoutInflater.from(ctx));
        BottomSheetDialog sheet = new BottomSheetDialog(ctx);

        b.emojiPickerView.setOnEmojiPickedListener(emojiViewItem -> {
            String emoji = emojiViewItem.getEmoji();
            if (emoji != null && !emoji.isEmpty()) {
                repo.dispatch(new SessionAction.ReactMessage(profileId, ref, emoji));
            }
            sheet.dismiss();
        });
        b.dragHandleEmoji.setOnClickListener(v -> sheet.dismiss());

        sheet.setContentView(b.getRoot());
        sheet.setOnShowListener(dialog -> {
            BottomSheetBehavior<?> behavior = sheet.getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
            behavior.setDraggable(false);
        });
        sheet.show();
    }
}
