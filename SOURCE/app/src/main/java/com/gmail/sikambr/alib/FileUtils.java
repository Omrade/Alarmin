package com.gmail.sikambr.alib;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * @author Андрей (Sikambr), 18.11.2021
 */
public class FileUtils {

    public static String getCanonicalFolder(String folder) {
        try {
            folder = new File(folder).getCanonicalPath();
        } catch (IOException e) {
        }
        return folder;
    }

    // Resolve the application storage roots reported by Android.



























    private static String[] doGetRootDirs(Context context) {
        if (Build.VERSION.SDK_INT >= 19) {
            // Device-specific external storage paths vary.

            File[] filesDirs = ContextCompat.getExternalFilesDirs(context, null);
            String[] rootDirs = new String[filesDirs.length];
            for (int i = 0; i < filesDirs.length; i++) {
                rootDirs[i] = getCanonicalFolder(filesDirs[i].getAbsolutePath()).replaceFirst("(?i)/Android/.*", "");
            }
            if (rootDirs.length > 0) {
                return rootDirs;
            }
        }
        return new String[]{getCanonicalFolder(Environment.getExternalStorageDirectory().getAbsolutePath())};
    }

    private static volatile String[] ROOT_DIRS;

    public static String[] getRootDirs(Context context) {
        String[] dirs = ROOT_DIRS;
        if (dirs == null) {
            synchronized (FileUtils.class) {
                dirs = ROOT_DIRS;
                if (dirs == null) {
                    dirs = ROOT_DIRS = doGetRootDirs(context);
                }
            }
        }
        return dirs;
    }

    public static String getExternalRootDir(Context context) {
        String[] dirs = getRootDirs(context);
        return dirs[dirs.length - 1];
    }

    private static String replaceToExternalPath(Context context, String path) {
        if (path == null) {
            return path;
        }
        return path.replaceFirst("(?i)/storage/.+?/", getExternalRootDir(context) + "/");
    }

    public static Uri getValidFileUri(Context context, String uriString) {
        if (uriString == null)
            return null;
        Uri uri = Uri.parse(uriString);
        if (uri.getScheme() == null)
            uri = Uri.parse("file://" + uri.toString());
        return adjustFileUri(context, uri);
    }

    public static Uri adjustFileUri(Context context, Uri uri) {
        String srcPath = uri.getPath();
        if (!ContentResolver.SCHEME_FILE.equals(uri.getScheme()) || (srcPath == null) || ((new File(srcPath)).exists())) {
            return uri;
        }
        String newPath = adjustFilePath(context, srcPath);
        if (srcPath.equals(newPath)) {
            return uri;
        }
        return Uri.fromFile(new File(newPath));
    }

    public static String adjustFilePath(Context context, String srcPath) {
        if ((srcPath == null) || ((new File(srcPath)).exists())) {
            return srcPath;
        }
        String newPath = replaceToExternalPath(context, srcPath);
        if (srcPath.equals(newPath)) {
            return srcPath;
        }
        File newFile = new File(newPath);
        if (!newFile.exists()) {
            return srcPath;
        }
        try {
            return newFile.getCanonicalPath();
        } catch (IOException e) {
            return srcPath;
        }
    }

}
