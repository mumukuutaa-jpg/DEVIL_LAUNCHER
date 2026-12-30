package net.kdt.pojavlaunch.utils;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import static org.junit.Assert.*;

public class ResumableDownloaderTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    @Test public void validatesRanges() {
        assertArrayEquals(new long[]{3,5,6},ResumableDownloader.parseContentRange("bytes 3-5/6"));
        assertNull(ResumableDownloader.parseContentRange("bytes 3-6/6"));
        assertNull(ResumableDownloader.parseContentRange("bytes 999999999999999999999-4/5"));
        assertNull(ResumableDownloader.parseContentRange("bytes 0-3/*"));
    }
    @Test public void retriesWithStrongValidatorAndCorrectOffset() throws Exception {
        QueueHandler handler=new QueueHandler();
        handler.queue.add(new Response(200,"\"one\"",null,6,"abc",true));
        handler.queue.add(new Response(206,"\"one\"","bytes 3-5/6",3,"def",false));
        URL url=new URL(null,"https://test.invalid/update.apk",handler);
        File target=tmp.newFile("launcher.apk");
        try { ResumableDownloader.download(url,target,null); fail("must reject interrupted transfer"); }
        catch (IOException expected) { assertEquals(0,target.length()); }
        ResumableDownloader.download(url,target,null);
        assertEquals("abcdef",new String(Files.readAllBytes(target.toPath()),StandardCharsets.UTF_8));
        assertEquals("bytes=3-",handler.last.getRequestProperty("Range"));
        assertEquals("\"one\"",handler.last.getRequestProperty("If-Range"));
    }
    @Test public void ignoredRangeRestartsWithoutMixingBytes() throws Exception {
        QueueHandler handler=new QueueHandler();
        handler.queue.add(new Response(200,"\"old\"",null,6,"abc",true));
        handler.queue.add(new Response(200,"\"new\"",null,6,"uvwxyz",false));
        URL url=new URL(null,"https://test.invalid/update.apk",handler);
        File target=tmp.newFile("launcher.apk");
        try { ResumableDownloader.download(url,target,null); fail(); } catch (IOException expected) { }
        ResumableDownloader.download(url,target,null);
        assertEquals("uvwxyz",new String(Files.readAllBytes(target.toPath()),StandardCharsets.UTF_8));
    }
    private static final class Response {
        final int code,length; final String etag,range,body; final boolean fail;
        Response(int code,String etag,String range,int length,String body,boolean fail) {
            this.code=code; this.etag=etag; this.range=range; this.length=length; this.body=body; this.fail=fail;
        }
    }
    private static final class QueueHandler extends URLStreamHandler {
        final ArrayDeque<Response> queue=new ArrayDeque<>();
        FakeConnection last;
        @Override protected URLConnection openConnection(URL url) throws IOException {
            if (queue.isEmpty()) throw new IOException("No response");
            return last=new FakeConnection(url,queue.remove());
        }
    }
    private static final class FakeConnection extends HttpURLConnection {
        final Response response;
        FakeConnection(URL url,Response response) { super(url); this.response=response; }
        @Override public int getResponseCode() { return response.code; }
        @Override public String getHeaderField(String name) {
            if ("ETag".equalsIgnoreCase(name)) return response.etag;
            if ("Content-Range".equalsIgnoreCase(name)) return response.range;
            if ("Content-Length".equalsIgnoreCase(name)) return String.valueOf(response.length);
            return null;
        }
        @Override public InputStream getInputStream() {
            ByteArrayInputStream input=new ByteArrayInputStream(response.body.getBytes(StandardCharsets.UTF_8));
            if (!response.fail) return input;
            return new InputStream() {
                @Override public int read() throws IOException { int b=input.read(); if (b<0) throw new IOException("interrupted"); return b; }
                @Override public int read(byte[] b,int off,int len) throws IOException {
                    int n=input.read(b,off,len); if (n<0) throw new IOException("interrupted"); return n;
                }
            };
        }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
