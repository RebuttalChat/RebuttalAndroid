package uk.co.rebuttalchat.rebuttal.connect;

public record PendingAction(
        String actionId,
        String description,
        SessionAction action,
        long createdAtMs
) {}