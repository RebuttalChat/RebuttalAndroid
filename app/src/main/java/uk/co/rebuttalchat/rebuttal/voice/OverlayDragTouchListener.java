package uk.co.rebuttalchat.rebuttal.voice;

import android.content.Context;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

import androidx.annotation.NonNull;

public final class OverlayDragTouchListener implements View.OnTouchListener {

    private final WindowManager windowManager;
    private final WindowManager.LayoutParams layoutParams;
    private final View rootContainer;
    private final Handler handler;
    private final int touchSlop;
    private final long longPressMs;
    private final Runnable onLongPress;

    private int initialX;
    private int initialY;
    private float initialTouchX;
    private float initialTouchY;
    private boolean moved;

    private final Runnable longPressTask = new Runnable() {
        @Override
        public void run() {
            if (!moved) {
                onLongPress.run();
            }
        }
    };

    public OverlayDragTouchListener(
            @NonNull Context context,
            @NonNull WindowManager windowManager,
            @NonNull WindowManager.LayoutParams layoutParams,
            @NonNull View rootContainer,
            @NonNull Handler handler,
            @NonNull Runnable onLongPress
    ) {
        this.windowManager = windowManager;
        this.layoutParams = layoutParams;
        this.rootContainer = rootContainer;
        this.handler = handler;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.longPressMs = ViewConfiguration.getLongPressTimeout();
        this.onLongPress = onLongPress;
    }

    @Override
    public boolean onTouch(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x;
                initialY = layoutParams.y;
                initialTouchX = event.getRawX();
                initialTouchY = event.getRawY();
                moved = false;
                handler.removeCallbacks(longPressTask);
                handler.postDelayed(longPressTask, longPressMs);
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                int dx = Math.round(event.getRawX() - initialTouchX);
                int dy = Math.round(event.getRawY() - initialTouchY);
                if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                    moved = true;
                    handler.removeCallbacks(longPressTask);
                }
                layoutParams.x = initialX + dx;
                layoutParams.y = initialY + dy;
                if (rootContainer.isAttachedToWindow()) {
                    windowManager.updateViewLayout(rootContainer, layoutParams);
                }
                return true;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressTask);
                return true;
            }
            default -> {
                return false;
            }
        }
    }
}
