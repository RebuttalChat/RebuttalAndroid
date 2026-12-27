package uk.co.rebuttalchat.rebuttal.ui.voice;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;


public final class ParticipantGridLayout extends ViewGroup {
    public static final class TileLayoutParams extends MarginLayoutParams {
        public float aspectRatio = 1.0f;

        public TileLayoutParams(int width, int height) {
            super(width, height);
        }

        public TileLayoutParams(Context c, AttributeSet attrs) {
            super(c, attrs);
        }

        public TileLayoutParams(LayoutParams source) {
            super(source);
            if (source instanceof TileLayoutParams tlp) {
                this.aspectRatio = tlp.aspectRatio;
            }
        }
    }

    private record PackingPlan(List<List<View>> rows, int tileHeightPx) {
    }

    public ParticipantGridLayout(Context context) {
        super(context);
    }

    public ParticipantGridLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams p) {
        return p instanceof TileLayoutParams;
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new TileLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new TileLayoutParams(getContext(), attrs);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams p) {
        return new TileLayoutParams(p);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int totalW = MeasureSpec.getSize(widthMeasureSpec);
        int totalH = MeasureSpec.getSize(heightMeasureSpec);
        int availW = Math.max(0, totalW - getPaddingLeft() - getPaddingRight());
        int availH = Math.max(0, totalH - getPaddingTop() - getPaddingBottom());

        PackingPlan plan = computeOptimalPacking(availW, availH);
        int h = plan.tileHeightPx;

        for (List<View> row : plan.rows) {
            for (View child : row) {
                TileLayoutParams lp = (TileLayoutParams) child.getLayoutParams();
                float aspect = lp.aspectRatio > 0f ? lp.aspectRatio : 1.0f;
                int w = Math.max(1, Math.round(h * aspect));
                child.measure(
                        MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(Math.max(1, h), MeasureSpec.EXACTLY)
                );
            }
        }

        setMeasuredDimension(totalW, totalH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int availW = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
        int availH = Math.max(0, (b - t) - getPaddingTop() - getPaddingBottom());

        PackingPlan plan = computeOptimalPacking(availW, availH);
        if (plan.rows.isEmpty()) {
            return;
        }

        int totalRowsH = 0;
        for (List<View> row : plan.rows) {
            int rowMarginH = 0;
            for (View child : row) {
                TileLayoutParams lp = (TileLayoutParams) child.getLayoutParams();
                rowMarginH = Math.max(rowMarginH, lp.topMargin + lp.bottomMargin);
            }
            totalRowsH += plan.tileHeightPx + rowMarginH;
        }

        int y = getPaddingTop() + Math.max(0, (availH - totalRowsH) / 2);
        for (List<View> row : plan.rows) {
            int rowW = 0;
            int rowMarginH = 0;
            for (View child : row) {
                TileLayoutParams lp = (TileLayoutParams) child.getLayoutParams();
                rowW += child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                rowMarginH = Math.max(rowMarginH, lp.topMargin + lp.bottomMargin);
            }

            int x = getPaddingLeft() + Math.max(0, (availW - rowW) / 2);
            for (View child : row) {
                TileLayoutParams lp = (TileLayoutParams) child.getLayoutParams();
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
            y += plan.tileHeightPx + rowMarginH;
        }
    }

    @NonNull
    private PackingPlan computeOptimalPacking(int availW, int availH) {
        List<View> visible = new ArrayList<>(getChildCount());
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                visible.add(child);
            }
        }
        int n = visible.size();
        if (n == 0 || availW <= 0 || availH <= 0) {
            return new PackingPlan(List.of(), 0);
        }

        List<List<View>> bestRows = List.of(visible);
        int bestHeight = 0;

        for (int rowCount = 1; rowCount <= n; rowCount++) {
            List<List<View>> candidateRows = partitionIntoRows(visible, rowCount);
            int totalVerticalMargins = 0;
            float maxHeightFloat = availH;

            for (List<View> row : candidateRows) {
                float aspectSum = 0f;
                int rowHorizontalMargins = 0;
                int rowVerticalMargin = 0;
                for (View child : row) {
                    TileLayoutParams lp = (TileLayoutParams) child.getLayoutParams();
                    float aspect = lp.aspectRatio > 0f ? lp.aspectRatio : 1.0f;
                    aspectSum += aspect;
                    rowHorizontalMargins += lp.leftMargin + lp.rightMargin;
                    rowVerticalMargin = Math.max(rowVerticalMargin, lp.topMargin + lp.bottomMargin);
                }
                totalVerticalMargins += rowVerticalMargin;
                float usableRowW = Math.max(1f, availW - rowHorizontalMargins);
                if (aspectSum > 0f) {
                    maxHeightFloat = Math.min(maxHeightFloat, usableRowW / aspectSum);
                }
            }

            float usableTotalH = Math.max(1f, availH - totalVerticalMargins);
            maxHeightFloat = Math.min(maxHeightFloat, usableTotalH / rowCount);
            int candidateH = Math.max(1, (int) Math.floor(maxHeightFloat));

            if (candidateH > bestHeight) {
                bestHeight = candidateH;
                bestRows = candidateRows;
            }
        }

        return new PackingPlan(bestRows, bestHeight);
    }

    @NonNull
    private static List<List<View>> partitionIntoRows(@NonNull List<View> items, int rowCount) {
        int n = items.size();
        if (rowCount >= n) {
            List<List<View>> singletons = new ArrayList<>(n);
            for (View v : items) {
                singletons.add(List.of(v));
            }
            return singletons;
        }
        if (rowCount <= 1) {
            return List.of(items);
        }

        float totalAspect = 0f;
        for (View v : items) {
            TileLayoutParams lp = (TileLayoutParams) v.getLayoutParams();
            totalAspect += (lp.aspectRatio > 0f ? lp.aspectRatio : 1.0f);
        }
        float targetRowAspect = totalAspect / rowCount;

        List<List<View>> rows = new ArrayList<>(rowCount);
        int idx = 0;
        for (int r = 0; r < rowCount; r++) {
            int remainingRows = rowCount - r;
            int remainingItems = n - idx;
            if (remainingRows == 1) {
                rows.add(new ArrayList<>(items.subList(idx, n)));
                break;
            }
            List<View> row = new ArrayList<>();
            float rowAspect = 0f;
            while (idx < n && (n - idx) > (remainingRows - 1)) {
                View v = items.get(idx);
                TileLayoutParams lp = (TileLayoutParams) v.getLayoutParams();
                float a = lp.aspectRatio > 0f ? lp.aspectRatio : 1.0f;
                if (!row.isEmpty() && Math.abs((rowAspect + a) - targetRowAspect) > Math.abs(rowAspect - targetRowAspect)) {
                    break;
                }
                row.add(v);
                rowAspect += a;
                idx++;
            }
            if (row.isEmpty() && idx < remainingItems + idx) {
                row.add(items.get(idx++));
            }
            rows.add(row);
        }
        return rows;
    }
}