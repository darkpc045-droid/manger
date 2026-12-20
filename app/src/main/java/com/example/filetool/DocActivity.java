package com.example.filetool;
import android.app.Activity;
import android.os.Bundle;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

public class DocActivity extends Activity {
    TextView label(String s, int c) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(c); t.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        return t;
    }

    ZipFile zip;
    LinearLayout tabs;
    ScrollView sheetScroll;

    public void onCreate(Bundle b) {
        super.onCreate(b);
        String fp = getIntent().getStringExtra("path");
        if (fp == null) { finish(); return; }
        File f = new File(fp);
        String n = f.getName().toLowerCase(Locale.ROOT);
        LinearLayout page = Ui.page(this);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 6));
        Ui.IconButton back = new Ui.IconButton(this, R.drawable.ic_back, Ui.CYAN, 40);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        TextView bar = Ui.text(this, f.getName() + "  (read-only)", 14, Ui.TXT);
        bar.setSingleLine();
        bar.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        Ui.glowText(bar, Ui.BLUE, 6);
        top.addView(bar, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.IconButton save = new Ui.IconButton(this, R.drawable.ic_save, Ui.LIME, 40);
        top.addView(save, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        page.addView(top);
        tabs = new LinearLayout(this);
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.addView(tabs);
        tabScroll.setVisibility(View.GONE);
        page.addView(tabScroll);
        sheetScroll = new ScrollView(this);
        Ui.Glow g = new Ui.Glow(this, 0xF2101532, 0xF20A0D1F, Ui.alpha(Ui.BLUE, 150), 16, 4, 1.5f);
        FrameLayout card = new FrameLayout(this);
        card.setBackground(g);
        int in = g.inset();
        card.setPadding(in, in, in, in);
        card.addView(sheetScroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1);
        cp.setMargins(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 8));
        page.addView(card, cp);
        setContentView(page);
        save.setVisibility(View.GONE);
        try {
            zip = new ZipFile(f);
            if (n.endsWith(".xlsx")) {
                List<String[]> sheets = sheetList(zip);
                showSheet(sheets.get(0)[1]);
                if (sheets.size() > 1) {
                    tabScroll.setVisibility(View.VISIBLE);
                    for (String[] sh : sheets) {
                        TextView t = Ui.button(this, sh[0], Ui.BLUE);
                        t.setOnClickListener(v -> showSheet(sh[1]));
                        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
                        tp.setMargins(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 6));
                        tabs.addView(t, tp);
                    }
                }
            } else {
                String full = n.endsWith(".docx") ? words(zip, "word/document.xml", "w:p", "w:t") : slides(zip);
                String text = full.length() > 500_000 ? full.substring(0, 500_000) + "\n\n… (truncated for display)" : full;
                TextView t = label(text, Ui.TXT);
                t.setTextSize(14);
                t.setLineSpacing(0, 1.15f);
                t.setTextIsSelectable(true);
                sheetScroll.addView(t);
                save.setVisibility(View.VISIBLE);
                save.setOnClickListener(v -> {
                    try {
                        File out = new File(f.getParentFile(), f.getName() + ".txt");
                        for (int k = 1; out.exists(); k++) out = new File(f.getParentFile(), f.getName() + " (" + k + ").txt");
                        Files.write(out.toPath(), full.getBytes(StandardCharsets.UTF_8));
                        Toast.makeText(this, "Saved " + out.getName(), Toast.LENGTH_SHORT).show();
                    } catch (IOException e) { Toast.makeText(this, e.toString(), Toast.LENGTH_LONG).show(); }
                });
            }
        } catch (Exception e) { sheetScroll.addView(label("Cannot read file: " + e, Ui.TXT)); }
    }

    protected void onDestroy() {
        try { if (zip != null) zip.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }

    /** Sheet names and entry paths, in workbook order. */
    List<String[]> sheetList(ZipFile z) throws Exception {
        Map<String, String> targets = new HashMap<>();
        ZipEntry rel = z.getEntry("xl/_rels/workbook.xml.rels");
        if (rel != null) {
            XmlPullParser p = parser(z, rel);
            for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next())
                if (t == XmlPullParser.START_TAG && p.getName().equals("Relationship")) {
                    String tg = p.getAttributeValue(null, "Target");
                    if (tg != null) targets.put(p.getAttributeValue(null, "Id"), tg.startsWith("/") ? tg.substring(1) : "xl/" + tg);
                }
        }
        List<String[]> out = new ArrayList<>();
        ZipEntry wb = z.getEntry("xl/workbook.xml");
        if (wb != null) {
            XmlPullParser p = parser(z, wb);
            for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next())
                if (t == XmlPullParser.START_TAG && p.getName().equals("sheet")) {
                    String path = targets.get(p.getAttributeValue(null, "r:id"));
                    if (path != null && z.getEntry(path) != null) out.add(new String[]{p.getAttributeValue(null, "name"), path});
                }
        }
        if (out.isEmpty()) out.add(new String[]{"Sheet1", "xl/worksheets/sheet1.xml"});
        return out;
    }

    void showSheet(String entry) {
        sheetScroll.removeAllViews();
        try {
            HorizontalScrollView h = new HorizontalScrollView(this);
            h.addView(sheet(zip, entry));
            sheetScroll.addView(h);
        } catch (Exception e) { sheetScroll.addView(label("Cannot read sheet: " + e, Ui.TXT)); }
    }

    XmlPullParser parser(ZipFile z, ZipEntry e) throws Exception {
        XmlPullParser p = Xml.newPullParser();
        p.setInput(z.getInputStream(e), null);
        return p;
    }

    String words(ZipFile z, String entry, String para, String tag) throws Exception {
        ZipEntry e = z.getEntry(entry);
        if (e == null) return "";
        XmlPullParser p = parser(z, e);
        StringBuilder sb = new StringBuilder();
        for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next()) {
            if (t == XmlPullParser.START_TAG && p.getName().equals(tag)) sb.append(p.nextText());
            else if (t == XmlPullParser.START_TAG && p.getName().equals("w:tab")) sb.append('\t');
            else if (t == XmlPullParser.START_TAG && (p.getName().equals("w:br") || p.getName().equals("a:br"))) sb.append('\n');
            else if (t == XmlPullParser.END_TAG && p.getName().equals(para)) sb.append('\n');
        }
        return sb.toString();
    }

    String slides(ZipFile z) throws Exception {
        List<String> names = new ArrayList<>();
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
            String s = en.nextElement().getName();
            if (s.matches("ppt/slides/slide\\d+\\.xml")) names.add(s);
        }
        names.sort((a, c) -> Integer.compare(Integer.parseInt(a.replaceAll("\\D", "")), Integer.parseInt(c.replaceAll("\\D", ""))));
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (String s : names) sb.append("— Slide ").append(i++).append(" —\n").append(words(z, s, "a:p", "a:t")).append('\n');
        return sb.toString();
    }

    int col(String ref) {
        int c = 0;
        if (ref != null) for (char ch : ref.toCharArray()) { if (ch >= 'A' && ch <= 'Z') c = c * 26 + (ch - 'A' + 1); else break; }
        return Math.max(0, c - 1);
    }

    View sheet(ZipFile z, String sheetEntry) throws Exception {
        List<String> shared = new ArrayList<>();
        ZipEntry e = z.getEntry("xl/sharedStrings.xml");
        if (e != null) {
            XmlPullParser p = parser(z, e);
            StringBuilder sb = null;
            for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next()) {
                if (t == XmlPullParser.START_TAG && p.getName().equals("si")) sb = new StringBuilder();
                else if (t == XmlPullParser.START_TAG && p.getName().equals("t") && sb != null) sb.append(p.nextText());
                else if (t == XmlPullParser.END_TAG && p.getName().equals("si")) { shared.add(sb == null ? "" : sb.toString()); sb = null; }
            }
        }
        e = z.getEntry(sheetEntry);
        if (e == null) throw new IOException("No sheet found");
        TableLayout table = new TableLayout(this);
        XmlPullParser p = parser(z, e);
        String[] row = null;
        String ty = null;
        int col = 0;
        for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next()) {
            if (t == XmlPullParser.START_TAG) {
                String n = p.getName();
                if (n.equals("row")) row = new String[60];
                else if (n.equals("c")) { ty = p.getAttributeValue(null, "t"); col = col(p.getAttributeValue(null, "r")); }
                else if (row != null && col < 60 && (n.equals("v") || (n.equals("t") && "inlineStr".equals(ty)))) {
                    String v = p.nextText();
                    row[col] = "s".equals(ty) ? shared.get(Integer.parseInt(v.trim())) : "b".equals(ty) ? ("1".equals(v.trim()) ? "TRUE" : "FALSE") : v;
                }
            } else if (t == XmlPullParser.END_TAG && p.getName().equals("row") && row != null) {
                int last = -1;
                for (int i = 0; i < 60; i++) if (row[i] != null) last = i;
                if (table.getChildCount() < 500) {
                    TableRow tr = new TableRow(this);
                    for (int i = 0; i <= last; i++) {
                        boolean first = table.getChildCount() == 0;
                        TextView c = label(row[i] == null ? "" : row[i], first ? Ui.CYAN : Ui.TXT);
                        c.setTextSize(13);
                        c.setBackgroundColor(first ? 0xFF16204A : (table.getChildCount() % 2 == 0 ? 0xFF111631 : 0xFF0D1128));
                        c.setMinWidth(Ui.dp(this, 90));
                        TableRow.LayoutParams lp = new TableRow.LayoutParams();
                        lp.setMargins(1, 1, 1, 1);
                        tr.addView(c, lp);
                    }
                    table.addView(tr);
                }
                row = null;
            }
        }
        return table;
    }
}
