package app.rema.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * 공유할 말씀 카드 이미지(card.png) 하나만 읽기 전용으로 내준다.
 * androidx FileProvider를 들이지 않으려고 직접 만든 아주 작은 제공자.
 */
public class CardImageProvider extends ContentProvider {

    static final Uri CARD = Uri.parse("content://app.rema.android.cardimage/card.png");

    static File file(Context context) {
        File dir = new File(context.getCacheDir(), "share");
        dir.mkdirs();
        return new File(dir, "card.png");
    }

    private File requested(Uri uri) throws FileNotFoundException {
        if (!CARD.getPath().equals(uri.getPath())) {
            throw new FileNotFoundException(uri.toString());
        }
        return file(getContext());
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "image/png";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("읽기 전용");
        }
        return ParcelFileDescriptor.open(requested(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    /** 카톡 등은 파일 이름과 크기를 먼저 묻는다 */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sortOrder) {
        File file;
        try {
            file = requested(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[] {"rema-card.png", file.length()});
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
