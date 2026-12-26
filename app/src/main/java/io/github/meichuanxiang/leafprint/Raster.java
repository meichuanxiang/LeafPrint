package io.github.meichuanxiang.leafprint;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

// PWG 5102.4, sections 4.3 and 4.4. The caller owns the output stream.
final class Raster {
  final int width, height;
  private final OutputStream out;
  private final int channels;
  private final byte[] header, packed;
  private int[] current, previous;
  private int remaining, rows = -1, copies;

  Raster(OutputStream out, int dpi, boolean mono, int quality, int pages) throws IOException {
    if ((dpi != 300 && dpi != 600) || pages < 1 || (quality != 0 && (quality < 3 || quality > 5)))
      throw new IOException("Invalid PWG parameters");
    this.out = out;
    remaining = pages;
    width = 2100 * dpi / 254;
    height = 2970 * dpi / 254;
    channels = mono ? 1 : 3;
    current = new int[width];
    previous = new int[width];
    packed = new byte[1 + width * (channels + 1)];
    ByteBuffer h = ByteBuffer.allocate(1796); // Big endian; unknown image box = all zeros.
    h.put("PwgRaster".getBytes(StandardCharsets.US_ASCII));
    h.putInt(276, dpi).putInt(280, dpi).putInt(340, 1);
    h.putInt(352, 595).putInt(356, 841);
    h.putInt(372, width).putInt(376, height);
    h.putInt(384, 8).putInt(388, channels * 8).putInt(392, width * channels);
    h.putInt(400, mono ? 18 : 19).putInt(420, channels);
    h.putInt(452, pages).putInt(456, 1).putInt(460, 1);
    h.putInt(480, 0xffffff).putInt(484, quality);
    h.position(1732);
    h.put("iso_a4_210x297mm".getBytes(StandardCharsets.US_ASCII));
    header = h.array();
    out.write(new byte[] {'R', 'a', 'S', '2'});
  }

  void beginPage() throws IOException {
    if (rows != -1 || remaining < 1) throw new IOException("Unexpected PWG page");
    out.write(header);
    remaining--;
    rows = copies = 0;
  }

  void row(int[] argb) throws IOException {
    if (rows < 0 || rows >= height || argb.length < width) throw new IOException("Invalid PWG row");
    for (int x = 0; x < width; x++) {
      int p = argb[x], a = p >>> 24;
      int r = (p >>> 16) & 255, g = (p >>> 8) & 255, b = p & 255;
      if (a != 255) {
        r = 255 - ((255 - r) * a + 127) / 255;
        g = 255 - ((255 - g) * a + 127) / 255;
        b = 255 - ((255 - b) * a + 127) / 255;
      }
      current[x] =
          channels == 1 ? (77 * r + 150 * g + 29 * b + 128) >> 8 : (r << 16) | (g << 8) | b;
    }
    rows++;
    if (copies > 0 && copies < 256 && Arrays.equals(current, previous)) {
      copies++;
      return;
    }
    if (copies > 0) emit();
    int[] swap = previous;
    previous = current;
    current = swap;
    copies = 1;
  }

  private void emit() throws IOException {
    int n = 0;
    packed[n++] = (byte) (copies - 1);
    for (int x = 0; x < width; ) {
      int start = x++, limit = Math.min(width, start + 128);
      while (x < limit && previous[x] == previous[start]) x++;
      int end;
      if (x - start > 1) {
        packed[n++] = (byte) (x - start - 1);
        end = start + 1;
      } else {
        while (x < limit && (x + 1 == width || previous[x] != previous[x + 1])) x++;
        packed[n++] = (byte) (257 - (x - start)); // single pixel encodes as 0
        end = x;
      }
      for (int i = start; i < end; i++) {
        int p = previous[i];
        if (channels == 3) {
          packed[n++] = (byte) (p >> 16);
          packed[n++] = (byte) (p >> 8);
        }
        packed[n++] = (byte) p;
      }
    }
    out.write(packed, 0, n);
  }

  void endPage() throws IOException {
    if (rows != height) throw new IOException("Incomplete PWG page");
    emit();
    rows = -1;
  }
}
