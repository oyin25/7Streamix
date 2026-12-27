package org.mayweb.streamix;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

/**
 * Starts the updater as soon as the Streamix app process is created.
 *
 * The manager itself performs only lightweight synchronous setup here.
 * Network checks and APK verification run on its background executor.
 */
public class StreamixUpdateInitProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        if (getContext() != null) {
            StreamixUpdateManager.initialize(getContext());
        }

        return true;
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(
            Uri uri,
            String selection,
            String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(
            Uri uri,
            ContentValues values,
            String selection,
            String[] selectionArgs) {
        return 0;
    }
}
