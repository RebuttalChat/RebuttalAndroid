package uk.co.rebuttalchat.rebuttal.ui.windows;

import uk.co.rebuttalchat.rebuttal.ProfileId;

public record WindowSummary(ProfileId profileId, String windowId, String title, boolean minimized) {}
