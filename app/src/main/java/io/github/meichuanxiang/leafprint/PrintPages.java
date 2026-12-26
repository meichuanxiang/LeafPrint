package io.github.meichuanxiang.leafprint;

import java.io.*;

/** A single-page source may be repeated. Multi-page PDFs keep their normal page selection. */
final class PrintPages {
  static final int MAX_SHEETS = 99;
  final int first, distinct, count;

  PrintPages(int total, int current, boolean whole, int sheets) {
    if (total < 1 || current < 0 || current >= total || sheets < 1 || sheets > MAX_SHEETS)
      throw new IllegalArgumentException("打印页数无效");
    first = whole ? 0 : current;
    distinct = whole ? total : 1;
    count = total == 1 ? sheets : distinct;
  }

  int sourcePage(int outputIndex) {
    if (outputIndex < 0 || outputIndex >= count) throw new IndexOutOfBoundsException();
    return first + (distinct == 1 ? 0 : outputIndex);
  }

  // PWG has one four-byte sync word per job. Cache a repeated page once and replay
  // its entire page header and image, never an extra sync word or IPP copies attribute.
  static final class Payload {
    private final File file;
    private final long storedLength;
    private final int repeats;
    final long length;

    Payload(File file, PrintPages pages) throws IOException {
      this.file = file;
      storedLength = file.length();
      repeats = pages.distinct == 1 ? pages.count : 1;
      try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
        if (storedLength <= 4L + 1796 || in.readInt() != 0x52615332)
          throw new IOException("打印文件不完整");
        in.seek(4 + 452);
        if (in.readInt() != pages.count) throw new IOException("打印页数不符");
      }
      length = 4L + (storedLength - 4L) * repeats;
    }

    void writeTo(OutputStream out) throws IOException {
      byte[] block = new byte[131072];
      try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
        if (in.length() != storedLength) throw new IOException("打印文件已变更");
        for (int i = 0; i < repeats; i++) {
          in.seek(i == 0 ? 0 : 4);
          long remaining = storedLength - in.getFilePointer();
          while (remaining > 0) {
            int n = (int) Math.min(remaining, block.length);
            in.readFully(block, 0, n);
            out.write(block, 0, n);
            remaining -= n;
          }
        }
      }
    }
  }
}
