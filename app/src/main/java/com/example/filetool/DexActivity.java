package com.example.filetool;
import android.app.*;
import android.graphics.Typeface;
import android.os.*;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import org.jf.baksmali.Adaptors.ClassDefinition;
import org.jf.baksmali.BaksmaliOptions;
import org.jf.baksmali.formatter.BaksmaliWriter;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import org.jf.smali.Smali;
import org.jf.smali.SmaliOptions;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public class DexActivity extends Activity {
    Opcodes ops;
    int api;
    byte[] raw;
    DexBackedDexFile dex;
    final List<String> types = new ArrayList<>(), shown = new ArrayList<>();
    String entry, path;
    ListView lv;
    EditText filter;

    void msg(String s) { Ui.alert(this).setMessage(s).setPositiveButton("OK", null).show(); }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        entry = getIntent().getStringExtra("entry");
        path = getIntent().getStringExtra("path");
        if (entry == null && path == null) { finish(); return; }
        LinearLayout page = Ui.page(this), row = new LinearLayout(this);
        page.addView(Ui.topBar(this, "DEX editor  \u00b7  " + (entry != null ? entry : new File(path).getName()), Ui.VIOLET));
        View save = Ui.action(this, "Save DEX", R.drawable.ic_save, Ui.LIME), exp = Ui.action(this, "Export smali", R.drawable.ic_download, Ui.BLUE);
        save.setOnClickListener(v -> { try { save(); } catch (Exception e) { msg(e.toString()); } });
        exp.setOnClickListener(v -> exportAll());
        Ui.Glow g = new Ui.Glow(this, 0xFF131938, 0xFF0A0D20, Ui.alpha(Ui.VIOLET, 130), 20, 4, 1.2f);
        row.setBackground(g);
        int in = g.inset();
        row.setPadding(in + Ui.dp(this, 2), in, in + Ui.dp(this, 2), in);
        row.addView(save, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(exp, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, -2);
        m.setMargins(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 6));
        page.addView(row, m);
        filter = new EditText(this);
        filter.setHint("Filter classes\u2026"); filter.setSingleLine();
        filter.setTextColor(Ui.TXT); filter.setHintTextColor(Ui.DIM); filter.setTextSize(14);
        filter.setBackground(Ui.glow(this, 0xFF101532, Ui.alpha(Ui.CYAN, 110), 14, 0));
        filter.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) { list(); }
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 4));
        page.addView(filter, fp);
        lv = new ListView(this);
        lv.setDivider(null);
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setOnItemClickListener((a, v, i, id) -> edit(shown.get(i)));
        lv.setOnItemLongClickListener((a, v, i, id) -> { classMenu(shown.get(i)); return true; });
        page.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        try {
            if (entry != null && ApkActivity.current == null) throw new IOException("The APK editor was closed. Open the APK again.");
            raw = entry != null ? ApkActivity.current.read(entry) : Files.readAllBytes(new File(path).toPath());
            if (raw.length < 112 || raw[0] != 'd' || raw[1] != 'e' || raw[2] != 'x') throw new IOException("Not a DEX file");
            load();
        } catch (Exception e) { msg("Cannot open DEX: " + e); }
    }

    void load() {
        int v = (raw[4] - '0') * 100 + (raw[5] - '0') * 10 + (raw[6] - '0');
        api = v >= 39 ? 28 : v >= 38 ? 26 : v >= 37 ? 24 : 15;
        ops = Opcodes.forApi(api);
        dex = new DexBackedDexFile(ops, raw);
        types.clear();
        for (ClassDef c : dex.getClasses()) types.add(c.getType());
        Collections.sort(types);
        list();
    }

    static String name(String t) { return t.substring(1, t.length() - 1).replace('/', '.'); }

    void list() {
        String f = filter.getText().toString().toLowerCase(Locale.ROOT);
        shown.clear();
        List<Ui.Row> rows = new ArrayList<>();
        for (String t : types) {
            if (!f.isEmpty() && !t.toLowerCase(Locale.ROOT).contains(f)) continue;
            shown.add(t);
            String full = name(t);
            int dot = full.lastIndexOf('.');
            rows.add(new Ui.Row(dot < 0 ? full : full.substring(dot + 1), dot < 0 ? "(default package)" : full.substring(0, dot),
                R.drawable.ic_dex, Ui.typeColor("dex"), false));
            if (shown.size() >= 2000) break;
        }
        lv.setAdapter(Ui.rows(this, rows));
    }

    ClassDef find(String type) {
        for (ClassDef c : dex.getClasses()) if (c.getType().equals(type)) return c;
        throw new IllegalStateException("Class not found");
    }

    String smali(ClassDef c) throws IOException {
        BaksmaliOptions o = new BaksmaliOptions();
        o.apiLevel = api;
        StringWriter sw = new StringWriter();
        BaksmaliWriter w = new BaksmaliWriter(sw);
        new ClassDefinition(o, c).writeTo(w);
        w.flush();
        return sw.toString();
    }

    void edit(String type) {
        String text;
        try { text = smali(find(type)); } catch (Exception e) { msg(e.toString()); return; }
        Dialog d = new Dialog(this, R.style.NeonTheme);
        LinearLayout l = Ui.page(this);
        View ok = Ui.action(this, "Assemble & keep", R.drawable.ic_check, Ui.LIME), no = Ui.action(this, "Close", R.drawable.ic_close, Ui.MAGENTA);
        LinearLayout bar = new LinearLayout(this);
        bar.addView(ok, new LinearLayout.LayoutParams(0, -2, 2));
        bar.addView(no, new LinearLayout.LayoutParams(0, -2, 1));
        TextView ttl = Ui.text(this, name(type), 13, Ui.VIOLET);
        ttl.setSingleLine(); ttl.setEllipsize(android.text.TextUtils.TruncateAt.START);
        ttl.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), 0);
        EditText e = new EditText(this);
        e.setText(text); e.setTextSize(11); e.setTypeface(Typeface.MONOSPACE); e.setTextColor(Ui.TXT);
        e.setBackground(null); e.setGravity(Gravity.TOP); e.setHorizontallyScrolling(true);
        no.setOnClickListener(v -> d.dismiss());
        ok.setOnClickListener(v -> {
            String src = e.getText().toString();
            new Thread(() -> {
                String r = null;
                try { replace(type, src); } catch (Exception ex) { r = String.valueOf(ex.getMessage()); }
                final String res = r;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (res == null) { d.dismiss(); list(); Toast.makeText(this, "Class updated (remember to Save DEX)", Toast.LENGTH_LONG).show(); } else msg(res);
                });
            }).start();
        });
        l.addView(ttl);
        l.addView(bar);
        l.addView(e, new LinearLayout.LayoutParams(-1, 0, 1));
        d.setContentView(l);
        d.show();
        if (d.getWindow() != null) d.getWindow().setLayout(-1, -1);
    }

    void replace(String type, String smaliText) throws Exception {
        File in = new File(getCacheDir(), "edit.smali"), out = new File(getCacheDir(), "edit.dex");
        Files.write(in.toPath(), smaliText.getBytes(StandardCharsets.UTF_8));
        out.delete();
        SmaliOptions so = new SmaliOptions();
        so.apiLevel = api;
        so.outputDexFile = out.getPath();
        PrintStream old = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        boolean ok;
        System.setErr(new PrintStream(log));
        try { ok = Smali.assemble(so, Collections.singletonList(in.getPath())); } finally { System.setErr(old); }
        if (!ok || !out.exists()) throw new IOException("Smali error:\n" + log);
        commit(type, new DexBackedDexFile(ops, Files.readAllBytes(out.toPath())));
    }

    synchronized void commit(String drop, DexBackedDexFile add) throws IOException {
        Set<String> skip = new HashSet<>();
        skip.add(drop);
        if (add != null) for (ClassDef c : add.getClasses()) skip.add(c.getType());
        DexPool pool = new DexPool(ops);
        for (ClassDef c : dex.getClasses()) if (!skip.contains(c.getType())) pool.internClass(c);
        if (add != null) for (ClassDef c : add.getClasses()) pool.internClass(c);
        MemoryDataStore store = new MemoryDataStore();
        pool.writeTo(store);
        raw = store.getData();
        dex = new DexBackedDexFile(ops, raw);
        types.clear();
        for (ClassDef c : dex.getClasses()) types.add(c.getType());
        Collections.sort(types);
    }

    void classMenu(String type) {
        Ui.alert(this).setTitle(name(type)).setItems(new String[]{"Export smali", "Delete class"}, (d, i) -> {
            try {
                if (i == 0) Toast.makeText(this, "Saved " + export(find(type)), Toast.LENGTH_LONG).show();
                else Ui.alert(this).setTitle("Delete " + name(type) + "?").setPositiveButton("Delete", (x, w) -> {
                    new Thread(() -> {
                        String r = null;
                        try { commit(type, null); } catch (Exception e) { r = e.toString(); }
                        final String res = r;
                        runOnUiThread(() -> { if (isFinishing() || isDestroyed()) return; if (res == null) list(); else msg(res); });
                    }).start();
                }).setNegativeButton("Cancel", null).show();
            } catch (Exception e) { msg(e.toString()); }
        }).show();
    }

    File export(ClassDef c) throws IOException {
        File base = new File(Environment.getExternalStorageDirectory(), "DevilManager/smali/" + (entry != null ? entry : new File(path).getName()));
        File f = new File(base, c.getType().substring(1, c.getType().length() - 1) + ".smali");
        if (!f.getCanonicalPath().startsWith(base.getCanonicalPath() + "/")) throw new IOException("Unsafe class name");
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), smali(c).getBytes(StandardCharsets.UTF_8));
        return f;
    }

    void exportAll() {
        new Thread(() -> {
            String r;
            try {
                int n = 0;
                for (ClassDef c : dex.getClasses()) { export(c); n++; }
                r = n + " classes exported to DevilManager/smali/";
            } catch (Exception e) { r = e.toString(); }
            final String m = r;
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) msg(m); });
        }).start();
    }

    void save() throws IOException {
        if (entry != null) {
            if (ApkActivity.current == null) throw new IOException("The APK editor was closed. Open the APK again.");
            ApkActivity.current.put(entry, raw);
            Toast.makeText(this, "DEX kept in the APK editor. Use Save or Sign there.", Toast.LENGTH_LONG).show();
        } else {
            File src = new File(path);
            File f = new File(src.getParentFile(), src.getName().replaceAll("\\.dex$", "") + "_edited.dex");
            Files.write(f.toPath(), raw);
            Toast.makeText(this, "Saved " + f.getName(), Toast.LENGTH_LONG).show();
        }
    }
}
