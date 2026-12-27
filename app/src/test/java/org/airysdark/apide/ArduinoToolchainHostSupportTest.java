package org.airysdark.apide;

import org.junit.Test;

import static org.junit.Assert.*;

public class ArduinoToolchainHostSupportTest {
    @Test
    public void doesNotTreatLinuxArmAsAndroid() {
        assertEquals(ArduinoToolchainHostSupport.HostKind.DESKTOP_LINUX,
                ArduinoToolchainHostSupport.classify("aarch64-linux-gnu"));
        assertTrue(ArduinoToolchainHostSupport.compatibilityMessage(
                "aarch64-linux-gnu", "arm64-v8a").contains("not native Android"));
    }

    @Test
    public void identifiesExplicitAndroidHostAsCandidateNotGuaranteedSupport() {
        assertEquals(ArduinoToolchainHostSupport.HostKind.ANDROID_CANDIDATE,
                ArduinoToolchainHostSupport.classify("aarch64-linux-android"));
        assertEquals(ArduinoToolchainHostSupport.HostKind.ANDROID_CANDIDATE,
                ArduinoToolchainHostSupport.classify("android-arm64"));
        assertTrue(ArduinoToolchainHostSupport.compatibilityMessage(
                "aarch64-linux-android", "arm64-v8a").contains("not proof of compatibility"));
    }

    @Test
    public void androidMustBeACompleteHostToken() {
        assertEquals(ArduinoToolchainHostSupport.HostKind.OTHER,
                ArduinoToolchainHostSupport.classify("notandroid"));
        assertEquals(ArduinoToolchainHostSupport.HostKind.OTHER,
                ArduinoToolchainHostSupport.classify("androidish-aarch64"));
    }

    @Test
    public void rejectsDesktopOperatingSystemHosts() {
        assertEquals(ArduinoToolchainHostSupport.HostKind.WINDOWS,
                ArduinoToolchainHostSupport.classify("i686-mingw32"));
        assertEquals(ArduinoToolchainHostSupport.HostKind.MACOS,
                ArduinoToolchainHostSupport.classify("x86_64-apple-darwin"));
    }

    @Test
    public void unknownHostRemainsBlocked() {
        assertEquals(ArduinoToolchainHostSupport.HostKind.OTHER,
                ArduinoToolchainHostSupport.classify("some-custom-host"));
        assertTrue(ArduinoToolchainHostSupport.compatibilityMessage(
                "some-custom-host", null).contains("Keep installation blocked"));
    }
}
