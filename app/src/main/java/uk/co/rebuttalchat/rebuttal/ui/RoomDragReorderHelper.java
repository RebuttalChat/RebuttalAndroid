package uk.co.rebuttalchat.rebuttal.ui;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.function.Supplier;

import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;

public final class RoomDragReorderHelper {
    private RoomDragReorderHelper() {}

    public static void attach(
            @NonNull RecyclerView recyclerView,
            @NonNull RoomListAdapter targetAdapter,
            @NonNull SessionRepository repo,
            @NonNull Supplier<ProfileId> activeProfileIdSupplier
    ) {
        ItemTouchHelper helper = new ItemTouchHelper(
                new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
                    @Override
                    public boolean isLongPressDragEnabled() {
                        return false;
                    }

                    @Override
                    public boolean onMove(
                            @NonNull RecyclerView rv,
                            @NonNull RecyclerView.ViewHolder viewHolder,
                            @NonNull RecyclerView.ViewHolder target
                    ) {
                        targetAdapter.moveItem(
                                viewHolder.getBindingAdapterPosition(),
                                target.getBindingAdapterPosition());
                        return true;
                    }

                    @Override
                    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}

                    @Override
                    public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder viewHolder) {
                        super.clearView(rv, viewHolder);
                        ProfileId pid = activeProfileIdSupplier.get();
                        if (pid == null) {
                            return;
                        }
                        List<V1SharedRoom> reordered = targetAdapter.currentItems();
                        for (int i = 0; i < reordered.size(); i++) {
                            V1SharedRoom r = reordered.get(i);
                            int currentPos = r.position() != null ? r.position() : 0;
                            if (currentPos != i) {
                                repo.dispatch(new SessionAction.RenameRoom(pid, r.id(), r.name(), i));
                            }
                        }
                    }
                }
        );
        helper.attachToRecyclerView(recyclerView);
        targetAdapter.setOnStartDragListener(helper::startDrag);
    }
}
