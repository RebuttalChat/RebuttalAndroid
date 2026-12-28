package uk.co.rebuttalchat.rebuttal.connect;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.ConnId;
import uk.co.rebuttalchat.rebuttal.ProfileId;

public final class ProfileStore {
    private static final String PREFS = "rebuttal_profiles_v1";
    private static final String KEY_LIST = "profiles";
    private static final String KEY_ACTIVE = "active_profile_id";

    private final SharedPreferences prefs;

    public ProfileStore(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Profile> listAll() {
        List<Profile> out = new ArrayList<>();
        String raw = prefs.getString(KEY_LIST, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                out.add(Profile.fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException ignored) {}
        return out;
    }

    @Nullable
    public synchronized Profile getActive() {
        String rawActive = prefs.getString(KEY_ACTIVE, null);
        ProfileId activeId = null;
        if (rawActive != null && !rawActive.isEmpty()) {
            try {
                activeId = ProfileId.parse(rawActive);
            } catch (IllegalArgumentException ignored) {}
        }
        List<Profile> all = listAll();
        if (all.isEmpty()) {
            return null;
        }
        if (activeId != null) {
            for (Profile p : all) {
                if (p.profileId.equals(activeId)) {
                    return p;
                }
            }
        }
        return all.get(0);
    }


    public synchronized void save(@NonNull Profile profile) {
        List<Profile> all = listAll();
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).profileId.equals(profile.profileId)) {
                all.set(i, profile);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            all.add(profile);
        }

        JSONArray arr = new JSONArray();
        try {
            for (Profile p : all) {
                arr.put(p.toJson());
            }
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }

        prefs.edit()
                .putString(KEY_LIST, arr.toString())
                .apply();
    }

    public synchronized void saveAndActivate(@NonNull Profile profile) {
        save(profile);
        prefs.edit()
                .putString(KEY_ACTIVE, profile.profileId.value().toString())
                .apply();
    }


    public synchronized void setActive(@NonNull String profileId) {
        prefs.edit().putString(KEY_ACTIVE, profileId).apply();
    }

    public static Profile createProfile(@NonNull ServerEndpoint endpoint, boolean forceSignUp) {
        boolean signUp = forceSignUp || endpoint.inviteCode() != null;
        return new Profile(
                ProfileId.of(UUID.randomUUID()),
                endpoint.authority(),
                ConnId.of(UUID.randomUUID()),
                signUp,
                endpoint.inviteCode()
        );
    }

    public synchronized void remove(@NonNull ProfileId profileId) {
        List<Profile> all = listAll();
        all.removeIf(p -> p.profileId.equals(profileId));

        JSONArray arr = new JSONArray();
        try {
            for (Profile p : all) {
                arr.put(p.toJson());
            }
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }

        String currentActive = prefs.getString(KEY_ACTIVE, null);
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_LIST, arr.toString());
        if (profileId.toString().equals(currentActive)) {
            if (all.isEmpty()) {
                editor.remove(KEY_ACTIVE);
            } else {
                editor.putString(KEY_ACTIVE, all.get(0).profileId.toString());
            }
        }
        editor.apply();

    }

}
