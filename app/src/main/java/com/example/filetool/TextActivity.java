package com.example.filetool;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/** Full-screen text editor with find, word wrap and unsaved-change protection. */
public class TextActivity extends Activity {
    File file;
    String rootPath;
    EditText edit;
    TextView title, status;
    boolean dirty, wrap = true, loaded;
    Ui.IconButton saveBtn;

    int dp(float v) { return Ui.dp(this, v); }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        String p = getIntent().getStringExtra("path");
        rootPath = getIntent().getStringExtra("root");
        if (p == null) { finish(); return; }
        file = new File(p);
        LinearLayout page = Ui.page(this);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(8), dp(10), dp(6));
        Ui.IconButton back = new Ui.IconButton(this, R.drawable.ic_back, Ui.CYAN, 40);
        back.setOnClickListener(v -> onBackPressed());
        top.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        title = Ui.text(this, rootPath != null ? new File(rootPath).getName() : file.getName(), 15, Ui.TXT);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setPadding(dp(12), 0, dp(8), 0);
        Ui.glowText(title, Ui.CYAN, 6);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.IconButton wrapBtn = new Ui.IconButton(this, R.drawable.ic_wrap, Ui.VIOLET, 40);
        wrapBtn.setOnClickListener(v -> {
            wrap = !wrap;
            edit.setHorizontallyScrolling(!wrap);
            wrapBtn.tint(wrap ? Ui.VIOLET : Ui.DIM, 0);
        });
        Ui.IconButton findBtn = new Ui.IconButton(this, R.drawable.ic_search, Ui.CYAN, 40);
        findBtn.setOnClickListener(v -> find());
        saveBtn = new Ui.IconButton(this, R.drawable.ic_save, Ui.DIM, 40);
        saveBtn.setOnClickListener(v -> save(false));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(40), dp(40));
        bp.setMargins(dp(3), 0, dp(3), 0);
        top.addView(wrapBtn, bp);
        top.addView(findBtn, bp);
        top.addView(saveBtn, bp);
        page.addView(top);

        edit = new EditText(this) {
            @Override protected void onSelectionChanged(int a, int c) {
                super.onSelectionChanged(a, c);
                if (loaded) updateStatus();
            }
        };
        edit.setTypeface(Typeface.MONOSPACE);
        edit.setTextSize(13);
        edit.setTextColor(Ui.TXT);
        edit.setHintTextColor(Ui.DIM);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setBackground(null);
        edit.setHorizontallyScrolling(false);
        edit.setSingleLine(false);
        edit.setPadding(dp(8), dp(8), dp(8), dp(8));
        edit.setHighlightColor(Ui.alpha(Ui.CYAN, 90));
        Ui.Glow g = new Ui.Glow(this, 0xF2101532, 0xF20A0D1F, Ui.alpha(Ui.CYAN, 150), 16, 4, 1.5f);
        LinearLayout card = new LinearLayout(this);
        card.setBackground(g);
        int in = g.inset() + dp(4);
        card.setPadding(in, in, in, in);
        card.addView(edit, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1);
        cp.setMargins(dp(6), 0, dp(6), 0);
        page.addView(card, cp);

        status = Ui.text(this, "", 10, Ui.DIM);
        status.setPadding(dp(18), dp(6), dp(18), dp(8));
        status.setTypeface(Typeface.MONOSPACE);
        page.addView(status);
        setContentView(page);

        try {
            if (file.length() > 500_000) throw new IOException("The editor opens files up to 500 KB.");
            byte[] data = Files.readAllBytes(file.toPath());
            for (byte x : data) if (x == 0) throw new IOException("This is a binary file, not text.");
            String text;
            try {
                text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
            } catch (CharacterCodingException e) { throw new IOException("This file is not UTF-8 text."); }
            edit.setText(text);
            loaded = true;
            edit.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
                public void onTextChanged(CharSequence s, int a, int c, int d) { }
                public void afterTextChanged(Editable s) { markDirty(); updateStatus(); }
            });
            updateStatus();
        } catch (IOException e) {
            Ui.alert(this).setTitle("Cannot edit").setMessage(e.getMessage()).setCancelable(false)
                .setPositiveButton("Close", (d, w) -> finish()).show();
        }
    }

    void markDirty() {
        if (dirty) return;
        dirty = true;
        title.setText(title.getText() + "  •");
        saveBtn.tint(Ui.LIME, 0);
    }

    void updateStatus() {
        int sel = Math.max(0, edit.getSelectionStart());
        int line = edit.getLayout() == null ? 1 : edit.getLayout().getLineForOffset(Math.min(sel, edit.length())) + 1;
        status.setText("Ln " + line + "   •   " + edit.length() + " chars" + (rootPath != null ? "   •   root file" : ""));
    }

    void find() {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setHint("Find text");
        Ui.alert(this).setTitle("Find").setView(e).setPositiveButton("Next", (d, w) -> {
            String needle = e.getText().toString();
            if (needle.isEmpty()) return;
            String all = edit.getText().toString().toLowerCase(Locale.ROOT), n = needle.toLowerCase(Locale.ROOT);
            int from = Math.max(edit.getSelectionEnd(), 0), at = all.indexOf(n, from);
            if (at < 0) at = all.indexOf(n);
            if (at < 0) { Toast.makeText(this, "Not found", Toast.LENGTH_SHORT).show(); return; }
            edit.requestFocus();
            edit.setSelection(at, at + n.length());
        }).setNegativeButton("Cancel", null).show();
    }

    /** Writes the text; for files that came from a root-only folder it is copied back with su. */
    void save(boolean thenClose) {
        if (!loaded) return;
        final byte[] data = edit.getText().toString().getBytes(StandardCharsets.UTF_8);
        final android.app.Dialog busy = Ui.busy(this, "Saving…");
        busy.show();
        new Thread(() -> {
            String err = null;
            try {
                Files.write(file.toPath(), data);
                if (rootPath != null) MainActivity.su("cat " + MainActivity.q(file.getPath()) + " > " + MainActivity.q(rootPath));
            } catch (Exception e) { err = e.toString(); }
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { busy.dismiss(); } catch (Exception ignored) { }
                if (error != null) { Ui.alert(this).setTitle("Save failed").setMessage(error).setPositiveButton("OK", null).show(); return; }
                dirty = false;
                title.setText(rootPath != null ? new File(rootPath).getName() : file.getName());
                saveBtn.tint(Ui.DIM, 0);
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                if (thenClose) finish();
            });
        }).start();
    }

    public void onBackPressed() {
        if (!dirty) { super.onBackPressed(); return; }
        Ui.alert(this).setTitle("Unsaved changes").setMessage("Save before closing?")
            .setPositiveButton("Save", (d, w) -> save(true))
            .setNegativeButton("Discard", (d, w) -> { dirty = false; finish(); })
            .setNeutralButton("Keep editing", null).show();
    }
}
