package net.kdt.pojavlaunch.utils;
import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;
public class LimitedByteArrayOutputStreamTest {
    @Test public void acceptsExactLengthAndRejectsExcess() throws Exception {
        LimitedByteArrayOutputStream out = new LimitedByteArrayOutputStream(3);
        out.write(new byte[]{'a','b','c'});
        assertEquals("abc", out.asUtf8());
        try { out.write('d'); fail(); } catch (IOException expected) { }
        assertEquals("abc", out.asUtf8());
    }
    @Test public void rejectsOversizedBlockWithoutPartialWrite() throws Exception {
        LimitedByteArrayOutputStream out = new LimitedByteArrayOutputStream(2);
        try { out.write(new byte[]{'a','b','c'}); fail(); } catch (IOException expected) { }
        assertEquals("", out.asUtf8());
    }
}
