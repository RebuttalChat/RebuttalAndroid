package uk.co.rebuttalchat.rebuttal.settings;


import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import uk.co.rebuttalchat.rebuttal.R;

public enum MessageSwipeAction {
    NONE(R.string.swipe_action_none),
    REPLY(R.string.swipe_action_reply),
    REACT(R.string.swipe_action_react),
    COPY_TEXT(R.string.swipe_action_copy_text),
    SHOW_TIMESTAMPS(R.string.swipe_action_show_timestamps),
    SHOW_TIME_SINCE(R.string.swipe_action_show_time_since);

    @StringRes
    private final int labelRes;

    MessageSwipeAction(@StringRes int labelRes) {
        this.labelRes = labelRes;
    }

    @StringRes
    public int labelRes() {
        return labelRes;
    }

    @NonNull
    public static MessageSwipeAction fromName(@NonNull String raw, @NonNull MessageSwipeAction fallback) {
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
