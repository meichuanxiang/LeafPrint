package io.github.meichuanxiang.leafprint;

import android.graphics.*;
import android.webkit.WebView;
import java.io.*;
import java.util.ArrayList;

/** Capture the current static page on the UI thread, then render one A4 band at a time. */
final class WebPages {
  static void preview(Main a, WebView web) {
    if (a.busy) return;
    final Picture picture;
    try {
      if (web.getProgress() < 100) throw new IllegalStateException();
      picture = web.capturePicture();
      if (picture == null || picture.getWidth() < 1 || picture.getHeight() < 1)
        throw new IllegalStateException();
    } catch (RuntimeException | OutOfMemoryError e) {
      Docs.note(a, "网页尚未加载完成或无法分页，请稍后再试");
      return;
    }
    a.busy = true;
    a.status.setText("正在生成网页分页预览…");
    a.worker.execute(
        () -> {
          File file = null;
          try {
            file = render(a, picture);
            File done = file;
            a.runOnUiThread(
                () -> {
                  a.busy = false;
                  if (a.isFinishing() || a.isDestroyed()) done.delete();
                  else a.importPdf(done);
                });
          } catch (Exception | OutOfMemoryError e) {
            if (file != null) file.delete();
            a.runOnUiThread(
                () -> {
                  a.busy = false;
                  if (!a.isDestroyed()) a.status.setText("无法为此网页分页，请改用网页系统打印");
                });
          }
        });
  }

  static File render(Main a, Picture picture) throws IOException {
    final int width = 1240, height = 1754, margin = 48, band = height - 2 * margin;
    double scale = (width - 2.0 * margin) / picture.getWidth();
    int count = (int) Math.ceil(picture.getHeight() * scale / band);
    if (count < 1 || count > 1000) throw new IOException("网页长度异常");
    ArrayList<File> files = new ArrayList<>();
    File result = null;
    boolean saved = false;
    Bitmap sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    try {
      Canvas canvas = new Canvas(sheet);
      for (int i = 0; i < count; i++) {
        if (a.isFinishing() || a.isDestroyed()) throw new IOException();
        sheet.eraseColor(Color.WHITE);
        canvas.save();
        canvas.clipRect(margin, margin, width - margin, height - margin);
        canvas.translate(margin, margin - i * band);
        canvas.scale((float) scale, (float) scale);
        picture.draw(canvas);
        canvas.restore();
        File page = File.createTempFile("webpage", ".jpg", a.getCacheDir());
        files.add(page);
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(page))) {
          if (!sheet.compress(Bitmap.CompressFormat.JPEG, 94, out)) throw new IOException();
        }
      }
      result = File.createTempFile("webpage", ".pdf", a.getCacheDir());
      try (OutputStream out = new BufferedOutputStream(new FileOutputStream(result))) {
        ScanPdf.write(files, out);
      }
      saved = true;
      return result;
    } finally {
      sheet.recycle();
      for (File page : files) page.delete();
      if (!saved && result != null) result.delete();
    }
  }
}
