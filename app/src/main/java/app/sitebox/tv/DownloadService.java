package app.sitebox.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.CookieManager;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runs downloads in the background, so browsing, leaving the app or watching something else doesn't stop them. */
public class DownloadService extends Service {
    static final int CHECKING = 0, RUNNING = 1, DONE = 2, FAILED = 3, CANCELLED = 4, WEB_PAGE = 5, NO_DRIVE = 6;

    static final class Item {
        final String url, agent, referer;
        String saveTo;
        boolean offSite;                       // came from a link leading away from the chosen site
        volatile String name = "", message = "", where = "";
        volatile int state = CHECKING;
        volatile long done, total = -1;
        volatile Uri uri;
        final Fetcher fetcher = new Fetcher();
        private boolean submitted;

        Item(String url, String agent, String referer, String saveTo) {
            this.url = url; this.agent = agent; this.referer = referer; this.saveTo = saveTo;
        }
        boolean active() { return state == CHECKING || state == RUNNING; }
        int percent() { return total > 0 ? (int) (done * 100 / total) : -1; }
    }
    interface Watcher { void changed(Item i, boolean finished); }

    static final List<Item> ITEMS = new CopyOnWriteArrayList<>();
    static final List<Watcher> WATCHERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private PowerManager.WakeLock awake;

    /** Returns false if that file is already on its way. */
    static boolean add(Context c, Item item) {
        for (Item i : ITEMS) if (i.active() && i.url.equals(item.url)) return false;
        ITEMS.add(0, item);
        c.startForegroundService(new Intent(c, DownloadService.class));
        return true;
    }

    private static void tell(Item i, boolean finished) {
        MAIN.post(() -> { for (Watcher w : WATCHERS) w.changed(i, finished); });
    }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sitebox:download");
        awake.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, note("Downloading…", -1));
        awake.acquire(12 * 60 * 60 * 1000L);
        for (Item i : ITEMS) {
            if (i.submitted || !i.active()) continue;
            i.submitted = true;
            pool.execute(() -> work(i));
        }
        stopIfIdle();
        return START_NOT_STICKY;
    }

    private void work(Item i) {
        Storage.Target[] t = new Storage.Target[1];
        long[] last = {0};
        try {
            i.fetcher.run(i.url, i.agent, i.referer, new Fetcher.Cookies() {
                public String get(String url) { return CookieManager.getInstance().getCookie(url); }
                public void set(String url, String h) { CookieManager.getInstance().setCookie(url, h); }
            }, new Fetcher.Output() {
                public void begin(String name, String mime, long total) throws IOException {
                    i.name = name; i.total = total;
                    t[0] = Storage.create(DownloadService.this, i.saveTo, name, mime, total);
                    i.where = t[0].where;
                    i.state = RUNNING;
                    tell(i, false);
                }
                public void write(byte[] b, int n) throws IOException { t[0].write(b, n); }
                public void restart() throws IOException { t[0].restart(); }
            }, (done, total) -> {
                i.done = done; i.total = total;
                long now = System.currentTimeMillis();
                if (now - last[0] < 700) return;
                last[0] = now;
                tell(i, false);
                getSystemService(NotificationManager.class).notify(1, note(i.name, i.percent()));
            });
            t[0].finish();
            i.uri = t[0].uri;
            i.state = DONE;
        } catch (Throwable e) {
            if (t[0] != null) t[0].discard();
            i.message = e instanceof IOException ? e.getMessage() : "Something went wrong: " + e;
            i.state = e instanceof Fetcher.WebPage ? WEB_PAGE : e instanceof Storage.NoDrive ? NO_DRIVE
                : e instanceof Fetcher.Cancelled ? CANCELLED : FAILED;
            if (i.state == WEB_PAGE || i.state == NO_DRIVE) ITEMS.remove(i);
        }
        tell(i, true);
        MAIN.post(this::stopIfIdle);
    }

    private void stopIfIdle() {
        for (Item i : ITEMS) if (i.active()) return;
        if (awake.isHeld()) awake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification note(String text, int percent) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, DownloadsActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "downloads").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("SiteBox").setContentText(text).setContentIntent(open).setOngoing(true)
            .setProgress(100, Math.max(0, percent), percent < 0).build();
    }

    @Override public void onDestroy() {
        for (Item i : ITEMS) if (i.active()) i.fetcher.cancel();
        pool.shutdown();
        if (awake.isHeld()) awake.release();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
