package uk.co.rebuttalchat.rebuttal.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.List;

import uk.co.rebuttalchat.java.protocol.PeerId;
import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.voice.PeerMediaState;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;
import uk.co.rebuttalchat.rebuttal.voice.VoiceStateListener;

public final class CarCallScreen extends Screen
        implements SessionEventListener, VoiceStateListener, DefaultLifecycleObserver {

    private final SessionRepository repo;
    private final VoiceSessionManager voiceManager;
    private final ProfileId profileId;
    private final RoomId roomId;

    public CarCallScreen(@NonNull CarContext carContext, @NonNull ProfileId profileId, @NonNull RoomId roomId) {
        super(carContext);
        this.repo = SessionRepository.getInstance(carContext);
        this.voiceManager = VoiceSessionManager.getInstance(carContext);
        this.profileId = profileId;
        this.roomId = roomId;
        getLifecycle().addObserver(this);
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        repo.addListener(this);
        voiceManager.addListener(this);
        invalidate();
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        voiceManager.removeListener(this);
        repo.removeListener(this);
    }

    @Override
    public void onSessionEvent(@NonNull SessionEvent event) {
        if (event.profileId().equals(profileId)) {
            invalidate();
        }
    }

    @Override
    public void onVoiceSessionChanged() {
        invalidate();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        SessionState state = repo.getSessionState(profileId);
        V1SharedRoom room = state.findRoom(roomId);
        String title = room != null
                ? state.resolveRoomName(room)
                : getCarContext().getString(R.string.car_voice_call);

        boolean serverMuted = voiceManager.isLocalServerMuted();
        boolean micOn = voiceManager.isLocalMicEnabled() && !serverMuted;
        int micIconRes = micOn ? R.drawable.ic_mic_on : R.drawable.ic_mic_off;

        CarIcon micIcon = new CarIcon.Builder(
                IconCompat.createWithResource(getCarContext(), micIconRes)
        ).build();
        CarIcon leaveIcon = new CarIcon.Builder(
                IconCompat.createWithResource(getCarContext(), R.drawable.ic_leave_call)
        ).build();

        Header header = new Header.Builder()
                .setTitle(title)
                .setStartHeaderAction(Action.BACK)
                .addEndHeaderAction(new Action.Builder()
                        .setIcon(micIcon)
                        .setEnabled(!serverMuted)
                        .setOnClickListener(voiceManager::toggleMic)
                        .build())
                .addEndHeaderAction(new Action.Builder()
                        .setIcon(leaveIcon)
                        .setOnClickListener(() -> {
                            repo.dispatch(new SessionAction.LeaveRoom(profileId));
                            getScreenManager().pop();
                        })
                        .build())
                .build();


        ItemList.Builder listBuilder = new ItemList.Builder()
                .setNoItemsMessage(getCarContext().getString(R.string.connecting));

        PeerId localPeerId = voiceManager.getLocalPeerId();
        List<PeerId> peers = (room != null && room.peers() != null) ? room.peers() : List.of();
        for (PeerId peerId : peers) {
            V1SharedUser user = state.findUserByPeer(peerId);
            String baseName = user != null ? user.name() : getCarContext().getString(R.string.peer);
            boolean isSelf = peerId.equals(localPeerId);

            boolean isMuted;
            boolean isTalking;
            if (isSelf) {
                isMuted = !voiceManager.isLocalMicEnabled() || voiceManager.isLocalServerMuted();
                isTalking = !isMuted;
            } else {
                PeerMediaState pms = voiceManager.getPeerMediaState(peerId);
                boolean serverOtherMuted = user != null && Boolean.TRUE.equals(user.suppress());
                isMuted = serverOtherMuted || (pms != null && !pms.audio);
                isTalking = !isMuted && pms != null && pms.talking;
            }

            String rowTitle = isMuted
                    ? getCarContext().getString(
                    R.string.car_participant_muted,
                    baseName,
                    getCarContext().getString(R.string.muted)
            )
                    : baseName;

            String status = isTalking
                    ? getCarContext().getString(R.string.voice_status_speaking)
                    : getCarContext().getString(R.string.in_voice);

            listBuilder.addItem(new Row.Builder()
                    .setTitle(rowTitle)
                    .addText(status)
                    .build());
        }

        return new ListTemplate.Builder()
                .setHeader(header)
                .setSingleList(listBuilder.build())
                .build();
    }
}
