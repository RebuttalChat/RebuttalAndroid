package uk.co.rebuttalchat.rebuttal.ui.messages;

public record SegmentGap(long fromIdx, long toIdx) {
    public long missingCount() {
        return Math.max(1L, (toIdx - fromIdx) + 1);
    }
}
