package uk.co.rebuttalchat.rebuttal.ui.messages;
import androidx.annotation.NonNull;

import java.util.List;

import uk.co.rebuttalchat.java.protocol.UserId;

public record SeenStrip(long afterIdx, @NonNull List<UserId> userIds) {}