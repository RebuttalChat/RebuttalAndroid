package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;

public record CachedRoom(@NonNull RoomId id, @NonNull String name, @NonNull V1SharedRoomType type, int position) {}
