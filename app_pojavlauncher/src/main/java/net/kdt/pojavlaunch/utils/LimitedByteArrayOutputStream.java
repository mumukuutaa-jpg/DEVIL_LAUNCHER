package net.kdt.pojavlaunch.utils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Bounds small HTTP text responses before accumulating them in heap. */
public final class LimitedByteArrayOutputStream extends OutputStream {
    private final int limit;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    public LimitedByteArrayOutputStream(int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative response limit");
        this.limit = limit;
    }
    @Override public void write(int value) throws IOException {
        if (bytes.size() >= limit) throw new IOException("Response exceeds " + limit + " bytes");
        bytes.write(value);
    }
    @Override public void write(byte[] buffer, int offset, int count) throws IOException {
        if (count < 0 || offset < 0 || offset > buffer.length - count) throw new IndexOutOfBoundsException();
        if (count > limit - bytes.size()) throw new IOException("Response exceeds " + limit + " bytes");
        bytes.write(buffer, offset, count);
    }
    public byte[] toByteArray() { return bytes.toByteArray(); }
    public String asUtf8() { return new String(bytes.toByteArray(), StandardCharsets.UTF_8); }
}
