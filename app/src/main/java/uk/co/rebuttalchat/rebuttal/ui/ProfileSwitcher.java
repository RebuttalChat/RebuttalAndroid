package uk.co.rebuttalchat.rebuttal.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileStore;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.databinding.ItemProfileBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ProfileSwitcherBinding;

public class ProfileSwitcher extends BottomSheetDialogFragment {

    public interface Callbacks {
        void onProfileSelected(Profile profile);
        void onProfileLoggedOut(Profile profile);
        void onProfileDeleted(Profile profile);
        void onAddProfileRequested();
    }

    private ProfileSwitcherBinding binding;
    private Callbacks callbacks;

    public void setCallbacks(Callbacks callbacks) {
        this.callbacks = callbacks;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = ProfileSwitcherBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ProfileStore store = SessionRepository.getInstance(requireContext()).getProfileStore();
        List<Profile> profiles = store.listAll();
        Profile active = store.getActive();
        ProfileId activeId = active != null ? active.profileId : null;

        binding.rvProfiles.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvProfiles.setAdapter(new ProfileAdapter(
                profiles,
                activeId,
                profile -> {
                    dismiss();
                    if (callbacks != null) {
                        callbacks.onProfileSelected(profile);
                    }
                },
                profile -> showProfileActionsDialog(store, profile)
        ));

        binding.btnAddProfile.setOnClickListener(v -> {
            dismiss();
            if (callbacks != null) {
                callbacks.onAddProfileRequested();
            }
        });


    }

    private void showProfileActionsDialog(ProfileStore store, Profile profile) {
        String label = (profile.userName != null && !profile.userName.isEmpty())
                ? (profile.userName + " @ " + profile.serverName)
                : profile.serverName;

        boolean isLoggedIn = profile.authState == Profile.AuthState.AUTHENTICATED;
        String[] options = isLoggedIn
                ? new String[]{getString(R.string.log_out), getString(R.string.delete)}
                : new String[]{getString(R.string.delete)};

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(label)
                .setItems(options, (dialog, which) -> {
                    String choice = options[which];
                    ProfileId pid = profile.profileId;
                    if ("Log Out".equals(choice)) {
                        SessionRepository.getInstance(requireContext()).dispatch(new SessionAction.Logout(pid));
                        dismiss();
                        if (callbacks != null) {
                            callbacks.onProfileLoggedOut(profile);
                        }
                    } else if ("Delete".equals(choice)) {
                        SessionRepository.getInstance(requireContext()).dispatch(new SessionAction.DeleteProfile(pid));
                        dismiss();
                        if (callbacks != null) {
                            callbacks.onProfileDeleted(profile);
                        }
                    }
                })
                .show();
    }

    private static final class ProfileAdapter extends RecyclerView.Adapter<ProfileAdapter.VH> {
        interface OnClick { void onClick(Profile p); }
        interface OnLongClick { void onLongClick(Profile p); }

        private final List<Profile> items;
        private final ProfileId activeId;
        private final OnClick onClick;
        private final OnLongClick onLongClick;

        ProfileAdapter(List<Profile> items, ProfileId activeId, OnClick onClick, OnLongClick onLongClick) {
            this.items = items;
            this.activeId = activeId;
            this.onClick = onClick;
            this.onLongClick = onLongClick;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemProfileBinding b = ItemProfileBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new VH(b);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Profile p = items.get(position);
            String title = (p.userName != null && !p.userName.isEmpty())
                    ? (p.userName + " @ " + p.serverName)
                    : p.serverName;
            String stateLabel = p.authState == Profile.AuthState.AUTHENTICATED ? "" : holder.itemView.getContext().getString(R.string.not_logged_in_postfix);
            holder.b.tvProfileTitle.setText(title);
            holder.b.tvProfileSubtitle.setText(p.authority + stateLabel);
            holder.b.tvProfileActiveBadge.setVisibility(
                    p.profileId.equals(activeId) ? View.VISIBLE : View.GONE);

            holder.itemView.setOnClickListener(v -> onClick.onClick(p));
            holder.itemView.setOnLongClickListener(v -> {
                onLongClick.onLongClick(p);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final ItemProfileBinding b;
            VH(ItemProfileBinding b) { super(b.getRoot()); this.b = b; }
        }
    }
}
