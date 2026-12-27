package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import uk.co.rebuttalchat.java.protocol.V1SharedUpload;

public record PendingAttachmentItem(
        @Nullable String uploadReqId,
        @Nullable Uri localUri,
        @Nullable V1SharedUpload existingUpload,
        @NonNull String displayName
) {}