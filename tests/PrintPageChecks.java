package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;

final class PrintPageChecks {
  static void check(boolean ok) {
    if (!ok) throw new AssertionError("sheet selection or PWG replay");
  }

  static void invalid(int total, int page, int n) {
    try {
      new PrintPages(total, page, true, n);
      throw new AssertionError("invalid page selection accepted");
    } catch (IllegalArgumentException expected) {
    }
  }

  static void encode(OutputStream out, PrintPages pages, boolean repeatInRaster)
      throws IOException {
    Raster r = new Raster(out, 300, false, 4, pages.count);
    int[] line = new int[r.width];
    for (int i = 0; i < (repeatInRaster ? pages.count : pages.distinct); i++) {
      r.beginPage();
      for (int x = 0; x < line.length; x++)
        line[x] = 0xff000000 | ((x * 3211 + 17 * pages.sourcePage(i)) & 0xffffff);
      for (int y = 0; y < r.height; y++) {
        if (y < 30) line[0] = 0xff00aa00 | y;
        r.row(line);
      }
      r.endPage();
    }
  }

  static void compare(PrintPages pages) throws Exception {
    File f = File.createTempFile("leaf-check", ".pwg");
    try {
      try (OutputStream out = new FileOutputStream(f)) {
        encode(out, pages, false);
      }
      PrintPages.Payload payload = new PrintPages.Payload(f, pages);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      payload.writeTo(bytes);
      check(bytes.size() == payload.length);
      byte[] wire = bytes.toByteArray();
      ByteBuffer b = ByteBuffer.wrap(wire);
      check(b.getInt(0) == 0x52615332);
      check(b.getInt(4 + 340) == 1 && b.getInt(4 + 452) == pages.count);
      check(f.length() > 131072);
      if (pages.distinct == 1) {
        int block = (int) f.length() - 4;
        check(wire.length == 4 + block * pages.count);
        for (int page = 1; page < pages.count; page++) {
          int start = 4 + block * page;
          check(b.getInt(start + 452) == pages.count && b.getInt(start + 340) == 1);
          for (int k = 0; k < block; k++) check(wire[start + k] == wire[4 + k]);
        }
      }
      if (pages.count <= 3) {
        ByteArrayOutputStream reference = new ByteArrayOutputStream();
        encode(reference, pages, true);
        check(Arrays.equals(wire, reference.toByteArray()));
      }
      ProtocolChecks.rejects(() -> new PrintPages.Payload(f, new PrintPages(1, 0, false, 2)));
      try (RandomAccessFile file = new RandomAccessFile(f, "rw")) {
        file.setLength(3);
      }
      ProtocolChecks.rejects(() -> new PrintPages.Payload(f, pages));
      ProtocolChecks.rejects(() -> payload.writeTo(new ByteArrayOutputStream()));
    } finally {
      Files.deleteIfExists(f.toPath());
    }
  }

  static void verify() throws Exception {
    invalid(1, 0, 0);
    invalid(1, 0, 100);
    invalid(1, 1, 1);
    invalid(0, 0, 1);
    for (int n : new int[] {1, 3, 99}) {
      PrintPages pages = new PrintPages(1, 0, false, n);
      check(pages.count == n && pages.distinct == 1);
      for (int i = 0; i < n; i++) check(pages.sourcePage(i) == 0);
      compare(pages);
    }
    PrintPages whole = new PrintPages(3, 1, true, 99);
    check(whole.count == 3 && whole.distinct == 3 && whole.sourcePage(2) == 2);
    compare(whole);
    PrintPages only = new PrintPages(3, 1, false, 99);
    check(only.count == 1 && only.sourcePage(0) == 1);
    compare(only);
    check(new PrintPages(150, 83, true, 1).count == 150);
    System.out.println(
        "PASS single sheet x 1, 3, 99, whole/current PDF, PWG headers, bytes and length");
  }
}
