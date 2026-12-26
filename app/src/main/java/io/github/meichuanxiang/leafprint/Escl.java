package io.github.meichuanxiang.leafprint;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

class Escl {
  final String host, expectedId;
  final int port;
  volatile Socket active;
  volatile boolean cancelled;
  int width = 2480, height = 3508, dpi;
  boolean ext;
  static final String root = "/eSCL/";

  Escl(String address, String expectedId) throws IOException {
    this.expectedId = expectedId;
    String[] parts = address.split(":", -1);
    host = parts[0];
    if (parts.length > 2
        || !Direct.androidFreeIPv4(host)
        || !host.matches("(192[.]168[.]|10[.]|172[.](1[6-9]|2[0-9]|3[01])[.]).*")
        || (parts.length == 2 && !parts[1].matches("[0-9]{1,5}")))
      throw new IOException("请填写家庭局域网 IPv4 地址，可附端口");
    port = parts.length == 1 ? 80 : Integer.parseInt(parts[1]);
    if (port < 1 || port > 65535) throw new IOException("端口无效");
  }

  void cancel() {
    cancelled = true;
    Socket s = active;
    if (s != null)
      try {
        s.close();
      } catch (IOException ignored) {
      }
  }

  Socket socket() {
    return new Socket(Proxy.NO_PROXY);
  }

  static class Reply {
    int code;
    String location;
    byte[] body;
  }

  void check() throws IOException {
    if (cancelled) throw new IOException("已停止接收");
  }

  Reply request(String method, String path, String xml) throws IOException {
    boolean image = path.endsWith("/NextDocument");
    int limit = image ? 24 * 1024 * 1024 : 1024 * 1024;
    try (Socket s = socket()) {
      active = s;
      check();
      s.connect(new InetSocketAddress(host, port), 4500);
      s.setSoTimeout(image ? 90000 : 12000);
      byte[] payload = xml.getBytes(StandardCharsets.UTF_8);
      String h =
          method
              + " "
              + path
              + " HTTP/1.1\r\nHost: "
              + host
              + (port == 80 ? "" : ":" + port)
              + "\r\nConnection: close\r\nAccept: */*\r\n"
              + (payload.length == 0
                  ? ""
                  : "Content-Type: text/xml; charset=utf-8\r\nContent-Length: "
                      + payload.length
                      + "\r\n")
              + "\r\n";
      OutputStream out = s.getOutputStream();
      out.write(h.getBytes(StandardCharsets.US_ASCII));
      out.write(payload);
      out.flush();
      InputStream in = new BufferedInputStream(s.getInputStream());
      Reply r = new Reply();
      String[] first = Direct.line(in).split(" +");
      if (first.length < 2 || !first[0].startsWith("HTTP/")) throw new IOException("未收到扫描服务响应");
      r.code = Integer.parseInt(first[1]);
      boolean chunks = false;
      int len = -1;
      for (int j = 0; ; j++) {
        if (j >= 100) throw new IOException("响应头过长");
        String l = Direct.line(in);
        if (l.isEmpty()) break;
        int k = l.indexOf(':');
        if (k < 1) continue;
        String value = l.substring(k + 1).trim();
        switch (l.substring(0, k).toLowerCase(Locale.ROOT)) {
          case "location":
            r.location = value;
            break;
          case "transfer-encoding":
            chunks = value.equalsIgnoreCase("chunked");
            break;
          case "content-length":
            len = Integer.parseInt(value);
            break;
        }
      }
      if (r.code != 200 || !"GET".equals(method)) return r;
      ByteArrayOutputStream data = new ByteArrayOutputStream();
      byte[] buf = new byte[32768];
      do {
        int left = chunks ? Integer.parseInt(Direct.line(in).split(";")[0], 16) : len;
        if (left == 0) break;
        if (left > limit - data.size() || left < 0 && (chunks || left != -1))
          throw new IOException("扫描数据过大或无效");
        while (left != 0) {
          check();
          int n = in.read(buf, 0, left < 0 ? buf.length : Math.min(left, buf.length));
          if (n < 0) {
            if (left > 0) throw new EOFException();
            break;
          }
          if (n > limit - data.size()) throw new IOException("单页超过 24 MB");
          data.write(buf, 0, n);
          if (left > 0) left -= n;
        }
        if (chunks && !Direct.line(in).isEmpty()) throw new IOException("传输中断");
      } while (chunks);
      r.body = data.toByteArray();
      return r;
    } finally {
      active = null;
    }
  }

  void verifyPrinter() throws IOException {
    Direct.requireIdentity(expectedId, Direct.identify(host));
  }

  void probe() throws Exception {
    check();
    verifyPrinter();
    check();
    Reply r = request("GET", root + "ScannerCapabilities", "");
    if (r.code != 200) throw error(r.code);
    String xml = new String(r.body, StandardCharsets.UTF_8);
    if (xml.indexOf("<!DOCTYPE") >= 0 || xml.indexOf("<!ENTITY") >= 0)
      throw new IOException("扫描能力数据异常");
    SAXParserFactory factory = SAXParserFactory.newInstance();
    factory.setNamespaceAware(true);
    Set<String> values = new HashSet<>();
    factory
        .newSAXParser()
        .parse(
            new InputSource(new StringReader(xml)),
            new DefaultHandler() {
              boolean platen;
              StringBuilder value = new StringBuilder();

              public InputSource resolveEntity(String p, String s) throws SAXException {
                throw new SAXException();
              }

              public void startElement(String u, String n, String q, Attributes a) {
                if (n.equals("PlatenInputCaps")) platen = true;
                value.setLength(0);
              }

              public void characters(char[] c, int i, int l) {
                value.append(c, i, l);
              }

              public void endElement(String u, String n, String q) {
                if (!platen) return;
                String v = value.toString().trim();
                if (n.equals("PlatenInputCaps")) platen = false;
                if (n.equals("MaxWidth")) width = Math.min(width, Integer.parseInt(v));
                if (n.equals("MaxHeight")) height = Math.min(height, Integer.parseInt(v));
                values.add(n + "=" + v);
                value.setLength(0);
              }
            });
    ext = values.contains("DocumentFormatExt=image/jpeg");
    for (int d : new int[] {300, 200, 150})
      if (values.contains("XResolution=" + d) && values.contains("YResolution=" + d)) {
        dpi = d;
        break;
      }
    if (dpi == 0
        || width < 1
        || height < 1
        || !values.contains("ColorMode=RGB24")
        || !(ext || values.contains("DocumentFormat=image/jpeg")))
      throw new IOException("未找到兼容的平板彩色 JPEG 扫描模式");
  }

  IOException error(int code) {
    return new IOException(
        (code == 503 || code == 409
                ? "扫描仪忙，请稍后重试"
                : code == 401 || code == 403 ? "请检查打印机的网络扫描权限" : "请检查打印机是否开启 eSCL 网络扫描")
            + "（HTTP "
            + code
            + "）");
  }

  String settings() {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><scan:ScanSettings"
               + " xmlns:scan=\"http://schemas.hp.com/imaging/escl/2011/05/03\""
               + " xmlns:pwg=\"http://www.pwg.org/schemas/2010/12/sm\">"
               + "<pwg:Version>2.0</pwg:Version><scan:Intent>Document</scan:Intent><pwg:ScanRegions><pwg:ScanRegion>"
               + "<pwg:Height>"
        + height
        + "</pwg:Height><pwg:Width>"
        + width
        + "</pwg:Width><pwg:XOffset>0</pwg:XOffset><pwg:YOffset>0</pwg:YOffset>"
        + "</pwg:ScanRegion></pwg:ScanRegions><pwg:InputSource>Platen</pwg:InputSource><scan:ColorMode>RGB24</scan:ColorMode>"
        + "<pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat>"
        + (ext ? "<scan:DocumentFormatExt>image/jpeg</scan:DocumentFormatExt>" : "")
        + "<scan:XResolution>"
        + dpi
        + "</scan:XResolution><scan:YResolution>"
        + dpi
        + "</scan:YResolution></scan:ScanSettings>";
  }

  void scan(File file) throws Exception {
    probe();
    Reply job = request("POST", root + "ScanJobs", settings());
    if (job.code != 201 && job.code != 200) throw error(job.code);
    if (job.location == null) throw new IOException("缺少扫描任务地址");
    String path = new URI(root + "ScanJobs/").resolve(job.location).getRawPath();
    if (path == null
        || !path.matches("/eSCL/ScanJobs/[a-zA-Z0-9_.~-]{1,160}/?")
        || path.contains("..")
        || path.endsWith("/.")) throw new IOException("扫描任务地址异常");
    path = path.replaceFirst("/$", "");
    try {
      for (int i = 0; i < 24; i++) {
        Reply page = request("GET", path + "/NextDocument", "");
        if (page.code == 503 || page.code == 202) {
          Thread.sleep(1000);
          continue;
        }
        if (page.code != 200) throw error(page.code);
        byte[] b = page.body;
        if (b.length < 4
            || b[0] != -1
            || b[1] != -40
            || b[b.length - 2] != -1
            || b[b.length - 1] != -39) throw new IOException("未收到完整的 JPEG 页面，请重扫");
        check();
        try (FileOutputStream out = new FileOutputStream(file)) {
          out.write(b);
        }
        return;
      }
      throw new IOException("扫描仪长时间忙，请稍后重试");
    } finally {
      try {
        new Escl(host + ":" + port, expectedId).request("DELETE", path, "");
      } catch (Exception ignored) {
      }
    }
  }
}
