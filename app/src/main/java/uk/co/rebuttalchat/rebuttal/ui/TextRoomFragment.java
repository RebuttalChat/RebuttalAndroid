package uk.co.rebuttalchat.rebuttal.ui;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.RoomMessageListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.FragmentTextRoomBinding;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;

public final class TextRoomFragment extends Fragment
        implements SessionEventListener,
        RoomMessageListener {
    private static final String ARG_PROFILE_ID = "profile_id";
    private static final String ARG_ROOM_ID = "room_id";
    private static final String ARG_IS_BUBBLE = "is_bubble";

    private Uri pendingImageUri;
    private Uri cameraCaptureUri;

    public static TextRoomFragment newInstance(ProfileId profileId, RoomId roomId) {
        return newInstance(profileId, roomId, false);
    }

    public static TextRoomFragment newInstance(ProfileId profileId, RoomId roomId, boolean isBubble) {
        TextRoomFragment f = new TextRoomFragment();
        Bundle args = new Bundle();
        if (profileId != null) {
            args.putString(ARG_PROFILE_ID, profileId.toString());
        }
        args.putString(ARG_ROOM_ID, roomId.toString());
        args.putBoolean(ARG_IS_BUBBLE, isBubble);
        f.setArguments(args);
        return f;
    }

    private final ExecutorService ioExecutor =
            Executors.newSingleThreadExecutor();

    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    attachImageUri(uri);
                }
            });

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (success && cameraCaptureUri != null) {
                    attachImageUri(cameraCaptureUri);
                }
            });

    private FragmentTextRoomBinding binding;
    private SessionRepository repo;
    private ProfileId profileId;
    private RoomId roomId;
    private boolean isBubble;
    private MessageAdapter adapter;
    private LinearLayoutManager layoutManager;
    private final Map<UserId, String> pendingTags = new LinkedHashMap<>();

    private boolean initialLoadDone = false;
    private boolean loadingOlder = false;
    private boolean isInitialBackfilling = true;
    private boolean followLatest = true;
    private int currentLowestSegment = Integer.MAX_VALUE;
    private final Set<Integer> requestedGapSegments = new HashSet<>();

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = SessionRepository.getInstance(requireContext());
        Bundle args = requireArguments();
        roomId = RoomId.of(UUID.fromString(args.getString(ARG_ROOM_ID)));
        isBubble = args.getBoolean(ARG_IS_BUBBLE, false);
        profileId = ProfileId.parse(args.getString(ARG_PROFILE_ID));
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentTextRoomBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        Profile boundProfile = repo.findProfile(profileId);
        String authority = boundProfile != null ? boundProfile.authority : "";
        ThemeManager.ChatLayoutMode layoutMode = ThemeManager.getChatLayoutMode(requireContext());

        adapter = new MessageAdapter(authority, layoutMode);
        adapter.setOnSegmentGapListener(gap -> {
            int seg = gap.toIdx() <= 0 ? 0 : (gap.toIdx() - 1) / 5;
            if (profileId != null && requestedGapSegments.add(seg)) {
                repo.dispatch(new SessionAction.FetchMessageHistory(
                        profileId,
                        roomId,
                        seg
                ));
            }
        });
        adapter.setOnMessageLongClickListener((anchor, msg, resolvedImageUrl) ->
                ContextMenuHelper.showMessageMenu(
                        requireContext(), anchor, profileId, roomId, msg, resolvedImageUrl));
        adapter.setOnline(repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1);
        layoutManager = new LinearLayoutManager(requireContext());
        layoutManager.setStackFromEnd(true);

        binding.rvMessages.setLayoutManager(layoutManager);
        binding.rvMessages.setAdapter(adapter);

        binding.btnAttachImage.setOnClickListener(this::showAttachMenu);
        binding.layoutPendingAttachment.setOnClickListener(v -> clearPendingAttachment());

        binding.fabScrollToBottom.setOnClickListener(v -> {
            followLatest = true;
            binding.fabScrollToBottom.hide();
            if (adapter.getItemCount() > 0) {
                binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
            }
        });

        binding.rvMessages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy < 0 && layoutManager.findFirstVisibleItemPosition() <= 3) {
                    maybeLoadOlderSegment();
                }
                if (!isInitialBackfilling && followLatest && rv.canScrollVertically(1)) {
                    followLatest = false;
                    binding.fabScrollToBottom.show();
                }
            }

            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    isInitialBackfilling = false;
                    if (!rv.canScrollVertically(-1)) {
                        maybeLoadOlderSegment();
                    }
                }
            }
        });

        binding.tvPendingTags.setOnClickListener(v -> {
            pendingTags.clear();
            updatePendingTagsBanner();
        });

        binding.btnSendMessage.setOnClickListener(v -> sendCurrentInput());
        updatePermissionsUi(repo.getSessionState(profileId));

        List<V1SharedMessageReal> cached = repo.getRoomCache().getCachedRoomMessages(profileId, roomId);
        if (!cached.isEmpty()) {
            adapter.mergeBatch(cached);
            initialLoadDone = true;
            binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
        }

        if (pendingImageUri != null) {
            attachImageUri(pendingImageUri);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        repo.addListener(this);
        repo.getRoomCache().addMessageListener(this);
        if (!isBubble) {
            repo.setViewingRoom(profileId, roomId);
        }

        SessionState state = repo.getSessionState(profileId);
        adapter.setContextState(
                state.myUserId,
                state,
                ThemeManager.getChatLayoutMode(requireContext())
        );
        updatePermissionsUi(state);

        List<V1SharedMessageReal> cached = repo.getRoomCache().getCachedRoomMessages(profileId, roomId);
        if (!cached.isEmpty()) {
            adapter.mergeBatch(cached);
        }
        boolean onlineNow = repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1;
        adapter.setOnline(onlineNow);
        if (onlineNow && profileId != null) {
            requestedGapSegments.clear();
            repo.dispatch(new SessionAction.FetchMessageHistory(
                    profileId,
                    roomId,
                    null
            ));
        }

    }

    @Override
    public void onStop() {
        if (!isBubble) {
            repo.setViewingRoom(profileId, null);
        }
        repo.getRoomCache().removeMessageListener(this);
        repo.removeListener(this);
        super.onStop();
    }


    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        ioExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onSessionEvent(SessionEvent event) {
        if (binding == null || profileId == null) {
            return;
        }
        if (event instanceof SessionEvent.PhaseChanged pc && pc.profileId().equals(profileId)) {
            boolean onlineNow = pc.phase() == ConnectionPhase.CONNECTED_V1;
            adapter.setOnline(onlineNow);
            if (onlineNow) {
                requestedGapSegments.clear();
                repo.dispatch(new SessionAction.FetchMessageHistory(
                        pc.profileId(),
                        roomId,
                        null
                ));
            }
        } else if (event instanceof SessionEvent.StateUpdated su && su.profileId().equals(profileId)) {
            adapter.setContextState(
                    su.state().myUserId,
                    su.state(),
                    ThemeManager.getChatLayoutMode(requireContext())
            );
            updatePermissionsUi(su.state());
        }
    }


    public void onRoomMessagesUpdated(
            ProfileId updatedProfileId,
            RoomId updatedRoomId,
            List<V1SharedMessageReal> allCachedMessages,
            @Nullable Integer updatedSegment
    ) {
        if (binding == null || !updatedProfileId.equals(profileId) || !updatedRoomId.equals(roomId)) {
            return;
        }

        if (updatedSegment != null) {
            loadingOlder = false;
            if (updatedSegment < currentLowestSegment) {
                currentLowestSegment = updatedSegment;
            }
        }

        int prevCount = adapter.getItemCount();
        int firstVisible = layoutManager.findFirstVisibleItemPosition();
        View topView = firstVisible >= 0 ? layoutManager.findViewByPosition(firstVisible) : null;
        int topOffset = topView != null ? topView.getTop() : 0;

        adapter.mergeBatch(allCachedMessages);
        initialLoadDone = true;
        int addedCount = adapter.getItemCount() - prevCount;

        if (updatedSegment != null) {
            if (isInitialBackfilling) {
                if (adapter.getItemCount() > 0) {
                    binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
                }
                binding.rvMessages.post(() -> {
                    if (binding == null) {
                        return;
                    }
                    if (!binding.rvMessages.canScrollVertically(-1) && currentLowestSegment > 0) {
                        maybeLoadOlderSegment();
                    } else {
                        isInitialBackfilling = false;
                        if (adapter.getItemCount() > 0) {
                            binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
                        }
                    }
                });
            } else if (addedCount > 0 && firstVisible >= 0) {
                layoutManager.scrollToPositionWithOffset(firstVisible + addedCount, topOffset);
            }
        } else if (followLatest && adapter.getItemCount() > 0) {
            binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
        }
    }
    public void tagUser(V1SharedUser user) {
        if (binding == null || user == null) {
            return;
        }
        pendingTags.put(user.id(), user.name());
        updatePendingTagsBanner();
        String insertion = "@" + user.name() + " ";
        Editable editable = binding.etMessageInput.getText();
        if (editable != null) {
            int start = Math.max(binding.etMessageInput.getSelectionStart(), 0);
            int end = Math.max(binding.etMessageInput.getSelectionEnd(), 0);
            int insertAt = Math.min(start, end);
            editable.replace(insertAt, Math.max(start, end), insertion);
            binding.etMessageInput.setSelection(insertAt + insertion.length());
        } else {
            binding.etMessageInput.setText(insertion);
        }
        binding.etMessageInput.requestFocus();
    }
    private void updatePendingTagsBanner() {
        if (pendingTags.isEmpty()) {
            binding.tvPendingTags.setVisibility(View.GONE);
        } else {
            List<String> formatted = new ArrayList<>(pendingTags.size());
            for (String name : pendingTags.values()) {
                formatted.add("@" + name);
            }
            binding.tvPendingTags.setVisibility(View.VISIBLE);
            binding.tvPendingTags.setText(String.join(", ", formatted));
        }
    }
    private void maybeLoadOlderSegment() {
        if (profileId == null || loadingOlder || currentLowestSegment <= 0 || currentLowestSegment == Integer.MAX_VALUE) {
            return;
        }
        loadingOlder = true;
        repo.dispatch(new SessionAction.FetchMessageHistory(
                profileId,
                roomId,
                currentLowestSegment - 1
        ));
    }

    private void sendCurrentInput() {
        if (profileId == null) {
            return;
        }
        String text = binding.etMessageInput.getText() == null
                ? "" : binding.etMessageInput.getText().toString().trim();
        Uri imageToSend = pendingImageUri;
        if (text.isEmpty() && imageToSend == null) {
            return;
        }
        final ProfileId targetProfile = profileId;
        final RoomId targetRoom = roomId;
        final List<UserId> tagsSnapshot = new ArrayList<>(pendingTags.size());
        tagsSnapshot.addAll(pendingTags.keySet());
        binding.etMessageInput.setText("");
        pendingTags.clear();
        updatePendingTagsBanner();
        clearPendingAttachment();
        followLatest = true;
        binding.fabScrollToBottom.hide();
        if (imageToSend == null) {
            repo.dispatch(new SessionAction.SendMessage(
                    targetProfile,
                    targetRoom,
                    text,
                    null,
                    tagsSnapshot,
                    null,
                    null
            ));
            return;
        }
        final String fileName = resolveFileName(imageToSend);
        final Context appCtx = requireContext().getApplicationContext();
        binding.btnSendMessage.setEnabled(false);
        ioExecutor.execute(() -> {
            try (InputStream is = appCtx.getContentResolver().openInputStream(imageToSend);
                 ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                if (is == null) {
                    throw new IOException("Unable to read image");
                }
                byte[] chunk = new byte[8192];
                int n;
                while ((n = is.read(chunk)) != -1) {
                    buffer.write(chunk, 0, n);
                }
                String base64 = Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP);

                requireActivity().runOnUiThread(() -> {
                    if (binding != null) {
                        binding.btnSendMessage.setEnabled(true);
                    }
                    repo.dispatch(new SessionAction.SendMessage(
                            targetProfile,
                            targetRoom,
                            text,
                            null,
                            tagsSnapshot,
                            fileName,
                            base64
                    ));
                });
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    if (binding != null) {
                        binding.btnSendMessage.setEnabled(true);
                    }
                    Toast.makeText(appCtx, "Failed to attach image: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }


    private void updatePermissionsUi(SessionState state) {
        boolean canSend = state.hasPerm("sendMessage");
        binding.btnSendMessage.setEnabled(canSend);
        binding.etMessageInput.setEnabled(canSend);
        binding.etMessageInput.setHint(canSend ? "Message..." : "You do not have permission to send messages");
    }
    private void showAttachMenu(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenu().add(0, 1, 0, "Choose from device");
        menu.getMenu().add(0, 2, 0, "Take photo");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                pickImageLauncher.launch("image/*");
                return true;
            } else if (item.getItemId() == 2) {
                launchCamera();
                return true;
            }
            return false;
        });
        menu.show();
    }
    private void launchCamera() {
        try {
            File dir = new File(requireContext().getCacheDir(), "camera");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File photoFile = new File(dir, "capture_" + System.currentTimeMillis() + ".jpg");
            cameraCaptureUri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getPackageName() + ".fileprovider",
                    photoFile
            );
            takePictureLauncher.launch(cameraCaptureUri);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Camera unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
    public void attachImageUri(Uri uri) {
        if (uri == null) {
            return;
        }
        this.pendingImageUri = uri;
        if (binding == null) {
            return;
        }
        binding.layoutPendingAttachment.setVisibility(View.VISIBLE);
        binding.tvPendingFilename.setText(resolveFileName(uri));
        Glide.with(binding.ivPendingThumbnail)
                .load(uri)
                .centerCrop()
                .into(binding.ivPendingThumbnail);
    }
    private void clearPendingAttachment() {
        this.pendingImageUri = null;
        if (binding != null) {
            binding.layoutPendingAttachment.setVisibility(View.GONE);
            binding.ivPendingThumbnail.setImageDrawable(null);
        }
    }
    private String resolveFileName(Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor c = requireContext().getContentResolver()
                    .query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    name = c.getString(0);
                }
            } catch (Exception ignored) {}
        }
        if (name == null) {
            String path = uri.getLastPathSegment();
            name = (path != null && !path.isEmpty()) ? path : "image.jpg";
        }
        return name;
    }


}