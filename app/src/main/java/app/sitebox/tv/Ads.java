package app.sitebox.tv;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Built-in ad server list, plus a much longer public one refreshed weekly. */
final class Ads {
    private static final String LIST = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    static final HostBlocker BLOCKER = new HostBlocker();
    private static boolean started;

    private Ads() {}

    static synchronized void load(Context c) {
        if (started) return;
        started = true;
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try (InputStream in = app.getAssets().open("adhosts.txt")) { BLOCKER.add(in); } catch (Exception ignored) {}
            File f = new File(app.getFilesDir(), "hosts.txt");
            boolean have = read(f);
            if (have && System.currentTimeMillis() - f.lastModified() < 7 * 86400000L) return;
            File tmp = new File(app.getFilesDir(), "hosts.tmp");
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(LIST).openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                if (con.getResponseCode() != 200) return;
                try (InputStream in = con.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] b = new byte[65536];
                    for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                }
                if (tmp.length() > 100000 && tmp.renameTo(f) && !have) read(f);
            } catch (Exception ignored) {}       // offline: the built-in list still works
        }).start();
    }

    private static boolean read(File f) {
        if (!f.exists()) return false;
        try (InputStream in = new FileInputStream(f)) { return BLOCKER.add(in) > 0; } catch (Exception e) { return false; }
    }
}
