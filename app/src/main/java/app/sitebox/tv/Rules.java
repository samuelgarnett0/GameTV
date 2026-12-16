package app.sitebox.tv;

import java.net.URI;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plain decisions about addresses and file names. No Android code, so it can be tested anywhere. */
final class Rules {
    private static final Set<String> SECOND = set("co com org net gov ac edu me ltd plc sch nhs police mod or ne go gob nom web");
    private static final Set<String> VIDEO = set("mp4 mkv avi mov webm m4v ts wmv flv mpg mpeg 3gp");
    private static final Set<String> AUDIO = set("mp3 flac m4a aac ogg wav opus wma m4b");
    private static final Set<String> IMAGE = set("jpg jpeg png gif webp bmp svg avif");
    private static final Set<String> APP = set("apk xapk apkm apks");
    private static final Set<String> DOC = set("pdf epub mobi azw3 cbz cbr doc docx xls xlsx ppt pptx odt txt csv rtf");
    private static final Set<String> OTHER = set("zip rar 7z tar gz tgz bz2 xz iso img bin exe msi dmg srt");

    private Rules() {}

    private static Set<String> set(String s) { return new HashSet<>(Arrays.asList(s.split(" "))); }

    /** Turns what someone types into a full address, or null if it isn't one. */
    static String cleanAddress(String typed) {
        String s = typed == null ? "" : typed.trim();
        if (s.isEmpty() || s.contains(" ")) return null;
        if (!s.toLowerCase(Locale.ROOT).matches("^https?://.*")) {
            if (s.contains("://")) return null;
            s = "https://" + s;
        }
        String h = host(s);
        return h.contains(".") ? s : null;
    }

    static String host(String url) {
        try {
            Matcher m = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*://([^/?#]*)").matcher(url);
            if (!m.find()) return "";
            String h = m.group(1);
            h = h.substring(h.lastIndexOf('@') + 1).replaceAll(":\\d*$", "");
            return h.toLowerCase(Locale.ROOT);
        } catch (RuntimeException e) { return ""; }
    }

    /** shop.example.co.uk becomes example.co.uk */
    static String baseDomain(String host) {
        if (host.matches("[0-9.]+")) return host;
        String[] p = host.split("\\.");
        if (p.length <= 2) return host;
        int keep = p[p.length - 1].length() == 2 && SECOND.contains(p[p.length - 2]) ? 3 : 2;
        return String.join(".", Arrays.copyOfRange(p, p.length - keep, p.length));
    }

    static boolean sameSite(String a, String b) {
        String x = baseDomain(host(a));
        return !x.isEmpty() && x.equals(baseDomain(host(b)));
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        String e = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return e.matches("[a-z0-9]{1,5}") ? e : "";
    }

    private static String lastPart(String url) {
        String path = url.replaceFirst("[?#].*$", "").replaceFirst("^[a-zA-Z]+://[^/]*", "");
        return decode(path.substring(path.lastIndexOf('/') + 1));
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { return s; }
    }

    /** True when the address itself ends in a file type that should be saved rather than opened. */
    static boolean looksLikeFile(String url) {
        String e = extension(lastPart(url));
        return VIDEO.contains(e) || AUDIO.contains(e) || APP.contains(e) || OTHER.contains(e) || (DOC.contains(e) && !e.equals("txt"));
    }

    static String folderFor(String name, String mime) {
        String e = extension(name), m = mime == null ? "" : mime;
        if (VIDEO.contains(e) || m.startsWith("video/")) return "Videos";
        if (AUDIO.contains(e) || m.startsWith("audio/")) return "Music";
        if (IMAGE.contains(e) || m.startsWith("image/")) return "Pictures";
        if (APP.contains(e)) return "Apps";
        if (DOC.contains(e) || m.equals("application/pdf")) return "Documents";
        return "Other";
    }

    static String fileName(String url, String disposition, String mime) {
        String n = null;
        if (disposition != null) {
            Matcher m = Pattern.compile("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", Pattern.CASE_INSENSITIVE).matcher(disposition);
            if (m.find()) {
                String v = m.group(2).trim().replace("+", "%2B");
                try { n = URLDecoder.decode(v, m.group(1).trim().isEmpty() ? "UTF-8" : m.group(1).trim()); } catch (Exception ignored) {}
            }
            if (n == null) {
                m = Pattern.compile("filename\\s*=\\s*(?:\"((?:\\\\.|[^\"])*)\"|([^;]+))", Pattern.CASE_INSENSITIVE).matcher(disposition);
                if (m.find()) n = m.group(1) != null ? m.group(1).replaceAll("\\\\(.)", "$1") : decode(m.group(2).trim());
            }
        }
        if (n == null || n.trim().isEmpty()) n = lastPart(url);
        n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1);
        // USB sticks are usually FAT or exFAT, which refuse these characters
        n = n.replaceAll("[\\x00-\\x1f\\x7f:*?\"<>|]", "_").trim().replaceAll("^\\.+|[. ]+$", "");
        if (n.isEmpty()) n = "download";
        String e = extension(n);
        if (n.length() > 120) n = e.isEmpty() ? n.substring(0, 120) : n.substring(0, 119 - e.length()) + "." + e;
        if (e.isEmpty() && mime != null) {
            String x = mime.equals("video/mp4") ? "mp4" : mime.equals("application/pdf") ? "pdf" : mime.equals("application/zip") ? "zip"
                : mime.equals("audio/mpeg") ? "mp3" : mime.equals("image/jpeg") ? "jpg" : mime.equals("image/png") ? "png"
                : mime.equals("application/vnd.android.package-archive") ? "apk" : mime.equals("video/x-matroska") ? "mkv" : "";
            if (!x.isEmpty()) n += "." + x;
        }
        return n;
    }

    static String cleanFolder(String s) {
        String f = s == null ? "" : s.replaceAll("[\\x00-\\x1f\\x7f\\\\/:*?\"<>|]", "").trim().replaceAll("^\\.+|\\.+$", "");
        return f.isEmpty() ? "SiteBox" : f;
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = b; int i = -1;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.UK, v < 10 && i > 0 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }

    static String resolve(String base, String location) {
        try { return URI.create(base).resolve(location.trim().replace(" ", "%20")).toString(); }
        catch (RuntimeException e) {
            try { return new java.net.URL(new java.net.URL(base), location.trim().replace(" ", "%20")).toString(); }
            catch (java.net.MalformedURLException x) { return location; }
        }
    }
}
