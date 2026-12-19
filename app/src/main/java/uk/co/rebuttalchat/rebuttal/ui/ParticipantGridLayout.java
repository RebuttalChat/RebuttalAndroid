package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

public final class ParticipantGridLayout extends ViewGroup {
    public ParticipantGridLayout(Context context) {
        super(context);
    }

    public ParticipantGridLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new MarginLayoutParams(getContext(), attrs);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams p) {
        return new MarginLayoutParams(p);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxWidth = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight());
        int maxHeight = Math.max(0, MeasureSpec.getSize(heightMeasureSpec) - getPaddingTop() - getPaddingBottom());

        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();

            int availChildW = Math.max(0, maxWidth - lp.leftMargin - lp.rightMargin);
            int childWSpec = lp.width > 0
                    ? MeasureSpec.makeMeasureSpec(Math.min(lp.width, availChildW), MeasureSpec.EXACTLY)
                    : MeasureSpec.makeMeasureSpec(availChildW, MeasureSpec.AT_MOST);

            int availChildH = Math.max(0, maxHeight - lp.topMargin - lp.bottomMargin);
            int childHSpec = lp.height > 0
                    ? MeasureSpec.makeMeasureSpec(Math.min(lp.height, availChildH), MeasureSpec.EXACTLY)
                    : MeasureSpec.makeMeasureSpec(availChildH, MeasureSpec.AT_MOST);

            child.measure(childWSpec, childHSpec);
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int availW = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
        int availH = Math.max(0, (b - t) - getPaddingTop() - getPaddingBottom());
        int childCount = getChildCount();

        // Work out how much height
        int totalH = 0;
        int curW = 0;
        int curH = 0;
        boolean rowHasItems = false;

        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int itemW = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            int itemH = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;

            if (rowHasItems && curW + itemW > availW) {
                totalH += curH;
                curW = 0;
                curH = 0;
            }
            curW += itemW;
            curH = Math.max(curH, itemH);
            rowHasItems = true;
        }
        if (rowHasItems) {
            totalH += curH;
        }

        // Split list into rows
        int y = getPaddingTop() + Math.max(0, (availH - totalH) / 2);
        int rowStart = 0;

        while (rowStart < childCount) {
            int rowW = 0;
            int rowH = 0;
            int rowEnd = rowStart;
            boolean hasVisible = false;

            while (rowEnd < childCount) {
                View child = getChildAt(rowEnd);
                if (child.getVisibility() == GONE) {
                    rowEnd++;
                    continue;
                }
                MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                int itemW = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                int itemH = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;

                if (hasVisible && rowW + itemW > availW) {
                    break;
                }
                rowW += itemW;
                rowH = Math.max(rowH, itemH);
                hasVisible = true;
                rowEnd++;
            }

            if (!hasVisible) {
                break;
            }

            int x = getPaddingLeft() + Math.max(0, (availW - rowW) / 2);
            for (int i = rowStart; i < rowEnd; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) {
                    continue;
                }
                MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();
                child.layout(
                        x + lp.leftMargin,
                        y + lp.topMargin,
                        x + lp.leftMargin + cw,
                        y + lp.topMargin + ch
                );
                x += cw + lp.leftMargin + lp.rightMargin;
            }

            y += rowH;
            rowStart = rowEnd;
        }
    }
}
