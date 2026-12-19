package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;

import java.util.List;

import uk.co.rebuttalchat.java.protocol.V1StcLogin;
import uk.co.rebuttalchat.java.protocol.V1StcPacket;

public interface WebSocketClientListener {
    void onSocketOpened();
    void onConnectedV0(@NonNull String serverName, @NonNull String motd, @NonNull String iconUrl, @NonNull List<String> protocols);
    void onTwoFactorRequired(@NonNull String message);
    void onRefreshNow();
    void onAuthenticatedV1(@NonNull V1StcLogin loginPacket);
    void onV1Packet(@NonNull V1StcPacket packet);
    void onServerError(@NonNull String message);
    void onDisconnected(int code, @NonNull String reason);
}