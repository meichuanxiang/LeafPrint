package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.Build;
import android.view.*;
import android.widget.*;

/** Non-modal progress. Switching apps does not own or cancel a transfer. */
final class TransferPanel {
  final LinearLayout view;
  private final Main a;
  private final TextView title, detail;
  private final ProgressBar progress;
  private final Button left, right, notices;
  private TransferService.Work work;
  private TransferService.Result result;

  TransferPanel(Main a) {
    this.a = a;
    view = new LinearLayout(a);
    view.setOrientation(LinearLayout.VERTICAL);
    view.setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(5));
    view.setBackgroundColor(0xffffffff);
    view.setElevation(a.dp(6));
    title = new TextView(a);
    title.setTextSize(16);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setTextColor(a.ink);
    view.addView(title);
    detail = new TextView(a);
    detail.setTextSize(14);
    detail.setTextColor(a.green);
    detail.setMaxLines(2);
    detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
    view.addView(detail);
    progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(100);
    view.addView(progress, -1, a.dp(12));
    LinearLayout row = new LinearLayout(a);
    view.addView(row);
    notices = a.button(row, "开启通知", false, v -> enableNotifications());
    left =
        a.button(
            row,
            "取消准备",
            false,
            v -> {
              if (work != null) TransferService.cancel(work);
              else if (result != null && result.image != null) {
                TransferService.Result old = result;
                new AlertDialog.Builder(a)
                    .setTitle("丢弃未保存的识别结果？")
                    .setPositiveButton("丢弃", (d, i) -> TransferService.clear(a, old))
                    .setNegativeButton("返回", null)
                    .show();
              } else TransferService.clear(a, result);
            });
    right =
        a.button(
            row,
            "后台运行",
            true,
            v -> {
              if (work != null) a.moveTaskToBack(true);
              else if (result != null) showResult();
            });
    for (Button b : new Button[] {notices, left, right}) {
      b.setPadding(0, 0, 0, 0);
      b.setTextSize(14);
      b.getLayoutParams().height = a.dp(48);
    }
    view.setVisibility(View.GONE);
  }

  private void enableNotifications() {
    if (Build.VERSION.SDK_INT >= 33
        && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      a.requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 91);
    } else {
      try {
        a.startActivity(
            new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
      } catch (Exception e) {
        Docs.note(a, "请在系统设置中允许小叶打印发送通知");
      }
    }
  }

  private void showResult() {
    TransferService.Result done = result;
    if (done.image != null) {
      if (a.busy) {
        Docs.note(a, "请等待当前文件打开后再查看");
        return;
      }
      Docs.review(a, done.text, done.image);
    } else
      new AlertDialog.Builder(a)
          .setTitle("任务结果")
          .setMessage(done.message)
          .setPositiveButton("知道了", (d, i) -> TransferService.clear(a, done))
          .show();
  }

  void show(
      TransferService.Work task, String message, int amount, TransferService.Result finished) {
    work = task;
    result = finished;
    if (work == null && finished == null) {
      view.setVisibility(View.GONE);
      return;
    }
    view.setVisibility(View.VISIBLE);
    if (task != null) {
      title.setText(amount < 0 ? task.title : task.title + "   " + amount + "%");
      detail.setText(message);
      progress.setVisibility(View.VISIBLE);
      progress.setIndeterminate(amount < 0);
      if (amount >= 0) progress.setProgress(amount);
      notices.setVisibility(
          a.getSystemService(NotificationManager.class).areNotificationsEnabled()
              ? View.GONE
              : View.VISIBLE);
      left.setVisibility(task.committed ? View.GONE : View.VISIBLE);
      left.setEnabled(!task.cancelled);
      left.setText("取消准备");
      right.setText("后台运行");
    } else {
      title.setText(finished.image == null ? "任务结果" : "试卷识别");
      detail.setText(finished.message);
      progress.setVisibility(View.GONE);
      notices.setVisibility(View.GONE);
      left.setEnabled(true);
      left.setVisibility(View.VISIBLE);
      left.setText("关闭");
      right.setText(finished.image == null ? "查看详情" : "核对结果");
      a.updatePrintOptions();
    }
  }
}
