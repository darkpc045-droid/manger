package com.example.filetool;
import android.app.*;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.security.MessageDigest;
import android.graphics.*;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.android.apksig.ApkSigner;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import java.io.*;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;
import java.util.zip.*;

public class ApkActivity extends Activity {
    interface Job { void run() throws Exception; }
    static ApkActivity current;
    File apk;
    final Map<String, byte[]> repl = new HashMap<>();
    final Set<String> del = new HashSet<>();
    List<String> cur = new ArrayList<>();
    ListView lv;
    String pending;

    public void onCreate(Bundle b) {
        super.onCreate(b);
        current = this;
        String ap = getIntent().getStringExtra("path");
        if (ap == null) { finish(); return; }
        apk = new File(ap);
        LinearLayout page = Ui.page(this), row = new LinearLayout(this);
        page.addView(Ui.topBar(this, apk.getName() + "  \u00b7  APK editor", Ui.LIME));
        String[] n = {"Add", "Extract", "Info", "Save", "Sign"};
        int[] ic = {R.drawable.ic_add, R.drawable.ic_download, R.drawable.ic_info, R.drawable.ic_save, R.drawable.ic_sign};
        int[] col = {Ui.CYAN, Ui.BLUE, Ui.VIOLET, Ui.LIME, Ui.MAGENTA};
        Job[] j = {() -> ask("New entry path, e.g. assets/a.txt", p -> { pending = p; pick(); }),
            this::extractAll, this::info, () -> save(false), () -> save(true)};
        Ui.Glow g = new Ui.Glow(this, 0xFF131938, 0xFF0A0D20, Ui.alpha(Ui.CYAN, 110), 20, 4, 1.2f);
        row.setBackground(g);
        int in = g.inset();
        row.setPadding(in + Ui.dp(this, 2), in, in + Ui.dp(this, 2), in);
        for (int i = 0; i < n.length; i++) {
            View t = Ui.action(this, n[i], ic[i], col[i]);
            final Job job = j[i];
            t.setOnClickListener(v -> go(job));
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, -2);
        m.setMargins(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 6));
        page.addView(row, m);
        lv = new ListView(this);
        lv.setDivider(null);
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setOnItemClickListener((a, v, i, id) -> entry(cur.get(i)));
        page.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        go(this::refresh);
    }

    protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    void info() throws Exception {
        boolean modern = Build.VERSION.SDK_INT >= 28;
        PackageInfo i = getPackageManager().getPackageArchiveInfo(apk.getPath(),
            PackageManager.GET_PERMISSIONS | (modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES));
        if (i == null) throw new IOException("Not a readable APK");
        long code = modern ? i.getLongVersionCode() : i.versionCode;
        StringBuilder s = new StringBuilder(i.packageName + "\nVersion " + i.versionName + " (" + code + ")\nSize " + apk.length() + " bytes\n");
        android.content.pm.Signature[] sigs = modern ? (i.signingInfo == null ? null : i.signingInfo.getApkContentsSigners()) : i.signatures;
        if (sigs == null || sigs.length == 0) s.append("Unsigned\n");
        else for (android.content.pm.Signature sg : sigs)
            s.append("Signer SHA-256: ").append(String.format("%064x", new BigInteger(1, MessageDigest.getInstance("SHA-256").digest(sg.toByteArray())))).append('\n');
        s.append("\nPermissions:\n");
        if (i.requestedPermissions != null) for (String p : i.requestedPermissions) s.append(p).append('\n');
        show("APK info", s.toString());
    }

    void go(Job j) { try { j.run(); } catch (Exception e) { msg(e.toString()); } }
    void msg(String s) { Ui.alert(this).setMessage(s).setPositiveButton("OK", null).show(); }

    void ask(String title, java.util.function.Consumer<String> done) {
        EditText e = new EditText(this);
        Ui.alert(this).setTitle(title).setView(e).setPositiveButton("OK", (d, w) -> {
            String s = e.getText().toString().trim();
            if (!s.isEmpty() && !s.startsWith("/") && !s.contains("..")) done.accept(s);
        }).show();
    }

    void refresh() throws IOException {
        TreeSet<String> s = new TreeSet<>();
        try (ZipFile z = new ZipFile(apk)) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                ZipEntry x = e.nextElement();
                if (!x.isDirectory()) s.add(x.getName());
            }
        }
        s.addAll(repl.keySet());
        s.removeAll(del);
        cur = new ArrayList<>(s);
        List<Ui.Row> rows = new ArrayList<>();
        for (String n : cur) {
            String type = MainActivity.type(new File(n));
            int slash = n.lastIndexOf('/');
            boolean edited = repl.containsKey(n);
            rows.add(new Ui.Row((slash < 0 ? n : n.substring(slash + 1)) + (edited ? "   \u2022 edited" : ""),
                slash < 0 ? "/" : n.substring(0, slash), Ui.typeIcon(type), Ui.typeColor(type), edited));
        }
        lv.setAdapter(Ui.rows(this, rows));
    }

    void put(String name, byte[] d) throws IOException { del.remove(name); repl.put(name, d); refresh(); }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }

    byte[] read(String name) throws IOException {
        if (repl.containsKey(name)) return repl.get(name);
        try (ZipFile z = new ZipFile(apk)) {
            ZipEntry e = z.getEntry(name);
            if (e == null) throw new IOException("Missing entry");
            if (e.getSize() > 30_000_000) throw new IOException("Entry too large for in-app viewing");
            try (InputStream in = z.getInputStream(e)) { return readAll(in); }
        }
    }

    static boolean isText(byte[] d) {
        for (int i = 0; i < Math.min(d.length, 2000); i++) if (d[i] == 0) return false;
        return true;
    }

    static boolean isAxml(byte[] d) { return d.length > 8 && d[0] == 3 && d[1] == 0 && d[2] == 8 && d[3] == 0; }

    void entry(String name) {
        Ui.alert(this).setTitle(name)
            .setItems(new String[]{"View", "Edit text", "Replace with file…", "Extract", "Delete", "Open DEX (smali)"}, (d, i) -> go(() -> {
                switch (i) {
                    case 0: view(name); break;
                    case 1: editText(name); break;
                    case 2: pending = name; pick(); break;
                    case 3: Toast.makeText(this, "Saved to " + extract(name), Toast.LENGTH_LONG).show(); break;
                    case 5:
                        if (!name.endsWith(".dex")) msg("Not a .dex entry");
                        else startActivity(new Intent(this, DexActivity.class).putExtra("entry", name));
                        break;
                    default: repl.remove(name); del.add(name); refresh();
                }
            })).show();
    }

    void show(String title, String text) {
        TextView t = new TextView(this);
        t.setText(text.length() > 300_000 ? text.substring(0, 300_000) : text);
        t.setTextSize(11); t.setTypeface(Typeface.MONOSPACE); t.setTextColor(Ui.TXT); t.setTextIsSelectable(true); t.setPadding(24, 24, 24, 24);
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        Ui.alert(this).setTitle(title).setView(sv).setPositiveButton("Close", null).show();
    }

    void view(String name) throws IOException {
        byte[] d = read(name);
        if (isAxml(d)) { show(name + " (decoded)", axml(d)); return; }
        Bitmap bm = name.matches("(?i).*\\.(png|jpg|jpeg|webp|gif)") ? BitmapFactory.decodeByteArray(d, 0, d.length) : null;
        if (bm != null) {
            ImageView v = new ImageView(this);
            v.setImageBitmap(bm); v.setAdjustViewBounds(true);
            Ui.alert(this).setTitle(name).setView(v).show();
        } else if (isText(d)) show(name, new String(d, StandardCharsets.UTF_8));
        else msg("Binary entry, " + d.length + " bytes. Extract it to open it elsewhere.");
    }

    void editText(String name) throws IOException {
        byte[] d = read(name);
        if (isAxml(d)) { msg("Compiled binary XML (such as AndroidManifest.xml) can be viewed but not edited here."); return; }
        if (!isText(d)) { msg("Not a text entry."); return; }
        EditText e = new EditText(this);
        e.setText(new String(d, StandardCharsets.UTF_8)); e.setTextSize(11); e.setTypeface(Typeface.MONOSPACE); e.setTextColor(Ui.TXT); e.setGravity(Gravity.TOP);
        Ui.alert(this).setTitle(name).setView(e).setPositiveButton("Keep change",
            (x, w) -> go(() -> put(name, e.getText().toString().getBytes(StandardCharsets.UTF_8)))).setNegativeButton("Cancel", null).show();
    }

    void pick() { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 1); }

    protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null || pending == null) return;
        go(() -> { try (InputStream in = getContentResolver().openInputStream(data.getData())) { put(pending, readAll(in)); } });
    }

    File extract(String name) throws IOException {
        File base = new File(apk.getParentFile(), apk.getName() + "_files");
        File out = new File(base, name);
        if (!out.getCanonicalPath().startsWith(base.getCanonicalPath() + "/")) throw new IOException("Unsafe path");
        out.getParentFile().mkdirs();
        Files.write(out.toPath(), read(name));
        return out;
    }

    void extractAll() {
        new Thread(() -> {
            String r = "Extracted to " + apk.getName() + "_files";
            try (ZipFile z = new ZipFile(apk)) {
                File base = new File(apk.getParentFile(), apk.getName() + "_files");
                for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                    ZipEntry e = en.nextElement();
                    File out = new File(base, e.getName());
                    if (!out.getCanonicalPath().startsWith(base.getCanonicalPath() + "/")) throw new IOException("Unsafe path");
                    if (e.isDirectory()) { out.mkdirs(); continue; }
                    out.getParentFile().mkdirs();
                    try (InputStream in = z.getInputStream(e)) { Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING); }
                }
            } catch (Exception e) { r = e.toString(); }
            final String m = r;
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) msg(m); });
        }).start();
    }

    static class Cnt extends FilterOutputStream {
        long n;
        Cnt(OutputStream o) { super(o); }
        public void write(int b) throws IOException { out.write(b); n++; }
        public void write(byte[] b, int o, int l) throws IOException { out.write(b, o, l); n += l; }
    }

    void save(boolean sign) {
        String base = apk.getName().replaceAll("\\.apk$", "");
        new Thread(() -> {
            String r;
            File signed = null;
            try {
                File unsigned = sign ? new File(getCacheDir(), "tmp.apk") : new File(apk.getParentFile(), base + "_edited.apk");
                build(unsigned);
                if (sign) {
                    File out = new File(apk.getParentFile(), base + "_signed.apk");
                    out.delete();
                    sign(unsigned, out);
                    unsigned.delete();
                    r = "Saved " + out.getName();
                    signed = out;
                } else r = "Saved " + unsigned.getName() + " (unsigned; sign it before installing)";
            } catch (Exception e) { r = e.toString(); }
            final String m = r;
            final File done = signed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (done == null) { msg(m); return; }
                Ui.alert(this).setMessage(m)
                    .setPositiveButton("Install", (d, w) -> install(done)).setNegativeButton("Close", null).show();
            });
        }).start();
    }

    void install(File f) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow Devil Manager to install apps, then try again", Toast.LENGTH_LONG).show();
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName())));
            return;
        }
        startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Files_.uri(f), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    void build(File out) throws Exception {
        out.delete();
        Cnt c = new Cnt(new BufferedOutputStream(new FileOutputStream(out)));
        Set<String> seen = new HashSet<>();
        try (ZipFile z = new ZipFile(apk); ZipOutputStream o = new ZipOutputStream(c)) {
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry src = en.nextElement();
                String n = src.getName();
                if (src.isDirectory() || del.contains(n) || n.matches("META-INF/[^/]+\\.(RSA|DSA|EC|SF|MF)")) continue;
                seen.add(n);
                add(o, c, n, repl.get(n), z, src);
            }
            for (Map.Entry<String, byte[]> e : repl.entrySet()) if (!seen.contains(e.getKey())) add(o, c, e.getKey(), e.getValue(), null, null);
        }
    }

    void add(ZipOutputStream o, Cnt c, String n, byte[] d, ZipFile z, ZipEntry src) throws IOException {
        ZipEntry e = new ZipEntry(n);
        if ((src != null && src.getMethod() == ZipEntry.STORED) || n.equals("resources.arsc")) {
            e.setMethod(ZipEntry.STORED);
            if (d != null) { CRC32 k = new CRC32(); k.update(d); e.setSize(d.length); e.setCompressedSize(d.length); e.setCrc(k.getValue()); }
            else { e.setSize(src.getSize()); e.setCompressedSize(src.getSize()); e.setCrc(src.getCrc()); }
            // Stored entries must start on a 4-byte boundary; native libraries on a 16 KB page boundary.
            int align = n.endsWith(".so") ? 16384 : 4;
            int pad = (int) ((align - (c.n + 30 + n.getBytes(StandardCharsets.UTF_8).length) % align) % align);
            if (pad > 0) {
                if (pad < 4) pad += align;
                byte[] x = new byte[pad];
                x[0] = 0x35; x[1] = (byte) 0xD9; x[2] = (byte) ((pad - 4) & 0xFF); x[3] = (byte) (((pad - 4) >> 8) & 0xFF);
                e.setExtra(x);
            }
        }
        o.putNextEntry(e);
        if (d != null) o.write(d);
        else try (InputStream in = z.getInputStream(src)) { byte[] b = new byte[65536]; for (int k; (k = in.read(b)) > 0; ) o.write(b, 0, k); }
        o.closeEntry();
    }

    void sign(File in, File out) throws Exception {
        File kf = new File(getFilesDir(), "key.pk8"), cf = new File(getFilesDir(), "cert.der");
        PrivateKey pk; X509Certificate cert;
        if (kf.exists() && cf.exists()) {
            pk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(kf.toPath())));
            try (InputStream s = new FileInputStream(cf)) { cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(s); }
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            X500Name nm = new X500Name("CN=Devil Manager");
            Date from = new Date(System.currentTimeMillis() - 86400000L), to = new Date(from.getTime() + 36500L * 86400000L);
            cert = new JcaX509CertificateConverter().getCertificate(new JcaX509v3CertificateBuilder(nm,
                BigInteger.valueOf(System.nanoTime()), from, to, nm, kp.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate())));
            pk = kp.getPrivate();
            Files.write(kf.toPath(), pk.getEncoded());
            Files.write(cf.toPath(), cert.getEncoded());
        }
        ApkSigner.SignerConfig sc = new ApkSigner.SignerConfig.Builder("devil", pk, Collections.singletonList(cert)).build();
        new ApkSigner.Builder(Collections.singletonList(sc)).setInputApk(in).setOutputApk(out)
            .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign();
    }

    static String str(byte[] d, int p, boolean utf8) {
        if (utf8) {
            int l = d[p] & 0xFF; p += (l & 0x80) != 0 ? 2 : 1;
            int n = d[p] & 0xFF;
            if ((n & 0x80) != 0) { n = ((n & 0x7F) << 8) | (d[p + 1] & 0xFF); p++; }
            return new String(d, p + 1, n, StandardCharsets.UTF_8);
        }
        int n = (d[p] & 0xFF) | ((d[p + 1] & 0xFF) << 8);
        return new String(d, p + 2, n * 2, StandardCharsets.UTF_16LE);
    }

    static String axml(byte[] d) {
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        b.position(8);
        String[] sp = new String[0];
        StringBuilder o = new StringBuilder();
        int depth = 0;
        while (b.remaining() > 8) {
            int start = b.position(), type = b.getShort() & 0xFFFF;
            b.getShort();
            int size = b.getInt();
            if (type == 0x0001) {
                int n = b.getInt(); b.getInt();
                int fl = b.getInt(), ss = b.getInt();
                b.getInt();
                int[] off = new int[n];
                for (int i = 0; i < n; i++) off[i] = b.getInt();
                sp = new String[n];
                for (int i = 0; i < n; i++) sp[i] = str(d, start + ss + off[i], (fl & 0x100) != 0);
            } else if (type == 0x0102) {
                b.position(start + 20);
                int name = b.getInt();
                b.position(start + 28);
                int cnt = b.getShort() & 0xFFFF;
                for (int i = 0; i < depth; i++) o.append("  ");
                o.append('<').append(sp[name]);
                for (int i = 0; i < cnt; i++) {
                    b.position(start + 36 + i * 20);
                    int ns = b.getInt(), an = b.getInt(), raw = b.getInt();
                    b.getShort(); b.get();
                    int vt = b.get() & 0xFF, data = b.getInt();
                    String v = vt == 0x03 ? sp[raw] : vt == 0x12 ? (data != 0 ? "true" : "false") : vt == 0x10 ? "" + data
                        : vt == 0x01 ? String.format("@0x%08x", data) : String.format("0x%x", data);
                    o.append("\n").append("  ".repeat(depth + 2)).append(ns != -1 ? "android:" : "").append(sp[an]).append("=\"").append(v).append('"');
                }
                o.append(">\n");
                depth++;
            } else if (type == 0x0103) {
                depth--;
                b.position(start + 20);
                for (int i = 0; i < depth; i++) o.append("  ");
                o.append("</").append(sp[b.getInt()]).append(">\n");
            }
            b.position(start + size);
        }
        return o.toString();
    }
}
