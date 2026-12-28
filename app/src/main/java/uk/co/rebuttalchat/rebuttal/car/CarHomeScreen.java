package uk.co.rebuttalchat.rebuttal.car;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.ConnectionPhase;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionEvent;
import uk.co.rebuttalchat.rebuttal.connect.SessionEventListener;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;
import uk.co.rebuttalchat.rebuttal.voice.VoiceSessionManager;
import uk.co.rebuttalchat.rebuttal.voice.VoiceStateListener;

public final class CarHomeScreen extends Screen
        implements SessionEventListener, VoiceStateListener, DefaultLifecycleObserver {

    private final SessionRepository repo;
    private final VoiceSessionManager voiceManager;
    private int page = 0;
    @Nullable
    private String pendingDirectCallReqId = null;

    public CarHomeScreen(@NonNull CarContext carContext) {
        super(carContext);
        this.repo = SessionRepository.getInstance(carContext);
        this.voiceManager = VoiceSessionManager.getInstance(carContext);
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
        if (event instanceof SessionEvent.PrivateRoomReceipt prr
                && pendingDirectCallReqId != null
                && pendingDirectCallReqId.equals(prr.reqId())) {
            pendingDirectCallReqId = null;
            RoomId roomId = prr.roomId();
            if (roomId != null) {
                repo.dispatch(new SessionAction.JoinRoom(prr.profileId(), roomId));
                getScreenManager().push(new CarCallScreen(getCarContext(), prr.profileId(), roomId));
            }
            return;
        }
        invalidate();
    }

    @Override
    public void onVoiceSessionChanged() {
        invalidate();
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        Header header = new Header.Builder()
                .setTitle(getCarContext().getString(R.string.app_name))
                .setStartHeaderAction(Action.APP_ICON)
                .build();
        ListTemplate.Builder builder = new ListTemplate.Builder()
                .setHeader(header);

        List<Profile> allProfiles = repo.getProfileStore().listAll();
        if (allProfiles.isEmpty()) {
            return builder
                    .setSingleList(new ItemList.Builder()
                            .setNoItemsMessage(getCarContext().getString(R.string.no_server))
                            .build())
                    .build();
        }

        List<Row> allRows = buildAllRows(allProfiles);
        if (allRows.isEmpty()) {
            boolean anyConnected = false;
            for (Profile p : allProfiles) {
                if (repo.getPhase(p.profileId) == ConnectionPhase.CONNECTED_V1) {
                    anyConnected = true;
                    break;
                }
            }
            String emptyMsg = anyConnected
                    ? getCarContext().getString(R.string.empty)
                    : getCarContext().getString(R.string.connecting);
            return builder
                    .setSingleList(new ItemList.Builder()
                            .setNoItemsMessage(emptyMsg)
                            .build())
                    .build();
        }

        int maxItems = 6;
        try {
            ConstraintManager cm = getCarContext().getCarService(ConstraintManager.class);
            maxItems = Math.max(3, cm.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST));
        } catch (Exception ignored) {
        }

        int startIndex = 0;
        int currentPage = 0;
        while (currentPage < page && startIndex < allRows.size()) {
            int available = maxItems - (currentPage > 0 ? 1 : 0);
            if (startIndex + available < allRows.size()) {
                available = Math.max(1, available - 1);
            }
            startIndex += available;
            currentPage++;
        }
        if (startIndex >= allRows.size()) {
            page = 0;
            startIndex = 0;
        }

        boolean hasPrev = page > 0;
        int slots = maxItems - (hasPrev ? 1 : 0);
        boolean hasMore = (startIndex + slots) < allRows.size();
        if (hasMore) {
            slots = Math.max(1, slots - 1);
        }
        int endIndex = Math.min(allRows.size(), startIndex + slots);

        ItemList.Builder pageList = new ItemList.Builder();
        if (hasPrev) {
            pageList.addItem(new Row.Builder()
                    .setTitle(getCarContext().getString(R.string.car_page_previous))
                    .setOnClickListener(() -> {
                        page = Math.max(0, page - 1);
                        invalidate();
                    })
                    .build());
        }
        for (int i = startIndex; i < endIndex; i++) {
            pageList.addItem(allRows.get(i));
        }
        if (hasMore) {
            pageList.addItem(new Row.Builder()
                    .setTitle(getCarContext().getString(R.string.car_page_more))
                    .setOnClickListener(() -> {
                        page++;
                        invalidate();
                    })
                    .build());
        }


        return builder
                .setSingleList(pageList.build())
                .build();
    }

    @NonNull
    private List<Row> buildAllRows(@NonNull List<Profile> allProfiles) {
        List<Row> rows = new ArrayList<>();

        if (voiceManager.isInVoiceRoom()) {
            ProfileId callPid = voiceManager.getActiveProfileId();
            RoomId callRid = voiceManager.getActiveVoiceRoomId();
            if (callPid != null && callRid != null) {
                Profile callProfile = repo.findProfile(callPid);
                SessionState callState = repo.getSessionState(callPid);
                V1SharedRoom callRoom = callState.findRoom(callRid);
                String roomLabel = callRoom != null
                        ? callState.resolveRoomName(callRoom)
                        : getCarContext().getString(R.string.car_voice_call);
                String title = callProfile != null
                        ? getCarContext().getString(R.string.car_room_at_server, roomLabel, serverLabel(callProfile))
                        : roomLabel;
                rows.add(new Row.Builder()
                        .setTitle(title)
                        .addText(getCarContext().getString(R.string.car_active_call_subtitle))
                        .setOnClickListener(() ->
                                getScreenManager().push(new CarCallScreen(getCarContext(), callPid, callRid)))
                        .build());
            }
        }

        List<Row> occupiedVoiceRows = new ArrayList<>();
        List<Row> emptyVoiceRows = new ArrayList<>();
        List<Row> directCallRows = new ArrayList<>();

        for (Profile profile : allProfiles) {
            ProfileId pid = profile.profileId;
            if (repo.getPhase(pid) != ConnectionPhase.CONNECTED_V1) {
                continue;
            }
            String srv = serverLabel(profile);
            SessionState state = repo.getSessionState(pid);
            Set<UserId> usersWithPrivateVoiceRoom = new HashSet<>();

            for (V1SharedRoom room : state.rooms) {
                if (room.type() != V1SharedRoomType.VOICE) {
                    continue;
                }
                int peers = room.peers() != null ? room.peers().size() : 0;
                String subtitle = getCarContext().getResources().getQuantityString(
                        R.plurals.voice_participant_count, peers, peers);
                String roomName = state.resolveRoomName(room);
                boolean isPrivate1on1 = room.owner() != null
                        && (room.name() == null || room.name().trim().isEmpty())
                        && room.members() != null
                        && room.members().size() <= 2;
                if (isPrivate1on1) {
                    for (UserId memberId : room.members()) {
                        if (memberId != null && !memberId.equals(state.myUserId)) {
                            usersWithPrivateVoiceRoom.add(memberId);
                        }
                    }
                }
                String title = isPrivate1on1
                        ? getCarContext().getString(R.string.car_call_user_at_server, roomName, srv)
                        : getCarContext().getString(R.string.car_room_at_server, roomName, srv);

                Row row = new Row.Builder()
                        .setTitle(title)
                        .addText(subtitle)
                        .setOnClickListener(() -> {
                            repo.dispatch(new SessionAction.JoinRoom(pid, room.id()));
                            getScreenManager().push(new CarCallScreen(getCarContext(), pid, room.id()));
                        })
                        .build();
                if (peers > 0) {
                    occupiedVoiceRows.add(row);
                } else {
                    emptyVoiceRows.add(row);
                }
            }
            if (state.hasPerm("createPrivateRoom")) {
                for (V1SharedUser user : state.users) {
                    if (user.id().equals(state.myUserId) || usersWithPrivateVoiceRoom.contains(user.id())) {
                        continue;
                    }
                    directCallRows.add(new Row.Builder()
                            .setTitle(getCarContext().getString(R.string.car_call_user_at_server, user.name(), srv))
                            .addText(getCarContext().getString(R.string.direct_call))
                            .setOnClickListener(() -> {
                                String reqId = UUID.randomUUID().toString();
                                pendingDirectCallReqId = reqId;
                                repo.dispatch(new SessionAction.CreatePrivateRoom(
                                        pid,
                                        V1SharedRoomType.VOICE,
                                        null,
                                        List.of(user.id()),
                                        reqId
                                ));
                            })
                            .build());
                }
            }
        }
        rows.addAll(occupiedVoiceRows);
        rows.addAll(emptyVoiceRows);
        rows.addAll(directCallRows);
        return rows;
    }

    @NonNull
    private static String serverLabel(@NonNull Profile profile) {
        return (profile.serverName != null && !profile.serverName.isEmpty())
                ? profile.serverName
                : profile.authority;
    }
}