package uk.co.rebuttalchat.rebuttal.ui.audio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.R;

import com.google.android.material.color.MaterialColors;

public final class WaveformView extends View {

    public interface OnScrubListener {
        void onScrub(float ratio);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final int accentColor;
    private float[] bars = AudioClipCache.fallbackWaveformBars(AudioClipCache.BAR_COUNT);
    private float progress = 0f;

    @Nullable
    private OnScrubListener scrubListener;

    public WaveformView(@NonNull Context context) {
        this(context, null);
    }

    public WaveformView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public WaveformView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        this.accentColor = MaterialColors.getColor(
                this, R.attr.colorPrimary, 0xFF6750A4);
        paint.setColor(accentColor);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setBars(@NonNull float[] bars) {
        this.bars = bars;
        invalidate();
    }

    public void setProgress(float progress) {
        this.progress = progress;
        invalidate();
    }

    public void setOnScrubListener(@Nullable OnScrubListener listener) {
        this.scrubListener = listener;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (getWidth() > 0 && scrubListener != null) {
                float ratio = Math.min(1f, Math.max(0f, event.getX() / (float) getWidth()));
                scrubListener.onScrub(ratio);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f || bars.length == 0) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        float minBarH = 3f * density;
        float padV = 2f * density;
        float step = w / bars.length;
        float barW = Math.max(2f * density, step * 0.62f);
        float radius = barW / 2f;

        for (int i = 0; i < bars.length; i++) {
            float barH = Math.max(minBarH, bars[i] * (h - padV * 2f));
            float left = i * step + (step - barW) / 2f;
            float top = (h - barH) / 2f;
            boolean played = ((i + 0.5f) / bars.length) <= progress;
            paint.setColor(accentColor);
            paint.setAlpha(played ? 255 : 90);
            barRect.set(left, top, left + barW, top + barH);
            canvas.drawRoundRect(barRect, radius, radius, paint);
        }
    }
}
