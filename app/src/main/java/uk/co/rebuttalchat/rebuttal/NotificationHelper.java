package uk.co.rebuttalchat.rebuttal;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import com.bumptech.glide.Glide;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.rebuttal.activities.BubbleChatActivity;
import uk.co.rebuttalchat.rebuttal.activities.MainActivity;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;

public final class NotificationHelper {
    public static final String CHANNEL_SERVICE = "rebuttal_connection_service";
    public static final String CHANNEL_ACTIVE_CALL = "rebuttal_active_call_v2";
    public static final String ACTION_MARK_SEEN = "uk.co.rebuttalchat.ACTION_MARK_SEEN";
    public static final String ACTION_DIRECT_REPLY = "uk.co.rebuttalchat.ACTION_DIRECT_REPLY";
    public static final String KEY_TEXT_REPLY = "key_text_reply";
    public static final String EXTRA_SEEN_IDX = "extra_seen_idx";
    public static final String EXTRA_ROOM_NAME = "extra_room_name";
    public static final int SERVICE_NOTIF_ID = 1001;
    public static final int ACTIVE_CALL_NOTIF_ID = 1002;

    public enum RoomNotifMode {
        LATEST_MESSAGE,
        COUNT_ONLY
    }

    private NotificationHelper() {
    }

    public static void ensureBaseChannels(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }

        NotificationChannel activeCall = new NotificationChannel(
                CHANNEL_ACTIVE_CALL,
                "Active Voice Call",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        activeCall.setDescription("In a Voice Call");
        activeCall.setSound(null, null);
        activeCall.enableVibration(false);
        activeCall.setShowBadge(false);
        nm.createNotificationChannel(activeCall);
    }

    public static void updateActiveCallNotification(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            int participantCount,
            boolean micEnabled,
            boolean serverMuted,
            boolean camEnabled
    ) {
        ensureBaseChannels(ctx);

        String serverName = (profile.serverName != null && !profile.serverName.isEmpty())
                ? profile.serverName
                : profile.authority;
        String countLabel = ctx.getResources().getQuantityString(
                R.plurals.voice_participant_count,
                participantCount,
                participantCount
        );

        String title = (!roomName.isEmpty()) ? roomName : "Voice Call";
        String body = serverName + " : " + countLabel;

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, CHANNEL_ACTIVE_CALL)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(title)
                .setContentText(body)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setColor(0xFF2E7D32)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(buildOpenRoomPendingIntent(ctx, profile, roomId));
        /* Attach actions for call */
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        /* Mic */
        Intent micIntent = new Intent(ctx, RebuttalConnectionService.class)
                .setAction(RebuttalConnectionService.ACTION_VOICE_TOGGLE_MIC);
        PendingIntent micPi = PendingIntent.getService(ctx, 2001, micIntent, piFlags);
        String micLabel = serverMuted
                ? ctx.getString(R.string.server_muted)
                : (micEnabled ? ctx.getString(R.string.mute) : ctx.getString(R.string.unmute));
        int micIcon = (micEnabled && !serverMuted) ? R.drawable.ic_mic_on : R.drawable.ic_mic_off;
        builder.addAction(micIcon, micLabel, micPi);
        /* Camera */
        Intent camIntent = new Intent(ctx, RebuttalConnectionService.class)
                .setAction(RebuttalConnectionService.ACTION_VOICE_TOGGLE_CAM);
        PendingIntent camPi = PendingIntent.getService(ctx, 2002, camIntent, piFlags);
        String camLabel = camEnabled
                ? ctx.getString(R.string.cam_on)
                : ctx.getString(R.string.cam_off);
        int camIcon = camEnabled ? R.drawable.ic_cam_on : R.drawable.ic_cam_off;
        builder.addAction(camIcon, camLabel, camPi);
        /* Leave */
        Intent leaveIntent = new Intent(ctx, RebuttalConnectionService.class)
                .setAction(RebuttalConnectionService.ACTION_VOICE_LEAVE);
        PendingIntent leavePi = PendingIntent.getService(ctx, 2003, leaveIntent, piFlags);
        builder.addAction(R.drawable.ic_leave_call, ctx.getString(R.string.leave), leavePi);

        safeNotify(ctx, ACTIVE_CALL_NOTIF_ID, builder.build());
    }

    public static void cancelActiveCallNotification(Context ctx) {
        NotificationManagerCompat.from(ctx).cancel(ACTIVE_CALL_NOTIF_ID);
    }

    public static String roomLatestChannelId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return "rebuttal_room_latest_" + profile.profileId + "_" + roomId;
    }

    public static String roomPingsChannelId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return "rebuttal_room_pings_" + profile.profileId + "_" + roomId;
    }

    public static String roomReactsChannelId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return "rebuttal_room_reacts_" + profile.profileId + "_" + roomId;
    }

    public static String voiceRoomChannelId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return "rebuttal_voice_started_" + profile.profileId + "_" + roomId;
    }

    public static int roomLatestNotifId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return (profile.profileId + ":" + roomId + ":latest").hashCode();
    }

    public static int roomPingsNotifId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return (profile.profileId + ":" + roomId + ":pings").hashCode();
    }

    public static int roomReactsNotifId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return (profile.profileId + ":" + roomId + ":reacts").hashCode();
    }

    private static String ensureServerChannelGroup(NotificationManager nm, @NonNull Profile profile) {
        String groupId = "rebuttal_server_" + profile.profileId;
        String serverName = profile.serverName != null ? profile.serverName : profile.authority;
        nm.createNotificationChannelGroup(new NotificationChannelGroup(groupId, serverName));
        return groupId;
    }

    public static String ensureRoomLatestChannel(
            Context context, @NonNull Profile profile, @NonNull RoomId roomId, @NonNull String roomName) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        String channelId = roomLatestChannelId(profile, roomId);
        if (nm == null) {
            return channelId;
        }

        String groupId = ensureServerChannelGroup(nm, profile);
        NotificationChannel channel = new NotificationChannel(
                channelId,
                roomName + " - Latest",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setGroup(groupId);
        channel.setDescription("Latest message and chat bubble for " + roomName);
        nm.createNotificationChannel(channel);
        return channelId;
    }

    public static void openRoomNotificationSettings(
            @NonNull Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            boolean isVoiceRoom
    ) {
        String channelId = isVoiceRoom
                ? ensureVoiceRoomChannel(ctx, profile, roomId, roomName)
                : ensureRoomLatestChannel(ctx, profile, roomId, roomName);

        Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
        } catch (Exception ignored) {
            Intent fallback = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(fallback);
            } catch (Exception ignored2) {
            }
        }
    }

    public static String ensureRoomReactsChannel(
            Context context, @NonNull Profile profile, @NonNull RoomId roomId, @NonNull String roomName) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        String channelId = roomReactsChannelId(profile, roomId);
        if (nm == null) {
            return channelId;
        }

        String groupId = ensureServerChannelGroup(nm, profile);
        NotificationChannel channel = new NotificationChannel(
                channelId,
                roomName + " - Reactions",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setGroup(groupId);
        channel.setDescription("Message reactions in " + roomName);
        nm.createNotificationChannel(channel);
        return channelId;
    }

    public static String ensureRoomPingsChannel(
            Context context, @NonNull Profile profile, @NonNull RoomId roomId, @NonNull String roomName) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        String channelId = roomPingsChannelId(profile, roomId);
        if (nm == null) {
            return channelId;
        }

        String groupId = ensureServerChannelGroup(nm, profile);
        NotificationChannel channel = new NotificationChannel(
                channelId,
                roomName + " - Pings",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setGroup(groupId);
        channel.setDescription("Mentions and pings in " + roomName);
        nm.createNotificationChannel(channel);
        return channelId;
    }

    public static String ensureVoiceRoomChannel(
            Context context, @NonNull Profile profile, @NonNull RoomId roomId, @NonNull String roomName) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        String channelId = voiceRoomChannelId(profile, roomId);
        if (nm == null) {
            return channelId;
        }

        String groupId = ensureServerChannelGroup(nm, profile);
        NotificationChannel channel = new NotificationChannel(
                channelId,
                roomName + " - Voice Started",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setGroup(groupId);
        channel.setDescription("Voice chat started in " + roomName);
        nm.createNotificationChannel(channel);
        return channelId;
    }

    public static String roomShortcutId(@NonNull Profile profile, @NonNull RoomId roomId) {
        return "bubble_" + profile.profileId + "_" + roomId;
    }

    private static IconCompat buildBubbleIcon(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            Bitmap avatarBitmap
    ) {
        try {
            Bitmap source = avatarBitmap;
            if (source == null) {
                Drawable d = ContextCompat.getDrawable(ctx, R.drawable.ic_notification_generic);
                if (d != null) {
                    int size = 128;
                    source = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(source);
                    d.setBounds(0, 0, size, size);
                    d.draw(canvas);
                }
            }
            if (source != null) {
                int outSize = 144;
                int inset = 24;
                Bitmap adaptive = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(adaptive);
                Rect dest = new Rect(inset, inset, outSize - inset, outSize - inset);
                canvas.drawBitmap(source, null, dest, new Paint(Paint.FILTER_BITMAP_FLAG));
                String safeName = "bubble_" + (profile.profileId + "_" + roomId).hashCode() + ".png";
                File outFile = new File(ctx.getCacheDir(), safeName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    adaptive.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
                Uri contentUri = FileProvider.getUriForFile(
                        ctx,
                        ctx.getPackageName() + ".fileprovider",
                        outFile
                );
                return IconCompat.createWithAdaptiveBitmapContentUri(contentUri);
            }
        } catch (Exception ignored) {
        }
        if (avatarBitmap != null) {
            return IconCompat.createWithAdaptiveBitmap(avatarBitmap);
        }
        return IconCompat.createWithResource(ctx, R.drawable.ic_notification_generic);
    }
    public static void notifyRoomLatest(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            @NonNull UnreadEntry latest,
            int unreadCount,
            RoomNotifMode mode
    ) {
        try {
            notifyRoomLatestInternal(ctx, profile, roomId, roomName, latest, unreadCount, mode);
        } catch (Throwable t) {
            Log.e("Notif", "failed", t);
        }
    }

    private static void notifyRoomLatestInternal(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            @NonNull UnreadEntry latest,
            int unreadCount,
            RoomNotifMode mode
    ) {
        String channelId = ensureRoomLatestChannel(ctx, profile, roomId, roomName);
    int notifId = roomLatestNotifId(profile, roomId);
        PendingIntent pi = buildOpenRoomPendingIntent(ctx, profile, roomId);

        Bitmap latestAvatar = loadAvatarBitmap(
                ctx, profile, latest.userId(), latest.avatarUrlOverride());
        IconCompat bubbleIcon = buildBubbleIcon(ctx, profile, roomId, latestAvatar);
        publishRoomShortcut(ctx, profile, roomId, roomName, bubbleIcon);

        Person me = new Person.Builder().setKey("me").setName("You").build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(me)
                .setConversationTitle(roomName)
                .setGroupConversation(true);

        String summaryText;
        if (mode == RoomNotifMode.COUNT_ONLY) {
            summaryText = unreadCount <= 1 ? "1 new message" : (unreadCount + " new messages");
            style.addMessage(
                    summaryText,
                    latest.timestampMs(),
                    new Person.Builder().setKey(roomId.toString()).setName(roomName).build()
            );
        } else {
            summaryText = latest.senderName() + ": " + latest.content();
            Person.Builder senderBuilder = new Person.Builder().setName(latest.senderName());
            senderBuilder.setKey(latest.userId() != null ? latest.userId().toString() : latest.senderName());
            if (latestAvatar != null) {
                senderBuilder.setIcon(IconCompat.createWithBitmap(latestAvatar));
            }
            NotificationCompat.MessagingStyle.Message styleMsg =
                    new NotificationCompat.MessagingStyle.Message(
                            latest.content(), latest.timestampMs(), senderBuilder.build());
            Uri mediaUri = loadMediaPreviewUri(ctx, profile, roomId, latest.mediaPreviewPath());
            if (mediaUri != null) {
                styleMsg.setData("image/png", mediaUri);
            }
            style.addMessage(styleMsg);
        }


        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(roomName)
                .setContentText(summaryText)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setGroup("conv_" + profile.profileId + "_" + roomId)
                .setNumber(Math.max(1, unreadCount))
                .setAutoCancel(true)
                .setContentIntent(pi);

        if (latestAvatar != null) {
            builder.setLargeIcon(latestAvatar);
        }
        builder.addAction(buildDirectReplyAction(ctx, profile, roomId, roomName, latest.idx()));
        if (latest.idx() >= 0) {
            builder.addAction(buildMarkSeenAction(ctx, profile, roomId, latest.idx()));
        }

        if (new ClientPreferences(ctx).isChatBubblesEnabled()) {
            Intent bubbleIntent = new Intent(ctx, BubbleChatActivity.class);
            bubbleIntent.setAction("uk.co.rebuttalchat.BUBBLE_" + profile.profileId + "_" + roomId);
            bubbleIntent.putExtra(BubbleChatActivity.EXTRA_PROFILE_ID, profile.profileId.value());
            bubbleIntent.putExtra(BubbleChatActivity.EXTRA_ROOM_ID, roomId.value());
            int bubbleReqCode = ("bubble_pi_" + profile.profileId + "_" + roomId).hashCode();
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent bubblePi = PendingIntent.getActivity(ctx, bubbleReqCode, bubbleIntent, piFlags);

            NotificationCompat.BubbleMetadata bubbleMeta =
                    new NotificationCompat.BubbleMetadata.Builder(bubblePi, bubbleIcon)
                            .setDesiredHeight(600)
                            .build();

            builder.setShortcutId(roomShortcutId(profile, roomId))
                    .setBubbleMetadata(bubbleMeta);
        }

        safeNotify(ctx, notifId, builder.build());
    }

    public static void notifyRoomPings(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            @NonNull List<UnreadEntry> pingEntries
    ) {
        if (pingEntries.isEmpty()) {
            return;
        }
        String channelId = ensureRoomPingsChannel(ctx, profile, roomId, roomName);
        int notifId = roomPingsNotifId(profile, roomId);
        PendingIntent pi = buildOpenRoomPendingIntent(ctx, profile, roomId);

        UnreadEntry latest = pingEntries.get(pingEntries.size() - 1);
        Person me = new Person.Builder().setKey("me").setName("You").build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(me)
                .setConversationTitle(roomName + " (Pings)")
                .setGroupConversation(true);

        int start = Math.max(0, pingEntries.size() - 5);
        for (int i = start; i < pingEntries.size(); i++) {
            UnreadEntry e = pingEntries.get(i);
            String senderKey = e.userId() != null ? e.userId().toString() : e.senderName();
            style.addMessage(
                    e.content(),
                    e.timestampMs(),
                    new Person.Builder().setKey(senderKey).setName(e.senderName()).build()
            );
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(roomName)
                .setContentText(latest.senderName() + ": " + latest.content())
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setNumber(pingEntries.size())
                .setAutoCancel(true)
                .setContentIntent(pi)
                .addAction(buildDirectReplyAction(ctx, profile, roomId, roomName, latest.idx()));
        if (latest.idx() >= 0) {
            builder.addAction(buildMarkSeenAction(ctx, profile, roomId, latest.idx()));
        }

        safeNotify(ctx, notifId, builder.build());
    }

    public static void notifyRoomReact(
            Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            @NonNull UserId reactorId,
            @NonNull String reactorName,
            @NonNull String emoji,
            long messageIdx
    ) {
        String channelId = ensureRoomReactsChannel(ctx, profile, roomId, roomName);
        int notifId = roomReactsNotifId(profile, roomId);
        PendingIntent pi = buildOpenRoomPendingIntent(ctx, profile, roomId, messageIdx);

        Bitmap avatar = loadAvatarBitmap(ctx, profile, reactorId, null);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(roomName)
                .setContentText(reactorName + " reacted " + emoji)
                .setAutoCancel(true)
                .setContentIntent(pi);

        if (avatar != null) {
            builder.setLargeIcon(avatar);
        }

        safeNotify(ctx, notifId, builder.build());
    }

    public static void clearRoomNotification(Context ctx, Profile profile, RoomId roomId) {
        if (profile == null || roomId == null) {
            return;
        }
        NotificationManagerCompat nm = NotificationManagerCompat.from(ctx);
        nm.cancel(roomLatestNotifId(profile, roomId));
        nm.cancel(roomPingsNotifId(profile, roomId));
        File cachedPreview = new File(ctx.getCacheDir(), "notif_media_" + (profile.profileId + "_" + roomId).hashCode() + ".png");
        if (cachedPreview.exists()) {
            cachedPreview.delete();
        }
    }


    public static void clearRoomPingsNotification(Context ctx, Profile profile, RoomId roomId) {
        if (profile == null || roomId == null) {
            return;
        }
        NotificationManagerCompat.from(ctx).cancel(roomPingsNotifId(profile, roomId));
    }

    public static void notifyVoiceStarted(
            Context ctx, @NonNull Profile profile, @NonNull RoomId roomId, @NonNull String roomName, @NonNull String starterName) {
        String channelId = ensureVoiceRoomChannel(ctx, profile, roomId, roomName);
        int notifId = (profile.profileId + ":" + roomId + ":voice").hashCode();
        PendingIntent pi = buildOpenRoomPendingIntent(ctx, profile, roomId);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle("Voice started in " + roomName)
                .setContentText(starterName + " joined " + roomName)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pi);

        safeNotify(ctx, notifId, builder.build());
    }

    private static PendingIntent buildOpenAppIntent(Context ctx, int requestCode) {
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                ctx, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void safeNotify(Context ctx, int notifId, Notification notification) {
        boolean permGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        if (!permGranted) {
            return;
        }
        try {
            NotificationManagerCompat.from(ctx).notify(notifId, notification);
        } catch (Exception e) {
            Log.e("Notify", "failed", e);
        }
    }

    public static void notifyRoomAdded(Context ctx, Profile profile, RoomId roomId, String roomName) {
        String channelId = ensureRoomLatestChannel(ctx, profile, roomId, roomName);
        String serverLabel = profile.serverName != null ? profile.serverName : profile.authority;

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(serverLabel)
                .setContentText("New channel created: " + roomName)
                .setAutoCancel(true)
                .setContentIntent(buildOpenRoomPendingIntent(ctx, profile, roomId));

        safeNotify(ctx, ("room_add_" + profile.profileId + "_" + roomId).hashCode(), b.build());
    }

    public static void notifyRoomRemoved(Context ctx, Profile profile, RoomId roomId, String roomName) {
        removeRoomShortcut(ctx, profile, roomId);
        String channelId = ensureRoomLatestChannel(ctx, profile, roomId, roomName);
        String serverLabel = profile.serverName != null ? profile.serverName : profile.authority;

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(serverLabel)
                .setContentText("Channel removed: " + roomName)
                .setAutoCancel(true)
                .setContentIntent(buildOpenRoomPendingIntent(ctx, profile, null));

        safeNotify(ctx, ("room_del_" + profile.profileId + "_" + roomId).hashCode(), b.build());

        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.deleteNotificationChannel(roomLatestChannelId(profile, roomId));
            nm.deleteNotificationChannel(roomPingsChannelId(profile, roomId));
            nm.deleteNotificationChannel(roomReactsChannelId(profile, roomId));
            nm.deleteNotificationChannel(voiceRoomChannelId(profile, roomId));
        }
    }

    private static PendingIntent buildOpenRoomPendingIntent(Context ctx, Profile profile, RoomId roomId) {
        return buildOpenRoomPendingIntent(ctx, profile, roomId, -1);
    }

    private static PendingIntent buildOpenRoomPendingIntent(
            Context ctx, Profile profile, RoomId roomId, long messageIdx) {
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (profile != null) {
            intent.putExtra(MainActivity.EXTRA_PROFILE_ID, profile.profileId.value());
        }
        if (roomId != null) {
            intent.putExtra(MainActivity.EXTRA_ROOM_ID, roomId.value());
        }
        if (messageIdx >= 0) {
            intent.putExtra(MainActivity.EXTRA_MESSAGE_IDX, messageIdx);
        }
        int reqCode = ((profile != null ? profile.profileId : "") + "_" + (roomId != null ? roomId : "home") + (messageIdx >= 0 ? "_msg" : "")).hashCode();
        return PendingIntent.getActivity(
                ctx,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }
    @Nullable
    private static Uri loadMediaPreviewUri(
            @NonNull Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @Nullable String rawMediaPath
    ) {
        if (rawMediaPath == null || rawMediaPath.isEmpty() || Looper.myLooper() == Looper.getMainLooper()) {
            return null;
        }
        String url = ProfileCache.resolveServerUrl(profile, rawMediaPath);
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            return null;
        }
        try {
            Bitmap bmp = Glide.with(ctx.getApplicationContext())
                    .asBitmap()
                    .load(url)
                    .fitCenter()
                    .submit(512, 512)
                    .get();
            if (bmp == null) {
                return null;
            }
            String safeName = "notif_media_" + (profile.profileId + "_" + roomId).hashCode() + ".png";
            File outFile = new File(ctx.getCacheDir(), safeName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 90, fos);
            }
            Uri contentUri = FileProvider.getUriForFile(
                    ctx,
                    ctx.getPackageName() + ".fileprovider",
                    outFile
            );
            ctx.grantUriPermission(
                    "com.android.systemui",
                    contentUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
            return contentUri;
        } catch (Exception e) {
            Log.w("Notif", "Failed to attach media preview to notification", e);
            return null;
        }
    }

    private static Bitmap loadAvatarBitmap(
            Context ctx, @NonNull Profile profile, @Nullable UserId userId, @Nullable String avatarUrlOverride) {
if (Looper.myLooper() == Looper.getMainLooper()) {
            return null;
        }
        String url = (avatarUrlOverride != null && !avatarUrlOverride.isEmpty())
                ? ProfileCache.resolveServerUrl(profile, avatarUrlOverride)
                : (userId != null ? new ProfileCache(ctx).getUserAvatarUrl(profile, userId) : null);
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            return null;
        }
        try {
            return Glide.with(ctx.getApplicationContext())
                    .asBitmap()
                    .load(url)
                    .circleCrop()
                    .submit(128, 128)
                    .get();
        } catch (Exception ignored) {
            return null;
        }
    }
    public static Notification buildServiceNotification(Context ctx, int connectedCount, int totalCount) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL_SERVICE) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_SERVICE,
                    "Background Connection",
                    NotificationManager.IMPORTANCE_MIN
            );
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        String text = totalCount == 0
                ? "No servers configured"
                : ("Connected to " + connectedCount + " of " + totalCount + " servers");
        return new NotificationCompat.Builder(ctx, CHANNEL_SERVICE)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle("Rebuttal")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setContentIntent(buildOpenAppIntent(ctx, SERVICE_NOTIF_ID))
                .build();
    }
    private static void publishRoomShortcut(
            Context ctx,
            Profile profile,
            RoomId roomId,
            String roomName,
            IconCompat icon
    ) {
        String shortcutId = roomShortcutId(profile, roomId);
        String serverLabel = profile.serverName != null ? profile.serverName : profile.authority;
        String label = roomName + " (" + serverLabel + ")";
        Intent launchIntent = new Intent(ctx, MainActivity.class);
        launchIntent.setAction(Intent.ACTION_VIEW);
        launchIntent.putExtra(MainActivity.EXTRA_PROFILE_ID, profile.profileId.toString());
        launchIntent.putExtra(MainActivity.EXTRA_ROOM_ID, roomId.toString());

        ShortcutInfoCompat shortcut =
                new ShortcutInfoCompat.Builder(ctx, shortcutId)
                        .setShortLabel(label)
                        .setLongLabel(label)
                        .setIcon(icon)
                        .setLongLived(true)
                        .setIntent(launchIntent)
                        .build();
        ShortcutManagerCompat.pushDynamicShortcut(ctx, shortcut);
    }
    public static void removeRoomShortcut(Context ctx, Profile profile, RoomId roomId) {
        if (profile == null || roomId == null) {
            return;
        }
        ShortcutManagerCompat.removeDynamicShortcuts(
                ctx, List.of(roomShortcutId(profile, roomId)));
        String safeName = "bubble_" + (profile.profileId + "_" + roomId).hashCode() + ".png";
        File cachedIcon = new File(ctx.getCacheDir(), safeName);
        if (cachedIcon.exists()) {
            cachedIcon.delete();
        }
    }
    private static NotificationCompat.Action buildDirectReplyAction(
            @NonNull Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            long highestIdx
    ) {
        RemoteInput remoteInput = new RemoteInput.Builder(KEY_TEXT_REPLY)
                .setLabel(ctx.getString(R.string.reply))
                .build();

        Intent intent = new Intent(ctx, DirectReplyReceiver.class)
                .setAction(ACTION_DIRECT_REPLY)
                .putExtra(MainActivity.EXTRA_PROFILE_ID, profile.profileId.toString())
                .putExtra(MainActivity.EXTRA_ROOM_ID, roomId.toString())
                .putExtra(EXTRA_ROOM_NAME, roomName)
                .putExtra(EXTRA_SEEN_IDX, highestIdx);

        int reqCode = ("direct_reply_" + profile.profileId + "_" + roomId).hashCode();
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, reqCode, intent, flags);

        return new NotificationCompat.Action.Builder(
                R.drawable.ic_notification_generic,
                ctx.getString(R.string.reply),
                pi
        )
                .addRemoteInput(remoteInput)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .setAllowGeneratedReplies(true)
                .build();
    }

    private static NotificationCompat.Action buildMarkSeenAction(
            @NonNull Context ctx, @NonNull Profile profile, @NonNull RoomId roomId, long highestIdx) {
        Intent intent = new Intent(ctx, MarkSeenReceiver.class)
                .setAction(ACTION_MARK_SEEN)
                .putExtra(MainActivity.EXTRA_PROFILE_ID, profile.profileId.toString())
                .putExtra(MainActivity.EXTRA_ROOM_ID, roomId.toString())
                .putExtra(EXTRA_SEEN_IDX, highestIdx);
        int reqCode = ("mark_seen_" + profile.profileId + "_" + roomId).hashCode();
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, reqCode, intent, flags);
        return new NotificationCompat.Action.Builder(
                R.drawable.ic_notification_generic,
                ctx.getString(R.string.mark_as_seen),
                pi
        )
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build();
    }

    public static void acknowledgeDirectReply(
            @NonNull Context ctx,
            @NonNull Profile profile,
            @NonNull RoomId roomId,
            @NonNull String roomName,
            @NonNull String replyText
    ) {
        String channelId = ensureRoomLatestChannel(ctx, profile, roomId, roomName);
        int notifId = roomLatestNotifId(profile, roomId);
        Person me = new Person.Builder().setKey("me").setName("You").build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(me)
                .setConversationTitle(roomName)
                .setGroupConversation(true)
                .addMessage(replyText, System.currentTimeMillis(), me);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_notification_generic)
                .setContentTitle(roomName)
                .setContentText(replyText)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(buildOpenRoomPendingIntent(ctx, profile, roomId));

        safeNotify(ctx, notifId, builder.build());
    }
}