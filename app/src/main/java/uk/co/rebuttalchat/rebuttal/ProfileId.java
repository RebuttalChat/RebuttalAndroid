package uk.co.rebuttalchat.rebuttal;

import androidx.annotation.NonNull;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public record ProfileId(UUID value) implements Serializable {
    public ProfileId { Objects.requireNonNull(value, "value"); }
    public static ProfileId random() { return new ProfileId(UUID.randomUUID()); }
    public static ProfileId of(UUID raw) { return raw != null ? new ProfileId(raw) : null; }
    public static ProfileId parse(String raw) { return new ProfileId(UUID.fromString(raw)); }
    @NonNull
    @Override public String toString() { return value.toString(); }
}