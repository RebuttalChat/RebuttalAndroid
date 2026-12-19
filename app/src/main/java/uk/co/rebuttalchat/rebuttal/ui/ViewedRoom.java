package uk.co.rebuttalchat.rebuttal.ui;

import androidx.annotation.NonNull;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;

public record ViewedRoom(
        @NonNull SurfaceKind kind,
        @NonNull ProfileId profileId,
        @NonNull RoomId roomId
) {}