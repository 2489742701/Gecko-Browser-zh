package com.example.geckobrowser;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Log;
import android.webkit.MimeTypeMap;

import org.mozilla.geckoview.GeckoSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Files chosen for a page's file field. Gecko can only read real files, so what the picker
 * returns is copied to the cache first; the copies go away at the next start.
 */
final class FileUploads {

    private FileUploads() {
    }

    interface Done {
        /** uris: file:// addresses, or null when a file could not be read. */
        void run(Uri[] uris);
    }

    private static File folder(Context context) {
        return new File(context.getCacheDir(), "uploads");
    }

    static Intent picker(GeckoSession.PromptDelegate.FilePrompt prompt) {
        Set<String> types = new LinkedHashSet<>();
        for (String accepted : prompt.mimeTypes == null ? new String[0] : prompt.mimeTypes) {
            String type = accepted.trim().toLowerCase(Locale.ROOT);
            if (type.startsWith(".")) {
                type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.substring(1));
            }
            if (type == null || type.indexOf('/') < 0) {
                types.clear(); // a kind of file Android does not know: offer everything
                break;
            }
            types.add(type);
        }
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE);
        if (types.size() == 1) {
            intent.setType(types.iterator().next());
        } else {
            intent.setType("*/*");
            if (!types.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
            }
        }
        if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return intent;
    }

    static List<Uri> chosen(Intent data) {
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN
                ? data.getClipData() : null;
        for (int i = 0; clip != null && i < clip.getItemCount(); i++) {
            if (clip.getItemAt(i).getUri() != null) {
                uris.add(clip.getItemAt(i).getUri());
            }
        }
        if (uris.isEmpty() && data != null && data.getData() != null) {
            uris.add(data.getData());
        }
        return uris;
    }

    /** Copies the files off the main thread and reports on it. */
    static void copy(Context activity, final List<Uri> uris, final Done done) {
        final Context context = activity.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Uri[] copies = new Uri[uris.size()];
            try {
                for (int i = 0; i < copies.length; i++) {
                    // Own folder per file: the page sees the name, which may repeat.
                    File dir = new File(folder(context), System.nanoTime() + "-" + i);
                    if (!dir.mkdirs()) {
                        throw new IOException("cannot create " + dir);
                    }
                    File copy = new File(dir, name(context, uris.get(i)));
                    copyOne(context, uris.get(i), copy);
                    copies[i] = Uri.fromFile(copy);
                }
            } catch (Exception e) {
                Log.w("GeckoBrowser", "Chosen file not readable", e);
                copies = null;
            }
            final Uri[] result = copies;
            main.post(() -> done.run(result));
        }, "file-upload").start();
    }

    private static void copyOne(Context context, Uri uri, File target) throws IOException {
        if ("file".equals(uri.getScheme())) {
            // Another app must not hand us our own files (passwords, history) to upload.
            String path = new File(String.valueOf(uri.getPath())).getCanonicalPath();
            String own = new File(context.getApplicationInfo().dataDir).getCanonicalPath();
            if (path.startsWith(own + "/")) {
                throw new IOException("own file");
            }
        }
        try (InputStream in = context.getContentResolver().openInputStream(uri);
                OutputStream out = new FileOutputStream(target)) {
            if (in == null) {
                throw new IOException("no data");
            }
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        }
    }

    private static String name(Context context, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            Cursor cursor = null;
            try {
                cursor = context.getContentResolver().query(uri,
                        new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (cursor != null && cursor.moveToFirst()) {
                    name = cursor.getString(0);
                }
            } catch (RuntimeException e) {
                Log.d("GeckoBrowser", "No file name", e);
            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
        }
        if (name == null || name.isEmpty()) {
            name = uri.getLastPathSegment();
        }
        name = name == null ? "" : name.replaceAll("[/\\\\\\x00-\\x1f]", "_");
        if (name.length() > 80) { // file names are limited to 255 bytes; keep the ending
            name = name.substring(name.length() - 80);
        }
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "file";
        }
        if (name.indexOf('.') < 0) {
            // Pages go by the ending, and Gecko derives the type from it.
            String type = context.getContentResolver().getType(uri);
            String ending = type == null ? null
                    : MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
            if (ending != null) {
                name += "." + ending;
            }
        }
        return name;
    }

    /** Removes the copies of the last run. */
    static void clear(Context activity) {
        final File folder = folder(activity);
        new Thread(() -> delete(folder), "clear-uploads").start();
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                delete(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
