package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.content.Context;
import android.graphics.Canvas;
import android.view.HapticFeedbackConstants;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.function.BiConsumer;

import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.MessageSwipeAction;

public final class MessageSwipeCallback extends ItemTouchHelper.SimpleCallback {
    private final ClientPreferences prefs;
    private final MessageAdapter adapter;
    private final BiConsumer<MessageSwipeAction, V1SharedMessageReal> onAction;
    private final float triggerDistancePx;
    private final float maxPeekDistancePx;

    private boolean swipeTriggered = false;
    private int activeSwipeDirection = 0;
    @Nullable
    private RecyclerView.ViewHolder activeHolder = null;

    public MessageSwipeCallback(
            @NonNull Context ctx,
            @NonNull MessageAdapter adapter,
            @NonNull BiConsumer<MessageSwipeAction, V1SharedMessageReal> onAction
    ) {
        super(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT);
        float density = ctx.getResources().getDisplayMetrics().density;
        this.prefs = new ClientPreferences(ctx);
        this.adapter = adapter;
        this.onAction = onAction;
        this.triggerDistancePx = 56f * density;
        this.maxPeekDistancePx = 76f * density;
    }

    @Override
    public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
        int pos = viewHolder.getBindingAdapterPosition();
        if (adapter.getMessageAtDisplayPosition(pos) == null) {
            return 0;
        }
        int dirs = 0;
        if (prefs.getSwipeMessageLeft() != MessageSwipeAction.NONE) {
            dirs |= ItemTouchHelper.LEFT;
        }
        if (prefs.getSwipeMessageRight() != MessageSwipeAction.NONE) {
            dirs |= ItemTouchHelper.RIGHT;
        }
        return dirs;
    }

    @Override
    public boolean onMove(
            @NonNull RecyclerView recyclerView,
            @NonNull RecyclerView.ViewHolder viewHolder,
            @NonNull RecyclerView.ViewHolder target
    ) {
        return false;
    }

    @Override
    public float getSwipeThreshold(@NonNull RecyclerView.ViewHolder viewHolder) {
        return 2.0f;
    }

    @Override
    public float getSwipeEscapeVelocity(float defaultValue) {
        return Float.MAX_VALUE;
    }

    @Override
    public float getSwipeVelocityThreshold(float defaultValue) {
        return Float.MAX_VALUE;
    }

    @Override
    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
    }

    @Override
    public void onChildDraw(
            @NonNull Canvas c,
            @NonNull RecyclerView recyclerView,
            @NonNull RecyclerView.ViewHolder viewHolder,
            float dX,
            float dY,
            int actionState,
            boolean isCurrentlyActive
    ) {
        if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
            return;
        }

        if (isCurrentlyActive && activeHolder != viewHolder) {
            activeHolder = viewHolder;
            swipeTriggered = false;
            activeSwipeDirection = 0;
        }

        float absDx = Math.abs(dX);
        float clampedDx = Math.signum(dX) * Math.min(absDx, maxPeekDistancePx);

        if (isCurrentlyActive) {
            if (absDx >= triggerDistancePx && !swipeTriggered) {
                swipeTriggered = true;
                activeSwipeDirection = dX < 0 ? ItemTouchHelper.LEFT : ItemTouchHelper.RIGHT;
                viewHolder.itemView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } else if (absDx < triggerDistancePx * 0.85f && swipeTriggered) {
                swipeTriggered = false;
                activeSwipeDirection = 0;
            }
        }

        viewHolder.itemView.setTranslationX(clampedDx);
    }

    @Override
    public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
        super.clearView(recyclerView, viewHolder);
        viewHolder.itemView.setTranslationX(0f);

        if (activeHolder == viewHolder && swipeTriggered && activeSwipeDirection != 0) {
            int pos = viewHolder.getBindingAdapterPosition();
            V1SharedMessageReal msg = adapter.getMessageAtDisplayPosition(pos);
            if (msg != null) {
                MessageSwipeAction action = (activeSwipeDirection == ItemTouchHelper.LEFT)
                        ? prefs.getSwipeMessageLeft()
                        : prefs.getSwipeMessageRight();
                onAction.accept(action, msg);
            }
        }
        if (activeHolder == viewHolder) {
            activeHolder = null;
            swipeTriggered = false;
            activeSwipeDirection = 0;
        }
    }
}