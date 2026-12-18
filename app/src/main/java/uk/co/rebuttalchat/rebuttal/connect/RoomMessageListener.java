package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import java.util.List;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.rebuttal.ProfileId;

public interface RoomMessageListener {
    void onRoomMessagesUpdated(
            @NotNull ProfileId profileId,
            @NotNull RoomId roomId,
            @NotNull List<V1SharedMessageReal> allCachedMessages,
            @Nullable Integer updatedSegment
    );
}