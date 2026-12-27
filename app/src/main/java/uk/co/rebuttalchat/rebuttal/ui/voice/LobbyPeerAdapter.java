package uk.co.rebuttalchat.rebuttal.ui.voice;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import uk.co.rebuttalchat.rebuttal.databinding.ItemUserBinding;

public final class LobbyPeerAdapter extends RecyclerView.Adapter<LobbyPeerViewHolder> {
    private List<LobbyEntry> items = List.of();

    @SuppressLint("NotifyDataSetChanged")
    public void submitList(@NonNull List<LobbyEntry> list) {
        this.items = list;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public LobbyPeerViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemUserBinding binding = ItemUserBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new LobbyPeerViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull LobbyPeerViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }
}
