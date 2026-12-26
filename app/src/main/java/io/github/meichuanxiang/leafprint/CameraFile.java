package io.github.meichuanxiang.leafprint;

import android.content.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

public class CameraFile extends ContentProvider {
  public boolean onCreate() {
    return true;
  }

  public String getType(Uri u) {
    return "image/jpeg";
  }

  public android.database.Cursor query(Uri u, String[] p, String s, String[] a, String o) {
    return null;
  }

  public Uri insert(Uri u, ContentValues v) {
    return null;
  }

  public int update(Uri u, ContentValues v, String s, String[] a) {
    return 0;
  }

  public int delete(Uri u, String s, String[] a) {
    return 0;
  }

  static boolean valid(String n) {
    return n != null && n.matches("shot[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}[.]jpg");
  }

  public ParcelFileDescriptor openFile(Uri u, String m) throws FileNotFoundException {
    String n = u.getLastPathSegment();
    if (!valid(n) || u.getPathSegments().size() != 1) throw new FileNotFoundException();
    return ParcelFileDescriptor.open(
        new File(getContext().getCacheDir(), n), ParcelFileDescriptor.parseMode(m));
  }
}
