package net.kdt.pojavlaunch.utils;

import androidx.annotation.Nullable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Single-stream HTTPS download with validator-checked partial resume, for launcher updates only. */
public final class ResumableDownloader {
    private static final Pattern CONTENT_RANGE=Pattern.compile("^bytes ([0-9]+)-([0-9]+)/([0-9]+)$");
    private ResumableDownloader() { }
    public interface Progress { void onProgress(long bytes, long total); }

    /** Blocking: call on a worker thread. An interrupted partial file may be retried later. */
    public static synchronized void download(String url, File target, @Nullable Progress progress) throws IOException {
        download(new URL(url), target, progress);
    }

    static void download(URL parsed, File target, @Nullable Progress progress) throws IOException {
        if (!"https".equalsIgnoreCase(parsed.getProtocol()) || parsed.getUserInfo()!=null)
            throw new IOException("Update downloads require an HTTPS URL without credentials.");
        File parent=target.getAbsoluteFile().getParentFile();
        if (parent==null || (!parent.isDirectory() && !parent.mkdirs())) throw new IOException("Download folder unavailable.");
        File part=new File(parent,target.getName()+".part");
        File info=new File(parent,target.getName()+".part.properties");
        String urlKey=urlKey(parsed.toExternalForm());
        Properties saved=readMetadata(info);
        String savedTag=saved.getProperty("etag", "");
        long offset=part.isFile() && urlKey.equals(saved.getProperty("urlKey")) && isStrongEtag(savedTag)
                ? part.length() : 0;
        for (int attempt=0; attempt<2; attempt++) {
            HttpURLConnection connection=(HttpURLConnection) parsed.openConnection();
            connection.setConnectTimeout(15000); connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "DevilLauncherPro-Updater");
            if (offset>0) {
                connection.setRequestProperty("Range", "bytes="+offset+"-");
                connection.setRequestProperty("If-Range", savedTag);
            }
            try {
                int code=connection.getResponseCode();
                URL finalUrl=connection.getURL();
                if (!"https".equalsIgnoreCase(finalUrl.getProtocol()) || finalUrl.getUserInfo()!=null)
                    throw new IOException("Unsafe update redirect.");
                if (offset>0 && code==416) { offset=0; continue; }
                String encoding=connection.getHeaderField("Content-Encoding");
                if (encoding != null && !encoding.isEmpty() && !"identity".equalsIgnoreCase(encoding))
                    throw new IOException("Update server returned unsupported content encoding.");
                long total=-1, expectedBody=-1;
                boolean append=false;
                if (code==HttpURLConnection.HTTP_PARTIAL && offset>0) {
                    long[] range=parseContentRange(connection.getHeaderField("Content-Range"));
                    String tag=connection.getHeaderField("ETag");
                    if (range==null || range[0]!=offset || !savedTag.equals(tag)) {
                        offset=0; continue;
                    }
                    total=range[2]; expectedBody=range[1]-range[0]+1; append=true;
                } else if (code==HttpURLConnection.HTTP_OK) {
                    offset=0;
                    expectedBody=contentLength(connection.getHeaderField("Content-Length"));
                    total=expectedBody;
                    savedTag=connection.getHeaderField("ETag");
                } else throw new IOException("Update server returned HTTP " + code);
                // Truncate before replacing the validator: a crash must never pair old bytes
                // with a new entity's ETag.
                if (!append) try (FileOutputStream truncate = new FileOutputStream(part, false)) { }
                // Only a strong validator permits reuse on a future attempt.
                Properties metadata=new Properties();
                metadata.setProperty("urlKey",urlKey);
                metadata.setProperty("etag",isStrongEtag(savedTag) ? savedTag : "");
                writeMetadata(info,metadata);
                long written=0;
                try (InputStream input=connection.getInputStream(); FileOutputStream output=new FileOutputStream(part,append)) {
                    byte[] buffer=new byte[32768]; int count;
                    if (progress!=null) progress.onProgress(offset,total);
                    while ((count=input.read(buffer))!=-1) {
                        if (Thread.currentThread().isInterrupted()) throw new IOException("Download interrupted.");
                        if (expectedBody>=0 && written+count>expectedBody) throw new IOException("Update response exceeds expected length.");
                        output.write(buffer,0,count); written+=count;
                        if (progress!=null) progress.onProgress(offset+written,total);
                    }
                }
                if (expectedBody>=0 && written!=expectedBody) throw new IOException("Update download was incomplete.");
                if (part.length()==0 || (total>=0 && part.length()!=total)) throw new IOException("Update download has an invalid size.");
                if (!part.renameTo(target)) throw new IOException("Could not finalize the downloaded update.");
                if (info.exists()) info.delete();
                return;
            } finally { connection.disconnect(); }
        }
        throw new IOException("Update server did not provide a valid range response.");
    }
    static long[] parseContentRange(String value) {
        if (value==null) return null;
        Matcher matcher=CONTENT_RANGE.matcher(value.trim());
        if (!matcher.matches()) return null;
        try {
            long start=Long.parseLong(matcher.group(1)), end=Long.parseLong(matcher.group(2)), total=Long.parseLong(matcher.group(3));
            return start<=end && end<total ? new long[]{start,end,total} : null;
        } catch (NumberFormatException e) { return null; }
    }
    private static long contentLength(String value) throws IOException {
        if (value==null) return -1;
        try { long len=Long.parseLong(value); if (len<0) throw new NumberFormatException(); return len; }
        catch (NumberFormatException e) { throw new IOException("Invalid response length.", e); }
    }
    private static boolean isStrongEtag(String tag) {
        return tag!=null && tag.length()>=2 && tag.length()<=1024 && tag.startsWith("\"") && tag.endsWith("\"");
    }
    private static Properties readMetadata(File file) {
        Properties properties=new Properties();
        if (file.isFile()) try (FileInputStream in=new FileInputStream(file)) { properties.load(in); }
        catch (IOException | IllegalArgumentException ignored) { properties.clear(); }
        return properties;
    }
    private static void writeMetadata(File file, Properties properties) throws IOException {
        try (FileOutputStream out=new FileOutputStream(file)) { properties.store(out,"Incomplete update download"); }
    }
    private static String urlKey(String url) throws IOException {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);
            for (byte value:hash) out.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
            return out.toString();
        } catch (NoSuchAlgorithmException e) { throw new IOException("SHA-256 unavailable.",e); }
    }
}
