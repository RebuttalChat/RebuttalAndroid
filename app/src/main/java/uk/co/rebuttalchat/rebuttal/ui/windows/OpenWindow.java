package uk.co.rebuttalchat.rebuttal.ui.windows;

import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import java.util.LinkedHashMap;
import java.util.Map;

import uk.co.rebuttalchat.rebuttal.ProfileId;

public class OpenWindow {
    final ProfileId profileId;
    final String windowId;
    String title;
    final AlertDialog dialog;
    final LinearLayout bodySlot;
    final LinearLayout actionsSlot;
    final Map<String, String> inputValues = new LinkedHashMap<>();
    boolean explicitlyClosed = false;

    OpenWindow(
            ProfileId profileId,
            String windowId,
            String title,
            AlertDialog dialog,
            LinearLayout bodySlot,
            LinearLayout actionsSlot
    ) {
        this.profileId = profileId;
        this.windowId = windowId;
        this.title = title;
        this.dialog = dialog;
        this.bodySlot = bodySlot;
        this.actionsSlot = actionsSlot;
    }
}

