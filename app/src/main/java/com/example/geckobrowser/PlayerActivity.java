package com.example.geckobrowser;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Plays a page's video with Android's own player (VideoView / MediaPlayer and the system
 * playback controls). No web page is involved. Double tap left / right skips 10 s, double
 * tap in the middle pauses.
 */
public class PlayerActivity extends Activity {

    private static final String EXTRA_URLS = "urls";
    private static final String EXTRA_PAGE = "page";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_POSITION = "position";
    private static final String EXTRA_PRIVATE = "private";
    private static final int SKIP_MS = 10000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private VideoView video;
    private MediaController controller;
    private LinearLayout topBar;
    private LinearLayout problem;
    private ProgressBar loading;
    private TextView skipLabel;
    private String url;
    private VideoProxy.Source source;
    private int position;
    private boolean resumePlaying = true;
    private boolean prepared;

    static boolean isProxyOn(Context context) {
        return settings(context).getBoolean("videoProxy", true);
    }

    static boolean isExternalPlayerOn(Context context) {
        return settings(context).getBoolean("videoExternal", false);
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("settingsPrefs", MODE_PRIVATE);
    }

    static Intent intent(Context context, ArrayList<String> urls, String page, String title,
            int position, boolean privateMode) {
        return new Intent(context, PlayerActivity.class)
                .putStringArrayListExtra(EXTRA_URLS, urls)
                .putExtra(EXTRA_PAGE, page)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_POSITION, position)
                .putExtra(EXTRA_PRIVATE, privateMode);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Intent intent = getIntent();
        position = state != null ? state.getInt(EXTRA_POSITION)
                : intent.getIntExtra(EXTRA_POSITION, 0);
        source = new VideoProxy.Source(intent.getStringExtra(EXTRA_PAGE),
                intent.getBooleanExtra(EXTRA_PRIVATE, false));
        buildViews(intent.getStringExtra(EXTRA_TITLE));

        final List<String> urls = intent.getStringArrayListExtra(EXTRA_URLS);
        if (urls == null || urls.isEmpty() || MainActivity.runtime() == null) {
            finish(); // the browser was closed meanwhile
            return;
        }
        if (urls.size() == 1) {
            url = urls.get(0);
            open();
            return;
        }
        // Several playlists: find the main one off the UI thread.
        new Thread(() -> {
            String picked = null;
            try {
                picked = VideoProxy.get(MainActivity.runtime()).pickPlaylist(urls, source);
            } catch (java.io.IOException e) {
                Log.w("GeckoBrowser", "Video proxy unavailable", e);
            }
            final String result = picked == null ? urls.get(0) : picked;
            handler.post(() -> {
                url = result;
                if (!isFinishing()) {
                    open();
                }
            });
        }, "pick-playlist").start();
    }

    private void open() {
        if (isExternalPlayerOn(this)) {
            openExternally(true);
            return;
        }
        play();
    }

    private void buildViews(String title) {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        loading = new ProgressBar(this);
        root.addView(loading, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        skipLabel = new TextView(this);
        skipLabel.setTextColor(Color.WHITE);
        skipLabel.setTextSize(20);
        skipLabel.setBackgroundColor(Color.BLACK);
        skipLabel.setPadding(dp(14), dp(8), dp(14), dp(8));
        skipLabel.setVisibility(View.GONE);
        root.addView(skipLabel, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.BLACK);
        TextView name = barButton(title == null ? "" : title, null);
        topBar.addView(name, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        topBar.addView(barButton(getString(R.string.player_open_with), v -> openExternally(false)));
        topBar.addView(barButton(getString(R.string.player_close), v -> finish()));
        root.addView(topBar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        setContentView(root);

        // The system's own playback controls; the title bar follows them.
        controller = new MediaController(this) {
            @Override
            public void show(int timeout) {
                super.show(timeout);
                topBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void hide() {
                super.hide();
                if (problem == null && prepared) {
                    topBar.setVisibility(View.GONE);
                    hideSystemBars();
                }
            }

            @Override
            public boolean dispatchKeyEvent(android.view.KeyEvent event) {
                // The controls' window would swallow Back and only hide itself.
                if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                        finish();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        controller.setAnchorView(root);
        video.setMediaController(controller);

        final GestureDetector gestures = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (controller.isShowing()) {
                    controller.hide();
                } else if (prepared) {
                    controller.show();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                float x = e.getRawX() / Math.max(1, root.getWidth()); // the video may be narrower
                if (x < 0.4f) {
                    skip(-SKIP_MS);
                } else if (x > 0.6f) {
                    skip(SKIP_MS);
                } else if (video.isPlaying()) {
                    video.pause();
                    controller.show();
                } else {
                    video.start();
                }
                return true;
            }
        });
        // Always "handled": otherwise VideoView toggles the controls as well, on every event.
        View.OnTouchListener touch = (v, event) -> {
            gestures.onTouchEvent(event);
            return true;
        };
        video.setOnTouchListener(touch);
        root.setOnTouchListener(touch);
        // The touch that brings back hidden system bars never reaches the app: show the
        // playback controls together with the bars.
        root.setOnSystemUiVisibilityChangeListener(visibility -> {
            if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0 && prepared
                    && problem == null && !controller.isShowing()) {
                controller.show();
            }
        });
    }

    private TextView barButton(String text, View.OnClickListener onClick) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setTextSize(16);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (onClick != null) {
            button.setBackgroundResource(android.R.drawable.list_selector_background);
            button.setOnClickListener(onClick);
        }
        button.setPadding(dp(14), dp(12), dp(14), dp(12)); // after the background, which resets it
        return button;
    }

    private void skip(int delta) {
        if (!prepared || video.getDuration() <= 0) {
            return;
        }
        int target = Math.max(0, Math.min(video.getDuration() - 500,
                video.getCurrentPosition() + delta));
        video.seekTo(target);
        skipLabel.setText(delta < 0 ? "\u00ab 10 s" : "10 s \u00bb");
        skipLabel.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideSkipLabel);
        handler.postDelayed(hideSkipLabel, 700);
    }

    private final Runnable hideSkipLabel = () -> skipLabel.setVisibility(View.GONE);

    /** Address to hand to a player: through the local proxy unless that is switched off. */
    private Uri playableUri() {
        if (isProxyOn(this)) {
            try {
                return Uri.parse(VideoProxy.get(MainActivity.runtime()).localUrl(url, source));
            } catch (java.io.IOException e) {
                Log.w("GeckoBrowser", "Video proxy unavailable, using the address as it is", e);
            }
        }
        return Uri.parse(url);
    }

    private void play() {
        video.setOnPreparedListener(player -> {
            prepared = true;
            loading.setVisibility(View.GONE);
            if (player.getVideoWidth() > player.getVideoHeight()) {
                setRequestedOrientation(
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            if (position > 0) {
                video.seekTo(position);
            }
            if (resumePlaying) {
                video.start();
            }
            controller.show();
            player.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    loading.setVisibility(View.VISIBLE);
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                    loading.setVisibility(View.GONE);
                }
                return false;
            });
        });
        video.setOnErrorListener((player, what, extra) -> {
            Log.w("GeckoBrowser", "Player error " + what + "/" + extra);
            showProblem();
            return true;
        });
        video.setOnCompletionListener(player -> {
            loading.setVisibility(View.GONE);
            controller.show(0);
        });
        Uri uri = playableUri();
        if (isProxyOn(this) || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            video.setVideoURI(uri);
        } else {
            Map<String, String> headers = new HashMap<>();
            if (source.referrer != null) {
                headers.put("Referer", source.referrer);
            }
            headers.put("User-Agent", org.mozilla.geckoview.GeckoSession.getDefaultUserAgent());
            video.setVideoURI(uri, headers);
        }
        video.requestFocus();
    }

    /** This phone cannot decode the video: say so and offer other apps. */
    private void showProblem() {
        loading.setVisibility(View.GONE);
        if (problem != null) {
            return;
        }
        controller.hide();
        topBar.setVisibility(View.VISIBLE);
        problem = new LinearLayout(this);
        problem.setOrientation(LinearLayout.VERTICAL);
        problem.setGravity(Gravity.CENTER);
        problem.setPadding(dp(24), dp(24), dp(24), dp(24));
        TextView text = new TextView(this);
        text.setText(R.string.player_error);
        text.setTextColor(Color.WHITE);
        text.setTextSize(17);
        text.setGravity(Gravity.CENTER);
        problem.addView(text);
        android.widget.Button other = new android.widget.Button(this);
        other.setText(R.string.player_open_with);
        other.setOnClickListener(v -> openExternally(false));
        problem.addView(other, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(problem, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    /** Opens the video in another installed player (MX Player, VLC...). */
    private void openExternally(boolean fallBackToOwnPlayer) {
        if (url == null) {
            return;
        }
        if (prepared) {
            position = video.getCurrentPosition();
            video.pause();
        }
        Uri uri = playableUri();
        String[] types = VideoProxy.looksLikePlaylist(url)
                ? new String[] {"application/x-mpegURL", "application/vnd.apple.mpegurl", "video/*"}
                : new String[] {"video/*"};
        for (String type : types) {
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    .putExtra("title", getIntent().getStringExtra(EXTRA_TITLE))
                    .putExtra("position", position); // understood by MX Player and VLC
            if (getPackageManager().queryIntentActivities(view, 0).isEmpty()) {
                continue;
            }
            if (isProxyOn(this)) {
                VideoProxyService.start(this); // keep the browser alive behind the other app
            }
            startActivity(Intent.createChooser(view, getString(R.string.player_open_with)));
            finish();
            return;
        }
        Toast.makeText(this, R.string.player_no_app, Toast.LENGTH_LONG).show();
        if (fallBackToOwnPlayer) {
            play();
        }
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.ICE_CREAM_SANDWICH
                || android.view.ViewConfiguration.get(this).hasPermanentMenuKey()) {
            return; // no navigation bar; the status bar is hidden by the window flag
        }
        int flags = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        }
        root.setSystemUiVisibility(flags);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(EXTRA_POSITION, position);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (prepared) {
            resumePlaying = video.isPlaying();
            position = video.getCurrentPosition();
            video.pause();
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // VideoView loses its surface in the background and prepares again on return.
        prepared = false;
        loading.setVisibility(problem == null ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        video.stopPlayback();
        super.onDestroy();
    }
}
