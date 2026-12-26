package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.List;
import java.util.WeakHashMap;

final class Photos {
  static final WeakHashMap<Main, String> modes = new WeakHashMap<>();

  static void start(Main a, String mode) {
    modes.put(a, mode);
    String tip =
        "id".equals(mode)
            ? "按顺序选正反面两张图，依次裁到卡片边缘"
            : "portrait".equals(mode) ? "选择一张正面照" : "可多选，最多 12 张";
    Toast.makeText(a, tip, Toast.LENGTH_LONG).show();
    a.pickMany(72);
  }

  static void selected(Main a, List<Uri> inputs) {
    String m = modes.remove(a);
    if (inputs == null || inputs.isEmpty()) return;
    Photos p = new Photos(a, m == null ? "collage" : m, inputs);
    if (p.id && inputs.size() != 2) {
      p.error("请同时选中身份证正反面两张图");
      return;
    }
    if (p.portrait && inputs.size() != 1) {
      p.error("请只选一张照片");
      return;
    }
    if (inputs.size() > 12) {
      p.error("一次最多处理 12 张图片");
      return;
    }
    if ("pages".equals(m)) {
      p.next();
      return;
    }
    if (p.collage || p.portrait) {
      String[] options =
          p.collage
              ? new String[] {"每页 1 张", "每页 2 张", "每页 4 张", "每页 9 张"}
              : new String[] {"一寸 · 25 × 35 mm", "二寸 · 35 × 49 mm"};
      new AlertDialog.Builder(a)
          .setTitle(p.collage ? "A4 拼版" : "A4 排版 · 居中裁切")
          .setItems(
              options,
              (d, i) -> {
                p.per = p.collage ? new int[] {1, 2, 4, 9}[i] : (i == 0 ? 24 : 12);
                p.next();
              })
          .setOnCancelListener(d -> p.close())
          .show();
    } else p.next();
  }

  final Main a;
  final List<Uri> list;
  final boolean id, portrait, collage, homework;
  int per, index;
  PdfDocument doc = new PdfDocument();
  PdfDocument.Page page;

  Photos(Main a, String m, List<Uri> l) {
    this.a = a;
    list = l;
    id = m.equals("id");
    portrait = m.equals("portrait");
    collage = m.equals("collage") || m.equals("pages");
    homework = m.equals("homework");
    per = id ? 2 : 1;
  }

  void close() {
    if (page != null) {
      doc.finishPage(page);
      page = null;
    }
    doc.close();
  }

  void error(String s) {
    close();
    if (!a.isDestroyed()) Toast.makeText(a, s, Toast.LENGTH_LONG).show();
  }

  void next() {
    if (a.isDestroyed()) {
      close();
      return;
    }
    if (index == list.size()) {
      save();
      return;
    }
    new Thread(
            () -> {
              try {
                Uri u = list.get(index);
                if (!"content".equals(u.getScheme())) throw new IOException();
                Bitmap bm =
                    ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(a.getContentResolver(), u),
                        (d, info, s) -> {
                          d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                          double k =
                              Math.min(1., (collage && per > 1 ? 1400 : 2200.) / Math.max(w, h));
                          d.setTargetSize(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)));
                        });
                a.runOnUiThread(
                    () -> {
                      if (a.isFinishing() || a.isDestroyed()) {
                        close();
                        return;
                      }
                      if (collage) accept(bm, new Rect(0, 0, bm.getWidth(), bm.getHeight()), false);
                      else edit(bm);
                    });
              } catch (Exception | OutOfMemoryError ex) {
                a.runOnUiThread(() -> error("读取图片失败，请改用较小的 JPG 或 PNG"));
              }
            })
        .start();
  }

  class Crop extends View {
    Bitmap bm;
    final RectF img = new RectF(), box = new RectF(), r = new RectF();
    final ColorMatrixColorFilter grayFilter = filter();
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    boolean gray = homework;
    int corner;

    Crop(Bitmap b) {
      super(Photos.this.a);
      bm = b;
      setBackgroundColor(0xff152626);
    }

    void reset() {
      box.set(0, 0, 1, 1);
      invalidate();
    }

    Rect rect() {
      return new Rect(
          (int) (box.left * bm.getWidth()),
          (int) (box.top * bm.getHeight()),
          Math.round(box.right * bm.getWidth()),
          Math.round(box.bottom * bm.getHeight()));
    }

    protected void onDraw(Canvas c) {
      float k = Math.min((getWidth() - 40f) / bm.getWidth(), (getHeight() - 40f) / bm.getHeight());
      if (k <= 0) return;
      float x = (getWidth() - k * bm.getWidth()) / 2, y = (getHeight() - k * bm.getHeight()) / 2;
      img.set(x, y, getWidth() - x, getHeight() - y);
      p.setColorFilter(gray ? grayFilter : null);
      p.setStyle(Paint.Style.FILL);
      p.setColor(Color.WHITE);
      c.drawBitmap(bm, null, img, p);
      p.setColorFilter(null);
      r.set(
          x + box.left * img.width(),
          y + box.top * img.height(),
          x + box.right * img.width(),
          y + box.bottom * img.height());
      c.save();
      c.clipOutRect(r);
      c.drawColor(0xaa000000);
      c.restore();
      p.setColor(0xff50ffcb);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(4);
      c.drawRect(r, p);
      p.setStyle(Paint.Style.FILL);
      c.drawCircle(r.left, r.top, 14, p);
      c.drawCircle(r.left, r.bottom, 14, p);
      c.drawCircle(r.right, r.top, 14, p);
      c.drawCircle(r.right, r.bottom, 14, p);
    }

    @Override
    public boolean performClick() {
      super.performClick();
      return true;
    }

    public boolean onTouchEvent(MotionEvent ev) {
      if (ev.getAction() == MotionEvent.ACTION_UP) return performClick();
      if (img.isEmpty()) return true;
      float x = (ev.getX() - img.left) / img.width(), y = (ev.getY() - img.top) / img.height();
      if (ev.getAction() == MotionEvent.ACTION_DOWN)
        corner = (x < box.centerX() ? 0 : 1) + (y < box.centerY() ? 0 : 2);
      if (ev.getAction() == MotionEvent.ACTION_MOVE) {
        if ((corner & 1) == 0) box.left = Math.max(0, Math.min(x, box.right - .05f));
        else box.right = Math.min(1, Math.max(x, box.left + .05f));
        if (corner < 2) box.top = Math.max(0, Math.min(y, box.bottom - .05f));
        else box.bottom = Math.min(1, Math.max(y, box.top + .05f));
        invalidate();
      }
      return true;
    }
  }

  void edit(Bitmap b) {
    Crop v = new Crop(b);
    v.reset();
    LinearLayout layout = new LinearLayout(a);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.addView(v, -1, (int) (a.getResources().getDisplayMetrics().heightPixels * .42));
    LinearLayout bar = new LinearLayout(a);
    layout.addView(bar);
    for (String t : new String[] {"旋转", "重置", "黑白切换"}) {
      Button btn = new Button(a);
      btn.setText(t);
      bar.addView(btn, new LinearLayout.LayoutParams(0, -2, 1));
      btn.setOnClickListener(
          view -> {
            if (t.equals("黑白切换")) {
              v.gray = !v.gray;
              v.invalidate();
              return;
            }
            if (t.equals("旋转")) {
              Matrix m = new Matrix();
              m.setRotate(90);
              try {
                v.bm = Bitmap.createBitmap(v.bm, 0, 0, v.bm.getWidth(), v.bm.getHeight(), m, true);
              } catch (OutOfMemoryError e) {
                Toast.makeText(a, "内存不足", Toast.LENGTH_SHORT).show();
                return;
              }
            }
            v.reset();
          });
    }
    new AlertDialog.Builder(a)
        .setTitle("拖动四角裁剪  " + (index + 1) + "/" + list.size())
        .setMessage(id ? "请将卡片转为横向，裁至边缘。打印尺寸受驱动缩放影响。" : portrait ? "按所选比例自动居中裁切" : "可切换黑白增强")
        .setView(layout)
        .setPositiveButton(
            index + 1 == list.size() ? "生成预览" : "下一张", (d, i) -> accept(v.bm, v.rect(), v.gray))
        .setNegativeButton("取消", (d, i) -> close())
        .setOnCancelListener(d -> close())
        .show();
  }

  ColorMatrixColorFilter filter() {
    return new ColorMatrixColorFilter(
        new float[] {
          .42f, .84f, .14f, 0, -62, .42f, .84f, .14f, 0, -62, .42f, .84f, .14f, 0, -62, 0, 0, 0, 1,
          0
        });
  }

  void accept(Bitmap bm, Rect src, boolean gray) {
    try {
      if (src.isEmpty()) {
        error("请重新选择图片");
        return;
      }
      if (page == null)
        page = doc.startPage(new PdfDocument.PageInfo.Builder(595, 842, index / per).create());
      Canvas c = page.getCanvas();
      Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
      if (gray) p.setColorFilter(filter());
      int cols = portrait ? (per == 24 ? 6 : 4) : id ? 1 : per == 9 ? 3 : per == 4 ? 2 : 1,
          rows = per / cols;
      float w = portrait ? (per == 24 ? 25 : 35) * 72f / 25.4f : id ? 242.65f : 543f / cols - 8;
      float h = portrait ? (per == 24 ? 35 : 49) * 72f / 25.4f : id ? 153f : 790f / rows - 8;
      float gap = id ? 52 : 8;
      for (int j = 0; j < (portrait ? per : 1); j++) {
        int slot = portrait ? j : index % per;
        float cx = 297.5f + (slot % cols - (cols - 1) / 2f) * (w + gap),
            cy = 421 + (slot / cols - (rows - 1) / 2f) * (h + gap);
        float k =
            portrait
                ? Math.max(w / src.width(), h / src.height())
                : Math.min(w / src.width(), h / src.height());
        float dx = src.width() * k / 2, dy = src.height() * k / 2;
        c.save();
        c.clipRect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        c.drawBitmap(bm, src, new RectF(cx - dx, cy - dy, cx + dx, cy + dy), p);
        c.restore();
      }
      index++;
      if (index % per == 0 || index == list.size()) {
        doc.finishPage(page);
        page = null;
      }
      next();
    } catch (Exception | OutOfMemoryError e) {
      error("排版失败，请减少图片数量");
    }
  }

  void save() {
    new Thread(
            () -> {
              File tmp = null;
              try {
                tmp = File.createTempFile("photos", ".pdf", a.getCacheDir());
                try (OutputStream out = new FileOutputStream(tmp)) {
                  doc.writeTo(out);
                }
                File file = tmp;
                a.runOnUiThread(
                    () -> {
                      if (a.isDestroyed() || a.isFinishing()) file.delete();
                      else a.importPdf(file);
                    });
              } catch (Exception | OutOfMemoryError e) {
                if (tmp != null) tmp.delete();
                a.runOnUiThread(() -> Toast.makeText(a, "生成失败，请减少图片数量", Toast.LENGTH_LONG).show());
              } finally {
                close();
              }
            })
        .start();
  }
}
