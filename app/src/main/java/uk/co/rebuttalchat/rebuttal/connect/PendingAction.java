package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;
public record PendingAction(
        String actionId,
        String description,
        SessionAction action,
        long createdAtMs,
        @Nullable String messageReqId
) {
    public PendingAction(String actionId, String description, SessionAction action, long createdAtMs) {
        this(actionId, description, action, createdAtMs, null);
    }
}
