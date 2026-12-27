package org.airysdark.apide;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Minimal interactive USB serial monitor. It opens only a user-selected device and port;
 * it does not implement any board-specific bootloader or upload protocol.
 */
public final class UsbSerialMonitorDialog {
    private final Activity activity;
    private final UsbDevice device;
    private final int portIndex;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object ioLock = new Object();

    private AlertDialog dialog;
    private TextView stateView;
    private TextView outputView;
    private EditText baudInput;
    private EditText sendInput;
    private CheckBox appendNewline;
    private UsbDeviceConnection connection;
    private UsbSerialPort port;
    private Thread readerThread;
    private volatile boolean running;

    public UsbSerialMonitorDialog(Activity activity, UsbDevice device, int portIndex) {
        this.activity = activity;
        this.device = device;
        this.portIndex = portIndex;
    }

    public void show() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        stateView = new TextView(activity);
        stateView.setText("Disconnected. Choose a baud rate and tap Connect.");
        root.addView(stateView, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout baudRow = new LinearLayout(activity);
        baudRow.setOrientation(LinearLayout.HORIZONTAL);
        baudInput = new EditText(activity);
        baudInput.setSingleLine(true);
        baudInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        baudInput.setText("115200");
        baudInput.setHint("Baud rate");
        baudRow.addView(baudInput, new LinearLayout.LayoutParams(0, -2, 1));
        Button connectButton = new Button(activity);
        connectButton.setText("Connect");
        baudRow.addView(connectButton, new LinearLayout.LayoutParams(-2, -2));
        root.addView(baudRow, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(activity);
        outputView = new TextView(activity);
        outputView.setTextIsSelectable(true);
        outputView.setTextSize(12);
        outputView.setTypeface(android.graphics.Typeface.MONOSPACE);
        outputView.setText("(serial output appears here)\n");
        scroll.addView(outputView, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollParams.topMargin = dp(8);
        scrollParams.bottomMargin = dp(8);
        root.addView(scroll, scrollParams);

        sendInput = new EditText(activity);
        sendInput.setSingleLine(true);
        sendInput.setHint("Text to send");
        root.addView(sendInput, new LinearLayout.LayoutParams(-1, -2));
        appendNewline = new CheckBox(activity);
        appendNewline.setText("Append CR/LF when sending");
        appendNewline.setChecked(true);
        root.addView(appendNewline, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button sendButton = new Button(activity);
        sendButton.setText("Send");
        Button clearButton = new Button(activity);
        clearButton.setText("Clear");
        actions.addView(sendButton, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(clearButton, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        dialog = new AlertDialog.Builder(activity)
                .setTitle("USB Serial Monitor")
                .setView(root)
                .setNegativeButton("Close", (d, which) -> { })
                .create();
        dialog.setOnDismissListener(d -> closePort());
        connectButton.setOnClickListener(v -> connect());
        sendButton.setOnClickListener(v -> send());
        clearButton.setOnClickListener(v -> outputView.setText(""));
        dialog.show();
        dialog.getWindow().setLayout(
                Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(24), dp(560)),
                Math.min(activity.getResources().getDisplayMetrics().heightPixels - dp(80), dp(620)));
    }

    private void connect() {
        if (running) {
            appendOutput("Already connected or connecting.\n");
            return;
        }
        final int baud;
        try {
            baud = Integer.parseInt(baudInput.getText().toString().trim());
            if (baud < 300 || baud > 3000000) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            stateView.setText("Invalid baud rate. Enter a value from 300 to 3000000.");
            return;
        }
        UsbManager manager = (UsbManager) activity.getSystemService(Context.USB_SERVICE);
        if (manager == null || !manager.hasPermission(device)) {
            stateView.setText("USB permission is not granted. Close this dialog and select the device again.");
            return;
        }
        running = true;
        stateView.setText("Opening serial port at " + baud + " baud…");
        readerThread = new Thread(() -> {
            try {
                UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(device);
                if (driver == null || portIndex < 0 || portIndex >= driver.getPorts().size()) {
                    throw new IllegalStateException("The device or selected port is no longer available.");
                }
                UsbDeviceConnection openedConnection = manager.openDevice(device);
                if (openedConnection == null) {
                    throw new IllegalStateException("Android could not open the USB device.");
                }
                UsbSerialPort openedPort = driver.getPorts().get(portIndex);
                synchronized (ioLock) {
                    connection = openedConnection;
                    port = openedPort;
                    openedPort.open(openedConnection);
                    openedPort.setParameters(baud, UsbSerialPort.DATABITS_8,
                            UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                }
                postState("Connected · " + baud + " baud · 8-N-1");
                byte[] buffer = new byte[2048];
                while (running && !Thread.currentThread().isInterrupted()) {
                    int count;
                    synchronized (ioLock) {
                        if (!running || port == null) break;
                        count = port.read(buffer, 250);
                    }
                    if (count > 0) {
                        String text = new String(buffer, 0, count, StandardCharsets.UTF_8);
                        appendOutput(text);
                    }
                }
            } catch (Exception ex) {
                postState("Serial error: " + safeMessage(ex));
                appendOutput("\n[Serial error: " + safeMessage(ex) + "]\n");
            } finally {
                running = false;
                closePortResources();
            }
        }, "AP-IDE-USB-Serial");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void send() {
        String value = sendInput.getText().toString();
        if (value.isEmpty()) return;
        if (appendNewline.isChecked()) value += "\r\n";
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            synchronized (ioLock) {
                if (port == null || !running) {
                    stateView.setText("Not connected. Connect before sending.");
                    return;
                }
                port.write(bytes, 1000);
            }
            appendOutput("\n> " + value);
            sendInput.setText("");
        } catch (Exception ex) {
            stateView.setText("Send failed: " + safeMessage(ex));
        }
    }

    private void appendOutput(String value) {
        mainHandler.post(() -> {
            if (outputView == null || dialog == null || !dialog.isShowing()) return;
            outputView.append(value);
            // Keep the view bounded during long-running serial sessions.
            if (outputView.length() > 65536) {
                outputView.setText(outputView.getText().subSequence(
                        outputView.length() - 49152, outputView.length()));
            }
        });
    }

    private void postState(String value) {
        mainHandler.post(() -> {
            if (stateView != null && dialog != null && dialog.isShowing()) stateView.setText(value);
        });
    }

    private void closePort() {
        running = false;
        Thread thread = readerThread;
        if (thread != null) thread.interrupt();
        closePortResources();
    }

    private void closePortResources() {
        synchronized (ioLock) {
            if (port != null) {
                try { port.close(); } catch (Exception ignored) { }
                port = null;
            }
            if (connection != null) {
                try { connection.close(); } catch (Exception ignored) { }
                connection = null;
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        return message == null || message.trim().isEmpty()
                ? ex.getClass().getSimpleName() : message;
    }
}
