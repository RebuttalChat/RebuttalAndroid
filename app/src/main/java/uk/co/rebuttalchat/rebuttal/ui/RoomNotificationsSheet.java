package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.text.format.DateFormat;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.Date;
import java.util.concurrent.TimeUnit;

import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.NotificationHelper;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;

public final class RoomNotificationsSheet {
    private RoomNotificationsSheet() {}

    public static void show(
            @NonNull Context ctx,
            @NonNull ProfileId profileId,
            @NonNull V1SharedRoom room
    ) {
        show(ctx, profileId, room, null);
    }

    public static void show(
            @NonNull Context ctx,
            @NonNull ProfileId profileId,
            @NonNull V1SharedRoom room,
            @Nullable Runnable onMuteChanged
    ) {
        SessionRepository repo = SessionRepository.getInstance(ctx);
        SessionState state = repo.getSessionState(profileId);
        Profile profile = repo.findProfile(profileId);
        String roomName = state.resolveRoomName(room);
        ClientPreferences prefs = new ClientPreferences(ctx);

        BottomSheetDialog sheet = new BottomSheetDialog(ctx);
        float density = ctx.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * density);
        int gap = Math.round(8 * density);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView titleView = new TextView(ctx);
        titleView.setText(roomName + " - " + ctx.getString(R.string.room_notifications));
        titleView.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        root.addView(titleView);

        long muteUntilMs = prefs.getRoomMuteUntilMs(profileId, room.id());
        boolean isMuted = muteUntilMs > 0L;

        if (isMuted) {
            TextView statusView = new TextView(ctx);
            String statusText = (muteUntilMs == Long.MAX_VALUE)
                    ? ctx.getString(R.string.room_muted_indefinitely)
                    : ctx.getString(
                    R.string.room_muted_until,
                    DateFormat.getTimeFormat(ctx).format(new Date(muteUntilMs))
            );
            statusView.setText(statusText);
            statusView.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            statusLp.topMargin = Math.round(6 * density);
            statusLp.bottomMargin = Math.round(12 * density);
            statusView.setLayoutParams(statusLp);
            root.addView(statusView);

            addSheetButton(ctx, root, gap, ctx.getString(R.string.unmute_room), true, () -> {
                prefs.setRoomMuteUntilMs(profileId, room.id(), 0L);
                if (onMuteChanged != null) {
                    onMuteChanged.run();
                }
                sheet.dismiss();
            });
        } else {
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            titleLp.bottomMargin = Math.round(12 * density);
            titleView.setLayoutParams(titleLp);

            addSheetButton(ctx, root, gap, ctx.getString(R.string.mute_for_30_minutes), false, () -> {
                applyRoomMute(ctx, prefs, profile, profileId, room, System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(30), onMuteChanged);
                sheet.dismiss();
            });
            addSheetButton(ctx, root, gap, ctx.getString(R.string.mute_for_4_hours), false, () -> {
                applyRoomMute(ctx, prefs, profile, profileId, room, System.currentTimeMillis() + TimeUnit.HOURS.toMillis(4), onMuteChanged);
                sheet.dismiss();
            });
            addSheetButton(ctx, root, gap, ctx.getString(R.string.mute_for_12_hours), false, () -> {
                applyRoomMute(ctx, prefs, profile, profileId, room, System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12), onMuteChanged);
                sheet.dismiss();
            });
            addSheetButton(ctx, root, gap, ctx.getString(R.string.mute_room), false, () -> {
                applyRoomMute(ctx, prefs, profile, profileId, room, Long.MAX_VALUE, onMuteChanged);
                sheet.dismiss();
            });
        }

        if (profile != null) {
            boolean isVoiceRoom = room.type() == V1SharedRoomType.VOICE;
            addSheetButton(ctx, root, gap, ctx.getString(R.string.manage_notifications), false, () -> {
                sheet.dismiss();
                NotificationHelper.openRoomNotificationSettings(ctx, profile, room.id(), roomName, isVoiceRoom);
            });
        }

        sheet.setContentView(root);
        sheet.show();
    }

    private static void applyRoomMute(
            @NonNull Context ctx,
            @NonNull ClientPreferences prefs,
            Profile profile,
            @NonNull ProfileId profileId,
            @NonNull V1SharedRoom room,
            long untilEpochMs,
            @Nullable Runnable onMuteChanged
    ) {
        prefs.setRoomMuteUntilMs(profileId, room.id(), untilEpochMs);
        if (profile != null) {
            NotificationHelper.clearRoomNotification(ctx, profile, room.id());
        }
        if (onMuteChanged != null) {
            onMuteChanged.run();
        }
    }

    private static void addSheetButton(
            @NonNull Context ctx,
            @NonNull LinearLayout container,
            int topMarginPx,
            @NonNull String label,
            boolean filled,
            @NonNull Runnable onClick
    ) {
        int styleAttr = filled
                ? com.google.android.material.R.attr.materialButtonStyle
                : com.google.android.material.R.attr.materialButtonOutlinedStyle;
        MaterialButton btn = new MaterialButton(ctx, null, styleAttr);
        btn.setText(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = topMarginPx;
        btn.setLayoutParams(lp);
        btn.setOnClickListener(v -> onClick.run());
        container.addView(btn);
    }
}