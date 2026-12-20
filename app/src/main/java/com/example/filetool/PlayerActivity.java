package com.example.filetool;
import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;
import java.util.*;

public class PlayerActivity extends Activity {
    boolean isVideo;
    VideoView video;
    int pos;
    boolean wasPlaying = true;

    public void onUserLeaveHint() {
        if (isVideo && video != null && video.isPlaying()) {
            try { enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder().build()); }
            catch (RuntimeException ignored) { }
        }
    }

    @SuppressWarnings("deprecation")
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.bars(this, 0xFF000000);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String path = getIntent().getStringExtra("path");
        if (path == null) { finish(); return; }
        File first = new File(path);
        isVideo = MainActivity.type(first).equals("video");
        List<File> queue = new ArrayList<>();
        File parent = first.getParentFile();
        File[] all = parent == null ? null : parent.listFiles();
        if (all != null) for (File f : all) if (MainActivity.type(f).equals(MainActivity.type(first))) queue.add(f);
        Collections.sort(queue);
        if (queue.isEmpty()) queue.add(first);
        int[] at = {Math.max(0, queue.indexOf(first))};
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        video = new VideoView(this);
        TextView name = Ui.text(this, "", 14, Ui.TXT);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 36));
        name.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xCC05060F, 0x0005060F}));
        Ui.glowText(name, Ui.CYAN, 8);
        box.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        box.addView(name, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        setContentView(box);
        MediaController mc = new MediaController(this);
        mc.setAnchorView(video);
        video.setMediaController(mc);
        Runnable play = () -> {
            File f = queue.get(at[0]);
            name.setText(f.getName() + (queue.size() > 1 ? "   (" + (at[0] + 1) + "/" + queue.size() + ")" : ""));
            pos = 0;
            video.setVideoPath(f.getPath());
            video.start();
        };
        mc.setPrevNextListeners(
            v -> { at[0] = (at[0] + 1) % queue.size(); play.run(); },
            v -> { at[0] = (at[0] + queue.size() - 1) % queue.size(); play.run(); });
        video.setOnPreparedListener(m -> mc.show(3500));
        video.setOnCompletionListener(m -> { if (queue.size() > 1) { at[0] = (at[0] + 1) % queue.size(); play.run(); } });
        video.setOnErrorListener((m, what, extra) -> {
            Toast.makeText(this, "Cannot play " + queue.get(at[0]).getName(), Toast.LENGTH_SHORT).show();
            if (queue.size() > 1) { at[0] = (at[0] + 1) % queue.size(); play.run(); } else finish();
            return true;
        });
        play.run();
    }

    protected void onPause() {
        super.onPause();
        // Keep the position so playback continues where it stopped after leaving the app.
        if (video != null && !isInPictureInPictureMode()) {
            pos = video.getCurrentPosition();
            wasPlaying = video.isPlaying();
            video.pause();
        }
    }

    protected void onResume() {
        super.onResume();
        if (video != null && pos > 0) {
            video.seekTo(pos);
            if (wasPlaying) video.start();
        }
    }
}
