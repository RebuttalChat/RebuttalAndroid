package uk.co.rebuttalchat.rebuttal.settings;

public enum DarkPreference {
    FOLLOW_SYSTEM("Follow System"),
    LIGHT("Always Light"),
    DARK("Always Dark");

    public final String displayName;
    DarkPreference(String displayName) { this.displayName = displayName; }
}