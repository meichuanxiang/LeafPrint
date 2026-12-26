package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable print plan. Indices into the source and expanded job are zero-based. */
final class PrintPages {
  static final int MAX_SHEETS = 99;

  enum Mode {
    ALL,
    CURRENT,
    ODD,
    EVEN,
    CUSTOM
  }

  final int total, current, distinct, count, copies;
  final Mode mode;
  final String expression;
  private final ArrayList<int[]> intervals;

  PrintPages(int total, int current, Mode mode, String expression, int copies) {
    if (total < 1 || current < 0 || current >= total || mode == null)
      throw new IllegalArgumentException("没有可打印的页面");
    if (copies < 1 || copies > MAX_SHEETS) throw new IllegalArgumentException("份数应为 1～99");
    this.total = total;
    this.current = current;
    this.copies = copies;
    this.mode = mode;
    this.expression = mode == Mode.CUSTOM ? expression : "";
    intervals = mode == Mode.CUSTOM ? parse(expression, total) : null;
    int n;
    switch (mode) {
      case ALL:
        n = total;
        break;
      case CURRENT:
        n = 1;
        break;
      case ODD:
        n = total / 2 + total % 2;
        break;
      case EVEN:
        n = total / 2;
        break;
      default:
        n = 0;
        for (int[] pair : intervals) n += pair[1] - pair[0] + 1;
    }
    if (n < 1) throw new IllegalArgumentException("没有符合条件的页面");
    if ((long) n * copies > Integer.MAX_VALUE) throw new IllegalArgumentException("请减少页数或份数");
    distinct = n;
    count = n * copies;
  }

  private static final Pattern RANGE = Pattern.compile("([0-9]+)(?:\\s*[-–—~至]\\s*([0-9]+))?");

  // Keep page intervals, not an array the size of the document. Overlaps print only once.
  private static ArrayList<int[]> parse(String input, int total) {
    if (input == null || input.trim().isEmpty())
      throw new IllegalArgumentException("请输入页码，例如 1,3-5");
    if (input.length() > 2048) throw new IllegalArgumentException("页码过长，请合并连续页码");
    String normalized = Normalizer.normalize(input, Normalizer.Form.NFKC).replace('、', ',');
    ArrayList<int[]> ranges = new ArrayList<>();
    for (String item : normalized.split(",", -1)) {
      Matcher m = RANGE.matcher(item.trim());
      if (!m.matches()) throw new IllegalArgumentException("请用逗号分隔页码，例如 1,3-5");
      int first, last;
      try {
        first = Integer.parseInt(m.group(1));
        last = m.group(2) == null ? first : Integer.parseInt(m.group(2));
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("页码数字太大");
      }
      if (first < 1 || last < 1 || last > total || first > total)
        throw new IllegalArgumentException("页码应在 1～" + total + " 之间");
      if (first > last) throw new IllegalArgumentException("范围请从小到大填写，例如 3-5");
      ranges.add(new int[] {first - 1, last - 1});
    }
    ranges.sort(Comparator.comparingInt(r -> r[0]));
    ArrayList<int[]> merged = new ArrayList<>();
    for (int[] r : ranges) {
      int[] prev = merged.isEmpty() ? null : merged.get(merged.size() - 1);
      if (prev != null && r[0] <= prev[1] + 1) prev[1] = Math.max(prev[1], r[1]);
      else merged.add(r);
    }
    return merged;
  }

  int sourcePage(int outputIndex) {
    if (outputIndex < 0 || outputIndex >= count) throw new IndexOutOfBoundsException();
    int i = outputIndex % distinct;
    switch (mode) {
      case ALL:
        return i;
      case CURRENT:
        return current;
      case ODD:
        return i * 2;
      case EVEN:
        return i * 2 + 1;
      default:
        for (int[] pair : intervals) {
          int n = pair[1] - pair[0] + 1;
          if (i < n) return pair[0] + i;
          i -= n;
        }
        throw new AssertionError("Invalid selection");
    }
  }

  String label() {
    switch (mode) {
      case ALL:
        return "全部页";
      case CURRENT:
        return "当前页（第 " + (current + 1) + " 页）";
      case ODD:
        return "奇数页";
      case EVEN:
        return "偶数页";
      default:
        StringBuilder b = new StringBuilder();
        for (int[] r : intervals) {
          if (b.length() != 0) b.append(", ");
          b.append(r[0] + 1);
          if (r[1] != r[0]) b.append('–').append(r[1] + 1);
        }
        return "第 " + b + " 页";
    }
  }

  String summary() {
    return distinct + " 页 × " + copies + " 份，共 " + count + " 页";
  }

  interface Progress {
    void sent(long bytes, long total) throws IOException;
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
      repeats = pages.copies;
      try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
        if (storedLength <= 4L + 1796 || in.readInt() != 0x52615332)
          throw new IOException("打印文件不完整");
        in.seek(4 + 452);
        if (in.readInt() != pages.count) throw new IOException("打印页数不符");
      }
      length = 4L + (storedLength - 4L) * repeats;
    }

    void writeTo(OutputStream out) throws IOException {
      writeTo(out, null);
    }

    void writeTo(OutputStream out, Progress onProgress) throws IOException {
      long sent = 0;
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
            sent += n;
            if (onProgress != null) onProgress.sent(sent, length);
          }
        }
      }
    }
  }
}
