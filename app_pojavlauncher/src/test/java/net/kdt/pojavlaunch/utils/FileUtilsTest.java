package net.kdt.pojavlaunch.utils;

import org.junit.Test;
import static org.junit.Assert.*;

public class FileUtilsTest {
    @Test public void filenameDoesNotContainDirectorySeparator() {
        assertEquals("libexample.so", FileUtils.getFileName("jni/arm64-v8a/libexample.so"));
        assertEquals("installer.jar", FileUtils.getFileName("https://example.test/mod/installer.jar"));
        assertNull(FileUtils.getFileName(null));
        assertNull(FileUtils.getFileName("path/"));
    }
}
