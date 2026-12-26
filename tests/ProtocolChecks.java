package io.github.meichuanxiang.leafprint;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import javax.imageio.ImageIO;

public final class ProtocolChecks {
  interface Action {
    void run() throws Exception;
  }

  static void verify(boolean result, String reason) {
    if (!result) throw new AssertionError(reason);
  }

  static void rejects(Action f) throws Exception {
    try {
      f.run();
      throw new AssertionError("Expected IOException");
    } catch (IOException expected) {
    }
  }

  static void testIdentity() throws Exception {
    Map<String, String> attrs = new HashMap<>();
    String id = "urn:uuid:" + UUID.randomUUID();
    rejects(() -> Direct.identity(attrs));
    attrs.put("printer-uuid", "urn:uuid:" + new UUID(0, 0));
    rejects(() -> Direct.identity(attrs));
    attrs.put("printer-uuid", id.toUpperCase(Locale.ROOT));
    Direct.requireIdentity(id, attrs);
    rejects(() -> Direct.requireIdentity(null, attrs));
    rejects(() -> Direct.requireIdentity("urn:uuid:" + UUID.randomUUID(), attrs));
    for (String host :
        new String[] {
          "127.0.0.1",
          "example.org",
          "192.0.2.1",
          "10.1.1.256",
          "10.0.0.1:80",
          "10.0.0.1\r\n",
          "10.1.01.1"
        }) rejects(() -> Direct.packet(host, 11, 0, false));
    for (String invalid :
        new String[] {"127.0.0.1", "10.0.0.1:65536", "10.0.0.1:0", "10.0.0.1:80:80"})
      rejects(() -> new Escl(invalid, id));
    Escl scan = new Escl("10.0.0.1:8080", id);
    scan.dpi = 300;
    verify(
        scan.port == 8080 && scan.settings().contains("<scan:XResolution>300</scan:XResolution>"),
        "eSCL settings");
    System.out.println("PASS Local addresses and printer identity");
  }

  static void testCapabilities() throws Exception {
    Map<String, String> a = new HashMap<>();
    a.put("printer-is-accepting-jobs", "true");
    a.put("print-quality-supported", "3,4,5");
    a.put("document-format-supported", "image/jpeg,image/pwg-raster");
    a.put("print-quality-default", "4");
    a.put("pwg-raster-document-resolution-supported", "300x300dpi");
    a.put("pwg-raster-document-type-supported", "sgray_8");
    verify(Direct.qualityFor(a, 0, true) == 4, "default");
    verify(Direct.qualityFor(a, 3, true) == 3, "draft");
    rejects(() -> Direct.qualityFor(a, 5, true));
    rejects(() -> Direct.qualityFor(a, 4, false));
    a.put("print-quality-supported", "4");
    rejects(() -> Direct.qualityFor(a, 3, true));
    a.put("printer-state-reasons", "media-empty-error");
    rejects(() -> Direct.qualityFor(a, 4, true));
    a.put("printer-state-reasons", "marker-supply-low-warning");
    verify(Direct.qualityFor(a, 4, true) == 4, "warning");
    a.put("printer-state", "5");
    rejects(() -> Direct.qualityFor(a, 4, true));
    System.out.println("PASS Printer state and strict quality selection");
  }

  static void testPacket() throws Exception {
    for (int q = 3; q <= 5; q++)
      for (boolean mono : new boolean[] {true, false}) {
        byte[] check = Direct.packet("10.0.0.1", 4, q, mono);
        byte[] print = Direct.packet("10.0.0.1", 2, q, mono);
        verify(check[3] == 4 && print[3] == 2, "operation codes");
        check[3] = 2;
        verify(Arrays.equals(check, print), "Validate-Job / Print-Job mismatch");
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(check));
        verify(d.readLong() == 0x0101000200000001L, "IPP header");
        int group = 0;
        Map<String, byte[]> attrs = new HashMap<>();
        while (true) {
          int tag = d.readUnsignedByte();
          if (tag == 3) break;
          if (tag < 16) {
            group = tag;
            continue;
          }
          String key = d.readUTF();
          byte[] v = new byte[d.readUnsignedShort()];
          d.readFully(v);
          attrs.put(group + "." + key, v);
        }
        verify(d.available() == 0, "unexpected data");
        verify(attrs.get("1.ipp-attribute-fidelity")[0] == 1, "strict");
        verify(!attrs.containsKey("2.copies"), "PWG already contains all requested sheets");
        verify(
            new String(attrs.get("1.document-format"), StandardCharsets.US_ASCII)
                .equals("image/pwg-raster"),
            "format");
        verify(
            new String(attrs.get("2.print-color-mode"), StandardCharsets.US_ASCII)
                .equals(mono ? "monochrome" : "color"),
            "color");
        verify(java.nio.ByteBuffer.wrap(attrs.get("2.print-quality")).getInt() == q, "quality");
        java.nio.ByteBuffer dpi = java.nio.ByteBuffer.wrap(attrs.get("2.printer-resolution"));
        verify(
            dpi.getInt() == (q == 5 ? 600 : 300)
                && dpi.getInt() == (q == 5 ? 600 : 300)
                && dpi.get() == 3,
            "dpi");
      }
    rejects(() -> Direct.packet("10.0.0.1", 2, 6, true));
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(bytes);
    out.writeLong(0x0101000000000001L);
    out.writeByte(4);
    for (int n = 3; n <= 5; n++) {
      out.writeByte(35);
      out.writeUTF(n == 3 ? "print-quality-supported" : "");
      out.writeShort(4);
      out.writeInt(n);
    }
    out.writeByte(3);
    Map<String, String> read =
        Direct.parse(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    verify("3,4,5".equals(read.get("print-quality-supported")), "IPP repeated values");
    System.out.println("PASS Validate-Job and Print-Job encode identical attributes for six modes");
  }

  static void testPdf() throws Exception {
    File f = File.createTempFile("scan-check", ".jpg");
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      rejects(() -> ScanPdf.write(Collections.emptyList(), out));
      rejects(() -> ScanPdf.write(Collections.singletonList(f), out));
      out.reset();
      ImageIO.write(new BufferedImage(16, 20, BufferedImage.TYPE_INT_RGB), "JPEG", f);
      ScanPdf.write(Arrays.asList(f, f), out);
      String pdf = out.toString("ISO-8859-1");
      verify(
          pdf.startsWith("%PDF-1.4") && pdf.contains("/Count 2") && pdf.endsWith("%%EOF\n"),
          "two-page PDF");
      int start = Integer.parseInt(pdf.split("startxref\n")[1].split("\n")[0]);
      String[] xref = pdf.substring(start).split("\n");
      verify("xref".equals(xref[0]) && "0 9".equals(xref[1]), "xref length");
      for (int i = 1; i <= 8; i++)
        verify(
            pdf.startsWith(i + " 0 obj", Integer.parseInt(xref[2 + i].substring(0, 10))),
            "xref " + i);
      System.out.println("PASS JPEG to PDF, page count and cross-reference table");
    } finally {
      Files.deleteIfExists(f.toPath());
    }
  }

  public static void main(String[] args) throws Exception {
    testIdentity();
    testCapabilities();
    testPacket();
    PrintPageChecks.verify();
    testPdf();
    RasterChecks.verify();
  }
}
