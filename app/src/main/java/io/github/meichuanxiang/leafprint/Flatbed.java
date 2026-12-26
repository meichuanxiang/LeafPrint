package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;

final class Flatbed {
  final Main a;
  final SharedPreferences prefs;
  final ArrayList<File> pages = new ArrayList<>();
  Escl current;
  String host;

  Flatbed(Main main) {
    a = main;
    prefs = a.getPreferences(0);
  }

  boolean gone() {
    return a.isFinishing() || a.isDestroyed();
  }

  void close() {
    if (current != null) current.cancel();
    a.worker.execute(this::clear);
  }

  void clear() {
    for (File f : pages) f.delete();
    pages.clear();
  }

  void open() {
    if (a.busy) return;
    if (!pages.isEmpty()) {
      review();
      return;
    }
    DeviceBinding.require(
        a,
        () -> {
          host = prefs.getString("scanner", prefs.getString("host", ""));
          setup();
        });
  }

  void setup() {
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(a.dp(20), 0, a.dp(20), 0);
    EditText ip = new EditText(a);
    ip.setSingleLine();
    ip.setText(host);
    ip.setHint("打印机 IP 地址");
    box.addView(ip);
    Button find = new Button(a);
    find.setText(R.string.find_scanner);
    box.addView(find);
    find.setOnClickListener(v -> DeviceDiscovery.show(a, true, ip::setText));
    new AlertDialog.Builder(a)
        .setTitle("已绑定设备 · 平板扫描")
        .setMessage("原稿正面朝下，对齐玻璃板标记并合盖。每次扫描一页，可换页合成 PDF。请仅在可信 Wi-Fi 使用，扫描图像在局域网内明文传输。")
        .setView(box)
        .setPositiveButton("开始扫描", (d, i) -> run(ip.getText().toString().trim(), false))
        .setNeutralButton("检测连接", (d, i) -> run(ip.getText().toString().trim(), true))
        .setNegativeButton("返回", null)
        .show();
  }

  void run(String address, boolean test) {
    host = address;
    Escl dev;
    try {
      dev = new Escl(host, DeviceBinding.id(a));
    } catch (IOException e) {
      problem(e.getMessage());
      return;
    }
    current = dev;
    a.busy = true;
    AlertDialog wait =
        new AlertDialog.Builder(a)
            .setTitle(test ? "检测连接" : "扫描第 " + (pages.size() + 1) + " 页")
            .setMessage(test ? "正在核对设备及扫描能力，不会启动扫描…" : "请保持盖板关闭，等待打印机传回图像…")
            .setCancelable(false)
            .setNegativeButton("停止等待", null)
            .show();
    wait.getButton(-2)
        .setOnClickListener(
            v -> {
              v.setEnabled(false);
              wait.setMessage("正在停止接收，打印机可能仍会完成本页…");
              dev.cancel();
            });
    a.worker.execute(
        () -> {
          File f = null;
          Bitmap bm = null;
          String error = null;
          try {
            if (test) dev.probe();
            else {
              f = File.createTempFile("flatbed-", ".jpg", a.getCacheDir());
              dev.scan(f);
              bm = Main.image(f, 1100);
              if (bm == null) throw new IOException("图像无法解码");
            }
          } catch (Exception | OutOfMemoryError ex) {
            error =
                ex instanceof IOException && ex.getMessage() != null
                    ? ex.getMessage()
                    : "请检查打印机地址、Wi-Fi 和网络扫描服务";
          }
          final File file = f;
          final Bitmap image = bm;
          final String err = error;
          a.runOnUiThread(
              () -> {
                a.busy = false;
                current = null;
                if (gone() || dev.cancelled || err != null) {
                  if (file != null) file.delete();
                  if (image != null) image.recycle();
                }
                if (gone()) return;
                wait.dismiss();
                if (dev.cancelled) {
                  if (!pages.isEmpty()) review();
                  return;
                }
                if (err != null) {
                  problem(err);
                  return;
                }
                prefs.edit().putString("scanner", host).apply();
                if (test) {
                  new AlertDialog.Builder(a)
                      .setTitle("扫描仪已连接")
                      .setMessage("已绑定设备  ·  彩色 " + dev.dpi + " dpi\n请放好原稿并合盖。")
                      .setPositiveButton("开始扫描", (d, i) -> run(host, false))
                      .setNegativeButton("返回", null)
                      .show();
                } else {
                  pages.add(file);
                  review(image);
                }
              });
        });
  }

  void problem(String message) {
    new AlertDialog.Builder(a)
        .setTitle("扫描未完成")
        .setMessage(
            message
                + "\n请确认手机和已绑定设备 连接同一 Wi-Fi。"
                + (pages.isEmpty() ? "" : "\n已保留 " + pages.size() + " 页。"))
        .setPositiveButton("检查地址", (d, i) -> setup())
        .setNegativeButton(
            pages.isEmpty() ? "关闭" : "查看已扫页",
            (d, i) -> {
              if (!pages.isEmpty()) review();
            })
        .show();
  }

  void review() {
    if (pages.isEmpty()) {
      setup();
      return;
    }
    a.busy = true;
    a.worker.execute(
        () -> {
          Bitmap b = null;
          try {
            b = Main.image(pages.get(pages.size() - 1), 1100);
          } catch (Exception | OutOfMemoryError ignored) {
          }
          Bitmap result = b;
          a.runOnUiThread(
              () -> {
                a.busy = false;
                if (!gone()) review(result);
              });
        });
  }

  void review(Bitmap bm) {
    ImageView view = new ImageView(a);
    view.setImageBitmap(bm);
    view.setAdjustViewBounds(true);
    view.setMaxHeight((int) (a.getResources().getDisplayMetrics().heightPixels * .42));
    AlertDialog dlg =
        new AlertDialog.Builder(a)
            .setTitle("已扫描 " + pages.size() + " 页 · 末页预览")
            .setMessage("换好原稿后点「扫下一页」。生成 PDF 后可翻页核对并保存。")
            .setView(view)
            .setPositiveButton("生成 PDF", (d, i) -> finish())
            .setNeutralButton("扫下一页", (d, i) -> run(host, false))
            .setNegativeButton(
                "删除末页",
                (d, i) ->
                    new AlertDialog.Builder(a)
                        .setMessage("删除最后扫描的一页？")
                        .setPositiveButton(
                            "删除",
                            (q, k) -> {
                              pages.remove(pages.size() - 1).delete();
                              review();
                            })
                        .setNegativeButton("保留", (q, k) -> review())
                        .show())
            .create();
    dlg.setOnDismissListener(d -> view.setImageDrawable(null));
    dlg.show();
  }

  void finish() {
    a.busy = true;
    AlertDialog wait =
        new AlertDialog.Builder(a).setMessage("正在合成 A4 PDF…").setCancelable(false).show();
    a.worker.execute(
        () -> {
          File temp = null;
          boolean ok = false;
          try {
            temp = File.createTempFile("hp-scan-", ".pdf", a.getCacheDir());
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
              ScanPdf.write(pages, out);
            }
            try (android.graphics.pdf.PdfRenderer r = Main.open(temp)) {
              ok = r.getPageCount() == pages.size();
            }
          } catch (Exception | OutOfMemoryError ignored) {
          }
          final File file = temp;
          final boolean success = ok;
          a.runOnUiThread(
              () -> {
                a.busy = false;
                if ((!success || gone()) && file != null) file.delete();
                if (gone()) return;
                wait.dismiss();
                if (!success) {
                  problem("合成 PDF 失败，请检查剩余空间或重扫末页");
                  return;
                }
                clear();
                a.importPdf(file);
              });
        });
  }
}
