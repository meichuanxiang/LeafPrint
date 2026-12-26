package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.text.*;
import android.util.Xml;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

final class Docs {
  static final int MAX = 80000;

  static void note(Main a, String s) {
    a.runOnUiThread(
        () -> {
          if (!a.isDestroyed()) Toast.makeText(a, s, Toast.LENGTH_LONG).show();
        });
  }

  static void edit(Main a, String text) {
    editor(a, text, false);
  }

  static void editor(Main a, String text, boolean office) {
    editor(a, text, office, null);
  }

  static void review(Main a, String text, android.graphics.Bitmap b) {
    editor(a, text, false, b);
  }

  static void editor(Main a, String text, boolean office, android.graphics.Bitmap photo) {
    if (a.isFinishing() || a.isDestroyed()) return;
    if (text.length() > MAX) {
      note(a, "文字超过 8 万字，请分段打印");
      return;
    }
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    int pad = (int) (16 * a.getResources().getDisplayMetrics().density);
    box.setPadding(pad, 0, pad, 0);
    TextView info = new TextView(a);
    info.setText(
        photo != null
            ? "请核对题号与插图。IMG 行会替换成原图局部。若漏题、缺图或位置有误，可直接用原卷。"
            : office ? "仅提取文字，可能遗漏表格、公式、图形等内容。请核对，保留原版式请先转 PDF。" : "输入或粘贴文字，自动按 A4 纸分页。");
    box.addView(info);
    Spinner size = new Spinner(a);
    size.setAdapter(
        new ArrayAdapter<String>(
            a,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"正文  12 磅", "大字  16 磅", "特大  22 磅"}));
    box.addView(size);
    EditText input = new EditText(a);
    input.setGravity(android.view.Gravity.TOP);
    input.setMinLines(4);
    input.setMaxLines(photo == null ? 10 : 7);
    input.setHint("在这里写下要打印的内容");
    input.setText(text);
    box.addView(input);
    AlertDialog dlg =
        new AlertDialog.Builder(a)
            .setTitle(photo != null ? "图文核对" : office ? "文档文字核对" : "文字打印")
            .setView(box)
            .setNeutralButton(
                photo == null ? null : "使用原卷",
                (q, j) -> {
                  a.original(photo);
                  TransferService.reviewed(a, photo);
                })
            .setNegativeButton("取消", null)
            .setPositiveButton("生成预览", null)
            .show();
    if (photo != null) {
      Button compare = new Button(a);
      compare.setText("查看原卷对照");
      box.addView(compare);
      compare.setOnClickListener(
          z -> {
            ImageView image = new ImageView(a);
            image.setImageBitmap(photo);
            image.setAdjustViewBounds(true);
            new AlertDialog.Builder(a).setView(image).setPositiveButton("返回核对", null).show();
          });
    }
    dlg.getButton(-1)
        .setOnClickListener(
            v -> {
              String value = input.getText().toString();
              if (value.trim().isEmpty() || value.length() > MAX) {
                note(a, "请输入 1 至 80000 字");
                return;
              }
              int pt = new int[] {12, 16, 22}[size.getSelectedItemPosition()];
              v.setEnabled(false);
              new Thread(
                      () -> {
                        try {
                          File f =
                              photo == null
                                  ? write(a, value, pt)
                                  : Illustrated.write(a, value, pt, photo);
                          a.runOnUiThread(
                              () -> {
                                if (!dlg.isShowing() || a.isDestroyed()) {
                                  f.delete();
                                  return;
                                }
                                dlg.dismiss();
                                if (!a.busy && !a.isFinishing()) TransferService.reviewed(a, photo);
                                a.importPdf(f);
                              });
                        } catch (Exception | OutOfMemoryError e) {
                          note(a, photo != null ? "请核对插图坐标，或选择使用原卷" : "无法生成，请缩短文字，最多 80 页");
                          a.runOnUiThread(() -> v.setEnabled(true));
                        }
                      })
                  .start();
            });
  }

  static File write(Main a, String value, int pt) throws Exception {
    TextPaint style = new TextPaint(1);
    style.setTextSize(pt);
    StaticLayout layout =
        StaticLayout.Builder.obtain(value, 0, value.length(), style, 511)
            .setLineSpacing(0, 1.35f)
            .build();
    PdfDocument doc = new PdfDocument();
    try {
      int first = 0, n = 0;
      while (first < layout.getLineCount()) {
        if (++n > 80) throw new IOException();
        int y = layout.getLineTop(first), end = first + 1;
        while (end < layout.getLineCount() && layout.getLineBottom(end) - y <= 758) end++;
        PdfDocument.Page page =
            doc.startPage(new PdfDocument.PageInfo.Builder(595, 842, n).create());
        try {
          Canvas c = page.getCanvas();
          c.translate(42, 42 - y);
          c.clipRect(0, y, 511, layout.getLineTop(end));
          layout.draw(c);
        } finally {
          doc.finishPage(page);
        }
        first = end;
      }
      File f = File.createTempFile("text", ".pdf", a.getCacheDir());
      try (OutputStream out = new FileOutputStream(f)) {
        doc.writeTo(out);
      } catch (IOException e) {
        f.delete();
        throw e;
      }
      return f;
    } finally {
      doc.close();
    }
  }

  static byte[] read(InputStream stream, int max) throws IOException {
    try (InputStream in = stream;
        ByteArrayOutputStream data = new ByteArrayOutputStream()) {
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) {
        if ((max -= n) < 0) throw new IOException();
        data.write(b, 0, n);
      }
      return data.toByteArray();
    }
  }

  static void open(Main a, Uri uri, String name) {
    note(a, "正在本机读取文档…");
    new Thread(
            () -> {
              try {
                String s;
                try (BufferedInputStream in =
                    new BufferedInputStream(a.getContentResolver().openInputStream(uri))) {
                  in.mark(4);
                  int x = in.read(), y = in.read();
                  in.reset();
                  if (x == 80 && y == 75) {
                    File f = File.createTempFile("office", ".zip", a.getCacheDir());
                    try {
                      try (OutputStream out = new FileOutputStream(f)) {
                        byte[] buf = new byte[16384];
                        int n, left = 32 * 1024 * 1024;
                        while ((n = in.read(buf)) != -1) {
                          if ((left -= n) < 0) throw new IOException();
                          out.write(buf, 0, n);
                        }
                      }
                      s = new Docs().extract(f);
                    } finally {
                      f.delete();
                    }
                  } else {
                    if (x == 208 && y == 207) throw new IOException();
                    byte[] b = read(in, MAX * 4);
                    if (x == 255 && y == 254 || x == 254 && y == 255) s = new String(b, "UTF-16");
                    else
                      try {
                        s =
                            StandardCharsets.UTF_8
                                .newDecoder()
                                .decode(ByteBuffer.wrap(b))
                                .toString();
                      } catch (CharacterCodingException e) {
                        s = new String(b, "GB18030");
                      }
                    if (s.indexOf(0) >= 0) throw new IOException();
                  }
                  final String value =
                      s.replaceFirst("^\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
                  if (value.trim().isEmpty()) throw new IOException();
                  a.runOnUiThread(() -> editor(a, value, x == 80 && y == 75));
                }
              } catch (Exception | OutOfMemoryError e) {
                note(a, "无法读取或内容过大，请用未加密的 TXT、DOCX、XLSX、PPTX，或先导出 PDF");
              }
            })
        .start();
  }

  int budget = 12 * 1024 * 1024;
  final ArrayList<String> strings = new ArrayList<>();
  final StringBuilder out = new StringBuilder();

  String extract(File f) throws Exception {
    try (ZipFile z = new ZipFile(f)) {
      if (z.size() > 5000) throw new IOException();
      if (z.getEntry("word/document.xml") != null) parse(z, "word/document.xml", 0);
      else {
        if (z.getEntry("xl/sharedStrings.xml") != null) parse(z, "xl/sharedStrings.xml", 1);
        TreeMap<Integer, String> parts = new TreeMap<>();
        Enumeration<? extends ZipEntry> entries = z.entries();
        while (entries.hasMoreElements()) {
          String p = entries.nextElement().getName();
          if (p.matches("(xl/worksheets/sheet|ppt/slides/slide)[0-9]+[.]xml"))
            parts.put(Integer.parseInt(p.replaceAll("[^0-9]", "")), p);
        }
        if (parts.size() > 300) throw new IOException();
        for (Map.Entry<Integer, String> p : parts.entrySet()) {
          boolean sheet = p.getValue().startsWith("xl/");
          out.append(sheet ? "工作表 " : "幻灯片 ").append(p.getKey()).append("\n");
          parse(z, p.getValue(), sheet ? 2 : 3);
          out.append("\n");
        }
      }
      return out.toString();
    }
  }

  void parse(ZipFile z, String path, int mode) throws Exception {
    byte[] b = read(z.getInputStream(z.getEntry(path)), Math.min(budget, 6 * 1024 * 1024));
    budget -= b.length;
    XmlPullParser p = Xml.newPullParser();
    p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
    p.setInput(new ByteArrayInputStream(b), null);
    boolean shared = false;
    StringBuilder item = new StringBuilder();
    for (int event = p.nextToken(); event != XmlPullParser.END_DOCUMENT; event = p.nextToken()) {
      if (event == XmlPullParser.DOCDECL || p.getDepth() > 100 || out.length() > MAX)
        throw new IOException();
      String tag = p.getName();
      if (event == XmlPullParser.START_TAG) {
        if ("si".equals(tag)) item.setLength(0);
        if ("c".equals(tag)) shared = "s".equals(p.getAttributeValue(null, "t"));
        if ("t".equals(tag) || mode == 2 && "v".equals(tag)) {
          String text = p.nextText();
          if (mode == 1) item.append(text);
          else if (mode == 2 && shared) out.append(strings.get(Integer.parseInt(text)));
          else out.append(text);
        }
        if ("br".equals(tag)) out.append('\n');
        if ("tab".equals(tag)) out.append('\t');
      } else if (event == XmlPullParser.END_TAG) {
        if ("si".equals(tag)) {
          if (strings.size() > MAX) throw new IOException();
          strings.add(item.toString());
        }
        if ("p".equals(tag) || "row".equals(tag)) out.append('\n');
        if ("c".equals(tag)) out.append("   ");
      }
    }
  }
}
