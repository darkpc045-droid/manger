package com.example.filetool;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.List;

/** Neon design system shared by every screen: palette, glow drawables, small widgets and list rows. */
final class Ui {
    static final int BG = 0xFF05060F, BG2 = 0xFF0A0C1A, SURF = 0xFF0E1224, CARD = 0xFF151A32,
        CYAN = 0xFF00E5FF, MAGENTA = 0xFFFF2BD6, VIOLET = 0xFF8B5CFF, LIME = 0xFF39FF88,
        AMBER = 0xFFFFB02E, RED = 0xFFFF3B5C, BLUE = 0xFF3D8BFF, ORANGE = 0xFFFF8A3D, STEEL = 0xFF9AA7D0,
        TXT = 0xFFEAF6FF, DIM = 0xFF7F8BB0, EDGE = 0xFF262C4D;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** Same colour with a new alpha (0..255). */
    static int alpha(int color, int a) { return (a << 24) | (color & 0x00FFFFFF); }

    static GradientDrawable round(Context c, int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(c, r));
        return g;
    }

    static GradientDrawable outline(Context c, int fill, int stroke, float r) {
        GradientDrawable g = round(c, fill, r);
        g.setStroke(dp(c, 1.5f), stroke);
        return g;
    }

    static GradientDrawable grad(Context c, int a, int b, float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{a, b});
        g.setCornerRadius(dp(c, r));
        return g;
    }

    static void bars(Activity a, int color) {
        a.getWindow().setStatusBarColor(color);
        a.getWindow().setNavigationBarColor(color);
    }

    // ---------------------------------------------------------------- drawables

    /** Glass card with a neon edge and a soft halo. The halo is drawn inside the bounds, so pad content by inset(). */
    static final class Glow extends Drawable {
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG), lineP = new Paint(Paint.ANTI_ALIAS_FLAG),
            haloP = new Paint(Paint.ANTI_ALIAS_FLAG), hiP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float radius, halo, stroke;
        private final int top, bottom, line, steps;

        Glow(Context c, int top, int bottom, int line, float radiusDp, float haloDp, float strokeDp) {
            this.top = top; this.bottom = bottom; this.line = line;
            radius = dp(c, radiusDp);
            halo = dp(c, haloDp);
            stroke = Math.max(1f, strokeDp * c.getResources().getDisplayMetrics().density);
            steps = halo > 0 ? Math.max(3, Math.min(10, Math.round(halo / 2f))) : 0;
            fillP.setStyle(Paint.Style.FILL);
            lineP.setStyle(Paint.Style.STROKE); lineP.setStrokeWidth(stroke); lineP.setColor(line);
            haloP.setStyle(Paint.Style.STROKE);
            hiP.setStyle(Paint.Style.STROKE); hiP.setStrokeWidth(Math.max(1f, stroke / 2f)); hiP.setColor(0x2EFFFFFF);
        }

        /** Pixels the halo and stroke take up on every side. */
        int inset() { return Math.round(halo + stroke); }

        @Override protected void onBoundsChange(Rect b) {
            box.set(b);
            box.inset(halo + stroke / 2f, halo + stroke / 2f);
            fillP.setShader(new LinearGradient(0, box.top, 0, Math.max(box.top + 1, box.bottom), top, bottom, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas cv) {
            if (box.width() <= 0 || box.height() <= 0) return;
            float r = Math.min(radius, Math.min(box.width(), box.height()) / 2f);
            for (int i = steps; i >= 1; i--) {
                haloP.setColor(alpha(line, 20));
                haloP.setStrokeWidth(stroke + 2f * halo * i / steps);
                cv.drawRoundRect(box, r, r, haloP);
            }
            cv.drawRoundRect(box, r, r, fillP);
            if ((line >>> 24) > 0) cv.drawRoundRect(box, r, r, lineP);
            if (box.height() > r * 2.2f && r > 0) {
                float y = box.top + stroke + 1f;
                cv.drawLine(box.left + r * 0.8f, y, box.right - r * 0.8f, y, hiP);
            }
        }

        @Override public void setAlpha(int a) { fillP.setAlpha(a); lineP.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { fillP.setColorFilter(f); lineP.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Deep space background with a faint grid and two neon glows in opposite corners. */
    static final class Backdrop extends Drawable {
        private final Paint base = new Paint(), blobA = new Paint(), blobB = new Paint(), gridP = new Paint();
        private final float cell;
        private float[] lines = new float[0];

        Backdrop(Context c) {
            cell = dp(c, 36);
            gridP.setColor(0x0E00E5FF);
            gridP.setStrokeWidth(Math.max(1f, 0.5f * c.getResources().getDisplayMetrics().density));
        }

        @Override protected void onBoundsChange(Rect b) {
            float w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            base.setShader(new LinearGradient(0, 0, 0, h, BG, 0xFF070817, Shader.TileMode.CLAMP));
            blobA.setShader(new RadialGradient(w * 0.08f, h * 0.02f, Math.max(w, h) * 0.75f, 0x3AFF2BD6, 0x00FF2BD6, Shader.TileMode.CLAMP));
            blobB.setShader(new RadialGradient(w * 0.96f, h * 0.98f, Math.max(w, h) * 0.7f, 0x2E00E5FF, 0x0000E5FF, Shader.TileMode.CLAMP));
            int cols = (int) (w / cell) + 1, rows = (int) (h / cell) + 1;
            lines = new float[(cols + rows) * 4];
            int k = 0;
            for (int i = 0; i < cols; i++) { float x = b.left + i * cell; lines[k++] = x; lines[k++] = b.top; lines[k++] = x; lines[k++] = b.bottom; }
            for (int j = 0; j < rows; j++) { float y = b.top + j * cell; lines[k++] = b.left; lines[k++] = y; lines[k++] = b.right; lines[k++] = y; }
        }

        @Override public void draw(Canvas cv) {
            if (base.getShader() == null) return;
            Rect b = getBounds();
            cv.drawRect(b, base);
            cv.drawLines(lines, gridP);
            cv.drawRect(b, blobA);
            cv.drawRect(b, blobB);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    static Glow glow(Context c, int fill, int line, float radius, float halo) {
        return new Glow(c, fill, fill, line, radius, halo, 1.5f);
    }

    /** A touch ripple tinted with the given colour and clipped to a rounded rectangle. */
    static Drawable ripple(Context c, Drawable content, int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(color, 70)), content, round(c, 0xFFFFFFFF, radius));
    }

    // ---------------------------------------------------------------- widgets

    /** Full-screen vertical page with the neon backdrop. */
    static LinearLayout page(Activity a) {
        bars(a, BG);
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(new Backdrop(a));
        l.setFitsSystemWindows(true);
        return l;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        return t;
    }

    static void glowText(TextView t, int color, float radiusDp) {
        t.setShadowLayer(dp(t.getContext(), radiusDp), 0, 0, color);
    }

    static ImageView icon(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    /** Round glass button holding one icon. Add it with explicit LayoutParams of the same size. */
    static final class IconButton extends FrameLayout {
        final ImageView icon;
        IconButton(Context c, int res, int color, float sizeDp) {
            super(c);
            setBackground(ripple(c, glow(c, alpha(color, 24), alpha(color, 150), sizeDp / 2f, 0), color, sizeDp / 2f));
            icon = icon(c, res, color);
            int s = dp(c, sizeDp * 0.5f);
            addView(icon, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        }
        void tint(int color, int res) {
            if (res != 0) icon.setImageResource(res);
            icon.setColorFilter(color);
        }
    }

    /** Neon pill with a text label. */
    static TextView button(Context c, String label, int color) {
        TextView t = text(c, label, 12, color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setAllCaps(true);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        t.setBackground(ripple(c, glow(c, alpha(color, 26), alpha(color, 170), 14, 0), color, 14));
        glowText(t, color, 4);
        return t;
    }

    static AlertDialog.Builder alert(Context c) { return new AlertDialog.Builder(c, R.style.NeonDialog); }

    /** Small non-cancelable "working" dialog with a neon spinner. Caller shows and dismisses it. */
    static Dialog busy(Activity a, String msg) {
        Dialog d = new Dialog(a, R.style.NeonDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(a, 26), dp(a, 22), dp(a, 30), dp(a, 22));
        ProgressBar pb = new ProgressBar(a);
        pb.setIndeterminateTintList(ColorStateList.valueOf(CYAN));
        l.addView(pb, new LinearLayout.LayoutParams(dp(a, 34), dp(a, 34)));
        TextView t = text(a, msg, 14, TXT);
        t.setPadding(dp(a, 16), 0, 0, 0);
        l.addView(t);
        d.setContentView(l);
        d.setCancelable(false);
        return d;
    }

    /** Page header: round back button and a glowing title. */
    static LinearLayout topBar(Activity a, String title, int color) {
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(a, 10), dp(a, 8), dp(a, 14), dp(a, 6));
        IconButton back = new IconButton(a, R.drawable.ic_back, CYAN, 40);
        back.setOnClickListener(v -> a.finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(a, 40), dp(a, 40)));
        TextView t = text(a, title, 15, TXT);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        t.setPadding(dp(a, 12), 0, 0, 0);
        glowText(t, color, 6);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return top;
    }

    /** One toolbar action: icon above a small label. */
    static LinearLayout action(Context c, String label, int res, int color) {
        LinearLayout cell = new LinearLayout(c);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(0, dp(c, 8), 0, dp(c, 7));
        cell.setBackground(ripple(c, null, color, 16));
        cell.addView(icon(c, res, color), new LinearLayout.LayoutParams(dp(c, 22), dp(c, 22)));
        TextView t = text(c, label, 10, color);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.05f);
        t.setPadding(0, dp(c, 3), 0, 0);
        cell.addView(t);
        return cell;
    }

    static int typeColor(String type) {
        switch (type) {
            case "music": return MAGENTA;
            case "video": return 0xFFFF5470;
            case "image": return CYAN;
            case "apk": return LIME;
            case "zip": return ORANGE;
            case "doc": return BLUE;
            case "dex": return 0xFFB26BFF;
            case "dir": return AMBER;
            default: return STEEL;
        }
    }

    static int typeIcon(String type) {
        switch (type) {
            case "music": return R.drawable.ic_music;
            case "video": return R.drawable.ic_video;
            case "image": return R.drawable.ic_image;
            case "apk": return R.drawable.ic_apk;
            case "zip": return R.drawable.ic_zip;
            case "doc": return R.drawable.ic_doc;
            case "dex": return R.drawable.ic_dex;
            case "dir": return R.drawable.ic_folder;
            default: return R.drawable.ic_file;
        }
    }

    // ---------------------------------------------------------------- simple list rows

    static final class Row {
        final String title, sub;
        final int icon, color;
        final boolean mark;
        Row(String title, String sub, int icon, int color, boolean mark) {
            this.title = title; this.sub = sub; this.icon = icon; this.color = color; this.mark = mark;
        }
    }

    /** Adapter for simple lists (APK entries, DEX classes, search hits): icon tile, title and a dim subtitle. */
    static BaseAdapter rows(Context c, List<Row> data) {
        return new BaseAdapter() {
            public int getCount() { return data.size(); }
            public Object getItem(int i) { return data.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) {
                LinearLayout r; ImageView ic; TextView t, s;
                if (old instanceof LinearLayout) {
                    r = (LinearLayout) old;
                    ic = (ImageView) ((FrameLayout) r.getChildAt(0)).getChildAt(0);
                    LinearLayout col = (LinearLayout) r.getChildAt(1);
                    t = (TextView) col.getChildAt(0); s = (TextView) col.getChildAt(1);
                } else {
                    r = new LinearLayout(c);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
                    FrameLayout tile = new FrameLayout(c);
                    ic = new ImageView(c);
                    tile.addView(ic, new FrameLayout.LayoutParams(dp(c, 20), dp(c, 20), Gravity.CENTER));
                    r.addView(tile, new LinearLayout.LayoutParams(dp(c, 38), dp(c, 38)));
                    LinearLayout col = new LinearLayout(c);
                    col.setOrientation(LinearLayout.VERTICAL);
                    col.setPadding(dp(c, 12), 0, 0, 0);
                    t = text(c, "", 14, TXT); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    s = text(c, "", 11, DIM); s.setSingleLine(); s.setEllipsize(TextUtils.TruncateAt.START);
                    col.addView(t); col.addView(s);
                    r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                }
                Row x = data.get(i);
                ((View) ic.getParent()).setBackground(glow(c, alpha(x.color, 28), alpha(x.color, 120), 11, 0));
                ic.setImageResource(x.icon);
                ic.setColorFilter(x.color);
                t.setText(x.title);
                t.setTextColor(x.mark ? AMBER : TXT);
                s.setText(x.sub);
                s.setVisibility(x.sub == null || x.sub.isEmpty() ? View.GONE : View.VISIBLE);
                return r;
            }
        };
    }
}
