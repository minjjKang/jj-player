package dev.jj.seekprobe;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.IOException;

/** Isolated local-file measurement harness. Uses the platform's own A/V clock. */
public final class SeekActivity extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "PlatformSeekProbe";
    private FrameLayout root;
    private SurfaceView video;
    private MediaPlayer player;
    private boolean ready;
    private long startMs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Uri uri = getIntent().getData();
        if (uri == null || !("file".equals(uri.getScheme()) || "content".equals(uri.getScheme()))) {
            finish();
            return;
        }
        startMs = state == null ? Math.max(0, getIntent().getIntExtra("position", 0))
                : state.getLong("position");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root = new FrameLayout(this);
        video = new SurfaceView(this);
        root.addView(video);
        video.getHolder().addCallback(this);
        setContentView(root);
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onDoubleTap(MotionEvent event) {
                if (ready && event.getX() > root.getWidth() / 2f) {
                    seek(Math.min(player.getDuration(), (long) player.getCurrentPosition() + 10_000));
                }
                return true;
            }
        });
        root.setOnTouchListener((view, event) -> gestures.onTouchEvent(event));
    }

    private void seek(long ms) {
        Log.i(TAG, "seek requestedMs=" + ms + " monotonicNs=" + System.nanoTime());
        player.seekTo(ms, MediaPlayer.SEEK_CLOSEST);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        MediaPlayer current = new MediaPlayer();
        player = current;
        current.setOnErrorListener((mp, what, extra) -> {
            ready = false;
            Log.e(TAG, "platform error what=" + what + " extra=" + extra);
            finish();
            return true;
        });
        current.setOnVideoSizeChangedListener((mp, width, height) -> {
            if (mp != player || width <= 0 || height <= 0) return;
            float scale = Math.min((float) root.getWidth() / width, (float) root.getHeight() / height);
            if (scale > 0) video.setLayoutParams(new FrameLayout.LayoutParams(
                    Math.round(width * scale), Math.round(height * scale), Gravity.CENTER));
        });
        current.setOnPreparedListener(mp -> {
            if (mp != player) return;
            ready = true;
            if (startMs > 0) seek(startMs);
            else mp.start();
        });
        current.setOnSeekCompleteListener(mp -> {
            if (mp != player) return;
            Log.i(TAG, "seek completed playerMs=" + mp.getCurrentPosition()
                    + " monotonicNs=" + System.nanoTime());
            if (!mp.isPlaying()) mp.start();
        });
        try {
            current.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            current.setDisplay(holder);
            current.setDataSource(this, getIntent().getData());
            current.prepareAsync();
        } catch (IOException | RuntimeException failure) {
            Log.e(TAG, "Cannot prepare local media", failure);
            finish();
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override public void surfaceDestroyed(SurfaceHolder holder) { releasePlayer(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong("position", ready ? player.getCurrentPosition() : startMs);
    }

    private void releasePlayer() {
        if (player == null) return;
        if (ready) startMs = player.getCurrentPosition();
        ready = false;
        player.release();
        player = null;
    }

    @Override protected void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }
}
