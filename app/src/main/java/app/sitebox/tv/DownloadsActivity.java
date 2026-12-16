package app.sitebox.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;

public class DownloadsActivity extends Activity implements DownloadService.Watcher {
    private LinearLayout box;
    private final Map<DownloadService.Item, Button> rows = new LinkedHashMap<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(96, 54, 96, 54);
        ScrollView s = new ScrollView(this);
        s.addView(box);
        setContentView(s);
    }
    @Override protected void onResume() { super.onResume(); DownloadService.WATCHERS.add(this); draw(); }
    @Override protected void onPause() { DownloadService.WATCHERS.remove(this); super.onPause(); }

    private void draw() {
        box.removeAllViews();
        rows.clear();
        TextView t = new TextView(this);
        t.setTextSize(26);
        t.setPadding(0, 0, 0, 24);
        box.addView(t);
        for (DownloadService.Item i : DownloadService.ITEMS) {
            if (i.state == DownloadService.CHECKING) continue;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setTextSize(16);
            b.setText(describe(i));
            b.setOnClickListener(v -> pressed(i));
            box.addView(b);
            if (rows.isEmpty()) b.requestFocus();
            rows.put(i, b);
        }
        t.setText(rows.isEmpty() ? "No downloads yet" : "Downloads");
    }

    static String describe(DownloadService.Item i) {
        String s;
        switch (i.state) {
            case DownloadService.RUNNING:
                s = i.percent() < 0 ? Rules.size(i.done) : i.percent() + "% of " + Rules.size(i.total); break;
            case DownloadService.DONE: s = "Saved to " + i.where; break;
            case DownloadService.CANCELLED: s = "Cancelled"; break;
            default: s = i.message;
        }
        return (i.name.isEmpty() ? Rules.host(i.url) : i.name) + "\n" + s;
    }

    private void pressed(DownloadService.Item i) {
        if (i.active()) {
            new AlertDialog.Builder(this).setTitle("Stop this download?").setMessage(i.name)
                .setPositiveButton("Stop", (d, w) -> i.fetcher.cancel()).setNegativeButton("Keep going", null).show();
        } else if (i.state == DownloadService.DONE) {
            try {
                if (i.uri == null || Rules.extension(i.name).equals("apk")) throw new IllegalStateException();
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(i.uri, getContentResolver().getType(i.uri))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (RuntimeException e) { Ui.say(this, "Open this one from a file manager: " + i.where); }
        } else {
            DownloadService.ITEMS.remove(i);
            DownloadService.add(this, new DownloadService.Item(i.url, i.agent, i.referer, i.saveTo));
            Ui.say(this, "Trying again");
            draw();
        }
    }

    @Override public void changed(DownloadService.Item i, boolean finished) {
        Button b = rows.get(i);
        if (b != null) b.setText(describe(i)); else draw();
        if (finished && i.state == DownloadService.NO_DRIVE) { Ui.say(this, "No USB drive found. Plug one in and try again"); draw(); }
    }
}
