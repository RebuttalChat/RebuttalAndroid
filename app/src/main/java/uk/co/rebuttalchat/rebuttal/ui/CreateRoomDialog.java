package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.DialogCreateRoomBinding;

public final class CreateRoomDialog {
    private CreateRoomDialog() {}

    public static void show(
            @NonNull Context ctx,
            @NonNull SessionRepository repo,
            @Nullable ProfileId profileId,
            boolean isPrivate,
            int nextPublicPosition
    ) {
        if (profileId == null) {
            return;
        }
        SessionState state = repo.getSessionState(profileId);
        DialogCreateRoomBinding b = DialogCreateRoomBinding.inflate(LayoutInflater.from(ctx));
        b.tilRoomName.setHint(isPrivate
                ? ctx.getString(R.string.private_room_name_optional)
                : ctx.getString(R.string.room_name));

        List<UserId> selectedMemberIds = new ArrayList<>();
        if (isPrivate && state != null) {
            List<V1SharedUser> candidates = new ArrayList<>();
            for (V1SharedUser u : state.users) {
                if (!u.id().equals(state.myUserId)) {
                    candidates.add(u);
                }
            }
            if (!candidates.isEmpty()) {
                b.tvSelectMembersLabel.setVisibility(View.VISIBLE);
                for (V1SharedUser u : candidates) {
                    MaterialCheckBox cb = new MaterialCheckBox(ctx);
                    cb.setText(u.name());
                    cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                        if (isChecked) {
                            selectedMemberIds.add(u.id());
                        } else {
                            selectedMemberIds.remove(u.id());
                        }
                    });
                    b.layoutMemberCheckboxes.addView(cb);
                }
            }
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(isPrivate ? R.string.create_private_room : R.string.create_room)
                .setView(b.getRoot())
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String rawName = b.etRoomName.getText() != null
                            ? b.etRoomName.getText().toString().trim()
                            : "";
                    V1SharedRoomType type = b.rbRoomVoice.isChecked()
                            ? V1SharedRoomType.VOICE
                            : V1SharedRoomType.TEXT;
                    if (isPrivate) {
                        String effectiveName = rawName.isEmpty() ? null : rawName;
                        repo.dispatch(new SessionAction.CreatePrivateRoom(
                                profileId,
                                type,
                                effectiveName,
                                selectedMemberIds,
                                UUID.randomUUID().toString()
                        ));
                    } else if (!rawName.isEmpty()) {
                        repo.dispatch(new SessionAction.CreateRoom(
                                profileId, type, rawName, nextPublicPosition));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
