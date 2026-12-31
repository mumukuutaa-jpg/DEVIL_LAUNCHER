package net.kdt.pojavlaunch.utils;

import android.util.Log;

import androidx.annotation.Nullable;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.concurrent.Callable;

import net.kdt.pojavlaunch.*;

@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    public static final String USER_AGENT = Tools.APP_NAME;
    private static final int TIME_OUT = 15000;        // connect: fail fast enough to retry
    private static final int READ_TIME_OUT = 30000;   // read: patient — parallel streams share the radio

    private static final int TURBO_BUFFER = 131072; // 128 KB

    public static void download(String url, OutputStream os) throws IOException {
        download(new URL(url), os);
    }

    public static void download(URL url, OutputStream os) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setConnectTimeout(TIME_OUT);
            conn.setReadTimeout(READ_TIME_OUT);
            conn.setDoInput(true);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) throw new FileNotFoundException("HTTP 404: " + url);
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("Server returned HTTP " + code);
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), TURBO_BUFFER)) {
                VerifiedTransfer.copy(in, os, new byte[TURBO_BUFFER], contentLength(conn), null);
            }
        } finally { if (conn != null) conn.disconnect(); }
    }

    public static String downloadString(String url) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        download(url, bos);
        bos.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void downloadFile(String url, File out) throws IOException {
        FileUtils.ensureParentDirectory(out);
        File temporary = File.createTempFile(".download-", ".part", out.getAbsoluteFile().getParentFile());
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary)) { download(url, stream); }
            if (!temporary.renameTo(out)) throw new IOException("Could not replace download: " + out);
        } finally { if (temporary.exists()) temporary.delete(); }
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor) throws IOException {
        // RESILIENT TURBO: transient SocketTimeout/SocketException on congested
        // mobile radios must not kill a whole install. Retry with a short
        // backoff; user cancellation is never retried.
        IOException lastFailure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (attempt > 0) {
                try { Thread.sleep(700L * attempt); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw lastFailure; }
            }
            try {
                downloadFileMonitoredOnce(urlInput, outputFile, buffer, monitor);
                return;
            } catch (DownloadControl.DownloadCancelledException cancelled) {
                throw cancelled; // user pressed stop — respect it instantly
            } catch (FileNotFoundException missing) {
                throw missing; // caller may fall back to the official mirror
            } catch (IOException e) {
                lastFailure = e;
                Log.i("DownloadUtils", "Attempt " + (attempt + 1) + " failed for " + urlInput + " — " + e);
            }
        }
        throw lastFailure;
    }

    /** Connection setup: raw stream, mobile-friendly timeouts, cookies, no blind reconnects. */
    private static HttpURLConnection openGet(String urlInput) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlInput).openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept-Encoding", "identity"); // raw stream — no proxy recompression stalls
        conn.setConnectTimeout(TIME_OUT);
        conn.setReadTimeout(READ_TIME_OUT);
        conn.setDoInput(true);
        // Some hosts (optifine.net among them) only serve the real file to a
        // request carrying back the session id they handed out one page earlier.
        net.kdt.pojavlaunch.utils.HttpCookies.apply(urlInput, conn);
        return conn;
    }

    /** A connection plus the URL it actually ended up on after redirects. */
    private static final class Response {
        final HttpURLConnection conn;
        final String url;
        Response(HttpURLConnection conn, String url) {
            this.conn = conn;
            this.url = url;
        }
    }

    private static final int MAX_REDIRECTS = 5;

    /**
     * openGet + follow redirects ourselves.
     *
     * HttpURLConnection follows redirects only while the protocol stays the
     * same, and it drops our headers when it does. Download hosts do both
     * (https page → http file), so a "redirect" that we let the library half-handle
     * looks exactly like a broken or slow download. Following the Location
     * header ourselves also lets the session cookies travel with the hop.
     */
    private static Response openFollowingRedirects(String urlInput, @Nullable String referer)
            throws IOException {
        String url = urlInput;
        HttpURLConnection conn = null;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            conn = openGet(url);
            if (referer != null) conn.setRequestProperty("Referer", referer);
            int code = conn.getResponseCode();
            net.kdt.pojavlaunch.utils.HttpCookies.store(url, conn);
            if (code < 300 || code > 399 || hop == MAX_REDIRECTS) {
                return new Response(conn, url);
            }
            String location = conn.getHeaderField("Location");
            conn.disconnect();
            if (location == null || location.isEmpty()) {
                throw new IOException("HTTP " + code + " without a Location for " + url);
            }
            conn = null;
            referer = url; // keep the chain honest for hosts that check it
            url = new URL(new URL(url), location).toString();
        }
        throw new IOException("Too many redirects for " + urlInput);
    }

    /**
     * Fetch a page as text (same UA/timeouts/cookies as every other request).
     * Public because scraping with a raw {@code URL.openStream()} sends
     * {@code User-Agent: Java/1.8.0_x}, which Cloudflare answers with
     * "403 error code: 1010" — the classic "download never starts" bug.
     */
    public static String fetchString(String urlInput) throws IOException {
        return fetchString(urlInput, null);
    }

    public static String fetchString(String urlInput, @Nullable String referer) throws IOException {
        HttpURLConnection conn = null;
        try {
            Response res = openFollowingRedirects(urlInput, referer);
            conn = res.conn;
            int code = conn.getResponseCode();
            if (code < 200 || code > 299) {
                throw new IOException("Server returned HTTP " + code + " for " + urlInput);
            }
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), TURBO_BUFFER);
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[TURBO_BUFFER];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Single-stream, transactional transfer. The old segmented downloader could
     * accept short/incorrect ranges and mark preallocated zeroes as complete.
     * Use a temporary file until length verification succeeds; retry from zero.
     */
    private static void downloadFileMonitoredOnce(String urlInput, File outputFile, @Nullable byte[] buffer,
                                                   Tools.DownloaderFeedback monitor) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);
        String controlKey = resolveControlKey(monitor);
        File temporary = File.createTempFile(".download-", ".part", outputFile.getAbsoluteFile().getParentFile());
        HttpURLConnection conn = null;
        try {
            DownloadControl.checkpoint(controlKey);
            Response res = openFollowingRedirects(urlInput, null);
            conn = res.conn;
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) throw new FileNotFoundException("HTTP 404 for " + res.url);
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("Server returned HTTP " + code + " for " + res.url);
            final long length = contentLength(conn);
            final byte[] copyBuffer = buffer != null && buffer.length > 0 ? buffer : new byte[TURBO_BUFFER];
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), TURBO_BUFFER);
                 FileOutputStream out = new FileOutputStream(temporary)) {
                VerifiedTransfer.copy(in, out, copyBuffer, length, total -> {
                    DownloadControl.checkpoint(controlKey);
                    if (monitor != null) monitor.updateProgress((int) Math.min(Integer.MAX_VALUE, total),
                            (int) Math.min(Integer.MAX_VALUE, Math.max(0, length)));
                });
            }
            DownloadControl.checkpoint(controlKey);
            if (!temporary.renameTo(outputFile)) throw new IOException("Could not replace download: " + outputFile);
            // Older versions may have left an unsafe segmented sidecar.
            File stale = new File(outputFile.getAbsolutePath() + ".csdl");
            if (stale.exists()) stale.delete();
        } finally {
            if (conn != null) conn.disconnect();
            if (temporary.exists()) temporary.delete();
        }
    }

    private static long contentLength(HttpURLConnection conn) {
        try { return Long.parseLong(conn.getHeaderField("content-length")); }
        catch (Exception ignored) { return conn.getContentLength(); }
    }

    private static String resolveControlKey(Tools.DownloaderFeedback monitor) {
        if (monitor instanceof net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper)
            return ((net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper) monitor).getRecord();
        if (monitor instanceof DownloadControl.KeyedFeedback)
            return ((DownloadControl.KeyedFeedback) monitor).getControlKey();
        return null;
    }

    public static <T> T downloadStringCached(String url, String cacheName, ParseCallback<T> parseCallback) throws IOException, ParseException{
        File cacheDestination = new File(Tools.DIR_CACHE, "string_cache/"+cacheName);
        if(cacheDestination.isFile() &&
                cacheDestination.canRead() &&
                System.currentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try {
                String cachedString = Tools.read(new FileInputStream(cacheDestination));
                return parseCallback.process(cachedString);
            }catch(IOException e) {
                Log.i("DownloadUtils", "Failed to read the cached file", e);
            }catch (ParseException e) {
                Log.i("DownloadUtils", "Failed to parse the cached file", e);
            }
        }
        String urlContent = DownloadUtils.downloadString(url);
        // if we download the file and fail parsing it, we will yeet outta there
        // and not cache the unparseable sting. We will return this after trying to save the downloaded
        // string into cache
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if(cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if(tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        }catch(IOException e) {
            Log.i("DownloadUtils", "Failed to cache the string", e);
        }
        return parseResult;
    }

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException{
        try {
            return downloadFunction.call();
        } catch (IOException e){
            throw e;
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean verifyFile(File file, String sha1) {
        return file.exists() && Tools.compareSHA1(file, sha1);
    }

    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        // Skip if needed
        if(sha1 == null) {
            // If the file exists and we don't know it's SHA1, don't try to redownload it.
            if(outputFile.isFile() && outputFile.length() > 0) return null;
            else return downloadFile(downloadFunction);
        }

        int attempts = 0;
        boolean fileOkay = verifyFile(outputFile, sha1);
        T result = null;
        while (attempts < 5 && !fileOkay){
            attempts++;
            downloadFile(downloadFunction);
            fileOkay = verifyFile(outputFile, sha1);
        }
        if(!fileOkay) throw new SHA1VerificationException("SHA1 verifcation failed after 5 download attempts");
        return result;
    }

    /**
     * Get the content length for a given URL.
     * @param url the URL to get the length for
     * @return the length in bytes or -1 if not available
     * @throws IOException if an I/O error occurs.
     */
    public static long getContentLength(String url) throws IOException {
        HttpURLConnection urlConnection = openGet(url);
        try {
            urlConnection.setRequestMethod("HEAD");
            int responseCode = urlConnection.getResponseCode();
            if (responseCode >= 200 && responseCode <= 299) {
                net.kdt.pojavlaunch.utils.HttpCookies.store(url, urlConnection);
                long len = contentLength(urlConnection);
                // Some servers hide the size behind a redirect chain; ask once
                // more with the session/Location we just learned.
                if (len <= 0) {
                    Response res = openFollowingRedirects(url, null);
                    try {
                        if (res.conn.getResponseCode() >= 200
                                && res.conn.getResponseCode() <= 299) {
                            len = contentLength(res.conn);
                        }
                    } finally {
                        res.conn.disconnect();
                    }
                }
                return len;
            }
            return -1;
        } finally {
            urlConnection.disconnect();
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }
    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }
}

