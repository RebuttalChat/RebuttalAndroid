package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;

public final class ManagedConnection {
    public final ProfileSession session;
    public final Profile profile;
    @Nullable
    public WebSocketClient client;
    public boolean autoReconnect = true;
    public int reconnectAttempt = 0;
    @Nullable
    public Runnable pendingReconnect;
    @Nullable
    public String pendingEmail;
    @Nullable
    public String pendingPassword;

    ManagedConnection(ProfileSession session) {
        this.session = session;
        this.profile = session.profile;
    }
}