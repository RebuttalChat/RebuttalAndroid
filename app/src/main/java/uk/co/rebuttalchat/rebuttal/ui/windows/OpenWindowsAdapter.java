package uk.co.rebuttalchat.rebuttal.ui.windows;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;

import uk.co.rebuttalchat.rebuttal.databinding.ItemRoomBinding;

public final class OpenWindowsAdapter extends RecyclerView.Adapter<OpenWindowsAdapter.VH> {
    public interface OnWindowClick {
        void onWindowClicked(WindowSummary window);
    }

    private List<WindowSummary> items = Collections.emptyList();
    private final OnWindowClick listener;

    public OpenWindowsAdapter(OnWindowClick listener) {
        this.listener = listener;
    }

    public void submitList(List<WindowSummary> windows) {
        this.items = windows != null ? windows : Collections.emptyList();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemRoomBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        WindowSummary win = items.get(position);
        holder.b.ivRoomIcon.setImageResource(android.R.drawable.ic_menu_agenda);
        holder.b.tvRoomName.setText(win.title());
        holder.b.tvRoomPeerCount.setVisibility(View.GONE);
        holder.itemView.setOnClickListener(v -> listener.onWindowClicked(win));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ItemRoomBinding b;
        VH(ItemRoomBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}
