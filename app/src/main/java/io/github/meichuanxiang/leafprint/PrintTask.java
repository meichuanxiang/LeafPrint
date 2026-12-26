package io.github.meichuanxiang.leafprint;

import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import java.io.*;
import java.util.Locale;
import java.util.Map;

/**
 * Holds an open source independently of the Activity. Rendering and submission run off the UI
 * thread.
 */
final class PrintTask extends TransferService.Work {
  private final String host, expected;
  private final int requested;
  private final boolean gray, dry, pdf;
  private final PrintPages pages;
  private final SharedPreferences prefs;
  private final FileInputStream input;

  PrintTask(Main a, String host, int quality, boolean gray, PrintPages pages, boolean dry)
      throws IOException {
    super(pages == null ? "检测打印机" : dry ? "无纸验证" : "局域网直打");
    this.host = host;
    expected = DeviceBinding.id(a);
    requested = quality;
    this.gray = gray;
    this.pages = pages;
    this.dry = dry;
    prefs = a.getPreferences(0);
    pdf = a.pdf;
    // Keep the file readable even after the user opens another preview or leaves Main.
    input = pages == null ? null : new FileInputStream(a.source);
  }

  @Override
  void dispose() {
    if (input != null)
      try {
        input.close();
      } catch (IOException ignored) {
      }
  }

  private void copySource(File f) throws IOException {
    long size = input.getChannel().size();
    if (size < 1 || new android.os.StatFs(f.getParent()).getAvailableBytes() < size + 64000000L)
      throw new IOException("可用空间不足或文件为空");
    try (OutputStream out = new FileOutputStream(f)) {
      byte[] data = new byte[131072];
      int n;
      while ((n = input.read(data)) != -1) {
        check();
        out.write(data, 0, n);
      }
    }
    if (f.length() != size) throw new IOException("文件读取不完整");
  }

  private Direct.Plan validate(int quality) throws IOException {
    if (expected == null || !expected.equals(prefs.getString("boundDevice", null)))
      throw new IOException("打印机绑定已更改，请重新选择");
    Direct.Plan plan = Direct.check(host, expected, quality, gray);
    if (!expected.equals(prefs.getString("boundDevice", null)))
      throw new IOException("打印机绑定已更改，请重新选择");
    return plan;
  }

  private static String mb(long size) {
    return String.format(Locale.ROOT, "%.2f", size / 1048576.0);
  }

  @Override
  TransferService.Result execute(Context context) throws IOException {
    File source = null, job = null;
    try {
      progress("正在核对设备和质量设置…", -1);
      Direct.Plan plan = validate(requested);
      check();
      prefs
          .edit()
          .putString("host", host)
          .putInt("directQuality", requested)
          .putBoolean("directMono", gray)
          .apply();
      if (pages == null) return new TransferService.Result(plan.message);
      source = File.createTempFile("transfer", ".tmp", context.getCacheDir());
      copySource(source);
      job = File.createTempFile("print", ".pwg", context.getCacheDir());
      prepare(job, source, plan.quality);
      PrintPages.Payload payload = new PrintPages.Payload(job, pages);
      check();
      String size = mb(payload.length) + " MB";
      if (dry)
        return new TransferService.Result(
            "验证通过，未发送文档。\n" + pages.summary() + " · " + size + "\n" + plan.message);
      progress("准备完成，正在复核打印机…", -1);
      validate(plan.quality);
      irreversible();
      progress("发送 " + pages.count + " 页 · " + size, 0);
      Map<String, String> response =
          Direct.call(
              host,
              2,
              payload,
              plan.quality,
              gray,
              (written, length) -> {
                check();
                if (written == length) progress("已发送 " + size + "，等待打印机确认…", -1);
                else
                  progress("正在发送 " + mb(written) + " / " + size, (int) (100.0 * written / length));
              });
      String message =
          "打印机已接收 "
              + pages.count
              + " 页 · 任务 "
              + response.getOrDefault("job-id", "")
              + "\n"
              + pages.summary()
              + " · "
              + size
              + "\n"
              + Direct.label(plan.quality)
              + (gray ? " · 黑白" : " · 彩色")
              + "。请检查出纸情况。";
      if (!"0".equals(response.get("_status")) || response.containsKey("_unsupported"))
        message += "\n设备报告参数有调整。";
      return new TransferService.Result(message);
    } catch (Exception | OutOfMemoryError ex) {
      if (committed) throw new IOException("提交结果未确认，请先检查打印机队列，避免重复打印。");
      if (cancelled) throw new IOException("已取消，未发送。");
      throw new IOException(
          "未发送。"
              + (ex instanceof IOException && ex.getMessage() != null
                  ? ex.getMessage()
                  : "请检查连接或可用空间。"));
    } finally {
      if (job != null) job.delete();
      if (source != null) source.delete();
    }
  }

  void prepare(File f, File source, int quality) throws IOException {
    int dpi = quality == 5 ? 600 : 300;
    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f), 131072);
        PdfRenderer doc = pdf ? Main.open(source) : null) {
      Raster r = new Raster(out, dpi, gray, quality, pages.count);
      int scale = quality == 3 ? 2 : 1;
      int w = (r.width + scale - 1) / scale, h = (r.height + scale - 1) / scale;
      int band = Math.min(h, quality == 5 ? 1024 : h);
      Bitmap strip = Bitmap.createBitmap(w, band, Bitmap.Config.ARGB_8888);
      int[] line = new int[r.width], input = new int[w];
      try {
        // Never count reclaimable cache data: the source and the job are both in cache.
        android.os.StatFs storage = new android.os.StatFs(f.getParent());
        for (int i = 0; i < pages.distinct; i++) {
          check();
          String preparing =
              "准备原件第 " + (pages.sourcePage(i) + 1) + " 页（" + (i + 1) + "/" + pages.distinct + "）";
          progress(preparing, (int) (100L * i / pages.distinct));
          r.beginPage();
          try (PdfRenderer.Page p = pdf ? doc.openPage(pages.sourcePage(i)) : null) {
            Bitmap photo = pdf ? null : Main.image(source, h);
            try {
              RectF src =
                  new RectF(
                      0,
                      0,
                      pdf ? p.getWidth() : photo.getWidth(),
                      pdf ? p.getHeight() : photo.getHeight());
              int m = w / 24;
              for (int y = 0; y < h; y += band) {
                check();
                storage.restat(f.getParent());
                if (storage.getAvailableBytes() < 64000000) throw new IOException("可用空间不足");
                strip.eraseColor(Color.WHITE);
                Matrix fit = new Matrix();
                fit.setRectToRect(src, new RectF(m, m, w - m, h - m), Matrix.ScaleToFit.CENTER);
                fit.postTranslate(0, -y);
                if (pdf) p.render(strip, null, fit, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                else new Canvas(strip).drawBitmap(photo, fit, new Paint(Paint.FILTER_BITMAP_FLAG));
                for (int j = 0; j < band && j + y < h; j++) {
                  if ((j & 127) == 0) {
                    check();
                    int pct = (int) (((long) i * h + y + j) * 100L / ((long) pages.distinct * h));
                    if (pct > 0) progress(preparing, pct);
                  }
                  strip.getPixels(input, 0, w, 0, j, w, 1);
                  if (scale == 1) r.row(input);
                  else {
                    for (int x = 0; x < w; x++) {
                      int c = input[x];
                      if (gray) {
                        int l =
                            (77 * ((c >> 16) & 255) + 150 * ((c >> 8) & 255) + 29 * (c & 255)) >> 8;
                        l = l > 235 ? 255 : l & 240;
                        c = 0xff000000 | l * 65793;
                      }
                      line[2 * x] = line[2 * x + 1] = c;
                    }
                    r.row(line);
                    if ((j + y) * 2 + 1 < r.height) r.row(line);
                  }
                }
              }
            } finally {
              if (photo != null) photo.recycle();
            }
          }
          r.endPage();
        }
      } finally {
        strip.recycle();
      }
    }
  }
}
