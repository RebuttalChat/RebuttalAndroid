package uk.co.rebuttalchat.rebuttal;

import androidx.annotation.Nullable;

import uk.co.rebuttalchat.java.protocol.UserId;

/**
 * @param userId
 * @param avatarUrlOverride For Webhook posts, they get to choose their own avatar
 * @param senderName Again, webhooks get to choose a name
 * @param content Message
 * @param timestampMs
 * @param isMention Was it to us?
 */
public record UnreadEntry(
        long idx,
        UserId userId,
        String avatarUrlOverride,
        String senderName,
        String content,
        @Nullable String mediaPreviewPath,
        long timestampMs,
        boolean isMention
) {}