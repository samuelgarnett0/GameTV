package app.sitebox.tv;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;

/** Fetches one file, picking up where it left off if the connection drops. No Android code. */
final class Fetcher {
    interface Cookies { String get(String url); void set(String url, String header); }
    interface Output {
        void begin(String name, String mime, long total) throws IOException;
        void write(byte[] b, int n) throws IOException;
        void restart() throws IOException;
    }
    interface Progress { void at(long done, long total); }

    /** Retrying won't help. */
    static class Fatal extends IOException { Fatal(String m) { super(m); } }
    /** The address turned out to be an ordinary page, not a file. */
    static final class WebPage extends Fatal { WebPage() { super("That link is a web page, not a file"); } }
    static final class Cancelled extends Fatal { Cancelled() { super("Cancelled"); } }

    private volatile boolean cancelled;
    private volatile HttpURLConnection live;
    int retries = 8;
    long firstWait = 1000;

    void cancel() {
        cancelled = true;
        HttpURLConnection c = live;
        if (c != null) new Thread(c::disconnect).start();
    }

    private void check() throws Cancelled { if (cancelled) throw new Cancelled(); }

    void run(String url, String agent, String referer, Cookies cookies, Output out, Progress progress) throws IOException {
        long done = 0, total = -1;
        boolean begun = false;
        String tag = null;
        int failures = 0;
        byte[] buf = new byte[128 * 1024];
        while (true) {
            check();
            long before = done;
            HttpURLConnection c = null;
            try {
                c = open(url, agent, referer, cookies, done, tag);
                int code = c.getResponseCode();
                String type = c.getContentType(), disp = c.getHeaderField("Content-Disposition");
                String mime = type == null ? "" : type.replaceFirst(";.*", "").trim().toLowerCase(java.util.Locale.ROOT);
                if (code == 416 && done > 0 && (total < 0 || done == total)) return;
                if (code == 429 || code >= 500) throw new IOException("The site is busy (error " + code + ")");
                if (code != 200 && code != 206) throw new Fatal(code == 401 || code == 403
                    ? "The site refused the download. You may need to sign in first" : "The site returned error " + code);
                boolean page = (mime.equals("text/html") || mime.equals("application/xhtml+xml"))
                    && (disp == null || !disp.toLowerCase(java.util.Locale.ROOT).contains("attachment"));
                if (page) { if (begun) throw new Fatal("The download link expired"); throw new WebPage(); }

                long len = c.getContentLengthLong();
                if (!begun) {
                    total = len;
                    tag = c.getHeaderField("ETag");
                    if (tag == null || tag.startsWith("W/")) tag = c.getHeaderField("Last-Modified");
                    try { out.begin(Rules.fileName(c.getURL().toString(), disp, mime), mime, total); }
                    catch (Fatal e) { throw e; }
                    catch (IOException | RuntimeException e) { throw new Fatal("Couldn't create the file: " + e.getMessage()); }
                    begun = true;
                } else if (done > 0 && !(code == 206 && startsAt(c, done))) {
                    // This site can't resume, so begin the file again
                    try { out.restart(); } catch (IOException e) { throw new Fatal("Couldn't write to the drive"); }
                    done = 0; before = 0; total = len;
                }
                InputStream in = c.getInputStream();
                for (int n; (n = in.read(buf)) >= 0; ) {
                    check();
                    try { out.write(buf, n); }
                    catch (IOException e) {
                        throw new Fatal(done >= 4294000000L ? "This drive is FAT32, which can't hold files over 4 GB. Reformat it as exFAT"
                            : "Couldn't write to the drive. Is it full or unplugged?");
                    }
                    done += n;
                    progress.at(done, total);
                }
                if (total >= 0 && done < total) throw new IOException("The connection dropped");
                return;
            } catch (Fatal e) {
                throw e;
            } catch (IOException e) {
                check();
                failures = done > before ? 1 : failures + 1;
                if (failures > retries) throw new Fatal("Gave up after several tries: " + e.getMessage());
                long wait = Math.min(30000, firstWait << Math.min(failures - 1, 5));
                for (long t = 0; t < wait; t += 200) {
                    check();
                    try { Thread.sleep(Math.min(200, wait)); } catch (InterruptedException x) { throw new Cancelled(); }
                }
            } finally {
                live = null;
                if (c != null) c.disconnect();
            }
        }
    }

    private static boolean startsAt(HttpURLConnection c, long at) {
        String r = c.getHeaderField("Content-Range");
        return r != null && r.trim().startsWith("bytes " + at + "-");
    }

    private HttpURLConnection open(String url, String agent, String referer, Cookies cookies, long from, String tag) throws IOException {
        for (int hop = 0; hop < 15; hop++) {
            check();
            if (!url.matches("(?i)^https?://.*")) throw new Fatal("That kind of link can't be downloaded");
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            live = c;
            c.setInstanceFollowRedirects(false);       // by hand, so each server only gets its own cookies
            c.setConnectTimeout(20000);
            c.setReadTimeout(40000);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (agent != null) c.setRequestProperty("User-Agent", agent);
            if (referer != null && !(referer.startsWith("https:") && url.startsWith("http:"))) c.setRequestProperty("Referer", referer);
            String ck = cookies.get(url);
            if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            if (from > 0) {
                c.setRequestProperty("Range", "bytes=" + from + "-");
                if (tag != null) c.setRequestProperty("If-Range", tag);
            }
            int code = c.getResponseCode();
            for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet())
                if ("Set-Cookie".equalsIgnoreCase(h.getKey())) for (String v : h.getValue()) cookies.set(url, v);
            if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) return c;
            String to = c.getHeaderField("Location");
            c.disconnect();
            if (to == null) throw new Fatal("The site sent a broken redirect");
            url = Rules.resolve(url, to);
        }
        throw new Fatal("The site kept redirecting");
    }
}
