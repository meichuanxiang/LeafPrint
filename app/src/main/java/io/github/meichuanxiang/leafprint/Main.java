package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.*;
import android.print.*;
import android.print.pdf.PrintedPdfDocument;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

public class Main extends Activity {
  final ExecutorService worker = Executors.newSingleThreadExecutor();
  final int green = 0xff006657, ink = 0xff173934;
  LinearLayout body, nav;
  ImageView preview;
  TextView status, printHint;
  PageOptions options;
  TransferPanel transfers;
  File shownSource, savingSource;
  Button print, prev, next;
  Button direct;
  Flatbed flatbed;

  boolean currentPreview(File expected) {
    if (isDestroyed() || isFinishing() || worker.isShutdown()) return false;
    if (busy || expected == null || expected != source || expected != shownSource) {
      Docs.note(this, "预览已变化，请核对当前文档并重新选择");
      return false;
    }
    return true;
  }

  void directDialog(boolean send) {
    File expected = shownSource;
    if (!busy)
      DeviceBinding.require(
          this,
          () -> {
            if (!isDestroyed() && !isFinishing() && (!send || currentPreview(expected)))
              new PrintRun(this, send).dialog();
          });
  }

  File source;
  int page, total;
  boolean pdf, busy;

  int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  TextView label(String s, int size, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setPadding(0, dp(8), 0, dp(8));
    body.addView(t);
    return t;
  }

  Button button(LinearLayout parent, String s, boolean primary, View.OnClickListener action) {
    Button v = new Button(this);
    v.setText(s);
    v.setTextSize(16);
    v.setAllCaps(false);
    v.setTextColor(primary ? Color.WHITE : green);
    v.setOnClickListener(action);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(primary ? green : 0xffdcefe9);
    bg.setCornerRadius(dp(15));
    v.setBackground(bg);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(parent == body ? -1 : 0, dp(52), parent == body ? 0 : 1);
    lp.setMargins(dp(3), dp(5), dp(3), dp(5));
    parent.addView(v, lp);
    return v;
  }

  LinearLayout row() {
    LinearLayout r = new LinearLayout(this);
    body.addView(r);
    return r;
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
    if (state != null) {
      String n = state.getString("cameraFile");
      if (CameraFile.valid(n)) shot = Uri.parse("content://" + getPackageName() + ".photo/" + n);
    }
    File dir = getCacheDir();
    worker.execute(
        () -> {
          long cutoff = System.currentTimeMillis() - 24L * 3600000;
          File[] files = dir.listFiles();
          if (files != null)
            for (File f : files) {
              String n = f.getName();
              if (f.isFile()
                  && f.lastModified() < cutoff
                  && (CameraFile.valid(n)
                      || n.matches(
                          "(?:leaf|transfer|webpage|photos|office|flatbed-|hp-scan-|text|illustrated|print)-?[0-9]+[.](?:pdf|tmp|zip|jpg|pwg)")))
                f.delete();
            }
        });
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(0xfff5f9f7);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(0xfff5f9f7);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i;
        });
    body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(20), dp(20), dp(20), dp(24));
    scroll.addView(body);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    transfers = new TransferPanel(this);
    root.addView(transfers.view, -1, -2);
    setContentView(root);
    label("小叶打印", 30, ink).setTypeface(Typeface.DEFAULT_BOLD);
    label("开源版    /    3.6.0", 14, green);
    button(body, "查找或更换打印机", false, v -> DeviceBinding.manage(this));
    flatbed = new Flatbed(this);
    button(body, "平板扫描   ·   转 PDF", true, v -> flatbed.open());
    button(
        body,
        "CS 扫描全能王   ·   打开 / 导入",
        false,
        v -> {
          if (!busy) csMenu();
        });
    label("在 CS 中处理完，点分享 → PDF → 小叶打印", 13, green);
    button(
        body,
        "试卷扫描   ·   本地校正 / DeepSeek",
        false,
        v -> {
          if (!busy) exam();
        });

    button(body, "局域网直打 · 质量设置 / 检测", false, v -> directDialog(false));
    LinearLayout r = row();
    tile(r, "文档打印", "PDF · Office", v -> pick("*/*"));
    tile(
        r,
        "照片打印",
        "单张 · 多页 · 拼版",
        v ->
            new AlertDialog.Builder(this)
                .setTitle("照片打印")
                .setItems(
                    new String[] {"单张照片", "多张照片 · 每张一页", "多图拼版"},
                    (dialog, which) -> {
                      if (which == 0) pick("image/*");
                      else Photos.start(this, which == 1 ? "pages" : "collage");
                    })
                .show());
    tile(r, "文字打印", "输入 · 粘贴", v -> Docs.edit(this, ""));
    r = row();
    tile(r, "身份证", "正反面", v -> Photos.start(this, "id"));
    tile(r, "证件照", "尺寸排版", v -> Photos.start(this, "portrait"));
    tile(r, "作业打印", "黑白增强", v -> Photos.start(this, "homework"));
    r = row();
    tile(
        r,
        "拍照扫描",
        "裁剪 · 旋转",
        v -> choice("扫描来源", "现在拍照", "从相册选", this::camera, () -> Photos.start(this, "scan")));
    tile(r, "网页打印", "HTTPS", v -> web());
    tile(
        r,
        "微信文件",
        "选择文件",
        v ->
            new AlertDialog.Builder(this)
                .setTitle("打印微信文件")
                .setMessage("在微信中打开文件，点右上角菜单，选择分享或其他应用打开，找到小叶打印。也可以将文件保存到手机后选择。")
                .setPositiveButton("选择已保存文件", (d, i) -> pick("*/*"))
                .setNegativeButton("关闭", null)
                .show());
    status = label("支持 PDF、图片、TXT 和新版 Office 文件的文字提取", 14, ink);
    preview = new ImageView(this);
    preview.setBackgroundColor(Color.WHITE);
    preview.setContentDescription("文件预览");
    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
    body.addView(
        preview, -1, (int) ((getResources().getDisplayMetrics().widthPixels - dp(40)) * 1.415f));
    preview.setVisibility(View.GONE);
    nav = row();
    prev = button(nav, "上一页", false, v -> show(page - 1));
    next = button(nav, "下一页", false, v -> show(page + 1));
    nav.setVisibility(View.GONE);
    options = new PageOptions(this, null, this::updatePrintOptions);
    body.addView(options.view);
    export = button(body, "保存 PDF", false, v -> savePdf());
    direct =
        button(
            body,
            "局域网直打 · " + Direct.label(getPreferences(0).getInt("directQuality", 3)) + " · 选择页数",
            true,
            v -> directDialog(true));
    print = button(body, "系统打印 · 更多选项", true, v -> startPrint());
    print.setVisibility(View.GONE);
    direct.setVisibility(View.GONE);
    export.setVisibility(View.GONE);
    printHint = label("在系统打印预览中选择打印机、页码和份数。", 14, ink);
    button(
        body,
        "打开系统打印设置",
        false,
        v -> {
          try {
            startActivity(new Intent("android.settings.ACTION_PRINT_SETTINGS"));
          } catch (Exception e) {
            status.setText("请在手机设置中搜索「打印」");
          }
        });
    label("找不到设备时，请开启默认打印服务。双面和颜色选项由打印服务提供。", 14, green);
    if (shot == null)
      try {
        Intent intent = getIntent();
        String action = intent.getAction();
        if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
          java.util.List<?> items = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
          if (items == null) {
            receiveClip(intent);
            return;
          }
          if (!validCount(items.size())) return;
          java.util.ArrayList<Uri> list = new java.util.ArrayList<>();
          for (Object item : items) {
            if (!(item instanceof Uri) || !safe((Uri) item)) {
              invalid();
              return;
            }
            list.add((Uri) item);
          }
          Photos.selected(this, list);
        } else if (Intent.ACTION_SEND.equals(action)) {
          Object item = intent.getParcelableExtra(Intent.EXTRA_STREAM);
          if (item instanceof Uri) route((Uri) item);
          else if (intent.getCharSequenceExtra(Intent.EXTRA_TEXT) != null)
            Docs.edit(this, intent.getCharSequenceExtra(Intent.EXTRA_TEXT).toString());
          else receiveClip(intent);
        } else if (Intent.ACTION_VIEW.equals(action)) route(intent.getData());
      } catch (RuntimeException badIntent) {
        invalid();
      }
  }

  void invalid() {
    Toast.makeText(this, "无法读取分享内容，请重新选择文件", Toast.LENGTH_LONG).show();
  }

  boolean validCount(int n) {
    if (n >= 1 && n <= 12) return true;
    Toast.makeText(this, "请选择 1 至 12 张图片", Toast.LENGTH_LONG).show();
    return false;
  }

  void receiveClip(Intent data) {
    ClipData clip = data.getClipData();
    int count = clip == null ? 1 : clip.getItemCount();
    if (!validCount(count)) return;
    java.util.ArrayList<Uri> list = new java.util.ArrayList<>();
    for (int i = 0; i < count; i++) {
      Uri u = clip == null ? data.getData() : clip.getItemAt(i).getUri();
      if (!safe(u)) {
        invalid();
        return;
      }
      list.add(u);
    }
    Photos.selected(this, list);
  }

  void tile(LinearLayout r, String title, String hint, View.OnClickListener fn) {
    Button b =
        button(
            r,
            title + "\n" + hint,
            false,
            v -> {
              if (!busy) fn.onClick(v);
            });
    android.text.SpannableString t = new android.text.SpannableString(title + "\n" + hint);
    t.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, title.length(), 33);
    t.setSpan(new android.text.style.RelativeSizeSpan(.75f), title.length() + 1, t.length(), 33);
    b.setText(t);
    b.setPadding(0, 0, 0, 0);
    b.setLineSpacing(dp(4), 1);
    b.getLayoutParams().height = dp(86);
    b.setBackgroundTintList(
        android.content.res.ColorStateList.valueOf(
            body.getChildCount() % 2 == 0 ? 0xffdef2eb : 0xffffffff));
  }

  void choice(String title, String x, String y, Runnable a, Runnable b) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setItems(
            new String[] {x, y},
            (d, i) -> {
              if (i == 0) a.run();
              else b.run();
            })
        .show();
  }

  Uri shot;
  Button export;
  static final String CS = "com.intsig.camscanner";

  void csMenu() {
    new AlertDialog.Builder(this)
        .setTitle("CS 扫描全能王")
        .setItems(
            new String[] {"打开 CS 首页，选择扫描模式", "选一张照片交给 CS", "本地扫描（不占 CS 额度）", "打开已保存的扫描 PDF"},
            (d, i) -> {
              if (i == 0) csHome();
              if (i == 1)
                try {
                  startActivityForResult(
                      new Intent(Intent.ACTION_OPEN_DOCUMENT)
                          .setType("image/*")
                          .addCategory(Intent.CATEGORY_OPENABLE),
                      81);
                } catch (Exception e) {
                  csHome();
                }
              if (i == 2) exam();
              if (i == 3) pick("application/pdf");
            })
        .setNegativeButton("取消", null)
        .show();
  }

  void csHome() {
    try {
      Intent home = getPackageManager().getLaunchIntentForPackage(CS);
      if (home == null
          || home.getComponent() == null
          || !CS.equals(home.getComponent().getPackageName()))
        throw new ActivityNotFoundException();
      startActivity(
          Intent.makeMainActivity(home.getComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      Toast.makeText(this, "在 CS 中完成后，分享 PDF 给小叶打印", Toast.LENGTH_LONG).show();
    } catch (Exception e) {
      new AlertDialog.Builder(this)
          .setMessage("未能打开扫描全能王。请确认已安装并允许应用跳转，或在 CS 中直接分享 PDF 给小叶打印。")
          .setPositiveButton("知道了", null)
          .show();
    }
  }

  void csStart(Uri photo) {
    try {
      Intent intent = new Intent(Intent.ACTION_SEND).setPackage(CS);
      if (photo != null) {
        String type = getContentResolver().getType(photo);
        if (type == null || !type.startsWith("image/")) {
          Toast.makeText(this, "请选择一张图片", Toast.LENGTH_SHORT).show();
          return;
        }
        intent.setAction(Intent.ACTION_SEND).setType(type);

        intent.putExtra(Intent.EXTRA_STREAM, photo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("photo", photo));
      }
      startActivityForResult(intent, 82);
    } catch (Exception e) {
      Toast.makeText(this, "当前版本不支持接收，请在 CS 首页手动导入图片", Toast.LENGTH_LONG).show();
      csHome();
    }
  }

  void csBack(int result, Intent data) {
    if (result == RESULT_OK && data != null) {
      try {
        Uri u = data.getData();
        if (u == null && data.getClipData() != null && data.getClipData().getItemCount() > 0)
          u = data.getClipData().getItemAt(0).getUri();
        // Only accept a URI from the result; never launch a nested Intent.
        if (u == null && data.hasExtra(Intent.EXTRA_STREAM)) {
          Bundle extras = data.getExtras();
          Object stream = extras == null ? null : extras.get(Intent.EXTRA_STREAM);
          if (stream instanceof Uri) u = Uri.parse(stream.toString());
        }
        if (safe(u)
            && checkUriPermission(
                    u,
                    android.os.Process.myPid(),
                    android.os.Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
          load(u);
          return;
        }
      } catch (Exception ignored) {
      }
    }
    Toast.makeText(this, "若未返回文件，请在 CS 中选择分享 PDF → 小叶打印", Toast.LENGTH_LONG).show();
  }

  void exam() {
    new AlertDialog.Builder(this)
        .setTitle("试卷扫描")
        .setItems(
            new String[] {"拍摄试卷", "从相册选择", "体验示例试卷", "DeepSeek 密钥设置", "图文排版示例（离线）"},
            (d, i) -> {
              if (i == 0) camera(74);
              if (i == 1)
                try {
                  startActivityForResult(
                      new Intent(Intent.ACTION_OPEN_DOCUMENT)
                          .setType("image/*")
                          .addCategory(Intent.CATEGORY_OPENABLE),
                      75);
                } catch (Exception ex) {
                  status.setText("无法打开相册");
                }
              if (i == 2) readExam(null);
              if (i == 3) Cloud.settings(this);
              if (i == 4)
                Docs.review(
                    this,
                    "数学练习卷    ·    示例\n\n"
                        + "一、计算下面各题。\n"
                        + "① 246 + 387 =             ② 960 ÷ 12 =\n\n"
                        + "二、一个长方形长 8 厘米，宽 5 厘米，求它的面积。\n"
                        + "[[IMG:150,548,495,735]]\n"
                        + "三、请写出你的解题过程。",
                    example());
            })
        .show();
  }

  Bitmap example() {
    Bitmap b = Bitmap.createBitmap(1240, 1650, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    c.drawColor(0xff425054);
    Matrix m = new Matrix();
    m.setPolyToPoly(
        new float[] {0, 0, 1000, 0, 1000, 1400, 0, 1400},
        0,
        new float[] {155, 120, 1080, 55, 1180, 1540, 70, 1595},
        0,
        4);
    c.setMatrix(m);
    Paint p = new Paint(3);
    p.setColor(Color.WHITE);
    c.drawRect(0, 0, 1000, 1400, p);
    p.setColor(Color.BLACK);
    p.setTextSize(53);
    c.drawText("数学练习卷   ·   示例", 240, 132, p);
    p.setTextSize(31);
    c.drawText("班级 __________     姓名 __________     日期 __________", 75, 220, p);
    c.drawLine(75, 260, 925, 260, p);
    c.drawText("一、计算下面各题。", 75, 350, p);
    c.drawText("①  246 + 387 =                       ②  960 ÷ 12 =", 90, 455, p);
    c.drawText("③  18 × 24 =                         ④  5.6 − 2.8 =", 90, 600, p);
    c.drawText("二、一个长方形长 8 厘米，宽 5 厘米，求它的面积。", 75, 760, p);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(3);
    c.drawRect(140, 835, 460, 1035, p);
    p.setStyle(Paint.Style.FILL);
    c.drawText("三、请写出你的解题过程。", 75, 1160, p);
    return b;
  }

  void readExam(Uri u) {
    busy = true;
    status.setText("正在读取试卷…");
    worker.execute(
        () -> {
          try {
            Bitmap b =
                u == null
                    ? example()
                    : ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(getContentResolver(), u),
                        (d, info, s) -> {
                          d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                          double k = Math.min(1., 2800. / Math.max(w, h));
                          d.setTargetSize(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)));
                        });
            runOnUiThread(
                () -> {
                  busy = false;
                  if (isFinishing() || isDestroyed()) return;
                  status.setText("请核对试卷四角和内容");
                  ExamCrop.show(this, b, this::examResult);
                });
          } catch (Exception | OutOfMemoryError e) {
            runOnUiThread(
                () -> {
                  busy = false;
                  status.setText("无法读取试卷，请换一张清晰照片");
                });
          }
        });
  }

  void examResult(Bitmap b) {
    ImageView v = new ImageView(this);
    v.setImageBitmap(b);
    v.setAdjustViewBounds(true);
    v.setMaxHeight(dp(350));
    v.setScaleType(ImageView.ScaleType.FIT_CENTER);
    new AlertDialog.Builder(this)
        .setTitle("试卷预览")
        .setMessage("看图说话、图表题建议选「保留原卷」。AI 图文重排会尝试裁取插图，请核对题号和图片位置。")
        .setView(v)
        .setPositiveButton(
            "保留原卷",
            (d, i) -> {
              original(b);
            })
        .setNeutralButton("AI 图文重排", (d, i) -> Cloud.ask(this, b))
        .setNegativeButton("取消", null)
        .show();
  }

  void original(Bitmap b) {
    Photos p = new Photos(this, "scan", java.util.Collections.singletonList(Uri.EMPTY));
    p.accept(b, new Rect(0, 0, b.getWidth(), b.getHeight()), false);
  }

  void savePdf() {
    if (!busy && pdf && source != null)
      try {
        savingSource = source;
        startActivityForResult(
            new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(
                    Intent.EXTRA_TITLE,
                    source.getName().startsWith("hp-scan-")
                        ? "平板扫描-"
                            + new java.text.SimpleDateFormat(
                                    "yyyyMMdd-HHmmss", java.util.Locale.CHINA)
                                .format(new java.util.Date())
                            + ".pdf"
                        : "小叶打印.pdf"),
            76);
      } catch (Exception e) {
        status.setText("找不到文件管理器");
      }
  }

  void writePdf(Uri u) {
    File f = savingSource;
    savingSource = null;
    if (!safe(u) || !currentPreview(f) || !pdf) return;
    worker.execute(
        () -> {
          try (InputStream in = new FileInputStream(f);
              OutputStream out = getContentResolver().openOutputStream(u, "wt")) {
            byte[] tmp = new byte[32768];
            int n;
            while ((n = in.read(tmp)) != -1) out.write(tmp, 0, n);
          } catch (Exception e) {
            runOnUiThread(() -> status.setText("保存失败，请换一个文件夹"));
            return;
          }
          runOnUiThread(() -> status.setText(R.string.pdf_saved));
        });
  }

  void camera() {
    camera(73);
  }

  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    if (shot != null) b.putString("cameraFile", shot.getLastPathSegment());
  }

  void revokeShot() {
    if (shot != null)
      try {
        revokeUriPermission(
            shot, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      } catch (SecurityException ignored) {
      }
  }

  void discardShot() {
    if (shot == null) return;
    revokeShot();
    new File(getCacheDir(), shot.getLastPathSegment()).delete();
    shot = null;
  }

  void camera(int request) {
    discardShot();
    shot =
        Uri.parse(
            "content://" + getPackageName() + ".photo/shot" + java.util.UUID.randomUUID() + ".jpg");
    try {
      Intent cam =
          new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
              .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, shot)
              .addFlags(
                  Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      cam.setClipData(ClipData.newRawUri("photo", shot));
      startActivityForResult(cam, request);
    } catch (Exception e) {
      discardShot();
      status.setText("无法打开相机，请从相册选择");
    }
  }

  void pickMany(int request) {

    try {
      startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType("image/*")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
          72);
    } catch (Exception e) {
      status.setText("无法选择照片");
    }
  }

  void pick(String mime) {
    if (!busy)
      try {
        startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime),
            1);
      } catch (Exception e) {
        status.setText("未找到文件选择器");
      }
  }

  boolean safe(Uri u) {
    return u != null
        && "content".equals(u.getScheme())
        && u.getAuthority() != null
        && !u.getAuthority().isEmpty()
        && u.getAuthority().indexOf(64) < 0
        && !(getPackageName() + ".photo").equalsIgnoreCase(u.getAuthority());
  }

  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    try {
      receiveResult(code, result, data);
    } catch (RuntimeException e) {
      invalid();
    }
  }

  void receiveResult(int code, int result, Intent data) {
    if (code == 73 || code == 74) {
      revokeShot();
      if (result != RESULT_OK) {
        discardShot();
        return;
      }
      if (shot == null) {
        invalid();
        return;
      }
    }
    if (code == 82) {
      csBack(result, data);
      return;
    }
    if (result != RESULT_OK) {
      if (code == 72) Photos.modes.remove(this);
      return;
    }
    if (code == 81) {
      if (data != null && safe(data.getData()))
        new AlertDialog.Builder(this)
            .setTitle("将照片交给扫描全能王？")
            .setMessage("第三方应用将获得整张图片的读取权限。请确认图片不含需要保密的信息。")
            .setNegativeButton("取消", null)
            .setPositiveButton("继续", (d, i) -> csStart(data.getData()))
            .show();
      return;
    }
    if (code == 74) {
      if (shot != null) readExam(shot);
      return;
    }
    if (code == 75) {
      if (data != null && safe(data.getData())) readExam(data.getData());
      return;
    }
    if (code == 76) {
      if (data != null) writePdf(data.getData());
      return;
    }
    if (code == 73 && shot != null) {
      Photos.modes.put(this, "scan");
      Photos.selected(this, java.util.Collections.singletonList(shot));
      return;
    }
    if (data == null) return;
    if (code == 72) receiveClip(data);
    else route(data.getData());
  }

  void route(Uri u) {
    if (!safe(u)) {
      invalid();
      return;
    }
    if (busy) return;
    busy = true;
    worker.execute(
        () -> {
          String n = u.getLastPathSegment();
          String mime = "";
          try {
            mime = getContentResolver().getType(u);
            try (android.database.Cursor c =
                getContentResolver().query(u, new String[] {"_display_name"}, null, null, null)) {
              if (c != null && c.moveToFirst() && !c.isNull(0)) n = c.getString(0);
            }
          } catch (Exception ignored) {
          }
          final String name = n == null ? "" : n.toLowerCase(java.util.Locale.ROOT);
          final boolean doc =
              "text/plain".equals(mime)
                  || (mime != null
                      && mime.startsWith("application/vnd.openxmlformats-officedocument."));
          runOnUiThread(
              () -> {
                busy = false;
                if (isDestroyed() || isFinishing()) return;
                if (name.matches(".*[.](doc|xls|ppt)$"))
                  new AlertDialog.Builder(this)
                      .setMessage("旧版 Office 文件请先导出 PDF，再打开打印。")
                      .setPositiveButton("知道了", null)
                      .show();
                else if (doc || name.matches(".*[.](txt|docx|xlsx|pptx)$"))
                  Docs.open(this, u, name);
                else load(u);
              });
        });
  }

  void importPdf(File file) {
    runOnUiThread(
        () -> {
          if (isDestroyed() || isFinishing() || worker.isShutdown() || busy) {
            file.delete();
            return;
          }
          busy = true;
          if (source != null) source.delete();
          source = file;
          pdf = true;
          print.setVisibility(View.GONE);
          direct.setVisibility(View.GONE);
          export.setVisibility(View.GONE);
          nav.setVisibility(View.GONE);
          options.view.setVisibility(View.GONE);
          preview.setVisibility(View.GONE);
          worker.execute(
              () -> {
                try (PdfRenderer r = open(file)) {
                  total = r.getPageCount();
                  runOnUiThread(() -> show(0));
                } catch (Exception e) {
                  fail("无法预览排版结果");
                }
              });
        });
  }

  android.webkit.WebView browser;

  void web() {
    EditText input = new EditText(this);
    input.setHint("https://");
    input.setSingleLine(true);
    new AlertDialog.Builder(this)
        .setTitle("输入公开网页地址")
        .setView(input)
        .setPositiveButton(
            "预览",
            (d, i) -> {
              String link = input.getText().toString().trim();
              if (!link.contains("://")) link = "https://" + link;
              if (!link.startsWith("https://") || Uri.parse(link).getHost() == null) {
                status.setText(R.string.web_address);
                return;
              }
              try {
                if (browser != null) browser.destroy();
                else android.webkit.WebView.enableSlowWholeDocumentDraw();
                android.webkit.WebView w = new android.webkit.WebView(this);
                browser = w;
                w.getSettings().setAllowFileAccess(false);
                w.getSettings().setAllowContentAccess(false);
                w.setWebViewClient(
                    new android.webkit.WebViewClient() {
                      public boolean shouldOverrideUrlLoading(
                          android.webkit.WebView view, android.webkit.WebResourceRequest req) {
                        return !"https".equals(req.getUrl().getScheme());
                      }
                    });
                AlertDialog box =
                    new AlertDialog.Builder(this)
                        .setTitle("网页预览")
                        .setView(w)
                        .setPositiveButton("分页预览", null)
                        .setNeutralButton(
                            "系统打印",
                            (q, j) -> {
                              try {
                                ((PrintManager) getSystemService(PRINT_SERVICE))
                                    .print("网页", w.createPrintDocumentAdapter("网页"), null);
                              } catch (Exception e) {
                                status.setText("网页打印不可用");
                              }
                            })
                        .setNegativeButton("关闭", null)
                        .show();
                box.setOnDismissListener(
                    q -> {
                      if (w.getParent() instanceof ViewGroup)
                        ((ViewGroup) w.getParent()).removeView(w);
                    });
                box.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(
                        v -> {
                          WebPages.preview(this, w);
                          if (busy) box.dismiss();
                        });
                w.loadUrl(link);
              } catch (Exception e) {
                status.setText(R.string.web_required);
              }
            })
        .setNegativeButton("取消", null)
        .show();
  }

  void load(Uri uri) {
    if (isDestroyed() || isFinishing() || worker.isShutdown()) return;
    if (uri == null || !"content".equals(uri.getScheme()) || busy) return;
    busy = true;
    status.setText("正在读取文件…");
    preview.setVisibility(View.GONE);
    nav.setVisibility(View.GONE);
    options.view.setVisibility(View.GONE);
    print.setVisibility(View.GONE);
    direct.setVisibility(View.GONE);
    export.setVisibility(View.GONE);
    File old = source;
    worker.execute(
        () -> {
          if (old != null) old.delete();
          try {
            source = File.createTempFile("leaf", ".tmp", getCacheDir());
            try (InputStream in = getContentResolver().openInputStream(uri);
                OutputStream out = new FileOutputStream(source)) {
              byte[] buf = new byte[32768];
              int n, count = 0;
              while ((n = in.read(buf)) != -1) {
                count += n;
                if (count > 104857600) throw new IOException("size");
                out.write(buf, 0, n);
              }
            }
            try (DataInputStream in = new DataInputStream(new FileInputStream(source))) {
              pdf = in.readInt() == 0x25504446;
            }
            total = 1;
            if (pdf)
              try (PdfRenderer r = open(source)) {
                total = r.getPageCount();
              }
            runOnUiThread(() -> show(0));
          } catch (Exception e) {
            fail("size".equals(e.getMessage()) ? "文件超过 100 MB，请先压缩" : "无法打开，请选择未加密的 PDF 或普通图片");
          }
        });
  }

  void fail(String s) {
    runOnUiThread(
        () -> {
          busy = false;
          status.setText(s);
          print.setVisibility(View.GONE);
          direct.setVisibility(View.GONE);
          export.setVisibility(View.GONE);
        });
  }

  static PdfRenderer open(File f) throws IOException {
    return new PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY));
  }

  static Bitmap image(File f, int limit) throws IOException {
    return ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(f),
        (d, info, s) -> {
          d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
          double k = Math.min(1.0, (double) limit / Math.max(w, h));
          d.setTargetSize(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)));
        });
  }

  static Bitmap render(PdfRenderer r, int i, int size, boolean printing) {
    try (PdfRenderer.Page p = r.openPage(i)) {
      double k = (double) size / Math.max(p.getWidth(), p.getHeight());
      Bitmap bm =
          Bitmap.createBitmap(
              Math.max(1, (int) (p.getWidth() * k)),
              Math.max(1, (int) (p.getHeight() * k)),
              Bitmap.Config.ARGB_8888);
      bm.eraseColor(Color.WHITE);
      p.render(
          bm,
          null,
          null,
          printing
              ? PdfRenderer.Page.RENDER_MODE_FOR_PRINT
              : PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
      return bm;
    }
  }

  void show(int i) {
    if (isDestroyed() || isFinishing() || worker.isShutdown()) return;
    final File rendering = source;
    busy = true;
    nav.setVisibility(View.GONE);
    options.view.setVisibility(View.GONE);
    print.setVisibility(View.GONE);
    direct.setVisibility(View.GONE);
    export.setVisibility(View.GONE);
    worker.execute(
        () -> {
          try (PdfRenderer r = pdf ? open(source) : null) {
            Bitmap bm = pdf ? render(r, i, 1200, false) : image(source, 1200);
            runOnUiThread(
                () -> {
                  if (isDestroyed() || isFinishing() || rendering != source) {
                    bm.recycle();
                    return;
                  }
                  busy = false;
                  page = i;
                  preview.post(
                      () -> ((ScrollView) body.getParent()).smoothScrollTo(0, status.getTop()));
                  preview.setImageBitmap(bm);
                  preview.setVisibility(View.VISIBLE);
                  status.setText(
                      pdf
                          ? "PDF    ·    第 " + (i + 1) + " / " + total + " 页"
                          : "照片    ·    等比缩放，完整显示");
                  prev.setEnabled(i > 0);
                  next.setEnabled(i + 1 < total);
                  prev.setAlpha(i > 0 ? 1 : .4f);
                  next.setAlpha(i + 1 < total ? 1 : .4f);
                  nav.setVisibility(total > 1 ? View.VISIBLE : View.GONE);
                  options.bind(total, i, shownSource != source);
                  shownSource = source;
                  print.setVisibility(View.VISIBLE);
                  direct.setVisibility(View.VISIBLE);
                  export.setVisibility(pdf ? View.VISIBLE : View.GONE);
                });
          } catch (Exception e) {
            fail("预览失败，请换一个 PDF、JPG 或 PNG 文件");
          }
        });
  }

  void updatePrintOptions() {
    if (options == null || options.get() == null || direct == null) return;
    PrintPages p = options.get();
    String quality = Direct.label(getPreferences(0).getInt("directQuality", 3));
    String directText = "局域网直打 · " + quality + " · " + p.count + " 张";
    String systemText = "系统打印 · 共 " + p.count + " 页";
    direct.setText(directText);
    print.setText(systemText);
    if (p.total == 1)
      printHint.setText(p.copies > 1 ? "已按张数排好。系统打印请选择单面、全部页面、1 份。" : "点数字可直接输入张数。");
    else printHint.setText(R.string.page_hint);
  }

  @Override
  protected void onResume() {
    super.onResume();
    TransferService.observe(transfers);
  }

  @Override
  protected void onPause() {
    TransferService.detach(transfers);
    super.onPause();
  }

  void startPrint() {
    if (!currentPreview(shownSource)) return;
    try {
      PrintAttributes attr =
          new PrintAttributes.Builder()
              .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
              .setDuplexMode(PrintAttributes.DUPLEX_MODE_NONE)
              .build();
      ((PrintManager) getSystemService(PRINT_SERVICE))
          .print("小叶打印", new Job(source, pdf, options.get()), attr);
    } catch (Exception e) {
      status.setText("无法启动打印，请检查系统打印服务");
    }
  }

  protected void onDestroy() {
    if (flatbed != null) flatbed.close();
    if (browser != null) browser.destroy();
    if (!isChangingConfigurations()) discardShot();
    worker.execute(
        () -> {
          if (source != null) source.delete();
        });
    worker.shutdown();
    super.onDestroy();
  }

  class Job extends PrintDocumentAdapter {
    final File file;
    final boolean doc;
    final PrintPages pages;
    PrintAttributes attrs;

    Job(File f, boolean d, PrintPages selectedPages) {
      file = f;
      doc = d;
      pages = selectedPages;
    }

    public void onLayout(
        PrintAttributes old,
        PrintAttributes a,
        CancellationSignal c,
        LayoutResultCallback cb,
        Bundle extras) {
      attrs = a;
      if (c.isCanceled()) {
        cb.onLayoutCancelled();
        return;
      }
      cb.onLayoutFinished(
          new PrintDocumentInfo.Builder("小叶打印.pdf")
              .setPageCount(pages.count)
              .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
              .build(),
          !a.equals(old));
    }

    boolean selected(int i, PageRange[] ranges) {
      for (PageRange p : ranges) if (i >= p.getStart() && i <= p.getEnd()) return true;
      return false;
    }

    void writePages(PrintAttributes a, PageRange[] ranges, CancellationSignal c, OutputStream out)
        throws IOException {
      try (PdfRenderer r = doc ? open(file) : null) {
        PrintedPdfDocument result = new PrintedPdfDocument(Main.this, a);
        Bitmap cached = null;
        try {
          Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
          if (a.getColorMode() == PrintAttributes.COLOR_MODE_MONOCHROME) {
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(0);
            paint.setColorFilter(new ColorMatrixColorFilter(m));
          }
          for (int i = 0; i < pages.count && !c.isCanceled(); i++) {
            if (!selected(i, ranges)) continue;
            if (cached == null)
              cached = doc ? render(r, pages.sourcePage(i), 2480, true) : image(file, 3000);
            Bitmap bm = cached;
            PdfDocument.Page sheet = result.startPage(i);
            try {
              Rect box = sheet.getInfo().getContentRect();
              RectF target = new RectF(0, 0, box.width(), box.height());
              Matrix fit = new Matrix();
              fit.setRectToRect(
                  new RectF(0, 0, bm.getWidth(), bm.getHeight()), target, Matrix.ScaleToFit.CENTER);
              sheet.getCanvas().drawBitmap(bm, fit, paint);
            } finally {
              result.finishPage(sheet);
              if (pages.distinct > 1) {
                cached.recycle();
                cached = null;
              }
            }
          }
          if (!c.isCanceled()) result.writeTo(out);
        } finally {
          result.close();
          if (cached != null) cached.recycle();
        }
      }
    }

    public void onWrite(
        PageRange[] ranges,
        ParcelFileDescriptor dest,
        CancellationSignal c,
        WriteResultCallback cb) {
      if (worker.isShutdown() || isDestroyed() || isFinishing()) {
        try {
          dest.close();
        } catch (IOException ignored) {
        }
        cb.onWriteCancelled();
        return;
      }
      PrintAttributes a = attrs;
      worker.execute(
          () -> {
            try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(dest)) {
              writePages(a, ranges, c, out);
            } catch (Exception | OutOfMemoryError e) {
              if (c.isCanceled()) cb.onWriteCancelled();
              else cb.onWriteFailed("生成失败，请减少打印页数后重试");
              return;
            }
            if (c.isCanceled()) cb.onWriteCancelled();
            else cb.onWriteFinished(ranges);
          });
    }
  }
}
