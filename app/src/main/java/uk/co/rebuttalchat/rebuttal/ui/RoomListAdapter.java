package uk.co.rebuttalchat.rebuttal.ui;

import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;


import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.ItemRoomBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;


public final class RoomListAdapter extends RecyclerView.Adapter<RoomListAdapter.VH> {
    public interface OnRoomClick { void onRoomSelected(V1SharedRoom room); }
    public interface OnRoomLongClick { void onRoomLongClicked(View anchor, V1SharedRoom room); }
    public interface OnStartDragListener { void onStartDrag(RecyclerView.ViewHolder viewHolder); }

    private OnRoomLongClick longClickListener;
    private OnStartDragListener startDragListener;
    private boolean canReorder = false;
    @Nullable
    private ProfileId profileId;
    @Nullable
    private SessionState sessionState;

    private final List<V1SharedRoom> items = new ArrayList<>();
    private final OnRoomClick listener;

    public RoomListAdapter(OnRoomClick listener) {
        this.listener = listener;
    }
    public void setSessionState(@Nullable ProfileId profileId, @Nullable SessionState state) {
        this.profileId = profileId;
        this.sessionState = state;
    }

    public void submitList(List<V1SharedRoom> rooms) {
        this.items.clear();
        if (rooms != null) {
            this.items.addAll(rooms);
        }
        notifyDataSetChanged();
    }

    public void setCanReorder(boolean canReorder) {
        if (this.canReorder != canReorder) {
            this.canReorder = canReorder;
            notifyDataSetChanged();
        }
    }

    public void setOnStartDragListener(OnStartDragListener listener) {
        this.startDragListener = listener;
    }

    public void moveItem(int fromPosition, int toPosition) {
        if (fromPosition < 0 || fromPosition >= items.size()
                || toPosition < 0 || toPosition >= items.size()) {
            return;
        }
        Collections.swap(items, fromPosition, toPosition);
        notifyItemMoved(fromPosition, toPosition);
    }

    public List<V1SharedRoom> currentItems() {
        return List.copyOf(items);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemRoomBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        V1SharedRoom room = items.get(position);
        boolean isVoice = room.type() == V1SharedRoomType.VOICE;
        holder.b.ivRoomIcon.setImageResource(
                isVoice ? R.drawable.ic_room_voice : R.drawable.ic_room_text);
        String displayName = sessionState != null
                ? sessionState.resolveRoomName(room)
                : (room.name() != null && !room.name().isEmpty() ? room.name() : "Direct Message");
        holder.b.tvRoomName.setText(displayName);
        boolean isMuted = profileId != null
                && new ClientPreferences(holder.itemView.getContext())
                .isRoomMuted(profileId, room.id());
        holder.b.ivRoomMuted.setVisibility(isMuted ? View.VISIBLE : View.GONE);
        holder.itemView.setOnClickListener(v -> listener.onRoomSelected(room));
        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) {
                longClickListener.onRoomLongClicked(v, room);
                return true;
            }
            return false;
        });
        int peerCount = room.peers() != null ? room.peers().size() : 0;
        if (isVoice && peerCount > 0) {
            holder.b.tvRoomPeerCount.setVisibility(View.VISIBLE);
            holder.b.tvRoomPeerCount.setText(String.valueOf(peerCount));
        } else {
            holder.b.tvRoomPeerCount.setVisibility(View.GONE);
        }

        if (canReorder) {
            holder.b.ivRoomDragHandle.setVisibility(View.VISIBLE);
            holder.b.ivRoomDragHandle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && startDragListener != null) {
                    startDragListener.onStartDrag(holder);
                }
                return false;
            });
        } else {
            holder.b.ivRoomDragHandle.setVisibility(View.GONE);
            holder.b.ivRoomDragHandle.setOnTouchListener(null);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ItemRoomBinding b;
        VH(ItemRoomBinding b) { super(b.getRoot()); this.b = b; }
    }

    public void setOnRoomLongClickListener(OnRoomLongClick listener) {
        this.longClickListener = listener;
    }

}
