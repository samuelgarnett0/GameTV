package app.sitebox.tv;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Set;

final class Prefs {
    static final String USB = "usb", TV = "internal", PICKED = "picked";
    final SharedPreferences p;

    Prefs(Context c) { p = c.getSharedPreferences("sitebox", Context.MODE_PRIVATE); }

    String site() { return p.getString("site", ""); }
    void site(String s) { p.edit().putString("site", s).apply(); }
    /** "usb" (any USB drive, the default), "usb:ID" (one drive), "internal" or "picked". */
    String saveTo() { return p.getString("saveTo", USB); }
    void saveTo(String s) { p.edit().putString("saveTo", s).apply(); }
    String picked() { return p.getString("picked", ""); }
    void picked(String s) { p.edit().putString("picked", s).apply(); }
    String folder() { return p.getString("folder", "SiteBox"); }
    void folder(String s) { p.edit().putString("folder", Rules.cleanFolder(s)).apply(); }
    boolean on(String key) { return p.getBoolean(key, true); }
    void on(String key, boolean v) { p.edit().putBoolean(key, v).apply(); }
    Set<String> allowed() { return new HashSet<>(p.getStringSet("allowed", new HashSet<>())); }
    void allowed(Set<String> s) { p.edit().putStringSet("allowed", new HashSet<>(s)).apply(); }
}
