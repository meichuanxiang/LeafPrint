package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ArrayAdapter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Resolve local IPP or eSCL services. Picking an entry fills the address field. */
final class DeviceDiscovery implements NsdManager.DiscoveryListener {
  private final Main activity;
  private final NsdManager manager;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<>();
  private final Map<String, NsdServiceInfo> found = new LinkedHashMap<>();
  private final Map<String, String> addresses = new LinkedHashMap<>();
  private final ArrayAdapter<String> rows;
  private final AlertDialog dialog;
  private boolean active, resolving;
  private final boolean scan;
  private final String kind;

  static void show(Main a, boolean scan, Consumer<String> selected) {
    if (!a.isFinishing() && !a.isDestroyed()) new DeviceDiscovery(a, scan, selected).start();
  }

  private DeviceDiscovery(Main a, boolean scan, Consumer<String> selected) {
    this.scan = scan;
    kind = scan ? "扫描仪" : "打印机";
    activity = a;
    manager = a.getSystemService(NsdManager.class);
    rows = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1);
    dialog =
        new AlertDialog.Builder(a)
            .setTitle("正在查找" + kind + "…")
            .setAdapter(
                rows,
                (d, i) -> {
                  String address = addresses.get(rows.getItem(i));
                  if (alive() && address != null) selected.accept(address);
                })
            .setNegativeButton("返回", null)
            .create();
    dialog.setOnDismissListener(d -> stop());
  }

  private boolean alive() {
    return !activity.isFinishing() && !activity.isDestroyed();
  }

  private void start() {
    dialog.show();
    dialog
        .getWindow()
        .getDecorView()
        .addOnAttachStateChangeListener(
            new View.OnAttachStateChangeListener() {
              public void onViewAttachedToWindow(View v) {}

              public void onViewDetachedFromWindow(View v) {
                stop();
              }
            });
    try {
      manager.discoverServices(
          scan ? "_uscan._tcp." : "_ipp._tcp.", NsdManager.PROTOCOL_DNS_SD, this);
      active = true;
      ui.postDelayed(this::stop, 12000);
    } catch (RuntimeException e) {
      failed();
    }
  }

  private void stop() {
    if (!active) return;
    active = false;
    ui.removeCallbacksAndMessages(null);
    queue.clear();
    try {
      manager.stopServiceDiscovery(this);
    } catch (RuntimeException ignored) {
    }
    if (alive() && dialog.isShowing())
      dialog.setTitle(rows.isEmpty() ? "未找到" + kind + "，请确认同一 Wi-Fi 或手填 IP" : "选择" + kind);
  }

  private void failed() {
    stop();
    if (alive() && dialog.isShowing()) dialog.setTitle("无法搜索，请返回填写打印机 IP");
  }

  public void onDiscoveryStarted(String type) {}

  public void onDiscoveryStopped(String type) {}

  public void onStartDiscoveryFailed(String type, int error) {
    ui.post(this::failed);
  }

  public void onStopDiscoveryFailed(String type, int error) {}

  public void onServiceFound(NsdServiceInfo info) {
    ui.post(
        () -> {
          String name = info.getServiceName();
          if (!active || name == null || found.containsKey(name) || found.size() >= 32) return;
          found.put(name, info);
          queue.add(info);
          resolveNext();
        });
  }

  public void onServiceLost(NsdServiceInfo info) {
    ui.post(
        () -> {
          if (!active) return;
          String name = info.getServiceName();
          if (!found.containsKey(name)) return;
          queue.remove(found.remove(name));
          for (int i = rows.getCount() - 1; i >= 0; i--) {
            String label = rows.getItem(i);
            if (label.startsWith(clean(name) + "\n")) {
              addresses.remove(label);
              rows.remove(label);
            }
          }
        });
  }

  private void resolveNext() {
    if (!active || resolving || queue.isEmpty()) return;
    NsdServiceInfo info = queue.remove();
    resolving = true;
    try {
      manager.resolveService(
          info,
          new NsdManager.ResolveListener() {
            public void onResolveFailed(NsdServiceInfo s, int error) {
              ui.post(() -> finish(info, null));
            }

            public void onServiceResolved(NsdServiceInfo s) {
              ui.post(() -> finish(info, s));
            }
          });
    } catch (RuntimeException e) {
      finish(info, null);
    }
  }

  private static String clean(String s) {
    return s.replaceAll("[\\p{Cc}\\p{Cf}]", " ");
  }

  private void finish(NsdServiceInfo info, NsdServiceInfo s) {
    resolving = false;
    if (!active || !alive()) return;
    String name = info.getServiceName();
    if (found.get(name) == info && s != null && s.getPort() > 0 && s.getPort() <= 65535) {
      if (scan || s.getPort() == 631) {
        Iterable<InetAddress> hosts =
            Build.VERSION.SDK_INT >= 34
                ? s.getHostAddresses()
                : Collections.singletonList(s.getHost());
        for (InetAddress ip : hosts) {
          if (!(ip instanceof Inet4Address) || !ip.isSiteLocalAddress()) continue;
          String endpoint = ip.getHostAddress() + (scan ? ":" + s.getPort() : "");
          String label = clean(name) + "\n" + endpoint;
          if (addresses.put(label, endpoint) == null) rows.add(label);
          break;
        }
      }
    }
    resolveNext();
  }
}
