package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ServerEndpoint;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageBubbleBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemMessageClassicBinding;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public final class MessageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_BUBBLE = 1;
    private static final int TYPE_CLASSIC = 2;
    private static final int TYPE_GAP = 3;

    public record SegmentGap(int fromIdx, int toIdx) {
        public int missingCount() {
            return Math.max(1, (toIdx - fromIdx) + 1);
        }
    }

    public interface OnSegmentGapListener {
        void onSegmentGapVisible(SegmentGap gap);
    }

    private final List<V1SharedMessageReal> messages = new ArrayList<>();
    private final List<Object> displayItems = new ArrayList<>();
    private final String serverAuthority;
    private UserId myUserId;
    private SessionState sessionState;
    private ThemeManager.ChatLayoutMode layoutMode;
    private boolean isOnline = false;

    public interface OnMessageLongClickListener {
        void onMessageLongClicked(View anchor, V1SharedMessageReal msg, @Nullable String resolvedImageUrl);
    }

    private OnMessageLongClickListener longClickListener;
    private OnSegmentGapListener gapListener;

    public void setOnMessageLongClickListener(OnMessageLongClickListener listener) {
        this.longClickListener = listener;
    }

    public void setOnSegmentGapListener(OnSegmentGapListener listener) {
        this.gapListener = listener;
    }

    public void setOnline(boolean online) {
        if (this.isOnline != online) {
            this.isOnline = online;
            notifyDataSetChanged();
        }
    }

    public MessageAdapter(String serverAuthority, ThemeManager.ChatLayoutMode layoutMode) {
        this.serverAuthority = serverAuthority;
        this.layoutMode = layoutMode;
    }

    public void setContextState(UserId myUserId, SessionState state, ThemeManager.ChatLayoutMode mode) {
        this.myUserId = myUserId;
        this.sessionState = state;
        if (this.layoutMode != mode) {
            this.layoutMode = mode;
        }
        notifyDataSetChanged();
    }

    public void mergeBatch(List<V1SharedMessageReal> batch) {
        for (V1SharedMessageReal incoming : batch) {
            updateMessageInternal(incoming);
        }
        messages.sort(Comparator.comparingInt(m -> m.idx() != null ? m.idx() : Integer.MAX_VALUE));
        rebuildDisplayItems();
        notifyDataSetChanged();
    }

    public void updateMessage(V1SharedMessageReal msg) {
        updateMessageInternal(msg);
        messages.sort(Comparator.comparingInt(m -> m.idx() != null ? m.idx() : Integer.MAX_VALUE));
        rebuildDisplayItems();
        notifyDataSetChanged();
    }

    private void rebuildDisplayItems() {
        displayItems.clear();
        Integer prevIdx = null;
        for (V1SharedMessageReal m : messages) {
            Integer idx = m.idx();
            if (prevIdx != null && idx != null && idx > prevIdx + 1) {
                displayItems.add(new SegmentGap(prevIdx + 1, idx - 1));
            }
            displayItems.add(m);
            if (idx != null) {
                prevIdx = idx;
            }
        }
    }

    private int updateMessageInternal(V1SharedMessageReal msg) {
        if (msg.idx() != null) {
            for (int i = 0; i < messages.size(); i++) {
                Integer currentIdx = messages.get(i).idx();
                if (currentIdx != null && currentIdx.equals(msg.idx())) {
                    messages.set(i, msg);
                    return i;
                }
            }
        }
        messages.add(msg);
        return -1;
    }

    public Integer getOldestIdx() {
        for (V1SharedMessageReal m : messages) {
            if (m.idx() != null) return m.idx();
        }
        return null;
    }

    @Override
    public int getItemViewType(int position) {
        if (displayItems.get(position) instanceof SegmentGap) {
            return TYPE_GAP;
        }
        return layoutMode == ThemeManager.ChatLayoutMode.CLASSIC_LEFT ? TYPE_CLASSIC : TYPE_BUBBLE;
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
        if (viewType == TYPE_CLASSIC) {
            return new ClassicVH(ItemMessageClassicBinding.inflate(inf, parent, false));
        }
        return new BubbleVH(ItemMessageBubbleBinding.inflate(inf, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Object item = displayItems.get(position);
        if (holder instanceof GapVH gvh && item instanceof SegmentGap gap) {
            int count = gap.missingCount();
            gvh.tv.setText(isOnline
                    ? ("Loading " + count + (count == 1 ? " missing message…" : " missing messages…"))
                    : (count + (count == 1 ? " message not cached (offline)" : " messages not cached (offline)")));
            if (isOnline && gapListener != null) {
                gapListener.onSegmentGapVisible(gap);
            }
            return;
        }
        V1SharedMessageReal msg = (V1SharedMessageReal) item;
        boolean isMine = myUserId != null && msg.userId() != null && myUserId.equals(msg.userId());
        String senderName = resolveSenderName(msg);
        String avatarUrl = resolveAvatarUrl(msg);
        boolean isTagged = myUserId != null && msg.tags() != null && msg.tags().contains(myUserId);
        holder.itemView.setBackgroundColor(isTagged
                ? MaterialColors.getColor(
                holder.itemView, com.google.android.material.R.attr.colorSecondaryContainer)
                : Color.TRANSPARENT);

        String img = isWebhookMessage(msg) ? null : msg.img();
        String resolvedImg = (img != null && !img.isEmpty()) ? resolveAssetUrl(img) : null;

        View.OnLongClickListener msgLongClick = v -> {
            if (longClickListener != null) {
                longClickListener.onMessageLongClicked(v, msg, resolvedImg);
                return true;
            }
            return false;
        };
        holder.itemView.setOnLongClickListener(msgLongClick);

        if (holder instanceof BubbleVH bvh) {
            bvh.b.layoutBubbleLeftSpacer.setVisibility(isMine ? View.VISIBLE : View.GONE);
            bvh.b.layoutBubbleRightSpacer.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.ivBubbleAvatar.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.tvBubbleSender.setVisibility(isMine ? View.GONE : View.VISIBLE);
            bvh.b.tvBubbleSender.setText(senderName);

            if (!isMine) {
                loadAvatar(bvh.b.ivBubbleAvatar, avatarUrl);
            }

            bindTextAndAttachments(
                    bvh.itemView.getContext(),
                    msg,
                    resolvedImg,
                    msgLongClick,
                    bvh.b.tvBubbleText,
                    bvh.b.ivBubbleAttachment,
                    bvh.b.tvBubbleLink
            );
        } else if (holder instanceof ClassicVH cvh) {
            cvh.b.tvClassicSender.setText(senderName);
            cvh.b.tvClassicIdx.setText(msg.idx() != null ? ("#" + msg.idx()) : "");
            loadAvatar(cvh.b.ivClassicAvatar, avatarUrl);

            bindTextAndAttachments(
                    cvh.itemView.getContext(),
                    msg,
                    resolvedImg,
                    msgLongClick,
                    cvh.b.tvClassicText,
                    cvh.b.ivClassicAttachment,
                    cvh.b.tvClassicLink
            );
        }
    }

    private void bindTextAndAttachments(
            Context ctx,
            V1SharedMessageReal msg,
            @Nullable String resolvedImg,
            View.OnLongClickListener msgLongClick,
            TextView tvText,
            ImageView ivAttachment,
            TextView tvLink
    ) {
        String text = msg.text();
        if (text != null && !text.isEmpty()) {
            tvText.setVisibility(View.VISIBLE);
            tvText.setText(MessageMarkupParser.parse(text));
        } else {
            tvText.setVisibility(View.GONE);
        }

        if (resolvedImg != null) {
            ivAttachment.setVisibility(View.VISIBLE);

            Glide.with(ivAttachment)
                    .load(resolvedImg)
                    .placeholder(R.drawable.bg_image_placeholder)
                    .into(ivAttachment);

            ivAttachment.setOnClickListener(null);
            ivAttachment.setOnLongClickListener(msgLongClick);
        } else {
            ivAttachment.setVisibility(View.GONE);
            ivAttachment.setOnClickListener(null);
            ivAttachment.setOnLongClickListener(null);
        }

        String url = msg.url();
        if (url != null && !url.isEmpty()) {
            tvLink.setVisibility(View.VISIBLE);
            tvLink.setText("🔗 " + url);
            String resolvedUrl = resolveAssetUrl(url);
            tvLink.setOnClickListener(v -> openExternalUrl(ctx, resolvedUrl));
        } else {
            tvLink.setVisibility(View.GONE);
            tvLink.setOnClickListener(null);
        }
    }

    private String resolveAssetUrl(String raw) {
        if (raw.startsWith("https://") || raw.startsWith("http://")) return raw;
        try {
            return ServerEndpoint.parse(serverAuthority).resolveHttpsAsset(raw);
        } catch (Exception e) {
            return raw;
        }
    }

    private String resolveSenderName(V1SharedMessageReal msg) {
        if (msg.userName() != null && !msg.userName().isEmpty()) return msg.userName();
        if (msg.userId() != null && sessionState != null) return sessionState.findUserName(msg.userId());
        return "System";
    }

    private static boolean isWebhookMessage(V1SharedMessageReal msg) {
        return "webhook".equals(msg.type());
    }

    private String resolveAvatarUrl(V1SharedMessageReal msg) {
        if (isWebhookMessage(msg)) {
            return (msg.img() != null && !msg.img().isEmpty()) ? resolveAssetUrl(msg.img()) : null;
        }
        if (msg.userId() == null || sessionState == null) return null;
        for (V1SharedUser u : sessionState.users) {
            if (u.id().equals(msg.userId())) {
                return u.avatar() != null ? resolveAssetUrl(u.avatar()) : null;
            }
        }
        return null;
    }


    private static void loadAvatar(ImageView target, String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(target)
                    .load(url)
                    .circleCrop()
                    .placeholder(android.R.drawable.sym_def_app_icon)
                    .into(target);
        } else {
            target.setImageResource(android.R.drawable.sym_def_app_icon);
        }
    }

    private static void openExternalUrl(Context ctx, String url) {
        try {
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {}
    }

    @Override
    public int getItemCount() {
        return displayItems.size();
    }

    static final class GapVH extends RecyclerView.ViewHolder {
        final TextView tv;
        GapVH(TextView tv) { super(tv); this.tv = tv; }
    }

    static final class BubbleVH extends RecyclerView.ViewHolder {
        final ItemMessageBubbleBinding b;
        BubbleVH(ItemMessageBubbleBinding b) { super(b.getRoot()); this.b = b; }
    }

    static final class ClassicVH extends RecyclerView.ViewHolder {
        final ItemMessageClassicBinding b;
        ClassicVH(ItemMessageClassicBinding b) { super(b.getRoot()); this.b = b; }
    }
}

