package com.example.geckobrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Rules for what sites may not download (rules/site-rules.json in the repository). The copy
 * built into the APK is used until a newer one has been downloaded.
 */
final class SiteRules {

    static final String URL = "https://raw.githubusercontent.com/" + OnlineUpdates.REPOSITORY
            + "/master/rules/site-rules.json";
    private static final String FILE = "site-rules.json";
    private static final int FORMAT = 1;
    private static final int MAX_BYTES = 1024 * 1024;

    private SiteRules() {
    }

    /** The newest usable rules. */
    static synchronized String current(Context context) {
        String builtIn = null;
        try (InputStream in = context.getAssets().open(FILE)) {
            builtIn = read(in);
        } catch (IOException e) {
            Log.e("GeckoBrowser", "Built-in site rules missing", e);
        }
        File file = new File(context.getFilesDir(), FILE);
        if (file.isFile()) {
            try (InputStream in = new FileInputStream(file)) {
                String downloaded = read(in);
                if (version(downloaded) > version(builtIn)) {
                    return downloaded;
                }
            } catch (IOException e) {
                Log.w("GeckoBrowser", "Downloaded site rules unreadable", e);
            }
        }
        return builtIn == null ? "{}" : builtIn;
    }

    /** Version of a rules file, or -1 when it is not one this browser understands. */
    static long version(String json) {
        try {
            JSONObject rules = new JSONObject(json == null ? "" : json);
            return rules.getInt("format") == FORMAT && rules.has("hosts") && rules.has("sites")
                    ? rules.getLong("version") : -1;
        } catch (JSONException e) {
            return -1;
        }
    }

    /** Keeps downloaded rules when they are valid and newer; true when they were stored. */
    static synchronized boolean store(Context context, String json) throws IOException {
        long version = version(json);
        if (version < 0) {
            throw new IOException("not a site rules file");
        }
        if (version <= version(current(context))) {
            return false;
        }
        File file = new File(context.getFilesDir(), FILE);
        File tmp = new File(context.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.getBytes("UTF-8"));
        }
        if (!tmp.renameTo(file)) {
            throw new IOException("cannot replace " + file);
        }
        return true;
    }

    /** Setting: sites the user chose to load completely, without lite blocking. */
    static final String FULL_SITES = "fullSites";
    /** Setting: sites the user chose to load without any scripts. */
    static final String PLAIN_SITES = "plainSites";

    static java.util.Set<String> sites(Context context, String setting) {
        return new java.util.TreeSet<>(context
                .getSharedPreferences("settingsPrefs", Context.MODE_PRIVATE)
                .getStringSet(setting, new java.util.HashSet<>()));
    }

    /** Puts a site on one of the two lists (and off the other), or off both. */
    static void setSite(Context context, String host, String setting, boolean on) {
        SharedPreferences.Editor editor = context
                .getSharedPreferences("settingsPrefs", Context.MODE_PRIVATE).edit();
        for (String list : new String[] {FULL_SITES, PLAIN_SITES}) {
            java.util.Set<String> sites = sites(context, list);
            if (on && list.equals(setting)) {
                sites.add(host);
            } else {
                sites.remove(host);
            }
            editor.putStringSet(list, sites);
        }
        editor.apply();
    }

    /** What the webrules extension needs to know. */
    static JSONObject config(Context context) throws JSONException {
        SharedPreferences prefs =
                context.getSharedPreferences("settingsPrefs", Context.MODE_PRIVATE);
        return new JSONObject()
                .put("level", MainActivity.liteLevel(context))
                .put("own", prefs.getString("ownBlocks", ""))
                .put("full", new org.json.JSONArray(sites(context, FULL_SITES)))
                .put("plain", new org.json.JSONArray(sites(context, PLAIN_SITES)))
                .put("rules", current(context));
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            if (out.size() > MAX_BYTES) {
                throw new IOException("file too large");
            }
        }
        return out.toString("UTF-8");
    }
}
