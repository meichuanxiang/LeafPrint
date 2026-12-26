package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

final class PrintRun {
  final Main a;
  final boolean send;
  final int page, total;
  final File source;
  final boolean pdf;
  final EditText ip;
  final RadioGroup mode;
  final CheckBox mono, all;
  SheetCount sheets;
  volatile boolean cancel;
  AlertDialog progress;

  PrintRun(Main a, boolean send) {
    this.a = a;
    this.send = send;
    source = a.source;
    pdf = a.pdf;
    page = a.page;
    total = a.total;
    ip = new EditText(a);
    mode = new RadioGroup(a);
    mono = new CheckBox(a);
    all = new CheckBox(a);
  }

  void dialog() {
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(a.dp(18), 0, a.dp(18), 0);
    if (send && total > 1) {
      all.setText(a.getString(R.string.page_range, total, page + 1));
      all.setChecked(true);
      box.addView(all);
    } else if (send && total == 1) {
      sheets = new SheetCount(a, a.sheets.get(), null);
      box.addView(sheets.view);
    }
    int stored = a.getPreferences(0).getInt("directQuality", 3);
    String[] hints = {
      "快速草稿    文字优先 · 150 dpi 采样", "标准    文档与表格 · 300 dpi", "高清    精细图像 · 600 dpi", "跟随打印机默认质量"
    };
    box.addView(mode);
    for (int i = 0; i < hints.length; i++) {
      RadioButton r = new RadioButton(a);
      r.setId(View.generateViewId());
      r.setText(hints[i]);
      mode.addView(r);
    }
    mode.check(mode.getChildAt(stored >= 3 && stored <= 5 ? stored - 3 : 3).getId());
    mono.setText("黑白打印");
    mono.setChecked(a.getPreferences(0).getBoolean("directMono", stored == 3));
    box.addView(mono);
    mode.setOnCheckedChangeListener((g, id) -> mono.setChecked(id == g.getChildAt(0).getId()));
    TextView note = new TextView(a);
    note.setText("A4 普通纸 · 单面 · 局域网明文直打\n草稿按 300 dpi 输出，细线和浅色可能变淡。切换档位后可调整黑白。");
    box.addView(note);
    ip.setHint("打印机 IPv4 地址");
    ip.setSingleLine();
    ip.setText(a.getPreferences(0).getString("host", ""));
    box.addView(ip);
    ScrollView sc = new ScrollView(a);
    sc.addView(box);
    AlertDialog.Builder b =
        new AlertDialog.Builder(a)
            .setTitle("局域网 · 文档直打")
            .setView(sc)
            .setNegativeButton("取消", null)
            .setPositiveButton(send ? "下一步" : "保存并检测", (d, i) -> start(false));
    if (send) b.setNeutralButton("只验证", (d, i) -> start(true));
    b.show();
  }

  void start(boolean dry) {
    String host = ip.getText().toString().trim();
    int idx = mode.indexOfChild(mode.findViewById(mode.getCheckedRadioButtonId()));
    int quality = idx == 3 ? 0 : idx + 3;
    boolean gray = mono.isChecked();
    PrintPages pages =
        send
            ? new PrintPages(total, page, all.isChecked(), sheets == null ? 1 : sheets.get())
            : null;
    if (send && !dry) {
      String selection =
          total == 1
              ? (pdf ? "单页 PDF" : "同一张照片")
              : all.isChecked() ? "整份 PDF" : "第 " + (page + 1) + " 页";
      new AlertDialog.Builder(a)
          .setTitle("确认打印 " + pages.count + " 张？")
          .setMessage(
              selection
                  + " · "
                  + Direct.label(quality)
                  + (gray ? " · 黑白" : " · 彩色")
                  + "\nA4 单面，共 "
                  + pages.count
                  + " 张。请确认纸张与墨水充足。")
          .setPositiveButton("确认打印", (d, i) -> run(host, quality, gray, pages, false))
          .setNegativeButton("取消", null)
          .show();
    } else run(host, quality, gray, pages, true);
  }

  void run(String host, int requested, boolean gray, PrintPages pages, boolean dry) {
    if (a.busy) return;
    if (sheets != null) a.sheets.set(pages.count);
    String expected = DeviceBinding.id(a);
    a.busy = true;
    progress =
        new AlertDialog.Builder(a)
            .setTitle(dry ? "无纸验证" : "局域网直打")
            .setMessage("核对设备和质量设置…")
            .setCancelable(false)
            .setNegativeButton("取消准备", null)
            .show();
    progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    Button stop = progress.getButton(-2);
    stop.setOnClickListener(
        v -> {
          cancel = true;
          stop.setEnabled(false);
        });
    a.worker.execute(
        () -> {
          File tmp = null;
          boolean started = false;
          String msg;
          try {
            Direct.Plan plan = Direct.check(host, expected, requested, gray);
            check();
            a.getPreferences(0)
                .edit()
                .putString("host", host)
                .putInt("directQuality", requested)
                .putBoolean("directMono", gray)
                .apply();
            msg = plan.message;
            if (send) {
              tmp = File.createTempFile("print", ".pwg", a.getCacheDir());
              int count = pages.count;
              prepare(tmp, plan.quality, gray, pages);
              PrintPages.Payload payload = new PrintPages.Payload(tmp, pages);
              check();
              String size =
                  String.format(java.util.Locale.ROOT, "%.2f MB", payload.length / 1048576.);
              if (dry) msg += "\n已生成 " + count + " 页，A4 单面共 " + count + " 张 · " + size + "，未发送文档。";
              else {
                CountDownLatch ready = new CountDownLatch(1);
                a.runOnUiThread(
                    () -> {
                      stop.setEnabled(false);
                      progress.setMessage("正在提交 " + count + " 页 · " + size + "，请勿重复打印");
                      ready.countDown();
                    });
                if (!ready.await(10, java.util.concurrent.TimeUnit.SECONDS))
                  throw new IOException("界面已关闭");
                check();
                Direct.check(host, expected, plan.quality, gray);
                check();
                started = true;
                Map<String, String> r = Direct.call(host, 2, payload, plan.quality, gray);
                msg =
                    "打印机已接收 "
                        + count
                        + " 页，任务 "
                        + r.getOrDefault("job-id", "")
                        + " · "
                        + size
                        + "\n"
                        + Direct.label(plan.quality)
                        + (gray ? " · 黑白" : " · 彩色")
                        + "。请检查出纸情况。";
                if (!"0".equals(r.get("_status")) || r.containsKey("_unsupported"))
                  msg += "\n设备报告参数有调整。";
              }
            }
          } catch (Exception | OutOfMemoryError e) {
            msg =
                started
                    ? "提交结果未确认，请查看打印机队列，避免重复打印。"
                    : cancel
                        ? "已取消，未发送。"
                        : "未发送。" + (e.getMessage() == null ? "请检查连接或可用空间。" : e.getMessage());
          } finally {
            if (tmp != null) tmp.delete();
          }
          final String result = msg;
          a.runOnUiThread(
              () -> {
                a.busy = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                progress.dismiss();
                a.updatePrintOptions();
                new AlertDialog.Builder(a)
                    .setTitle("局域网直打")
                    .setMessage(result)
                    .setPositiveButton("知道了", null)
                    .show();
              });
        });
  }

  void check() throws IOException {
    if (cancel || a.isFinishing() || a.isDestroyed()) throw new IOException("已停止");
  }

  void prepare(File f, int quality, boolean gray, PrintPages pages) throws IOException {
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
          final int n = i + 1;
          a.runOnUiThread(
              () ->
                  progress.setMessage(
                      pages.count > pages.distinct
                          ? "正在准备同一页，共 " + pages.count + " 张…"
                          : "准备第 " + n + " / " + pages.count + " 页…"));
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
                  if ((j & 127) == 0) check();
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
