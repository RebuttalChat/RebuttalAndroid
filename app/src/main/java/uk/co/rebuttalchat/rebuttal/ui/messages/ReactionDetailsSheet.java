package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Collections;
import java.util.Map;
import java.util.function.Function;

import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ItemReactionDetailBinding;
import uk.co.rebuttalchat.rebuttal.databinding.SheetReactionDetailsBinding;

final class ReactionDetailsSheet {
    private ReactionDetailsSheet() {}

    static void show(
            @NonNull Context ctx,
            @NonNull V1SharedMessageReal msg,
            @Nullable SessionState sessionState,
            @NonNull Function<UserId, String> avatarUrlResolver
    ) {
        Map<UserId, String> entries = (msg.reacts() != null) ? msg.reacts().entries() : Collections.emptyMap();
        if (entries.isEmpty()) {
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(ctx);
        SheetReactionDetailsBinding sheetBinding = SheetReactionDetailsBinding.inflate(inflater);
        sheetBinding.tvReactionsSheetHeader.setText(ctx.getString(R.string.reactions_header, entries.size()));

        for (Map.Entry<UserId, String> entry : entries.entrySet()) {
            UserId uid = entry.getKey();
            String emoji = entry.getValue();
            if (emoji == null || emoji.isEmpty()) {
                continue;
            }
            ItemReactionDetailBinding rowBinding =
                    ItemReactionDetailBinding.inflate(inflater, sheetBinding.layoutReactionList, false);
            bindAvatar(rowBinding.ivReactorAvatar, avatarUrlResolver.apply(uid));
            rowBinding.tvReactorName.setText(sessionState != null ? sessionState.findUserName(uid) : uid.toString());
            rowBinding.tvReactorEmoji.setText(emoji);
            sheetBinding.layoutReactionList.addView(rowBinding.getRoot());
        }

        BottomSheetDialog sheet = new BottomSheetDialog(ctx);
        sheet.setContentView(sheetBinding.getRoot());
        sheet.show();
    }

    private static void bindAvatar(@NonNull ImageView target, @Nullable String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(target)
                    .load(url)
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .into(target);
        } else {
            target.setImageResource(R.drawable.ic_launcher_foreground);
        }
    }
}
