package com.example.filetool;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;

public class MainActivity extends Activity {
    interface Job { void run() throws Exception; }
    interface Each { void run(File f) throws Exception; }
    interface Scan { void run(AtomicBoolean cancel, AtomicInteger seen) throws Exception; }

    /** Views of one file row, kept so list rows can be recycled. */
    static final class Holder {
        LinearLayout root;
        FrameLayout tile;
        ImageView ic, thumb, chev;
        TextView name, meta;
        volatile String key;
    }

    /** A file and its size, used by the "largest files" scan. */
    static final class Big {
        final File f; final long n;
        Big(File f, long n) { this.f = f; this.n = n; }
    }

    final File root = Environment.getExternalStorageDirectory();
    final File[] dir = {root, root};
    final ListView[] list = new ListView[2];
    final TextView[] head = new TextView[2];
    final List<List<File>> items = new ArrayList<>();
    int active = 0;

    boolean rooted = false, selecting = false, showHidden = false, stacked = false;
    int sort = 0;
    final Set<File> picked = new HashSet<>();
    final Set<String> rootDirs = Collections.synchronizedSet(new HashSet<>());
    final File[] shownDir = new File[2];
    static final java.text.SimpleDateFormat DATE = new java.text.SimpleDateFormat("d MMM yyyy", Locale.getDefault());
    final LinearLayout[] cols = new LinearLayout[2];
    final ImageView[] dockIcon = new ImageView[6];
    final TextView[] dockText = new TextView[6];
    LinearLayout panes, meter;
    View meterUsed, meterFree;
    Ui.IconButton layoutBtn;
    TextView sub, storageText;
    int paneInset;
    final LruCache<String, Bitmap> thumbs = new LruCache<>(150);
    final ExecutorService pool = Executors.newFixedThreadPool(3);

    int dp(float v) { return Ui.dp(this, v); }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences pf = getPreferences(0);
        sort = pf.getInt("sort", 0);
        showHidden = pf.getBoolean("hidden", false);
        stacked = pf.contains("stacked") ? pf.getBoolean("stacked", false) : getResources().getConfiguration().screenWidthDp < 600;
        paneInset = new Ui.Glow(this, 0, 0, 0, 18, 5, 1.5f).inset();
        cleanCache();
        LinearLayout page = Ui.page(this);
        page.addView(header());
        page.addView(meterBar());
        panes = new LinearLayout(this);
        panes.setPadding(dp(4), 0, dp(4), 0);
        for (int i = 0; i < 2; i++) {
            final int p = i;
            items.add(new ArrayList<>());
            cols[p] = column();
            cols[p].setPadding(paneInset + dp(3), paneInset + dp(3), paneInset + dp(3), paneInset + dp(3));
            head[p] = text("", 11, Ui.TXT);
            head[p].setTypeface(Typeface.MONOSPACE);
            head[p].setSingleLine();
            head[p].setEllipsize(TextUtils.TruncateAt.START);
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(10), dp(8), dp(10), dp(8));
            bar.setBackground(Ui.ripple(this, Ui.glow(this, 0xFF151A32, Ui.alpha(Ui.VIOLET, 90), 11, 0), Ui.CYAN, 11));
            ImageView pin = Ui.icon(this, R.drawable.ic_pin, Ui.CYAN);
            bar.addView(pin, new LinearLayout.LayoutParams(dp(14), dp(14)));
            head[p].setPadding(dp(8), 0, 0, 0);
            bar.addView(head[p], new LinearLayout.LayoutParams(0, -2, 1));
            bar.setOnClickListener(v -> { active = p; refresh(); goTo(); });
            list[p] = new ListView(this);
            list[p].setDivider(null);
            list[p].setSelector(new ColorDrawable(0));
            list[p].setVerticalScrollBarEnabled(false);
            list[p].setOverScrollMode(View.OVER_SCROLL_NEVER);
            list[p].setOnItemClickListener((a, v, n, id) -> { active = p; refresh(); open(n); });
            list[p].setOnItemLongClickListener((a, v, n, id) -> {
                active = p; refresh();
                if (n > 0) {
                    File f = items.get(p).get(n - 1);
                    if (selecting && isDir(f)) { dir[p] = f; refresh(); } else actions(f);
                }
                return true;
            });
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
            hp.setMargins(0, 0, 0, dp(4));
            cols[p].addView(bar, hp);
            cols[p].addView(list[p], new LinearLayout.LayoutParams(-1, 0, 1));
            panes.addView(cols[p]);
        }
        page.addView(panes, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(dock());
        setContentView(page);
        layoutPanes();
        askPermission();
    }

    View header() {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(8), dp(10), dp(4));
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(new Ui.Glow(this, Ui.MAGENTA, Ui.VIOLET, Ui.alpha(Ui.MAGENTA, 230), 15, 6, 1.5f));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        badge.addView(logo, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        top.addView(badge, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout heading = column();
        heading.setPadding(dp(8), 0, 0, 0);
        SpannableString name = new SpannableString("DEVIL MANAGER");
        name.setSpan(new ForegroundColorSpan(Ui.MAGENTA), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        name.setSpan(new ForegroundColorSpan(Ui.CYAN), 6, 13, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView title = text("", 18, Ui.TXT);
        title.setText(name);
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        title.setLetterSpacing(0.12f);
        Ui.glowText(title, Ui.VIOLET, 10);
        sub = text("", 11, Ui.DIM);
        sub.setLetterSpacing(0.04f);
        heading.addView(title);
        heading.addView(sub);
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        layoutBtn = new Ui.IconButton(this, R.drawable.ic_rows, Ui.CYAN, 40);
        layoutBtn.setOnClickListener(v -> {
            stacked = !stacked;
            getPreferences(0).edit().putBoolean("stacked", stacked).apply();
            layoutPanes();
        });
        Ui.IconButton more = new Ui.IconButton(this, R.drawable.ic_more, Ui.MAGENTA, 40);
        more.setOnClickListener(v -> appMenu());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(40), dp(40));
        bp.setMargins(dp(4), 0, dp(4), 0);
        top.addView(layoutBtn, bp);
        top.addView(more, bp);
        return top;
    }

    View meterBar() {
        LinearLayout box = column();
        box.setPadding(dp(20), dp(2), dp(20), dp(8));
        storageText = text("", 10, Ui.DIM);
        storageText.setLetterSpacing(0.05f);
        meter = new LinearLayout(this);
        meter.setBackground(Ui.round(this, 0xFF141A33, 4));
        meterUsed = new View(this);
        meterUsed.setBackground(Ui.grad(this, Ui.CYAN, Ui.MAGENTA, 4));
        meterFree = new View(this);
        meter.addView(meterUsed, new LinearLayout.LayoutParams(0, -1, 0.5f));
        meter.addView(meterFree, new LinearLayout.LayoutParams(0, -1, 0.5f));
        box.addView(storageText);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, dp(5));
        mp.topMargin = dp(5);
        box.addView(meter, mp);
        return box;
    }

    void updateMeter() {
        long total = root.getTotalSpace(), free = root.getFreeSpace();
        float used = total > 0 ? Math.min(1f, Math.max(0.01f, (total - free) / (float) total)) : 0.01f;
        ((LinearLayout.LayoutParams) meterUsed.getLayoutParams()).weight = used;
        ((LinearLayout.LayoutParams) meterFree.getLayoutParams()).weight = 1f - used;
        meter.requestLayout();
        storageText.setText(android.text.format.Formatter.formatShortFileSize(this, total - free) + " used   •   "
            + android.text.format.Formatter.formatShortFileSize(this, free) + " free of "
            + android.text.format.Formatter.formatShortFileSize(this, total));
    }

    View dock() {
        LinearLayout tools = new LinearLayout(this);
        Ui.Glow g = new Ui.Glow(this, 0xFF131938, 0xFF0A0D20, Ui.alpha(Ui.CYAN, 130), 26, 6, 1.2f);
        tools.setBackground(g);
        int in = g.inset();
        tools.setPadding(in + dp(4), in + dp(2), in + dp(4), in + dp(2));
        String[] labels = {"New", "Places", "Find", "Select", "Sync", "Root"};
        int[] icons = {R.drawable.ic_add, R.drawable.ic_star, R.drawable.ic_search, R.drawable.ic_select, R.drawable.ic_swap, R.drawable.ic_terminal};
        Runnable[] jobs = {this::newItem, this::places, this::find, this::batch,
            () -> { dir[1 - active] = dir[active]; refresh(); }, this::toggleRoot};
        for (int i = 0; i < labels.length; i++) {
            final Runnable job = jobs[i];
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(7), 0, dp(6));
            cell.setBackground(Ui.ripple(this, null, Ui.CYAN, 18));
            dockIcon[i] = Ui.icon(this, icons[i], Ui.TXT);
            cell.addView(dockIcon[i], new LinearLayout.LayoutParams(dp(22), dp(22)));
            dockText[i] = text(labels[i], 10, Ui.DIM);
            dockText[i].setGravity(Gravity.CENTER);
            dockText[i].setLetterSpacing(0.05f);
            dockText[i].setPadding(0, dp(3), 0, 0);
            cell.addView(dockText[i]);
            cell.setOnClickListener(v -> job.run());
            tools.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.setMargins(dp(8), dp(2), dp(8), dp(6));
        tools.setLayoutParams(tp);
        return tools;
    }

    void dockState(int i, boolean on, int color) {
        dockIcon[i].setColorFilter(on ? color : Ui.TXT);
        dockText[i].setTextColor(on ? color : Ui.DIM);
        Ui.glowText(dockText[i], on ? color : 0, on ? 6 : 0);
    }

    void layoutPanes() {
        panes.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int p = 0; p < 2; p++) {
            LinearLayout.LayoutParams cp = stacked ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, -1, 1);
            cp.setMargins(dp(1), dp(1), dp(1), dp(1));
            cols[p].setLayoutParams(cp);
        }
        layoutBtn.tint(Ui.CYAN, stacked ? R.drawable.ic_rows : R.drawable.ic_columns);
        panes.requestLayout();
    }

    void appMenu() {
        menu("Devil Manager", new String[]{"Installed apps (extract APK)", "Sort files", showHidden ? "Hide hidden files" : "Show hidden files",
            "Select all in this folder", "Largest files in this folder", "About"}, new Job[]{
            () -> apps(false),
            () -> menu("Sort by", new String[]{"Name", "Size (largest)", "Date (newest)"}, new Job[]{
                () -> setSort(0), () -> setSort(1), () -> setSort(2)}),
            () -> { showHidden = !showHidden; getPreferences(0).edit().putBoolean("hidden", showHidden).apply(); refresh(); },
            () -> { selecting = true; picked.clear(); picked.addAll(items.get(active)); refresh();
                    Toast.makeText(this, picked.size() + " selected. Tap Select to choose an action", Toast.LENGTH_LONG).show(); },
            this::largest,
            () -> msg("Devil Manager", "Version " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName
                + "\nDual-pane file manager with media player, Office viewer, APK editor/signer, DEX (smali) editor and root mode.")});
    }

    void setSort(int s) {
        sort = s;
        getPreferences(0).edit().putInt("sort", s).apply();
        refresh();
    }

    /** Files copied out of root-only folders are only needed briefly; drop old ones. */
    void cleanCache() {
        File[] old = getCacheDir().listFiles();
        if (old == null) return;
        long limit = System.currentTimeMillis() - 86_400_000L;
        for (File f : old) if (f.isFile() && f.lastModified() < limit) f.delete();
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    TextView text(String s, int size, int color) { return Ui.text(this, s, size, color); }

    void askPermission() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); } catch (Exception ignored) { }
                }
            }
        } else {
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                need.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
                need.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    protected void onResume() { super.onResume(); refresh(); }
    protected void onDestroy() { pool.shutdownNow(); super.onDestroy(); }
    public void onRequestPermissionsResult(int r, String[] p, int[] g) { refresh(); }

    static String type(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.matches(".*\\.(mp3|m4a|aac|ogg|wav|flac)")) return "music";
        if (n.matches(".*\\.(mp4|mkv|webm|3gp)")) return "video";
        if (n.matches(".*\\.(jpg|jpeg|png|gif|webp|bmp)")) return "image";
        if (n.matches(".*\\.(docx|xlsx|pptx)")) return "doc";
        if (n.endsWith(".dex")) return "dex";
        if (n.endsWith(".apk")) return "apk";
        if (n.endsWith(".zip") || n.endsWith(".jar")) return "zip";
        return "file";
    }

    boolean isDir(File f) { return f.isDirectory() || rootDirs.contains(f.getPath()); }

    boolean inStorage(File f) { return (f.getPath() + "/").startsWith(root.getPath() + "/"); }

    View upRow() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(10), dp(8), dp(10));
        r.addView(Ui.icon(this, R.drawable.ic_back, Ui.DIM), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = text("Parent folder", 13, Ui.DIM);
        t.setPadding(dp(12), 0, 0, 0);
        r.addView(t);
        return r;
    }

    View newRow(Holder h) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(6), dp(8), dp(6));
        h.root = r;
        h.tile = new FrameLayout(this);
        h.ic = new ImageView(this);
        h.tile.addView(h.ic, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        h.thumb = new ImageView(this);
        h.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        h.thumb.setBackground(Ui.round(this, 0xFF000000, 12));
        h.thumb.setClipToOutline(true);
        h.thumb.setVisibility(View.GONE);
        h.tile.addView(h.thumb, new FrameLayout.LayoutParams(-1, -1));
        r.addView(h.tile, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout c = column();
        c.setPadding(dp(12), 0, dp(4), 0);
        h.name = text("", 14, Ui.TXT);
        h.name.setSingleLine();
        h.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        h.meta = text("", 11, Ui.DIM);
        h.meta.setSingleLine();
        c.addView(h.name);
        c.addView(h.meta);
        r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        h.chev = Ui.icon(this, R.drawable.ic_chevron, Ui.DIM);
        r.addView(h.chev, new LinearLayout.LayoutParams(dp(18), dp(18)));
        return r;
    }

    void bind(Holder h, File f) {
        boolean pick = picked.contains(f), folder = isDir(f);
        String type = folder ? "dir" : type(f);
        int color = pick ? Ui.MAGENTA : Ui.typeColor(type);
        h.root.setBackground(pick ? Ui.glow(this, Ui.alpha(Ui.MAGENTA, 30), Ui.alpha(Ui.MAGENTA, 200), 14, 0) : null);
        h.tile.setBackground(Ui.glow(this, Ui.alpha(color, pick ? 70 : 26), Ui.alpha(color, 150), 12, 0));
        h.ic.setImageResource(pick ? R.drawable.ic_check : Ui.typeIcon(type));
        h.ic.setColorFilter(color);
        h.name.setText(f.getName());
        h.meta.setText((folder ? "Folder" : android.text.format.Formatter.formatShortFileSize(this, f.length()))
            + "  •  " + DATE.format(new Date(f.lastModified())));
        h.chev.setVisibility(folder ? View.VISIBLE : View.GONE);
        h.thumb.setVisibility(View.GONE);
        h.key = null;
        if (!pick && !folder && (type.equals("image") || type.equals("apk") || type.equals("video")) && !(rooted && !inStorage(f)))
            thumb(h, f, type);
    }

    void thumb(Holder h, File f, String type) {
        final String key = f.getPath() + "|" + f.lastModified();
        h.key = key;
        Bitmap hit = thumbs.get(key);
        if (hit != null) { h.thumb.setImageBitmap(hit); h.thumb.setVisibility(View.VISIBLE); return; }
        try {
            pool.execute(() -> {
                if (!key.equals(h.key)) return;
                Bitmap bm = makeThumb(f, type);
                if (bm == null) return;
                thumbs.put(key, bm);
                runOnUiThread(() -> {
                    if (key.equals(h.key)) { h.thumb.setImageBitmap(bm); h.thumb.setVisibility(View.VISIBLE); }
                });
            });
        } catch (RuntimeException ignored) { }
    }

    Bitmap makeThumb(File f, String type) {
        final int size = 160;
        try {
            if (type.equals("image")) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getPath(), o);
                if (o.outWidth <= 0 || o.outHeight <= 0) return null;
                int s = 1;
                while (Math.min(o.outWidth, o.outHeight) / (s * 2) >= size) s *= 2;
                o.inJustDecodeBounds = false;
                o.inSampleSize = s;
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                return b == null ? null : ThumbnailUtils.extractThumbnail(b, size, size);
            }
            if (type.equals("apk")) {
                PackageManager pm = getPackageManager();
                PackageInfo pi = pm.getPackageArchiveInfo(f.getPath(), 0);
                if (pi == null || pi.applicationInfo == null) return null;
                pi.applicationInfo.sourceDir = f.getPath();
                pi.applicationInfo.publicSourceDir = f.getPath();
                Drawable d = pi.applicationInfo.loadIcon(pm);
                Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(b);
                d.setBounds(0, 0, size, size);
                d.draw(cv);
                return b;
            }
            if (type.equals("video")) {
                MediaMetadataRetriever m = new MediaMetadataRetriever();
                try {
                    m.setDataSource(f.getPath());
                    Bitmap b = m.getFrameAtTime(1_000_000);
                    return b == null ? null : ThumbnailUtils.extractThumbnail(b, size, size);
                } finally { m.release(); }
            }
        } catch (Throwable e) { /* a file that cannot be previewed simply keeps its icon */ }
        return null;
    }

    void refresh() {
        sub.setText(selecting ? picked.size() + " selected" : rooted ? "ROOT MODE" : "Files  •  Media  •  APK tools");
        sub.setTextColor(selecting ? Ui.MAGENTA : rooted ? Ui.RED : Ui.DIM);
        updateMeter();
        dockState(3, selecting, Ui.MAGENTA);
        dockState(5, rooted, Ui.RED);
        for (int p = 0; p < 2; p++) {
            final int pane = p;
            final File here = dir[p];
            head[p].setText(here.getPath());
            boolean on = p == active;
            cols[p].setBackground(new Ui.Glow(this, on ? 0xF2101532 : 0xE60C1022, on ? 0xF20A0D1F : 0xE608091A,
                on ? Ui.alpha(Ui.CYAN, 210) : Ui.alpha(Ui.EDGE, 255), 18, 5, 1.5f));
            if (rooted && !inStorage(here)) {
                // `su` can be slow, so it never runs on the UI thread.
                new Thread(() -> {
                    List<File> l = new ArrayList<>();
                    String err = null;
                    try {
                        for (String n : su("ls -1A -p " + q(here.getPath())).split("\n")) {
                            if (n.isEmpty()) continue;
                            File f = new File(here, n.replace("/", ""));
                            if (n.endsWith("/")) rootDirs.add(f.getPath());
                            l.add(f);
                        }
                    } catch (Exception e) { err = e.getMessage(); }
                    final String error = err;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !here.equals(dir[pane])) return;
                        show(pane, l);
                        if (error != null) msg("Root", error);
                    });
                }).start();
            } else {
                File[] found = here.listFiles();
                if (found == null && !here.equals(shownDir[p]))
                    Toast.makeText(this, "Cannot read this folder (check the storage permission)", Toast.LENGTH_SHORT).show();
                show(p, found == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(found)));
            }
        }
    }

    void show(int p, List<File> l) {
        if (!showHidden) l.removeIf(h -> h.getName().startsWith("."));
        final Map<File, long[]> meta = new HashMap<>();
        for (File f : l) meta.put(f, new long[]{f.length(), f.lastModified()});
        l.sort((x, y) -> isDir(x) != isDir(y) ? (isDir(x) ? -1 : 1)
            : sort == 1 ? Long.compare(meta.get(y)[0], meta.get(x)[0]) : sort == 2 ? Long.compare(meta.get(y)[1], meta.get(x)[1])
            : x.getName().compareToIgnoreCase(y.getName()));
        items.set(p, l);
        Parcelable scroll = dir[p].equals(shownDir[p]) ? list[p].onSaveInstanceState() : null;
        shownDir[p] = dir[p];
        list[p].setAdapter(new ArrayAdapter<File>(this, 0, new ArrayList<>(l)) {
            public int getCount() { return super.getCount() + 1; }
            public int getViewTypeCount() { return 2; }
            public int getItemViewType(int n) { return n == 0 ? 0 : 1; }
            public View getView(int n, View old, ViewGroup parent) {
                if (n == 0) return old != null ? old : upRow();
                Holder h;
                if (old == null) { h = new Holder(); old = newRow(h); old.setTag(h); } else h = (Holder) old.getTag();
                bind(h, getItem(n - 1));
                return old;
            }
        });
        if (scroll != null) list[p].onRestoreInstanceState(scroll); else list[p].setSelection(0);
    }

    public void onBackPressed() {
        if (selecting) { selecting = false; picked.clear(); refresh(); return; }
        File up = dir[active].getParentFile();
        if (up == null || (!rooted && dir[active].equals(root))) super.onBackPressed();
        else { dir[active] = up; refresh(); }
    }

    // ------------------------------------------------------------ search and analysis

    void runScan(String title, Scan job, Runnable done) {
        final AtomicBoolean cancel = new AtomicBoolean();
        final AtomicInteger seen = new AtomicInteger();
        final AlertDialog d = Ui.alert(this).setTitle(title).setMessage("Scanning…").setCancelable(false)
            .setNegativeButton("Stop", (x, w) -> cancel.set(true)).create();
        d.show();
        final Handler ui = new Handler(Looper.getMainLooper());
        ui.postDelayed(new Runnable() {
            public void run() {
                if (!d.isShowing() || isFinishing() || isDestroyed()) return;
                d.setMessage(seen.get() + " items scanned…");
                ui.postDelayed(this, 300);
            }
        }, 300);
        new Thread(() -> {
            String err = null;
            try { job.run(cancel, seen); } catch (Exception e) { err = e.toString(); }
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { d.dismiss(); } catch (Exception ignored) { }
                if (error != null) msg("Error", error); else done.run();
            });
        }).start();
    }

    void find() {
        ask("Search in this folder", "", word -> {
            final File start = dir[active];
            final String needle = word.toLowerCase(Locale.ROOT);
            final List<File> hits = Collections.synchronizedList(new ArrayList<>());
            runScan("Searching for \"" + word + "\"", (cancel, seen) -> search(start, needle, hits, cancel, seen), () -> {
                if (hits.isEmpty()) msg("Search", "Nothing found for \"" + word + "\"");
                else results(hits.size() + " found", new ArrayList<>(hits), false);
            });
        });
    }

    void search(File d, String word, List<File> hits, AtomicBoolean cancel, AtomicInteger seen) {
        File[] kids = d.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (cancel.get() || hits.size() >= 300) return;
            seen.incrementAndGet();
            if (k.getName().toLowerCase(Locale.ROOT).contains(word)) hits.add(k);
            if (k.isDirectory() && !Files.isSymbolicLink(k.toPath())) search(k, word, hits, cancel, seen);
        }
    }

    void largest() {
        final File start = dir[active];
        final PriorityQueue<Big> heap = new PriorityQueue<>(64, (a, b) -> Long.compare(a.n, b.n));
        runScan("Largest files", (cancel, seen) -> biggest(start, heap, cancel, seen), () -> {
            List<Big> l = new ArrayList<>(heap);
            l.sort((a, b) -> Long.compare(b.n, a.n));
            if (l.isEmpty()) { msg("Largest files", "No files in this folder"); return; }
            List<File> files = new ArrayList<>();
            for (Big b : l) files.add(b.f);
            results("Largest files", files, true);
        });
    }

    void biggest(File d, PriorityQueue<Big> heap, AtomicBoolean cancel, AtomicInteger seen) {
        File[] kids = d.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (cancel.get()) return;
            if (Files.isSymbolicLink(k.toPath())) continue;
            if (k.isDirectory()) { biggest(k, heap, cancel, seen); continue; }
            seen.incrementAndGet();
            long n = k.length();
            if (heap.size() < 40) heap.add(new Big(k, n));
            else if (n > heap.peek().n) { heap.poll(); heap.add(new Big(k, n)); }
        }
    }

    void results(String title, List<File> files, boolean bySize) {
        List<Ui.Row> rows = new ArrayList<>();
        for (File f : files) {
            String type = f.isDirectory() ? "dir" : type(f);
            String sub = (bySize ? android.text.format.Formatter.formatShortFileSize(this, f.length()) + "  •  " : "") + f.getParent();
            rows.add(new Ui.Row(f.getName(), sub, Ui.typeIcon(type), Ui.typeColor(type), false));
        }
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setAdapter(Ui.rows(this, rows));
        final AlertDialog d = Ui.alert(this).setTitle(title).setView(lv).setNegativeButton("Close", null).create();
        lv.setOnItemClickListener((a, v, i, id) -> {
            File parent = files.get(i).getParentFile();
            if (parent != null) { dir[active] = parent; refresh(); }
            d.dismiss();
        });
        d.show();
    }

    // ------------------------------------------------------------ selection

    void shareMany(List<File> l) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : l) uris.add(uri(f));
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData cd = ClipData.newRawUri("", uris.get(0));
        for (int k = 1; k < uris.size(); k++) cd.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(cd);
        startActivity(Intent.createChooser(i, "Share " + l.size() + " files"));
    }

    void batch() {
        if (!selecting) { selecting = true; picked.clear(); Toast.makeText(this, "Tap to select. Long-press a folder to open it. Tap Select again when done", Toast.LENGTH_LONG).show(); refresh(); return; }
        if (picked.isEmpty()) { selecting = false; refresh(); return; }
        if (!inStorage(dir[active]) || !inStorage(dir[1 - active])) { msg("Select", "Multi-select works in internal storage only"); return; }
        File other = dir[1 - active], here = dir[active];
        menu(picked.size() + " selected", new String[]{"Copy to other pane", "Move to other pane", "Delete", "Compress to ZIP", "Share", "Cancel selection"}, new Job[]{
            () -> each(f -> copy(f, target(f, other))),
            () -> each(f -> { File to = moveTarget(f, other); if (!f.renameTo(to)) { copy(f, to); delete(f); } }),
            () -> Ui.alert(this).setTitle("Delete " + picked.size() + " items?")
                .setPositiveButton("Delete", (d, w) -> each(this::delete)).setNegativeButton("Cancel", null).show(),
            () -> { List<File> l = new ArrayList<>(picked); picked.clear(); selecting = false;
                background(() -> { try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(unique(new File(here, "selection.zip"))))) {
                    for (File f : l) zip(f, f.getName(), z); } }); },
            () -> { List<File> l = new ArrayList<>();
                for (File f : picked) if (f.isFile()) l.add(f);
                picked.clear(); selecting = false; refresh();
                if (l.isEmpty()) msg("Share", "Folders cannot be shared. Compress them to ZIP first."); else shareMany(l); },
            () -> { picked.clear(); selecting = false; refresh(); }
        });
    }

    void background(Job j) {
        final Dialog d = Ui.busy(this, "Working…");
        d.show();
        new Thread(() -> {
            String err = null;
            try { j.run(); } catch (Exception e) { err = e.toString(); }
            final String result = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { d.dismiss(); } catch (Exception ignored) { }
                refresh();
                if (result != null) msg("Error", result);
            });
        }).start();
    }

    void view(File f) { view(f, null); }

    /** `origin` is the real path when `f` is a temporary copy taken from a root-only folder. */
    void view(File f, String origin) {
        switch (type(f)) {
            case "music":
                startForegroundService(new Intent(this, MusicService.class).putExtra("path", f.getPath())); break;
            case "doc":
                startActivity(new Intent(this, DocActivity.class).putExtra("path", f.getPath())); break;
            case "video":
                startActivity(new Intent(this, PlayerActivity.class).putExtra("path", f.getPath())); break;
            case "image":
                startActivity(new Intent(this, ImageActivity.class).putExtra("path", f.getPath())); break;
            case "dex":
                startActivity(new Intent(this, DexActivity.class).putExtra("path", f.getPath())); break;
            case "apk": apkMenu(f); break;
            case "zip": showZip(f); break;
            default:
                if (f.length() <= 500_000 && looksText(f))
                    startActivity(new Intent(this, TextActivity.class).putExtra("path", f.getPath()).putExtra("root", origin));
                else openWith(f);
        }
    }

    void open(int n) {
        if (n == 0) { if (dir[active].getParentFile() != null && (rooted || !dir[active].equals(root))) onBackPressed(); return; }
        File f = items.get(active).get(n - 1);
        if (selecting) { if (!picked.remove(f)) picked.add(f); refresh(); return; }
        if (isDir(f)) { dir[active] = f; refresh(); }
        else if (rooted && !inStorage(f)) {
            File copy = new File(getCacheDir(), f.getName());
            background(() -> {
                su("rm -f " + q(copy.getPath()) + "; cp " + q(f.getPath()) + " " + q(copy.getPath()) + " && chmod 644 " + q(copy.getPath()));
                runOnUiThread(() -> view(copy, f.getPath()));
            });
        } else view(f);
    }

    static String q(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    static String su(String cmd) throws IOException {
        java.lang.Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            for (String line; (line = r.readLine()) != null; ) out.append(line).append('\n');
        }
        try { if (p.waitFor() != 0) throw new IOException("Root command failed: " + out); }
        catch (InterruptedException e) { throw new IOException(e); }
        return out.toString();
    }

    void toggleRoot() {
        if (rooted) {
            rooted = false; rootDirs.clear(); dir[0] = dir[1] = root; refresh(); msg("Root", "Root mode off");
        } else background(() -> {
            su("id");
            runOnUiThread(() -> { rooted = true; msg("Root", "Root mode on. Changing system files can stop your phone from booting."); refresh(); });
        });
    }

    void goTo() {
        EditText e = new EditText(this);
        e.setText(dir[active].getPath());
        Ui.alert(this).setTitle("Go to path").setView(e).setPositiveButton("Go", (d, w) -> {
            File f = new File(e.getText().toString().trim());
            if (!f.isAbsolute() || (!rooted && !f.isDirectory())) msg("Path", "Folder not available");
            else { dir[active] = f; refresh(); }
        }).show();
    }

    void places() {
        SharedPreferences prefs = getPreferences(0);
        List<String> paths = new ArrayList<>();
        paths.add(root.getPath());
        for (String s : new String[]{"Download", "Music", "Movies", "DCIM", "Pictures", "Documents", "DevilManager"}) {
            File f = new File(root, s);
            if (f.isDirectory()) paths.add(f.getPath());
        }
        final int fixed = paths.size();
        List<String> marks = new ArrayList<>(prefs.getStringSet("marks", new HashSet<>()));
        Collections.sort(marks);
        paths.addAll(marks);
        AlertDialog dlg = Ui.alert(this).setTitle("Places (long-press a bookmark to remove it)")
            .setItems(paths.toArray(new String[0]), (d, i) -> { dir[active] = new File(paths.get(i)); refresh(); })
            .setPositiveButton("Bookmark this folder", (d, w) -> {
                Set<String> m = new HashSet<>(prefs.getStringSet("marks", new HashSet<>()));
                m.add(dir[active].getPath());
                prefs.edit().putStringSet("marks", m).apply();
                Toast.makeText(this, "Bookmarked", Toast.LENGTH_SHORT).show();
            }).create();
        dlg.show();
        dlg.getListView().setOnItemLongClickListener((a, v, i, id) -> {
            if (i < fixed) return false;
            Set<String> m = new HashSet<>(prefs.getStringSet("marks", new HashSet<>()));
            m.remove(paths.get(i));
            prefs.edit().putStringSet("marks", m).apply();
            dlg.dismiss();
            places();
            return true;
        });
    }

    Uri uri(File f) {
        return Files_.uri(f);
    }

    void openWith(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), Files_.mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", uri(f)));
        try { startActivity(Intent.createChooser(i, "Open with")); } catch (Exception e) { msg("Open with", "No app can open this file"); }
    }

    void share(File f) {
        Intent i = new Intent(Intent.ACTION_SEND).setType(Files_.mime(f)).putExtra(Intent.EXTRA_STREAM, uri(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", uri(f)));
        startActivity(Intent.createChooser(i, "Share"));
    }

    boolean looksText(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[2048];
            int n = in.read(b);
            for (int i = 0; i < n; i++) if (b[i] == 0) return false;
            return true;
        } catch (IOException e) { return false; }
    }

    void each(Each e) {
        List<File> l = new ArrayList<>(picked);
        picked.clear(); selecting = false;
        background(() -> { for (File f : l) e.run(f); });
    }

    void apps(boolean system) {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> l = new ArrayList<>();
        for (ApplicationInfo a : pm.getInstalledApplications(0))
            if (system == ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0)) l.add(a);
        l.sort((x, y) -> pm.getApplicationLabel(x).toString().compareToIgnoreCase(pm.getApplicationLabel(y).toString()));
        String[] n = new String[l.size()];
        for (int i = 0; i < n.length; i++) n[i] = pm.getApplicationLabel(l.get(i)) + "\n" + l.get(i).packageName;
        Ui.alert(this).setTitle(system ? "System apps" : "Installed apps")
            .setItems(n, (d, i) -> appActions(l.get(i)))
            .setNeutralButton(system ? "User apps" : "System apps", (d, w) -> apps(!system)).show();
    }

    void appActions(ApplicationInfo a) {
        PackageManager pm = getPackageManager();
        menu(pm.getApplicationLabel(a) + "\n" + a.packageName, new String[]{"Extract APK(s)", "Open app", "App info (settings)", "Uninstall", "Copy package name"}, new Job[]{
            () -> extractApp(a),
            () -> {
                Intent i = pm.getLaunchIntentForPackage(a.packageName);
                if (i == null) msg("Open app", "This app has no launcher screen"); else startActivity(i);
            },
            () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName))),
            () -> startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.packageName))),
            () -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("package", a.packageName));
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
            }
        });
    }

    void extractApp(ApplicationInfo a) {
        final int pane = active;
        File base = new File(root, "DevilManager/APKs");
        background(() -> {
            File out = new File(base, a.packageName);
            for (int n = 2; out.exists(); n++) out = new File(base, a.packageName + "_" + n);
            final File dest = out;
            if (!dest.mkdirs()) throw new IOException("Cannot create " + dest + " (is the storage permission granted?)");
            List<String> src = new ArrayList<>();
            src.add(a.sourceDir);
            if (a.splitSourceDirs != null) src.addAll(Arrays.asList(a.splitSourceDirs));
            for (String s : src) Files.copy(new File(s).toPath(), new File(dest, new File(s).getName()).toPath());
            runOnUiThread(() -> { dir[pane] = dest; Toast.makeText(this, "Saved to " + dest.getPath(), Toast.LENGTH_LONG).show(); });
        });
    }

    void rootActions(File f) {
        String from = q(f.getPath()), to = q(new File(dir[1 - active], f.getName()).getPath());
        boolean protectedPath = f.getPath().split("/").length < 3;
        String exists = "if [ -e " + to + " ]; then echo 'A file with this name already exists in the other pane'; exit 1; fi; ";
        menu(f.getName() + " (root)", new String[]{"Copy to other pane", "Move to other pane", "Delete"}, new Job[]{
            () -> background(() -> su(exists + "cp -a " + from + " " + to)),
            () -> { if (protectedPath) msg("Blocked", "Top-level system folders are protected.");
                    else background(() -> su(exists + "mv " + from + " " + to)); },
            () -> { if (protectedPath) msg("Blocked", "Top-level system folders are protected.");
                    else Ui.alert(this).setTitle("Delete " + f.getPath() + "?")
                        .setPositiveButton("Delete", (d, w) -> background(() -> su("rm -rf " + from)))
                        .setNegativeButton("Cancel", null).show(); }
        });
    }

    void menu(String title, String[] names, Job[] jobs) {
        Ui.alert(this).setTitle(title).setItems(names, (d, i) -> {
            try { jobs[i].run(); } catch (Exception e) { msg("Error", e.toString()); }
        }).show();
    }

    void msg(String t, String m) {
        Ui.alert(this).setTitle(t).setMessage(m).setPositiveButton("OK", null).show();
    }

    void ask(String title, String value, java.util.function.Consumer<String> done) {
        EditText e = new EditText(this);
        e.setText(value);
        Ui.alert(this).setTitle(title).setView(e)
            .setPositiveButton("OK", (d, w) -> {
                String s = e.getText().toString().trim();
                if (s.isEmpty() || s.contains("/") || s.equals("..") || s.equals(".")) msg("Error", "Invalid name");
                else done.accept(s);
            }).setNegativeButton("Cancel", null).show();
    }

    File unique(File f) {
        if (!f.exists()) return f;
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        boolean ext = dot > 0 && n.length() - dot <= 6;
        String base = ext ? n.substring(0, dot) : n, tail = ext ? n.substring(dot) : "";
        File c = f;
        for (int i = 1; c.exists(); i++) c = new File(f.getParentFile(), base + " (" + i + ")" + tail);
        return c;
    }

    File moveTarget(File f, File folder) throws IOException {
        if (folder.equals(f.getParentFile())) throw new IOException("The file is already in the other pane's folder");
        return target(f, folder);
    }

    File fresh(File f) throws IOException {
        if (f.exists()) throw new IOException("Already exists: " + f.getName());
        return f;
    }

    void newItem() {
        File here = dir[active];
        menu("New", new String[]{"Folder", "Text file"}, new Job[]{
            () -> ask("Folder name", "", s -> background(() -> {
                if (!fresh(new File(here, s)).mkdir()) throw new IOException("Could not create");
            })),
            () -> ask("File name", "new.txt", s -> background(() -> fresh(new File(here, s)).createNewFile()))
        });
    }

    void actions(File f) {
        File other = dir[1 - active];
        if (rooted && (!inStorage(f) || !inStorage(other))) { rootActions(f); return; }
        menu(f.getName(), new String[]{"Copy to other pane", "Move to other pane", "Rename", "Delete", "Compress to ZIP", "Properties / SHA-256", "Open with…", "Share", "Copy path"}, new Job[]{
            () -> background(() -> copy(f, target(f, other))),
            () -> background(() -> {
                File to = moveTarget(f, other);
                if (!f.renameTo(to)) { copy(f, to); delete(f); }
            }),
            () -> ask("Rename", f.getName(), s -> background(() -> {
                if (!f.renameTo(fresh(new File(f.getParentFile(), s)))) throw new IOException("Rename failed");
            })),
            () -> Ui.alert(this).setTitle("Delete " + f.getName() + "?")
                    .setPositiveButton("Delete", (d, w) -> background(() -> delete(f)))
                    .setNegativeButton("Cancel", null).show(),
            () -> background(() -> {
                File out = unique(new File(f.getParentFile(), f.getName() + ".zip"));
                try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) { zip(f, f.getName(), z); }
            }),
            () -> properties(f),
            () -> openWith(f),
            () -> share(f),
            () -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("path", f.getPath()));
                Toast.makeText(this, "Path copied", Toast.LENGTH_SHORT).show();
            }
        });
    }

    File target(File from, File folder) throws IOException {
        if (from.isDirectory() && (folder.getCanonicalPath() + "/").startsWith(from.getCanonicalPath() + "/"))
            throw new IOException("Cannot put a folder inside itself");
        return unique(new File(folder, from.getName()));
    }

    void copy(File a, File b) throws IOException {
        if (Files.isSymbolicLink(a.toPath())) throw new IOException("Links are not supported: " + a);
        if (a.isDirectory()) {
            File[] kids = a.listFiles();
            if (kids == null || !b.mkdir()) throw new IOException("Cannot copy " + a);
            for (File k : kids) copy(k, new File(b, k.getName()));
        } else Files.copy(a.toPath(), b.toPath());
    }

    void delete(File f) throws IOException {
        File[] kids = Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        Files.delete(f.toPath());
    }

    void zip(File f, String name, ZipOutputStream z) throws IOException {
        if (Files.isSymbolicLink(f.toPath())) return;
        if (f.isDirectory()) {
            z.putNextEntry(new ZipEntry(name + "/"));
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) zip(k, name + "/" + k.getName(), z);
        } else {
            z.putNextEntry(new ZipEntry(name));
            Files.copy(f.toPath(), z);
        }
    }

    void showZip(File f) {
        try (ZipFile z = new ZipFile(f)) {
            StringBuilder s = new StringBuilder();
            Enumeration<? extends ZipEntry> en = z.entries();
            for (int i = 0; en.hasMoreElements() && i < 500; i++) s.append(en.nextElement().getName()).append('\n');
            if (z.size() > 500) s.append("… and ").append(z.size() - 500).append(" more entries");
            Ui.alert(this).setTitle(f.getName()).setMessage(s)
                .setPositiveButton("Extract to other pane", (d, w) -> {
                    File other = dir[1 - active];
                    background(() -> unzip(f, fresh(new File(other, f.getName() + "_files"))));
                }).setNegativeButton("Close", null).show();
        } catch (IOException e) { msg("Error", e.toString()); }
    }

    void unzip(File f, File out) throws IOException {
        String base = out.getCanonicalPath() + "/";
        out.mkdirs();
        try (ZipFile z = new ZipFile(f)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                File t = new File(out, e.getName());
                if (!t.getCanonicalPath().startsWith(base)) throw new IOException("Unsafe path in archive");
                if (e.isDirectory()) { t.mkdirs(); continue; }
                t.getParentFile().mkdirs();
                try (InputStream in = z.getInputStream(e)) { Files.copy(in, t.toPath()); }
            }
        }
    }

    void apkMenu(File f) {
        menu(f.getName(), new String[]{"APK info", "View contents", "Install", "Edit APK / Sign"}, new Job[]{
            () -> {
                PackageInfo i = getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_PERMISSIONS);
                if (i == null) throw new IOException("Not a readable APK");
                msg("APK info", "Package: " + i.packageName + "\nVersion: " + i.versionName
                    + "\nMin SDK: " + i.applicationInfo.minSdkVersion + "\nTarget SDK: " + i.applicationInfo.targetSdkVersion
                    + "\n\nPermissions:\n" + (i.requestedPermissions == null ? "none" : String.join("\n", i.requestedPermissions)));
            },
            () -> showZip(f),
            () -> {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    Toast.makeText(this, "Allow Devil Manager to install apps, then try again", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                    return;
                }
                startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri(f), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            },
            () -> startActivity(new Intent(this, ApkActivity.class).putExtra("path", f.getPath()))
        });
    }

    void properties(File f) {
        background(() -> {
            String s = f.getPath() + "\nModified: " + new Date(f.lastModified());
            if (f.isFile()) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                try (InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
                }
                s += "\nSize: " + android.text.format.Formatter.formatFileSize(this, f.length()) + " (" + f.length() + " bytes)"
                    + "\nSHA-256: " + String.format("%064x", new java.math.BigInteger(1, md.digest()));
            } else {
                long[] t = new long[2];
                tally(f, t);
                s += "\nContains: " + t[1] + " files\nTotal size: " + android.text.format.Formatter.formatFileSize(this, t[0]);
            }
            final String text = s;
            runOnUiThread(() -> msg("Properties", text));
        });
    }

    void tally(File f, long[] t) {
        if (Files.isSymbolicLink(f.toPath())) return;
        File[] kids = f.listFiles();
        if (kids == null) { t[0] += f.length(); t[1]++; return; }
        for (File k : kids) tally(k, t);
    }

}
