package uk.co.rebuttalchat.rebuttal.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.signature.ObjectKey;

import java.util.List;

import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.databinding.ItemProfileBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;


public class ProfileAdapter extends RecyclerView.Adapter<ProfileAdapter.VH> {
    interface OnClick {
        void onClick(Profile p);
    }

    interface OnLongClick {
        void onLongClick(Profile p);
    }
    private final List<Profile> items;
    private final ProfileId activeId;
    private final ProfileCache profileCache;
    private final OnClick onClick;
    private final OnLongClick onLongClick;

    public ProfileAdapter(
            List<Profile> items,
            ProfileId activeId,
            ProfileCache profileCache,
            ProfileAdapter.OnClick onClick,
            ProfileAdapter.OnLongClick onLongClick
    ) {
        this.items = items;
        this.activeId = activeId;
        this.profileCache = profileCache;
        this.onClick = onClick;
        this.onLongClick = onLongClick;
    }
    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemProfileBinding b = ItemProfileBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        VH vh = new VH(b);
        vh.itemView.setOnClickListener(v -> {
            int pos = vh.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                onClick.onClick(items.get(pos));
            }
        });
        vh.itemView.setOnLongClickListener(v -> {
            int pos = vh.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                onLongClick.onLongClick(items.get(pos));
            }
            return true;
        });
        return vh;
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Profile p = items.get(position);
        String title = (p.userName != null && !p.userName.isEmpty())
                ? (p.userName + " @ " + p.serverName)
                : p.serverName;
        String stateLabel = p.authState == Profile.AuthState.AUTHENTICATED
                ? ""
                : holder.itemView.getContext().getString(R.string.not_logged_in_postfix);
        holder.b.tvProfileTitle.setText(title);
        holder.b.tvProfileSubtitle.setText(p.authority + stateLabel);
        holder.b.tvProfileActiveBadge.setVisibility(
                p.profileId.equals(activeId) ? View.VISIBLE : View.GONE);

        ClientPreferences prefs = new ClientPreferences(holder.itemView.getContext());
        String themeSig = prefs.getThemeFamily().name() + "_" + prefs.isLightTheme();
        String iconUrl = profileCache.getServerIconUrl(p);
        Glide.with(holder.itemView.getContext())
                .load(iconUrl)
                .signature(new ObjectKey(themeSig))
                .placeholder(R.drawable.ic_launcher_foreground)
                .fallback(R.drawable.ic_launcher_foreground)
                .fitCenter()
                .error(R.drawable.ic_launcher_foreground)
                .into(holder.b.ivProfileServerIcon);

    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        Glide.with(holder.itemView.getContext()).clear(holder.b.ivProfileServerIcon);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ItemProfileBinding b;

        VH(ItemProfileBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}