package uk.co.rebuttalchat.rebuttal.connect;

public enum ConnectionPhase {
    DISCONNECTED,
    CONNECTING_SOCKET,
    AWAITING_CREDENTIALS,
    AUTHENTICATING,
    TWO_FACTOR_REQUIRED,
    CONNECTED_V1
}