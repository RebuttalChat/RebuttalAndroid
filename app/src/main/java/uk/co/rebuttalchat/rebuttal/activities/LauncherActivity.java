package uk.co.rebuttalchat.rebuttal.activities;

import android.app.UiModeManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.car.app.activity.CarAppActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import uk.co.rebuttalchat.rebuttal.R;

public final class LauncherActivity extends BaseThemedActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!isCarEnvironment()) {
            launchMainAndFinish();
            return;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.app_name)
                .setItems(new CharSequence[]{getString(R.string.car_mode), getString(R.string.app)}, (dialog, which) -> {
                    if (which == 0) {
                        launchCarAndFinish();
                    } else {
                        launchMainAndFinish();
                    }
                })
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    private boolean isCarEnvironment() {
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) {
            return true;
        }
        UiModeManager uiModeManager = getSystemService(UiModeManager.class);
        return uiModeManager != null
                && uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_CAR;
    }

    private void launchMainAndFinish() {
        Intent forward = new Intent(this, MainActivity.class);
        if (getIntent() != null) {
            if (getIntent().getExtras() != null) {
                forward.putExtras(getIntent().getExtras());
            }
            forward.setData(getIntent().getData());
        }
        startActivity(forward);
        finish();
    }

    private void launchCarAndFinish() {
        Intent carIntent = new Intent(this, CarAppActivity.class);
        startActivity(carIntent);
        finish();
    }
}
