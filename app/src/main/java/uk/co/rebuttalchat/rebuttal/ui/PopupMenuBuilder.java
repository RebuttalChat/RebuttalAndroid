package uk.co.rebuttalchat.rebuttal.ui;


import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import uk.co.rebuttalchat.java.protocol.V1SharedContextMenu;
import uk.co.rebuttalchat.java.protocol.V1SharedContextType;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.DialogTextInputBinding;

public final class PopupMenuBuilder {
    private final PopupMenu menu;
    private final List<Runnable> actions = new ArrayList<>();

    public PopupMenuBuilder(@NonNull Context ctx, @NonNull View anchor) {
        this.menu = new PopupMenu(ctx, anchor);
    }

    public void add(@NonNull String title, @NonNull Runnable action) {
        int id = actions.size();
        actions.add(action);
        menu.getMenu().add(0, id, id, title);
    }

    public void appendPluginItems(
            @NonNull SessionState state,
            @Nullable List<V1SharedContextMenu> items,
            @NonNull V1SharedContextType contextType,
            @NonNull String value,
            @NonNull SessionRepository repo,
            @NonNull ProfileId profileId
    ) {
        if (items == null) {
            return;
        }
        for (V1SharedContextMenu item : items) {
            String perm = item.permissionRequired();
            if (perm != null && !perm.isEmpty() && !state.hasPerm(perm)) {
                continue;
            }
            add(item.label(), () ->
                    repo.dispatch(new SessionAction.TriggerContextOption(
                            profileId, contextType, item.option(), value)));
        }
    }

    public void showIfNotEmpty() {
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

    public static void promptTextInput(
            @NonNull Context ctx,
            @NonNull String title,
            @NonNull String hint,
            @Nullable String initialValue,
            @NonNull String positiveLabel,
            @NonNull Consumer<String> onConfirmed
    ) {
        DialogTextInputBinding b = DialogTextInputBinding.inflate(LayoutInflater.from(ctx));
        b.tilDialogInput.setHint(hint);
        b.etDialogInput.setText(initialValue);
        if (initialValue != null) {
            b.etDialogInput.setSelection(initialValue.length());
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(b.getRoot())
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(positiveLabel, (d, w) -> {
                    String val = b.etDialogInput.getText() != null
                            ? b.etDialogInput.getText().toString().trim()
                            : "";
                    if (!val.isEmpty()) {
                        onConfirmed.accept(val);
                    }
                })
                .show();
    }

    public static void confirmAction(
            @NonNull Context ctx,
            @NonNull String title,
            @NonNull String message,
            @NonNull String positiveLabel,
            @NonNull Runnable onConfirm
    ) {
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton(R.string.cancel, (d, w) -> d.dismiss())
                .setPositiveButton(positiveLabel, (d, w) -> onConfirm.run())
                .show();
    }
}
