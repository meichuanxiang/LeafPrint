package io.github.meichuanxiang.leafprint;

import io.github.meichuanxiang.leafprint.PrintPages.Mode;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;

final class PrintPageChecks {
  static void check(boolean ok) {
    if (!ok) throw new AssertionError("sheet selection or PWG replay");
  }

  static void invalid(int total, int current, Mode mode, String expression, int copies) {
    try {
      new PrintPages(total, current, mode, expression, copies);
      throw new AssertionError("invalid page selection accepted: " + mode + " " + expression);
    } catch (IllegalArgumentException expected) {
    }
  }

  static PrintPages selection(
      int total, int current, Mode mode, String expression, int copies, int... order) {
    PrintPages pages = new PrintPages(total, current, mode, expression, copies);
    check(pages.distinct == order.length && pages.copies == copies);
    check(pages.count == order.length * copies);
    for (int i = 0; i < pages.count; i++) {
      ProtocolChecks.verify(
          pages.sourcePage(i) == order[i % order.length], mode + " output page " + i);
    }
    for (int index : new int[] {-1, pages.count}) {
      try {
        pages.sourcePage(index);
        throw new AssertionError("invalid output index accepted: " + index);
      } catch (IndexOutOfBoundsException expected) {
      }
    }
    return pages;
  }

  static void encodePage(Raster r, int source) throws IOException {
    int[] line = new int[r.width];
    r.beginPage();
    for (int x = 0; x < line.length; x++)
      line[x] = 0xff000000 | ((x * 3211 + 17 * source) & 0xffffff);
    // Distinct page markers and variable compressed sizes across the 128 KiB read boundary.
    for (int y = 0; y < r.height; y++) {
      if (y < 10 + source) line[0] = 0xff000000 | (source << 8) | y;
      r.row(line);
    }
    r.endPage();
  }

  static void compare(
      int total, int current, Mode mode, String expression, int copies, int... order)
      throws Exception {
    PrintPages pages = selection(total, current, mode, expression, copies, order);
    File f = File.createTempFile("leaf-check", ".pwg");
    try {
      try (OutputStream out = new FileOutputStream(f)) {
        Raster cached = new Raster(out, 300, false, 4, pages.count);
        for (int i = 0; i < pages.distinct; i++) encodePage(cached, pages.sourcePage(i));
      }
      PrintPages.Payload payload = new PrintPages.Payload(f, pages);
      check(payload.length == 4L + (f.length() - 4L) * copies);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) payload.length);
      if (copies == 1) {
        payload.writeTo(bytes);
      } else {
        long[] last = {0};
        payload.writeTo(
            bytes,
            (sent, length) -> {
              check(length == payload.length && sent > last[0] && sent <= length);
              check(sent == bytes.size());
              last[0] = sent;
            });
        check(last[0] == payload.length);
      }
      check(bytes.size() == payload.length);
      byte[] wire = bytes.toByteArray();
      ByteBuffer b = ByteBuffer.wrap(wire);
      check(b.getInt(0) == 0x52615332);

      ByteArrayOutputStream reference = new ByteArrayOutputStream();
      Raster direct = new Raster(reference, 300, false, 4, pages.count);
      byte[] expected = null;
      int start = 4;
      for (int i = 0; i < pages.count; i++) {
        // Reuse only the identical single-sheet reference in the 99-copy stress case.
        if (i == 0 || copies != 99 || order.length != 1) {
          reference.reset();
          encodePage(direct, order[i % order.length]);
          expected = reference.toByteArray();
        }
        check(expected.length > 131072);
        check(b.getInt(start + 340) == 1 && b.getInt(start + 452) == pages.count);
        ProtocolChecks.verify(
            ByteBuffer.wrap(wire, start, expected.length).equals(ByteBuffer.wrap(expected)),
            mode + " PWG page " + i);
        start += expected.length;
      }
      check(start == wire.length);

      if (mode == Mode.CUSTOM) {
        ByteArrayOutputStream cancelled = new ByteArrayOutputStream();
        ProtocolChecks.rejects(
            () ->
                payload.writeTo(
                    cancelled,
                    (sent, length) -> {
                      throw new IOException("cancelled");
                    }));
        check(cancelled.size() > 0 && cancelled.size() < payload.length);
      }
      PrintPages mismatch = new PrintPages(1, 0, Mode.ALL, "", pages.count == 1 ? 2 : 1);
      ProtocolChecks.rejects(() -> new PrintPages.Payload(f, mismatch));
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
    invalid(1, 0, Mode.ALL, "", 0);
    invalid(3, 1, Mode.CURRENT, "", 100);
    invalid(1, 1, Mode.CURRENT, "", 1);
    invalid(2, -1, Mode.CURRENT, "", 1);
    invalid(0, 0, Mode.ALL, "", 1);
    invalid(1, 0, Mode.EVEN, "", 1);
    invalid(Integer.MAX_VALUE, 0, Mode.ALL, "", 2);
    invalid(Integer.MAX_VALUE, 0, Mode.ODD, "", 2);
    invalid(Integer.MAX_VALUE, 0, Mode.CUSTOM, "1-2147483647", 2);
    invalid(3, 0, Mode.CUSTOM, null, 1);
    for (String bad :
        new String[] {
          "",
          " ",
          "0",
          "6",
          "0-2",
          "2-6",
          "5-3",
          "-1",
          "1-",
          "1-2-3",
          "1,,3",
          ",2",
          "1,",
          "1、，3",
          "1.5",
          "2a",
          "2147483648",
          "1-4294967297"
        }) invalid(5, 0, Mode.CUSTOM, bad, 1);

    selection(5, 3, Mode.ODD, "", 2, 0, 2, 4);
    selection(5, 3, Mode.EVEN, "", 3, 1, 3);
    selection(6, 0, Mode.EVEN, "", 1, 1, 3, 5);
    selection(12, 4, Mode.CUSTOM, "１２，３-５、1,４-６, ３", 2, 0, 2, 3, 4, 5, 11);
    selection(8, 3, Mode.CUSTOM, "７－８、 1 - 2， 4–5", 1, 0, 1, 3, 4, 6, 7);
    selection(Integer.MAX_VALUE, 0, Mode.CUSTOM, "2147483647,1", 2, 0, Integer.MAX_VALUE - 1);
    selection(3, 1, Mode.ALL, "", 99, 0, 1, 2);
    selection(3, 1, Mode.CURRENT, "", 99, 1);
    check(new PrintPages(150, 83, Mode.ALL, "", 1).count == 150);
    for (int n : new int[] {1, 3, 99}) compare(1, 0, Mode.ALL, "", n, 0);
    compare(3, 1, Mode.ALL, "", 2, 0, 1, 2);
    compare(3, 1, Mode.CURRENT, "", 3, 1);
    compare(6, 2, Mode.CUSTOM, "6,2-3,2", 2, 1, 2, 5);
    System.out.println(
        "PASS page ranges, odd/even, collated copies, PWG page order, headers, bytes and length");
  }
}
