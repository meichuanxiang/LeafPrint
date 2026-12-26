package io.github.meichuanxiang.leafprint;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import java.io.IOException;
import java.lang.ref.WeakReference;

/**
 * One explicitly requested job, independent of the preview Activity. Never resubmit after a
 * restart.
 */
public final class TransferService extends Service {
  private static final String CHANNEL = "transfers";
  private static final int NOTIFICATION = 73, FINISHED = 74;
  private static final Handler UI = new Handler(Looper.getMainLooper());
  private static WeakReference<TransferPanel> observer = new WeakReference<>(null);
  private static Work active;
  private static Result result;
  private static String message;
  private static int percent;
  private Work running;
  private long lastNotice;
  private PowerManager.WakeLock wake;

  static final class Result {
    final String message;
    final Bitmap image;
    final String text;

    Result(String message) {
      this(message, null, null);
    }

    Result(String message, Bitmap image, String text) {
      this.message = message;
      this.image = image;
      this.text = text;
    }
  }

  abstract static class Work {
    final String title;
    volatile boolean cancelled, committed;
    private long lastUpdate;
    private int lastAmount = -1;
    private TransferService owner;

    Work(String title) {
      this.title = title;
    }

    abstract Result execute(Context context) throws Exception;

    void dispose() {}

    void check() throws IOException {
      if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("任务已停止");
    }

    synchronized boolean cancel() {
      if (committed) return false;
      cancelled = true;
      return true;
    }

    final synchronized void irreversible() throws IOException {
      check();
      committed = true;
      UI.post(
          () -> {
            if (active == this) render();
          });
    }

    final void progress(String value, int amount) {
      long now = SystemClock.elapsedRealtime();
      if (amount == 0 && lastAmount == 0 && now - lastUpdate < 140) return;
      if (amount > 0 && amount < 100 && now - lastUpdate < 140) return;
      lastAmount = amount;
      lastUpdate = now;
      UI.post(
          () -> {
            if (active != this || cancelled) return;
            message = value;
            percent = amount;
            render();
            if (owner != null) owner.notifyProgress();
          });
    }
  }

  static void observe(TransferPanel panel) {
    observer = new WeakReference<>(panel);
    render();
  }

  static void detach(TransferPanel panel) {
    if (observer.get() == panel) observer.clear();
  }

  private static void render() {
    TransferPanel panel = observer.get();
    if (panel != null) panel.show(active, message, percent, result);
  }

  static boolean printing() {
    return active instanceof PrintTask;
  }

  static void reviewed(Context context, Bitmap page) {
    if (page != null && result != null && result.image == page) clear(context, result);
  }

  static void clear(Context context, Result expected) {
    if (expected == null || result != expected) return;
    result = null;
    context.getSystemService(NotificationManager.class).cancel(FINISHED);
    render();
  }

  static void cancel(Work expected) {
    if (active == expected && expected != null && expected.cancel()) {
      message = "正在取消准备…";
      percent = -1;
      render();
    }
  }

  static boolean submit(Main a, Work task) {
    if (active != null || (result != null && result.image != null)) {
      task.dispose();
      Docs.note(a, active != null ? "已有任务在进行，请稍后再提交" : "请先查看或关闭上次的识别结果");
      return false;
    }
    clear(a, result);
    active = task;
    message = "正在准备…";
    percent = -1;
    render();
    try {
      Context context = a.getApplicationContext();
      if (context.startForegroundService(new Intent(context, TransferService.class)) == null)
        throw new IllegalStateException();
      return true;
    } catch (RuntimeException ex) {
      active = null;
      task.dispose();
      result = new Result("无法启动后台任务，未发送。请在应用前台重试。");
      render();
      return false;
    }
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    if (running != null) return START_NOT_STICKY;
    Work task = active;
    if (task == null) {
      stopSelf(id);
      return START_NOT_STICKY;
    }
    running = task;
    task.owner = this;
    try {
      NotificationManager manager = getSystemService(NotificationManager.class);
      manager.createNotificationChannel(
          new NotificationChannel(CHANNEL, "打印与识别进度", NotificationManager.IMPORTANCE_LOW));
      manager.cancel(FINISHED);
      startForeground(NOTIFICATION, notification(false));
      wake =
          getSystemService(PowerManager.class)
              .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, getPackageName() + ":transfer");
      wake.acquire(30 * 60 * 1000L);
      new Thread(() -> runTask(task, id), "LeafPrint transfer").start();
    } catch (RuntimeException ex) {
      task.dispose();
      finishTask(task, id, new Result("后台服务暂不可用，未发送。请在应用前台重试。"));
    }
    return START_NOT_STICKY;
  }

  private void runTask(Work task, int id) {
    Result done;
    try {
      task.check();
      done = task.execute(getApplicationContext());
    } catch (Exception | OutOfMemoryError e) {
      String reason = e instanceof IOException ? e.getMessage() : null;
      done =
          new Result(
              task.cancelled && !task.committed
                  ? "已取消准备，未发送。"
                  : reason != null ? reason : "任务未完成，请核对设备状态后重试。");
    } finally {
      task.dispose();
    }
    Result deliver = done;
    UI.post(() -> finishTask(task, id, deliver));
  }

  private Notification notification(boolean finished) {
    Context context = getApplicationContext();
    Intent intent =
        new Intent(context, Main.class)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    PendingIntent show =
        PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    Notification.Builder b =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("小叶打印 · " + running.title)
            .setContentText(finished ? "任务已结束，点此查看结果" : message)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(show)
            .setOnlyAlertOnce(true)
            .setOngoing(!finished)
            .setAutoCancel(finished);
    if (!finished) {
      b.setProgress(100, Math.max(0, percent), percent < 0);
      if (Build.VERSION.SDK_INT >= 31)
        b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    }
    return b.build();
  }

  private void postNotice(int id, boolean done) {
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (!manager.areNotificationsEnabled()) return;
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
    try {
      manager.notify(id, notification(done));
    } catch (RuntimeException ignored) {
    }
  }

  private void notifyProgress() {
    long now = SystemClock.elapsedRealtime();
    if (now - lastNotice < 800 && percent != 100 && percent != -1) return;
    lastNotice = now;
    postNotice(NOTIFICATION, false);
  }

  private void releaseWake() {
    if (wake != null && wake.isHeld()) wake.release();
    wake = null;
  }

  private void finishTask(Work task, int id, Result done) {
    if (task != running) return;
    result = done;
    active = null;
    task.owner = null;
    releaseWake();
    stopForeground(STOP_FOREGROUND_REMOVE);
    if (observer.get() == null) postNotice(FINISHED, true);
    running = null;
    render();
    stopSelfResult(id);
  }

  @Override
  public void onTimeout(int id, int type) {
    abandon();
    stopSelf();
  }

  private void abandon() {
    releaseWake();
    if (running != null) {
      synchronized (running) {
        running.cancelled = true;
      }
      running.owner = null;
      result = new Result(running.committed ? "传输中断，结果未确认，请先检查打印队列或识别记录。" : "任务已停止，未发送。");
      running = null;
      active = null;
      render();
    }
  }

  @Override
  public void onDestroy() {
    abandon();
    super.onDestroy();
  }
}
