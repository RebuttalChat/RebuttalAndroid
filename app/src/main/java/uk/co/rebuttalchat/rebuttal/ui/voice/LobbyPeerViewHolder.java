package uk.co.rebuttalchat.rebuttal.ui.voice;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.ItemUserBinding;

public final class LobbyPeerViewHolder extends RecyclerView.ViewHolder {
    private final ItemUserBinding binding;

    public LobbyPeerViewHolder(@NonNull ItemUserBinding binding) {
        super(binding.getRoot());
        this.binding = binding;
    }

    public void bind(@NonNull LobbyEntry entry) {
        binding.tvUserName.setText(entry.displayName());
        String avatarUrl = entry.avatarUrl();
        if (avatarUrl != null && !avatarUrl.isEmpty()) {
            Glide.with(binding.ivUserAvatar)
                    .load(avatarUrl)
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .into(binding.ivUserAvatar);
        } else {
            binding.ivUserAvatar.setImageResource(R.drawable.ic_launcher_foreground);
        }
    }
}
