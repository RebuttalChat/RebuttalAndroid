package uk.co.rebuttalchat.rebuttal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.core.app.RemoteInput;

import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.activities.MainActivity;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;

public final class DirectReplyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, @Nullable Intent intent) {
        if (context == null || intent == null || !NotificationHelper.ACTION_DIRECT_REPLY.equals(intent.getAction())) {
            return;
        }
        Bundle remoteInput = RemoteInput.getResultsFromIntent(intent);
        if (remoteInput == null) {
            return;
        }
        CharSequence rawReply = remoteInput.getCharSequence(NotificationHelper.KEY_TEXT_REPLY);
        String replyText = rawReply != null ? rawReply.toString().trim() : "";
        if (replyText.isEmpty()) {
            return;
        }

        String pidStr = intent.getStringExtra(MainActivity.EXTRA_PROFILE_ID);
        String ridStr = intent.getStringExtra(MainActivity.EXTRA_ROOM_ID);
        String roomName = intent.getStringExtra(NotificationHelper.EXTRA_ROOM_NAME);
        long seenIdx = intent.getLongExtra(NotificationHelper.EXTRA_SEEN_IDX, -1L);
        if (pidStr == null || ridStr == null) {
            return;
        }

        try {
            ProfileId profileId = ProfileId.of(UUID.fromString(pidStr));
            RoomId roomId = RoomId.of(UUID.fromString(ridStr));
            SessionRepository repo = SessionRepository.getInstance(context);
            SessionState state = repo.getSessionState(profileId);
            if (!state.hasPerm("sendMessage")) {
                return;
            }

            repo.dispatch(new SessionAction.SendMessage(
                    profileId,
                    roomId,
                    replyText,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    UUID.randomUUID().toString()
            ));

            if (seenIdx >= 0L) {
                repo.markRoomViewedUpTo(profileId, roomId, seenIdx);
            }

            Profile profile = repo.findProfile(profileId);
            if (profile != null) {
                NotificationHelper.acknowledgeDirectReply(
                        context,
                        profile,
                        roomId,
                        roomName != null ? roomName : "",
                        replyText
                );
            }
        } catch (IllegalArgumentException ignored) {
        }
    }
}
