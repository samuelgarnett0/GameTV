package app.sitebox.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;
import java.util.function.Consumer;

final class Ui {
    private Ui() {}

    static void say(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }

    static void ask(Activity a, String title, String now, boolean web, Consumer<String> ok) {
        EditText e = new EditText(a);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (web ? InputType.TYPE_TEXT_VARIATION_URI : InputType.TYPE_TEXT_FLAG_CAP_WORDS));
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setText(now);
        e.setSelection(e.getText().length());
        if (web) e.setHint("example.com");
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(e)
            .setPositiveButton("Save", (x, w) -> ok.accept(e.getText().toString()))
            .setNegativeButton("Cancel", null).create();
        e.setOnEditorActionListener((v, action, ev) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            d.dismiss();
            ok.accept(e.getText().toString());
            return true;
        });
        d.show();
    }

    static void askSite(Activity a, Runnable after) {
        Prefs p = new Prefs(a);
        ask(a, "Which website should SiteBox open?", p.site(), true, s -> {
            String u = Rules.cleanAddress(s);
            if (u == null) { say(a, "That doesn't look like a web address. Try something like example.com"); askSite(a, after); return; }
            p.site(u);
            after.run();
        });
    }
}
