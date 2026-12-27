package uk.co.rebuttalchat.rebuttal.ui;

import androidx.annotation.NonNull;

import uk.co.rebuttalchat.rebuttal.connect.CachedRoom;
import uk.co.rebuttalchat.rebuttal.connect.Profile;

public sealed interface ShareTargetRow
        permits ShareTargetRow.ProfileHeader, ShareTargetRow.RoomTarget, ShareTargetRow.InfoNote {

    record ProfileHeader(@NonNull Profile profile, @NonNull String label, boolean loading) implements ShareTargetRow {}

    record RoomTarget(@NonNull Profile profile, @NonNull CachedRoom room) implements ShareTargetRow {}

    record InfoNote(@NonNull String text) implements ShareTargetRow {}
}