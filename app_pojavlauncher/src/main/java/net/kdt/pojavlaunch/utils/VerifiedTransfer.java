package net.kdt.pojavlaunch.utils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Checks known HTTP body lengths without buffering payloads in memory. */
public final class VerifiedTransfer {
    private VerifiedTransfer() { }
    public interface Progress { void onBytes(long total) throws IOException; }
    public static long copy(InputStream in, OutputStream out, byte[] buffer, long expected, Progress progress) throws IOException {
        if (in == null || out == null || buffer == null || buffer.length == 0)
            throw new IOException("Invalid transfer streams or empty buffer");
        long total = 0; int count;
        while ((count = in.read(buffer)) != -1) {
            if (count == 0) throw new IOException("Download stream made no progress");
            if (expected >= 0 && count > expected - total) throw new IOException("Download exceeds declared content length");
            out.write(buffer, 0, count);
            total += count;
            if (progress != null) progress.onBytes(total);
        }
        if (expected >= 0 && total != expected) throw new IOException("Incomplete download: expected " + expected + " bytes, received " + total);
        return total;
    }
}
