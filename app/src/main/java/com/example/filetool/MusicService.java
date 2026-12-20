package com.example.filetool;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.*;
import java.io.File;
import java.util.*;

public class MusicService extends Service {
    MediaPlayer mp;
    final List<File> q = new ArrayList<>();
    int at, fails;
    AudioManager am;
    AudioFocusRequest focus;
    boolean resumeOnFocus;
    boolean started;

    final BroadcastReceiver noisy = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { pause(); }
    };

    public IBinder onBind(Intent i) { return null; }

    public void onCreate() {
        super.onCreate();
        am = getSystemService(AudioManager.class);
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, f);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("music", "Music", NotificationManager.IMPORTANCE_LOW));
    }

    PendingIntent act(String a) {
        return PendingIntent.getService(this, a.hashCode(), new Intent(this, MusicService.class).setAction(a),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    boolean playing() {
        try { return mp != null && mp.isPlaying(); } catch (IllegalStateException e) { return false; }
    }

    Notification note() {
        boolean on = playing();
        String title = q.isEmpty() ? "Devil Manager" : q.get(at).getName();
        return new Notification.Builder(this, "music").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText(q.isEmpty() ? "" : (at + 1) + " / " + q.size())
            .setOngoing(on).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Prev", act("PREV")).build())
            .addAction(new Notification.Action.Builder(on ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                on ? "Pause" : "Play", act("TOGGLE")).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", act("NEXT")).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", act("STOP")).build())
            .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build();
    }

    void refreshNote() {
        if (started) getSystemService(NotificationManager.class).notify(1, note());
    }

    public int onStartCommand(Intent i, int flags, int id) {
        if (i == null) { stopSelf(); return START_NOT_STICKY; }
        String a = i.getAction();
        if (a == null) {
            String path = i.getStringExtra("path");
            File first = path == null ? null : new File(path);
            if (first == null || first.getParentFile() == null) {
                // startForegroundService() obliges us to call startForeground() before stopping.
                goForeground();
                stopSelf();
                return START_NOT_STICKY;
            }
            q.clear();
            File[] all = first.getParentFile().listFiles();
            if (all != null) for (File f : all) if (MainActivity.type(f).equals("music")) q.add(f);
            Collections.sort(q);
            at = q.indexOf(first);
            if (at < 0) { q.add(first); at = q.size() - 1; }
            fails = 0;
            goForeground();
            play();
        } else if (mp != null && !q.isEmpty()) {
            switch (a) {
                case "TOGGLE": if (playing()) pause(); else resume(); break;
                case "NEXT": step(1); break;
                case "PREV": step(-1); break;
                case "STOP": stopForeground(true); stopSelf(); break;
                default: break;
            }
        } else stopSelf();
        return START_NOT_STICKY;
    }

    void goForeground() {
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, note());
        started = true;
    }

    void step(int d) {
        if (q.isEmpty()) { stopSelf(); return; }
        at = (at + d + q.size()) % q.size();
        play();
    }

    boolean grab() {
        // One request is reused for every track; building a new one each time leaked the previous request.
        if (focus == null) {
            AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(this::onFocus).build();
        }
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    void onFocus(int change) {
        if (mp == null) return;
        try {
            if (change == AudioManager.AUDIOFOCUS_LOSS) { resumeOnFocus = false; pause(); }
            else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) { resumeOnFocus = playing(); pause(); }
            else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) mp.setVolume(0.2f, 0.2f);
            else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                mp.setVolume(1f, 1f);
                if (resumeOnFocus) { resumeOnFocus = false; mp.start(); refreshNote(); }
            }
        } catch (IllegalStateException ignored) { }
    }

    void pause() {
        try { if (mp != null && mp.isPlaying()) mp.pause(); } catch (IllegalStateException ignored) { }
        refreshNote();
    }

    void resume() {
        try { if (mp != null) { grab(); mp.start(); } } catch (IllegalStateException ignored) { }
        refreshNote();
    }

    void play() {
        try {
            if (mp != null) { mp.release(); mp = null; }
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(q.get(at).getPath());
            mp.setOnCompletionListener(m -> step(1));
            mp.setOnErrorListener((m, what, extra) -> { skipBroken(); return true; });
            mp.prepare();
            if (!grab()) { /* play anyway: some devices never grant focus */ }
            mp.start();
            fails = 0;
            refreshNote();
        } catch (Exception e) { skipBroken(); }
    }

    /** A file that cannot be played is skipped; if every file in the queue fails, stop. */
    void skipBroken() {
        if (++fails >= q.size()) { stopForeground(true); stopSelf(); return; }
        step(1);
    }

    public void onDestroy() {
        try { unregisterReceiver(noisy); } catch (Exception ignored) { }
        if (focus != null && am != null) am.abandonAudioFocusRequest(focus);
        if (mp != null) { mp.release(); mp = null; }
        super.onDestroy();
    }
}
