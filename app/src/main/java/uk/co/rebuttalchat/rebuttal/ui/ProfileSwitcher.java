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
                SessionRepository.getInstance(requireContext()).getRoomCache(),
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
}
