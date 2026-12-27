package org.airysdark.apide;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.Spannable;
import android.text.style.ForegroundColorSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.io.File;
import java.io.FileOutputStream;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** AP-IDE editor prototype with Android document-picker support. */
public final class MainActivity extends Activity {
    private static final int REQUEST_OPEN_SKETCH = 101;
    private static final int REQUEST_SAVE_SKETCH = 102;
    private static final int REQUEST_NEW_FILE_FOLDER = 103;
    private static final int REQUEST_EXPORT_MANIFEST = 104;
    private static final int REQUEST_OPEN_HEX = 105;
    private static final String ACTION_USB_PERMISSION = "org.airysdark.apide.USB_PERMISSION";
    private boolean usbPermissionReceiverRegistered;
    private final BroadcastReceiver usbPermissionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!ACTION_USB_PERMISSION.equals(intent.getAction())) return;
            boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
            status.setText(granted
                    ? "USB permission granted. Select the device again to continue."
                    : "USB permission denied by Android.");
            if (granted) {
                if (pendingUploadImage != null && pendingUploadDevice != null) {
                    startUploadToDevice(pendingUploadDevice);
                } else {
                    showUsbSerialDevices();
                }
            }
        }
    };

    private EditText sketchEditor;
    private TextView status;
    private TextView fileNameView;
    private TextView lineNumbers;
    private TextView modeView;
    private RootCommandRunner.Session activeRootCheck;
    private String currentFileName = "Untitled.ino";
    private String pendingManifestExportJson;
    private IntelHexParser.Image pendingUploadImage;
    private UsbDevice pendingUploadDevice;
    private LinearLayout tabStrip;
    private final java.util.List<FileTab> openTabs = new java.util.ArrayList<>();
    private int activeTabIndex = -1;
    private static final class FileTab {
        String name, source, uri; boolean dirty;
        int selectionStart, selectionEnd;
        final EditorHistory history = new EditorHistory();
        FileTab(String n, String s, String u, boolean d) { name=n; source=s; uri=u; dirty=d; }
    }
    private boolean dirty = false;
    private boolean suppressDirtyTracking = false;
    private boolean applyingAutoIndent = false;
    private boolean applyingSyntaxHighlighting = false;
    private boolean recoveredDraft = false;
    private static final String RECOVERY_PREFS = "ap_ide_recovery";
    private static final String FILE_PREFS = "ap_ide_files";
    private static final String LAST_SAVE_URI = "last_save_uri";
    private static final String SKETCH_FOLDER_URI = "sketch_folder_uri";
    private static final String PENDING_NEW_FILE_NAME = "pending_new_file_name";
    private static final String OPEN_TABS_JSON = "open_tabs_json";
    private static final String ACTIVE_TAB_INDEX = "active_tab_index";

    @Override
    protected void onDestroy() {
        RootCommandRunner.Session session = activeRootCheck;
        if (session != null) session.cancel();
        activeRootCheck = null;
        if (usbPermissionReceiverRegistered) {
            unregisterReceiver(usbPermissionReceiver);
            usbPermissionReceiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        IntentFilter usbPermissionFilter = new IntentFilter(ACTION_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbPermissionReceiver, usbPermissionFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbPermissionReceiver, usbPermissionFilter);
        }
        usbPermissionReceiverRegistered = true;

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

        Button saveButton = createToolbarButton("💾", "Save sketch");
        saveButton.setOnClickListener(v -> saveSketch());
        topBar.addView(saveButton, squareButtonParams());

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
        LinearLayout fileHeader = new LinearLayout(this);
        fileHeader.setOrientation(LinearLayout.HORIZONTAL);
        fileHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fileNameParams = new LinearLayout.LayoutParams(-2, -2);
        fileNameParams.rightMargin = dp(8);
        fileHeader.addView(fileNameView, fileNameParams);
        HorizontalScrollView tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabStrip = new LinearLayout(this);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabsScroll.addView(tabStrip, new HorizontalScrollView.LayoutParams(-2, -2));
        fileHeader.addView(tabsScroll, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams fileHeaderParams = new LinearLayout.LayoutParams(-1, -2);
        fileHeaderParams.bottomMargin = dp(6);
        root.addView(fileHeader, fileHeaderParams);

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

        // Restore the whole tab set even when Android recreates the Activity or a crash
        // draft is present. The instance/recovery source is newer than the last tab snapshot,
        // so merge it into the restored active tab rather than throwing away sibling tabs.
        boolean mergeEditorState = savedInstanceState != null || recoveredDraft;
        restoreOpenTabs();
        if (openTabs.isEmpty()) {
            String initialUri = getSharedPreferences(FILE_PREFS, MODE_PRIVATE).getString(LAST_SAVE_URI, null);
            openTabs.add(new FileTab(currentFileName, sketchEditor.getText().toString(),
                    initialUri == null || initialUri.isEmpty() ? null : initialUri, dirty));
            activeTabIndex = 0;
        } else {
            if (activeTabIndex < 0 || activeTabIndex >= openTabs.size()) activeTabIndex = 0;
            FileTab active = openTabs.get(activeTabIndex);
            if (mergeEditorState) {
                active.name = currentFileName;
                active.source = sketchEditor.getText().toString();
                active.dirty = dirty;
            } else {
                currentFileName = active.name;
                dirty = active.dirty;
                suppressDirtyTracking = true;
                sketchEditor.setText(active.source);
                suppressDirtyTracking = false;
            }
            getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                    .putString(LAST_SAVE_URI, active.uri == null ? "" : active.uri).apply();
        }
        updateFileName();
        updateLineNumbers();
        persistOpenTabs();
        renderTabs();

        sketchEditor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (suppressDirtyTracking || s == null) return;
                FileTab tab = getActiveTab();
                if (tab == null) return;
                tab.history.recordBeforeEdit(s.toString());
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateLineNumbers();
                if (!suppressDirtyTracking) {
                    dirty = true;
                    syncActiveTab();
                    updateFileName();
                    persistRecoveryDraft();
                    persistOpenTabs();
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

    /** Keyboard shortcuts for hardware keyboards and desktop-mode use. */
    @Override
    public boolean onKeyShortcut(int keyCode, android.view.KeyEvent event) {
        if (event != null && event.isCtrlPressed()) {
            switch (keyCode) {
                case android.view.KeyEvent.KEYCODE_S:
                    saveSketch();
                    return true;
                case android.view.KeyEvent.KEYCODE_Z:
                    if (event.isShiftPressed()) {
                        applyEditorHistory(false);
                    } else {
                        applyEditorHistory(true);
                    }
                    return true;
                case android.view.KeyEvent.KEYCODE_Y:
                    applyEditorHistory(false);
                    return true;
                case android.view.KeyEvent.KEYCODE_F:
                    showSearchReplaceDialog();
                    return true;
                case android.view.KeyEvent.KEYCODE_G:
                    showGoToLineDialog();
                    return true;
                case android.view.KeyEvent.KEYCODE_SLASH:
                    toggleLineComment();
                    return true;
                default:
                    break;
            }
        }
        return super.onKeyShortcut(keyCode, event);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString("source", sketchEditor.getText().toString());
        outState.putString("fileName", currentFileName);
        outState.putBoolean("dirty", dirty);
        syncActiveTab();
        persistOpenTabs();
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

    /** Create a companion source/header file in the selected sketch folder. */
    private void promptNewCompanionFile() {
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setHint("test.h or test.cpp");
        nameInput.setText("test.h");
        nameInput.setSelection(nameInput.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("New file in sketch")
                .setMessage("Enter a filename ending in .h, .hpp, .c, .cc, .cpp, .cxx, or .ino. The file will be created in your selected sketch folder.")
                .setView(nameInput)
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .setPositiveButton("Create", (dialog, which) -> {
                    String name = nameInput.getText().toString().trim();
                    if (!name.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]*\\.(?i:ino|h|hpp|c|cc|cpp|cxx)")
                            || name.contains("..") || name.endsWith(".")) {
                        status.setText("Invalid filename. Use a simple name such as test.h or test.cpp.");
                        return;
                    }
                    getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                            .putString(PENDING_NEW_FILE_NAME, name).apply();
                    String folder = getSharedPreferences(FILE_PREFS, MODE_PRIVATE)
                            .getString(SKETCH_FOLDER_URI, null);
                    if (folder != null && !folder.isEmpty()) {
                        try {
                            createCompanionFile(Uri.parse(folder), name);
                            return;
                        } catch (Exception staleFolder) {
                            getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                                    .remove(SKETCH_FOLDER_URI).apply();
                        }
                    }
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(intent, REQUEST_NEW_FILE_FOLDER);
                })
                .show();
    }

    private void createCompanionFile(Uri folderUri, String name) throws Exception {
        name = SketchFileNaming.normalize(name, "sketch.ino");
        Uri parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
                folderUri, DocumentsContract.getTreeDocumentId(folderUri));
        Uri fileUri = DocumentsContract.createDocument(
                getContentResolver(), parentDocumentUri, "text/plain", name);
        if (fileUri == null) throw new IllegalStateException("The selected folder did not create the file.");
        String starter = "";
        if (name.endsWith(".h") || name.endsWith(".hpp")) {
            String guard = name.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
            starter = "#ifndef " + guard + "\n#define " + guard + "\n\n\n#endif // " + guard + "\n";
        } else if (name.endsWith(".cpp") || name.endsWith(".cc") || name.endsWith(".cxx")) {
            starter = "// " + name + "\n\n";
        } else if (name.endsWith(".c")) {
            starter = "/* " + name + " */\n\n";
        }
        try (OutputStream out = getContentResolver().openOutputStream(fileUri, "wt")) {
            if (out == null) throw new IllegalStateException("Could not open the new file for writing.");
            out.write(starter.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        suppressDirtyTracking = true;
        try {
            sketchEditor.setText(starter);
            sketchEditor.setSelection(0);
        } finally {
            suppressDirtyTracking = false;
        }
        currentFileName = name;
        dirty = false;
        recoveredDraft = false;
        addOrSelectTab(name, starter, fileUri.toString());
        clearRecoveryDraft();
        getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                .putString(LAST_SAVE_URI, fileUri.toString()).apply();
        updateFileName();
        updateLineNumbers();
        applySyntaxHighlighting(sketchEditor.getText());
        status.setText("Created " + name + " in the selected sketch folder. Save writes back to this file.");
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
        currentFileName = SketchFileNaming.normalize(currentFileName, "sketch.ino");
        android.content.SharedPreferences files = getSharedPreferences(FILE_PREFS, MODE_PRIVATE);
        String savedUri = files.getString(LAST_SAVE_URI, null);
        if (savedUri != null && !savedUri.isEmpty()) {
            try {
                Uri targetUri = normalizeSourceUri(Uri.parse(savedUri));
                saveDocument(targetUri);
                files.edit().putString(LAST_SAVE_URI, targetUri.toString()).apply();
                currentFileName = SketchFileNaming.normalize(displayName(targetUri), currentFileName);
                dirty = false;
                syncActiveTab();
                clearRecoveryDraft();
                updateFileName();
                renderTabs();
                status.setText("Saved " + currentFileName);
                return;
            } catch (Exception writeFailure) {
                // A provider may revoke persisted access or become unavailable. Forget the
                // stale target so later saves do not repeatedly fail against the same URI.
                files.edit().remove(LAST_SAVE_URI).apply();
                status.setText("Previous save location unavailable. Choose a location again.");
            }
        }
        if (trySaveToDefaultSketchFolder()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !android.os.Environment.isExternalStorageManager()) {
            status.setText("Enable 'Allow access to manage all files' for automatic saving to /AP-IDE/Skitch. Opening the document picker instead.");
        }
        openSavePicker();
    }

    private boolean trySaveToDefaultSketchFolder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !android.os.Environment.isExternalStorageManager()) return false;
        File folder = new File(android.os.Environment.getExternalStorageDirectory(),
                "AP-IDE/Skitch");
        try {
            if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
                status.setText("Could not create " + folder.getAbsolutePath());
                return false;
            }
            File target = new File(folder, SketchFileNaming.normalize(currentFileName, "sketch.ino"));
            try (OutputStream out = new FileOutputStream(target, false)) {
                out.write(sketchEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            currentFileName = target.getName();
            getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                    .remove(LAST_SAVE_URI).putString("last_save_path", target.getAbsolutePath()).apply();
            dirty = false;
            syncActiveTab();
            clearRecoveryDraft();
            updateFileName();
            renderTabs();
            status.setText("Saved " + target.getAbsolutePath());
            return true;
        } catch (Exception e) {
            status.setText("Automatic save failed: " + (e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage()));
            return false;
        }
    }

    private void openSavePicker() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        String suggestedName = SketchFileNaming.normalize(currentFileName, "sketch.ino");
        intent.putExtra(Intent.EXTRA_TITLE, suggestedName);
        startActivityForResult(intent, REQUEST_SAVE_SKETCH);
    }

    private Uri normalizeSourceUri(Uri uri) throws Exception {
        String existingName = displayName(uri);
        String normalizedName = SketchFileNaming.normalize(existingName, currentFileName);
        if (existingName.equals(normalizedName)) return uri;
        Uri renamed = DocumentsContract.renameDocument(getContentResolver(), uri, normalizedName);
        if (renamed == null) {
            throw new IllegalStateException("The selected storage provider cannot rename this file to "
                    + normalizedName + ". Choose a destination that supports Arduino source filenames.");
        }
        return renamed;
    }

    private void saveDocument(Uri uri) throws Exception {
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IllegalStateException("Could not open destination");
            out.write(sketchEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private void rememberDocumentUri(Uri uri, Intent result) {
        if (uri == null || result == null) return;
        int grantFlags = result.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        // A document opened read-only is not a valid Save target. Only persist a URI when
        // Android explicitly granted write access to it.
        if ((grantFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, grantFlags);
        } catch (SecurityException ignored) {
            // Some providers grant temporary access only; the next save will fall back
            // to the picker if that access expires.
        }
        getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                .putString(LAST_SAVE_URI, uri.toString()).apply();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OPEN_SKETCH && requestCode != REQUEST_SAVE_SKETCH
                && requestCode != REQUEST_NEW_FILE_FOLDER && requestCode != REQUEST_EXPORT_MANIFEST
                && requestCode != REQUEST_OPEN_HEX) return;
        if (resultCode != RESULT_OK) {
            if (requestCode == REQUEST_EXPORT_MANIFEST) pendingManifestExportJson = null;
            if (requestCode == REQUEST_OPEN_HEX) pendingUploadImage = null;
            status.setText(requestCode == REQUEST_OPEN_SKETCH ? "Open cancelled."
                    : requestCode == REQUEST_NEW_FILE_FOLDER ? "New file cancelled."
                    : requestCode == REQUEST_EXPORT_MANIFEST ? "Manifest export cancelled."
                    : requestCode == REQUEST_OPEN_HEX ? "HEX selection cancelled." : "Save cancelled.");
            return;
        }
        if (data == null || data.getData() == null) {
            if (requestCode == REQUEST_NEW_FILE_FOLDER) {
                status.setText("No sketch folder was selected.");
                return;
            }
            if (requestCode == REQUEST_EXPORT_MANIFEST) {
                status.setText("No destination was selected for the build manifest.");
                pendingManifestExportJson = null;
                return;
            }
            if (requestCode == REQUEST_OPEN_HEX) {
                status.setText("No Intel HEX file was selected.");
                return;
            }
            reportFileError(requestCode, "The document picker returned no file.");
            return;
        }

        Uri uri = data.getData();
        try {
            if (requestCode == REQUEST_OPEN_HEX) {
                StringBuilder text = new StringBuilder();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("Could not open selected HEX file.");
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII))) {
                        char[] buffer = new char[4096];
                        int count;
                        while ((count = reader.read(buffer)) != -1) text.append(buffer, 0, count);
                    }
                }
                pendingUploadImage = IntelHexParser.parse(text.toString(), 128);
                status.setText("Validated HEX image (" + pendingUploadImage.pages.size()
                        + " pages). Select the connected AVR board.");
                showUsbDevicesForUpload();
            } else if (requestCode == REQUEST_EXPORT_MANIFEST) {
                String json = pendingManifestExportJson;
                if (json == null) throw new IllegalStateException("No pending build manifest export.");
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IllegalStateException("Could not open destination for writing.");
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } finally {
                    pendingManifestExportJson = null;
                }
                status.setText("Build manifest JSON exported.");
            } else if (requestCode == REQUEST_NEW_FILE_FOLDER) {
                int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try { getContentResolver().takePersistableUriPermission(uri, flags); }
                catch (SecurityException ignored) { }
                getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                        .putString(SKETCH_FOLDER_URI, uri.toString()).apply();
                String name = getSharedPreferences(FILE_PREFS, MODE_PRIVATE)
                        .getString(PENDING_NEW_FILE_NAME, "test.h");
                createCompanionFile(uri, name);
            } else if (requestCode == REQUEST_OPEN_SKETCH) {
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
                rememberDocumentUri(uri, data);
                addOrSelectTab(openedName, text.toString(), uri.toString());
                dirty = false;
                clearRecoveryDraft();
                updateFileName();
                updateLineNumbers();
                status.setText("Opened " + currentFileName);
            } else {
                Uri normalizedUri = normalizeSourceUri(uri);
                String savedName = SketchFileNaming.normalize(displayName(normalizedUri), currentFileName);
                saveDocument(normalizedUri);
                rememberDocumentUri(normalizedUri, data);
                currentFileName = savedName;
                addOrSelectTab(savedName, sketchEditor.getText().toString(), normalizedUri.toString());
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
        if (requestCode == REQUEST_OPEN_HEX) {
            pendingUploadImage = null;
            status.setText("Could not load firmware HEX: " + detail);
            return;
        }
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

    /** Checks all open sketch tabs together; this is not a C/C++ compiler. */
    private void checkSketch() {
        syncActiveTab();
        List<SketchProjectAnalyzer.SourceFile> files = new ArrayList<>();
        for (FileTab tab : openTabs) {
            files.add(new SketchProjectAnalyzer.SourceFile(tab.name, tab.source));
        }
        SketchProjectAnalyzer.Result result = SketchProjectAnalyzer.analyze(files);
        status.setText(result.message);
        new AlertDialog.Builder(this)
                .setTitle("Check sketch structure")
                .setMessage(result.message)
                .setPositiveButton("Close", (d, w) -> { })
                .show();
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

    /** Lightweight offline editor helpers. These checks do not compile or execute sketch code. */
    private void showDaveAssistant() {
        String[] actions = {"Check sketch structure", "Explain sketch structure", "Find TODO / FIXME notes"};
        new AlertDialog.Builder(this)
                .setTitle("Dave · Sketch assistant")
                .setItems(actions, (dialog, which) -> {
                    String source = sketchEditor.getText().toString();
                    if (which == 0) {
                        checkSketch();
                        showPlannedFeature("Dave · Basic check", status.getText().toString()
                                + "\n\nThis is a lightweight source check, not an Arduino compilation.");
                    } else if (which == 1) {
                        String explanation = "Sketch: " + currentFileName
                                + "\nLines: " + source.split("\n", -1).length
                                + "\nCharacters: " + source.length()
                                + "\n\nsetup(): " + (source.contains("void setup(")
                                    ? "present; normally runs once after startup." : "not found.")
                                + "\nloop(): " + (source.contains("void loop(")
                                    ? "present; normally repeats while the board runs." : "not found.")
                                + "\n\nDave currently provides offline structural guidance only. It does not understand library dependencies or compile this sketch.";
                        showPlannedFeature("Dave · Sketch overview", explanation);
                    } else {
                        SketchTodoFinder.Result result = SketchTodoFinder.find(source, 50);
                        showPlannedFeature("Dave · TODO / FIXME", result.message);
                    }
                })
                .setNegativeButton("Close", (dialog, which) -> { })
                .show();
    }

    private void onCompileButton() {
        android.content.SharedPreferences prefs =
                getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String packageId = prefs.getString("package_id", "");
        String platformName = prefs.getString("platform_name", "");
        String version = prefs.getString("platform_version", "");
        String architecture = prefs.getString("platform_architecture", "");
        StringBuilder report = new StringBuilder();
        report.append("Build readiness\n");
        report.append("Sketch: ").append(currentFileName).append("\n");
        if (!packageId.isEmpty() && !version.isEmpty() && !architecture.isEmpty()) {
            report.append("Selected core: ").append(platformName).append(" ").append(version)
                    .append(" (").append(packageId).append(" / ").append(architecture).append(")\n");
        }
        List<ArduinoCoreInventory.Entry> entries = null;
        String inventoryError = null;
        try {
            File arduinoRoot = new File(getFilesDir(), "arduino");
            entries = new ArduinoCoreInventory(new File(arduinoRoot, "cores"),
                    new File(arduinoRoot, "core-inventory.properties")).list();
        } catch (Exception e) {
            inventoryError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        syncActiveTab();
        List<SketchBuildSnapshot.Source> snapshotSources = new ArrayList<>();
        for (FileTab tab : openTabs) {
            snapshotSources.add(new SketchBuildSnapshot.Source(tab.name, tab.source));
        }
        SketchBuildSnapshot.Result snapshot = SketchBuildSnapshot.create(snapshotSources);
        report.append("Source snapshot: ").append(snapshot.valid ? "ready" : "invalid").append("\n");
        if (snapshot.valid) {
            report.append("SHA-256: ").append(snapshot.fingerprint).append("\n");
            report.append("Open source tabs (sorted):\n");
            for (String name : snapshot.fileNames) report.append(" • ").append(name).append("\n");
        } else {
            report.append(snapshot.message).append("\n");
        }
        FileTab activeForManifest = getActiveTab();
        String projectIdentity = activeForManifest != null && activeForManifest.uri != null
                && !activeForManifest.uri.trim().isEmpty()
                ? activeForManifest.uri
                : "untitled:" + (activeForManifest == null ? currentFileName : activeForManifest.name);
        ArduinoProjectSettings projectSettings = new ArduinoProjectSettings();
        String projectSettingsError = null;
        try {
            projectSettings = ArduinoProjectSettings.load(projectSettingsDirectory(projectIdentity));
        } catch (Exception failure) {
            projectSettingsError = failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage();
        }
        String boardId = projectSettings.getBoardId().isEmpty()
                ? prefs.getString("board_id", "") : projectSettings.getBoardId();
        String manifestPackage = projectSettings.getCorePackageId().isEmpty()
                ? packageId : projectSettings.getCorePackageId();
        String manifestVersion = projectSettings.getCoreVersion().isEmpty()
                ? version : projectSettings.getCoreVersion();
        String manifestArchitecture = packageId.equals(manifestPackage) && version.equals(manifestVersion)
                ? architecture : "";
        ArduinoBuildReadiness.Report readiness = ArduinoBuildReadiness.evaluate(
                boardId, manifestPackage, manifestVersion, manifestArchitecture, entries, inventoryError);
        ArduinoBuildManifest manifest = ArduinoBuildManifest.create(
                projectSettingsError == null && snapshot.valid ? snapshot.fingerprint : "",
                boardId, manifestPackage, manifestVersion, manifestArchitecture,
                projectSettings.getRequiredLibraries(), snapshot.valid ? snapshot.fileNames : java.util.Collections.<String>emptyList());
        report.append("\nBuild manifest: ").append(manifest.valid && projectSettingsError == null
                ? "identity ready" : "incomplete").append("\n");
        if (projectSettingsError != null) {
            report.append("Project settings blocker: ").append(projectSettingsError).append("\n");
        } else if (manifest.valid) {
            report.append("Manifest SHA-256: ").append(manifest.fingerprint).append("\n");
            report.append("Pinned board/core identity: ").append(manifest.boardId).append(" / ")
                    .append(manifest.corePackageId).append("@").append(manifest.coreVersion)
                    .append(" (").append(manifest.coreArchitecture).append(")\n");
            report.append("Pinned library requirements: ").append(manifest.libraryVersions.size()).append("\n");
        } else {
            report.append("Manifest blocker: ").append(manifest.message).append("\n");
        }
        report.append("Manifest scope: source snapshot + board/core identity + saved exact library pins.\n");
        List<ArduinoLibraryInventory.Entry> installedLibraries = null;
        String libraryInventoryError = null;
        try {
            File arduinoRoot = new File(getFilesDir(), "arduino");
            installedLibraries = new ArduinoLibraryInventory(new File(arduinoRoot, "libraries"),
                    new File(arduinoRoot, "library-inventory.properties")).list();
        } catch (Exception failure) {
            libraryInventoryError = failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage();
        }
        ArduinoDependencyReadiness dependencyReadiness = ArduinoDependencyReadiness.evaluate(
                manifest, entries, installedLibraries, inventoryError, libraryInventoryError);
        report.append("\n").append(dependencyReadiness.format()).append("\n");
        report.append("\n").append(readiness.format());
        AlertDialog.Builder readinessDialog = new AlertDialog.Builder(this)
                .setTitle("Compile — build readiness")
                .setMessage(report.toString())
                .setPositiveButton("Close", (d, w) -> { });
        if (manifest.valid && projectSettingsError == null) {
            readinessDialog.setPositiveButton("Copy JSON", (dialog, which) -> {
                android.content.ClipboardManager clipboard =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                            "AP-IDE build manifest", manifest.toJson()));
                    status.setText("Build manifest JSON copied; compilation was not performed.");
                } else {
                    status.setText("Cannot access clipboard to export the build manifest.");
                }
            });
            readinessDialog.setNeutralButton("Save JSON", (dialog, which) -> {
                pendingManifestExportJson = manifest.toJson();
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.putExtra(Intent.EXTRA_TITLE, "AP-IDE-build-manifest.json");
                startActivityForResult(intent, REQUEST_EXPORT_MANIFEST);
            });
        }
        readinessDialog.show();
        status.setText("Build readiness: " + readiness.state
                + "; compilation remains blocked until an Android-compatible toolchain is integrated.");
    }

    private void onFlashButton() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_TITLE, "Select AVR Intel HEX firmware");
        startActivityForResult(intent, REQUEST_OPEN_HEX);
        status.setText("Select a compiled Intel HEX file for an ATmega328P-compatible AVR bootloader.");
    }

    private void showUsbDevicesForUpload() {
        if (pendingUploadImage == null) {
            status.setText("Select a valid Intel HEX file before flashing.");
            return;
        }
        UsbManager manager = (UsbManager) getSystemService(Context.USB_SERVICE);
        List<UsbSerialDeviceCatalog.DeviceEntry> devices = UsbSerialDeviceCatalog.discover(manager);
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Flash AVR")
                    .setMessage("No supported USB serial device found. Connect the AVR board through USB OTG.")
                    .setPositiveButton("Rescan", (d, w) -> showUsbDevicesForUpload())
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        String[] labels = new String[devices.size()];
        for (int i = 0; i < devices.size(); i++) labels[i] = devices.get(i).displayName;
        new AlertDialog.Builder(this).setTitle("Select AVR serial device")
                .setItems(labels, (dialog, which) -> {
                    UsbDevice device = devices.get(which).device;
                    if (manager.hasPermission(device)) {
                        startUploadToDevice(device);
                    } else {
                        pendingUploadDevice = device;
                        Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
                        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                                this, device.getDeviceId(), permissionIntent, flags);
                        manager.requestPermission(device, pendingIntent);
                        status.setText("Requesting USB permission before flashing.");
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void startUploadToDevice(UsbDevice device) {
        if (pendingUploadImage == null) return;
        String[] rates = {"Uno / new Nano — 115200 baud", "Old Nano — 57600 baud"};
        final int[] selectedRate = {0};
        new AlertDialog.Builder(this).setTitle("AVR bootloader baud rate")
                .setSingleChoiceItems(rates, 0, (dialog, which) -> selectedRate[0] = which)
                .setPositiveButton("Flash", (dialog, which) -> {
                    int baud = selectedRate[0] == 1
                            ? Stk500v1Uploader.BAUD_OLD_NANO : Stk500v1Uploader.BAUD_UNO;
                    runAvrUpload(device, baud);
                }).setNegativeButton("Cancel", null).show();
    }

    private void runAvrUpload(UsbDevice device, int baudRate) {
        final IntelHexParser.Image image = pendingUploadImage;
        if (image == null) return;
        pendingUploadImage = null;
        pendingUploadDevice = null;
        status.setText("Opening AVR bootloader at " + baudRate + " baud…");
        new Thread(() -> {
            UsbManager manager = (UsbManager) getSystemService(Context.USB_SERVICE);
            android.hardware.usb.UsbDeviceConnection connection = null;
            UsbSerialPort port = null;
            String failure = null;
            try {
                UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(device);
                if (driver == null || driver.getPorts().isEmpty()) {
                    throw new java.io.IOException("No supported serial port was found for this USB device.");
                }
                connection = manager.openDevice(device);
                if (connection == null) throw new java.io.IOException("Android could not open the USB device.");
                port = driver.getPorts().get(0);
                port.open(connection);
                Stk500v1Uploader.upload(port, image, baudRate,
                        (done, total) -> runOnUiThread(() ->
                                status.setText("Flashing AVR: page " + done + " / " + total)));
            } catch (Exception e) {
                failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                if (port != null) try { port.close(); } catch (Exception ignored) { }
                if (connection != null) connection.close();
            }
            final String error = failure;
            runOnUiThread(() -> {
                if (error == null) {
                    status.setText("AVR flash complete. Verify the board restarts and runs the sketch.");
                    new AlertDialog.Builder(this).setTitle("Flash complete")
                            .setMessage("The bootloader acknowledged all pages. Physical board behaviour has not been independently verified.")
                            .setPositiveButton("OK", null).show();
                } else {
                    status.setText("AVR flash failed: " + error);
                    new AlertDialog.Builder(this).setTitle("Flash failed").setMessage(error)
                            .setPositiveButton("OK", null).show();
                }
            });
        }, "ap-ide-avr-upload").start();
    }

    private void onSerialMonitorButton() {
        showUsbSerialDevices();
    }

    private void showUsbSerialDevices() {
        UsbManager manager = (UsbManager) getSystemService(Context.USB_SERVICE);
        List<UsbSerialDeviceCatalog.DeviceEntry> devices = UsbSerialDeviceCatalog.discover(manager);
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("USB serial devices")
                    .setMessage("No supported USB-to-serial device was detected. Connect a board using a USB OTG adapter and check its cable and power. This list includes devices recognized by the library's default driver table only.")
                    .setPositiveButton("Rescan", (d, w) -> showUsbSerialDevices())
                    .setNegativeButton("Close", null)
                    .show();
            status.setText("USB scan complete: no supported serial devices found.");
            return;
        }
        String[] labels = new String[devices.size()];
        for (int i = 0; i < devices.size(); i++) {
            UsbSerialDeviceCatalog.DeviceEntry entry = devices.get(i);
            labels[i] = entry.displayName + (manager.hasPermission(entry.device)
                    ? " — permission granted" : " — permission required");
        }
        new AlertDialog.Builder(this)
                .setTitle("USB serial devices")
                .setItems(labels, (dialog, which) -> {
                    UsbSerialDeviceCatalog.DeviceEntry entry = devices.get(which);
                    if (manager.hasPermission(entry.device)) {
                        openUsbSerialMonitor(entry);
                    } else {
                        Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
                        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, entry.device.getDeviceId(), permissionIntent, flags);
                        manager.requestPermission(entry.device, pendingIntent);
                        status.setText("Requested Android USB permission for " + entry.displayName + ".");
                    }
                })
                .setNegativeButton("Close", null)
                .show();
        status.setText("USB scan complete: " + devices.size() + " supported serial device(s) found.");
    }

    private void openUsbSerialMonitor(UsbSerialDeviceCatalog.DeviceEntry entry) {
        if (entry.portCount <= 1) {
            status.setText("Opening USB serial monitor for " + entry.displayName + ".");
            new UsbSerialMonitorDialog(this, entry.device, 0).show();
            return;
        }
        String[] ports = new String[entry.portCount];
        for (int i = 0; i < ports.length; i++) ports[i] = "Serial port " + (i + 1);
        new AlertDialog.Builder(this)
                .setTitle("Select serial port")
                .setItems(ports, (dialog, which) -> {
                    status.setText("Opening " + ports[which] + " for " + entry.displayName + ".");
                    new UsbSerialMonitorDialog(this, entry.device, which).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showOverflowMenu(Button anchor) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this, anchor);
        android.view.Menu rootMenu = menu.getMenu();

        android.view.SubMenu sketch = rootMenu.addSubMenu("Sketch");
        sketch.add(0, 101, 1, "New");
        android.view.SubMenu open = sketch.addSubMenu(0, 102, 2, "Open");
        open.add(0, 103, 1, "Device (Local Storage)");
        open.add(0, 104, 2, "Sketchbook");
        open.add(0, 105, 3, "Examples (Built-in & Library)");
        open.add(0, 106, 4, "Dropbox / Google Drive");
        sketch.add(0, 107, 3, "Save");
        sketch.add(0, 108, 4, "Save As");
        sketch.add(0, 109, 5, "Close");
        sketch.add(0, 110, 6, "Delete");

        android.view.SubMenu file = rootMenu.addSubMenu("File");
        file.add(0, 111, 1, "New");
        file.add(0, 112, 2, "Rename");
        file.add(0, 113, 3, "Remove");

        android.view.SubMenu edit = rootMenu.addSubMenu("Edit");
        edit.add(0, 114, 1, "Undo");
        edit.add(0, 115, 2, "Redo");
        edit.add(0, 116, 3, "Search and replace");
        edit.add(0, 117, 4, "Select all");
        edit.add(0, 118, 5, "Cut");
        edit.add(0, 119, 6, "Copy");
        edit.add(0, 120, 7, "Paste");
        edit.add(0, 121, 8, "Comment / Uncomment");
        edit.add(0, 122, 9, "Indent / Auto-Format");
        edit.add(0, 123, 10, "Match brace");
        edit.add(0, 124, 11, "Go to line");

        android.view.SubMenu actions = rootMenu.addSubMenu("Actions");
        actions.add(0, 125, 1, "Verify / Compile");
        actions.add(0, 126, 2, "Clear compile cache");
        actions.add(0, 127, 3, "Upload (USB OTG / Precompiled)");
        actions.add(0, 128, 4, "Upload using Programmer");
        actions.add(0, 129, 5, "Burn Bootloader");
        actions.add(0, 130, 6, "Simulate (supported boards)");
        actions.add(0, 131, 7, "Code Complete");

        android.view.SubMenu tools = rootMenu.addSubMenu("Tools");
        tools.add(0, 132, 1, "Monitor (Serial Monitor)");
        tools.add(0, 133, 2, "Serial Plotter");
        if ("Arduino Uno".equals(getSelectedBoardType())) {
            tools.add(0, 134, 3, "Circuit Editor (Arduino Uno)");
        }

        android.view.SubMenu ai = rootMenu.addSubMenu("AI");
        ai.add(0, 135, 1, "Explain the selection");
        ai.add(0, 136, 2, "Explain the line");
        ai.add(0, 137, 3, "Explain the code block");
        ai.add(0, 138, 4, "Explain the function");
        ai.add(0, 139, 5, "Analyze the output");

        android.view.SubMenu settings = rootMenu.addSubMenu("Settings");
        settings.add(0, 140, 1, "Board Type");
        settings.add(0, 141, 2, "Manage SDKs / Cores");
        settings.add(0, 142, 3, "Editor Settings");
        settings.add(0, 143, 4, "Uploader / Compiler Settings");
        settings.add(0, 144, 5, "Execution mode");
        settings.add(0, 145, 6, "Test root authorization");
        settings.add(0, 146, 7, "Permissions & first-run setup");
        settings.add(0, 159, 8, "Project Build Settings");
        settings.add(0, 160, 9, "Check Offline Readiness");

        android.view.SubMenu libraries = rootMenu.addSubMenu("Libraries");
        libraries.add(0, 147, 1, "Manage Libraries");
        libraries.add(0, 148, 2, "Add .ZIP Library");
        libraries.add(0, 149, 3, "Installed / Available Libraries");

        android.view.SubMenu misc = rootMenu.addSubMenu("Misc");
        misc.add(0, 150, 1, "Troubleshooting / FAQ");
        misc.add(0, 151, 2, "USB OTG Guide");
        misc.add(0, 152, 3, "Share / Export Sketch");
        misc.add(0, 153, 4, "Exit");

        android.view.SubMenu help = rootMenu.addSubMenu("Help");
        help.add(0, 154, 1, "Onboarding");
        help.add(0, 155, 2, "Application blog");
        help.add(0, 156, 3, "Privacy Policy");
        help.add(0, 157, 4, "Troubleshooting");
        help.add(0, 158, 5, "Report the issue");

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 101:
                    confirmDiscardIfNeeded(this::promptNewSketch);
                    return true;
                case 111:
                    promptNewCompanionFile();
                    return true;
                case 102:
                case 103:
                case 104:
                    confirmDiscardIfNeeded(this::openSketchPicker);
                    return true;
                case 105:
                    showPlannedFeature("Examples", "Built-in and library example browsing is planned. It will be available when example catalogues are integrated.");
                    return true;
                case 106:
                    showPlannedFeature("Cloud storage", "Dropbox and Google Drive require a supported cloud document provider or connector. For now, use Android's document picker and choose an available provider.");
                    return true;
                case 107:
                case 108:
                    saveSketch();
                    return true;
                case 109:
                    confirmDiscardIfNeeded(() -> {
                        if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
                            finishCloseTab(activeTabIndex);
                        } else {
                            clearRecoveryDraft();
                            dirty = false;
                            currentFileName = "Untitled.ino";
                            suppressDirtyTracking = true;
                            sketchEditor.setText("");
                            suppressDirtyTracking = false;
                            openTabs.clear();
                            openTabs.add(new FileTab(currentFileName, "", null, false));
                            activeTabIndex = 0;
                            updateFileName();
                            updateLineNumbers();
                            renderTabs();
                            persistOpenTabs();
                            status.setText("Sketch closed.");
                        }
                    });
                    return true;
                case 110:
                case 113:
                    confirmDiscardIfNeeded(this::confirmDeleteCurrentFile);
                    return true;
                case 112:
                    promptRenameSketch();
                    return true;
                case 114:
                    applyEditorHistory(true);
                    return true;
                case 115:
                    applyEditorHistory(false);
                    return true;
                case 116:
                    showSearchReplaceDialog();
                    return true;
                case 117:
                    sketchEditor.selectAll();
                    return true;
                case 118:
                    sketchEditor.onTextContextMenuItem(android.R.id.cut);
                    return true;
                case 119:
                    sketchEditor.onTextContextMenuItem(android.R.id.copy);
                    return true;
                case 120:
                    sketchEditor.onTextContextMenuItem(android.R.id.paste);
                    return true;
                case 121:
                    toggleLineComment();
                    return true;
                case 122:
                    showPlannedFeature("Indent / Auto-Format", "Automatic indentation currently applies after opening braces. Full Arduino/C++ formatting is not integrated yet.");
                    return true;
                case 123:
                    findMatchingBrace();
                    return true;
                case 124:
                    showGoToLineDialog();
                    return true;
                case 125:
                    checkSketch();
                    onCompileButton();
                    return true;
                case 126:
                    showPlannedFeature("Clear compile cache", "Compile caching will be available after the compiler and build-job pipeline are integrated.");
                    return true;
                case 127:
                case 128:
                case 129:
                    onFlashButton();
                    return true;
                case 130:
                    showPlannedFeature("Simulation", "Simulation is planned for supported board profiles. No simulator is integrated in this build.");
                    return true;
                case 131:
                    showPlannedFeature("Code Complete", "Code completion is planned; symbol indexing and Arduino API suggestions are not available yet.");
                    return true;
                case 132:
                    onSerialMonitorButton();
                    return true;
                case 133:
                    showPlannedFeature("Serial Plotter", "The plotter needs a working serial connection and numeric stream parser; neither is integrated yet.");
                    return true;
                case 134:
                    showPlannedFeature("Circuit Editor", "The circuit editor is planned for supported board profiles, initially targeting Arduino Uno. It is not implemented yet.");
                    return true;
                case 135:
                case 136:
                case 137:
                case 138:
                case 139:
                    explainEditorContext(item.getItemId());
                    return true;
                case 140:
                    showBoardTypeDialog();
                    return true;
                case 141:
                    showSdkManagerDialog();
                    return true;
                case 142:
                case 143:
                    showPlannedFeature(item.getTitle().toString(), "These settings panels are planned. Editor preferences and compiler/uploader configuration are not fully implemented yet.");
                    return true;
                case 144:
                    showExecutionModeDialog();
                    return true;
                case 145:
                    if (activeRootCheck != null) {
                        activeRootCheck.cancel();
                    } else {
                        Button rootAction = new Button(this);
                        testRootAuthorization(rootAction);
                    }
                    return true;
                case 146:
                    showFirstRunSetup();
                    return true;
                case 159:
                    showProjectBuildSettingsDialog();
                    return true;
                case 160:
                    showProjectOfflineReadiness();
                    return true;
                case 147:
                    showLibraryCatalogueDialog();
                    return true;
                case 148:
                    showPlannedFeature("Add .ZIP Library", "ZIP import is not connected yet. Use Manage Libraries to search the online Arduino library catalogue; installation and dependency resolution are still in development.");
                    return true;
                case 149:
                    showInstalledLibrariesDialog();
                    return true;
                case 150:
                case 157:
                    showPlannedFeature("Troubleshooting", "Troubleshooting documentation is being developed. Check the AP-IDE README for current build and feature status.");
                    return true;
                case 151:
                    showPlannedFeature("USB OTG Guide", "USB/OTG guidance will be added with device discovery and upload support. USB serial is not implemented yet.");
                    return true;
                case 152:
                    shareSketch();
                    return true;
                case 153:
                    onBackPressed();
                    return true;
                case 154:
                    showFirstRunSetup();
                    return true;
                case 155:
                case 156:
                case 158:
                    showPlannedFeature(item.getTitle().toString(), "This help destination is not connected yet. It is listed here as part of the planned menu structure.");
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    /**
     * Edits exact build requirements for the active sketch.
     *
     * Android's document picker may expose a single document rather than a writable project
     * directory, so these settings are stored in AP-IDE's private app data, keyed by the active
     * sketch URI (or by its untitled name). They are not silently written beside the sketch.
     */
    private void showProjectBuildSettingsDialog() {
        FileTab active = getActiveTab();
        final String identity = active != null && active.uri != null && !active.uri.trim().isEmpty()
                ? active.uri : "untitled:" + (active == null ? currentFileName : active.name);
        final File settingsDirectory = projectSettingsDirectory(identity);
        final ArduinoProjectSettings settings = new ArduinoProjectSettings();
        String loadWarning = null;
        try {
            settingsDirectory.mkdirs();
            ArduinoProjectSettings loaded = ArduinoProjectSettings.load(settingsDirectory);
            settings.setBoardId(loaded.getBoardId());
            settings.setCorePin(loaded.getCorePackageId(), loaded.getCoreVersion());
            for (java.util.Map.Entry<String, String> entry : loaded.getRequiredLibraries().entrySet()) {
                settings.requireLibrary(entry.getKey(), entry.getValue());
            }
        } catch (java.io.IOException problem) {
            loadWarning = problem.getMessage();
        }

        final String loadWarningMessage = loadWarning;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(8), dp(4), dp(8), dp(4));
        EditText board = new EditText(this);
        board.setSingleLine(true);
        board.setHint("Board ID (e.g. arduino:avr:uno)");
        board.setText(settings.getBoardId());
        panel.addView(board, new LinearLayout.LayoutParams(-1, -2));

        EditText packageId = new EditText(this);
        packageId.setSingleLine(true);
        packageId.setHint("Core package ID (e.g. arduino:avr)");
        packageId.setText(settings.getCorePackageId());
        panel.addView(packageId, new LinearLayout.LayoutParams(-1, -2));

        EditText coreVersion = new EditText(this);
        coreVersion.setSingleLine(true);
        coreVersion.setHint("Exact core version (e.g. 1.8.6)");
        coreVersion.setText(settings.getCoreVersion());
        panel.addView(coreVersion, new LinearLayout.LayoutParams(-1, -2));

        TextView librariesLabel = new TextView(this);
        librariesLabel.setText("Required libraries — one per line: Library Name=exact version");
        librariesLabel.setTextColor(0xFFB8C7D1);
        panel.addView(librariesLabel, new LinearLayout.LayoutParams(-1, -2));
        EditText libraries = new EditText(this);
        libraries.setGravity(Gravity.TOP | Gravity.START);
        libraries.setMinLines(3);
        libraries.setMaxLines(8);
        libraries.setSingleLine(false);
        libraries.setHint("Wire=1.0.0");
        StringBuilder libraryText = new StringBuilder();
        for (java.util.Map.Entry<String, String> entry : settings.getRequiredLibraries().entrySet()) {
            if (libraryText.length() > 0) libraryText.append("\n");
            libraryText.append(entry.getKey()).append("=").append(entry.getValue());
        }
        libraries.setText(libraryText.toString());
        panel.addView(libraries, new LinearLayout.LayoutParams(-1, -2));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(panel);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Project Build Settings")
                .setMessage("Pin the board, exact core version, and required library versions for this sketch. These settings are saved privately inside AP-IDE; project-folder export and compiler integration are not yet available.")
                .setView(scroll)
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .setPositiveButton("Save", null);
        if (loadWarningMessage != null) builder.setNeutralButton("Load warning", (dialog, which) ->
                showPlannedFeature("Project settings could not be fully loaded", loadWarningMessage));
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                settings.setBoardId(board.getText().toString());
                settings.setCorePin(packageId.getText().toString(), coreVersion.getText().toString());
                for (String name : new java.util.ArrayList<>(settings.getRequiredLibraries().keySet())) {
                    settings.removeLibraryRequirement(name);
                }
                String raw = libraries.getText().toString();
                for (String line : raw.split("\\r?\\n")) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) continue;
                    int separator = trimmed.indexOf('=');
                    if (separator <= 0 || separator == trimmed.length() - 1) {
                        throw new java.io.IOException("Use Library Name=exact version for each library requirement.");
                    }
                    settings.requireLibrary(trimmed.substring(0, separator).trim(),
                            trimmed.substring(separator + 1).trim());
                }
                settings.save(settingsDirectory);
                status.setText("Project build settings saved privately in AP-IDE.");
                showPlannedFeature("Project settings saved",
                        "Saved " + (settings.getBoardId().isEmpty() ? "no board pin" : settings.getBoardId())
                        + ", " + (settings.getCoreVersion().isEmpty() ? "no core pin" :
                        settings.getCorePackageId() + "@" + settings.getCoreVersion())
                        + ", and " + settings.getRequiredLibraries().size() + " library requirement(s)."
                        + "\n\nThese requirements are not yet enforced by compilation, and they are not stored beside or exported with the sketch.");
                dialog.dismiss();
            } catch (java.io.IOException problem) {
                showPlannedFeature("Could not save project settings", problem.getMessage());
            }
        }));
        dialog.show();
    }

    /**
     * Reports offline readiness using durable library and core inventories.
     * This remains an inventory check, not a compiler/toolchain validation.
     */
    private void showProjectOfflineReadiness() {
        FileTab active = getActiveTab();
        final String identity = active != null && active.uri != null && !active.uri.trim().isEmpty()
                ? active.uri : "untitled:" + (active == null ? currentFileName : active.name);
        final File settingsDirectory = projectSettingsDirectory(identity);
        status.setText("Checking saved project requirements…");
        Thread worker = new Thread(() -> {
            String report;
            try {
                ArduinoProjectSettings settings = ArduinoProjectSettings.load(settingsDirectory);
                File root = new File(getFilesDir(), "arduino");
                List<ArduinoLibraryInventory.Entry> installed = ArduinoLibraryInstallPipeline.listInstalled(
                        new File(root, "libraries"), new File(root, "library-inventory.properties"));
                int enabledVersionCount = 0;
                for (ArduinoLibraryInventory.Entry entry : installed) if (entry.enabled) enabledVersionCount++;
                ArduinoCoreInventory coreInventory = new ArduinoCoreInventory(
                        new File(root, "cores"), new File(root, "core-inventory.properties"));
                List<ArduinoCoreInventory.Entry> installedCores = coreInventory.list();
                java.util.List<String> missing = new java.util.ArrayList<>();
                for (java.util.Map.Entry<String, String> required : settings.getRequiredLibraries().entrySet()) {
                    boolean exactAvailable = false;
                    java.util.List<String> otherVersions = new java.util.ArrayList<>();
                    for (ArduinoLibraryInventory.Entry entry : installed) {
                        if (entry.enabled && entry.name.equalsIgnoreCase(required.getKey())) {
                            if (required.getValue().equals(entry.version)) exactAvailable = true;
                            else otherVersions.add(entry.version);
                        }
                    }
                    if (!exactAvailable) {
                        missing.add(required.getKey() + "@" + required.getValue()
                                + (otherVersions.isEmpty() ? " — not installed/enabled"
                                : " — other enabled version(s): " + String.join(", ", otherVersions)));
                    }
                }
                StringBuilder text = new StringBuilder();
                text.append("Board: ").append(settings.getBoardId().isEmpty() ? "not pinned" : settings.getBoardId());
                text.append("\nRequired core: ").append(settings.getCorePackageId().isEmpty()
                        ? "not pinned" : settings.getCorePackageId() + "@" + settings.getCoreVersion());
                if (settings.getCorePackageId().isEmpty() || settings.getCoreVersion().isEmpty()) {
                    text.append("\nCore offline status: NOT CHECKED — pin an exact core package and version.");
                } else {
                    ArduinoCoreInventory.Entry matchingCore = null;
                    for (ArduinoCoreInventory.Entry entry : installedCores) {
                        if (entry.enabled && entry.packageId.equals(settings.getCorePackageId())
                                && entry.version.equals(settings.getCoreVersion())) {
                            matchingCore = entry;
                            break;
                        }
                    }
                    if (matchingCore == null) {
                        text.append("\nCore offline status: MISSING — exact core version is not installed and enabled.");
                        java.util.List<String> alternatives = new java.util.ArrayList<>();
                        for (ArduinoCoreInventory.Entry entry : installedCores) {
                            if (entry.enabled && entry.packageId.equals(settings.getCorePackageId())) {
                                alternatives.add(entry.version);
                            }
                        }
                        if (!alternatives.isEmpty()) text.append("\nOther enabled core version(s): ").append(String.join(", ", alternatives));
                    } else if (!settings.getBoardId().isEmpty() && !matchingCore.boardIds.isEmpty()
                            && !matchingCore.boardIds.contains(settings.getBoardId())) {
                        text.append("\nCore offline status: PRESENT, but the pinned board is not listed as supported by this inventory entry.");
                    } else {
                        text.append("\nCore offline status: PRESENT — exact pinned version is enabled in the inventory.");
                        text.append("\nCore architecture: ").append(matchingCore.architecture);
                    }
                }
                text.append("\nInventoried core versions: ").append(installedCores.size());
                text.append("\n\nLibrary requirements: ").append(settings.getRequiredLibraries().size());
                text.append("\nEnabled inventoried library versions: ").append(enabledVersionCount);
                if (missing.isEmpty()) {
                    text.append("\nAll declared library versions match the enabled inventory.");
                } else {
                    text.append("\nMissing or mismatched libraries:");
                    for (String value : missing) text.append("\n• ").append(value);
                }
                text.append("\n\nThis is an inventory check, not proof that a sketch can compile offline. Compiler/toolchain checks are not integrated.");
                report = text.toString();
            } catch (Exception failure) {
                report = "Could not assess saved project requirements: "
                        + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
            }
            final String result = report;
            new Handler(Looper.getMainLooper()).post(() -> {
                status.setText("Offline readiness report ready.");
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Project Offline Readiness")
                        .setMessage(result)
                        .setPositiveButton("OK", (d, w) -> { })
                        .setNeutralButton("Edit requirements", (d, w) -> showProjectBuildSettingsDialog())
                        .show();
            });
        }, "ap-ide-project-offline-readiness");
        worker.setDaemon(true);
        worker.start();
    }

    private File projectSettingsDirectory(String identity) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte value : digest) key.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return new File(new File(getFilesDir(), "project-settings"), key.toString());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable on this Android runtime.", impossible);
        }
    }

    /** Search the public Arduino library index without blocking the editor UI. */
    private void showLibraryCatalogueDialog() {
        EditText queryInput = new EditText(this);
        queryInput.setSingleLine(true);
        queryInput.setHint("Library name or summary (blank = recent index entries)");
        new AlertDialog.Builder(this)
                .setTitle("Arduino Library Catalogue")
                .setMessage("Search available library versions from the official Arduino index. This browses catalogue metadata only; it does not install libraries.")
                .setView(queryInput)
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .setPositiveButton("Search", (dialog, which) -> {
                    String query = queryInput.getText().toString().trim();
                    status.setText("Loading Arduino library catalogue…");
                    Thread worker = new Thread(() -> {
                        String failure = null;
                        List<ArduinoLibraryCatalog.LibraryVersion> matches = new java.util.ArrayList<>();
                        final List<ArduinoLibraryCatalog.LibraryVersion> catalogue =
                                new java.util.ArrayList<>();
                        try {
                            String document = ArduinoLibraryIndexClient.fetchIndexJson(
                                    "https://downloads.arduino.cc/libraries/library_index.json");
                            catalogue.addAll(ArduinoLibraryCatalog.parse(
                                    java.util.Collections.singletonList(document)));
                            matches.addAll(ArduinoLibraryCatalog.findVersions(catalogue, query));
                        } catch (Exception e) {
                            String detail = e.getMessage();
                            failure = "Could not load the Arduino library catalogue.\n"
                                    + (detail == null || detail.trim().isEmpty()
                                    ? e.getClass().getSimpleName() : detail);
                        }
                        final String finalFailure = failure;
                        final List<ArduinoLibraryCatalog.LibraryVersion> results =
                                new java.util.ArrayList<>(matches);
                        new Handler(Looper.getMainLooper()).post(() -> {
                            if (finalFailure != null) {
                                status.setText("Library catalogue unavailable.");
                                showPlannedFeature("Library catalogue error", finalFailure);
                                return;
                            }
                            status.setText("Library catalogue: " + results.size() + " matching version(s).");
                            if (results.isEmpty()) {
                                showPlannedFeature("No matching libraries",
                                        "No library versions matched that search. Try a shorter name or summary keyword.");
                                return;
                            }
                            int count = Math.min(results.size(), 80);
                            String[] labels = new String[count];
                            for (int i = 0; i < count; i++) {
                                ArduinoLibraryCatalog.LibraryVersion version = results.get(i);
                                labels[i] = version.name + " · " + version.version
                                        + (version.architectures.isEmpty() ? "" : " · " + version.architectures);
                            }
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Library versions (" + results.size() + " matches)")
                                    .setItems(labels, (listDialog, versionIndex) -> {
                                        ArduinoLibraryCatalog.LibraryVersion version = results.get(versionIndex);
                                        StringBuilder details = new StringBuilder();
                                        details.append(version.name).append(" ").append(version.version);
                                        if (!version.sentence.isEmpty()) details.append("\n\n").append(version.sentence);
                                        if (!version.author.isEmpty()) details.append("\nAuthor: ").append(version.author);
                                        if (!version.maintainer.isEmpty()) details.append("\nMaintainer: ").append(version.maintainer);
                                        details.append("\nArchitectures: ").append(version.architectures.isEmpty()
                                                ? "not specified" : version.architectures);
                                        details.append("\nArchive size: ").append(version.sizeBytes > 0
                                                ? version.sizeBytes + " bytes" : "not supplied");
                                        details.append("\nArchive metadata: ").append(version.hasVerifiedArchiveMetadata()
                                                ? "HTTPS URL, SHA-256 and size fields look valid"
                                                : "incomplete or invalid; download must not proceed");
                                        details.append("\nArchive URL: ").append(version.url.isEmpty()
                                                ? "(not supplied)" : version.url);
                                        details.append("\nDependencies: ");
                                        if (version.dependencies.isEmpty()) {
                                            details.append("none listed");
                                        } else {
                                            for (int d = 0; d < version.dependencies.size(); d++) {
                                                if (d > 0) details.append(", ");
                                                details.append(version.dependencies.get(d).toString());
                                            }
                                        }
                                        boolean installable = false;
                                        String planDescription = "Install is unavailable because the dependency plan or archive metadata is invalid.";
                                        try {
                                            ArduinoLibraryDependencyResolver.Plan plan =
                                                    ArduinoLibraryDependencyResolver.resolve(catalogue, version);
                                            boolean safe = !plan.installOrder.isEmpty();
                                            StringBuilder planText = new StringBuilder();
                                            for (ArduinoLibraryCatalog.LibraryVersion planned : plan.installOrder) {
                                                safe &= planned.hasVerifiedArchiveMetadata()
                                                        && planned.sizeBytes <= CustomPackageArchiveInspector.MAX_ARCHIVE_BYTES;
                                                if (planText.length() > 0) planText.append(" → ");
                                                planText.append(planned.name).append(" ").append(planned.version);
                                            }
                                            installable = safe;
                                            if (safe) planDescription = "Verified-metadata plan (dependency first): " + planText;
                                        } catch (ArduinoLibraryDependencyResolver.ResolutionException invalidPlan) {
                                            planDescription = "Install unavailable: " + invalidPlan.getMessage();
                                        }
                                        details.append("\n\n").append(planDescription);
                                        final boolean planInstallable = installable;
                                        new AlertDialog.Builder(MainActivity.this)
                                                .setTitle("Library details")
                                                .setMessage(details.toString())
                                                .setPositiveButton(planInstallable ? "Install plan" : "Close", (d, w) -> {
                                                    if (planInstallable) installLibraryPlan(version, catalogue);
                                                })
                                                .setNegativeButton("Cancel", (d, w) -> { })
                                                .show();
                                    })
                                    .setNegativeButton("Close", (d, w) -> { })
                                    .show();
                            if (results.size() > count) {
                                status.setText("Showing first " + count + " of " + results.size() + " matching library versions.");
                            }
                        });
                    }, "ap-ide-library-catalogue");
                    worker.setDaemon(true);
                    worker.start();
                })
                .show();
    }


    /** Lists validated libraries from the durable inventory without blocking the editor. */
    private void showInstalledLibrariesDialog() {
        status.setText("Loading installed libraries…");
        Thread worker = new Thread(() -> {
            List<ArduinoLibraryInventory.Entry> entries = new java.util.ArrayList<>();
            String failure = null;
            try {
                File root = new File(getFilesDir(), "arduino");
                entries.addAll(ArduinoLibraryInstallPipeline.listInstalled(new File(root, "libraries"),
                        new File(root, "library-inventory.properties")));
            } catch (Exception e) {
                failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String problem = failure;
            final List<ArduinoLibraryInventory.Entry> result = new java.util.ArrayList<>(entries);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (problem != null) { showPlannedFeature("Installed library inventory error", problem); return; }
                if (result.isEmpty()) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("Installed Libraries")
                            .setMessage("No validated Arduino libraries are installed yet.")
                            .setPositiveButton("Browse catalogue", (d, w) -> showLibraryCatalogueDialog())
                            .setNegativeButton("Close", (d, w) -> { }).show();
                    status.setText("No installed libraries.");
                    return;
                }
                String[] labels = new String[result.size()];
                for (int i = 0; i < result.size(); i++) {
                    ArduinoLibraryInventory.Entry entry = result.get(i);
                    labels[i] = entry.name + " · " + entry.version + (entry.enabled ? "" : " · disabled");
                }
                status.setText("Installed libraries: " + result.size());
                new AlertDialog.Builder(MainActivity.this).setTitle("Installed Libraries")
                        .setItems(labels, (d, i) -> showInstalledLibraryActions(result.get(i)))
                        .setPositiveButton("Browse catalogue", (d, w) -> showLibraryCatalogueDialog())
                        .setNegativeButton("Close", (d, w) -> { }).show();
            });
        }, "ap-ide-installed-libraries");
        worker.setDaemon(true);
        worker.start();
    }

    private void showInstalledLibraryActions(ArduinoLibraryInventory.Entry entry) {
        String[] actions = {"Details", entry.enabled ? "Disable in inventory" : "Enable in inventory", "Remove library version"};
        new AlertDialog.Builder(this).setTitle(entry.name + " " + entry.version)
                .setItems(actions, (d, index) -> {
                    if (index == 0) {
                        new AlertDialog.Builder(MainActivity.this).setTitle("Library details")
                                .setMessage("Name: " + entry.name + "\nVersion: " + entry.version
                                        + "\nInventory state: " + (entry.enabled ? "enabled" : "disabled")
                                        + "\nSHA-256: " + entry.sha256 + "\nDirectory: " + entry.directory
                                        + "\n\nEnable/disable changes inventory state only; compiler integration is not implemented.")
                                .setPositiveButton("OK", (x, y) -> { }).show();
                    } else if (index == 1) {
                        runLibraryInventoryAction("Updating library inventory…", () -> {
                            File root = new File(getFilesDir(), "arduino");
                            new ArduinoLibraryInventory(new File(root, "libraries"), new File(root, "library-inventory.properties"))
                                    .setEnabled(entry.name, entry.version, !entry.enabled);
                        });
                    } else {
                        new AlertDialog.Builder(MainActivity.this).setTitle("Remove library?")
                                .setMessage("Remove " + entry.name + " " + entry.version + " from AP-IDE private storage?")
                                .setPositiveButton("Remove", (x, y) -> runLibraryInventoryAction("Removing library…", () -> {
                                    File root = new File(getFilesDir(), "arduino");
                                    ArduinoLibraryInstallPipeline.remove(new File(root, "libraries"),
                                            new File(root, "library-inventory.properties"), entry.name, entry.version);
                                }))
                                .setNegativeButton("Cancel", (x, y) -> { }).show();
                    }
                }).setNegativeButton("Close", (d, w) -> { }).show();
    }

    private interface LibraryInventoryAction { void run() throws Exception; }

    private void runLibraryInventoryAction(String working, LibraryInventoryAction action) {
        status.setText(working);
        Thread worker = new Thread(() -> {
            String failure = null;
            try { action.run(); } catch (Exception e) { failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
            final String problem = failure;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (problem == null) showInstalledLibrariesDialog();
                else showPlannedFeature("Library action failed", problem);
            });
        }, "ap-ide-library-inventory-action");
        worker.setDaemon(true);
        worker.start();
    }

    /** Resolve and execute a complete dependency-first install plan off the UI thread. */
    private void installLibraryPlan(ArduinoLibraryCatalog.LibraryVersion requested,
            List<ArduinoLibraryCatalog.LibraryVersion> catalogue) {
        final ArduinoLibraryDependencyResolver.Plan plan;
        try {
            plan = ArduinoLibraryDependencyResolver.resolve(catalogue, requested);
        } catch (ArduinoLibraryDependencyResolver.ResolutionException invalid) {
            showPlannedFeature("Library dependency plan unavailable", invalid.getMessage());
            return;
        }
        status.setText("Installing library dependency plan…");
        Thread worker = new Thread(() -> {
            String failure = null;
            List<ArduinoLibraryInstallPipeline.Result> installed = java.util.Collections.emptyList();
            try {
                File root = new File(getFilesDir(), "arduino");
                installed = ArduinoLibraryInstallPipeline.installPlan(plan,
                        new File(root, "library-staging"), new File(root, "libraries"),
                        new File(root, "library-inventory.properties"));
            } catch (Exception e) {
                String detail = e.getMessage();
                failure = detail == null || detail.trim().isEmpty()
                        ? e.getClass().getSimpleName() : detail;
                if (e.getSuppressed().length > 0) {
                    failure += "\nRollback also reported " + e.getSuppressed().length + " error(s).";
                }
            }
            final String problem = failure;
            final int installedCount = installed.size();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (problem == null) {
                    status.setText("Library plan complete; installed " + installedCount + " new version(s).");
                    new AlertDialog.Builder(MainActivity.this).setTitle("Library installation complete")
                            .setMessage("Installed " + installedCount + " new version(s). Existing exact versions were reused. Libraries remain in AP-IDE private storage and are not yet connected to compilation.")
                            .setPositiveButton("Installed libraries", (d, w) -> showInstalledLibrariesDialog())
                            .setNegativeButton("Close", (d, w) -> { }).show();
                } else {
                    status.setText("Library plan failed.");
                    showPlannedFeature("Library installation failed", problem);
                }
            });
        }, "ap-ide-library-plan-install");
        worker.setDaemon(true);
        worker.start();
    }

    /** Backwards-compatible single-version entry point; all installs use the plan pipeline. */
    private void installLibraryVersion(ArduinoLibraryCatalog.LibraryVersion version) {
        installLibraryPlan(version, java.util.Collections.singletonList(version));
    }



    private void showPlannedFeature(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", (d, w) -> { })
                .show();
    }

    private void promptRenameSketch() {
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        String existing = currentFileName == null ? "Untitled.ino" : currentFileName;
        nameInput.setText(existing);
        nameInput.setSelection(nameInput.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("Rename current sketch")
                .setMessage("Rename the selected file on disk, including its extension (for example test.h or test.cpp).")
                .setView(nameInput)
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Rename", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (!name.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]*\\.(?i:ino|h|hpp|c|cc|cpp|cxx)") || name.contains("..")) {
                        status.setText("Enter a valid filename, including its extension.");
                        return;
                    }
                    renameCurrentFile(name);
                })
                .show();
    }

    private void syncActiveTab() {
        if (activeTabIndex < 0 || activeTabIndex >= openTabs.size() || sketchEditor == null) return;
        FileTab tab = openTabs.get(activeTabIndex);
        tab.name = currentFileName; tab.source = sketchEditor.getText().toString(); tab.dirty = dirty;
        tab.selectionStart = Math.max(0, sketchEditor.getSelectionStart());
        tab.selectionEnd = Math.max(0, sketchEditor.getSelectionEnd());
        String uri = getSharedPreferences(FILE_PREFS, MODE_PRIVATE).getString(LAST_SAVE_URI, null);
        tab.uri = uri == null || uri.isEmpty() ? null : uri;
    }

    private void persistOpenTabs() {
        try {
            org.json.JSONArray array = new org.json.JSONArray();
            for (FileTab tab : openTabs) {
                org.json.JSONObject item = new org.json.JSONObject();
                item.put("name", tab.name);
                item.put("source", tab.source);
                item.put("uri", tab.uri == null ? org.json.JSONObject.NULL : tab.uri);
                item.put("dirty", tab.dirty);
                item.put("selectionStart", tab.selectionStart);
                item.put("selectionEnd", tab.selectionEnd);
                item.put("undoHistory", tab.history.toJsonArray(true));
                item.put("redoHistory", tab.history.toJsonArray(false));
                array.put(item);
            }
            getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit()
                    .putString(OPEN_TABS_JSON, array.toString())
                    .putInt(ACTIVE_TAB_INDEX, activeTabIndex)
                    .apply();
        } catch (org.json.JSONException ignored) {
            // A failed recovery snapshot must not interrupt editing.
        }
    }

    private void restoreOpenTabs() {
        android.content.SharedPreferences prefs = getSharedPreferences(FILE_PREFS, MODE_PRIVATE);
        String saved = prefs.getString(OPEN_TABS_JSON, null);
        if (saved == null || saved.isEmpty()) return;
        try {
            org.json.JSONArray array = new org.json.JSONArray(saved);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject item = array.getJSONObject(i);
                String name = item.optString("name", "");
                if (name.isEmpty()) continue;
                String uri = item.isNull("uri") ? null : item.optString("uri", null);
                FileTab restored = new FileTab(name, item.optString("source", ""), uri,
                        item.optBoolean("dirty", false));
                restored.selectionStart = Math.max(0, Math.min(item.optInt("selectionStart", restored.source.length()), restored.source.length()));
                restored.selectionEnd = Math.max(0, Math.min(item.optInt("selectionEnd", restored.selectionStart), restored.source.length()));
                restored.history.restore(item.optJSONArray("undoHistory"), item.optJSONArray("redoHistory"));
                openTabs.add(restored);
            }
            if (!openTabs.isEmpty()) {
                activeTabIndex = Math.max(0, Math.min(prefs.getInt(ACTIVE_TAB_INDEX, 0), openTabs.size() - 1));
            }
        } catch (org.json.JSONException | RuntimeException e) {
            openTabs.clear();
            activeTabIndex = -1;
            prefs.edit().remove(OPEN_TABS_JSON).remove(ACTIVE_TAB_INDEX).apply();
        }
    }

    private void addOrSelectTab(String name, String source, String uri) {
        for (int i = 0; i < openTabs.size(); i++) {
            FileTab tab = openTabs.get(i);
            if ((uri != null && uri.equals(tab.uri)) || (uri == null && name.equals(tab.name))) {
                tab.name=name; tab.source=source; tab.uri=uri; tab.dirty=false; activeTabIndex=i;
                getSharedPreferences(FILE_PREFS,MODE_PRIVATE).edit().putString(LAST_SAVE_URI,uri==null?"":uri).apply();
                renderTabs(); persistOpenTabs(); return;
            }
        }
        openTabs.add(new FileTab(name, source, uri, false)); activeTabIndex=openTabs.size()-1;
        getSharedPreferences(FILE_PREFS,MODE_PRIVATE).edit().putString(LAST_SAVE_URI,uri==null?"":uri).apply();
        renderTabs();
        persistOpenTabs();
    }

    private void activateTab(int index) {
        if (index < 0 || index >= openTabs.size()) return;
        syncActiveTab(); FileTab tab=openTabs.get(index); activeTabIndex=index;
        currentFileName=tab.name; dirty=tab.dirty;
        getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit().putString(LAST_SAVE_URI, tab.uri == null ? "" : tab.uri).apply();
        suppressDirtyTracking=true; sketchEditor.setText(tab.source); suppressDirtyTracking=false;
        int selectionStart = Math.max(0, Math.min(tab.selectionStart, sketchEditor.length()));
        int selectionEnd = Math.max(0, Math.min(tab.selectionEnd, sketchEditor.length()));
        sketchEditor.setSelection(Math.min(selectionStart, selectionEnd), Math.max(selectionStart, selectionEnd));
        updateFileName(); updateLineNumbers(); applySyntaxHighlighting(sketchEditor.getText()); renderTabs(); persistOpenTabs();
    }

    private void renderTabs() {
        if (tabStrip == null) return; tabStrip.removeAllViews();
        for (int i=0; i<openTabs.size(); i++) {
            final int index=i; FileTab tab=openTabs.get(i);
            LinearLayout tabItem = new LinearLayout(this);
            tabItem.setOrientation(LinearLayout.HORIZONTAL);
            tabItem.setGravity(Gravity.CENTER_VERTICAL);
            Button select = new Button(this);
            select.setAllCaps(false);
            select.setText((i==activeTabIndex ? "● " : "") + tab.name + (tab.dirty ? " •" : ""));
            select.setTextSize(12); select.setMinHeight(dp(36)); select.setPadding(dp(8),0,dp(8),0);
            select.setOnClickListener(v -> { if (index != activeTabIndex) { syncActiveTab(); activateTab(index); status.setText("Opened tab " + currentFileName); } });
            Button close = new Button(this);
            close.setAllCaps(false); close.setText("×"); close.setTextSize(16); close.setMinHeight(dp(36));
            close.setMinWidth(dp(32)); close.setPadding(0,0,0,0);
            close.setContentDescription("Close " + tab.name);
            close.setOnClickListener(v -> closeTab(index));
            tabItem.addView(select, new LinearLayout.LayoutParams(-2, dp(40)));
            tabItem.addView(close, new LinearLayout.LayoutParams(dp(32), dp(40)));
            tabStrip.addView(tabItem, new LinearLayout.LayoutParams(-2, dp(40)));
        }
        persistOpenTabs();
    }

    private void closeTab(int index) {
        if (index < 0 || index >= openTabs.size()) return;
        syncActiveTab();
        FileTab closing = openTabs.get(index);
        if (closing.dirty) {
            new AlertDialog.Builder(this).setTitle("Close unsaved file?")
                .setMessage(closing.name + " has unsaved changes. Close this tab and discard those edits? The saved file on disk will not be deleted.")
                .setNegativeButton("Keep open", (d, w) -> { })
                .setPositiveButton("Discard and close", (d, w) -> finishCloseTab(index)).show();
        } else {
            finishCloseTab(index);
        }
    }

    private void finishCloseTab(int index) {
        if (index < 0 || index >= openTabs.size()) return;
        boolean closingActive = index == activeTabIndex;
        String closedName = openTabs.get(index).name;
        openTabs.remove(index);
        if (openTabs.isEmpty()) {
            currentFileName = "Untitled.ino"; dirty = false; activeTabIndex = 0;
            suppressDirtyTracking = true; sketchEditor.setText(""); suppressDirtyTracking = false;
            openTabs.add(new FileTab(currentFileName, "", null, false));
            getSharedPreferences(FILE_PREFS, MODE_PRIVATE).edit().remove(LAST_SAVE_URI).apply();
        } else if (closingActive) {
            activeTabIndex = -1;
            activateTab(Math.min(index, openTabs.size() - 1));
        } else {
            if (index < activeTabIndex) activeTabIndex--;
            persistOpenTabs(); renderTabs();
        }
        // Closing a background tab must not erase the active editor's crash-recovery draft.
        // If the active tab was closed, recovery now follows whichever tab became active.
        if (closingActive) {
            if (dirty) persistRecoveryDraft();
            else clearRecoveryDraft();
        }
        updateFileName();
        updateLineNumbers();
        renderTabs();
        persistOpenTabs();
        status.setText("Closed tab " + closedName);
    }
    private void renameCurrentFile(String newName) {
        syncActiveTab(); if (activeTabIndex < 0) return; FileTab tab=openTabs.get(activeTabIndex);
        if (tab.uri == null || tab.uri.isEmpty()) { tab.name=newName; currentFileName=newName; dirty=true; syncActiveTab(); updateFileName(); renderTabs(); status.setText("Renamed unsaved tab to " + newName); return; }
        try {
            Uri renamed=DocumentsContract.renameDocument(getContentResolver(),Uri.parse(tab.uri),newName);
            if (renamed == null) throw new IllegalStateException("Storage provider did not rename the file.");
            tab.uri=renamed.toString(); tab.name=newName; currentFileName=newName;
            getSharedPreferences(FILE_PREFS,MODE_PRIVATE).edit().putString(LAST_SAVE_URI,tab.uri).apply();
            updateFileName(); renderTabs(); status.setText("Renamed file to " + newName);
        } catch (Exception e) { status.setText("Could not rename file: " + (e.getMessage()==null ? "provider may not support rename" : e.getMessage())); }
    }

    private void confirmDeleteCurrentFile() {
        syncActiveTab(); if (activeTabIndex < 0) return; FileTab tab=openTabs.get(activeTabIndex);
        new AlertDialog.Builder(this).setTitle("Delete " + tab.name + "?")
            .setMessage("Permanently delete this file from storage? This cannot be undone.")
            .setNegativeButton("Cancel",(d,w)->{}).setPositiveButton("Delete",(d,w)->{
                try { if (tab.uri != null && !tab.uri.isEmpty() && !DocumentsContract.deleteDocument(getContentResolver(),Uri.parse(tab.uri))) throw new IllegalStateException("Storage provider refused deletion.");
                    openTabs.remove(activeTabIndex);
                    if (openTabs.isEmpty()) { currentFileName="Untitled.ino"; dirty=false; suppressDirtyTracking=true; sketchEditor.setText(""); suppressDirtyTracking=false; openTabs.add(new FileTab(currentFileName,"",null,false)); activeTabIndex=0; getSharedPreferences(FILE_PREFS,MODE_PRIVATE).edit().remove(LAST_SAVE_URI).apply(); }
                    else { activeTabIndex=Math.min(activeTabIndex,openTabs.size()-1); FileTab next=openTabs.get(activeTabIndex); currentFileName=next.name; dirty=next.dirty; getSharedPreferences(FILE_PREFS,MODE_PRIVATE).edit().putString(LAST_SAVE_URI,next.uri==null?"":next.uri).apply(); suppressDirtyTracking=true; sketchEditor.setText(next.source); suppressDirtyTracking=false; }
                    clearRecoveryDraft(); updateFileName(); updateLineNumbers(); renderTabs(); status.setText("Deleted " + tab.name);
                } catch (Exception e) { status.setText("Could not delete file: " + (e.getMessage()==null ? "storage provider refused" : e.getMessage())); }
            }).show();
    }
    private FileTab getActiveTab() {
        return activeTabIndex >= 0 && activeTabIndex < openTabs.size()
                ? openTabs.get(activeTabIndex) : null;
    }

    /** Applies per-tab editor history. History is session-local; source and draft remain persisted. */
    private void applyEditorHistory(boolean undo) {
        FileTab tab = getActiveTab();
        if (tab == null) return;
        if (!tab.history.canApply(undo)) {
            status.setText(undo ? "Nothing to undo in this tab." : "Nothing to redo in this tab.");
            return;
        }
        String next = tab.history.apply(undo, sketchEditor.getText().toString());
        suppressDirtyTracking = true;
        try {
            sketchEditor.setText(next);
            sketchEditor.setSelection(sketchEditor.length());
        } finally {
            suppressDirtyTracking = false;
        }
        dirty = true;
        tab.source = next;
        tab.dirty = true;
        updateFileName();
        updateLineNumbers();
        applySyntaxHighlighting(sketchEditor.getText());
        persistRecoveryDraft();
        persistOpenTabs();
        status.setText(undo ? "Undo applied." : "Redo applied.");
    }

    private void showSearchReplaceDialog() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Find text");
        EditText replace = new EditText(this);
        replace.setSingleLine(true);
        replace.setHint("Replace with");
        panel.addView(search);
        panel.addView(replace);
        new AlertDialog.Builder(this)
                .setTitle("Search and replace")
                .setView(panel)
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Replace all", (d, w) -> {
                    String needle = search.getText().toString();
                    if (needle.isEmpty()) {
                        status.setText("Search cancelled: enter text to find.");
                        return;
                    }
                    String source = sketchEditor.getText().toString();
                    String result = source.replace(needle, replace.getText().toString());
                    int changes = source.equals(result) ? 0 : 1;
                    if (changes > 0) {
                        sketchEditor.setText(result);
                        dirty = true;
                        updateFileName();
                        persistRecoveryDraft();
                        status.setText("Replaced matching text. Save to keep the changes.");
                    } else {
                        status.setText("No matching text found.");
                    }
                })
                .show();
    }

    private void toggleLineComment() {
        int start = sketchEditor.getSelectionStart();
        int end = sketchEditor.getSelectionEnd();
        if (start < 0 || end < 0 || start == end) {
            showPlannedFeature("Comment / Uncomment", "Select one or more lines first. Automatic line-comment toggling is not implemented yet.");
            return;
        }
        String source = sketchEditor.getText().toString();
        int lineStart = source.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        int lineEnd = source.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = source.length();
        String block = source.substring(lineStart, lineEnd);
        String[] lines = block.split("\\n", -1);
        boolean uncomment = true;
        for (String line : lines) {
            if (!line.trim().isEmpty() && !line.trim().startsWith("//")) {
                uncomment = false;
                break;
            }
        }
        StringBuilder changed = new StringBuilder();
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                changed.append(line);
            } else if (uncomment) {
                int p = 0;
                while (p < line.length() && Character.isWhitespace(line.charAt(p))) p++;
                changed.append(line, 0, p);
                changed.append(line.substring(p).replaceFirst("^//\\s?", ""));
            } else {
                int p = 0;
                while (p < line.length() && Character.isWhitespace(line.charAt(p))) p++;
                changed.append(line, 0, p).append("// ").append(line.substring(p));
            }
            changed.append('\n');
        }
        if (lineEnd == source.length() && changed.length() > 0) changed.setLength(changed.length() - 1);
        sketchEditor.getText().replace(lineStart, lineEnd, changed.toString());
        status.setText(uncomment ? "Uncommented selected lines." : "Commented selected lines.");
    }

    private void explainEditorContext(int itemId) {
        int start = sketchEditor.getSelectionStart();
        int end = sketchEditor.getSelectionEnd();
        String source = sketchEditor.getText().toString();
        String context;
        if (itemId == 135) {
            if (start == end) {
                showPlannedFeature("Explain the selection", "Select some code first. AI explanations require an AI provider integration, which is not connected yet.");
                return;
            }
            context = source.substring(Math.min(start, end), Math.max(start, end));
        } else if (itemId == 136) {
            int cursor = Math.max(0, sketchEditor.getSelectionStart());
            int lineStart = source.lastIndexOf('\n', Math.max(0, cursor - 1)) + 1;
            int lineEnd = source.indexOf('\n', cursor);
            if (lineEnd < 0) lineEnd = source.length();
            context = source.substring(lineStart, lineEnd);
        } else if (itemId == 138) {
            context = "Function explanation requested. AI integration is not connected yet.\n\n" + source;
        } else {
            context = source;
        }
        showPlannedFeature("AI · " + (itemId == 135 ? "Explain selection" : itemId == 136 ? "Explain line" : itemId == 137 ? "Explain code block" : itemId == 138 ? "Explain function" : "Analyze output"),
                "AI assistance is listed in the menu, but no AI provider is connected in this build. Context ready for future integration:\n\n"
                        + (context.length() > 1800 ? context.substring(0, 1800) + "\n…(truncated)" : context));
    }

    private void shareSketch() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, currentFileName);
        send.putExtra(Intent.EXTRA_TEXT, sketchEditor.getText().toString());
        try {
            startActivity(Intent.createChooser(send, "Share / Export sketch"));
        } catch (Exception e) {
            status.setText("Could not open the Android share sheet: " + e.getMessage());
        }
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

    private static final String BOARD_PREFS = "ap_ide_board";
    private static final String BOARD_KEY = "selected_board";

    private String getSelectedBoardType() {
        return getSharedPreferences(BOARD_PREFS, MODE_PRIVATE)
                .getString(BOARD_KEY, "Not selected");
    }

    /**
     * ArduinoDroid-style two-stage picker: the first list contains only board families.
     * Selecting a family opens a second list populated from matching package-index board models.
     */
    private void showBoardTypeDialog() {
        final String[] categories = {
                "Arduino", "Arduino Due", "Arduino R4", "Digistump", "ESP32",
                "ESP32C3", "ESP32C6", "ESP32S2", "ESP32S3", "ESP8266", "MiniCore"
        };
        String currentCategory = getSharedPreferences(BOARD_PREFS, MODE_PRIVATE)
                .getString("selected_board_category", "Arduino");
        int selected = 0;
        for (int i = 0; i < categories.length; i++) {
            if (categories[i].equalsIgnoreCase(currentCategory)) {
                selected = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Board Type")
                .setSingleChoiceItems(categories, selected, (dialog, which) -> {
                    String category = categories[which];
                    getSharedPreferences(BOARD_PREFS, MODE_PRIVATE).edit()
                            .putString("selected_board_category", category).apply();
                    dialog.dismiss();
                    showBoardModelDialog(category);
                })
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .show();
    }

    /** Load only board models belonging to the selected family; models are never mixed into the family list. */
    private void showBoardModelDialog(String category) {
        status.setText("Loading " + category + " board models from package indexes…");
        Thread worker = new Thread(() -> {
            List<String> documents = new java.util.ArrayList<>();
            StringBuilder failures = new StringBuilder();
            for (String url : BoardManagerUrlStore.load(this)) {
                try {
                    documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                } catch (Exception e) {
                    if (failures.length() > 0) failures.append("\n");
                    failures.append(url).append(": ")
                            .append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
            }
            List<String> models = new java.util.ArrayList<>();
            String parseFailure = null;
            if (!documents.isEmpty()) {
                try {
                    List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                            ArduinoPlatformCatalog.parse(documents);
                    java.util.TreeMap<String, String> unique =
                            new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                    for (ArduinoPlatformCatalog.PlatformVersion platform : platforms) {
                        if (!BoardProfileCatalog.matchesCorePackage(
                                BoardProfileCatalog.find(category), platform.packageId, platform.architecture)) {
                            continue;
                        }
                        for (String board : platform.boards) {
                            if (isBoardModelInCategory(category, board) && !board.trim().isEmpty()) {
                                if (!unique.containsKey(board)) unique.put(board, board);
                            }
                        }
                    }
                    models.addAll(unique.values());
                } catch (org.json.JSONException e) {
                    parseFailure = e.getMessage();
                }
            }
            final List<String> result = new java.util.ArrayList<>(models);
            final String indexFailures = failures.toString();
            final String catalogueFailure = parseFailure;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (result.isEmpty()) {
                    String message = "No board models were found for " + category + ".";
                    if (catalogueFailure != null) message += "\nCatalogue: " + catalogueFailure;
                    if (!indexFailures.isEmpty()) message += "\nIndex errors: " + indexFailures;
                    message += "\n\nCheck the Boards Manager URLs or enter a custom model name.";
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(category + " — Board model")
                            .setMessage(message)
                            .setPositiveButton("Enter custom model", (d, w) -> promptForBoardModel(category))
                            .setNegativeButton("Close", (d, w) -> { })
                            .show();
                    status.setText("No published " + category + " board models found.");
                    return;
                }
                result.add("Custom board model…");
                String[] choices = result.toArray(new String[0]);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(category + " — select board model")
                        .setItems(choices, (d, which) -> {
                            String model = choices[which];
                            if ("Custom board model…".equals(model)) {
                                promptForBoardModel(category);
                                return;
                            }
                            saveBoardModelSelection(category, model);
                        })
                        .setNegativeButton("Back", (d, w) -> showBoardTypeDialog())
                        .show();
                status.setText("Loaded " + (result.size() - 1) + " " + category + " board models.");
            });
        }, "AP-IDE-board-models");
        worker.setDaemon(true);
        worker.start();
    }

    /** ESP32 SoC families share a package index, so split them by the model's published name. */
    static boolean isBoardModelInCategory(String category, String boardName) {
        String normalized = boardName == null ? "" : boardName.toUpperCase(java.util.Locale.ROOT)
                .replaceAll("[^A-Z0-9]", "");
        if ("ESP32C3".equals(category)) return normalized.contains("C3");
        if ("ESP32C6".equals(category)) return normalized.contains("C6");
        if ("ESP32S2".equals(category)) return normalized.contains("S2");
        if ("ESP32S3".equals(category)) return normalized.contains("S3");
        if ("ESP32".equals(category)) {
            return !normalized.contains("C3") && !normalized.contains("C6")
                    && !normalized.contains("S2") && !normalized.contains("S3");
        }
        return true;
    }

    private void promptForBoardModel(String category) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Board model name as published by its package index");
        new AlertDialog.Builder(this)
                .setTitle(category + " — custom board model")
                .setMessage("Enter the exact board model name. Automatic core selection will require a matching published board entry.")
                .setView(input)
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Use model", (d, w) -> {
                    String model = input.getText().toString().trim();
                    if (model.isEmpty() || model.length() > 120) {
                        status.setText("Board model name must contain 1–120 characters.");
                        return;
                    }
                    saveBoardModelSelection(category, model);
                })
                .show();
    }

    private void saveBoardModelSelection(String category, String boardModel) {
        getSharedPreferences(BOARD_PREFS, MODE_PRIVATE).edit()
                .putString("selected_board_category", category).apply();
        saveDynamicBoardSelection(boardModel);
        autoSelectAndInstallLatestCore(boardModel);
    }

    private void saveDynamicBoardSelection(String boardName) {
        getSharedPreferences(BOARD_PREFS, MODE_PRIVATE).edit()
                .putString(BOARD_KEY, boardName)
                .putString("selected_board_architecture", "")
                .putString("selected_board_core_package", "")
                .putString("selected_board_upload_hint", "")
                .apply();
        clearSelectedCoreMetadata(getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE).edit());
        status.setText("Board selected: " + boardName
                + ". Refresh the package catalogue and select a matching core version. "
                + "Selection does not install or compile the toolchain.");
    }

    /**
     * On board selection, resolve the newest compatible platform from configured package indexes,
     * persist its exact identity, and start the guarded installer. Dynamic board names require
     * an exact board-name match; never auto-install an unrelated fallback platform.
     */
    private void autoSelectAndInstallLatestCore(String boardName) {
        List<String> urls = BoardManagerUrlStore.load(this);
        if (urls.isEmpty()) {
            status.setText("Board selected, but no package indexes are configured. Add a Boards Manager URL first.");
            return;
        }
        status.setText("Finding the newest SDK/core for " + boardName + "…");
        Thread worker = new Thread(() -> {
            String problem = null;
            ArduinoPlatformCatalog.PlatformVersion newest = null;
            try {
                List<String> documents = new java.util.ArrayList<>();
                StringBuilder failures = new StringBuilder();
                for (String url : urls) {
                    try {
                        documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                    } catch (Exception e) {
                        if (failures.length() > 0) failures.append("\n");
                        failures.append(url).append(": ")
                                .append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    }
                }
                if (documents.isEmpty()) {
                    throw new java.io.IOException("No configured package index could be loaded. " + failures);
                }
                List<ArduinoPlatformCatalog.PlatformVersion> platforms =
                        ArduinoPlatformCatalog.parse(documents);
                String category = getSharedPreferences(BOARD_PREFS, MODE_PRIVATE)
                        .getString("selected_board_category", "");
                BoardProfileCatalog.Profile categoryProfile = BoardProfileCatalog.find(category);
                List<ArduinoPlatformCatalog.PlatformVersion> candidates = new java.util.ArrayList<>();
                for (ArduinoPlatformCatalog.PlatformVersion platform : platforms) {
                    if (!category.isEmpty()
                            && !BoardProfileCatalog.matchesCorePackage(
                                    categoryProfile, platform.packageId, platform.architecture)) {
                        continue;
                    }
                    for (String publishedName : platform.boards) {
                        if (publishedName.equalsIgnoreCase(boardName)) {
                            candidates.add(platform);
                            break;
                        }
                    }
                }
                if (candidates.isEmpty()) {
                    throw new java.io.IOException("No exact compatible core was published for " + boardName
                            + ". Choose a specific board or verify the configured package-index URL.");
                }
                for (ArduinoPlatformCatalog.PlatformVersion candidate : candidates) {
                    if (newest == null || compareCoreVersions(candidate.version, newest.version) > 0) {
                        newest = candidate;
                    }
                }
                if (newest == null || !ArduinoPlatformCatalog.isInstallMetadataComplete(newest)) {
                    throw new java.io.IOException("The newest matching core has missing or unsafe archive metadata; automatic installation was blocked.");
                }
                android.content.SharedPreferences.Editor prefs =
                        getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE).edit();
                prefs.putString("package_name", newest.packageName)
                        .putString("package_id", newest.packageId)
                        .putString("platform_name", newest.name)
                        .putString("platform_version", newest.version)
                        .putString("platform_architecture", newest.architecture)
                        .putString("platform_url", newest.url)
                        .putString("platform_checksum", newest.checksum)
                        .putLong("platform_size_bytes", newest.sizeBytes)
                        .putBoolean("install_metadata_complete", true)
                        .putString("install_state", "SELECTED_NOT_INSTALLED")
                        .apply();
            } catch (Exception e) {
                problem = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String failure = problem;
            final ArduinoPlatformCatalog.PlatformVersion selected = newest;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (failure != null) {
                    status.setText("Board selected; automatic core download stopped: " + failure);
                    return;
                }
                status.setText("Newest core selected: " + selected.packageId + " "
                        + selected.version + ". Downloading and validating SDK/core dependencies…");
                // Selecting a board is the user's explicit request to fetch its latest core.
                // The existing installer still blocks unsupported Android-host tool dependencies.
                installSelectedCore();
            });
        }, "ap-ide-auto-latest-core");
        worker.setDaemon(true);
        worker.start();
    }

    /** Compare numeric dotted core versions; stable releases outrank prereleases. */
    static int compareCoreVersions(String left, String right) {
        String a = left == null ? "" : left.trim().split("\\+", 2)[0];
        String b = right == null ? "" : right.trim().split("\\+", 2)[0];
        int aDash = a.indexOf('-');
        int bDash = b.indexOf('-');
        String aBase = aDash < 0 ? a : a.substring(0, aDash);
        String bBase = bDash < 0 ? b : b.substring(0, bDash);
        String[] av = aBase.split("\\.", -1);
        String[] bv = bBase.split("\\.", -1);
        int count = Math.max(av.length, bv.length);
        for (int i = 0; i < count; i++) {
            String x = i < av.length ? av[i] : "0";
            String y = i < bv.length ? bv[i] : "0";
            if (!x.matches("\\d+") || !y.matches("\\d+")) {
                int lexical = x.compareToIgnoreCase(y);
                if (lexical != 0) return lexical;
            } else {
                int numeric;
                try {
                    numeric = new java.math.BigInteger(x).compareTo(new java.math.BigInteger(y));
                } catch (NumberFormatException e) {
                    numeric = x.compareTo(y);
                }
                if (numeric != 0) return numeric;
            }
        }
        boolean aStable = aDash < 0;
        boolean bStable = bDash < 0;
        if (aStable != bStable) return aStable ? 1 : -1;
        if (aStable) return 0;
        return a.substring(aDash + 1).compareToIgnoreCase(b.substring(bDash + 1));
    }


    private void clearSelectedCoreMetadata(android.content.SharedPreferences.Editor editor) {
        editor.remove("package_name")
                .remove("package_id")
                .remove("platform_name")
                .remove("platform_version")
                .remove("platform_architecture")
                .remove("platform_url")
                .remove("platform_checksum")
                .remove("platform_size_bytes")
                .remove("install_metadata_complete")
                .putString("install_state", "NOT_INSTALLED")
                .apply();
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
                .setMessage("The official Arduino package index is always enabled. Add one extra package-index URL per line; Clear all removes only extra URLs.")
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
                status.setText("Board Manager URLs saved. Refreshing the combined core catalogue…");
                dialog.dismiss();
                refreshPackageIndexes(new Button(MainActivity.this));
            });
        });
        dialog.show();
    }

    /**
     * Arduino IDE-style Board Manager: browse the newest published core/SDK version for each
     * package platform, with live text filtering. The official Arduino index is always included
     * by BoardManagerUrlStore.load(), and additional user indexes are merged into the catalogue.
     */
    private void showBoardManagerCatalogue() {
        status.setText("Loading Board Manager cores and SDKs…");
        AlertDialog loading = new AlertDialog.Builder(this)
                .setTitle("Board Manager")
                .setMessage("Fetching official Arduino and additional package indexes…")
                .setNegativeButton("Cancel", (d, w) -> { })
                .create();
        loading.show();
        Thread worker = new Thread(() -> {
            List<String> documents = new ArrayList<>();
            StringBuilder errors = new StringBuilder();
            for (String url : BoardManagerUrlStore.load(this)) {
                try {
                    documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                } catch (Exception e) {
                    if (errors.length() > 0) errors.append("\n");
                    errors.append(url).append(": ")
                            .append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
            }
            List<ArduinoPlatformCatalog.PlatformVersion> latest = new ArrayList<>();
            String failure = null;
            try {
                if (documents.isEmpty()) throw new java.io.IOException("No package index could be loaded.");
                List<ArduinoPlatformCatalog.PlatformVersion> all = ArduinoPlatformCatalog.parse(documents);
                java.util.LinkedHashMap<String, ArduinoPlatformCatalog.PlatformVersion> byPlatform =
                        new java.util.LinkedHashMap<>();
                for (ArduinoPlatformCatalog.PlatformVersion platform : all) {
                    String key = platform.packageId + "|" + platform.name + "|" + platform.architecture;
                    ArduinoPlatformCatalog.PlatformVersion old = byPlatform.get(key);
                    if (old == null || compareCoreVersions(platform.version, old.version) > 0) {
                        byPlatform.put(key, platform);
                    }
                }
                latest.addAll(byPlatform.values());
                latest.sort((a, b) -> {
                    int nameOrder = a.name.compareToIgnoreCase(b.name);
                    if (nameOrder != 0) return nameOrder;
                    int packageOrder = a.packageName.compareToIgnoreCase(b.packageName);
                    if (packageOrder != 0) return packageOrder;
                    return a.architecture.compareToIgnoreCase(b.architecture);
                });
            } catch (Exception e) {
                failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final List<ArduinoPlatformCatalog.PlatformVersion> entries = latest;
            final String loadFailure = failure;
            final String indexErrors = errors.toString();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (isFinishing() || isDestroyed()) return;
                loading.dismiss();
                if (entries.isEmpty()) {
                    String message = "Could not load Board Manager catalogue.\n" + loadFailure;
                    if (!indexErrors.isEmpty()) message += "\n\nIndex errors:\n" + indexErrors;
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Board Manager")
                            .setMessage(message)
                            .setPositiveButton("Manage URLs", (d, w) -> showBoardManagerUrls())
                            .setNegativeButton("Close", (d, w) -> { }).show();
                    status.setText("Board Manager catalogue unavailable.");
                    return;
                }
                showBoardManagerCatalogueEntries(entries, indexErrors);
            });
        }, "AP-IDE-board-manager-catalogue");
        worker.setDaemon(true);
        worker.start();
    }

    private void showBoardManagerCatalogueEntries(
            List<ArduinoPlatformCatalog.PlatformVersion> entries, String indexErrors) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(8), dp(12), dp(4));
        TextView source = new TextView(this);
        source.setText("Official Arduino index plus additional Boards Manager URLs\n"
                + entries.size() + " latest platform entries");
        source.setTextSize(12);
        panel.addView(source, new LinearLayout.LayoutParams(-1, -2));

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search cores, SDKs, boards or architectures");
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        panel.addView(search, new LinearLayout.LayoutParams(-1, -2));

        ListView list = new ListView(this);
        List<ArduinoPlatformCatalog.PlatformVersion> visible = new ArrayList<>(entries);
        List<String> labels = new ArrayList<>();
        for (ArduinoPlatformCatalog.PlatformVersion p : visible) labels.add(boardManagerLabel(p));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, labels);
        list.setAdapter(adapter);
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Board Manager — Cores & SDKs")
                .setView(panel)
                .setNegativeButton("Close", (d, w) -> { })
                .create();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                visible.clear();
                labels.clear();
                for (ArduinoPlatformCatalog.PlatformVersion p : entries) {
                    String searchable = (p.packageName + " " + p.packageId + " " + p.name + " "
                            + p.version + " " + p.architecture + " " + p.boards)
                            .toLowerCase(java.util.Locale.ROOT);
                    if (query.isEmpty() || searchable.contains(query)) {
                        visible.add(p);
                        labels.add(boardManagerLabel(p));
                    }
                }
                adapter.notifyDataSetChanged();
                source.setText("Official Arduino index plus additional Boards Manager URLs\n"
                        + visible.size() + " matching platform entries");
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            ArduinoPlatformCatalog.PlatformVersion platform = visible.get(position);
            selectBoardManagerPlatform(platform, indexErrors);
        });
        dialog.show();
        dialog.getWindow().setLayout(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.82));
        status.setText("Board Manager ready: " + entries.size() + " latest core/SDK entries.");
    }

    private String boardManagerLabel(ArduinoPlatformCatalog.PlatformVersion p) {
        String label = p.name + " " + p.version + "\n" + p.packageName + " · "
                + p.architecture + " · " + p.packageId;
        if (!p.boards.isEmpty()) label += "\nBoards: " + String.join(", ", p.boards.subList(0, Math.min(3, p.boards.size())));
        if (p.url.isEmpty()) label += "\nArchive unavailable";
        return label;
    }

    private void selectBoardManagerPlatform(ArduinoPlatformCatalog.PlatformVersion platform, String indexErrors) {
        boolean complete = ArduinoPlatformCatalog.isInstallMetadataComplete(platform);
        getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE).edit()
                .putString("package_name", platform.packageName)
                .putString("package_id", platform.packageId)
                .putString("platform_name", platform.name)
                .putString("platform_version", platform.version)
                .putString("platform_architecture", platform.architecture)
                .putString("platform_url", platform.url)
                .putString("platform_checksum", platform.checksum)
                .putLong("platform_size_bytes", platform.sizeBytes)
                .putBoolean("install_metadata_complete", complete)
                .putString("install_state", "NOT_INSTALLED")
                .apply();
        String message = platform.label()
                + "\n\nArchive metadata: " + (complete ? "complete" : "incomplete; installation will be blocked")
                + "\nTool dependencies declared: " + platform.toolDependencies.size()
                + "\n\nSelecting a core does not mean its Android compiler tools are compatible.";
        if (indexErrors != null && !indexErrors.isEmpty()) {
            message += "\n\nSome package indexes failed to load:\n" + indexErrors;
        }
        new AlertDialog.Builder(this)
                .setTitle("Select core / SDK")
                .setMessage(message)
                .setNegativeButton("Close", (d, w) -> {
                    status.setText("Selected " + platform.name + " " + platform.version + ".");
                })
                .setPositiveButton("Download & install", (d, w) -> confirmInstallSelectedCore())
                .show();
        status.setText("Selected " + platform.name + " " + platform.version + ".");
    }

    private void showSdkManagerDialog() {
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String selectedName = prefs.getString("platform_name", "");
        String selectedVersion = prefs.getString("platform_version", "");
        String installState = prefs.getString("install_state", "NOT_INSTALLED");
        android.content.SharedPreferences boardPrefs = getSharedPreferences(BOARD_PREFS, MODE_PRIVATE);
        String boardName = getSelectedBoardType();
        String boardArchitecture = boardPrefs.getString("selected_board_architecture", "");
        String boardCorePackage = boardPrefs.getString("selected_board_core_package", "");
        String summary = "Board: " + boardName
                + (boardArchitecture.isEmpty() ? "" : "\nArchitecture hint: " + boardArchitecture)
                + (boardCorePackage.isEmpty() ? "" : "\nCore package hint: " + boardCorePackage)
                + (selectedName.isEmpty()
                    ? "\n\nNo core version selected."
                    : "\n\nSelected: " + selectedName + " " + selectedVersion
                        + "\nState: " + installState.replace('_', ' '))
                + "\n\nBoard/core hints are metadata only; no toolchain files are installed.";
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(8), dp(16), dp(4));
        TextView selected = new TextView(this);
        selected.setText(summary);
        selected.setTextSize(14);
        panel.addView(selected, new LinearLayout.LayoutParams(-1, -2));
        Button urls = new Button(this);
        urls.setText("Manage Boards Manager URLs");
        panel.addView(urls, new LinearLayout.LayoutParams(-1, -2));
        Button boardManager = new Button(this);
        boardManager.setText("Board Manager");
        panel.addView(boardManager, new LinearLayout.LayoutParams(-1, -2));
        Button refresh = new Button(this);
        refresh.setText("Refresh package catalogue");
        panel.addView(refresh, new LinearLayout.LayoutParams(-1, -2));
        Button state = new Button(this);
        state.setText("Selected core / installation state");
        panel.addView(state, new LinearLayout.LayoutParams(-1, -2));
        Button clearCore = new Button(this);
        clearCore.setText("Clear selected core");
        panel.addView(clearCore, new LinearLayout.LayoutParams(-1, -2));
        Button installedCores = new Button(this);
        installedCores.setText("Installed core versions");
        panel.addView(installedCores, new LinearLayout.LayoutParams(-1, -2));
        Button validateCore = new Button(this);
        validateCore.setText("Validate selected core metadata");
        panel.addView(validateCore, new LinearLayout.LayoutParams(-1, -2));
        Button dependencyCheck = new Button(this);
        dependencyCheck.setText("Check Android install requirements");
        panel.addView(dependencyCheck, new LinearLayout.LayoutParams(-1, -2));
        Button installCore = new Button(this);
        installCore.setText("Download, validate & install core (experimental)");
        panel.addView(installCore, new LinearLayout.LayoutParams(-1, -2));
        Button inspectTransaction = new Button(this);
        inspectTransaction.setText("Inspect interrupted install transaction");
        panel.addView(inspectTransaction, new LinearLayout.LayoutParams(-1, -2));
        Button compatibility = new Button(this);
        compatibility.setText("Local toolchain compatibility");
        panel.addView(compatibility, new LinearLayout.LayoutParams(-1, -2));
        Button hardwareSources = new Button(this);
        hardwareSources.setText("Install bundled Arduino hardware and tools");
        panel.addView(hardwareSources, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Manage SDKs / Cores")
                .setView(panel)
                .setNegativeButton("Close", (d, w) -> { })
                .create();
        urls.setOnClickListener(v -> {
            dialog.dismiss();
            showBoardManagerUrls();
        });
        boardManager.setOnClickListener(v -> {
            dialog.dismiss();
            showBoardManagerCatalogue();
        });
        refresh.setOnClickListener(v -> {
            dialog.dismiss();
            refreshPackageIndexes(refresh);
        });
        state.setOnClickListener(v -> showSelectedPlatformState());
        clearCore.setOnClickListener(v -> confirmClearSelectedCore());
        installedCores.setOnClickListener(v -> showInstalledCoresDialog());
        validateCore.setOnClickListener(v -> validateSelectedCoreMetadata());
        dependencyCheck.setOnClickListener(v -> checkSelectedCoreAndroidRequirements());
        installCore.setOnClickListener(v -> confirmInstallSelectedCore());
        inspectTransaction.setOnClickListener(v -> inspectCoreInstallTransaction());
        compatibility.setOnClickListener(v -> showLocalToolchainCompatibility());
        hardwareSources.setOnClickListener(v -> installBundledArduinoHardwareSources());
        dialog.show();
    }

    /**
     * Extracts the checked-in ArduinoHardware source bundle to private app storage.
     * This makes repository board/core/library sources available without treating them as
     * compiler executables or claiming that a usable toolchain is installed.
     */
    private void installBundledArduinoHardwareSources() {
        status.setText("Installing bundled Arduino hardware and tools…");
        Thread worker = new Thread(() -> {
            ArduinoHardwareBundleInstaller.Result result = null;
            String failure = null;
            try (InputStream input = getAssets().open(ArduinoHardwareBundleInstaller.ASSET_NAME)) {
                File root = new File(getFilesDir(), "arduino");
                result = ArduinoHardwareBundleInstaller.install(input, root);
            } catch (Exception e) {
                failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final ArduinoHardwareBundleInstaller.Result installed = result;
            final String problem = failure;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (problem != null) {
                    status.setText("Arduino hardware source installation failed.");
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Arduino hardware sources")
                            .setMessage(problem + "\n\nExisting files were preserved for inspection.")
                            .setPositiveButton("OK", (d, w) -> { }).show();
                    return;
                }
                File root = installed.directory;
                String message = installed.alreadyInstalled
                        ? "The bundled hardware source version is already installed."
                        : "Installed " + installed.files + " source/support files ("
                            + String.format(java.util.Locale.ROOT, "%.1f MiB", installed.expandedBytes / (1024.0 * 1024.0))
                            + ").";
                message += "\nLocation: " + root.getAbsolutePath()
                        + "\n\nThese files include board definitions, core/library source, headers and SDK libraries. "
                        + "They do not include the missing Android ARM64 compiler/uploader toolchain, so this step alone does not enable sketch compilation.";
                status.setText(installed.alreadyInstalled
                        ? "Arduino hardware sources are already installed."
                        : "Arduino hardware sources installed.");
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Arduino hardware sources")
                        .setMessage(message)
                        .setPositiveButton("OK", (d, w) -> { }).show();
            });
        }, "apide-hardware-bundle-install");
        worker.start();
    }

    /** Lists durable core inventory entries and allows inventory-only enable/disable. */
    private void showInstalledCoresDialog() {
        status.setText("Loading installed core versions…");
        Thread worker = new Thread(() -> {
            List<ArduinoCoreInventory.Entry> entries = new java.util.ArrayList<>();
            String failure = null;
            try {
                File root = new File(getFilesDir(), "arduino");
                entries.addAll(new ArduinoCoreInventory(new File(root, "cores"),
                        new File(root, "core-inventory.properties")).list());
            } catch (Exception e) {
                failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String problem = failure;
            final List<ArduinoCoreInventory.Entry> result = new java.util.ArrayList<>(entries);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (problem != null) {
                    showPlannedFeature("Installed core inventory error", problem);
                    return;
                }
                if (result.isEmpty()) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Installed Core Versions")
                            .setMessage("No validated Arduino cores are installed in AP-IDE private storage.")
                            .setPositiveButton("OK", (d, w) -> { }).show();
                    status.setText("No installed core versions.");
                    return;
                }
                String[] labels = new String[result.size()];
                for (int i = 0; i < result.size(); i++) {
                    ArduinoCoreInventory.Entry entry = result.get(i);
                    labels[i] = entry.packageId + " · " + entry.version + " · " + entry.architecture
                            + (entry.enabled ? "" : " · disabled");
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Installed Core Versions")
                        .setItems(labels, (d, i) -> {
                            ArduinoCoreInventory.Entry entry = result.get(i);
                            String message = "Package: " + entry.packageId
                                    + "\nVersion: " + entry.version
                                    + "\nArchitecture: " + entry.architecture
                                    + "\nState: " + (entry.enabled ? "enabled" : "disabled")
                                    + "\nArchive SHA-256: " + entry.archiveSha256
                                    + "\nDirectory: " + entry.directory
                                    + "\nBoard IDs: " + (entry.boardIds.isEmpty()
                                        ? "not supplied by package index" : String.join(", ", entry.boardIds))
                                    + "\n\nEnable/disable changes inventory state only. It does not make compiler tools executable or enable compilation.";
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle(entry.packageId + " " + entry.version)
                                    .setMessage(message)
                                    .setPositiveButton(entry.enabled ? "Disable" : "Enable", (x, y) -> {
                                        status.setText("Updating core inventory…");
                                        Thread update = new Thread(() -> {
                                            String updateFailure = null;
                                            try {
                                                File root = new File(getFilesDir(), "arduino");
                                                new ArduinoCoreInventory(new File(root, "cores"),
                                                        new File(root, "core-inventory.properties"))
                                                        .setEnabled(entry.packageId, entry.version, !entry.enabled);
                                            } catch (Exception e) {
                                                updateFailure = e.getMessage() == null
                                                        ? e.getClass().getSimpleName() : e.getMessage();
                                            }
                                            final String updateProblem = updateFailure;
                                            new Handler(Looper.getMainLooper()).post(() -> {
                                                if (updateProblem != null) {
                                                    showPlannedFeature("Could not update core state", updateProblem);
                                                } else {
                                                    status.setText("Core inventory state updated; compiler integration remains pending.");
                                                    showInstalledCoresDialog();
                                                }
                                            });
                                        }, "ap-ide-core-inventory-update");
                                        update.setDaemon(true);
                                        update.start();
                                    })
                                    .setNegativeButton("Close", (x, y) -> { }).show();
                        })
                        .setNegativeButton("Close", (d, w) -> { }).show();
                status.setText("Installed core versions: " + result.size());
            });
        }, "ap-ide-installed-cores");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Read-only view of the durable install journal. It deliberately never clears the journal
     * or deletes staged files because recovery/rollback requires a verified reconciliation plan.
     */
    private void inspectCoreInstallTransaction() {
        String report;
        try {
            File root = new File(getFilesDir(), "arduino");
            File journalFile = new File(root, "install-journal.properties");
            CustomPackageInstallJournal journal = new CustomPackageInstallJournal(journalFile);
            CustomPackageInstallJournal.Transaction tx = journal.read();
            if (tx == null) {
                report = "No active install transaction journal was found.\n\nOrphaned files may still exist if a failure occurred before the journal was created; this diagnostic does not scan or delete them.";
            } else {
                File staging = new File(tx.stagingPath);
                File destination = new File(tx.destinationPath);
                report = "Install transaction requires inspection.\n"
                        + "Package: " + tx.packageId + "\nVersion: " + tx.version
                        + "\nStage: " + tx.stage
                        + "\nStaging path: " + tx.stagingPath + " (exists: " + staging.exists() + ")"
                        + "\nDestination path: " + tx.destinationPath + " (exists: " + destination.exists() + ")"
                        + "\n\nAP-IDE has not automatically resumed, deleted, or rolled back these files. Do not manually execute extracted content. Retry is blocked until this transaction is safely reconciled.";
            }
        } catch (Exception e) {
            report = "The install journal could not be read safely. No files were changed.\n"
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                    + "\n\nDo not delete the journal or staged files until the transaction state has been inspected.";
        }
        new AlertDialog.Builder(this)
                .setTitle("Install transaction status")
                .setMessage(report)
                .setPositiveButton("OK", (d, w) -> { })
                .show();
    }

    /**
     * Starts the guarded archive-to-core workflow after an explicit user confirmation.
     * Tool archives are currently staged and inspected but are not installed as an executable toolchain.
     */
    private void confirmInstallSelectedCore() {
        new AlertDialog.Builder(this)
                .setTitle("Experimental core installation")
                .setMessage("AP-IDE will download the selected platform archive and its exact Android-host tool dependencies, verify checksums, inspect ZIP contents, and install the platform directory into private app storage. Tool archives are not yet activated or made executable, so this does NOT enable sketch compilation. Unsafe or unresolved Android dependencies block the workflow. Continue?")
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Continue", (d, w) -> installSelectedCore())
                .show();
    }

    private void installSelectedCore() {
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String wantedPackage = prefs.getString("package_id", "");
        String wantedName = prefs.getString("platform_name", "");
        String wantedVersion = prefs.getString("platform_version", "");
        String wantedArchitecture = prefs.getString("platform_architecture", "");
        if (wantedPackage.isEmpty() || wantedName.isEmpty() || wantedVersion.isEmpty()
                || wantedArchitecture.isEmpty()) {
            showPlannedFeature("Core installation blocked", "Select an exact core package, name, version and architecture first.");
            return;
        }
        List<String> urls = BoardManagerUrlStore.load(this);
        if (urls.isEmpty()) {
            showPlannedFeature("Core installation blocked", "Add a Boards Manager URL and refresh the package catalogue first.");
            return;
        }
        String abi = android.os.Build.SUPPORTED_ABIS != null && android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "unknown";
        String host = "android-" + abi.toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        status.setText("Downloading and validating selected core metadata…");
        Thread worker = new Thread(() -> {
            String report;
            boolean installed = false;
            File transactionRoot = null;
            CustomPackageInstallJournal journal = null;
            try {
                List<String> documents = new java.util.ArrayList<>();
                StringBuilder indexErrors = new StringBuilder();
                for (String url : urls) {
                    try {
                        documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                    } catch (Exception e) {
                        if (indexErrors.length() > 0) indexErrors.append("\n");
                        indexErrors.append(url).append(": ")
                                .append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    }
                }
                if (documents.isEmpty()) throw new java.io.IOException("No configured package index could be fetched.");
                List<ArduinoPlatformCatalog.PlatformVersion> platforms = ArduinoPlatformCatalog.parse(documents);
                ArduinoPlatformCatalog.PlatformVersion selected = null;
                for (ArduinoPlatformCatalog.PlatformVersion p : platforms) {
                    if (wantedPackage.equals(p.packageId) && wantedName.equals(p.name)
                            && wantedVersion.equals(p.version) && wantedArchitecture.equals(p.architecture)) {
                        if (selected != null) throw new java.io.IOException("Selected platform identity is ambiguous across indexes.");
                        selected = p;
                    }
                }
                if (selected == null) throw new java.io.IOException("Exact selected platform was not found in the refreshed indexes; refresh and select it again.");
                if (!ArduinoPlatformCatalog.isInstallMetadataComplete(selected)) {
                    throw new java.io.IOException("Platform archive metadata is incomplete or unsafe.");
                }
                ArduinoToolDependencyResolver.Resolution tools =
                        ArduinoToolDependencyResolver.resolve(selected, documents, host);
                if (!tools.isComplete()) {
                    throw new java.io.IOException("Install blocked: exact Android-host dependencies are unresolved or unsafe. " + tools.summary());
                }

                File arduinoRoot = new File(getFilesDir(), "arduino");
                File coreRoot = new File(arduinoRoot, "cores");
                File inventoryFile = new File(arduinoRoot, "core-inventory.properties");
                File journalFile = new File(arduinoRoot, "install-journal.properties");
                journal = new CustomPackageInstallJournal(journalFile);
                CustomPackageInstallJournal.Transaction previous = journal.read();
                if (previous != null) {
                    throw new java.io.IOException("An earlier install transaction remains in state " + previous.stage
                            + ". Resolve or inspect that transaction before starting another; AP-IDE will not overwrite it.");
                }

                String transactionId = java.util.UUID.randomUUID().toString();
                transactionRoot = new File(new File(arduinoRoot, "transactions"), transactionId);
                File stagingDirectory = new File(transactionRoot, "staging");
                // Extraction is nested under the transaction staging root so the installer can
                // prove that the platform directory originated inside the journaled transaction.
                File extractionRoot = new File(stagingDirectory, "extracted");
                String destinationName = (selected.packageId + "_" + selected.architecture + "_" + selected.version)
                        .replaceAll("[^A-Za-z0-9._-]", "_");
                if (destinationName.length() > 180) destinationName = destinationName.substring(0, 180);
                File destination = new File(coreRoot, destinationName);

                ArduinoArtifactBatchStager.Result staged = ArduinoArtifactBatchStager.stage(
                        selected, tools, stagingDirectory, destination, journal);
                ArduinoCorePreparationPipeline.Result prepared =
                        ArduinoCorePreparationPipeline.prepare(staged, journal, extractionRoot);
                ArduinoCoreInventory inventory = new ArduinoCoreInventory(coreRoot, inventoryFile);
                ArduinoCoreInstallPipeline.Result result = ArduinoCoreInstallPipeline.install(
                        selected, staged, prepared, journal, inventory, coreRoot);
                // The install pipeline commits the journal after the inventory is durable.
                journal.clear();
                installed = true;
                report = "Platform directory installed and registered.\nPackage: " + result.packageId
                        + "\nVersion: " + result.version
                        + "\nDirectory: " + result.installedDirectory
                        + "\n\nImportant: tool archives were downloaded and validated, but are not installed/activated as an Android compiler toolchain. Compilation and upload remain unavailable.";
            } catch (Exception e) {
                report = "Core installation did not complete.\n"
                        + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                        + "\n\nTransaction data and journal have been preserved for inspection; do not manually execute extracted files.";
                if (journal != null) {
                    try {
                        CustomPackageInstallJournal.Transaction tx = journal.read();
                        if (tx != null) report += "\nTransaction state: " + tx.stage;
                    } catch (Exception ignored) {
                        report += "\nTransaction state could not be read safely.";
                    }
                }
            }
            final String finalReport = report;
            final boolean success = installed;
            new Handler(Looper.getMainLooper()).post(() -> {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(success ? "Core platform installed" : "Core installation stopped")
                        .setMessage(finalReport)
                        .setPositiveButton("OK", (d, w) -> { }).show();
                status.setText(success ? "Core platform installed; compiler toolchain integration remains pending."
                        : "Core installation stopped safely; inspect transaction state before retrying.");
            });
        }, "ap-ide-core-install");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Read-only install preflight. It deliberately requires exact Android-host matches;
     * it does not substitute desktop Linux binaries for Android executables.
     */
    private void checkSelectedCoreAndroidRequirements() {
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String wantedPackage = prefs.getString("package_id", "");
        String wantedName = prefs.getString("platform_name", "");
        String wantedVersion = prefs.getString("platform_version", "");
        String wantedArchitecture = prefs.getString("platform_architecture", "");
        if (wantedPackage.isEmpty() || wantedName.isEmpty() || wantedVersion.isEmpty()) {
            showPlannedFeature("Android install requirements", "Select a core version first.");
            return;
        }
        List<String> urls = BoardManagerUrlStore.load(this);
        if (urls.isEmpty()) {
            showPlannedFeature("Android install requirements", "Add a Boards Manager URL and refresh the package catalogue first.");
            return;
        }
        String abi = android.os.Build.SUPPORTED_ABIS != null && android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "unknown";
        // This is an explicit Android host label, not a guessed Arduino desktop-host alias.
        String host = "android-" + abi.toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        status.setText("Checking exact Android tool dependencies…");
        Thread worker = new Thread(() -> {
            List<String> documents = new java.util.ArrayList<>();
            StringBuilder errors = new StringBuilder();
            for (String url : urls) {
                try {
                    documents.add(ArduinoPackageIndexClient.fetchIndexJson(url));
                } catch (Exception e) {
                    if (errors.length() > 0) errors.append("\n");
                    errors.append(url).append(": ")
                            .append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
            }
            String report;
            try {
                if (documents.isEmpty()) {
                    report = "No package indexes could be fetched; no installability conclusion can be made.";
                } else {
                    List<ArduinoPlatformCatalog.PlatformVersion> platforms = ArduinoPlatformCatalog.parse(documents);
                    ArduinoPlatformCatalog.PlatformVersion selected = null;
                    for (ArduinoPlatformCatalog.PlatformVersion p : platforms) {
                        if (wantedPackage.equals(p.packageId) && wantedName.equals(p.name)
                                && wantedVersion.equals(p.version) && wantedArchitecture.equals(p.architecture)) {
                            if (selected != null) throw new java.io.IOException("Selected platform identity is ambiguous across configured indexes.");
                            selected = p;
                        }
                    }
                    if (selected == null) {
                        report = "The exact selected platform is no longer present in the refreshed indexes. Refresh the catalogue and select it again.";
                    } else {
                        ArduinoToolDependencyResolver.Resolution resolution =
                                ArduinoToolDependencyResolver.resolve(selected, documents, host);
                        StringBuilder out = new StringBuilder();
                        out.append("Selected: ").append(selected.name).append(" ").append(selected.version)
                                .append("\nDevice ABI: ").append(abi)
                                .append("\nRequired host label checked exactly: ").append(host)
                                .append("\nPlatform archive metadata: ")
                                .append(ArduinoPlatformCatalog.isInstallMetadataComplete(selected)
                                        ? "valid HTTPS/SHA-256/size fields" : "incomplete or unsafe");
                        out.append("\n\n").append(resolution.summary());
                        if (resolution.isComplete() && ArduinoPlatformCatalog.isInstallMetadataComplete(selected)) {
                            out.append("\n\nPreflight: all declared dependencies have exact metadata for this Android host. Archive staging and installation have not been run.");
                        } else {
                            out.append("\n\nPreflight: installation is blocked. AP-IDE will not substitute desktop binaries for Android-native tools.");
                        }
                        report = out.toString();
                    }
                }
            } catch (Exception e) {
                report = "Could not complete install preflight: "
                        + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            if (errors.length() > 0) report += "\n\nIndex fetch errors:\n" + errors;
            final String finalReport = report;
            new Handler(Looper.getMainLooper()).post(() -> {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Android install requirements")
                        .setMessage(finalReport)
                        .setPositiveButton("OK", (d, w) -> { }).show();
                status.setText("Android install requirements checked; no files were downloaded or installed.");
            });
        }, "ap-ide-android-install-preflight");
        worker.setDaemon(true);
        worker.start();
    }

    private void validateSelectedCoreMetadata() {
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String packageName = prefs.getString("package_name", "");
        String packageId = prefs.getString("package_id", "");
        String platformName = prefs.getString("platform_name", "");
        String version = prefs.getString("platform_version", "");
        String architecture = prefs.getString("platform_architecture", "");
        String url = prefs.getString("platform_url", "");
        String checksum = prefs.getString("platform_checksum", "");
        long sizeBytes = prefs.getLong("platform_size_bytes", 0L);
        if (platformName.trim().isEmpty() || version.trim().isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Core metadata check")
                    .setMessage("No platform version is selected. Refresh the package catalogue and select a core version first.")
                    .setPositiveButton("OK", (d, w) -> { })
                    .show();
            return;
        }
        ArduinoArtifactMetadata metadata = ArduinoArtifactMetadata.parse(url, checksum, sizeBytes);
        String detail = "Package: " + packageName + (packageId.isEmpty() ? "" : " (" + packageId + ")")
                + "\nPlatform: " + platformName
                + "\nVersion: " + version
                + "\nArchitecture: " + architecture
                + "\nArchive size: " + (sizeBytes > 0 ? sizeBytes + " bytes" : "missing")
                + "\nHTTPS archive URL: " + (metadata != null ? "valid" : "invalid or incomplete")
                + "\nSHA-256 metadata: " + (metadata != null ? "valid" : "invalid or incomplete")
                + "\n\nThis check validates only the selected platform archive metadata. "
                + "It does not resolve tool dependencies, download files, install a core, or prove that its compiler can run on Android.";
        new AlertDialog.Builder(this)
                .setTitle(metadata != null ? "Core metadata is valid" : "Core metadata needs attention")
                .setMessage(detail)
                .setPositiveButton("OK", (d, w) -> { })
                .show();
    }

    private void showLocalToolchainCompatibility() {
        String abi = "unknown";
        String[] supportedAbis = android.os.Build.SUPPORTED_ABIS;
        if (supportedAbis != null && supportedAbis.length > 0) abi = supportedAbis[0];
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String selected = prefs.getString("platform_name", "");
        String version = prefs.getString("platform_version", "");
        String detail = "Device ABI: " + abi
                + "\nSelected core: " + (selected.isEmpty() ? "none" : selected + " " + version)
                + "\n\nExample host check (aarch64-linux-gnu): "
                + ArduinoToolchainHostSupport.compatibilityMessage("aarch64-linux-gnu", abi)
                + "\n\nAP-IDE has not installed or inspected any compiler/tool archives. "
                + "This check is a diagnostic example only: package host labels and device ABI "
                + "do not prove that a compiler can run on Android. Core installation and compilation remain disabled.";
        new AlertDialog.Builder(this)
                .setTitle("Local toolchain compatibility")
                .setMessage(detail)
                .setPositiveButton("OK", (d, w) -> { })
                .show();
    }

    private void confirmClearSelectedCore() {
        new AlertDialog.Builder(this)
                .setTitle("Clear selected core?")
                .setMessage("This removes the saved core version and archive metadata from AP-IDE. "
                        + "It does not delete installed files; core installation is not enabled yet.")
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Clear core", (d, w) -> {
                    android.content.SharedPreferences prefs =
                            getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
                    prefs.edit()
                            .remove("package_name")
                            .remove("package_id")
                            .remove("platform_name")
                            .remove("platform_version")
                            .remove("platform_architecture")
                            .remove("platform_url")
                            .remove("platform_checksum")
                            .remove("platform_size_bytes")
                            .remove("install_metadata_complete")
                            .putString("install_state", "NOT_INSTALLED")
                            .apply();
                    status.setText("Selected core cleared. Choose a board and core version when ready.");
                })
                .show();
    }

    private void showSelectedPlatformState() {
        android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
        String packageId = prefs.getString("package_id", "");
        String name = prefs.getString("platform_name", "");
        String version = prefs.getString("platform_version", "");
        String architecture = prefs.getString("platform_architecture", "");
        String state = prefs.getString("install_state", "NOT_INSTALLED");
        if (name.isEmpty() || version.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Core selection and installation state")
                    .setMessage("No platform version is selected. Refresh the package catalogue and choose a version first.")
                    .setPositiveButton("OK", (d, w) -> { }).show();
            return;
        }
        status.setText("Checking selected core against installed inventory…");
        Thread worker = new Thread(() -> {
            ArduinoCoreInventory.Entry installed = null;
            String inventoryError = null;
            try {
                File root = new File(getFilesDir(), "arduino");
                List<ArduinoCoreInventory.Entry> entries = new ArduinoCoreInventory(
                        new File(root, "cores"), new File(root, "core-inventory.properties")).list();
                String inventoryId = packageId + ":" + architecture;
                for (ArduinoCoreInventory.Entry entry : entries) {
                    if (entry.packageId.equals(inventoryId) && entry.version.equals(version)) {
                        installed = entry;
                        break;
                    }
                }
            } catch (Exception e) {
                inventoryError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final ArduinoCoreInventory.Entry found = installed;
            final String failure = inventoryError;
            new Handler(Looper.getMainLooper()).post(() -> {
                String detail = "Package: " + prefs.getString("package_name", "")
                        + (packageId.isEmpty() ? "" : " (" + packageId + ")")
                        + "\nPlatform: " + name
                        + "\nVersion: " + version
                        + "\nArchitecture: " + architecture
                        + "\nSaved selection state: " + state;
                if (failure != null) {
                    detail += "\n\nInventory check failed: " + failure;
                } else if (found != null) {
                    detail += "\n\nInstalled inventory: " + (found.enabled ? "present and enabled" : "present but disabled")
                            + "\nDirectory: " + found.directory
                            + "\nArchive SHA-256: " + found.archiveSha256;
                } else {
                    detail += "\n\nInstalled inventory: this exact package/version is not registered.";
                }
                detail += "\n\nAn inventory entry proves only that a structurally validated platform directory is recorded. "
                        + "It does not prove toolchain compatibility or that compilation/uploading works.";
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Core selection and installation state")
                        .setMessage(detail)
                        .setPositiveButton("OK", (d, w) -> { }).show();
                status.setText(failure == null
                        ? (found == null ? "Selected core is not in the installed inventory."
                            : "Selected core inventory entry found.")
                        : "Could not read selected core inventory.");
            });
        }, "ap-ide-selected-core-state");
        worker.setDaemon(true);
        worker.start();
    }

    private void showPlatformVersionPicker(List<String> documents) {
        final List<ArduinoPlatformCatalog.PlatformVersion> platforms;
        try {
            platforms = ArduinoPlatformCatalog.parse(documents);
        } catch (org.json.JSONException invalid) {
            showPlannedFeature("Package catalogue", "Could not parse platform versions: " + invalid.getMessage());
            return;
        }
        String selectedBoard = getSelectedBoardType();
        List<ArduinoPlatformCatalog.PlatformVersion> boardMatches =
                BoardProfileCatalog.filterPlatforms(platforms, selectedBoard);
        final List<ArduinoPlatformCatalog.PlatformVersion> availablePlatforms;
        if (!BoardProfileCatalog.find(selectedBoard).corePackage.isEmpty()) {
            if (boardMatches.isEmpty()) {
                showPlannedFeature("No matching core in catalogue",
                        "Selected board: " + selectedBoard
                                + "\nExpected core package: "
                                + BoardProfileCatalog.find(selectedBoard).corePackage
                                + "\n\nNone of the currently loaded package indexes contains that exact package and architecture. Add the correct Boards Manager URL or choose another board profile, then refresh the catalogue.");
                return;
            }
            availablePlatforms = boardMatches;
        } else {
            // For custom boards, filter against board names published by the indexes.
            // filterPlatforms falls back to the full catalogue when an index has no board metadata.
            availablePlatforms = boardMatches;
        }
        String[] labels = new String[availablePlatforms.size()];
        for (int i = 0; i < availablePlatforms.size(); i++) labels[i] = availablePlatforms.get(i).label();
        new AlertDialog.Builder(this)
                .setTitle("Select Arduino core version" + (BoardProfileCatalog.find(selectedBoard).corePackage.isEmpty()
                        ? "" : " · " + selectedBoard))
                .setItems(labels, (dialog, which) -> {
                    ArduinoPlatformCatalog.PlatformVersion platform = availablePlatforms.get(which);
                    boolean complete = ArduinoPlatformCatalog.isInstallMetadataComplete(platform);
                    android.content.SharedPreferences prefs = getSharedPreferences("ap_ide_sdk_selection", MODE_PRIVATE);
                    prefs.edit()
                            .putString("package_name", platform.packageName)
                            .putString("package_id", platform.packageId)
                            .putString("platform_name", platform.name)
                            .putString("platform_version", platform.version)
                            .putString("platform_architecture", platform.architecture)
                            .putString("platform_url", platform.url)
                            .putString("platform_checksum", platform.checksum)
                            .putLong("platform_size_bytes", platform.sizeBytes)
                            .putBoolean("install_metadata_complete", complete)
                            .putString("install_state", "NOT_INSTALLED")
                            .apply();
                    status.setText("Selected " + platform.name + " " + platform.version
                            + ". No core files installed.");
                    StringBuilder dependencyReport = new StringBuilder();
                    if (platform.toolDependencies.isEmpty()) {
                        dependencyReport.append("No tool dependencies declared in this index entry.");
                    } else {
                        for (ArduinoPlatformCatalog.ToolDependency dependency : platform.toolDependencies) {
                            if (dependencyReport.length() > 0) dependencyReport.append("\n");
                            dependencyReport.append("• ").append(dependency);
                        }
                    }
                    String message = platform.label()
                            + "\n\nDeclared tool dependencies:\n" + dependencyReport
                            + "\n\nPlatform archive metadata: " + (complete
                                ? "HTTPS URL, size and SHA-256 are present."
                                : "incomplete or unsupported; installation must remain blocked.")
                            + "\nState: NOT INSTALLED"
                            + "\n\nSelection is metadata only. Dependency archive resolution, platform archive validation, extraction, and installation are not yet enabled.";
                    new AlertDialog.Builder(this)
                            .setTitle("Core version selected")
                            .setMessage(message)
                            .setPositiveButton("OK", (d, w) -> { })
                            .show();
                })
                .setNegativeButton("Cancel", (dialog, which) -> { })
                .show();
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
            final List<String> loadedDocuments = new java.util.ArrayList<>(documents);
            new Handler(Looper.getMainLooper()).post(() -> {
                refreshButton.setEnabled(true);
                status.setText("Package indexes: " + successCount + " of "
                        + urls.size() + " loaded. Core installation is not enabled yet.");
                AlertDialog resultDialog = new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Merged board package catalogue")
                        .setMessage(finalReport)
                        .setPositiveButton("Choose core version", null)
                        .setNegativeButton("Close", (dialog, which) -> { })
                        .create();
                resultDialog.setOnShowListener(ignored -> {
                    Button choose = resultDialog.getButton(AlertDialog.BUTTON_POSITIVE);
                    choose.setEnabled(!loadedDocuments.isEmpty());
                    choose.setOnClickListener(v -> {
                        resultDialog.dismiss();
                        showPlatformVersionPicker(loadedDocuments);
                    });
                });
                resultDialog.show();
            });
        }, "AP-IDE-package-index-refresh");
        worker.start();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
