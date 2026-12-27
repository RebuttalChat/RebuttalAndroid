package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.animation.ValueAnimator;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageBubbleBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageClassicBinding;

final class MessageViewHolders {
    private MessageViewHolders() {}

    static final class GapVH extends RecyclerView.ViewHolder {
        final TextView tv;

        GapVH(@NonNull TextView tv) {
            super(tv);
            this.tv = tv;
        }
    }

    static abstract class MessageVH extends RecyclerView.ViewHolder {
        @Nullable
        ValueAnimator highlightAnimator;

        MessageVH(@NonNull View itemView) {
            super(itemView);
        }
    }

    static final class BubbleVH extends MessageVH {
        final ItemMessageBubbleBinding b;

        BubbleVH(@NonNull ItemMessageBubbleBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }

    static final class ClassicVH extends MessageVH {
        final ItemMessageClassicBinding b;

        ClassicVH(@NonNull ItemMessageClassicBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }

    static final class SeenVH extends RecyclerView.ViewHolder {
        final LinearLayout container;

        SeenVH(@NonNull LinearLayout container) {
            super(container);
            this.container = container;
        }
    }
}
