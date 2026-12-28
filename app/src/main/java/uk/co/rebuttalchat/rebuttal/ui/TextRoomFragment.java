package uk.co.rebuttalchat.rebuttal.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.Editable;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReal;
import uk.co.rebuttalchat.java.protocol.V1SharedMessageReference;
import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.connect.RoomMessageListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.databinding.FragmentTextRoomBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemPendingAttachmentBinding;
import uk.co.rebuttalchat.rebuttal.databinding.ItemPendingReplyBinding;
import uk.co.rebuttalchat.rebuttal.settings.ChatLayoutMode;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.MessageSwipeAction;
import uk.co.rebuttalchat.rebuttal.settings.ThemeManager;
import uk.co.rebuttalchat.rebuttal.ui.messages.AttachmentSheets;
import uk.co.rebuttalchat.rebuttal.ui.messages.AttachmentStager;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageAdapter;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageContextMenuHelper;
import uk.co.rebuttalchat.rebuttal.ui.messages.MessageSwipeCallback;
import uk.co.rebuttalchat.rebuttal.ui.messages.PendingAttachmentItem;
import uk.co.rebuttalchat.rebuttal.ui.messages.TimeOverlayMode;

public final class TextRoomFragment extends Fragment
        implements SessionEventListener, RoomMessageListener {
    private static final String ARG_PROFILE_ID = "profile_id";
    private static final String ARG_ROOM_ID = "room_id";
    private static final String ARG_IS_BUBBLE = "is_bubble";

    private final Map<Long, V1SharedMessageReference> pendingReplies = new LinkedHashMap<>();
    private final Map<Long, String> pendingReplyLabels = new LinkedHashMap<>();
    private final List<PendingAttachmentItem> pendingAttachments = new ArrayList<>();
    private final Map<UserId, String> pendingTags = new LinkedHashMap<>();
    private final Set<Long> requestedGapSegments = new HashSet<>();
    private final AttachmentSheets.AttachOptionsController attachOptionsController =
            new AttachmentSheets.AttachOptionsController();
    private final AttachmentSheets.ExistingUploadsController existingUploadsController =
            new AttachmentSheets.ExistingUploadsController();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private String draftMessageId = UUID.randomUUID().toString();
    private Uri cameraCaptureUri;
    private long pendingScrollMessageIdx = -1;

    @Nullable
    private MediaRecorder voiceRecorder;
    @Nullable
    private File activeVoiceNoteFile;
    private boolean isRecordingVoiceNote = false;
    private long voiceRecordStartedAtMs = 0L;
    private final Handler voiceTimerHandler = new Handler(Looper.getMainLooper());
    private final Runnable voiceTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRecordingVoiceNote || binding == null) {
                return;
            }
            long elapsedSec = Math.max(0L, (SystemClock.elapsedRealtime() - voiceRecordStartedAtMs) / 1000L);
            long mins = elapsedSec / 60L;
            long secs = elapsedSec % 60L;
            binding.tvVoiceRecordTimer.setText(String.format(Locale.US, "%d:%02d", mins, secs));
            voiceTimerHandler.postDelayed(this, 250L);
        }
    };

    private final ActivityResultLauncher<String> recordAudioPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    startVoiceNoteRecorder();
                } else if (getContext() != null) {
                    Toast.makeText(
                            requireContext(),
                            R.string.mic_permission_required_voice_note,
                            Toast.LENGTH_SHORT
                    ).show();
                }
            });

    private final ActivityResultLauncher<PickVisualMediaRequest> pickMediaLauncher =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(), uris -> {
                if (uris != null && !uris.isEmpty()) {
                    for (Uri uri : uris) {
                        attachImageUri(uri);
                    }
                }
            });

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (success && cameraCaptureUri != null) {
                    attachImageUri(cameraCaptureUri);
                }
            });

    private final ActivityResultLauncher<Intent> takeVideoLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    Uri videoUri = (result.getData() != null && result.getData().getData() != null)
                            ? result.getData().getData()
                            : cameraCaptureUri;
                    if (videoUri != null) {
                        attachImageUri(videoUri);
                    }
                }
            });

    private FragmentTextRoomBinding binding;
    private SessionRepository repo;
    private ProfileId profileId;
    private RoomId roomId;
    private boolean isBubble;
    private MessageAdapter adapter;
    private LinearLayoutManager layoutManager;

    private boolean loadingOlder = false;
    private boolean isInitialBackfilling = true;
    private boolean followLatest = true;
    private long currentLowestSegment = Long.MAX_VALUE;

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
        ChatLayoutMode layoutMode = ThemeManager.getChatLayoutMode(requireContext());

        adapter = new MessageAdapter(authority, layoutMode);
        adapter.setOnSegmentGapListener(gap -> {
            long seg = gap.toIdx() <= 0 ? 0 : (gap.toIdx() - 1) / 5;
            if (profileId != null && requestedGapSegments.add(seg)) {
                repo.dispatch(new SessionAction.FetchMessageHistory(profileId, roomId, seg));
            }
        });
        adapter.setOnMessageLongClickListener((anchor, msg, resolvedImageUrl) ->
                MessageContextMenuHelper.showMessageMenu(
                        requireContext(), anchor, profileId, roomId, msg, this::startReplyingTo));
        adapter.setOnReplyClickListener(this::scrollToMessageIdx);
        adapter.setOnline(repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1);

        layoutManager = new LinearLayoutManager(requireContext());
        layoutManager.setStackFromEnd(true);
        binding.rvMessages.setLayoutManager(layoutManager);
        binding.rvMessages.setAdapter(adapter);
        new ItemTouchHelper(new MessageSwipeCallback(requireContext(), adapter, this::executeSwipeAction))
                .attachToRecyclerView(binding.rvMessages);

        GestureDetector tapDetector = new GestureDetector(
                requireContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapUp(@NonNull MotionEvent e) {
                        dismissKeyboardAndInputFocus();
                        return false;
                    }
                }
        );
        binding.rvMessages.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
                tapDetector.onTouchEvent(e);
                return false;
            }
        });
        binding.getRoot().setOnClickListener(v -> dismissKeyboardAndInputFocus());

        binding.btnAttachImage.setOnClickListener(v -> showAttachMenu());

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

        binding.btnDiscardVoiceNote.setOnClickListener(v -> cancelVoiceNoteRecording());
        binding.btnSendMessage.setOnClickListener(v -> {
            if (isRecordingVoiceNote) {
                finishAndSendVoiceNote();
            } else {
                sendCurrentInput();
            }
        });
        updatePermissionsUi(repo.getSessionState(profileId));

        List<V1SharedMessageReal> cached = repo.getRoomCache().getCachedRoomMessages(profileId, roomId);
        if (!cached.isEmpty()) {
            adapter.mergeBatch(cached);
            if (pendingScrollMessageIdx >= 0) {
                tryConsumePendingMessageScroll();
            } else {
                binding.rvMessages.scrollToPosition(adapter.getItemCount() - 1);
            }
        } else if (pendingScrollMessageIdx >= 0) {
            tryConsumePendingMessageScroll();
        }
        renderPendingAttachmentsRow();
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
                roomId,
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
            repo.dispatch(new SessionAction.FetchMessageHistory(profileId, roomId, null));
        }

    }
    @Override
    public void onResume() {
        super.onResume();
        if (!isBubble && profileId != null) {
            markLatestMessageSeenIfViewing(repo.getRoomCache().getCachedRoomMessages(profileId, roomId));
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
        cancelVoiceNoteRecording();
        attachOptionsController.dismiss();
        existingUploadsController.dismiss();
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
            attachOptionsController.updateConnectionState(onlineNow);
            if (onlineNow) {
                requestedGapSegments.clear();
                repo.dispatch(new SessionAction.FetchMessageHistory(pc.profileId(), roomId, null));
            }
        } else if (event instanceof SessionEvent.StateUpdated su && su.profileId().equals(profileId)) {
            adapter.setContextState(
                    roomId,
                    su.state().myUserId,
                    su.state(),
                    ThemeManager.getChatLayoutMode(requireContext())
            );
            updatePermissionsUi(su.state());
        } else if (event instanceof SessionEvent.UploadsReady ur && ur.profileId().equals(profileId)) {
            SessionState st = repo.getSessionState(profileId);
            if (st.myUserId == null || st.myUserId.equals(ur.ownerId())) {
                existingUploadsController.populate(
                        requireContext(), repo.findProfile(profileId), ur.uploads(), this::attachExistingUpload);
            }
        } else if (event instanceof SessionEvent.UploadReceipt rec && rec.profileId().equals(profileId)) {
            renderPendingAttachmentsRow();
        } else if (event instanceof SessionEvent.PendingActionsChanged pac && pac.profileId().equals(profileId)) {
            renderPendingAttachmentsRow();
        } else if (event instanceof SessionEvent.Notice notice && notice.profileId().equals(profileId)) {
            if (notice.reqId() != null) {
                for (PendingAttachmentItem item : pendingAttachments) {
                    if (notice.reqId().equals(item.uploadReqId())) {
                        renderPendingAttachmentsRow();
                        Toast.makeText(requireContext(), notice.message(), Toast.LENGTH_SHORT).show();
                        break;
                    }
                }
            }
        }
    }
    @Override
    public void onRoomMessagesUpdated(
            @NonNull ProfileId updatedProfileId,
            @NonNull RoomId updatedRoomId,
            @NonNull List<V1SharedMessageReal> allCachedMessages,
            @Nullable Long updatedSegment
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
        if (pendingScrollMessageIdx >= 0) {
            tryConsumePendingMessageScroll();
        }
        markLatestMessageSeenIfViewing(allCachedMessages);
    }
    public void tagUser(@Nullable V1SharedUser user) {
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
        if (profileId == null || loadingOlder || currentLowestSegment <= 0 || currentLowestSegment == Long.MAX_VALUE) {
            return;
        }
        loadingOlder = true;
        repo.dispatch(new SessionAction.FetchMessageHistory(profileId, roomId, currentLowestSegment - 1));
    }
    private void sendCurrentInput() {
        if (profileId == null) {
            return;
        }
        String text = binding.etMessageInput.getText() == null
                ? "" : binding.etMessageInput.getText().toString().trim();
        List<PendingAttachmentItem> validAttachments = new ArrayList<>();
        for (PendingAttachmentItem item : pendingAttachments) {
            if (item.uploadReqId() != null && repo.isUploadFailed(item.uploadReqId())) {
                continue;
            }
            validAttachments.add(item);
        }
        if (text.isEmpty() && validAttachments.isEmpty()) {
            return;
        }
        final ProfileId targetProfile = profileId;
        final RoomId targetRoom = roomId;
        final List<UserId> tagsSnapshot = new ArrayList<>(pendingTags.keySet());
        final List<V1SharedMessageReference> repliesSnapshot = List.copyOf(pendingReplies.values());
        final String messageIdSnapshot = draftMessageId;
        List<String> readyAttachments = new ArrayList<>();
        for (PendingAttachmentItem item : validAttachments) {
            if (item.existingUpload() != null) {
                readyAttachments.add(item.existingUpload().path());
            } else if (item.uploadReqId() != null) {
                V1SharedUpload completed = repo.getCompletedUpload(item.uploadReqId());
                if (completed != null) {
                    readyAttachments.add(completed.path());
                }
            }
        }
        binding.etMessageInput.setText("");
        pendingTags.clear();
        updatePendingTagsBanner();
        clearPendingReply();
        pendingAttachments.clear();
        draftMessageId = UUID.randomUUID().toString();
        renderPendingAttachmentsRow();
        followLatest = true;
        binding.fabScrollToBottom.hide();
        SessionAction.SendMessage sendMsg = new SessionAction.SendMessage(
                targetProfile,
                targetRoom,
                text,
                List.of(),
                tagsSnapshot,
                readyAttachments,
                repliesSnapshot,
                messageIdSnapshot
        );
        repo.submitDraftMessage(sendMsg);
    }
    private void updatePermissionsUi(@NonNull SessionState state) {
        boolean canSend = state.hasPerm("sendMessage");
        binding.btnSendMessage.setEnabled(canSend);
        binding.etMessageInput.setEnabled(canSend);
        binding.etMessageInput.setHint(canSend
                ? getString(R.string.message_input_hint)
                : getString(R.string.no_permission_send_messages));
    }
    private void showAttachMenu() {
        boolean isConnected = repo.getPhase(profileId) == ConnectionPhase.CONNECTED_V1;
        attachOptionsController.show(requireContext(), isConnected, new AttachmentSheets.AttachMenuCallbacks() {
            @Override
            public void onTakePhoto() {
                launchCamera();
            }

            @Override
            public void onTakeVideo() {
                launchVideoCamera();
            }

            @Override
            public void onRecordVoiceNote() {
                if (ContextCompat.checkSelfPermission(
                        requireContext(), Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    startVoiceNoteRecorder();
                } else {
                    recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
                }
            }

            @Override
            public void onOpenGallery() {
                pickMediaLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE)
                        .build());
            }

            @Override
            public void onBrowseExistingUploads() {
                if (profileId != null) {
                    existingUploadsController.show(
                            requireContext(),
                            repo.findProfile(profileId),
                            repo.getSessionState(profileId).myUploads,
                            TextRoomFragment.this::attachExistingUpload
                    );
                }
            }
        });

    }
    private void startVoiceNoteRecorder() {
        if (binding == null || isRecordingVoiceNote || profileId == null) {
            return;
        }
        dismissKeyboardAndInputFocus();
        try {
            File dir = new File(requireContext().getCacheDir(), "pending_uploads");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            boolean useOggOpus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
            File outFile = new File(dir, "voice_" + System.currentTimeMillis() + (useOggOpus ? ".ogg" : ".m4a"));
            MediaRecorder recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(requireContext().createAttributionContext("voice_audio"))
                    : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            if (useOggOpus) {
                recorder.setOutputFormat(MediaRecorder.OutputFormat.OGG);
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS);
                recorder.setAudioEncodingBitRate(48_000);
                recorder.setAudioSamplingRate(48_000);
            } else {
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                recorder.setAudioEncodingBitRate(96_000);
                recorder.setAudioSamplingRate(44_100);
            }
            recorder.setOutputFile(outFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();

            this.voiceRecorder = recorder;
            this.activeVoiceNoteFile = outFile;
            this.isRecordingVoiceNote = true;
            this.voiceRecordStartedAtMs = SystemClock.elapsedRealtime();

            binding.etMessageInput.setVisibility(View.GONE);
            binding.btnAttachImage.setVisibility(View.GONE);
            binding.layoutVoiceRecorder.setVisibility(View.VISIBLE);
            binding.tvVoiceRecordTimer.setText("0:00");
            voiceTimerHandler.removeCallbacks(voiceTimerRunnable);
            voiceTimerHandler.postDelayed(voiceTimerRunnable, 250L);
        } catch (Exception e) {
            releaseVoiceRecorder();
            Toast.makeText(requireContext(), "Microphone unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelVoiceNoteRecording() {
        voiceTimerHandler.removeCallbacks(voiceTimerRunnable);
        isRecordingVoiceNote = false;
        releaseVoiceRecorder();
        if (activeVoiceNoteFile != null && activeVoiceNoteFile.exists()) {
            activeVoiceNoteFile.delete();
        }
        activeVoiceNoteFile = null;
        if (binding != null) {
            binding.layoutVoiceRecorder.setVisibility(View.GONE);
            binding.etMessageInput.setVisibility(View.VISIBLE);
            binding.btnAttachImage.setVisibility(View.VISIBLE);
        }
    }

    private void finishAndSendVoiceNote() {
        if (!isRecordingVoiceNote || profileId == null) {
            return;
        }
        voiceTimerHandler.removeCallbacks(voiceTimerRunnable);
        isRecordingVoiceNote = false;
        boolean stoppedCleanly = stopVoiceRecorderGracefully();
        File recordedFile = this.activeVoiceNoteFile;
        this.activeVoiceNoteFile = null;

        if (binding != null) {
            binding.layoutVoiceRecorder.setVisibility(View.GONE);
            binding.etMessageInput.setVisibility(View.VISIBLE);
            binding.btnAttachImage.setVisibility(View.VISIBLE);
        }

        if (!stoppedCleanly || recordedFile == null || !recordedFile.exists() || recordedFile.length() == 0L) {
            if (recordedFile != null && recordedFile.exists()) {
                recordedFile.delete();
            }
            return;
        }

        String uploadReqId = UUID.randomUUID().toString();
        String mimeType = recordedFile.getName().endsWith(".ogg") ? "audio/ogg" : "audio/mp4";
        Uri localUri = Uri.fromFile(recordedFile);
        pendingAttachments.add(new PendingAttachmentItem(uploadReqId, localUri, null, recordedFile.getName()));
        SessionAction.UploadFile uploadAction = new SessionAction.UploadFile(
                profileId,
                recordedFile.getName(),
                mimeType,
                recordedFile.getAbsolutePath(),
                uploadReqId
        );
        repo.stageImmediateUpload(uploadAction, draftMessageId);
        sendCurrentInput();
    }

    private boolean stopVoiceRecorderGracefully() {
        MediaRecorder r = this.voiceRecorder;
        this.voiceRecorder = null;
        if (r == null) {
            return false;
        }
        try {
            r.stop();
            return true;
        } catch (Exception ignored) {
            return false;
        } finally {
            try {
                r.reset();
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void releaseVoiceRecorder() {
        MediaRecorder r = this.voiceRecorder;
        this.voiceRecorder = null;
        if (r != null) {
            try {
                r.stop();
            } catch (Exception ignored) {
            }
            try {
                r.reset();
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    public void attachExistingUpload(@NonNull V1SharedUpload upload) {
        pendingAttachments.add(new PendingAttachmentItem(null, null, upload, upload.fileName()));
        renderPendingAttachmentsRow();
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
    private void launchVideoCamera() {
        try {
            File dir = new File(requireContext().getCacheDir(), "camera");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File videoFile = new File(dir, "video_" + System.currentTimeMillis() + ".mp4");
            cameraCaptureUri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getPackageName() + ".fileprovider",
                    videoFile
            );
            Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT, cameraCaptureUri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            takeVideoLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Video camera unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
    public void attachImageUri(@Nullable Uri uri) {
        if (uri == null || profileId == null) {
            return;
        }
        final ProfileId targetProfile = profileId;
        final String messageIdSnapshot = draftMessageId;
        final String reqId = UUID.randomUUID().toString();
        final Context appCtx = requireContext().getApplicationContext();
        final String fileName = AttachmentStager.resolveFileName(appCtx, uri);
        final boolean compress = new ClientPreferences(appCtx).isCompressUploadsEnabled();
        pendingAttachments.add(new PendingAttachmentItem(reqId, uri, null, fileName));
        renderPendingAttachmentsRow();
        ioExecutor.execute(() -> {
            File tmpFile = new File(new File(appCtx.getCacheDir(), "pending_uploads"), "tmp" + reqId + ".bin");
            try {
                AttachmentStager.StagedAttachment staged =
                        AttachmentStager.stageToFile(appCtx, uri, tmpFile, compress);
                SessionAction.UploadFile uploadAction = new SessionAction.UploadFile(
                        targetProfile,
                        fileName,
                        staged.mimeType(),
                        staged.stagedFile().getAbsolutePath(),
                        reqId
                );
                repo.stageImmediateUpload(uploadAction, messageIdSnapshot);
            } catch (Exception e) {
                if (tmpFile.exists()) {
                    tmpFile.delete();
                }
                repo.recordWarningForProfile(targetProfile, reqId, "Failed to read " + fileName);
            }
        });
    }
    private void renderPendingAttachmentsRow() {
        if (binding == null) {
            return;
        }
        binding.layoutPendingAttachments.removeAllViews();
        if (pendingAttachments.isEmpty()) {
            binding.hsvPendingAttachments.setVisibility(View.GONE);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        Profile boundProfile = repo.findProfile(profileId);
        for (int i = 0; i < pendingAttachments.size(); i++) {
            final int index = i;
            PendingAttachmentItem item = pendingAttachments.get(i);
            ItemPendingAttachmentBinding pab =
                    ItemPendingAttachmentBinding.inflate(inflater, binding.layoutPendingAttachments, false);
            pab.ivPendingAttachmentThumb.setContentDescription(item.displayName());
            boolean isFailed = item.uploadReqId() != null && repo.isUploadFailed(item.uploadReqId());
            boolean isReady = item.existingUpload() != null
                    || (item.uploadReqId() != null && repo.getCompletedUpload(item.uploadReqId()) != null);
            if (isFailed) {
                pab.ivPendingAttachmentThumb.setAlpha(0.35f);
                pab.pbPendingAttachmentUploading.setVisibility(View.GONE);
                pab.ivPendingAttachmentFailed.setVisibility(View.VISIBLE);
            } else if (!isReady) {
                pab.ivPendingAttachmentThumb.setAlpha(0.55f);
                pab.pbPendingAttachmentUploading.setVisibility(View.VISIBLE);
                pab.ivPendingAttachmentFailed.setVisibility(View.GONE);
            } else {
                pab.ivPendingAttachmentThumb.setAlpha(1.0f);
                pab.pbPendingAttachmentUploading.setVisibility(View.GONE);
                pab.ivPendingAttachmentFailed.setVisibility(View.GONE);
            }
            V1SharedUpload existing = item.existingUpload();
            Object model = item.localUri();
            if (model == null && existing != null) {
                model = boundProfile != null
                        ? ProfileCache.resolveServerUrl(boundProfile, existing.path())
                        : existing.path();
            }
            Glide.with(pab.ivPendingAttachmentThumb)
                    .load(model)
                    .centerCrop()
                    .placeholder(R.drawable.bg_image_placeholder)
                    .into(pab.ivPendingAttachmentThumb);
            pab.getRoot().setOnClickListener(v -> {
                if (index < pendingAttachments.size()) {
                    PendingAttachmentItem removed = pendingAttachments.remove(index);
                    if (removed.uploadReqId() != null && profileId != null) {
                        repo.cancelStagedUpload(profileId, removed.uploadReqId());
                    }
                    renderPendingAttachmentsRow();
                }
            });
            binding.layoutPendingAttachments.addView(pab.getRoot());
        }
        binding.hsvPendingAttachments.setVisibility(View.VISIBLE);
    }
    private void markLatestMessageSeenIfViewing(@NonNull List<V1SharedMessageReal> messages) {
        if (isBubble || !isResumed() || profileId == null || roomId == null || messages.isEmpty()) {
            return;
        }
        long highestIdx = -1;
        for (V1SharedMessageReal m : messages) {
            long idx = m.ref().idx();
            if (idx > highestIdx) {
                highestIdx = idx;
            }
        }
        if (highestIdx >= 0) {
            repo.markRoomViewedUpTo(profileId, roomId, highestIdx);
        }
    }
    private void startReplyingTo(@NonNull V1SharedMessageReal msg) {
        if (binding == null) {
            return;
        }
        long idx = msg.ref().idx();
        if (pendingReplies.containsKey(idx)) {
            pendingReplies.remove(idx);
            pendingReplyLabels.remove(idx);
        } else {
            pendingReplies.put(idx, msg.ref());
            SessionState state = repo.getSessionState(profileId);
            String author = (msg.userName() != null && !msg.userName().isEmpty())
                    ? msg.userName()
                    : (msg.userId() != null ? state.findUserName(msg.userId()) : getString(R.string.system_sender));
            String rawText = msg.text() != null ? msg.text() : "";
            int nl = rawText.indexOf('\n');
            int cr = rawText.indexOf('\r');
            int cut = (nl >= 0 && cr >= 0) ? Math.min(nl, cr) : Math.max(nl, cr);
            String firstLine = (cut >= 0 ? rawText.substring(0, cut) : rawText).trim();
            String preview = !firstLine.isEmpty()
                    ? firstLine
                    : getString(!msg.attachment().isEmpty()
                    ? R.string.reply_placeholder_attachment
                    : R.string.reply_placeholder_message);
            pendingReplyLabels.put(idx, author + ": " + preview);
        }
        updatePendingRepliesBanner();
        if (!pendingReplies.isEmpty()) {
            binding.etMessageInput.requestFocus();
        }
    }
    private void updatePendingRepliesBanner() {
        if (binding == null) {
            return;
        }
        binding.layoutPendingReplies.removeAllViews();
        if (pendingReplies.isEmpty()) {
            binding.layoutPendingReplies.setVisibility(View.GONE);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (Map.Entry<Long, String> entry : pendingReplyLabels.entrySet()) {
            final long msgIdx = entry.getKey();
            ItemPendingReplyBinding rb =
                    ItemPendingReplyBinding.inflate(inflater, binding.layoutPendingReplies, false);
            rb.tvPendingReplyItem.setText(getString(R.string.replying_to_single, entry.getValue()));
            rb.getRoot().setOnClickListener(v -> {
                pendingReplies.remove(msgIdx);
                pendingReplyLabels.remove(msgIdx);
                updatePendingRepliesBanner();
            });
            binding.layoutPendingReplies.addView(rb.getRoot());
        }
        binding.layoutPendingReplies.setVisibility(View.VISIBLE);
    }
    private void clearPendingReply() {
        pendingReplies.clear();
        pendingReplyLabels.clear();
        updatePendingRepliesBanner();
    }
    private void executeSwipeAction(@NonNull MessageSwipeAction action, @NonNull V1SharedMessageReal msg) {
        switch (action) {
            case NONE -> {}
            case REPLY -> startReplyingTo(msg);
            case REACT -> MessageContextMenuHelper.showEmojiReactionPicker(
                    requireContext(), repo, profileId, msg.ref());
            case COPY_TEXT -> {
                String text = msg.text();
                if (text != null && !text.isEmpty()) {
                    ClipboardManager cm =
                            (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Message", text));
                        Toast.makeText(requireContext(), R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show();
                    }
                }
            }
            case SHOW_TIMESTAMPS -> adapter.showTemporaryTimeOverlay(TimeOverlayMode.TIMESTAMP);
            case SHOW_TIME_SINCE -> adapter.showTemporaryTimeOverlay(TimeOverlayMode.TIME_SINCE);
        }
    }
    public void scrollToMessageIdx(long messageIdx) {
        if (messageIdx < 0) {
            return;
        }
        this.pendingScrollMessageIdx = messageIdx;
        if (binding != null && adapter != null) {
            dismissKeyboardAndInputFocus();
            tryConsumePendingMessageScroll();
        }
    }
    private void dismissKeyboardAndInputFocus() {
        if (binding == null) {
            return;
        }
        binding.etMessageInput.clearFocus();
        InputMethodManager imm =
                (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.getRoot().getWindowToken(), 0);
        }
    }
    private void tryConsumePendingMessageScroll() {
        if (pendingScrollMessageIdx < 0 || binding == null || adapter == null) {
            return;
        }
        long targetIdx = pendingScrollMessageIdx;
        int pos = adapter.findDisplayPositionForMessageIdx(targetIdx);
        if (pos >= 0) {
            followLatest = false;
            isInitialBackfilling = false;
            pendingScrollMessageIdx = -1;
            dismissKeyboardAndInputFocus();
            adapter.highlightMessage(targetIdx);
            keepMessageInViewWithFlourish(targetIdx);
            return;
        }
        long seg = targetIdx <= 0 ? 0 : (targetIdx - 1) / 5;
        if (profileId != null && requestedGapSegments.add(seg)) {
            repo.dispatch(new SessionAction.FetchMessageHistory(profileId, roomId, seg));
        }
    }
    private void keepMessageInViewWithFlourish(long targetIdx) {
        long[] checkDelaysMs = {0L, 120L, 280L, 480L};
        for (long delay : checkDelaysMs) {
            binding.rvMessages.postDelayed(() -> {
                if (binding == null || adapter == null || layoutManager == null) {
                    return;
                }
                dismissKeyboardAndInputFocus();
                int pos = adapter.findDisplayPositionForMessageIdx(targetIdx);
                if (pos < 0) {
                    return;
                }
                int first = layoutManager.findFirstCompletelyVisibleItemPosition();
                int last = layoutManager.findLastCompletelyVisibleItemPosition();
                if (pos < first || pos > last || delay == 0L) {
                    int rvHeight = binding.rvMessages.getHeight();
                    int offset = rvHeight > 0 ? rvHeight / 3 : 0;
                    layoutManager.scrollToPositionWithOffset(pos, offset);
                }
            }, delay);
        }
    }
}