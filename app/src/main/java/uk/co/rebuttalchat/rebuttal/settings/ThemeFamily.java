package uk.co.rebuttalchat.rebuttal.settings;

import uk.co.rebuttalchat.rebuttal.R;

public enum ThemeFamily {
    BUBBLEGUM(
            "Bubblegum",
            R.style.Theme_Rebuttal_Bubblegum,
            R.style.Theme_Rebuttal_BubblegumDark
    ),
    ACCOUNTING(
            "Accounting",
            R.style.Theme_Rebuttal_Accounting,
            R.style.Theme_Rebuttal_AccountingDark
    ),
    ASPIRING_WEB_DEV(
            "AspiringWebDev",
            R.style.Theme_Rebuttal_AspiringWebDevLight,
            R.style.Theme_Rebuttal_AspiringWebDev
    );

    public final String displayName;
    public final int lightStyleRes;
    public final int darkStyleRes;

    ThemeFamily(String displayName, int lightStyleRes, int darkStyleRes) {
        this.displayName = displayName;
        this.lightStyleRes = lightStyleRes;
        this.darkStyleRes = darkStyleRes;
    }
}

