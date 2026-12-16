package app.sitebox.tv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Ad server names, kept as sorted 64-bit hashes so a very long list stays small in memory. */
final class HostBlocker {
    private volatile long[] hosts = new long[0];

    private static long hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) { h ^= s.charAt(i); h *= 0x100000001b3L; }
        return h;
    }

    /** Reads plain host names or "0.0.0.0 host" lines, added to what is already loaded. */
    synchronized int add(InputStream in) throws IOException {
        long[] a = Arrays.copyOf(hosts, Math.max(hosts.length * 2, 4096));
        int n = hosts.length, start = n;
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        for (String l; (l = r.readLine()) != null; ) {
            int c = l.indexOf('#');
            if (c >= 0) l = l.substring(0, c);
            String[] p = l.trim().split("\\s+");
            String h = p[p.length - 1].toLowerCase(Locale.ROOT);
            if (h.indexOf('.') < 0 || h.equals("0.0.0.0") || h.startsWith("127.") || h.endsWith(".localdomain")) continue;
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = hash(h);
        }
        a = Arrays.copyOf(a, n);
        Arrays.sort(a);
        hosts = a;
        return n - start;
    }

    boolean blocks(String host) {
        long[] a = hosts;
        for (String h = host; h.indexOf('.') > 0; h = h.substring(h.indexOf('.') + 1))
            if (Arrays.binarySearch(a, hash(h)) >= 0) return true;
        return false;
    }
}
