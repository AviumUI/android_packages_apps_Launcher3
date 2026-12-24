/*
 * Copyright (C) 2019 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.lineage.trust.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

public class TrustDatabaseHelper extends SQLiteOpenHelper {
    private static final int DATABASE_VERSION = 1;
    private static final String DATABASE_NAME = "trust_apps_db";

    private static final String TABLE_NAME = "trust_apps";
    private static final String KEY_UID = "uid";
    private static final String KEY_PKGNAME = "pkgname";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_PROTECTED = "protected";

    @Nullable
    private static TrustDatabaseHelper sSingleton;

    private final Object mCacheLock = new Object();
    private boolean mCacheLoaded;
    private final Set<String> mHiddenPackages = new HashSet<>();
    private final Set<String> mProtectedPackages = new HashSet<>();

    private TrustDatabaseHelper(@NonNull Context context) {
        super(context.getApplicationContext(), DATABASE_NAME, null, DATABASE_VERSION);
    }

    public static synchronized TrustDatabaseHelper getInstance(@NonNull Context context) {
        if (sSingleton == null) {
            sSingleton = new TrustDatabaseHelper(context.getApplicationContext());
        }

        return sSingleton;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String CMD_CREATE_TABLE = "CREATE TABLE " + TABLE_NAME +
                "(" +
                KEY_UID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                KEY_PKGNAME + " TEXT," +
                KEY_HIDDEN + " INTEGER DEFAULT 0," +
                KEY_PROTECTED + " INTEGER DEFAULT 0" +
                ")";
        db.execSQL(CMD_CREATE_TABLE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    private void ensureCacheLoadedLocked() {
        if (mCacheLoaded) {
            return;
        }
        mHiddenPackages.clear();
        mProtectedPackages.clear();
        try {
            SQLiteDatabase db = getReadableDatabase();
            String[] columns = new String[]{KEY_PKGNAME, KEY_HIDDEN, KEY_PROTECTED};
            try (Cursor cursor = db.query(TABLE_NAME, columns,
                    KEY_HIDDEN + " = 1 OR " + KEY_PROTECTED + " = 1",
                    null, null, null, null)) {
                int pkgIdx = cursor.getColumnIndex(KEY_PKGNAME);
                int hiddenIdx = cursor.getColumnIndex(KEY_HIDDEN);
                int protectedIdx = cursor.getColumnIndex(KEY_PROTECTED);
                while (cursor.moveToNext()) {
                    String pkg = cursor.getString(pkgIdx);
                    if (pkg == null) {
                        continue;
                    }
                    if (cursor.getInt(hiddenIdx) == 1) {
                        mHiddenPackages.add(pkg);
                    }
                    if (cursor.getInt(protectedIdx) == 1) {
                        mProtectedPackages.add(pkg);
                    }
                }
            }
            mCacheLoaded = true;
        } catch (Exception e) {
            // Leave cache unloaded so next access retries once DB is available
        }
    }

    public void addHiddenApp(@NonNull String packageName) {
        if (isPackageHidden(packageName)) {
            return;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            ContentValues values = new ContentValues();
            values.put(KEY_PKGNAME, packageName);
            values.put(KEY_HIDDEN, 1);

            int rows = db.update(TABLE_NAME, values, KEY_PKGNAME + " = ?",
                    new String[]{packageName});
            if (rows < 1) {
                // Entry doesn't exist, create a new one
                db.insertOrThrow(TABLE_NAME, null, values);
            }
            db.setTransactionSuccessful();
            synchronized (mCacheLock) {
                if (mCacheLoaded) {
                    mHiddenPackages.add(packageName);
                }
            }
        } catch (Exception e) {
            // Ignored
        } finally {
            db.endTransaction();
        }
    }

    public void addProtectedApp(@NonNull String packageName) {
        if (isPackageProtected(packageName)) {
            return;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            ContentValues values = new ContentValues();
            values.put(KEY_PKGNAME, packageName);
            values.put(KEY_PROTECTED, 1);

            int rows = db.update(TABLE_NAME, values, KEY_PKGNAME + " = ?",
                    new String[]{packageName});
            if (rows < 1) {
                // Entry doesn't exist, create a new one
                db.insertOrThrow(TABLE_NAME, null, values);
            }
            db.setTransactionSuccessful();
            synchronized (mCacheLock) {
                if (mCacheLoaded) {
                    mProtectedPackages.add(packageName);
                }
            }
        } catch (Exception e) {
            // Ignored
        } finally {
            db.endTransaction();
        }
    }

    public void removeHiddenApp(@NonNull String packageName) {
        if (!isPackageHidden(packageName)) {
            return;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            ContentValues values = new ContentValues();
            values.put(KEY_HIDDEN, 0);

            db.update(TABLE_NAME, values, KEY_PKGNAME + " = ?", new String[]{packageName});
            db.setTransactionSuccessful();
            synchronized (mCacheLock) {
                if (mCacheLoaded) {
                    mHiddenPackages.remove(packageName);
                }
            }
        } catch (Exception e) {
            // Ignored
        } finally {
            db.endTransaction();
        }
    }

    public void removeProtectedApp(@NonNull String packageName) {
        if (!isPackageProtected(packageName)) {
            return;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            ContentValues values = new ContentValues();
            values.put(KEY_PROTECTED, 0);

            db.update(TABLE_NAME, values, KEY_PKGNAME + " = ?", new String[]{packageName});
            db.setTransactionSuccessful();
            synchronized (mCacheLock) {
                if (mCacheLoaded) {
                    mProtectedPackages.remove(packageName);
                }
            }
        } catch (Exception e) {
            // Ignored
        } finally {
            db.endTransaction();
        }
    }

    public boolean isPackageHidden(@NonNull String packageName) {
        synchronized (mCacheLock) {
            ensureCacheLoadedLocked();
            return mHiddenPackages.contains(packageName);
        }
    }

    public boolean isPackageProtected(@NonNull String packageName) {
        synchronized (mCacheLock) {
            ensureCacheLoadedLocked();
            return mProtectedPackages.contains(packageName);
        }
    }
}
