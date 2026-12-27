package org.airysdark.apide;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Enumerates USB serial devices supported by usb-serial-for-android. */
public final class UsbSerialDeviceCatalog {
    private UsbSerialDeviceCatalog() {}

    public static final class DeviceEntry {
        public final UsbDevice device;
        public final int portCount;
        public final String displayName;

        DeviceEntry(UsbDevice device, int portCount) {
            this.device = device;
            this.portCount = portCount;
            this.displayName = String.format(
                    java.util.Locale.ROOT,
                    "%s — VID %04X, PID %04X — %d port(s)",
                    device.getProductName() == null || device.getProductName().trim().isEmpty()
                            ? device.getDeviceName() : device.getProductName().trim(),
                    device.getVendorId(), device.getProductId(), portCount);
        }
    }

    /** Returns only devices recognized by the library's default USB serial driver table. */
    public static List<DeviceEntry> discover(UsbManager manager) {
        if (manager == null) return Collections.emptyList();
        List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
        List<DeviceEntry> entries = new ArrayList<>();
        for (UsbSerialDriver driver : drivers) {
            UsbDevice device = driver.getDevice();
            if (device != null) entries.add(new DeviceEntry(device, driver.getPorts().size()));
        }
        return Collections.unmodifiableList(entries);
    }
}
