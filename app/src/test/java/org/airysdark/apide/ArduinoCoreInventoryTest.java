package org.airysdark.apide;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import static org.junit.Assert.*;

public class ArduinoCoreInventoryTest {
    private static final String HASH="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Test public void persistsValidatedCoreAndEnabledState() throws Exception {
        File base=Files.createTempDirectory("apide-core-inventory").toFile(), root=new File(base,"cores"), core=new File(root,"avr-1.8.6");
        assertTrue(core.mkdirs()); Files.write(new File(core,"platform.txt").toPath(),"name=Arduino AVR\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File registry=new File(base,"inventory.properties"); ArduinoCoreInventory inventory=new ArduinoCoreInventory(root,registry);
        inventory.registerValidated("arduino:avr","1.8.6","avr",Arrays.asList("uno","mega"),core,HASH);
        ArduinoCoreInventory.Entry loaded=new ArduinoCoreInventory(root,registry).list().get(0);
        assertEquals("arduino:avr",loaded.packageId);assertEquals(Arrays.asList("uno","mega"),loaded.boardIds);assertTrue(loaded.enabled);assertEquals(HASH,loaded.archiveSha256);
        inventory.setEnabled("arduino:avr","1.8.6",false);assertFalse(new ArduinoCoreInventory(root,registry).list().get(0).enabled);
        inventory.forget("arduino:avr","1.8.6");assertTrue(new ArduinoCoreInventory(root,registry).list().isEmpty());
        assertTrue("forgetting metadata must not delete core files",new File(core,"platform.txt").isFile());
    }

    @Test public void rejectsOutsideRootAndMissingPlatformFile() throws Exception {
        File base=Files.createTempDirectory("apide-core-outside").toFile(),root=new File(base,"cores"),outside=new File(base,"outside");assertTrue(outside.mkdirs());
        Files.write(new File(outside,"platform.txt").toPath(),"x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ArduinoCoreInventory inv=new ArduinoCoreInventory(root,new File(base,"inventory.properties"));
        try{inv.registerValidated("vendor:core","1.0.0","avr",Arrays.asList("uno"),outside,HASH);fail("outside root accepted");}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("private core root"));}
        File empty=new File(root,"empty");assertTrue(empty.mkdirs());
        try{inv.registerValidated("vendor:core","1.0.0","avr",Arrays.asList("uno"),empty,HASH);fail("missing platform.txt accepted");}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("platform.txt"));}
    }

    @Test public void rejectsUnsupportedInventoryFormat() throws Exception {
        File base=Files.createTempDirectory("apide-core-format").toFile(),root=new File(base,"cores");assertTrue(root.mkdirs());
        File registry=new File(base,"inventory.properties");Files.write(registry.toPath(),"formatVersion=99\ncount=0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try{new ArduinoCoreInventory(root,registry).list();fail("unsupported format accepted");}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("Unsupported"));}
    }
}
