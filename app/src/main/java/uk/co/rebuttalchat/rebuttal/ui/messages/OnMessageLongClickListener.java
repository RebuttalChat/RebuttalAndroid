package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;

public interface OnMessageLongClickListener {
    void onMessageLongClicked(@NonNull View anchor, @NonNull V1SharedMessageReal msg, @Nullable String resolvedImageUrl);
}
