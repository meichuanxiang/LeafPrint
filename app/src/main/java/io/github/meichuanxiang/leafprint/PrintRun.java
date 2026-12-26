package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.io.*;

final class PrintRun {
  final Main a;
  final boolean send;
  final File expectedSource;
  final String expectedId;
  final EditText ip;
  final RadioGroup mode;
  final CheckBox mono;
  PageOptions options;

  PrintRun(Main a, boolean send) {
    this.a = a;
    this.send = send;
    expectedSource = a.shownSource;
    expectedId = DeviceBinding.id(a);
    ip = new EditText(a);
    mode = new RadioGroup(a);
    mono = new CheckBox(a);
  }

  void dialog() {
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(a.dp(18), 0, a.dp(18), 0);
    if (send) {
      options = new PageOptions(a, a.options.get(), null);
      box.addView(options.view);
    }
    int stored = a.getPreferences(0).getInt("directQuality", 3);
    String[] hints = {
      "快速草稿    文字优先 · 150 dpi 采样", "标准    文档与表格 · 300 dpi", "高清    精细图像 · 600 dpi", "跟随打印机默认质量"
    };
    box.addView(mode);
    for (int i = 0; i < hints.length; i++) {
      RadioButton r = new RadioButton(a);
      r.setId(View.generateViewId());
      r.setText(hints[i]);
      mode.addView(r);
    }
    mode.check(mode.getChildAt(stored >= 3 && stored <= 5 ? stored - 3 : 3).getId());
    mono.setText("黑白打印");
    mono.setChecked(a.getPreferences(0).getBoolean("directMono", stored == 3));
    box.addView(mono);
    mode.setOnCheckedChangeListener((g, id) -> mono.setChecked(id == g.getChildAt(0).getId()));
    TextView note = new TextView(a);
    note.setText("A4 普通纸 · 单面 · 局域网明文直打\n草稿按 300 dpi 输出，细线和浅色可能变淡。切换档位后可调整黑白。");
    box.addView(note);
    ip.setHint("打印机 IPv4 地址");
    ip.setSingleLine();
    ip.setText(a.getPreferences(0).getString("host", ""));
    box.addView(ip);
    ScrollView sc = new ScrollView(a);
    sc.addView(box);
    AlertDialog.Builder b =
        new AlertDialog.Builder(a)
            .setTitle("局域网 · 文档直打")
            .setView(sc)
            .setNegativeButton("取消", null)
            .setPositiveButton(send ? "下一步" : "保存并检测", (d, i) -> start(false));
    if (send) b.setNeutralButton("只验证", (d, i) -> start(true));
    b.show();
  }

  void start(boolean dry) {
    if (send && !a.currentPreview(expectedSource)) return;
    String host = ip.getText().toString().trim();
    int idx = mode.indexOfChild(mode.findViewById(mode.getCheckedRadioButtonId()));
    int quality = idx == 3 ? 0 : idx + 3;
    boolean gray = mono.isChecked();
    PrintPages pages = send ? options.get() : null;
    if (send && !dry) {
      String selection = pages.total == 1 ? (a.pdf ? "单页 PDF" : "同一张照片") : pages.label();
      new AlertDialog.Builder(a)
          .setTitle("确认打印 " + pages.count + " 张？")
          .setMessage(
              selection
                  + "\n"
                  + pages.summary()
                  + "\nA4 单面 · "
                  + Direct.label(quality)
                  + (gray ? " · 黑白" : " · 彩色")
                  + "\n请核对总张数，确认后可切到后台。")
          .setPositiveButton("确认打印", (d, i) -> run(host, quality, gray, pages, false))
          .setNegativeButton("取消", null)
          .show();
    } else run(host, quality, gray, pages, true);
  }

  void run(String host, int quality, boolean gray, PrintPages pages, boolean dry) {
    if (a.isFinishing() || a.isDestroyed() || (send && !a.currentPreview(expectedSource)) || a.busy)
      return;
    try {
      if (expectedId == null || !expectedId.equals(DeviceBinding.id(a))) {
        Docs.note(a, "打印机绑定已变更，请重新确认");
        return;
      }
      if (TransferService.submit(a, new PrintTask(a, host, quality, gray, pages, dry))
          && pages != null) a.options.apply(pages);
    } catch (IOException ex) {
      Docs.note(a, "文件已失效，请重新打开");
    }
  }
}
