package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.rebuttal.ProfileId;

/**
 * Helper to store cache out to disk
 * This allows us to have a UI on cold boot before
 * reconnections
 */
public final class Profile {
    public enum AuthState { NOT_LOGGED_IN, TWO_FACTOR_REQUIRED, AUTHENTICATED }

    public final ProfileId profileId;
    public final String authority;
    public String userName;
    public ConnId connId;
    public UserId userId;
    public AuthState authState;
    public String pinnedCertSha256;
    public boolean startInSignUp;
    @Nullable
    public String pendingInviteCode;
    public String serverName;
    public String serverMotd;
    public String serverIconUrl;

    public Profile(@NonNull ProfileId profileId, @NonNull String authority, @NonNull ConnId connId, boolean startInSignUp, @Nullable String pendingInviteCode) {
        this.profileId = profileId;
        this.authority = authority;
        this.connId = connId;
        this.authState = AuthState.NOT_LOGGED_IN;
        this.startInSignUp = startInSignUp;
        this.pendingInviteCode = pendingInviteCode;
        this.serverName = authority;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("profile_id", profileId.toString());
        o.put("authority", authority);
        o.put("conn_id", connId.toString());
        if (userId != null) {
            o.put("user_id", userId.toString());
        }
        o.put("auth_state", authState.name());
        o.put("start_in_sign_up", startInSignUp);
        if (userName != null) {
            o.put("user_name", userName);
        }
        if (pendingInviteCode != null) {
            o.put("pending_invite_code", pendingInviteCode);
        }
        if (serverName != null) {
            o.put("server_name", serverName);
        }
        if (serverMotd != null) {
            o.put("server_motd", serverMotd);
        }
        if (serverIconUrl != null) {
            o.put("server_icon_url", serverIconUrl);
        }
        if (pinnedCertSha256 != null) {
            o.put("pinned_cert_sha256", pinnedCertSha256);
        }
        return o;
    }

    public static Profile fromJson(@NonNull JSONObject o) throws JSONException {
        String rawPid = o.getString("profile_id");
        ProfileId pid;
        try {
            pid = ProfileId.parse(rawPid);
        } catch (IllegalArgumentException e) {
            pid = new ProfileId(UUID.nameUUIDFromBytes(rawPid.getBytes(StandardCharsets.UTF_8)));
        }
        Profile p = new Profile(
                pid,
                o.getString("authority"),
                ConnId.parse(o.getString("conn_id")),
                o.optBoolean("start_in_sign_up", false),
                o.has("pending_invite_code") ? o.getString("pending_invite_code") : null
        );
        if (o.has("pinned_cert_sha256")) {
            p.pinnedCertSha256 = o.getString("pinned_cert_sha256");
        }
        if (o.has("user_id")) {
            p.userId = UserId.parse(o.getString("user_id"));
        }
        if (o.has("user_name")) {
            p.userName = o.getString("user_name");
        }
        try {
            p.authState = AuthState.valueOf(o.optString("auth_state", AuthState.NOT_LOGGED_IN.name()));
        } catch (IllegalArgumentException e) {
            p.authState = AuthState.NOT_LOGGED_IN;
        }
        p.serverName = o.optString("server_name", p.authority);
        p.serverMotd = o.optString("server_motd", "");
        p.serverIconUrl = o.optString("server_icon_url");
        return p;
    }
}
