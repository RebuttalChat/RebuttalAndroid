package uk.co.rebuttalchat.rebuttal.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.List;


import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.ItemRoomBinding;

public final class RoomListAdapter extends RecyclerView.Adapter<RoomListAdapter.VH> {
    public interface OnRoomClick { void onRoomSelected(V1SharedRoom room); }
    public interface OnRoomLongClick { void onRoomLongClicked(View anchor, V1SharedRoom room); }
    private OnRoomLongClick longClickListener;

    private List<V1SharedRoom> items = Collections.emptyList();
    private final OnRoomClick listener;

    public RoomListAdapter(OnRoomClick listener) {
        this.listener = listener;
    }

    public void submitList(List<V1SharedRoom> rooms) {
        this.items = rooms;
        notifyDataSetChanged();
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
        holder.b.tvRoomName.setText(room.name());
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
