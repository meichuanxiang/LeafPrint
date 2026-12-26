package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.Map;

/** Trust a physical printer after a local confirmation. Addresses are only hints. */
final class DeviceBinding {
  private static final String ID = "boundDevice", MODEL = "boundModel";

  static String id(Main a) {
    return a.getPreferences(0).getString(ID, null);
  }

  static boolean canChange(Main a) {
    if (!TransferService.printing()) return true;
    Docs.note(a, "请等待当前打印任务结束，或先取消准备");
    return false;
  }

  static void manage(Main a) {
    if (!a.busy && canChange(a)) setup(a, () -> {});
  }

  static void require(Main a, Runnable ready) {
    if (a.busy) return;
    if (id(a) == null) setup(a, ready);
    else ready.run();
  }

  static void setup(Main a, Runnable ready) {
    SharedPreferences prefs = a.getPreferences(0);
    String bound = id(a);
    LinearLayout box = new LinearLayout(a);
    box.setPadding(a.dp(20), 0, a.dp(20), 0);
    box.setOrientation(LinearLayout.VERTICAL);
    EditText host = new EditText(a);
    host.setSingleLine(true);
    host.setHint("局域网 IPv4 地址");
    host.setText(prefs.getString("host", ""));
    box.addView(host);
    Button find = new Button(a);
    find.setText(R.string.find_printer);
    find.setOnClickListener(v -> DeviceDiscovery.show(a, false, host::setText));
    box.addView(find);
    String msg =
        bound == null
            ? "局域网直打和平板扫描需要先绑定。系统打印可直接使用。"
            : "当前设备：" + prefs.getString(MODEL, "打印机") + " · " + tail(bound);
    AlertDialog.Builder dialog =
        new AlertDialog.Builder(a)
            .setTitle("打印机绑定")
            .setMessage(msg + "\n仅在可信 Wi-Fi 下使用。检测只读取设备信息。")
            .setView(box)
            .setNegativeButton("取消", null)
            .setPositiveButton("检测设备", (d, i) -> probe(a, host.getText().toString().trim(), ready));
    if (bound != null)
      dialog.setNeutralButton(
          "解除绑定",
          (d, i) -> {
            if (!canChange(a)) return;
            prefs.edit().remove(ID).remove(MODEL).remove("host").remove("scanner").apply();
            Toast.makeText(a, "已解除绑定", Toast.LENGTH_SHORT).show();
          });
    dialog.show();
  }

  static String tail(String uuid) {
    return uuid.substring(Math.max(0, uuid.length() - 8));
  }

  static void probe(Main a, String host, Runnable ready) {
    if (a.busy) return;
    a.busy = true;
    AlertDialog wait =
        new AlertDialog.Builder(a).setMessage("正在读取打印机标识…").setCancelable(false).show();
    a.worker.execute(
        () -> {
          try {
            Map<String, String> info = Direct.identify(host);
            String uuid = Direct.identity(info);
            String model =
                info.getOrDefault("printer-make-and-model", "IPP 打印机")
                    .replaceAll("[\\p{Cc}\\p{Cf}]", " ")
                    .trim();
            String name = model.substring(0, Math.min(100, model.length()));
            a.runOnUiThread(
                () -> {
                  a.busy = false;
                  if (a.isFinishing() || a.isDestroyed()) return;
                  wait.dismiss();
                  boolean replace = id(a) != null && !uuid.equals(id(a));
                  new AlertDialog.Builder(a)
                      .setTitle(replace ? "更换已绑定的打印机？" : "绑定此设备？")
                      .setMessage(
                          name
                              + "\n"
                              + host
                              + "\n设备标识末八位："
                              + tail(uuid)
                              + "\n\n请对照设备信息。局域网传输未加密，绑定仅用于防止误投。")
                      .setNegativeButton("取消", null)
                      .setPositiveButton(
                          replace ? "确认更换" : "确认绑定",
                          (d, i) -> {
                            if (!canChange(a)) return;
                            a.getPreferences(0)
                                .edit()
                                .putString(ID, uuid)
                                .putString(MODEL, name)
                                .putString("host", host)
                                .remove("scanner")
                                .apply();
                            Toast.makeText(a, "已绑定 " + name, Toast.LENGTH_SHORT).show();
                            ready.run();
                          })
                      .show();
                });
          } catch (Exception e) {
            a.runOnUiThread(
                () -> {
                  a.busy = false;
                  if (a.isFinishing() || a.isDestroyed()) return;
                  wait.dismiss();
                  new AlertDialog.Builder(a)
                      .setTitle("无法绑定")
                      .setMessage(
                          "请确认设备支持 IPP 631 端口，并连接同一 Wi-Fi。也可以使用系统打印。\n"
                              + (e.getMessage() == null ? "" : e.getMessage()))
                      .setPositiveButton("重新选择", (d, i) -> setup(a, ready))
                      .setNegativeButton("关闭", null)
                      .show();
                });
          }
        });
  }
}
