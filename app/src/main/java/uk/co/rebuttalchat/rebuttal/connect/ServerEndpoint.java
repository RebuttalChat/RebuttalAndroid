package uk.co.rebuttalchat.rebuttal.connect;

import android.net.Uri;

import androidx.annotation.NonNull;

public record ServerEndpoint(String authority, String inviteCode) {

    /**
     * Parses user supplied URL or domain
     * We need the domain, the port and potentially an invite code
     */
    public static ServerEndpoint parse(@NonNull String rawInput) {
        if (rawInput.trim().isEmpty()) {
            throw new IllegalArgumentException("Server address cannot be empty");
        }
        String trimmed = rawInput.trim();
        String withScheme;
        if (!trimmed.contains("://")) {
            withScheme = "https://" + trimmed;
        } else {
            withScheme = trimmed;
        }

        Uri uri = Uri.parse(withScheme);
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("Invalid server host");
        }

        int port = uri.getPort();
        String authority = (port != -1) ? (host + ":" + port) : host;

        String invite = uri.getQueryParameter("invite");
        if (invite != null && invite.isEmpty()) {
            invite = null;
        }

        return new ServerEndpoint(authority, invite);
    }

    /** WebSocket endpoint for protocol v0/v1 IPC */
    public String wssIpcUrl() {
        return "wss://" + authority + "/ipc";
    }

    /** HTTPS origin for server icons, user avatars, and upload assets */
    public String httpsBaseUrl() {
        return "https://" + authority;
    }

    /** Resolves a server-relative asset path (e.g. "/uploads/abc.png") against httpsBaseUrl() */
    public String resolveHttpsAsset(@NonNull String pathOrUrl) {
        if (pathOrUrl.startsWith("https://")) {
            return pathOrUrl;
        }
        if (pathOrUrl.startsWith("http://")) {
            throw new IllegalArgumentException("Insecure asset URL rejected: " + pathOrUrl);
        }
        String cleanPath = pathOrUrl.startsWith("/") ? pathOrUrl : ("/" + pathOrUrl);
        return httpsBaseUrl() + cleanPath;
    }
}
