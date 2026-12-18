package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;

import java.util.List;

public record RoomDiff(@NonNull List<CachedRoom> added, @NonNull List<CachedRoom> removed) {}

