package uk.co.rebuttalchat.rebuttal;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import uk.co.rebuttalchat.rebuttal.connect.RebuttalConnectionService;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;

public class RebuttalApp extends Application {
    public static final long HANDOVER_GRACE_MS = 30_000L;

    private final Handler handoverHandler = new Handler(Looper.getMainLooper());
    private int startedActivityCount = 0;

    private final Runnable stopServiceAfterHandover = () -> {
        if (startedActivityCount <= 0 && !new ClientPreferences(this).isBackgroundServiceEnabled()) {
            stopService(new Intent(this, RebuttalConnectionService.class));
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureBaseChannels(this);

        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                handoverHandler.removeCallbacks(stopServiceAfterHandover);
                boolean wasBackground = (startedActivityCount == 0);
                startedActivityCount++;
                if (wasBackground) {
                    SessionRepository.getInstance(RebuttalApp.this).setAppInForeground(true);
                    RebuttalConnectionService.start(RebuttalApp.this);
                }
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                startedActivityCount = Math.max(0, startedActivityCount - 1);
                if (startedActivityCount == 0) {
                    SessionRepository.getInstance(RebuttalApp.this).setAppInForeground(false);
                    scheduleHandoverCheck();
                }
            }

            @Override public void onActivityCreated(@NonNull Activity a, @Nullable Bundle b) {}
            @Override public void onActivityResumed(@NonNull Activity a) {}
            @Override public void onActivityPaused(@NonNull Activity a) {}
            @Override public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle b) {}
            @Override public void onActivityDestroyed(@NonNull Activity a) {}
        });
    }

    /** Called immediately when the user toggles the background service preference */
    public void onBackgroundServicePreferenceChanged(boolean enabled) {
        handoverHandler.removeCallbacks(stopServiceAfterHandover);
        if (enabled) {
            RebuttalConnectionService.start(this);
        } else if (startedActivityCount <= 0) {
            stopService(new Intent(this, RebuttalConnectionService.class));
        }
    }

    private void scheduleHandoverCheck() {
        handoverHandler.removeCallbacks(stopServiceAfterHandover);
        if (!new ClientPreferences(this).isBackgroundServiceEnabled()) {
            handoverHandler.postDelayed(stopServiceAfterHandover, HANDOVER_GRACE_MS);
        }
    }
}
