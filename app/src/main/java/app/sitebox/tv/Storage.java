package app.sitebox.tv;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds drives and creates files on them. */
final class Storage {
    static final class Drive {
        String id, label;
        boolean usb;
        File appDir;
    }
    static final class NoDrive extends Fetcher.Fatal { NoDrive() { super("No USB drive found"); } }

    private Storage() {}

    static List<Drive> drives(Context c) {
        List<Drive> out = new ArrayList<>();
        StorageManager sm = c.getSystemService(StorageManager.class);
        for (File f : c.getExternalFilesDirs(null)) {
            if (f == null || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(f))) continue;
            StorageVolume v = sm.getStorageVolume(f);
            if (v == null) continue;
            Drive d = new Drive();
            d.usb = v.isRemovable() && !v.isPrimary();
            d.id = d.usb ? String.valueOf(v.getUuid()) : Prefs.TV;
            d.label = d.usb ? v.getDescription(c) : "TV storage";
            d.appDir = f;
            out.add(d);
        }
        return out;
    }

    private static Drive choose(Context c, String saveTo) throws NoDrive {
        for (Drive d : drives(c)) {
            if (saveTo.equals(Prefs.TV) ? !d.usb : d.usb && (saveTo.equals(Prefs.USB) || saveTo.equals("usb:" + d.id))) return d;
        }
        throw new NoDrive();
    }

    /** An open file on the chosen drive. */
    static final class Target {
        Uri uri;
        String where;
        private File part, file;
        private ContentResolver cr;
        private ParcelFileDescriptor fd;
        private FileOutputStream stream;
        private RandomAccessFile raf;
        private FileChannel ch;
        private boolean pending, document;

        void write(byte[] b, int n) throws IOException {
            ByteBuffer buf = ByteBuffer.wrap(b, 0, n);
            while (buf.hasRemaining()) ch.write(buf);
        }
        void restart() throws IOException { ch.truncate(0); ch.position(0); }

        private void close() throws IOException {
            try { if (ch != null) ch.close(); }
            finally {
                if (stream != null) stream.close();
                if (raf != null) raf.close();
                if (fd != null) fd.close();
            }
        }
        void finish() throws IOException {
            ch.force(true);                 // make sure it's really on the drive before saying so
            close();
            if (pending) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(uri, v, null, null);
            }
            if (part != null && !part.renameTo(file)) throw new IOException("Couldn't name the finished file");
        }
        void discard() {
            try { close(); } catch (IOException ignored) {}
            try {
                if (part != null) part.delete();
                else if (document) DocumentsContract.deleteDocument(cr, uri);
                else if (uri != null) cr.delete(uri, null, null);
            } catch (Exception ignored) {}   // the drive may already be gone
        }
    }

    static Target create(Context c, String saveTo, String name, String mime, long total) throws IOException {
        Prefs prefs = new Prefs(c);
        ContentResolver cr = c.getContentResolver();
        // Judge by the file's ending: a mismatched type would make Android add a second ending
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Rules.extension(name));
        if (type == null) type = "application/octet-stream";

        if (saveTo.equals(Prefs.PICKED)) {
            Target t = new Target();
            t.cr = cr;
            t.document = true;
            try {
                Uri tree = Uri.parse(prefs.picked());
                Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                t.uri = DocumentsContract.createDocument(cr, dir, type, name);
                if (t.uri == null) throw new IOException("no document");
                openFd(t);
            } catch (Exception e) { t.discard(); throw new Fetcher.Fatal("Can't reach the folder you picked. Choose it again in Settings"); }
            t.where = "your chosen folder";
            return t;
        }

        Drive d = choose(c, saveTo);
        if (total > 0 && total > d.appDir.getUsableSpace())
            throw new Fetcher.Fatal("Not enough room on " + d.label + ": needs " + Rules.size(total) + ", has " + Rules.size(d.appDir.getUsableSpace()));
        String sub = prefs.folder() + (prefs.on("sort") ? "/" + Rules.folderFor(name, mime) : "");

        if (Build.VERSION.SDK_INT >= 29) {
            Target t = new Target();
            t.cr = cr;
            try {
                String vol = d.usb ? d.id.toLowerCase(Locale.US) : MediaStore.VOLUME_EXTERNAL_PRIMARY;
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, type);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                t.uri = cr.insert(MediaStore.Downloads.getContentUri(vol), v);
                if (t.uri == null) throw new IOException("no entry");
                t.pending = true;
                openFd(t);
                t.where = d.label + " › Download/" + sub;
                return t;
            } catch (Exception e) { t.discard(); }     // some TVs don't index USB drives: use the app's folder on the same drive
        }
        File dir = new File(d.appDir, sub);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("the drive may be read-only");
        Target t = new Target();
        String ext = Rules.extension(name), stem = ext.isEmpty() ? name : name.substring(0, name.length() - ext.length() - 1);
        t.file = new File(dir, name);
        for (int i = 1; t.file.exists() || new File(t.file.getPath() + ".part").exists(); i++)
            t.file = new File(dir, stem + " (" + i + ")" + (ext.isEmpty() ? "" : "." + ext));
        t.part = new File(t.file.getPath() + ".part");
        t.raf = new RandomAccessFile(t.part, "rw");
        t.ch = t.raf.getChannel();
        t.where = d.label + " › Android/data/" + c.getPackageName() + "/files/" + sub;
        return t;
    }

    private static void openFd(Target t) throws IOException {
        t.fd = t.cr.openFileDescriptor(t.uri, "rw");
        if (t.fd == null) throw new IOException("no file");
        t.stream = new FileOutputStream(t.fd.getFileDescriptor());
        t.ch = t.stream.getChannel();
    }
}
