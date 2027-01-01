package com.example.geckobrowser;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;



public class SettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiTheme ui = UiTheme.current(this);
        setTheme(ui.dark ? android.R.style.Theme_DeviceDefault
                : android.R.style.Theme_DeviceDefault_Light);
        super.onCreate(savedInstanceState);
        if (UiTheme.OLED.equals(ui.name)) {
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.BLACK));
        }
        setContentView(R.layout.activity_settings);

        findViewById(R.id.setDefaultBrowserButton).setOnClickListener(view -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.app.role.RoleManager roleManager =
                        getSystemService(android.app.role.RoleManager.class);
                if (roleManager != null && roleManager.isRoleAvailable(
                        android.app.role.RoleManager.ROLE_BROWSER)) {
                    startActivityForResult(roleManager.createRequestRoleIntent(
                            android.app.role.RoleManager.ROLE_BROWSER), 1045);
                    return;
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                    return;
                } catch (android.content.ActivityNotFoundException ignored) {
                }
            }
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"));
            startActivity(Intent.createChooser(browserIntent,
                    getString(R.string.choose_default_browser)));
        });

        Button b = findViewById(R.id.settingsSaveButton);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {

                SharedPreferences.Editor editor = getSharedPreferences("settingsPrefs", MODE_PRIVATE).edit();

                Switch s;

                s = findViewById(R.id.desktopToggle);
                if (s.isChecked()){
                    editor.putBoolean("desktopMode", true);
                } else {
                    editor.putBoolean("desktopMode", false);
                }

                s = findViewById(R.id.disableJavascriptToggle);
                if (s.isChecked()){
                    editor.putBoolean("javascript", false);
                } else {
                    editor.putBoolean("javascript", true);

                }

                s = findViewById(R.id.autoHideBarToggle);
                if (s.isChecked()){
                    editor.putBoolean("autoHideBar", true);
                } else {
                    editor.putBoolean("autoHideBar", false);
                }

                s = findViewById(R.id.fullScreenModeToggle);
                editor.putBoolean("fullScreenMode", s.isChecked());

                s = findViewById(R.id.disableTPToggle);
                if (s.isChecked()){
                    editor.putBoolean("trackingProtection", false);
                } else {
                    editor.putBoolean("trackingProtection", true);
                }

                s = findViewById(R.id.hideWhiteSplashToggle);
                if (s.isChecked()){
                    editor.putBoolean("hideWhiteSplash", true);
                } else {
                    editor.putBoolean("hideWhiteSplash", false);
                }

                s = findViewById(R.id.searchSuggestionsToggle);
                if (s.isChecked()){
                    editor.putBoolean("searchSuggestions", true);
                } else {
                    editor.putBoolean("searchSuggestions", false);
                }

                s = findViewById(R.id.homepageForNewTabsToggle);
                editor.putBoolean("homepageForNewTabs", s.isChecked());

                int checkedTheme = ((android.widget.RadioGroup) findViewById(R.id.themeRadioGroup))
                        .getCheckedRadioButtonId();
                String newTheme = checkedTheme == R.id.themeDark ? UiTheme.DARK
                        : checkedTheme == R.id.themeOled ? UiTheme.OLED : UiTheme.LIGHT;
                // Switching to/from OLED adds/removes a page extension: needs a fresh engine.
                boolean oledChanged = UiTheme.OLED.equals(newTheme)
                        != UiTheme.OLED.equals(UiTheme.currentName(SettingsActivity.this));
                editor.putString("uiTheme", newTheme);

                boolean liveTabs = ((android.widget.RadioGroup) findViewById(R.id.tabModeRadioGroup))
                        .getCheckedRadioButtonId() == R.id.tabModeLive;
                boolean tabModeChanged = liveTabs != MainActivity.isLiveTabsMode(SettingsActivity.this);
                editor.putString("tabMode", liveTabs ? "live" : "classic");
                editor.putBoolean("clearTabsOnExit",
                        ((Switch) findViewById(R.id.clearTabsOnExitToggle)).isChecked());
                boolean blockAds = ((Switch) findViewById(R.id.blockAdsToggle)).isChecked();
                boolean blockAdsChanged = blockAds != getSharedPreferences("settingsPrefs",
                        MODE_PRIVATE).getBoolean("blockAds", false);
                editor.putBoolean("blockAds", blockAds);
                boolean ytLow = ((Switch) findViewById(R.id.ytLowThumbsToggle)).isChecked();
                boolean ytLowChanged = ytLow != getSharedPreferences("settingsPrefs",
                        MODE_PRIVATE).getBoolean("ytLowThumbs", false);
                editor.putBoolean("ytLowThumbs", ytLow);
                boolean videoPlayer = ((Switch) findViewById(R.id.videoPlayerToggle)).isChecked();
                boolean videoPlayerChanged = videoPlayer != MainActivity.isVideoPlayerOn(
                        SettingsActivity.this);
                editor.putBoolean("videoPlayer", videoPlayer);
                boolean savePasswords = ((Switch) findViewById(R.id.savePasswordsToggle)).isChecked();
                boolean savePasswordsChanged = savePasswords != MainActivity.isPasswordSavingOn(
                        SettingsActivity.this);
                editor.putBoolean("savePasswords", savePasswords);

                int checkedLite = ((android.widget.RadioGroup) findViewById(R.id.liteLevelGroup))
                        .getCheckedRadioButtonId();
                int liteLevel = checkedLite == R.id.liteLevel1 ? MainActivity.LITE
                        : checkedLite == R.id.liteLevel2 ? MainActivity.MORE_LITE
                        : checkedLite == R.id.liteLevel3 ? MainActivity.EXTRA_LITE
                        : MainActivity.LITE_OFF;
                boolean liteModeChanged = liteLevel != MainActivity.liteLevel(SettingsActivity.this);
                editor.putInt("liteLevel", liteLevel);
                editor.remove("liteMode");
                // Switches without special handling; true = needs a fresh engine.
                boolean engineChanged = false;
                for (Object[] item : SIMPLE_SWITCHES) {
                    boolean on = ((Switch) findViewById((Integer) item[0])).isChecked();
                    boolean before = getSharedPreferences("settingsPrefs", MODE_PRIVATE)
                            .getBoolean((String) item[1], (Boolean) item[2]);
                    editor.putBoolean((String) item[1], on);
                    engineChanged |= on != before && (Boolean) item[3];
                }
                editor.putString("ownBlocks",
                        ((EditText) findViewById(R.id.ownBlocksEditText)).getText().toString());
                EditText e;

                e = findViewById(R.id.userAgentEditText);
                editor.putString("userAgent", e.getText().toString().replace('\n', ' ').trim());

                e = findViewById(R.id.searchEngineEditText);
                editor.putString("searchEngine", e.getText().toString());

                e = findViewById(R.id.homepageEditText);
                editor.putString("homepage", e.getText().toString().trim());

                editor.commit(); //needs to be commit otherwise its stopped by restart

                MainActivity.sendSiteRules(SettingsActivity.this);

                // Engine prefs and session settings only apply to a fresh process.
                restartApp(liteModeChanged || tabModeChanged || blockAdsChanged
                        || ytLowChanged || oledChanged || videoPlayerChanged
                        || savePasswordsChanged || engineChanged);
            }
        });

        SharedPreferences prefs = getSharedPreferences("settingsPrefs", MODE_PRIVATE);
        Switch s;

        s = findViewById(R.id.desktopToggle);
        s.setChecked(prefs.getBoolean("desktopMode", false));

        s = findViewById(R.id.disableJavascriptToggle);
        s.setChecked(!prefs.getBoolean("javascript", true)); //reversed with !

        s = findViewById(R.id.autoHideBarToggle);
        s.setChecked(prefs.getBoolean("autoHideBar", false));

        s = findViewById(R.id.fullScreenModeToggle);
        s.setChecked(prefs.getBoolean("fullScreenMode", false));

        s = findViewById(R.id.disableTPToggle);
        s.setChecked(!prefs.getBoolean("trackingProtection", true)); //reversed with !

        s = findViewById(R.id.searchSuggestionsToggle);
        s.setChecked(prefs.getBoolean("searchSuggestions", true));

        s = findViewById(R.id.hideWhiteSplashToggle);
        s.setChecked(prefs.getBoolean("hideWhiteSplash", false));

        s = findViewById(R.id.homepageForNewTabsToggle);
        s.setChecked(prefs.getBoolean("homepageForNewTabs", true));

        int liteLevel = MainActivity.liteLevel(this);
        ((android.widget.RadioGroup) findViewById(R.id.liteLevelGroup)).check(
                liteLevel == MainActivity.LITE ? R.id.liteLevel1
                        : liteLevel == MainActivity.MORE_LITE ? R.id.liteLevel2
                        : liteLevel == MainActivity.EXTRA_LITE ? R.id.liteLevel3
                        : R.id.liteLevelOff);

        ((android.widget.RadioGroup) findViewById(R.id.tabModeRadioGroup)).check(
                MainActivity.isLiveTabsMode(this) ? R.id.tabModeLive : R.id.tabModeClassic);
        ((Switch) findViewById(R.id.clearTabsOnExitToggle)).setChecked(
                prefs.getBoolean("clearTabsOnExit", false));
        ((Switch) findViewById(R.id.blockAdsToggle)).setChecked(
                prefs.getBoolean("blockAds", false));
        ((Switch) findViewById(R.id.ytLowThumbsToggle)).setChecked(
                prefs.getBoolean("ytLowThumbs", false));
        ((Switch) findViewById(R.id.videoPlayerToggle)).setChecked(
                MainActivity.isVideoPlayerOn(this));
        ((Switch) findViewById(R.id.savePasswordsToggle)).setChecked(
                MainActivity.isPasswordSavingOn(this));
        setUpParentalToggle();
        for (Object[] item : SIMPLE_SWITCHES) {
            ((Switch) findViewById((Integer) item[0])).setChecked(
                    prefs.getBoolean((String) item[1], (Boolean) item[2]));
        }
        ((EditText) findViewById(R.id.ownBlocksEditText)).setText(prefs.getString("ownBlocks", ""));
        setUpRulesUpdate();
        setUpAbout();

        String themeName = UiTheme.currentName(this);
        ((android.widget.RadioGroup) findViewById(R.id.themeRadioGroup)).check(
                UiTheme.DARK.equals(themeName) ? R.id.themeDark
                        : UiTheme.OLED.equals(themeName) ? R.id.themeOled : R.id.themeLight);

        EditText e;
        e = findViewById(R.id.userAgentEditText);
        e.setText(prefs.getString("userAgent", ""));

        e = findViewById(R.id.searchEngineEditText);
        e.setText(prefs.getString("searchEngine", ""));

        e = findViewById(R.id.homepageEditText);
        e.setText(prefs.getString("homepage", "https://cn.bing.com"));

        applySettingsTheme(UiTheme.current(this));
    }

    /**
     * Card-and-pill look driven by the active theme. Colours are applied in code (not XML)
     * so a light/dark/OLED switch is reflected without rebuilding resources.
     */
    private void applySettingsTheme(UiTheme ui) {
        View root = findViewById(R.id.settingsRoot);
        root.setBackgroundColor(ui.sectionBackground);

        LinearLayout card = findViewById(R.id.settingsCard);
        GradientDrawable cardBackground = new GradientDrawable();
        cardBackground.setShape(GradientDrawable.RECTANGLE);
        cardBackground.setCornerRadius(dp(16));
        cardBackground.setColor(ui.cardBackground);
        card.setBackgroundDrawable(cardBackground);

        ((TextView) findViewById(R.id.settingsHeader)).setTextColor(ui.primaryText);
        styleControls((ViewGroup) root, ui);
    }

    private void styleControls(ViewGroup group, UiTheme ui) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof Switch) {
                styleSwitch((Switch) child, ui);
            } else if (child instanceof RadioButton) {
                styleRadioButton((RadioButton) child, ui);
            } else if (child instanceof EditText) {
                styleEditText((EditText) child, ui);
            } else if (child instanceof Button) {
                if (child.getId() == R.id.settingsSaveButton) {
                    stylePrimaryButton((Button) child, ui);
                } else {
                    styleSecondaryButton((Button) child, ui);
                }
            } else if (child instanceof TextView) {
                String tag = (String) ((TextView) child).getTag();
                if ("section".equals(tag)) {
                    ((TextView) child).setTextColor(ui.accent);
                } else if ("summary".equals(tag)) {
                    ((TextView) child).setTextColor(ui.secondaryText);
                } else {
                    ((TextView) child).setTextColor(ui.primaryText);
                }
            }
            if (child instanceof ViewGroup) {
                styleControls((ViewGroup) child, ui);
            }
        }
    }

    /** Rounded on/off pill with a white knob, tinted from the theme accent. */
    private void styleSwitch(Switch sw, UiTheme ui) {
        int trackWidth = dp(48);
        int trackHeight = dp(24);
        GradientDrawable on = pill(trackWidth, trackHeight, ui.accent);
        GradientDrawable off = pill(trackWidth, trackHeight, ui.separator);
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[] { android.R.attr.state_checked }, on);
        track.addState(new int[0], off);
        sw.setTrackDrawable(track);

        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setSize(dp(20), dp(20));
        knob.setColor(Color.WHITE);
        knob.setStroke(dp(1), ui.secondaryText);
        sw.setThumbDrawable(knob);
        sw.setTextOn("");
        sw.setTextOff("");
    }

    private GradientDrawable pill(int width, int height, int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setSize(width, height);
        shape.setCornerRadius(height / 2f);
        shape.setColor(color);
        return shape;
    }

    /** Square cell with a small accent dot inside once tapped (radio semantics kept). */
    private void styleRadioButton(RadioButton rb, UiTheme ui) {
        int size = dp(20);
        GradientDrawable frame = new GradientDrawable();
        frame.setShape(GradientDrawable.RECTANGLE);
        frame.setSize(size, size);
        frame.setCornerRadius(dp(2));
        frame.setColor(Color.TRANSPARENT);
        frame.setStroke(dp(2), ui.accent);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setSize(dp(8), dp(8));
        dot.setColor(ui.accent);
        LayerDrawable checked = new LayerDrawable(new android.graphics.drawable.Drawable[] { frame, dot });
        int inset = dp(6);
        checked.setLayerInset(1, inset, inset, inset, inset);

        GradientDrawable empty = new GradientDrawable();
        empty.setShape(GradientDrawable.RECTANGLE);
        empty.setSize(size, size);
        empty.setCornerRadius(dp(2));
        empty.setColor(Color.TRANSPARENT);
        empty.setStroke(dp(2), ui.secondaryText);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] { android.R.attr.state_checked }, checked);
        states.addState(new int[0], empty);
        rb.setButtonDrawable(states);
        rb.setTextColor(ui.primaryText);
        rb.setCompoundDrawablePadding(dp(10));
    }

    private void styleEditText(EditText edit, UiTheme ui) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(12));
        background.setColor(ui.addressBackground);
        background.setStroke(dp(1), ui.separator);
        edit.setBackgroundDrawable(background);
        edit.setTextColor(ui.addressText);
        edit.setHintTextColor(ui.addressHint);
        edit.setPadding(dp(12), dp(10), dp(12), dp(10));
    }

    private void stylePrimaryButton(Button b, UiTheme ui) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(24));
        background.setColor(ui.accent);
        b.setBackgroundDrawable(background);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
    }

    private void styleSecondaryButton(Button b, UiTheme ui) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(22));
        background.setStroke(dp(2), ui.accent);
        background.setColor(Color.TRANSPARENT);
        b.setBackgroundDrawable(background);
        b.setTextColor(ui.accent);
        b.setAllCaps(false);
    }

    private void setUpAbout() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            // leave the label empty when the package cannot be read
        }
        ((TextView) findViewById(R.id.aboutVersionText))
                .setText(getString(R.string.about_version, version));
        openLink(R.id.aboutUpstreamLink, R.string.about_upstream_url);
        openLink(R.id.aboutRepoLink, R.string.about_repo_url);
    }

    /** Makes a settings row open one of the project pages. */
    private void openLink(int viewId, int urlId) {
        findViewById(viewId).setOnClickListener(view -> startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse(getString(urlId)))));
    }

    private int dp(float value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    /** {switch id, setting, default, whether Gecko has to be restarted for it} */
    private static final Object[][] SIMPLE_SWITCHES = {
            {R.id.videoProxyToggle, "videoProxy", true, false},
            {R.id.videoExternalToggle, "videoExternal", false, false},
            {R.id.hideNavButtonsToggle, "hideNavButtons", false, false},
            {R.id.notifyUpdatesToggle, "notifyUpdates", false, false},
            {R.id.hideLocalIpToggle, "hideLocalIp", true, true},
            {R.id.blockThirdPartyCookiesToggle, "blockThirdPartyCookies", false, true},
            {R.id.resistFingerprintingToggle, "resistFingerprinting", false, true},
    };

    private void showRulesVersion() {
        ((android.widget.TextView) findViewById(R.id.rulesVersionText)).setText(getString(
                R.string.rules_version, String.valueOf(SiteRules.version(SiteRules.current(this)))));
    }

    private void setUpRulesUpdate() {
        showRulesVersion();
        final Button update = findViewById(R.id.updateRulesButton);
        update.setOnClickListener(view -> {
            if (MainActivity.runtime() == null) {
                android.widget.Toast.makeText(this, R.string.rules_need_browser,
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            update.setEnabled(false);
            update.setText(R.string.rules_updating);
            final android.content.Context context = getApplicationContext();
            OnlineUpdates.updateRules(context, MainActivity.runtime(),
                    () -> MainActivity.sendSiteRules(context), ok -> {
                        update.setEnabled(true);
                        update.setText(R.string.update_rules);
                        showRulesVersion();
                        if (!ok) {
                            android.widget.Toast.makeText(context, R.string.rules_update_failed,
                                    android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
        });
    }

    /**
     * Parental control applies at once (it is not part of "Save"): turning it on asks for a
     * new PIN, turning it off asks for the current one.
     */
    private void setUpParentalToggle() {
        final Switch toggle = findViewById(R.id.parentalToggle);
        toggle.setChecked(ParentalControl.isEnabled(this));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (checked == ParentalControl.isEnabled(this)) {
                return; // our own revert below
            }
            if (checked) {
                ParentalDialogs.askNewPin(this, () -> { }, () -> toggle.setChecked(false));
            } else {
                ParentalDialogs.askPin(this, () -> {
                    ParentalControl.disable(this);
                    android.widget.Toast.makeText(this, R.string.parental_disabled,
                            android.widget.Toast.LENGTH_SHORT).show();
                }, () -> toggle.setChecked(true));
            }
        });
    }

    /** Gecko reads engine prefs only at startup, so some changes restart the whole process. */
    static void restartProcess(Activity activity) {
        Intent intent = new Intent(activity, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        android.app.AlarmManager alarmManager =
                (android.app.AlarmManager) activity.getSystemService(ALARM_SERVICE);
        int flags = android.app.PendingIntent.FLAG_CANCEL_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
        }
        alarmManager.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 500,
                android.app.PendingIntent.getActivity(activity, 2, intent, flags));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            activity.finishAffinity();
        } else {
            activity.finish();
        }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private void restartApp(boolean restartProcess) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (restartProcess) {
            restartProcess(this);
            return;
        }
        this.startActivity(intent);
    }

    public void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) this.getSystemService(Activity.INPUT_METHOD_SERVICE);

        View view = this.getCurrentFocus();
        if (view == null) {
            view = new View(this);
        }
        imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }
}