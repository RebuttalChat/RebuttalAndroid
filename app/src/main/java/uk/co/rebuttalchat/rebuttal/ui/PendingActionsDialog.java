package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.PendingAction;
import uk.co.rebuttalchat.rebuttal.connect.PendingActionOutbox;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;

public final class PendingActionsDialog {
    private PendingActionsDialog() {}

    public static void show(
            @NonNull Context ctx,
            @NonNull SessionRepository repo,
            @Nullable ProfileId profileId,
            @NonNull Runnable onQueueChanged
    ) {
        if (profileId == null) {
            return;
        }
        PendingActionOutbox outbox = repo.getOutbox();
        List<PendingAction> items = outbox.listForProfile(profileId);
        if (items.isEmpty()) {
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.pending_actions_title)
                    .setMessage(R.string.pending_actions_empty_message)
                    .setPositiveButton(R.string.close, null)
                    .show();
            return;
        }

        CharSequence[] labels = new CharSequence[items.size()];
        for (int i = 0; i < items.size(); i++) {
            labels[i] = ctx.getString(R.string.pending_action_row, items.get(i).description());
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(ctx.getString(R.string.pending_actions_count_title, items.size()))
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < items.size()) {
                        outbox.removeAction(profileId, items.get(which).actionId());
                        onQueueChanged.run();
                        if (outbox.getCount(profileId) > 0) {
                            show(ctx, repo, profileId, onQueueChanged);
                        }
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
