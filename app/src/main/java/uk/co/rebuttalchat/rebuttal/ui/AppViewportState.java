package uk.co.rebuttalchat.rebuttal.ui;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.rebuttal.ProfileId;


/**
 * Track what is being looked at in a non-tie-in manner
 */
public final class AppViewportState {
    private static final AppViewportState INSTANCE = new AppViewportState();

    public static AppViewportState getInstance() {
        return INSTANCE;
    }

    private final ConcurrentHashMap<String, ViewedRoom> activeSurfaces = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ViewportListener> listeners = new CopyOnWriteArrayList<>();

    private AppViewportState() {}

    public void addListener(@NonNull ViewportListener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull ViewportListener listener) {
        listeners.remove(listener);
    }

    public void setSurfaceRoom(
            @NonNull String surfaceKey,
            @NonNull SurfaceKind kind,
            @NonNull ProfileId profileId,
            @NonNull RoomId roomId
    ) {
        ViewedRoom next = new ViewedRoom(kind, profileId, roomId);
        ViewedRoom prev = activeSurfaces.put(surfaceKey, next);
        if (!Objects.equals(prev, next)) {
            notifyListeners();
        }
    }

    public void clearSurface(@NonNull String surfaceKey) {
        if (activeSurfaces.remove(surfaceKey) != null) {
            notifyListeners();
        }
    }

    /**
     * True when the user is actively viewing this room in an Activity or Bubble
     * and used to suppress redundant notifications for the room currently in front of the user.
     */
    public boolean isRoomActivelyViewed(@Nullable ProfileId profileId, @Nullable RoomId roomId) {
        if (profileId == null || roomId == null) {
            return false;
        }
        for (ViewedRoom vr : activeSurfaces.values()) {
            if ((vr.kind() == SurfaceKind.ACTIVITY || vr.kind() == SurfaceKind.BUBBLE)
                    && profileId.equals(vr.profileId())
                    && roomId.equals(vr.roomId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when this room is currently displayed inside the main Activity UI
     */
    public boolean isVoiceRoomDisplayedInActivity(@Nullable ProfileId profileId, @Nullable RoomId roomId) {
        if (profileId == null || roomId == null) {
            return false;
        }
        for (Map.Entry<String, ViewedRoom> entry : activeSurfaces.entrySet()) {
            ViewedRoom vr = entry.getValue();
            if (vr.kind() == SurfaceKind.ACTIVITY
                    && profileId.equals(vr.profileId())
                    && roomId.equals(vr.roomId())) {
                return true;
            }
        }
        return false;
    }

    private void notifyListeners() {
        for (ViewportListener l : listeners) {
            l.onViewportChanged();
        }
    }
}
