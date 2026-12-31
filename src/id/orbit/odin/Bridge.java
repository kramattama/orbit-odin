package id.orbit.odin;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Backward-compatible read-only ContentProvider (`content://id.orbit.odin.rom/...`)
 * used to pass `.nup` game files securely to Peanuts Native.
 */
public final class Bridge extends ContentProvider {
    public static final String AUTHORITY = "id.orbit.odin.rom";

    public static Uri uriFor(File file) {
        String path = file.getAbsolutePath();
        if (path.startsWith("/")) path = path.substring(1);
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY);
        for (String seg : path.split("/")) {
            if (!seg.isEmpty()) b.appendPath(seg);
        }
        return b.build();
    }

    private File file(Uri uri) {
        if (uri == null) return null;
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String s : segs) {
            if (s.contains("..")) return null;
            sb.append('/').append(s);
        }
        File f = new File(sb.toString());
        if (!f.exists() || !f.isFile()) return null;
        String name = f.getName().toLowerCase();
        if (!name.endsWith(".nup") && !name.endsWith(".nsp") && !name.endsWith(".xci")
                && !name.endsWith(".iso") && !name.endsWith(".chd") && !name.endsWith(".cso")
                && !name.endsWith(".rvz") && !name.endsWith(".3ds") && !name.endsWith(".cci")
                && !name.endsWith(".apk")) {
            return null;
        }
        // Only serve .apk files from Orbit's own cache/ota folder
        if (name.endsWith(".apk")) {
            File otaDir = getContext() != null ? new File(getContext().getExternalCacheDir(), "ota") : null;
            if (otaDir == null || !f.getAbsolutePath().startsWith(otaDir.getAbsolutePath())) {
                return null;
            }
        }
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = file(uri);
        if (f == null) return null;
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        MatrixCursor.RowBuilder r = c.newRow();
        for (String col : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) r.add(f.getName());
            else if (OpenableColumns.SIZE.equals(col)) r.add(f.length());
            else r.add(null);
        }
        return c;
    }

    @Override
    public String getType(Uri uri) {
        if (uri != null && uri.toString().toLowerCase().endsWith(".apk")) {
            return "application/vnd.android.package-archive";
        }
        return "application/octet-stream";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        if (f == null) throw new FileNotFoundException("ROM file not accessible: " + uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
