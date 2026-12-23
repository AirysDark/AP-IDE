package org.airysdark.apide;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.Spannable;
import android.text.style.ForegroundColorSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** AP-IDE editor prototype with Android document-picker support. */
public final class MainActivity extends Activity {
    private static final int REQUEST_OPEN_SKETCH = 101;
    private static final int REQUEST_SAVE_SKETCH = 102;

    private EditText sketchEditor;
    private TextView status;
    private TextView fileNameView;
    private TextView lineNumbers;
    private TextView modeView;
    private RootCommandRunner.Session activeRootCheck;
    private String currentFileName = "Untitled.ino";
    private boolean dirty = false;
    private boolean suppressDirtyTracking = false;
    private boolean applyingAutoIndent = false;
    private boolean applyingSyntaxHighlighting = false;
    private boolean recoveredDraft = false;
    private static final String RECOVERY_PREFS = "ap_ide_recovery";

    @Override
    protected void onDestroy() {
        RootCommandRunner.Session session = activeRootCheck;
        if (session != null) session.cancel();
        activeRootCheck = null;
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(12));
        root.setBackgroundColor(0xFF101820);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("AP-IDE");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        Button compileButton = createToolbarButton("✓", "Compile sketch");
        compileButton.setOnClickListener(v -> onCompileButton());
        topBar.addView(compileButton, squareButtonParams());

        Button flashButton = createToolbarButton("⇧", "Flash board");
        flashButton.setOnClickListener(v -> onFlashButton());
        topBar.addView(flashButton, squareButtonParams());

        Button serialButton = createToolbarButton("≋", "Open serial monitor");
        serialButton.setOnClickListener(v -> onSerialMonitorButton());
        topBar.addView(serialButton, squareButtonParams());

        Button overflowButton = new Button(this);
        overflowButton.setText("⋮");
        overflowButton.setContentDescription("Open AP-IDE menu");
        overflowButton.setMinWidth(dp(40));
        overflowButton.setOnClickListener(v -> showOverflowMenu(overflowButton));
        topBar.addView(overflowButton, squareButtonParams());
        root.addView(topBar, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Arduino development on Android");
        subtitle.setTextColor(0xFFB8C7D1);
        subtitle.setTextSize(14);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.bottomMargin = dp(12);
        root.addView(subtitle, subtitleParams);

        fileNameView = new TextView(this);
        fileNameView.setTextColor(0xFF80CBC4);
        fileNameView.setTextSize(13);
        LinearLayout.LayoutParams fileNameParams = new LinearLayout.LayoutParams(-1, -2);
        fileNameParams.bottomMargin = dp(6);
        root.addView(fileNameView, fileNameParams);

        LinearLayout editorRow = new LinearLayout(this);
        editorRow.setOrientation(LinearLayout.HORIZONTAL);
        editorRow.setBackgroundColor(0xFF1B2630);

        lineNumbers = new TextView(this);
        lineNumbers.setTextColor(0xFF82909B);
        lineNumbers.setTextSize(14);
        lineNumbers.setTypeface(Typeface.MONOSPACE);
        lineNumbers.setGravity(Gravity.TOP | Gravity.RIGHT);
        lineNumbers.setPadding(dp(8), dp(12), dp(8), dp(12));
        lineNumbers.setText("1");
        editorRow.addView(lineNumbers, new LinearLayout.LayoutParams(-2, -1));

        sketchEditor = new EditText(this);
        sketchEditor.setGravity(Gravity.TOP | Gravity.START);
        sketchEditor.setTypeface(Typeface.MONOSPACE);
        sketchEditor.setTextSize(14);
        sketchEditor.setTextColor(0xFFE6EDF3);
        sketchEditor.setHintTextColor(0xFF91A0AA);
        sketchEditor.setHint("// Arduino sketch");
        sketchEditor.setBackgroundColor(0xFF1B2630);
        sketchEditor.setPadding(dp(8), dp(12), dp(12), dp(12));
        sketchEditor.setSingleLine(false);
        editorRow.addView(sketchEditor, new LinearLayout.LayoutParams(0, -1, 1));
        root.addView(editorRow, new LinearLayout.LayoutParams(-1, 0, 1));

        sketchEditor.setText("void setup() {\n"
                + "  pinMode(LED_BUILTIN, OUTPUT);\n"
                + "}\n\n"
                + "void loop() {\n"
                + "  digitalWrite(LED_BUILTIN, HIGH);\n"
                + "  delay(500);\n"
                + "  digitalWrite(LED_BUILTIN, LOW);\n"
                + "  delay(500);\n"
                + "}\n");

        if (savedInstanceState != null) {
            currentFileName = savedInstanceState.getString("fileName", "Untitled.ino");
            dirty = savedInstanceState.getBoolean("dirty", false);
            suppressDirtyTracking = true;
            sketchEditor.setText(savedInstanceState.getString("source", sketchEditor.getText().toString()));
            suppressDirtyTracking = false;
        } else {
            android.content.SharedPreferences recovery = getSharedPreferences(RECOVERY_PREFS, MODE_PRIVATE);
            if (recovery.getBoolean("dirty", false) && recovery.contains("source")) {
                currentFileName = recovery.getString("fileName", "Recovered.ino");
                dirty = true;
                recoveredDraft = true;
                suppressDirtyTracking = true;
                sketchEditor.setText(recovery.getString("source", sketchEditor.getText().toString()));
                suppressDirtyTracking = false;
            }
        }
        updateFileName();
        updateLineNumbers();

        sketchEditor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateLineNumbers();
                if (!suppressDirtyTracking) {
                    dirty = true;
                    updateFileName();
                    persistRecoveryDraft();
                }
            }
            @Override public void afterTextChanged(Editable s) {
                if (!applyingAutoIndent && !suppressDirtyTracking && s.length() > 0) {
                    int cursor = sketchEditor.getSelectionStart();
                    if (cursor > 0 && cursor == sketchEditor.getSelectionEnd()
                            && s.charAt(cursor - 1) == '\n') {
                        int previousLineEnd = cursor - 1;
                        int previousLineStart = previousLineEnd - 1;
                        while (previousLineStart >= 0 && s.charAt(previousLineStart) != '\n') {
                            previousLineStart--;
                        }
                        previousLineStart++;
                        int indentEnd = previousLineStart;
                        while (indentEnd < previousLineEnd
                                && (s.charAt(indentEnd) == ' ' || s.charAt(indentEnd) == '\t')) {
                            indentEnd++;
                        }
                        String indent = s.subSequence(previousLineStart, indentEnd).toString();
                        String previousLine = s.subSequence(indentEnd, previousLineEnd).toString().trim();
                        if (previousLine.endsWith("{")) indent += "    ";
                        if (!indent.isEmpty()) {
                            applyingAutoIndent = true;
                            s.insert(cursor, indent);
                            sketchEditor.setSelection(cursor + indent.length());
                            applyingAutoIndent = false;
                        }
                    }
                }
                if (!applyingSyntaxHighlighting) applySyntaxHighlighting(s);
            }
        });
        sketchEditor.setOnScrollChangeListener((view, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (lineNumbers != null) lineNumbers.scrollTo(0, scrollY);
        });
        applySyntaxHighlighting(sketchEditor.getText());

        status = new TextView(this);
        status.setText(recoveredDraft
                ? "Recovered an unsaved draft. Save it to keep your changes."
                : "Ready · Open/save enabled · Compiler integration pending");
        status.setTextColor(0xFFB8C7D1);
        status.setTextSize(12);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        root.addView(status, statusParams);

        setContentView(root);
        root.post(() -> {
            if (!getSharedPreferences("ap_ide_setup", MODE_PRIVATE)
                    .getBoolean("setup_reviewed", false)) {
                showFirstRunSetup();
            } else {
                checkStorageAccessAtStartup();
                checkRootAccessAtStartup();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString("source", sketchEditor.getText().toString());
        outState.putString("fileName", currentFileName);
        outState.putBoolean("dirty", dirty);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onBackPressed() {
        confirmDiscardIfNeeded(() -> {
            clearRecoveryDraft();
            dirty = false;
            finish();
        });
    }

    private void confirmDiscardIfNeeded(Runnable action) {
        if (!dirty) {
            action.run();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Unsaved changes")
                .setMessage("This sketch has unsaved changes. Continue and discard them?")
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .setPositiveButton("Discard", (dialog, which) -> action.run())
                .show();
    }

    private void promptNewSketch() {
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setText("sketch");
        nameInput.setSelection(nameInput.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("New Arduino sketch")
                .setMessage("Choose a sketch filename. The .ino extension is added automatically.")
                .setView(nameInput)
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .setPositiveButton("Create", (dialog, which) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.endsWith(".ino") || name.endsWith(".INO")) {
                        name = name.substring(0, name.length() - 4);
                    }
                    name = name.replaceAll("[^A-Za-z0-9_-]", "_");
                    if (name.isEmpty()) name = "sketch";
                    currentFileName = name + ".ino";
                    String template = "void setup() {\n"
                            + "  // Configure pins and peripherals here.\n"
                            + "}\n\n"
                            + "void loop() {\n"
                            + "  // Add your main program here.\n"
                            + "}\n";
                    suppressDirtyTracking = true;
                    sketchEditor.setText(template);
                    sketchEditor.setSelection(0);
                    suppressDirtyTracking = false;
                    dirty = true;
                    updateFileName();
                    updateLineNumbers();
                    applySyntaxHighlighting(sketchEditor.getText());
                    persistRecoveryDraft();
                    status.setText("New sketch created in memory. Save it to choose its location.");
                })
                .show();
    }

    private void openSketchPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"text/plain", "text/x-c++src", "application/octet-stream"});
        startActivityForResult(intent, REQUEST_OPEN_SKETCH);
    }

    private void saveSketch() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        String suggestedName = currentFileName == null || currentFileName.trim().isEmpty()
                ? "sketch.ino" : currentFileName;
        intent.putExtra(Intent.EXTRA_TITLE, suggestedName);
        startActivityForResult(intent, REQUEST_SAVE_SKETCH);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OPEN_SKETCH && requestCode != REQUEST_SAVE_SKETCH) return;
        if (resultCode != RESULT_OK) {
            status.setText(requestCode == REQUEST_OPEN_SKETCH ? "Open cancelled." : "Save cancelled.");
            return;
        }
        if (data == null || data.getData() == null) {
            reportFileError(requestCode, "The document picker returned no file.");
            return;
        }

        Uri uri = data.getData();
        try {
            if (requestCode == REQUEST_OPEN_SKETCH) {
                // Read the complete document before changing editor state. A read failure
                // therefore leaves the current sketch and its recovery draft untouched.
                StringBuilder text = new StringBuilder();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("Could not open selected file");
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        char[] buffer = new char[4096];
                        int count;
                        while ((count = reader.read(buffer)) != -1) text.append(buffer, 0, count);
                    }
                }

                String openedName = displayName(uri);
                suppressDirtyTracking = true;
                try {
                    sketchEditor.setText(text.toString());
                } finally {
                    suppressDirtyTracking = false;
                }
                currentFileName = openedName;
                dirty = false;
                clearRecoveryDraft();
                updateFileName();
                updateLineNumbers();
                status.setText("Opened " + currentFileName);
            } else {
                String savedName = displayName(uri);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IllegalStateException("Could not open destination");
                    out.write(sketchEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
                currentFileName = savedName;
                dirty = false;
                clearRecoveryDraft();
                updateFileName();
                status.setText("Saved " + currentFileName);
            }
        } catch (Exception e) {
            reportFileError(requestCode, e.getMessage());
        }
    }

    /** Keep the editor state recoverable and show a useful error even when the provider
     * supplies an exception without a message. */
    private void reportFileError(int requestCode, String detail) {
        suppressDirtyTracking = false;
        if (detail == null || detail.trim().isEmpty()) {
            detail = "The storage provider did not give more details.";
        }
        updateFileName();
        persistRecoveryDraft();
        String action = requestCode == REQUEST_OPEN_SKETCH ? "open" : "save";
        status.setText("Could not " + action + " file: " + detail
                + (dirty ? " Unsaved changes are still in the editor." : ""));
    }

    /** Persist the working draft so an OS-killed process can recover unsaved edits. */
    private void persistRecoveryDraft() {
        if (sketchEditor == null || suppressDirtyTracking) return;
        getSharedPreferences(RECOVERY_PREFS, MODE_PRIVATE).edit()
                .putString("source", sketchEditor.getText().toString())
                .putString("fileName", currentFileName)
                .putBoolean("dirty", dirty)
                .apply();
    }

    /** Remove recovery data only after a file was opened or successfully saved. */
    private void clearRecoveryDraft() {
        getSharedPreferences(RECOVERY_PREFS, MODE_PRIVATE).edit().clear().apply();
        recoveredDraft = false;
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            }
        } catch (Exception ignored) { }
        String segment = uri.getLastPathSegment();
        return segment == null ? "sketch.ino" : segment;
    }

    private void updateFileName() {
        if (fileNameView != null) {
            fileNameView.setText(currentFileName + (dirty ? "  •  unsaved" : ""));
        }
    }

    private void updateLineNumbers() {
        if (lineNumbers == null || sketchEditor == null) return;
        int count = 1;
        String source = sketchEditor.getText().toString();
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) == '\n') count++;
        }
        StringBuilder numbers = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            if (i > 1) numbers.append('\n');
            numbers.append(i);
        }
        lineNumbers.setText(numbers.toString());
    }

    /** Lightweight C/C++ token coloring for Arduino sketches; not a parser. */
    private void applySyntaxHighlighting(Editable text) {
        applyingSyntaxHighlighting = true;
        ForegroundColorSpan[] existing = text.getSpans(0, text.length(), ForegroundColorSpan.class);
        for (ForegroundColorSpan span : existing) text.removeSpan(span);

        String source = text.toString();
        // Default source color is restored before applying token colors.
        text.setSpan(new ForegroundColorSpan(0xFFE6EDF3), 0, text.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        colorMatches(text, source,
                "\\b(void|bool|char|short|int|long|float|double|unsigned|const|static|return|if|else|for|while|do|switch|case|break|continue|true|false|nullptr)\\b",
                0xFF80CBC4);
        colorMatches(text, source,
                "\\b(setup|loop|pinMode|digitalWrite|digitalRead|analogRead|analogWrite|delay|millis|micros|Serial|HIGH|LOW|INPUT|OUTPUT|INPUT_PULLUP|LED_BUILTIN)\\b",
                0xFF82AAFF);
        colorMatches(text, source, "\\b[0-9]+(\\.[0-9]+)?([uUlLfF]*)\\b", 0xFFFFCB6B);
        colorMatches(text, source, "\\\"([^\\\"\\\\]|\\\\.)*\\\"|'([^'\\\\]|\\\\.)*'", 0xFFC3E88D);
        colorMatches(text, source, "//[^\\n]*|/\\*[\\s\\S]*?\\*/", 0xFF7F8C98);
        applyingSyntaxHighlighting = false;
    }

    private void colorMatches(Editable text, String source, String regex, int color) {
        Matcher matcher = Pattern.compile(regex).matcher(source);
        while (matcher.find()) {
            text.setSpan(new ForegroundColorSpan(color), matcher.start(), matcher.end(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /** Finds the matching brace near the cursor, ignoring braces in strings and comments. */
    private void findMatchingBrace() {
        String source = sketchEditor.getText().toString();
        int cursor = sketchEditor.getSelectionStart();
        int brace = -1;
        if (cursor < source.length() && isBrace(source.charAt(cursor))) brace = cursor;
        else if (cursor > 0 && isBrace(source.charAt(cursor - 1))) brace = cursor - 1;
        if (brace < 0) {
            status.setText("Place the cursor next to an opening or closing brace.");
            return;
        }

        boolean[] code = codeCharacterMask(source);
        if (!code[brace]) {
            status.setText("The selected brace is inside a string or comment.");
            return;
        }
        char target = source.charAt(brace);
        int direction = target == '{' ? 1 : -1;
        int depth = 0;
        for (int i = brace; i >= 0 && i < source.length(); i += direction) {
            if (!code[i]) continue;
            char ch = source.charAt(i);
            if (ch == '{') depth += direction;
            else if (ch == '}') depth -= direction;
            if (depth == 0) {
                sketchEditor.requestFocus();
                sketchEditor.setSelection(i);
                status.setText("Matching brace found at character " + (i + 1) + ".");
                return;
            }
        }
        status.setText("No matching brace found.");
    }

    private boolean isBrace(char c) {
        return c == '{' || c == '}';
    }

    /** Marks source characters that are outside C/C++ strings, character literals, and comments. */
    private boolean[] codeCharacterMask(String source) {
        boolean[] code = new boolean[source.length()];
        final int NORMAL = 0, STRING = 1, CHARACTER = 2, LINE_COMMENT = 3, BLOCK_COMMENT = 4;
        int state = NORMAL;
        boolean escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (state == NORMAL) {
                if (ch == '/' && next == '/') { state = LINE_COMMENT; i++; continue; }
                if (ch == '/' && next == '*') { state = BLOCK_COMMENT; i++; continue; }
                if (ch == '"') { state = STRING; escaped = false; continue; }
                if (ch == '\'') { state = CHARACTER; escaped = false; continue; }
                code[i] = true;
            } else if (state == STRING || state == CHARACTER) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if ((state == STRING && ch == '"') || (state == CHARACTER && ch == '\'')) state = NORMAL;
            } else if (state == LINE_COMMENT) {
                if (ch == '\n') state = NORMAL;
            } else if (state == BLOCK_COMMENT && ch == '*' && next == '/') {
                state = NORMAL;
                i++;
            }
        }
        return code;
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
                else if (c == 92) escaped = true;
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

    /** Edit and persist one additional Arduino package-index URL per line. */
    private void updateModeLabel() {
        if (modeView == null) return;
        String mode = RootModeStore.isRootMode(this) ? "Root (advanced)" : "Non-root";
        String rootState = RootAccessChecker.hasRootIndicator()
                ? "Root indicator detected; authorization not verified."
                : "No common root indicator detected; root access not verified.";
        modeView.setText("Mode: " + mode + "\n" + rootState);
    }

    private void testRootAuthorization(Button testButton) {
        if (!RootModeStore.isRootMode(this)) {
            status.setText("Select Root (advanced) mode before testing root authorization.");
            return;
        }
        if (activeRootCheck != null) return;
        RootCommandRunner.Session session = new RootCommandRunner.Session();
        activeRootCheck = session;
        testButton.setText("Cancel root test");
        status.setText("Requesting root authorization for a fixed identity check. Tap Cancel root test to stop the child process.");
        Thread worker = new Thread(() -> {
            RootCommandRunner.Result result = session.runIdentityCheck();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (activeRootCheck == session) activeRootCheck = null;
                testButton.setText("Test root authorization");
                status.setText(result.success
                        ? "Root authorization confirmed: " + result.output
                        : "Root authorization test: " + result.message);
                updateModeLabel();
            });
        }, "AP-IDE-root-check");
        worker.start();
    }

    private Button createToolbarButton(String symbol, String description) {
        Button button = new Button(this);
        button.setText(symbol);
        button.setContentDescription(description);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setTextSize(20);
        return button;
    }

    private LinearLayout.LayoutParams squareButtonParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(40), dp(40));
        params.leftMargin = dp(2);
        params.rightMargin = dp(2);
        return params;
    }

    private void onCompileButton() {
        new AlertDialog.Builder(this)
                .setTitle("Compile sketch")
                .setMessage("The Compile button is in place, but the Arduino compiler and selected board core are not integrated yet. Use Check sketch in the menu for a basic source sanity check; it is not a compilation.")
                .setPositiveButton("Close", (d, w) -> { })
                .show();
        status.setText("Compile unavailable: compiler and board core integration are pending.");
    }

    private void onFlashButton() {
        new AlertDialog.Builder(this)
                .setTitle("Flash board")
                .setMessage("Firmware upload is not implemented yet. AP-IDE still needs a supported board/core, a compiled firmware artifact, USB/OTG device discovery, and the board-specific upload protocol.")
                .setPositiveButton("Close", (d, w) -> { })
                .show();
        status.setText("Flash unavailable: board upload and USB/OTG support are pending.");
    }

    private void onSerialMonitorButton() {
        new AlertDialog.Builder(this)
                .setTitle("Serial monitor")
                .setMessage("The serial monitor interface is reserved here, but USB serial connection, baud-rate selection, receive display, and transmit controls are not implemented yet.")
                .setPositiveButton("Close", (d, w) -> { })
                .show();
        status.setText("Serial monitor unavailable: USB serial support is pending.");
    }

    private void showOverflowMenu(Button anchor) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 1, "New sketch");
        menu.getMenu().add(0, 2, 2, "Open sketch");
        menu.getMenu().add(0, 3, 3, "Save sketch");
        menu.getMenu().add(0, 4, 4, "Match brace");
        menu.getMenu().add(0, 5, 5, "Check sketch");
        menu.getMenu().add(0, 6, 6, "Execution mode");
        menu.getMenu().add(0, 7, 7, "Test root authorization");
        menu.getMenu().add(0, 8, 8, "Board Manager URLs");
        menu.getMenu().add(0, 9, 9, "Refresh package indexes");
        menu.getMenu().add(0, 10, 10, "Permissions & first-run setup");
        menu.getMenu().add(0, 11, 11, "Go to line");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    confirmDiscardIfNeeded(this::promptNewSketch);
                    return true;
                case 2:
                    confirmDiscardIfNeeded(this::openSketchPicker);
                    return true;
                case 3:
                    saveSketch();
                    return true;
                case 4:
                    findMatchingBrace();
                    return true;
                case 5:
                    checkSketch();
                    return true;
                case 6:
                    showExecutionModeDialog();
                    return true;
                case 7:
                    if (activeRootCheck != null) {
                        activeRootCheck.cancel();
                    } else {
                        Button rootAction = new Button(this);
                        testRootAuthorization(rootAction);
                    }
                    return true;
                case 8:
                    showBoardManagerUrls();
                    return true;
                case 9:
                    Button refreshAction = new Button(this);
                    refreshPackageIndexes(refreshAction);
                    return true;
                case 10:
                    showFirstRunSetup();
                    return true;
                case 11:
                    showGoToLineDialog();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void showFirstRunSetup() {
        final int[] selectedMode = {
                RootModeStore.isRootMode(this) ? 1 : 0
        };
        String[] modes = {"Non-root (recommended)", "Root (advanced)"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Welcome to AP-IDE — initial setup")
                .setMessage("Choose how AP-IDE should run before you start.\n\n"
                        + "ANDROID ACCESS\n"
                        + "• Internet: used to refresh Arduino Boards Manager indexes (normal install-time permission).\n"
                        + "• Sketch files: Android's document picker asks you to choose each file; no broad storage permission is needed.\n"
                        + "• USB/OTG: not implemented yet; device access will be requested when USB support is added.\n"
                        + "• Camera, microphone, contacts and location: not requested by this build.\n\n"
                        + "ROOT ACCESS\n"
                        + "Non-root mode is recommended and does not require root. Root mode is optional and advanced; selecting it does not grant root automatically. A root-only test will ask for authorization only when you explicitly run it.\n\n"
                        + "You can change these choices later from the top-right menu. Android controls system permission prompts, so AP-IDE cannot grant every permission in one install dialog.")
                .setSingleChoiceItems(modes, selectedMode[0],
                        (choiceDialog, which) -> selectedMode[0] = which)
                .setNeutralButton("Board Manager URLs", null)
                .setNegativeButton("Exit setup", (choiceDialog, which) -> {
                    // Keep the first-run setup pending so it appears again next launch.
                })
                .setPositiveButton("Continue", null)
                .create();

        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                dialog.dismiss();
                showBoardManagerUrls();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (selectedMode[0] == 0) {
                    RootModeStore.setRootMode(this, false);
                    finishFirstRunSetup(dialog, "Non-root mode selected. No root commands are run.");
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Enable advanced root mode?")
                        .setMessage("Root mode is optional and can affect device security and data. This build does not silently elevate commands. Root authorization is not verified by selecting this option; the explicit root test is separate.")
                        .setNegativeButton("Go back", (warning, which) -> { })
                        .setPositiveButton("Enable root mode", (warning, which) -> {
                            RootModeStore.setRootMode(this, true);
                            finishFirstRunSetup(dialog,
                                    "Root mode selected. Root authorization is not yet verified.");
                        })
                        .show();
            });
        });
        dialog.show();
    }

    private void finishFirstRunSetup(AlertDialog dialog, String message) {
        getSharedPreferences("ap_ide_setup", MODE_PRIVATE)
                .edit().putBoolean("setup_reviewed", true).apply();
        if (status != null) status.setText(message);
        updateModeLabel();
        dialog.dismiss();
        checkStorageAccessAtStartup();
        checkRootAccessAtStartup();
    }

    /** Check storage access on launch. Android 11+ uses a dedicated system Settings screen. */
    private void checkStorageAccessAtStartup() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            if (!android.os.Environment.isExternalStorageManager()) {
                new AlertDialog.Builder(this)
                        .setTitle("Storage access")
                        .setMessage("AP-IDE can use Android's document picker without broad storage access. To let the IDE browse and manage shared storage directly, Android requires you to enable 'Allow access to manage all files' in system settings. This is optional for opening and saving individual sketches.")
                        .setNegativeButton("Use document picker", (d, w) ->
                                status.setText("Storage: document picker access only."))
                        .setPositiveButton("Open storage settings", (d, w) -> {
                            try {
                                Intent intent = new Intent(
                                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:" + getPackageName()));
                                startActivity(intent);
                            } catch (Exception e) {
                                Intent intent = new Intent(
                                        android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                                startActivity(intent);
                            }
                        })
                        .show();
            } else {
                status.setText("Storage access: shared storage access granted.");
            }
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M
                && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 201);
        }
    }

    /** Check real root authorization on launch when advanced root mode is selected. */
    private void checkRootAccessAtStartup() {
        if (!RootModeStore.isRootMode(this)) {
            boolean indicator = RootAccessChecker.hasRootIndicator();
            status.setText(indicator
                    ? "Startup root check: root indicator detected; authorization not tested in non-root mode."
                    : "Startup root check: no common root indicator detected; authorization not tested in non-root mode.");
            updateModeLabel();
            return;
        }
        if (activeRootCheck != null) return;
        RootCommandRunner.Session session = new RootCommandRunner.Session();
        activeRootCheck = session;
        status.setText("Startup root check: waiting for the root manager authorization prompt...");
        Thread worker = new Thread(() -> {
            RootCommandRunner.Result result = session.runIdentityCheck();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (activeRootCheck == session) activeRootCheck = null;
                status.setText(result.success
                        ? "Startup root check passed: " + result.output
                        : "Startup root check failed: " + result.message);
                updateModeLabel();
            });
        }, "AP-IDE-startup-root-check");
        worker.start();
    }

    private void showExecutionModeDialog() {
        boolean rootSelected = RootModeStore.isRootMode(this);
        String[] choices = {"Non-root (recommended)", "Root (advanced)"};
        new AlertDialog.Builder(this)
                .setTitle("Choose execution mode")
                .setSingleChoiceItems(choices, rootSelected ? 1 : 0, (dialog, which) -> {
                    if (which == 0) {
                        RootModeStore.setRootMode(this, false);
                        updateModeLabel();
                        status.setText("Non-root mode selected. No root commands are executed.");
                        dialog.dismiss();
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Enable advanced root mode?")
                                .setMessage("Root mode only enables future opt-in root-assisted features. This build does not execute root commands, and a detected root indicator does not prove that authorization works. Root access can affect device security and data.")
                                .setNegativeButton("Cancel", (warning, ignored) -> { })
                                .setPositiveButton("Enable mode", (warning, ignored) -> {
                                    RootModeStore.setRootMode(this, true);
                                    updateModeLabel();
                                    status.setText("Root mode selected. Root access is not verified; no root commands are executed.");
                                    dialog.dismiss();
                                })
                                .show();
                    }
                })
                .setNegativeButton("Close", (dialog, which) -> dialog.dismiss())
                .show();
    }

    /** Navigate the editor cursor to a one-based source line. */
    private void showGoToLineDialog() {
        String source = sketchEditor.getText().toString();
        int lineCount = source.split("\\n", -1).length;
        EditText lineInput = new EditText(this);
        lineInput.setSingleLine(true);
        lineInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        lineInput.setHint("1–" + lineCount);
        lineInput.setText("1");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Go to line")
                .setMessage("Enter a line number from 1 to " + lineCount + ".")
                .setView(lineInput)
                .setNegativeButton("Cancel", (d, which) -> { })
                .setPositiveButton("Go", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String value = lineInput.getText().toString().trim();
                    int requestedLine;
                    try {
                        requestedLine = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        status.setText("Enter a valid line number.");
                        return;
                    }
                    if (requestedLine < 1 || requestedLine > lineCount) {
                        status.setText("Line must be between 1 and " + lineCount + ".");
                        return;
                    }
                    int offset = 0;
                    for (int line = 1; line < requestedLine; line++) {
                        int newline = source.indexOf('\n', offset);
                        if (newline < 0) break;
                        offset = newline + 1;
                    }
                    sketchEditor.requestFocus();
                    sketchEditor.setSelection(Math.min(offset, sketchEditor.length()));
                    status.setText("Cursor moved to line " + requestedLine + " of " + lineCount + ".");
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private void showBoardManagerUrls() {
        EditText input = new EditText(this);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(4);
        input.setMaxLines(10);
        input.setSingleLine(false);
        input.setHint("https://example.com/package_index.json");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        StringBuilder existing = new StringBuilder();
        for (String url : BoardManagerUrlStore.load(this)) {
            if (existing.length() > 0) existing.append('\n');
            existing.append(url);
        }
        input.setText(existing.toString());

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Additional Boards Manager URLs")
                .setMessage("Enter one package-index URL per line. Use complete HTTP or HTTPS URLs.")
                .setView(input)
                .setNegativeButton("Cancel", (d, which) -> { })
                .setNeutralButton("Clear all", null)
                .setPositiveButton("Save", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> input.setText(""));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String error = BoardManagerUrlStore.save(this, input.getText().toString());
                if (error != null) {
                    status.setText(error);
                    return;
                }
                status.setText("Board Manager URLs saved.");
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    /** Download indexes on a worker thread; never block Android's UI thread. */
    private void refreshPackageIndexes(Button refreshButton) {
        List<String> urls = BoardManagerUrlStore.load(this);
        if (urls.isEmpty()) {
            status.setText("Add at least one package-index URL first.");
            showBoardManagerUrls();
            return;
        }
        refreshButton.setEnabled(false);
        status.setText("Refreshing " + urls.size() + " package index(es)...");
        Thread worker = new Thread(() -> {
            List<String> documents = new java.util.ArrayList<>();
            StringBuilder failures = new StringBuilder();
            for (String url : urls) {
                try {
                    documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                } catch (Exception e) {
                    if (failures.length() > 0) failures.append("\n\n");
                    String detail = e.getMessage();
                    failures.append(url).append("\nFAILED: ")
                            .append(detail == null || detail.trim().isEmpty()
                                    ? e.getClass().getSimpleName() : detail);
                }
            }
            String report;
            try {
                report = documents.isEmpty()
                        ? "No package indexes could be loaded."
                        : ArduinoPackageCatalog.mergeAndSummarize(documents);
            } catch (Exception e) {
                report = "Catalogue merge failed: " + (e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage());
            }
            if (failures.length() > 0) {
                report += "\n\nIndex errors\n" + failures;
            }
            final String finalReport = report;
            final int successCount = documents.size();
            new Handler(Looper.getMainLooper()).post(() -> {
                refreshButton.setEnabled(true);
                status.setText("Package indexes: " + successCount + " of "
                        + urls.size() + " loaded. No cores installed.");
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Merged board package catalogue")
                        .setMessage(finalReport)
                        .setPositiveButton("Close", (dialog, which) -> { })
                        .show();
            });
        }, "AP-IDE-package-index-refresh");
        worker.start();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
