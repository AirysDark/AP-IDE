package org.airysdark.apide;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import java.io.IOException;

/** STK500v1/Optiboot uploader for AVR targets that accept 128-byte flash pages. */
public final class Stk500v1Uploader {
    public static final int BAUD_UNO = 115200;
    public static final int BAUD_OLD_NANO = 57600;
    private static final int EOP = 0x20;
    private static final int INSYNC = 0x14;
    private static final int OK = 0x10;
    private static final int TIMEOUT_MS = 1500;

    public interface ProgressListener {
        void onProgress(int completedPages, int totalPages);
    }

    private Stk500v1Uploader() {}

    public static void upload(UsbSerialPort port, IntelHexParser.Image image, int baudRate,
            ProgressListener listener) throws IOException, InterruptedException {
        if (port == null || image == null || image.pages.isEmpty()) {
            throw new IllegalArgumentException("A connected serial port and non-empty HEX image are required.");
        }
        if (baudRate != BAUD_UNO && baudRate != BAUD_OLD_NANO) {
            throw new IllegalArgumentException("Select a supported AVR bootloader baud rate (115200 or 57600).");
        }
        if (image.lowestAddress < 0 || image.highestAddressExclusive > 32768) {
            throw new IllegalArgumentException("HEX image exceeds the 32 KiB ATmega328P flash address range.");
        }
        port.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
        port.setDTR(false);
        port.setRTS(false);
        Thread.sleep(100);
        port.setDTR(true);
        port.setRTS(true);
        Thread.sleep(250);
        synchronize(port);
        for (int i = 0; i < image.pages.size(); i++) {
            IntelHexParser.Page page = image.pages.get(i);
            if (page.data.length != 128 || (page.address & 1) != 0) {
                throw new IOException("STK500v1 uploader requires aligned 128-byte pages.");
            }
            int wordAddress = page.address >>> 1;
            command(port, new byte[] {0x55, (byte) wordAddress, (byte) (wordAddress >>> 8), (byte) EOP});
            expectSuccess(port, "LOAD_ADDRESS");
            byte[] frame = new byte[5 + page.data.length];
            frame[0] = 0x64;
            frame[1] = 0;
            frame[2] = (byte) page.data.length;
            frame[3] = 'F';
            System.arraycopy(page.data, 0, frame, 4, page.data.length);
            frame[frame.length - 1] = (byte) EOP;
            command(port, frame);
            expectSuccess(port, "PROG_PAGE");
            if (listener != null) listener.onProgress(i + 1, image.pages.size());
        }
        command(port, new byte[] {0x51, (byte) EOP});
        expectSuccess(port, "LEAVE_PROGMODE");
    }

    private static void synchronize(UsbSerialPort port) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                port.write(new byte[] {0x30, (byte) EOP}, TIMEOUT_MS);
                expectSuccess(port, "GET_SYNC");
                return;
            } catch (IOException e) {
                last = e;
                try { Thread.sleep(100); } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while synchronizing with bootloader.", interrupted);
                }
            }
        }
        throw new IOException("Could not synchronize with the AVR bootloader.", last);
    }

    private static void command(UsbSerialPort port, byte[] bytes) throws IOException {
        port.write(bytes, TIMEOUT_MS);
    }

    private static void expectSuccess(UsbSerialPort port, String command) throws IOException {
        byte[] response = new byte[2];
        byte[] chunk = new byte[2];
        int received = 0;
        long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000L;
        while (received < response.length && System.nanoTime() < deadline) {
            int count = port.read(chunk, TIMEOUT_MS);
            if (count > 0) {
                int copied = Math.min(count, response.length - received);
                System.arraycopy(chunk, 0, response, received, copied);
                received += copied;
            }
        }
        if (received != 2 || (response[0] & 255) != INSYNC || (response[1] & 255) != OK) {
            throw new IOException(command + " failed: expected STK_INSYNC/STK_OK response.");
        }
    }
}
