package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.util.List;
import java.util.Locale;

/** Embed scanner JPEGs unchanged, keeping only one small copy buffer in memory. */
final class ScanPdf {
  private final OutputStream out;
  private final long[] offsets;
  private long pos;
  private final byte[] buffer = new byte[32768];

  private ScanPdf(OutputStream out, int pages) {
    this.out = out;
    offsets = new long[3 + pages * 3];
  }

  private void text(String s) throws IOException {
    byte[] b = s.getBytes("ISO-8859-1");
    out.write(b);
    pos += b.length;
  }

  private void object(int id, String data) throws IOException {
    offsets[id] = pos;
    text(id + " 0 obj\n" + data);
  }

  private static IOException invalid() {
    return new IOException("扫描图像损坏或格式不支持，请重新扫描");
  }

  private static final class Photo {
    int width, height, channels;
    long length;

    Photo(File file) throws IOException {
      length = file.length();
      if (length < 12 || length > 100L * 1024 * 1024) throw invalid();
      try (DataInputStream in =
          new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
        if (in.readUnsignedShort() != 0xffd8) throw invalid();
        boolean scan = false, hasData = false, quant = false, huffman = false;
        for (; ; ) {
          int code = in.readUnsignedByte();
          if (code != 255) {
            if (!scan) throw invalid();
            hasData = true;
            continue;
          }
          do {
            code = in.readUnsignedByte();
          } while (code == 255);
          if (scan && (code == 0 || (code >= 0xd0 && code <= 0xd7))) continue;
          if (code == 0xd9) {
            if (!hasData || !quant || !huffman) throw invalid();
            break;
          }
          scan = false;
          int n = in.readUnsignedShort() - 2;
          if (n < 0) throw invalid();
          if (code == 0xc0 || code == 0xc1 || code == 0xc2) {
            if (width != 0 || n < 6 || in.readUnsignedByte() != 8) throw invalid();
            height = in.readUnsignedShort();
            width = in.readUnsignedShort();
            channels = in.readUnsignedByte();
            if ((channels != 1 && channels != 3)
                || n != 6 + 3 * channels
                || height == 0
                || width == 0
                || (long) width * height > 100000000L) throw invalid();
            n -= 6;
          } else if (code == 0xda) {
            if (width == 0 || n < 6) throw invalid();
            scan = true;
          } else if (code == 0xdb) quant = n >= 65;
          else if (code == 0xc4) huffman = n >= 17;
          else if (code != 0xdd && code != 0xfe && (code < 0xe0 || code > 0xef)) throw invalid();
          if (in.skipBytes(n) != n) throw invalid();
        }
      } catch (EOFException e) {
        throw invalid();
      }
    }
  }

  private void page(int id, File file) throws IOException {
    Photo p = new Photo(file);
    double w = 595.276, h = 841.890;
    if (p.width > p.height) {
      double t = w;
      w = h;
      h = t;
    }
    double scale = Math.min(w / p.width, h / p.height);
    double x = p.width * scale, y = p.height * scale;
    String cmd =
        String.format(
            Locale.US,
            "q\n%.3f 0 0 %.3f %.3f %.3f cm\n/Im Do\nQ\n",
            x,
            y,
            (w - x) / 2,
            (h - y) / 2);
    object(
        id,
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "
            + w
            + " "
            + h
            + "] /Resources << /XObject << /Im "
            + (id + 2)
            + " 0 R >> >> /Contents "
            + (id + 1)
            + " 0 R >>\nendobj\n");
    object(id + 1, "<< /Length " + cmd.length() + " >>\nstream\n" + cmd + "endstream\nendobj\n");
    object(
        id + 2,
        "<< /Type /XObject /Subtype /Image /Width "
            + p.width
            + " /Height "
            + p.height
            + " /ColorSpace /"
            + (p.channels == 1 ? "DeviceGray" : "DeviceRGB")
            + " /BitsPerComponent 8 /Filter /DCTDecode /Length "
            + p.length
            + " >>\nstream\n");
    long start = pos;
    try (InputStream in = new FileInputStream(file)) {
      int n;
      while ((n = in.read(buffer)) != -1) {
        out.write(buffer, 0, n);
        pos += n;
      }
    }
    if (pos - start != p.length) throw invalid();
    text("\nendstream\nendobj\n");
  }

  static void write(List<File> pages, OutputStream out) throws IOException {
    int count = pages.size();
    if (count == 0 || count > 1000) throw new IOException("扫描页数应为 1 至 1000 页");
    ScanPdf pdf = new ScanPdf(out, count);
    pdf.text("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
    pdf.object(1, "<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
    pdf.object(2, "<< /Type /Pages /Count " + count + " /Kids [");
    for (int i = 0; i < count; i++) pdf.text((3 + i * 3) + " 0 R ");
    pdf.text("] >>\nendobj\n");
    for (int i = 0; i < count; i++) pdf.page(3 + i * 3, pages.get(i));
    long xref = pdf.pos;
    if (xref > 9999999999L) throw new IOException("PDF 文件过大，请分批保存");
    pdf.text("xref\n0 " + pdf.offsets.length + "\n0000000000 65535 f \n");
    for (int i = 1; i < pdf.offsets.length; i++)
      pdf.text(String.format(Locale.US, "%010d 00000 n \n", pdf.offsets[i]));
    pdf.text(
        "trailer\n<< /Size "
            + pdf.offsets.length
            + " /Root 1 0 R >>\nstartxref\n"
            + xref
            + "\n%%EOF\n");
    out.flush();
  }
}
