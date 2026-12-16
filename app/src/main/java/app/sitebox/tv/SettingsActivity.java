package app.sitebox.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public class SettingsActivity extends Activity {
    private Prefs p;
    private LinearLayout box;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = new Prefs(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(96, 54, 96, 54);
        ScrollView s = new ScrollView(this);
        s.addView(box);
        setContentView(s);
        draw(0);
    }

    private void row(String label, String value, Runnable r) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setTextSize(18);
        b.setText(value == null ? label : label + ":  " + value);
        int at = box.getChildCount();
        b.setOnClickListener(v -> { r.run(); draw(at); });
        box.addView(b);
    }
    private void flip(String label, String key) { row(label, p.on(key) ? "On" : "Off", () -> p.on(key, !p.on(key))); }

    private void draw(int focus) {
        box.removeAllViews();
        TextView t = new TextView(this);
        t.setText("SiteBox settings");
        t.setTextSize(26);
        t.setPadding(0, 0, 0, 24);
        box.addView(t);
        row("Website", p.site().isEmpty() ? "Not set" : p.site(), () -> Ui.askSite(this, () -> draw(1)));
        row("Save downloads to", saveLabel(), this::chooseDrive);
        if (!p.saveTo().equals(Prefs.PICKED)) {
            row("Folder name", p.folder(), () -> Ui.ask(this, "Folder name", p.folder(), false, s -> { p.folder(s); draw(3); }));
            flip("Sort into Videos, Music, Documents and so on", "sort");
        }
        flip("Block ads", "ads");
        flip("Stay on this website", "stay");
        row("Forget other allowed websites (" + p.allowed().size() + ")", null, () -> p.allowed(new HashSet<>()));
        row("Sign out and clear cookies", null, () -> CookieManager.getInstance().removeAllCookies(ok -> Ui.say(this, "Cleared")));
        box.getChildAt(Math.max(1, Math.min(focus, box.getChildCount() - 1))).requestFocus();
    }

    private String saveLabel() {
        String s = p.saveTo();
        if (s.equals(Prefs.TV)) return "TV storage";
        if (s.equals(Prefs.PICKED)) return "A folder you picked";
        for (Storage.Drive d : Storage.drives(this))
            if (d.usb && (s.equals(Prefs.USB) || s.equals("usb:" + d.id))) return "USB (" + d.label + ")";
        return "USB (none plugged in)";
    }

    private void chooseDrive() {
        List<String> names = new ArrayList<>(), ids = new ArrayList<>();
        names.add("Any USB drive (recommended)"); ids.add(Prefs.USB);
        for (Storage.Drive d : Storage.drives(this)) if (d.usb) { names.add("Only " + d.label); ids.add("usb:" + d.id); }
        names.add("TV storage"); ids.add(Prefs.TV);
        names.add("Pick a folder…"); ids.add(Prefs.PICKED);
        new AlertDialog.Builder(this).setTitle("Save downloads to").setItems(names.toArray(new String[0]), (x, i) -> {
            if (!ids.get(i).equals(Prefs.PICKED)) { p.saveTo(ids.get(i)); draw(2); return; }
            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 1); }
            catch (Exception e) { Ui.say(this, "This TV doesn't include a folder picker"); }
        }).show();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        Uri u = data == null ? null : data.getData();
        if (res != RESULT_OK || u == null) return;
        getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        p.picked(u.toString());
        p.saveTo(Prefs.PICKED);
        draw(2);
    }
}
