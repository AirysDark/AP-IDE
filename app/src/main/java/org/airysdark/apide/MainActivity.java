package org.airysdark.apide;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** AP-IDE editor prototype with Android document-picker support. */
public final class MainActivity extends Activity {
    private static final int REQUEST_OPEN_SKETCH = 101;
    private static final int REQUEST_SAVE_SKETCH = 102;

    private EditText sketchEditor;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(12));
        root.setBackgroundColor(0xFF101820);

        TextView title = new TextView(this);
        title.setText("AP-IDE");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Arduino development on Android");
        subtitle.setTextColor(0xFFB8C7D1);
        subtitle.setTextSize(14);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.bottomMargin = dp(12);
        root.addView(subtitle, subtitleParams);

        sketchEditor = new EditText(this);
        sketchEditor.setGravity(Gravity.TOP | Gravity.START);
        sketchEditor.setTypeface(Typeface.MONOSPACE);
        sketchEditor.setTextSize(14);
        sketchEditor.setTextColor(0xFFE6EDF3);
        sketchEditor.setHintTextColor(0xFF91A0AA);
        sketchEditor.setHint("// Arduino sketch");
        sketchEditor.setText("void setup() {\n"
                + "  pinMode(LED_BUILTIN, OUTPUT);\n"
                + "}\n\n"
                + "void loop() {\n"
                + "  digitalWrite(LED_BUILTIN, HIGH);\n"
                + "  delay(500);\n"
                + "  digitalWrite(LED_BUILTIN, LOW);\n"
                + "  delay(500);\n"
                + "}\n");
        sketchEditor.setTextColor(0xFFE6EDF3);
        sketchEditor.setBackgroundColor(0xFF1B2630);
        sketchEditor.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.addView(sketchEditor, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout fileActions = new LinearLayout(this);
        fileActions.setOrientation(LinearLayout.HORIZONTAL);
        Button openButton = new Button(this);
        openButton.setText("Open .ino");
        openButton.setOnClickListener(v -> openSketch());
        fileActions.addView(openButton, new LinearLayout.LayoutParams(0, -2, 1));

        Button saveButton = new Button(this);
        saveButton.setText("Save .ino");
        saveButton.setOnClickListener(v -> saveSketch());
        fileActions.addView(saveButton, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(fileActions, new LinearLayout.LayoutParams(-1, -2));

        Button checkButton = new Button(this);
        checkButton.setText("Check sketch");
        checkButton.setOnClickListener(v -> checkSketch());
        root.addView(checkButton, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setText("Ready · Open/save enabled · Compiler integration pending");
        status.setTextColor(0xFFB8C7D1);
        status.setTextSize(12);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        root.addView(status, statusParams);

        setContentView(root);
    }

    private void openSketch() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/x-c++src", "application/octet-stream"});
        startActivityForResult(intent, REQUEST_OPEN_SKETCH);
    }

    private void saveSketch() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "sketch.ino");
        startActivityForResult(intent, REQUEST_SAVE_SKETCH);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (requestCode == REQUEST_OPEN_SKETCH) {
                StringBuilder text = new StringBuilder();
                try (InputStream in = getContentResolver().openInputStream(uri);
                     BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) text.append(line).append('\n');
                }
                sketchEditor.setText(text.toString());
                status.setText("Opened " + displayName(uri));
            } else if (requestCode == REQUEST_SAVE_SKETCH) {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IllegalStateException("Could not open destination");
                    out.write(sketchEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
                status.setText("Saved " + displayName(uri));
            }
        } catch (Exception e) {
            status.setText("File error: " + e.getMessage());
        }
    }

    private String displayName(Uri uri) {
        String segment = uri.getLastPathSegment();
        return segment == null ? "sketch" : segment;
    }

    /** Lightweight source sanity check, not a C++ compiler. */
    private void checkSketch() {
        String source = sketchEditor.getText().toString();
        if (source.trim().isEmpty()) {
            status.setText("Check failed: sketch is empty.");
            return;
        }
        if (!source.contains("void setup(")) {
            status.setText("Check failed: missing void setup().");
            return;
        }
        if (!source.contains("void loop(")) {
            status.setText("Check failed: missing void loop().");
            return;
        }
        int braces = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{') braces++;
            else if (c == '}' && --braces < 0) {
                status.setText("Check failed: extra closing brace near character " + i + ".");
                return;
            }
        }
        if (braces != 0) {
            status.setText("Check failed: braces are unbalanced.");
        } else if (inString) {
            status.setText("Check warning: a string literal may not be closed.");
        } else {
            status.setText("Basic checks passed. This is not a compile; board and library errors are not detected.");
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
