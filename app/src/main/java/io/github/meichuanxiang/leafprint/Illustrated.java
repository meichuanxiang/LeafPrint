package io.github.meichuanxiang.leafprint;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.*;
import java.io.*;
import java.util.regex.*;

final class Illustrated {
  static final Pattern TAG =
      Pattern.compile(
          "\\[\\[IMG:\\s*(\\d{1,4})\\s*,\\s*(\\d{1,4})\\s*,\\s*(\\d{1,4})\\s*,\\s*(\\d{1,4})\\s*\\]\\]");
  final PdfDocument pdf = new PdfDocument();
  final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
  PdfDocument.Page page;
  int y, n;

  Canvas space(int height) throws IOException {
    if (height > 758) throw new IOException("内容过高");
    if (page == null || y + height > 758) {
      finish();
      if (++n > 80) throw new IOException("超过 80 页");
      page = pdf.startPage(new PdfDocument.PageInfo.Builder(595, 842, n).create());
      y = 0;
    }
    return page.getCanvas();
  }

  void finish() {
    if (page != null) {
      pdf.finishPage(page);
      page = null;
    }
  }

  void text(String s) throws IOException {
    StaticLayout layout =
        StaticLayout.Builder.obtain(s, 0, s.length(), paint, 511).setLineSpacing(0, 1.35f).build();
    int i = 0;
    while (i < layout.getLineCount()) {
      int top = layout.getLineTop(i), j = i + 1;
      Canvas c = space(layout.getLineTop(j) - top);
      while (j < layout.getLineCount() && layout.getLineTop(j + 1) - top <= 758 - y) j++;
      int end = layout.getLineTop(j);
      c.save();
      c.translate(42, 42 + y - top);
      c.clipRect(0, top, 511, end);
      layout.draw(c);
      c.restore();
      y += end - top;
      i = j;
    }
  }

  void image(Bitmap b, Matcher m) throws IOException {
    int[] p = new int[4];
    for (int i = 0; i < 4; i++) {
      p[i] = Integer.parseInt(m.group(i + 1));
      if (p[i] > 1000) throw new IllegalArgumentException("坐标越界");
    }
    if (p[0] >= p[2] || p[1] >= p[3] || b == null || b.isRecycled())
      throw new IllegalArgumentException("图片区域无效");
    double w = b.getWidth() / 1000.0, h = b.getHeight() / 1000.0;
    Rect src =
        new Rect(
            (int) (p[0] * w),
            (int) (p[1] * h),
            Math.min(b.getWidth(), (int) Math.ceil(p[2] * w)),
            Math.min(b.getHeight(), (int) Math.ceil(p[3] * h)));
    float k =
        Math.min(Math.max(220f, 511f * (p[2] - p[0]) / 1000f) / src.width(), 730f / src.height());
    float width = src.width() * k, height = src.height() * k;
    int block = (int) Math.ceil(height) + 20;
    Canvas c = space(block);
    float x = (595 - width) / 2;
    c.drawBitmap(
        b,
        src,
        new RectF(x, 52 + y, x + width, 52 + y + height),
        new Paint(Paint.FILTER_BITMAP_FLAG));
    y += block;
  }

  static File write(Main a, String value, int pt, Bitmap photo) throws Exception {
    Illustrated d = new Illustrated();
    try {
      d.paint.setTextSize(pt);
      StringBuilder buf = new StringBuilder();
      int lines = 0;
      for (String line : value.split("\\r?\\n", -1)) {
        Matcher m = TAG.matcher(line.trim());
        if (m.matches()) {
          if (lines > 0) d.text(buf.toString());
          buf.setLength(0);
          lines = 0;
          d.image(photo, m);
        } else {
          if (line.contains("[[IMG")) throw new IllegalArgumentException("图片标记格式错误");
          if (lines++ > 0) buf.append('\n');
          buf.append(line);
        }
      }
      if (lines > 0) d.text(buf.toString());
      d.finish();
      File f = File.createTempFile("illustrated", ".pdf", a.getCacheDir());
      try (OutputStream out = new FileOutputStream(f)) {
        d.pdf.writeTo(out);
      } catch (Exception e) {
        f.delete();
        throw e;
      }
      return f;
    } finally {
      d.finish();
      d.pdf.close();
    }
  }
}
