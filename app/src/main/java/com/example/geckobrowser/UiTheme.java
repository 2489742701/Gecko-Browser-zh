package com.example.geckobrowser;

import android.app.AlertDialog;
import android.content.Context;

/** Colour palettes for the light, dark and OLED (pure black) browser themes. */
public final class UiTheme {

    public static final String LIGHT = "light";
    public static final String DARK = "dark";
    public static final String OLED = "oled";

    public final String name;
    public final boolean dark;

    public final int toolbar;
    public final int toolbarIcon;
    public final int toolbarDivider;
    public final int addressBackground;
    public final int addressBorder;
    public final int addressText;
    public final int addressHint;
    public final int addressIcon;

    public final int pageBackground;
    public final int menuBackground;
    public final int menuDivider;
    public final int menuText;
    public final int menuIcon;
    public final int accent;

    public final int cardBackground;
    public final int cardActiveBackground;
    public final int previewBackground;
    public final int sectionBackground;
    public final int separator;
    public final int primaryText;
    public final int secondaryText;

    private UiTheme(String name, boolean dark,
            int toolbar, int toolbarIcon, int toolbarDivider,
            int addressBackground, int addressBorder, int addressText, int addressHint,
            int addressIcon, int pageBackground, int menuBackground, int menuDivider,
            int menuText, int menuIcon, int accent, int cardBackground, int cardActiveBackground,
            int previewBackground, int sectionBackground, int separator, int primaryText,
            int secondaryText) {
        this.name = name;
        this.dark = dark;
        this.toolbar = toolbar;
        this.toolbarIcon = toolbarIcon;
        this.toolbarDivider = toolbarDivider;
        this.addressBackground = addressBackground;
        this.addressBorder = addressBorder;
        this.addressText = addressText;
        this.addressHint = addressHint;
        this.addressIcon = addressIcon;
        this.pageBackground = pageBackground;
        this.menuBackground = menuBackground;
        this.menuDivider = menuDivider;
        this.menuText = menuText;
        this.menuIcon = menuIcon;
        this.accent = accent;
        this.cardBackground = cardBackground;
        this.cardActiveBackground = cardActiveBackground;
        this.previewBackground = previewBackground;
        this.sectionBackground = sectionBackground;
        this.separator = separator;
        this.primaryText = primaryText;
        this.secondaryText = secondaryText;
    }

    /** Modern light palette: near-white chrome, grey pill address field, blue accent. */
    private static final UiTheme LIGHT_THEME = new UiTheme(LIGHT, false,
            0xFFFFFFFF, 0xFF5F6368, 0xFFE8EAED,
            0xFFF1F3F4, 0x00000000, 0xFF202124, 0xFF5F6368, 0xFF5F6368,
            0xFFFFFFFF, 0xFFFFFFFF, 0xFFE8EAED, 0xFF202124, 0xFF5F6368, 0xFF1A73E8,
            0xFFFFFFFF, 0xFFE8F0FE, 0xFFF1F3F4, 0xFFF8F9FA, 0xFFE8EAED, 0xFF202124,
            0xFF5F6368);

    private static final UiTheme DARK_THEME = new UiTheme(DARK, true,
            0xFF202124, 0xFF9AA0A6, 0xFF3C4043,
            0xFF303134, 0x00000000, 0xFFE8EAED, 0xFF9AA0A6, 0xFF9AA0A6,
            0xFF202124, 0xFF303134, 0xFF3C4043, 0xFFE8EAED, 0xFF9AA0A6, 0xFF8AB4F8,
            0xFF303134, 0xFF39414D, 0xFF303134, 0xFF28292A, 0xFF3C4043, 0xFFE8EAED,
            0xFF9AA0A6);

    /** Pure black surfaces so OLED pixels stay off. */
    private static final UiTheme OLED_THEME = new UiTheme(OLED, true,
            0xFF000000, 0xFFBDC1C6, 0xFF1F1F1F,
            0xFF1C1C1C, 0x00000000, 0xFFE8EAED, 0xFF8F8F8F, 0xFF8F8F8F,
            0xFF000000, 0xFF121212, 0xFF1E1E1E, 0xFFE6E6E6, 0xFFBBBBBB, 0xFFA8C7FA,
            0xFF1C1C1C, 0xFF2A3440, 0xFF0A0A0A, 0xFF0E0E0E, 0xFF1E1E1E, 0xFFE6E6E6,
            0xFF8F8F8F);

    public static String currentName(Context context) {
        return context.getSharedPreferences("settingsPrefs", Context.MODE_PRIVATE)
                .getString("uiTheme", LIGHT);
    }

    public static UiTheme current(Context context) {
        String name = currentName(context);
        if (DARK.equals(name)) {
            return DARK_THEME;
        }
        if (OLED.equals(name)) {
            return OLED_THEME;
        }
        return LIGHT_THEME;
    }

    /** The same theme with purple browser chrome; dialogs and web pages keep their colours. */
    public UiTheme forPrivateMode() {
        return new UiTheme(name, dark,
                0xFF5E35B1, 0xFFFFFFFF, 0xFF7E57C2,
                0xFF4527A0, 0x00000000, 0xFFFFFFFF, 0xFFD1C4E9, 0xFFEDE7F6,
                pageBackground, 0xFF4A148C, 0xFF6A1B9A, 0xFFFFFFFF, 0xFFE1BEE7, 0xFFCE93D8,
                cardBackground, cardActiveBackground, previewBackground, sectionBackground,
                separator, primaryText, secondaryText);
    }

    /** The phone's own dialog theme (TouchWiz on Samsung), light or dark. */
    public int dialogTheme() {
        return dark ? AlertDialog.THEME_DEVICE_DEFAULT_DARK
                : AlertDialog.THEME_DEVICE_DEFAULT_LIGHT;
    }

    public int contextTheme() {
        return dark ? android.R.style.Theme_DeviceDefault
                : android.R.style.Theme_DeviceDefault_Light;
    }
}
