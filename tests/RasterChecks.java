package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.nio.*;
import java.util.*;

final class RasterChecks {
  static void check(boolean b) {
    if (!b) throw new AssertionError();
  }

  interface Action {
    void run() throws IOException;
  }

  static void reject(Action f) throws IOException {
    try {
      f.run();
      throw new AssertionError();
    } catch (IOException expected) {
    }
  }

  static int pixel(int page, int y, int x, int width) {
    if (y == 0) return 0;
    if (y < 257) return 0xff000000;
    if (y < 514) return 0xffff0000;
    if (y == 514) return 0x80000000;
    if (y < 520) {
      int n = 126 + y - 515;
      if (x < n || x == width - 1) return 0xff0000ff;
      return (x % 2 == 0) ? 0xff00ff00 : 0xffffffff;
    }
    return page == 0 ? 0xffffffff : 0xff00ff00;
  }

  static void run(int dpi, boolean mono) throws Exception {
    int w = dpi == 300 ? 2480 : 4960, h = dpi == 300 ? 3507 : 7015, c = mono ? 1 : 3;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Raster r = new Raster(out, dpi, mono, 3, 2);
    int[] p = new int[w];
    reject(() -> r.row(p));
    for (int pg = 0; pg < 2; pg++) {
      r.beginPage();
      reject(r::beginPage);
      reject(r::endPage);
      reject(() -> r.row(new int[w - 1]));
      for (int y = 0; y < h; y++) {
        if (y <= 520) for (int x = 0; x < w; x++) p[x] = pixel(pg, y, x, w);
        r.row(p);
      }
      reject(() -> r.row(p));
      r.endPage();
      reject(r::endPage);
    }
    reject(r::beginPage);
    ByteBuffer b = ByteBuffer.wrap(out.toByteArray());
    check(b.getInt() == 0x52615332);
    boolean longRepeat = false, longLiteral = false, fullRows = false;
    for (int pg = 0; pg < 2; pg++) {
      ByteBuffer a = b.slice();
      b.position(b.position() + 1796);
      check(a.getLong() == 0x5077675261737465L && a.get(8) == 'r');
      check(
          a.getInt(276) == dpi && a.getInt(280) == dpi && a.getInt(372) == w && a.getInt(376) == h);
      check(
          a.getInt(388) == 8 * c
              && a.getInt(392) == w * c
              && a.getInt(400) == (mono ? 18 : 19)
              && a.getInt(420) == c
              && a.getInt(452) == 2
              && a.getInt(484) == 3);
      int y = 0;
      while (y < h) {
        int copies = (b.get() & 255) + 1;
        fullRows |= copies == 256;
        check(y + copies <= h);
        int x = 0;
        while (x < w) {
          int code = b.get() & 255;
          check(code != 128);
          longRepeat |= code == 127;
          longLiteral |= code == 129;
          int count = code < 128 ? code + 1 : 257 - code;
          check(x + count <= w);
          int v = 0;
          for (int k = 0; k < count; k++, x++) {
            if (code >= 128 || k == 0) {
              v = 0;
              for (int j = 0; j < c; j++) v = (v << 8) | (b.get() & 255);
            }
            for (int l = 0; l < copies; l++) {
              int z = pixel(pg, y + l, x, w);
              int e = z == 0 ? 0xffffff : z == 0x80000000 ? 0x7f7f7f : z & 0xffffff;
              if (mono)
                e =
                    e == 0xffffff
                        ? 255
                        : e == 0x7f7f7f
                            ? 127
                            : e == 0xff0000 ? 77 : e == 0xff00 ? 149 : e == 255 ? 29 : 0;
              check(e == v);
            }
          }
        }
        y += copies;
      }
    }
    check(!b.hasRemaining() && longRepeat && longLiteral && fullRows);
    System.out.println(
        "PASS dpi="
            + dpi
            + " mono="
            + mono
            + " pages=2 pixels="
            + (2 * w * h)
            + " bytes="
            + out.size());
  }

  static void verify() throws Exception {
    for (int dpi : new int[] {300, 600}) for (boolean m : new boolean[] {true, false}) run(dpi, m);
  }
}
