package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ServerEndpoint;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageAttachmentBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageBubbleBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageClassicBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageReplyQuoteBinding;
import uk.co.rebuttalchat.rebuttal.settings.ChatLayoutMode;
import uk.co.rebuttalchat.rebuttal.ui.audio.InlineAudioPlayerView;
import uk.co.rebuttalchat.rebuttal.ui.fullscreen.FullscreenImageViewer;
import uk.co.rebuttalchat.rebuttal.ui.fullscreen.GalleryItem;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageViewHolders.BubbleVH;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageViewHolders.ClassicVH;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageViewHolders.GapVH;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageViewHolders.MessageVH;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageViewHolders.SeenVH;

public final class MessageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_BUBBLE = 1;
    private static final int TYPE_CLASSIC = 2;
    private static final int TYPE_GAP = 3;
    private static final int TYPE_SEEN = 4;

    private static final int MAX_SEEN_AVATARS = 10;
    private static final long TIME_OVERLAY_DURATION_MS = 15_000L;
    private static final long HIGHLIGHT_DURATION_MS = 5_500L;

    private final List<V1SharedMessageReal> messages = new ArrayList<>();
    private final List<Object> displayItems = new ArrayList<>();
    private final String serverAuthority;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private RoomId roomId;
    private UserId myUserId;
    private SessionState sessionState;
    private ChatLayoutMode layoutMode;
    private boolean isOnline = false;
    private OnMessageLongClickListener longClickListener;
    private OnSegmentGapListener gapListener;
    private OnReplyClickedListener replyClickListener;
    private long highlightedMessageIdx = -1;
    private long highlightStartedAtMs = 0L;
    private TimeOverlayMode timeOverlayMode = TimeOverlayMode.NONE;
    private long timeOverlayExpiresAtMs = 0L;

    private final Runnable hideTimeOverlayRunnable = () -> {
        timeOverlayMode = TimeOverlayMode.NONE;
        timeOverlayExpiresAtMs = 0L;
        notifyDataSetChanged();
    };

    public MessageAdapter(@NonNull String serverAuthority, @NonNull ChatLayoutMode layoutMode) {
        this.serverAuthority = serverAuthority;
        this.layoutMode = layoutMode;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        Object item = displayItems.get(position);
        if (item instanceof V1SharedMessageReal m) {
            return m.ref().idx();
        }
        if (item instanceof SegmentGap gap) {
            return -1_000_000_000L - gap.fromIdx();
        }
        if (item instanceof SeenStrip strip) {
            return -2_000_000_000L - strip.afterIdx();
        }
        return RecyclerView.NO_ID;
    }

    private void applyDisplayItemsDiff() {
        List<Object> oldItems = new ArrayList<>(displayItems);
        rebuildDisplayItems();
        List<Object> newItems = new ArrayList<>(displayItems);

        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldItems.size();
            }

            @Override
            public int getNewListSize() {
                return newItems.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPos, int newPos) {
                Object a = oldItems.get(oldPos);
                Object b = newItems.get(newPos);
                if (a instanceof V1SharedMessageReal ma && b instanceof V1SharedMessageReal mb) {
                    return ma.ref().idx().equals(mb.ref().idx());
                }
                if (a instanceof SegmentGap ga && b instanceof SegmentGap gb) {
                    return ga.fromIdx() == gb.fromIdx() && ga.toIdx() == gb.toIdx();
                }
                if (a instanceof SeenStrip sa && b instanceof SeenStrip sb) {
                    return sa.afterIdx() == sb.afterIdx();
                }
                return false;
            }

            @Override
            public boolean areContentsTheSame(int oldPos, int newPos) {
                Object a = oldItems.get(oldPos);
                Object b = newItems.get(newPos);
                if (a instanceof V1SharedMessageReal ma && b instanceof V1SharedMessageReal mb) {
                    return ma.equals(mb)
                            && ma.ref().idx() != highlightedMessageIdx
                            && timeOverlayMode == TimeOverlayMode.NONE;
                }
                if (a instanceof SegmentGap ga && b instanceof SegmentGap gb) {
                    return ga.equals(gb);
                }
                if (a instanceof SeenStrip sa && b instanceof SeenStrip sb) {
                    return sa.userIds().equals(sb.userIds());
                }
                return false;
            }
        });
        diff.dispatchUpdatesTo(this);
    }

    public void highlightMessage(long messageIdx) {
        this.highlightedMessageIdx = messageIdx;
        this.highlightStartedAtMs = SystemClock.uptimeMillis();
        int pos = findDisplayPositionForMessageIdx(messageIdx);
        if (pos >= 0) {
            notifyItemChanged(pos);
        }
    }

    public void setOnMessageLongClickListener(@Nullable OnMessageLongClickListener listener) {
        this.longClickListener = listener;
    }

    public void setOnReplyClickListener(@Nullable OnReplyClickedListener listener) {
        this.replyClickListener = listener;
    }

    public void setOnSegmentGapListener(@Nullable OnSegmentGapListener listener) {
        this.gapListener = listener;
    }

    public void setOnline(boolean online) {
        if (this.isOnline != online) {
            this.isOnline = online;
            notifyDataSetChanged();
        }
    }

    public void setContextState(
            @Nullable RoomId roomId,
            @Nullable UserId myUserId,
            @Nullable SessionState state,
            @NonNull ChatLayoutMode mode
    ) {
        boolean layoutChanged = this.layoutMode != mode;
        this.roomId = roomId;
        this.myUserId = myUserId;
        this.sessionState = state;
        this.layoutMode = mode;
        if (layoutChanged) {
            rebuildDisplayItems();
            notifyDataSetChanged();
        } else {
            applyDisplayItemsDiff();
        }
    }

    public void mergeBatch(@NonNull List<V1SharedMessageReal> batch) {
        for (V1SharedMessageReal incoming : batch) {
            updateMessageInternal(incoming);
        }
        messages.sort(Comparator.comparingLong(m -> m.ref().idx()));
        applyDisplayItemsDiff();
    }

    public void updateMessage(@NonNull V1SharedMessageReal msg) {
        updateMessageInternal(msg);
        messages.sort(Comparator.comparingLong(m -> m.ref().idx()));
        applyDisplayItemsDiff();
    }

    private void rebuildDisplayItems() {
        displayItems.clear();
        Map<Long, List<UserId>> seenByMessageIdx = buildSeenAnchors();
        Long prevIdx = null;
        for (V1SharedMessageReal m : messages) {
            long idx = m.ref().idx();
            if (prevIdx != null && idx > prevIdx + 1) {
                displayItems.add(new SegmentGap(prevIdx + 1, idx - 1));
            }
            displayItems.add(m);
            List<UserId> seenUsers = seenByMessageIdx.get(idx);
            if (seenUsers != null && !seenUsers.isEmpty()) {
                displayItems.add(new SeenStrip(idx, seenUsers));
            }
            prevIdx = idx;
        }
    }

    private Map<Long, List<UserId>> buildSeenAnchors() {
        if (sessionState == null || roomId == null || messages.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UserId, Long> rawSeen = sessionState.seenByRoomAndUser.get(roomId);
        if (rawSeen == null || rawSeen.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<UserId>> anchored = new HashMap<>();
        for (Map.Entry<UserId, Long> entry : rawSeen.entrySet()) {
            UserId uid = entry.getKey();
            long seenIdx = entry.getValue();
            if (uid == null || uid.equals(myUserId) || seenIdx < 0) {
                continue;
            }
            long targetMsgIdx = -1;
            for (V1SharedMessageReal m : messages) {
                long mIdx = m.ref().idx();
                if (mIdx <= seenIdx) {
                    targetMsgIdx = mIdx;
                } else {
                    break;
                }
            }
            if (targetMsgIdx >= 0) {
                anchored.computeIfAbsent(targetMsgIdx, k -> new ArrayList<>()).add(uid);
            }
        }
        return anchored;
    }

    private void updateMessageInternal(@NonNull V1SharedMessageReal msg) {
        long targetIdx = msg.ref().idx();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).ref().idx() == targetIdx) {
                messages.set(i, msg);
                return;
            }
        }
        messages.add(msg);
    }

    public int findDisplayPositionForMessageIdx(long targetIdx) {
        for (int i = 0; i < displayItems.size(); i++) {
            if (displayItems.get(i) instanceof V1SharedMessageReal m && m.ref().idx() == targetIdx) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public V1SharedMessageReal getMessageAtDisplayPosition(int position) {
        if (position < 0 || position >= displayItems.size()) {
            return null;
        }
        return (displayItems.get(position) instanceof V1SharedMessageReal m) ? m : null;
    }

    public void showTemporaryTimeOverlay(@NonNull TimeOverlayMode mode) {
        if (mode == TimeOverlayMode.NONE) {
            return;
        }
        this.timeOverlayMode = mode;
        this.timeOverlayExpiresAtMs = SystemClock.uptimeMillis() + TIME_OVERLAY_DURATION_MS;
        mainHandler.removeCallbacks(hideTimeOverlayRunnable);
        mainHandler.postDelayed(hideTimeOverlayRunnable, TIME_OVERLAY_DURATION_MS);
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        Object item = displayItems.get(position);
        if (item instanceof SegmentGap) {
            return TYPE_GAP;
        }
        if (item instanceof SeenStrip) {
            return TYPE_SEEN;
        }
        return layoutMode == ChatLayoutMode.CLASSIC_LEFT ? TYPE_CLASSIC : TYPE_BUBBLE;
    }
    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_GAP) {
            TextView tv = new TextView(parent.getContext());
            int padV = Math.round(10 * parent.getResources().getDisplayMetrics().density);
            int padH = Math.round(16 * parent.getResources().getDisplayMetrics().density);
            tv.setPadding(padH, padV, padH, padV);
            tv.setGravity(Gravity.CENTER);
            tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
            tv.setTextColor(MaterialColors.getColor(
                    tv, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
            tv.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new GapVH(tv);
        }
        if (viewType == TYPE_SEEN) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new SeenVH(row);
        }
        if (viewType == TYPE_CLASSIC) {
            return new ClassicVH(ItemMessageClassicBinding.inflate(inf, parent, false));
        }
        return new BubbleVH(ItemMessageBubbleBinding.inflate(inf, parent, false));
    }
    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Object item = displayItems.get(position);
        if (holder instanceof GapVH gvh && item instanceof SegmentGap gap) {
            long count = gap.missingCount();
            int pluralQty = (int) Math.min(count, Integer.MAX_VALUE);
            int pluralRes = isOnline ? R.plurals.loading_missing_messages : R.plurals.uncached_messages;
            gvh.tv.setText(holder.itemView.getContext().getResources().getQuantityString(pluralRes, pluralQty, count));
            if (isOnline && gapListener != null) {
                gapListener.onSegmentGapVisible(gap);
            }
            return;
        }
        if (holder instanceof SeenVH svh && item instanceof SeenStrip strip) {
            bindSeenStrip(svh, strip);
            return;
        }
        V1SharedMessageReal msg = (V1SharedMessageReal) item;
        Context ctx = holder.itemView.getContext();
        boolean isMine = myUserId != null && msg.userId() != null && myUserId.equals(msg.userId());
        String senderName = resolveSenderName(ctx, msg);
        String avatarUrl = resolveAvatarUrl(msg);
        boolean isTagged = myUserId != null && msg.tags().contains(myUserId);
        int baseBg = isTagged
                ? MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorSecondaryContainer)
                : Color.TRANSPARENT;
        bindHighlightAnimation(holder, msg, baseBg);
        String resolvedImg = resolveFirstImageAttachmentUrl(msg);
        View.OnLongClickListener msgLongClick = v -> {
            if (longClickListener != null) {
                longClickListener.onMessageLongClicked(v, msg, resolvedImg);
                return true;
            }
            return false;
        };
        holder.itemView.setOnLongClickListener(msgLongClick);
        if (holder instanceof BubbleVH bvh) {
            int minBubbleWidth = holder.itemView.getResources().getDisplayMetrics().widthPixels / 3;
            bvh.b.layoutBubbleCard.setMinimumWidth(minBubbleWidth);
            bindTimeHeader(bvh.b.tvBubbleTimeHeader, msg, isMine ? Gravity.END : Gravity.START);
            bindReplyQuotes(ctx, bvh.b.layoutBubbleReplies, msg);
            bvh.b.layoutBubbleLeftSpacer.setVisibility(isMine ? View.VISIBLE : View.GONE);
            bvh.b.layoutBubbleRightSpacer.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.ivBubbleAvatar.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.tvBubbleSender.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.tvBubbleSender.setText(senderName);
            if (!isMine) {
                loadAvatar(bvh.b.ivBubbleAvatar, avatarUrl);
            }
            bindTextAndAttachments(
                    ctx, msg, msgLongClick, bvh.b.tvBubbleText, bvh.b.gridBubbleAttachments, bvh.b.layoutBubbleAudioAttachments);
            bindReactions(ctx, msg, bvh.b.tvBubbleReactions);
        } else if (holder instanceof ClassicVH cvh) {
            bindTimeHeader(cvh.b.tvClassicTimeHeader, msg, Gravity.START);
            bindReplyQuotes(ctx, cvh.b.layoutClassicReplies, msg);
            cvh.b.tvClassicSender.setText(senderName);
            loadAvatar(cvh.b.ivClassicAvatar, avatarUrl);
            bindTextAndAttachments(
                    ctx, msg, msgLongClick, cvh.b.tvClassicText, cvh.b.gridClassicAttachments, cvh.b.layoutClassicAudioAttachments);
            bindReactions(ctx, msg, cvh.b.tvClassicReactions);
        }
    }
    private void bindHighlightAnimation(
            @NonNull RecyclerView.ViewHolder holder,
            @NonNull V1SharedMessageReal msg,
            int baseBg
    ) {
        MessageVH mvh = (holder instanceof MessageVH m) ? m : null;
        if (mvh != null && mvh.highlightAnimator != null) {
            mvh.highlightAnimator.cancel();
            mvh.highlightAnimator = null;
        }
        long elapsed = SystemClock.uptimeMillis() - highlightStartedAtMs;
        if (mvh != null && msg.ref().idx() == highlightedMessageIdx && elapsed < HIGHLIGHT_DURATION_MS) {
            int flashColor = MaterialColors.getColor(
                    holder.itemView, com.google.android.material.R.attr.colorTertiaryContainer, Color.YELLOW);
            float startFraction = Math.max(0f, Math.min(1f, (float) elapsed / HIGHLIGHT_DURATION_MS));
            ValueAnimator anim = ValueAnimator.ofFloat(startFraction, 1f);
            anim.setDuration(HIGHLIGHT_DURATION_MS - elapsed);
            anim.addUpdateListener(va -> {
                float f = (float) va.getAnimatedValue();
                holder.itemView.setBackgroundColor(ColorUtils.blendARGB(flashColor, baseBg, f));
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    holder.itemView.setBackgroundColor(baseBg);
                    mvh.highlightAnimator = null;
                    if (msg.ref().idx() == highlightedMessageIdx) {
                        highlightedMessageIdx = -1;
                    }
                }
            });
            mvh.highlightAnimator = anim;
            anim.start();
        } else {
            holder.itemView.setBackgroundColor(baseBg);
        }
    }
    private void bindTextAndAttachments(
            @NonNull Context ctx,
            @NonNull V1SharedMessageReal msg,
            @NonNull View.OnLongClickListener msgLongClick,
            @NonNull TextView tvText,
            @NonNull GridLayout gridAttachments,
            @NonNull LinearLayout audioContainer
    ) {
        String text = msg.text();
        if (!text.isEmpty()) {
            tvText.setVisibility(View.VISIBLE);
            tvText.setText(MessageMarkupParser.parse(text));
        } else {
            tvText.setVisibility(View.GONE);
        }
        gridAttachments.removeAllViews();
        List<V1SharedUpload> atts = msg.attachment();
        if (atts.isEmpty()) {
            gridAttachments.setVisibility(View.GONE);
            audioContainer.removeAllViews();
            audioContainer.setVisibility(View.GONE);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(ctx);
        float density = ctx.getResources().getDisplayMetrics().density;
        int visualValidCount = 0;
        for (V1SharedUpload att : atts) {
            if (!att.path().isEmpty() && !isAudioAttachment(att)) {
                visualValidCount++;
            }
        }
        int shownVisualCount = 0;
        int shownAudioCount = 0;
        for (int attIdx = 0; attIdx < atts.size(); attIdx++) {
            V1SharedUpload att = atts.get(attIdx);
            if (att.path().isEmpty()) {
                continue;
            }
            if (isAudioAttachment(att)) {
                InlineAudioPlayerView player;
                boolean isNewView = shownAudioCount >= audioContainer.getChildCount()
                        || !(audioContainer.getChildAt(shownAudioCount) instanceof InlineAudioPlayerView);
                if (!isNewView) {
                    player = (InlineAudioPlayerView) audioContainer.getChildAt(shownAudioCount);
                } else {
                    player = new InlineAudioPlayerView(ctx);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
                if (shownAudioCount > 0) {
                    lp.topMargin = Math.round(6 * density);
                }
                player.setLayoutParams(lp);
                player.setOnLongClickListener(msgLongClick);
                Double duration = att.durationOrNull();
                player.bind(resolveAssetUrl(att.path()), duration != null ? duration.intValue() : null);
                if (isNewView) {
                    audioContainer.addView(player, shownAudioCount);
                }
                shownAudioCount++;
                continue;
            }

            final int tappedAttIdx = attIdx;
            String thumbnail = att.thumbnailOrNull();
            String previewPath = (thumbnail != null && !thumbnail.isEmpty())
                    ? thumbnail
                    : att.path();
            String resolved = resolveAssetUrl(previewPath);
            ItemMessageAttachmentBinding ab =
                    ItemMessageAttachmentBinding.inflate(inflater, gridAttachments, false);
            if (visualValidCount == 1) {
                ViewGroup.LayoutParams lp = ab.ivMessageAttachment.getLayoutParams();
                lp.width = Math.round(220 * density);
                lp.height = Math.round(220 * density);
                ab.ivMessageAttachment.setLayoutParams(lp);
            }
            Glide.with(ab.ivMessageAttachment)
                    .load(resolved)
                    .placeholder(R.drawable.bg_image_placeholder)
                    .into(ab.ivMessageAttachment);
            ab.ivMessageAttachment.setOnClickListener(v -> openRoomImageGallery(ctx, msg, tappedAttIdx));
            ab.ivMessageAttachment.setOnLongClickListener(msgLongClick);
            gridAttachments.addView(ab.getRoot());
            shownVisualCount++;
        }
        while (audioContainer.getChildCount() > shownAudioCount) {
            audioContainer.removeViewAt(audioContainer.getChildCount() - 1);
        }

        gridAttachments.setVisibility(shownVisualCount > 0 ? View.VISIBLE : View.GONE);
        audioContainer.setVisibility(shownAudioCount > 0 ? View.VISIBLE : View.GONE);
    }
    private static boolean isAudioAttachment(@NonNull V1SharedUpload att) {
        String mime = att.mimeType();
        return mime.toLowerCase(Locale.US).startsWith("audio/");
    }
    @NonNull
    private String resolveAssetUrl(@NonNull String raw) {
        if (raw.startsWith("https://")) {
            return raw;
        }
        try {
            return ServerEndpoint.parse(serverAuthority).resolveHttpsAsset(raw);
        } catch (Exception e) {
            return raw;
        }
    }
    @NonNull
    private String resolveSenderName(@NonNull Context ctx, @NonNull V1SharedMessageReal msg) {
        if (!msg.userName().isEmpty()) {
            return msg.userName();
        }
        if (msg.userId() != null && sessionState != null) {
            return sessionState.findUserName(msg.userId());
        }
        return ctx.getString(R.string.system_sender);
    }
    @Nullable
    private String resolveFirstImageAttachmentUrl(@NonNull V1SharedMessageReal msg) {
        List<V1SharedUpload> attachments = msg.attachment();
        if (attachments.isEmpty()) {
            return null;
        }
        for (V1SharedUpload att : attachments) {
            if (!att.path().isEmpty() && !isAudioAttachment(att)) {
                String thumbnail = att.thumbnailOrNull();
                String previewPath = (thumbnail != null && !thumbnail.isEmpty())
                        ? thumbnail
                        : att.path();
                return resolveAssetUrl(previewPath);
            }
        }
        return null;
    }
    @Nullable
    private String resolveAvatarUrl(@NonNull V1SharedMessageReal msg) {
        if (msg.userId() == null) {
            return !msg.img().isEmpty() ? resolveAssetUrl(msg.img()) : null;
        }
        return resolveUserAvatarUrl(msg.userId());
    }
    @Nullable
    private String resolveUserAvatarUrl(@Nullable UserId userId) {
        if (userId == null || sessionState == null) {
            return null;
        }
        for (V1SharedUser u : sessionState.users) {
            if (u.id().equals(userId)) {
                String avatar = u.avatarOrNull();
                return avatar != null ? resolveAssetUrl(avatar) : null;
            }
        }
        return null;
    }
    private static void loadAvatar(@NonNull ImageView target, @Nullable String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(target)
                    .load(url)
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .into(target);
        } else {
            target.setImageResource(R.drawable.ic_launcher_foreground);
        }
    }
    @Override
    public int getItemCount() {
        return displayItems.size();
    }
    private void bindSeenStrip(@NonNull SeenVH svh, @NonNull SeenStrip strip) {
        Context ctx = svh.container.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int avatarSize = Math.round(16 * density);
        int gap = Math.round(3 * density);
        svh.container.removeAllViews();
        if (layoutMode == ChatLayoutMode.CLASSIC_LEFT) {
            svh.container.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            svh.container.setPadding(Math.round(58 * density), Math.round(2 * density), Math.round(12 * density), Math.round(4 * density));
        } else {
            svh.container.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            svh.container.setPadding(Math.round(12 * density), Math.round(2 * density), Math.round(12 * density), Math.round(4 * density));
        }
        List<UserId> users = strip.userIds();
        int shown = Math.min(users.size(), MAX_SEEN_AVATARS);
        for (int i = 0; i < shown; i++) {
            UserId uid = users.get(i);
            ShapeableImageView iv = new ShapeableImageView(ctx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(avatarSize, avatarSize);
            if (i > 0) {
                lp.setMarginStart(gap);
            }
            iv.setLayoutParams(lp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setShapeAppearanceModel(
                    ShapeAppearanceModel.builder()
                            .setAllCornerSizes(avatarSize / 2f)
                            .build()
            );
            loadAvatar(iv, resolveUserAvatarUrl(uid));
            svh.container.addView(iv);
        }
        int overflow = users.size() - shown;
        if (overflow > 0) {
            TextView tvMore = new TextView(ctx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(Math.round(4 * density));
            tvMore.setLayoutParams(lp);
            tvMore.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelSmall);
            tvMore.setTextColor(MaterialColors.getColor(
                    tvMore, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
            tvMore.setText(ctx.getString(R.string.message_seen_counter, overflow));
            svh.container.addView(tvMore);
        }
    }
    private void bindReactions(@NonNull Context ctx, @NonNull V1SharedMessageReal msg, @NonNull TextView tvReactions) {
        Map<UserId, String> entries = msg.reacts().entries();
        if (entries.isEmpty()) {
            tvReactions.setVisibility(View.GONE);
            tvReactions.setOnClickListener(null);
            return;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String emoji : entries.values()) {
            if (emoji != null && !emoji.isEmpty()) {
                counts.merge(emoji, 1, Integer::sum);
            }
        }
        if (counts.isEmpty()) {
            tvReactions.setVisibility(View.GONE);
            tvReactions.setOnClickListener(null);
            return;
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        int limit = Math.min(5, sorted.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append("  ");
            }
            Map.Entry<String, Integer> e = sorted.get(i);
            sb.append(e.getKey());
            if (e.getValue() > 1) {
                sb.append(" ").append(e.getValue());
            }
        }
        tvReactions.setVisibility(View.VISIBLE);
        tvReactions.setText(sb.toString());
        tvReactions.setOnClickListener(v ->
                ReactionDetailsSheet.show(ctx, msg, sessionState, this::resolveUserAvatarUrl));
    }
    private void bindReplyQuotes(@NonNull Context ctx, @NonNull LinearLayout container, @NonNull V1SharedMessageReal msg) {
        container.removeAllViews();
        List<V1SharedMessageReference> replies = msg.reply();
        if (replies.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(ctx);
        int accentColor = MaterialColors.getColor(
                container, androidx.appcompat.R.attr.colorPrimary, Color.GRAY);
        for (V1SharedMessageReference ref : replies) {
            long targetIdx = ref.idx();
            V1SharedMessageReal targetMsg = null;
            for (V1SharedMessageReal m : messages) {
                if (m.ref().idx() == targetIdx) {
                    targetMsg = m;
                    break;
                }
            }
            ItemMessageReplyQuoteBinding qb =
                    ItemMessageReplyQuoteBinding.inflate(inflater, container, false);
            SpannableStringBuilder ssb = new SpannableStringBuilder();
            if (targetMsg != null) {
                String targetAvatarUrl = resolveAvatarUrl(targetMsg);
                if (targetAvatarUrl != null && !targetAvatarUrl.isEmpty()) {
                    qb.ivReplyAvatar.setVisibility(View.VISIBLE);
                    loadAvatar(qb.ivReplyAvatar, targetAvatarUrl);
                } else {
                    qb.ivReplyAvatar.setVisibility(View.GONE);
                }
                String author = resolveSenderName(ctx, targetMsg);
                String firstLine = firstLineOf(targetMsg.text());
                String body = !firstLine.isEmpty()
                        ? firstLine
                        : ctx.getString(!targetMsg.attachment().isEmpty()
                        ? R.string.reply_placeholder_attachment
                        : R.string.reply_placeholder_message);
                ssb.append(author);
                ssb.setSpan(new StyleSpan(Typeface.BOLD), 0, author.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(accentColor), 0, author.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.append(": ").append(body);
            } else {
                qb.ivReplyAvatar.setVisibility(View.GONE);
                ssb.append(ctx.getString(R.string.replying_to_message_number, targetIdx));
            }
            qb.tvReplyPreview.setText(ssb);
            qb.getRoot().setOnClickListener(v -> {
                if (replyClickListener != null) {
                    replyClickListener.onReplyClicked(targetIdx);
                }
            });
            container.addView(qb.getRoot());
        }
        container.setVisibility(View.VISIBLE);
    }
    @NonNull
    private static String firstLineOf(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int nl = text.indexOf('\n');
        int cr = text.indexOf('\r');
        int cut = (nl >= 0 && cr >= 0) ? Math.min(nl, cr) : Math.max(nl, cr);
        return (cut >= 0 ? text.substring(0, cut) : text).trim();
    }
    private void bindTimeHeader(@NonNull TextView tvTime, @NonNull V1SharedMessageReal msg, int gravity) {
        tvTime.animate().cancel();
        long nowUptime = SystemClock.uptimeMillis();
        long remainingMs = timeOverlayExpiresAtMs - nowUptime;
        long createdAt = msg.createdAt();
        if (timeOverlayMode == TimeOverlayMode.NONE || remainingMs <= 0L || createdAt <= 0L) {
            tvTime.setVisibility(View.GONE);
            tvTime.setAlpha(1f);
            return;
        }
        Context ctx = tvTime.getContext();
        String formatted;
        if (timeOverlayMode == TimeOverlayMode.TIMESTAMP) {
            java.text.DateFormat df = android.text.format.DateFormat.getMediumDateFormat(ctx);
            java.text.DateFormat tf = android.text.format.DateFormat.getTimeFormat(ctx);
            Date d = new Date(createdAt);
            formatted = df.format(d) + ", " + tf.format(d);
        } else {
            formatted = DateUtils.getRelativeTimeSpanString(
                    createdAt,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE
            ).toString();
        }
        tvTime.setGravity(gravity);
        tvTime.setText(formatted);
        if (tvTime.getVisibility() != View.VISIBLE) {
            tvTime.setAlpha(0f);
            tvTime.setVisibility(View.VISIBLE);
            tvTime.animate().alpha(1f).setDuration(200L).start();
        } else {
            tvTime.setAlpha(1f);
        }
        long fadeOutDelay = Math.max(0L, remainingMs - 300L);
        tvTime.animate()
                .alpha(0f)
                .setStartDelay(fadeOutDelay)
                .setDuration(300L)
                .withEndAction(() -> {
                    tvTime.setVisibility(View.GONE);
                    tvTime.setAlpha(1f);
                })
                .start();
    }
    private void openRoomImageGallery(@NonNull Context ctx, @NonNull V1SharedMessageReal tappedMsg, int tappedAttIdx) {
        List<V1SharedUpload> mAtts = tappedMsg.attachment();
        if (mAtts.isEmpty()) {
            return;
        }
        List<GalleryItem> items = new ArrayList<>();
        int initialIndex = 0;
        String senderName = resolveSenderName(ctx, tappedMsg);
        String senderAvatar = resolveAvatarUrl(tappedMsg);
        long createdAtMs = tappedMsg.createdAt();
        for (int aIdx = 0; aIdx < mAtts.size(); aIdx++) {
            V1SharedUpload att = mAtts.get(aIdx);
            if (att.path().isEmpty()) {
                continue;
            }
            String mime = att.mimeType().toLowerCase(Locale.US);
            if (mime.startsWith("audio/")) {
                continue;
            }
            if (aIdx == tappedAttIdx) {
                initialIndex = items.size();
            }
            String thumbnail = att.thumbnailOrNull();
            String resolvedThumb = (thumbnail != null && !thumbnail.isEmpty())
                    ? resolveAssetUrl(thumbnail)
                    : null;
            items.add(new GalleryItem(
                    resolveAssetUrl(att.path()),
                    resolvedThumb,
                    mime,
                    senderName,
                    senderAvatar,
                    createdAtMs
            ));
        }
        FullscreenImageViewer.show(ctx, items, initialIndex);
    }
}