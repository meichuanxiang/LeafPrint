package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.function.Consumer;

final class ExamCrop extends View {
  Bitmap src;
  float[] points, full;
  float scale, x, y;
  int drag;
  final RectF bounds = new RectF();
  Paint p = new Paint(3);

  public ExamCrop(android.content.Context context) {
    super(context);
    setBackgroundColor(0xff182e30);
  }

  void init() {
    float w = src.getWidth(), h = src.getHeight();
    full = new float[] {0, 0, w, 0, w, h, 0, h};
    points = full.clone();
    invalidate();
  }

  static float area(float[] q) {
    float area = 0;
    for (int i = 0; i < 8; i += 2) {
      int j = (i + 2) % 8, k = (i + 4) % 8;
      if ((q[j] - q[i]) * (q[k + 1] - q[j + 1]) - (q[k] - q[j]) * (q[j + 1] - q[i + 1]) <= 0)
        return 0;
      area += q[i] * q[j + 1] - q[i + 1] * q[j];
    }
    return area / 2;
  }

  static int lum(int c) {
    return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10;
  }

  void detect() {
    points = full.clone();
    int w = src.getWidth(), h = src.getHeight(), s = Math.max(1, Math.max(w, h) / 360);
    if (Math.min(w, h) < 20) return;
    int[] hist = new int[256];
    int n = 0;
    for (int j = 0; j < h; j += s)
      for (int i = 0; i < w; i += s) {
        hist[lum(src.getPixel(i, j))]++;
        n++;
      }
    int hi = 255, lo = 0, t = 0;
    while (t < n / 8) t += hist[hi--];
    t = 0;
    while (t < n / 10) t += hist[lo++];
    if (hi - lo < 35) return;
    int threshold = (hi * 2 + lo) / 3;
    float[] q = new float[8];
    float[] best = {-3, -3, -3, -3};
    for (int j = s; j < h - s; j += s)
      for (int i = s; i < w - s; i += s) {
        if (lum(src.getPixel(i, j)) < threshold) continue;
        int ok = 0;
        for (int u = -s; u <= s; u += s)
          for (int v = -s; v <= s; v += s) if (lum(src.getPixel(i + u, j + v)) >= threshold) ok++;
        if (ok < 7) continue;
        for (int k = 0; k < 4; k++) {
          int dx = k == 0 || k == 3 ? -1 : 1, dy = k < 2 ? -1 : 1;
          float val = dx * i / (float) w + dy * j / (float) h;
          if (val > best[k]) {
            best[k] = val;
            q[k * 2] = Math.max(0, Math.min(w, i + dx * s * 2));
            q[k * 2 + 1] = Math.max(0, Math.min(h, j + dy * s * 2));
          }
        }
      }
    if (area(q) > w * h * .32f) points = q;
  }

  protected void onDraw(Canvas c) {
    if (src == null) return;
    scale = Math.min((getWidth() - 60f) / src.getWidth(), (getHeight() - 60f) / src.getHeight());
    if (scale <= 0) return;
    x = (getWidth() - src.getWidth() * scale) / 2;
    y = (getHeight() - src.getHeight() * scale) / 2;
    p.setColor(Color.WHITE);
    bounds.set(x, y, getWidth() - x, getHeight() - y);
    c.drawBitmap(src, null, bounds, p);
    p.setColor(0xff28eab9);
    p.setStrokeWidth(5);
    for (int i = 0; i < 8; i += 2) {
      int j = (i + 2) % 8;
      float a = x + points[i] * scale, b = y + points[i + 1] * scale;
      c.drawLine(a, b, x + points[j] * scale, y + points[j + 1] * scale, p);
      c.drawCircle(a, b, 19, p);
    }
  }

  public boolean onTouchEvent(MotionEvent e) {
    if (scale <= 0) return true;
    float a = (e.getX() - x) / scale, b = (e.getY() - y) / scale;
    if (e.getAction() == MotionEvent.ACTION_UP) return performClick();
    if (e.getAction() == MotionEvent.ACTION_DOWN) {
      double best = Double.MAX_VALUE;
      for (int i = 0; i < 8; i += 2) {
        double d = Math.hypot(points[i] - a, points[i + 1] - b);
        if (d < best) {
          drag = i;
          best = d;
        }
      }
    } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
      points[drag] = Math.max(0, Math.min(src.getWidth(), a));
      points[drag + 1] = Math.max(0, Math.min(src.getHeight(), b));
      invalidate();
    }
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }

  double edge(int i, int j) {
    return Math.hypot(points[i] - points[j], points[i + 1] - points[j + 1]);
  }

  Bitmap rectify(boolean clean) {
    int w = (int) Math.min(2200, Math.max(edge(0, 2), edge(4, 6))),
        h = (int) Math.min(2200, Math.max(edge(2, 4), edge(6, 0)));
    Matrix m = new Matrix();
    if (w < 4 || h < 4 || !m.setPolyToPoly(points, 0, new float[] {0, 0, w, 0, w, h, 0, h}, 0, 4))
      throw new IllegalArgumentException();
    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    out.eraseColor(Color.WHITE);
    new Canvas(out).drawBitmap(src, m, new Paint(3));
    if (clean) {
      int[] row = new int[w];
      int step = 64, n = w / step + 2;
      int[] bg = new int[n * (h / step + 2)];
      for (int j = 0; j < h; j += 3) {
        out.getPixels(row, 0, w, 0, j, w, 1);
        for (int i = 0; i < w; i += 3) {
          int z = ((j + 32) / step) * n + (i + 32) / step;
          bg[z] = Math.max(bg[z], lum(row[i]));
        }
      }
      for (int k = 1; k < bg.length; k++)
        if (bg[k] == 0) bg[k] = k % n == n - 1 ? bg[k - 1] : k >= n ? bg[k - n] : bg[k - 1];
      for (int j = 0; j < h; j++) {
        out.getPixels(row, 0, w, 0, j, w, 1);
        float dy = j % step / 64f;
        for (int i = 0; i < w; i++) {
          float dx = i % step / 64f;
          int z = (j / step) * n + i / step;
          float light =
              (1 - dy) * ((1 - dx) * bg[z] + dx * bg[z + 1])
                  + dy * ((1 - dx) * bg[z + n] + dx * bg[z + n + 1]);
          int v = Math.min(255, Math.max(0, (int) (lum(row[i]) * 295 / Math.max(110, light)) - 33));
          row[i] = 0xff000000 | v * 65793;
        }
        out.setPixels(row, 0, w, 0, j, w, 1);
      }
    }
    return out;
  }

  static void show(Main a, Bitmap b, Consumer<Bitmap> done) {
    ExamCrop v = new ExamCrop(a);
    v.src = b;
    v.init();
    v.detect();
    LinearLayout l = new LinearLayout(a);
    l.setOrientation(LinearLayout.VERTICAL);
    l.addView(v, -1, (int) (a.getResources().getDisplayMetrics().heightPixels * .42));
    LinearLayout bar = new LinearLayout(a);
    l.addView(bar);
    CheckBox clean = new CheckBox(a);
    clean.setText("黑白增强 · 减淡阴影");
    l.addView(clean);
    for (String t : new String[] {"旋转", "全图", "自动"}) {
      Button btn = new Button(a);
      btn.setText(t);
      bar.addView(btn, new LinearLayout.LayoutParams(0, -2, 1));
      btn.setOnClickListener(
          z -> {
            if (t.equals("旋转")) {
              Matrix m = new Matrix();
              m.setRotate(90);
              try {
                v.src =
                    Bitmap.createBitmap(v.src, 0, 0, v.src.getWidth(), v.src.getHeight(), m, true);
              } catch (OutOfMemoryError e) {
                return;
              }
            }
            v.init();
            if (!t.equals("全图")) v.detect();
          });
    }
    AlertDialog d =
        new AlertDialog.Builder(a)
            .setTitle("拖动四角对齐试卷")
            .setView(l)
            .setNegativeButton("取消", null)
            .setPositiveButton("校正", null)
            .show();
    d.getButton(-1)
        .setOnClickListener(
            z -> {
              if (area(v.points) < area(v.full) * .01f) {
                Toast.makeText(a, "请按顺序对齐四角", Toast.LENGTH_SHORT).show();
                return;
              }
              boolean bw = clean.isChecked();
              d.dismiss();
              new Thread(
                      () -> {
                        try {
                          Bitmap out = v.rectify(bw);
                          a.runOnUiThread(
                              () -> {
                                if (!a.isDestroyed() && !a.isFinishing()) done.accept(out);
                              });
                        } catch (Exception | OutOfMemoryError e) {
                          a.runOnUiThread(
                              () -> Toast.makeText(a, "校正失败，请换一张图片", Toast.LENGTH_LONG).show());
                        }
                      })
                  .start();
            });
  }
}
