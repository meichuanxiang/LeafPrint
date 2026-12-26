package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import android.widget.LinearLayout.LayoutParams;

/** A bounded count for this preview only. Input is committed only after validation. */
final class SheetCount {
  final LinearLayout view;
  private final Main a;
  private final Button less, number, more;
  private final Runnable onChange;
  private final TextView title;
  private String unit = "张";
  private int value;

  SheetCount(Main a, int initial, Runnable onChange) {
    view = new LinearLayout(a);
    this.a = a;
    this.onChange = onChange;
    view.setGravity(Gravity.CENTER_VERTICAL);
    title = new TextView(a);
    title.setText("打印张数");
    title.setTextSize(16);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setTextColor(a.ink);
    view.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
    less = control("−", "减少一张", 48, v -> set(value - 1));
    number = control("", "输入打印张数", 76, v -> edit());
    more = control("+", "增加一张", 48, v -> set(value + 1));
    number.setTextSize(17);
    number.setTypeface(Typeface.DEFAULT_BOLD);
    set(initial);
  }

  private Button control(
      String text, String description, int width, View.OnClickListener listener) {
    Button b = a.button(view, text, false, listener);
    b.setContentDescription(description);
    b.setPadding(0, 0, 0, 0);
    b.setTextSize(22);
    LayoutParams lp = (LayoutParams) b.getLayoutParams();
    lp.weight = 0;
    lp.width = a.dp(width);
    lp.height = a.dp(48);
    return b;
  }

  void type(boolean multi) {
    unit = multi ? "份" : "张";
    title.setText(multi ? "打印份数" : "打印张数");
    less.setContentDescription("减少一" + unit);
    more.setContentDescription("增加一" + unit);
    display();
  }

  private void display() {
    String text = value + " " + unit;
    number.setText(text);
    number.setContentDescription("打印 " + text + "，点按输入" + unit + "数");
  }

  int get() {
    return value;
  }

  void set(int n) {
    if (n < 1 || n > PrintPages.MAX_SHEETS) return;
    boolean initial = value == 0;
    value = n;
    display();
    less.setEnabled(n > 1);
    more.setEnabled(n < PrintPages.MAX_SHEETS);
    less.setAlpha(less.isEnabled() ? 1 : .35f);
    more.setAlpha(more.isEnabled() ? 1 : .35f);
    if (!initial && onChange != null) onChange.run();
  }

  private void edit() {
    java.io.File expectedSource = a.shownSource;
    EditText input = new EditText(a);
    input.setInputType(InputType.TYPE_CLASS_NUMBER);
    input.setSingleLine();
    input.setImeOptions(EditorInfo.IME_ACTION_DONE);
    input.setText(String.valueOf(value));
    input.setSelectAllOnFocus(true);
    input.setGravity(Gravity.CENTER);
    input.setTextSize(24);
    AlertDialog dialog =
        new AlertDialog.Builder(a)
            .setTitle("打印" + unit + "数（1～" + PrintPages.MAX_SHEETS + "）")
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", null)
            .create();
    dialog.setOnShowListener(
        d -> {
          Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
          ok.setOnClickListener(
              v -> {
                int n;
                try {
                  n = Integer.parseInt(input.getText().toString().trim());
                } catch (NumberFormatException e) {
                  n = 0;
                }
                if (n < 1 || n > PrintPages.MAX_SHEETS) {
                  input.setError("请输入 1～" + PrintPages.MAX_SHEETS + " 的整数");
                  input.selectAll();
                  return;
                }
                if (a.currentPreview(expectedSource)) set(n);
                dialog.dismiss();
              });
          input.setOnEditorActionListener(
              (v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                ok.performClick();
                return true;
              });
          input.requestFocus();
          input.selectAll();
        });
    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    dialog.show();
  }
}
