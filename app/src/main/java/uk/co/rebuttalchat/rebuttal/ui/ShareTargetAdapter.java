package uk.co.rebuttalchat.rebuttal.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.List;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.CachedRoom;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.databinding.ItemRoomBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemShareInfoNoteBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemShareProfileHeaderBinding;

public final class ShareTargetAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_HEADER = 1;
    private static final int TYPE_ROOM = 2;
    private static final int TYPE_NOTE = 3;

    public interface OnTargetSelectedListener {
        void onTargetSelected(@NonNull Profile profile, @NonNull CachedRoom room);
    }

    private final ProfileCache roomCache;
    private final OnTargetSelectedListener listener;
    private List<ShareTargetRow> items = List.of();

    public ShareTargetAdapter(@NonNull ProfileCache roomCache, @NonNull OnTargetSelectedListener listener) {
        this.roomCache = roomCache;
        this.listener = listener;
    }

    public void submit(@NonNull List<ShareTargetRow> rows) {
        this.items = rows;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        ShareTargetRow row = items.get(position);
        if (row instanceof ShareTargetRow.ProfileHeader) {
            return TYPE_HEADER;
        }
        if (row instanceof ShareTargetRow.RoomTarget) {
            return TYPE_ROOM;
        }
        return TYPE_NOTE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderViewHolder(ItemShareProfileHeaderBinding.inflate(inf, parent, false));
        }
        if (viewType == TYPE_ROOM) {
            RoomViewHolder vh = new RoomViewHolder(ItemRoomBinding.inflate(inf, parent, false));
            vh.itemView.setOnClickListener(clicked -> {
                int pos = vh.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION && items.get(pos) instanceof ShareTargetRow.RoomTarget rt) {
                    listener.onTargetSelected(rt.profile(), rt.room());
                }
            });
            return vh;
        }
        return new NoteViewHolder(ItemShareInfoNoteBinding.inflate(inf, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ShareTargetRow row = items.get(position);
        if (row instanceof ShareTargetRow.ProfileHeader h && holder instanceof HeaderViewHolder hvh) {
            hvh.binding.dividerProfileTop.setVisibility(position == 0 ? View.GONE : View.VISIBLE);
            hvh.binding.tvShareServerTitle.setText(h.label());
            hvh.binding.tvShareServerStatus.setText(R.string.connecting);
            hvh.binding.tvShareServerStatus.setVisibility(h.loading() ? View.VISIBLE : View.GONE);

            Glide.with(hvh.binding.ivShareServerIcon)
                    .load(roomCache.getServerIconUrl(h.profile()))
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .fallback(R.drawable.ic_launcher_foreground)
                    .error(R.drawable.ic_launcher_foreground)
                    .fitCenter()
                    .into(hvh.binding.ivShareServerIcon);
        } else if (row instanceof ShareTargetRow.RoomTarget rt && holder instanceof RoomViewHolder rvh) {
            rvh.binding.tvRoomName.setText(rt.room().name());
        } else if (row instanceof ShareTargetRow.InfoNote note && holder instanceof NoteViewHolder nvh) {
            nvh.binding.tvShareInfoNote.setText(note.text());
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static final class HeaderViewHolder extends RecyclerView.ViewHolder {
        final ItemShareProfileHeaderBinding binding;

        HeaderViewHolder(@NonNull ItemShareProfileHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final class RoomViewHolder extends RecyclerView.ViewHolder {
        final ItemRoomBinding binding;

        RoomViewHolder(@NonNull ItemRoomBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            binding.ivRoomIcon.setImageResource(R.drawable.ic_room_text);
        }
    }

    private static final class NoteViewHolder extends RecyclerView.ViewHolder {
        final ItemShareInfoNoteBinding binding;

        NoteViewHolder(@NonNull ItemShareInfoNoteBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}