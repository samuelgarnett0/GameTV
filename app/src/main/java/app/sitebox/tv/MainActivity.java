package app.sitebox.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

public class MainActivity extends Activity implements DownloadService.Watcher {
    private Prefs prefs;
    private FrameLayout root;
    private WebView web;
    private TextView status;
    private View video;
    private WebChromeClient.CustomViewCallback videoDone;
    private String navJs = "", loadedSite = "", letThrough = "";
    private volatile String site = "";
    private volatile boolean blockAds = true;
    private boolean openingHome, held, broken, newSite;
    private long lastPress;
    private final Set<String> allowedNow = new HashSet<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        Ads.load(this);
        navJs = asset("nav.js");
        root = new FrameLayout(this);
        status = new TextView(this);
        status.setTextSize(15);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0xE6101418);
        status.setPadding(28, 14, 28, 14);
        status.setVisibility(View.GONE);
        makeWeb();
        root.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.END));
        setContentView(root);
        DownloadService.WATCHERS.add(this);
        if (prefs.site().isEmpty())
            Ui.askSite(this, () -> { sync(); Ui.say(this, "Press OK to open or download. Hold OK for the menu"); });
    }

    private void makeWeb() {
        web = new WebView(this);
        web.setBackgroundColor(0xFF101418);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(false);                     // "open in new tab" links stay here
        s.setJavaScriptCanOpenWindowsAutomatically(false);      // no pop-ups
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (url.startsWith("http")) fetch(url, null, false);
            else Ui.say(this, "This site builds the file inside the page, which SiteBox can't save");
        });
        root.addView(web, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.requestFocus();
    }

    /** Applies settings, and opens the website if it's new. */
    private void sync() {
        blockAds = prefs.on("ads");
        site = prefs.site();
        if (!site.isEmpty() && !site.equals(loadedSite)) {
            allowedNow.clear();
            loadedSite = site;
            newSite = true;
            home();
        }
    }

    private void home() {
        openingHome = true;
        lastPress = SystemClock.uptimeMillis();
        web.loadUrl(site);
    }

    private boolean onSite(String url) {
        String base = Rules.baseDomain(Rules.host(url));
        return !prefs.on("stay") || Rules.sameSite(url, site) || allowedNow.contains(base) || prefs.allowed().contains(base);
    }

    // ---------- Remote control ----------

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BACK) {
            if (down && e.getRepeatCount() == 0) back();        // on press, not release, so it feels instant
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU) { if (!down) menu(""); return true; }
        if ((e.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0) return super.dispatchKeyEvent(e);

        String dir = k == KeyEvent.KEYCODE_DPAD_UP ? "up" : k == KeyEvent.KEYCODE_DPAD_DOWN ? "down"
            : k == KeyEvent.KEYCODE_DPAD_LEFT ? "left" : k == KeyEvent.KEYCODE_DPAD_RIGHT ? "right" : null;
        if (dir != null) {
            if (down) js(video != null ? "media('" + dir + "')" : "move('" + dir + "')", null);
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_BUTTON_A || (k == KeyEvent.KEYCODE_ENTER && e.getDeviceId() > 0)) {
            if (down && e.getRepeatCount() == 0) held = false;
            else if (down && !held && e.getEventTime() - e.getDownTime() > 500) {
                held = true;
                js("link()", r -> menu(text(r)));
            } else if (!down && !held) {
                if (video != null) js("media('ok')", null); else press();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void press() {
        lastPress = SystemClock.uptimeMillis();
        js("press()", r -> {
            try {
                if (r == null || r.equals("null")) return;
                JSONObject o = new JSONObject(r);
                tap((float) (o.getDouble("x") * web.getWidth()), (float) (o.getDouble("y") * web.getHeight()));
            } catch (Exception ignored) {}
        });
    }

    /** A real press at the highlighted item, so menus, players and keyboards respond as they would to a finger. */
    private void tap(float x, float y) {
        long t = SystemClock.uptimeMillis();
        touch(t, t, MotionEvent.ACTION_DOWN, x, y);
        web.postDelayed(() -> touch(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y), 50);
    }
    private void touch(long start, long now, int action, float x, float y) {
        MotionEvent m = MotionEvent.obtain(start, now, action, x, y, 0);
        m.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(m);
        m.recycle();
    }

    private void back() {
        if (video != null) { videoDone.onCustomViewHidden(); return; }
        WebBackForwardList l = web.copyBackForwardList();
        int at = l.getCurrentIndex(), to = at - 1;
        if (at > 0) {
            String here = l.getCurrentItem().getUrl();
            while (to > 0 && l.getItemAtIndex(to).getUrl().equals(here)) to--;     // skip repeats of the same page
            web.goBackOrForward(to - at);
        } else menu("");
    }

    private void menu(String link) {
        List<String> names = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (link.startsWith("http")) { names.add("Download this link"); acts.add(() -> fetch(link, null, false)); }
        names.add("Downloads"); acts.add(() -> startActivity(new Intent(this, DownloadsActivity.class)));
        names.add("Website home"); acts.add(this::home);
        names.add("Reload page"); acts.add(() -> web.reload());
        names.add("Settings"); acts.add(() -> startActivity(new Intent(this, SettingsActivity.class)));
        names.add("Close SiteBox"); acts.add(this::finish);
        new AlertDialog.Builder(this).setTitle("SiteBox").setItems(names.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
    }

    private interface Result { void got(String r); }

    private void js(String call, Result then) {
        web.evaluateJavascript("window.__sb?(__sb." + call + "):'__missing'", r -> {
            if (!"\"__missing\"".equals(r)) { if (then != null) then.got(r); return; }
            web.evaluateJavascript(navJs, x -> web.evaluateJavascript("window.__sb?(__sb." + call + "):null", y -> { if (then != null) then.got(y); }));
        });
    }
    private static String text(String json) {
        try { return new org.json.JSONArray("[" + json + "]").optString(0, ""); } catch (Exception e) { return ""; }
    }

    // ---------- Downloads ----------

    private void fetch(String url, String saveTo, boolean offSite) {
        DownloadService.Item i = new DownloadService.Item(url, web.getSettings().getUserAgentString(), web.getUrl(),
            saveTo == null ? prefs.saveTo() : saveTo);
        i.offSite = offSite;
        if (!DownloadService.add(this, i)) Ui.say(this, "Already downloading that");
    }

    @Override public void changed(DownloadService.Item i, boolean finished) {
        if (isFinishing() || isDestroyed()) return;
        if (finished) switch (i.state) {
            case DownloadService.DONE: Ui.say(this, "Saved " + i.name + " to " + i.where); break;
            case DownloadService.FAILED: Ui.say(this, (i.name.isEmpty() ? "Download" : i.name) + ": " + i.message); break;
            case DownloadService.NO_DRIVE: noDrive(i); break;
            case DownloadService.WEB_PAGE: page(i); break;
            default:
        }
        int n = 0;
        DownloadService.Item top = null;
        for (DownloadService.Item x : DownloadService.ITEMS) if (x.state == DownloadService.RUNNING) { n++; top = x; }
        status.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        if (n > 0) {
            String name = top.name.length() > 34 ? top.name.substring(0, 33) + "…" : top.name;
            status.setText("⬇ " + name + "  " + (top.percent() < 0 ? Rules.size(top.done) : top.percent() + "%") + (n > 1 ? "  +" + (n - 1) + " more" : ""));
        }
    }

    private void noDrive(DownloadService.Item i) {
        new AlertDialog.Builder(this).setTitle("No USB drive found").setMessage("Plug in a USB drive, then try again.\n\n" + i.name)
            .setPositiveButton("Try again", (d, w) -> fetch(i.url, i.saveTo, i.offSite))
            .setNeutralButton("Save to TV this time", (d, w) -> fetch(i.url, Prefs.TV, i.offSite))
            .setNegativeButton("Cancel", null).show();
    }

    /** A link we tried as a file was a page after all. */
    private void page(DownloadService.Item i) {
        if (!i.offSite) { letThrough = i.url; web.loadUrl(i.url); return; }
        String base = Rules.baseDomain(Rules.host(i.url));
        new AlertDialog.Builder(this).setTitle("This link leaves the website").setMessage("It goes to " + base + ", which may be an advert.")
            .setPositiveButton("Stay here", null)
            .setNegativeButton("Open " + base, (d, w) -> { allowedNow.add(base); web.loadUrl(i.url); })
            .setNeutralButton("Always allow", (d, w) -> {
                Set<String> a = prefs.allowed(); a.add(base); prefs.allowed(a); web.loadUrl(i.url);
            }).show();
    }

    // ---------- Pages ----------

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String url = r.getUrl().toString();
            if (!url.matches("(?i)^https?://.*")) return !url.startsWith("about:");
            if (!r.isForMainFrame()) return false;
            if (openingHome && r.isRedirect()) {                // the site's own address moved, e.g. .co.uk to .com
                allowedNow.add(Rules.baseDomain(Rules.host(url)));
                return false;
            }
            if (url.equals(letThrough)) { letThrough = ""; return false; }
            if (!onSite(url)) {
                boolean pressed = SystemClock.uptimeMillis() - lastPress < 4000;
                if (!pressed || (blockAds && Ads.BLOCKER.blocks(Rules.host(url)))) Ui.say(MainActivity.this, "Blocked " + Rules.host(url));
                else fetch(url, null, true);                    // files often live on another server: save if it's a file, ask if it's a page
                return true;
            }
            if (Rules.looksLikeFile(url)) { fetch(url, null, false); return true; }
            return false;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            if (!blockAds || r.isForMainFrame()) return null;
            String url = r.getUrl().toString();
            if (!Ads.BLOCKER.blocks(Rules.host(url)) || Rules.sameSite(url, site)) return null;
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView v, String url, Bitmap icon) { broken = false; }
        @Override public void onPageCommitVisible(WebView v, String url) { ready(); }
        @Override public void onPageFinished(WebView v, String url) {
            openingHome = false;
            if (newSite && !broken) { newSite = false; web.clearHistory(); }    // Back shouldn't lead to the previous website
            ready();
        }

        private void ready() {
            if (broken) return;
            if (blockAds) js("hideAds()", null);
            js("start()", null);
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (!r.isForMainFrame() || isFinishing()) return;
            broken = true;
            new AlertDialog.Builder(MainActivity.this).setTitle("Couldn't open the page").setMessage(e.getDescription() + "\n" + r.getUrl())
                .setPositiveButton("Try again", (d, w) -> web.reload())
                .setNeutralButton("Change website", (d, w) -> Ui.askSite(MainActivity.this, MainActivity.this::sync))
                .setNegativeButton("Close", null).show();
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            root.removeView(web);                               // the TV ran low on memory: start the page afresh
            web.destroy();
            makeWeb();
            home();
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onShowCustomView(View v, CustomViewCallback cb) {
            if (video != null) { cb.onCustomViewHidden(); return; }
            video = v;
            videoDone = cb;
            v.setBackgroundColor(Color.BLACK);
            root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        @Override public void onHideCustomView() {
            if (video != null) root.removeView(video);
            video = null;
            web.requestFocus();
        }
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    @Override protected void onResume() { super.onResume(); web.onResume(); sync(); }
    @Override protected void onPause() { CookieManager.getInstance().flush(); web.onPause(); super.onPause(); }
    @Override protected void onDestroy() {
        DownloadService.WATCHERS.remove(this);
        root.removeAllViews();
        web.destroy();
        super.onDestroy();
    }
}
