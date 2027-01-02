package net.kdt.pojavlaunch.utils;
import org.junit.Test;
import java.io.*;
import static org.junit.Assert.*;
public class VerifiedTransferTest {
    @Test public void acceptsExactAndUnknownLengths() throws Exception {
        byte[] bytes={1,2,3};
        for (long length : new long[]{3,-1}) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            assertEquals(3,VerifiedTransfer.copy(new ByteArrayInputStream(bytes),out,new byte[2],length,null));
            assertArrayEquals(bytes,out.toByteArray());
        }
    }
    @Test public void refusesTruncatedOrExcessBody() throws Exception {
        for (int length : new int[]{2,4}) {
            try { VerifiedTransfer.copy(new ByteArrayInputStream(new byte[3]),new ByteArrayOutputStream(),new byte[2],length,null); fail(); }
            catch (IOException expected) { }
        }
    }
    @Test public void rejectsAnEmptyBufferInsteadOfLooping() throws Exception {
        try { VerifiedTransfer.copy(new ByteArrayInputStream(new byte[]{1}), new ByteArrayOutputStream(), new byte[0], 1, null); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("buffer")); }
    }
    @Test public void rejectsStalledStreams() throws Exception {
        InputStream stalled = new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] b, int off, int len) { return 0; }
        };
        try { VerifiedTransfer.copy(stalled, new ByteArrayOutputStream(), new byte[2], -1, null); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("progress")); }
    }
}
