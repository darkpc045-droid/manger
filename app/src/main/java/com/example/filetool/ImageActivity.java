package com.example.filetool;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen image viewer: pinch to zoom, double-tap, swipe or arrows for the next picture, EXIF rotation, up to 4096 px. */
public class ImageActivity extends Activity {
    final List<File> queue = new ArrayList<>();
    int at, token;
    ZoomView zoom;
    TextView title, info;
    final ExecutorService pool = Executors.newSingleThreadExecutor();

    int dp(float v) { return Ui.dp(this, v); }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra("path");
        if (path == null) { finish(); return; }
        File first = new File(path);
        File parent = first.getParentFile();
        File[] all = parent == null ? null : parent.listFiles();
        if (all != null) for (File f : all) if (MainActivity.type(f).equals("image")) queue.add(f);
        Collections.sort(queue);
        if (queue.isEmpty()) queue.add(first);
        at = Math.max(0, queue.indexOf(first));
        Ui.bars(this, Ui.BG);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new Ui.Backdrop(this));
        root.setFitsSystemWindows(true);
        zoom = new ZoomView(this);
        zoom.swipe = d -> step(d);
        root.addView(zoom, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(8), dp(10), dp(26));
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xE005060F, 0x0005060F}));
        Ui.IconButton back = new Ui.IconButton(this, R.drawable.ic_back, Ui.CYAN, 40);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        title = Ui.text(this, "", 14, Ui.TXT);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setPadding(dp(12), 0, dp(8), 0);
        Ui.glowText(title, Ui.CYAN, 6);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.IconButton share = new Ui.IconButton(this, R.drawable.ic_share, Ui.MAGENTA, 40);
        share.setOnClickListener(v -> share());
        top.addView(share, new LinearLayout.LayoutParams(dp(40), dp(40)));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        if (queue.size() > 1) {
            Ui.IconButton prev = new Ui.IconButton(this, R.drawable.ic_chevron, Ui.CYAN, 44);
            prev.icon.setRotation(180f);
            prev.setOnClickListener(v -> step(-1));
            Ui.IconButton next = new Ui.IconButton(this, R.drawable.ic_chevron, Ui.CYAN, 44);
            next.setOnClickListener(v -> step(1));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER_VERTICAL | Gravity.START);
            lp.leftMargin = dp(8);
            FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER_VERTICAL | Gravity.END);
            rp.rightMargin = dp(8);
            prev.setAlpha(0.8f); next.setAlpha(0.8f);
            root.addView(prev, lp);
            root.addView(next, rp);
        }

        info = Ui.text(this, "", 11, Ui.TXT);
        info.setPadding(dp(18), dp(10), dp(18), dp(10));
        info.setBackground(Ui.glow(this, 0xCC0B0E1F, Ui.alpha(Ui.CYAN, 120), 18, 0));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ip.bottomMargin = dp(16);
        root.addView(info, ip);
        setContentView(root);
        load();
    }

    void step(int d) {
        if (queue.size() < 2) return;
        at = (at + d + queue.size()) % queue.size();
        load();
    }

    void share() {
        File f = queue.get(at);
        Intent i = new Intent(Intent.ACTION_SEND).setType(Files_.mime(f)).putExtra(Intent.EXTRA_STREAM, Files_.uri(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(android.content.ClipData.newRawUri("", Files_.uri(f)));
        startActivity(Intent.createChooser(i, "Share"));
    }

    void load() {
        final File f = queue.get(at);
        final int t = ++token;
        title.setText(f.getName());
        info.setText((at + 1) + " / " + queue.size());
        try {
            pool.execute(() -> {
                final int[] dims = new int[2];
                final Bitmap bm = decode(f, dims);
                runOnUiThread(() -> {
                    if (t != token || isFinishing() || isDestroyed()) return;
                    if (bm == null) { Toast.makeText(this, "Cannot show " + f.getName(), Toast.LENGTH_SHORT).show(); return; }
                    zoom.setBitmapFit(bm);
                    info.setText((at + 1) + " / " + queue.size() + "   •   " + dims[0] + " × " + dims[1] + "   •   "
                        + android.text.format.Formatter.formatShortFileSize(this, f.length()));
                });
            });
        } catch (RuntimeException ignored) { }
    }

    /** Decodes at most 4096 px on the long side (the usual GPU texture limit) and applies the EXIF orientation. */
    Bitmap decode(File f, int[] dims) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            dims[0] = o.outWidth; dims[1] = o.outHeight;
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / s > 4096) s *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = s;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b == null) return null;
            int or = ExifInterface.ORIENTATION_NORMAL;
            try { or = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL); }
            catch (java.io.IOException ignored) { }
            Matrix m = new Matrix();
            switch (or) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(-90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
                default: return b;
            }
            if (or == ExifInterface.ORIENTATION_TRANSPOSE || or == ExifInterface.ORIENTATION_ROTATE_90
                || or == ExifInterface.ORIENTATION_TRANSVERSE || or == ExifInterface.ORIENTATION_ROTATE_270) {
                int t = dims[0]; dims[0] = dims[1]; dims[1] = t;
            }
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            return r;
        } catch (Throwable e) { return null; }
    }

    protected void onDestroy() { pool.shutdownNow(); super.onDestroy(); }

    /** ImageView with pinch zoom, pan, double-tap zoom and horizontal swipe when fully zoomed out. */
    static final class ZoomView extends ImageView {
        interface Swipe { void go(int dir); }
        Swipe swipe;
        final Matrix m = new Matrix();
        final float[] v = new float[9];
        final RectF r = new RectF();
        float minScale = 1f;
        Bitmap bmp;
        final ScaleGestureDetector sg;
        final GestureDetector gd;

        ZoomView(Context c) {
            super(c);
            setScaleType(ScaleType.MATRIX);
            sg = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                    return true;
                }
            });
            gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    m.postTranslate(-dx, -dy);
                    fix();
                    return true;
                }
                @Override public boolean onDoubleTap(MotionEvent e) {
                    if (scale() > minScale * 1.05f) fit(); else zoomBy(3f, e.getX(), e.getY());
                    return true;
                }
                @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (swipe != null && scale() <= minScale * 1.05f && Math.abs(vx) > 1200 && Math.abs(vx) > Math.abs(vy)) {
                        swipe.go(vx < 0 ? 1 : -1);
                        return true;
                    }
                    return false;
                }
            });
        }

        void setBitmapFit(Bitmap b) {
            bmp = b;
            setImageBitmap(b);
            fit();
        }

        float scale() { m.getValues(v); return v[Matrix.MSCALE_X]; }

        void fit() {
            if (bmp == null || getWidth() == 0 || getHeight() == 0) return;
            float s = Math.min(getWidth() / (float) bmp.getWidth(), getHeight() / (float) bmp.getHeight());
            minScale = s;
            m.reset();
            m.postScale(s, s);
            m.postTranslate((getWidth() - bmp.getWidth() * s) / 2f, (getHeight() - bmp.getHeight() * s) / 2f);
            setImageMatrix(m);
        }

        void zoomBy(float f, float fx, float fy) {
            float cur = scale();
            if (cur <= 0f) return;
            float next = Math.min(minScale * 8f, Math.max(minScale, cur * f));
            float k = next / cur;
            m.postScale(k, k, fx, fy);
            fix();
        }

        /** Keeps the picture centred when smaller than the view and its edges from drifting inside when larger. */
        void fix() {
            if (bmp == null) return;
            r.set(0, 0, bmp.getWidth(), bmp.getHeight());
            m.mapRect(r);
            float w = getWidth(), h = getHeight(), dx = 0, dy = 0;
            if (r.width() <= w) dx = (w - r.width()) / 2f - r.left; else if (r.left > 0) dx = -r.left; else if (r.right < w) dx = w - r.right;
            if (r.height() <= h) dy = (h - r.height()) / 2f - r.top; else if (r.top > 0) dy = -r.top; else if (r.bottom < h) dy = h - r.bottom;
            m.postTranslate(dx, dy);
            setImageMatrix(m);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            fit();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            sg.onTouchEvent(e);
            if (!sg.isInProgress()) gd.onTouchEvent(e);
            return true;
        }
    }
}
