package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Direct {

  // Prevent accidental delivery to a different device after a DHCP address change.
  // UUID checks do not authenticate an unencrypted IPP connection.
  static String identity(Map<String, String> attrs) throws IOException {
    String raw = attrs.getOrDefault("printer-uuid", "").toLowerCase(Locale.ROOT);
    if (!raw.matches("urn:uuid:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        || raw.substring(9).replace("-", "").matches("0+"))
      throw new IOException("打印机没有提供有效的 UUID，可改用系统打印");
    return raw;
  }

  static void requireIdentity(String expected, Map<String, String> attrs) throws IOException {
    if (expected == null || !identity(attrs).equalsIgnoreCase(expected))
      throw new IOException("设备与绑定记录不符，请检查地址或在首页更换打印机");
  }

  static Map<String, String> identify(String host) throws IOException {
    Map<String, String> attrs = call(host, 11, null, 0, false);
    identity(attrs);
    return attrs;
  }

  static String field(DataInputStream d) throws IOException {
    byte[] v = new byte[d.readUnsignedShort()];
    d.readFully(v);
    return new String(v, StandardCharsets.ISO_8859_1);
  }

  static void attr(DataOutputStream d, int tag, String name, String value) throws IOException {
    d.writeByte(tag);
    d.writeUTF(name);
    d.writeUTF(value);
  }

  static String line(InputStream in) throws IOException {
    StringBuilder b = new StringBuilder();
    for (int n = 0; n < 8192; n++) {
      int c = in.read();
      if (c < 0) throw new EOFException();
      if (c == 10) return b.toString().trim();
      b.append((char) c);
    }
    throw new IOException();
  }

  static final String[] labels = {"快速草稿", "标准", "高清", "打印机默认"};

  static String label(int q) {
    return q >= 3 && q <= 5 ? labels[q - 3] : labels[3];
  }

  static int supported(String values, int requested) {
    if (requested < 3 || requested > 5 || values == null) return 0;
    return Arrays.asList(values.split(",")).contains(Integer.toString(requested)) ? requested : 0;
  }

  static byte[] packet(String host, int op, int quality, boolean mono) throws IOException {
    if (op != 11 && op != 4 && op != 2) throw new IOException("不支持的打印操作");
    if (op != 11 && (quality < 3 || quality > 5)) throw new IOException("质量设置无效");
    if (!host.matches("(192[.]168[.]|10[.]|172[.](1[6-9]|2[0-9]|3[01])[.])[0-9.]+")
        || !androidFreeIPv4(host)) throw new IOException("请输入家庭网络中的打印机 IPv4 地址");
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    DataOutputStream d = new DataOutputStream(buf);
    d.writeShort(257);
    d.writeShort(op);
    d.writeInt(1);
    d.writeByte(1);
    attr(d, 71, "attributes-charset", "utf-8");
    attr(d, 72, "attributes-natural-language", "en");
    attr(d, 69, "printer-uri", "ipp://" + host + ":631/ipp/print");
    if (op == 11) {
      String key = "requested-attributes";
      for (String s :
          new String[] {
            "printer-uuid",
            "printer-make-and-model",
            "printer-is-accepting-jobs",
            "printer-state",
            "printer-state-reasons",
            "pwg-raster-document-type-supported",
            "pwg-raster-document-resolution-supported",
            "print-quality-supported",
            "print-quality-default",
            "document-format-supported",
            "print-color-mode-supported"
          }) {
        attr(d, 68, key, s);
        key = "";
      }
    } else {
      attr(d, 73, "document-format", "image/pwg-raster");
      d.writeByte(34);
      d.writeUTF("ipp-attribute-fidelity");
      d.writeShort(1);
      d.writeByte(1);
      d.writeByte(2);
      attr(d, 68, "print-color-mode", mono ? "monochrome" : "color");
      attr(d, 68, "print-content-optimize", "text-and-graphics");
      int dpi = quality == 5 ? 600 : 300;
      d.writeByte(50);
      d.writeUTF("printer-resolution");
      d.writeShort(9);
      d.writeInt(dpi);
      d.writeInt(dpi);
      d.writeByte(3);
      attr(d, 68, "media", "iso_a4_210x297mm");
      attr(d, 68, "sides", "one-sided");
      d.writeByte(35);
      d.writeUTF("print-quality");
      d.writeShort(4);
      d.writeInt(quality);
    }
    d.writeByte(3);
    return buf.toByteArray();
  }

  static Map<String, String> call(
      String host, int op, PrintPages.Payload document, int quality, boolean mono)
      throws IOException {
    return call(host, op, document, quality, mono, null);
  }

  static Map<String, String> call(
      String host,
      int op,
      PrintPages.Payload document,
      int quality,
      boolean mono,
      PrintPages.Progress monitor)
      throws IOException {
    if ((op == 2) != (document != null)) throw new IOException("打印文件参数不符");
    byte[] header = packet(host, op, quality, mono);
    try (Socket socket = new Socket(Proxy.NO_PROXY)) {
      socket.connect(new InetSocketAddress(host, 631), 3500);
      socket.setSoTimeout(op == 2 ? 90000 : 9000);
      // SO_TIMEOUT alone does not bound a blocked write.
      // Only time out a stalled transfer. A large collated job can legitimately take many minutes.
      java.util.concurrent.atomic.AtomicLong lastWrite =
          new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
      Timer deadline = new Timer("IPP deadline", true);
      deadline.schedule(
          new TimerTask() {
            public void run() {
              if (op == 2 && System.nanoTime() - lastWrite.get() < 120_000_000_000L) return;
              try {
                socket.close();
              } catch (IOException ignored) {
              }
            }
          },
          op == 2 ? 120000L : 20000L,
          5000L);
      try {
        OutputStream out = socket.getOutputStream();
        String h =
            "POST /ipp/print HTTP/1.1\r\nHost: "
                + host
                + ":631\r\nContent-Type: application/ipp\r\nConnection: close\r\nContent-Length: "
                + (header.length + (document == null ? 0 : document.length))
                + "\r\n\r\n";
        out.write(h.getBytes("US-ASCII"));
        out.write(header);
        if (document != null)
          document.writeTo(
              out,
              (bytes, total) -> {
                lastWrite.set(System.nanoTime());
                if (monitor != null) monitor.sent(bytes, total);
              });
        out.flush();
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        if (!line(in).contains(" 200 ")) throw new IOException("打印机未接受连接");
        boolean chunk = false;
        for (int j = 0; j < 80; j++) {
          String l = line(in).toLowerCase(Locale.ROOT);
          if (l.isEmpty()) break;
          if (l.contains("transfer-encoding:") && l.contains("chunked")) chunk = true;
        }
        if (chunk) {
          ByteArrayOutputStream body = new ByteArrayOutputStream();
          while (true) {
            int n = Integer.parseInt(line(in).split(";")[0], 16);
            if (n == 0) break;
            if (n < 0 || n > 524288 - body.size()) throw new IOException();
            byte[] part = new byte[n];
            in.readFully(part);
            body.write(part);
            line(in);
          }
          in = new DataInputStream(new ByteArrayInputStream(body.toByteArray()));
        }
        return parse(in);
      } finally {
        deadline.cancel();
      }
    }
  }

  static Map<String, String> parse(DataInputStream in) throws IOException {
    in.readShort();
    int rc = in.readUnsignedShort();
    if (rc >= 256 || in.readInt() != 1) throw new IOException("打印机拒绝请求 IPP " + rc);
    Map<String, String> result = new HashMap<>();
    result.put("_status", String.valueOf(rc));
    String key = "";
    int remaining = 524288;
    for (int n = 0; n < 1024; n++) {
      int tag = in.readUnsignedByte();
      if (tag == 3) return result;
      if (tag == 5) result.put("_unsupported", "true");
      if (tag < 16) continue;
      String name = field(in);
      if (!name.isEmpty()) key = name;
      String value = field(in);
      remaining -= name.length() + value.length() + 5;
      if (remaining < 0) throw new IOException("打印机应答过大");
      if (tag == 50 && value.length() == 9) {
        java.nio.ByteBuffer b =
            java.nio.ByteBuffer.wrap(value.getBytes(StandardCharsets.ISO_8859_1));
        int x = b.getInt(), y = b.getInt();
        value = x + "x" + y + (b.get() == 3 ? "dpi" : "dpcm");
      }
      if (tag == 65 || tag == 66)
        value = new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
      if ((tag == 33 || tag == 35) && value.length() == 4)
        value =
            Integer.toString(
                java.nio.ByteBuffer.wrap(value.getBytes(StandardCharsets.ISO_8859_1)).getInt());
      if (tag == 34) value = Boolean.toString(value.equals("\001"));
      result.put(key, (result.containsKey(key) ? result.get(key) + "," : "") + value);
    }
    throw new IOException();
  }

  static boolean androidFreeIPv4(String h) {
    String[] p = h.split("[.]", -1);
    if (p.length != 4) return false;
    for (String x : p)
      if (!x.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(x) > 255) return false;
    return true;
  }

  static final class Plan {
    final int quality;
    final String message;

    Plan(int q, String msg) {
      quality = q;
      message = msg;
    }
  }

  static Plan check(String host, String expected, int requested, boolean mono) throws IOException {
    Map<String, String> m = identify(host);
    requireIdentity(expected, m);
    int q = qualityFor(m, requested, mono);
    Map<String, String> validation = call(host, 4, null, q, mono);
    if (!"0".equals(validation.get("_status")) || validation.containsKey("_unsupported"))
      throw new IOException("打印机无法严格接受所选参数，请换档或使用系统打印");
    String values = m.get("print-quality-supported");
    StringBuilder modes = new StringBuilder();
    for (int n = 3; n <= 5; n++) if (supported(values, n) != 0) modes.append(label(n)).append("  ");
    String def = m.get("print-quality-default");
    String current = def != null && def.matches("[345]") ? label(Integer.parseInt(def)) : "未知";
    String detail =
        "已绑定设备可接收 A4 任务。\n设备支持："
            + (modes.length() == 0 ? "未报告" : modes.toString())
            + "\n设备默认："
            + current;
    return new Plan(
        q,
        detail
            + "\n本次设置："
            + label(q)
            + (mono ? " · 黑白" : " · 彩色")
            + " · "
            + (q == 5 ? 600 : 300)
            + " dpi，验证通过");
  }

  static int qualityFor(Map<String, String> m, int requested, boolean mono) throws IOException {
    if (!"true".equals(m.get("printer-is-accepting-jobs")) || "5".equals(m.get("printer-state")))
      throw new IOException("打印机暂停或拒收任务，请查看面板");
    String reason = m.get("printer-state-reasons");
    if (reason != null)
      for (String r : reason.split(","))
        if (!r.matches("none|marker-supply-low(-warning|-report)?|toner-low(-warning|-report)?"))
          throw new IOException("请先处理设备提示 " + r);
    String def = m.getOrDefault("print-quality-default", "");
    if (requested == 0 && !def.matches("[345]")) throw new IOException("无法读取默认质量，请手动选择");
    int q = requested == 0 ? Integer.parseInt(def) : requested;
    if (supported(m.get("print-quality-supported"), q) == 0)
      throw new IOException("设备不支持所选打印质量，请重新选择");
    if (!Arrays.asList(m.getOrDefault("document-format-supported", "").split(","))
        .contains("image/pwg-raster")) throw new IOException("设备未报告支持多页文档直打，请用系统打印");
    checkOption(m, "pwg-raster-document-type-supported", mono ? "sgray_8" : "srgb_8");
    checkOption(
        m, "pwg-raster-document-resolution-supported", q == 5 ? "600x600dpi" : "300x300dpi");
    checkOption(m, "print-color-mode-supported", mono ? "monochrome" : "color");
    return q;
  }

  // Some printers omit optional capability lists. Validate-Job is still mandatory.
  private static void checkOption(Map<String, String> m, String key, String value)
      throws IOException {
    if (m.containsKey(key) && !Arrays.asList(m.get(key).split(",")).contains(value))
      throw new IOException("设备不支持 " + value + "，请更改颜色或质量，或使用系统打印");
  }
}
