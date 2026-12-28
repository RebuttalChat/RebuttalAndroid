package uk.co.rebuttalchat.rebuttal.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.Collections;
import java.util.List;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.databinding.ItemUserBinding;

public final class UserListAdapter extends RecyclerView.Adapter<UserListAdapter.VH> {
    private List<V1SharedUser> items = Collections.emptyList();
    public interface OnUserLongClickListener {
        void onUserLongClicked(View anchor, V1SharedUser user);
    }
    private OnUserLongClickListener longClickListener;

    public void submitList(List<V1SharedUser> users) {
        this.items = users;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemUserBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        V1SharedUser user = items.get(position);
        holder.b.tvUserName.setText(user.name());
        holder.b.tvUserName.setAlpha(user.status() ? 1.0f : 0.55f);

        String avatar = user.avatarOrNull();
        if (avatar != null && !avatar.isEmpty()) {
            Glide.with(holder.b.ivUserAvatar)
                    .load(avatar)
                    .circleCrop()
                    .placeholder(R.drawable.ic_launcher_foreground)
                    .into(holder.b.ivUserAvatar);
        } else {
            holder.b.ivUserAvatar.setImageResource(R.drawable.ic_launcher_foreground);
        }
        holder.itemView.setOnClickListener(v -> {
            if (clickListener != null) {
                clickListener.onUserClicked(user);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) {
                longClickListener.onUserLongClicked(v, user);
                return true;
            }
            return false;
        });
    }

    public interface OnUserClickListener {
        void onUserClicked(V1SharedUser user);
    }

    private final OnUserClickListener clickListener;

    public UserListAdapter(OnUserClickListener clickListener) {
        this.clickListener = clickListener;
    }


    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ItemUserBinding b;
        VH(ItemUserBinding b) { super(b.getRoot()); this.b = b; }
    }


    public void setOnUserLongClickListener(OnUserLongClickListener listener) {
        this.longClickListener = listener;
    }

}
