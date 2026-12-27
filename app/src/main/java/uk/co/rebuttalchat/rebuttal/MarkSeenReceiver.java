package uk.co.rebuttalchat.rebuttal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.activities.MainActivity;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;

public final class MarkSeenReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !NotificationHelper.ACTION_MARK_SEEN.equals(intent.getAction())) {
            return;
        }
        String pidStr = intent.getStringExtra(MainActivity.EXTRA_PROFILE_ID);
        String ridStr = intent.getStringExtra(MainActivity.EXTRA_ROOM_ID);
        long idx = intent.getLongExtra(NotificationHelper.EXTRA_SEEN_IDX, -1L);
        if (pidStr == null || ridStr == null || idx < 0) {
            return;
        }
        try {
            ProfileId profileId = ProfileId.of(UUID.fromString(pidStr));
            RoomId roomId = RoomId.of(UUID.fromString(ridStr));
            SessionRepository.getInstance(context).markRoomViewedUpTo(profileId, roomId, idx);
        } catch (IllegalArgumentException ignored) {
        }
    }

}
