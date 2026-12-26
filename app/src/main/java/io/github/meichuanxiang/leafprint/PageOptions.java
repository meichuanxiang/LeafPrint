package io.github.meichuanxiang.leafprint;

import android.app.AlertDialog;
import android.text.*;
import android.view.*;
import android.widget.*;

/** Shared, per-document page and copy selection used in preview and direct print. */
final class PageOptions {
  final LinearLayout view;
  final SheetCount sheets;
  private final Main a;
  private final TextView summary;
  private final Button select;
  private final Runnable changed;
  private PrintPages plan;

  PageOptions(Main a, PrintPages initial, Runnable changed) {
    this.a = a;
    this.changed = changed;
    view = new LinearLayout(a);
    view.setOrientation(LinearLayout.VERTICAL);
    select = a.button(view, "", false, v -> choose());
    select.setLayoutParams(new LinearLayout.LayoutParams(-1, a.dp(48)));
    select.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    select.setPadding(a.dp(14), 0, a.dp(14), 0);
    select.setSingleLine();
    select.setEllipsize(TextUtils.TruncateAt.END);
    sheets = new SheetCount(a, 1, this::changeCopies);
    view.addView(sheets.view);
    summary = new TextView(a);
    summary.setTextSize(14);
    summary.setTextColor(a.green);
    summary.setPadding(a.dp(4), 0, a.dp(4), a.dp(6));
    view.addView(summary);
    if (initial == null) view.setVisibility(View.GONE);
    else apply(initial);
  }

  PrintPages get() {
    return plan;
  }

  void bind(int total, int current, boolean fresh) {
    if (fresh || plan == null || plan.total != total)
      apply(new PrintPages(total, current, PrintPages.Mode.ALL, "", 1));
    else apply(new PrintPages(total, current, plan.mode, plan.expression, plan.copies));
  }

  void apply(PrintPages value) {
    plan = value;
    boolean multi = plan.total > 1;
    view.setVisibility(View.VISIBLE);
    select.setVisibility(multi ? View.VISIBLE : View.GONE);
    summary.setVisibility(multi ? View.VISIBLE : View.GONE);
    String selection = "选择页码  ›  " + plan.label();
    select.setText(selection);
    select.setContentDescription(selection);
    sheets.type(multi);
    if (sheets.get() != plan.copies) sheets.set(plan.copies);
    summary.setText(plan.summary());
    if (changed != null) changed.run();
  }

  private void changeCopies() {
    if (plan == null || sheets.get() == plan.copies) return;
    try {
      apply(new PrintPages(plan.total, plan.current, plan.mode, plan.expression, sheets.get()));
    } catch (IllegalArgumentException ex) {
      sheets.set(plan.copies);
      Toast.makeText(a, ex.getMessage(), Toast.LENGTH_SHORT).show();
    }
  }

  private void choose() {
    java.io.File expectedSource = a.shownSource;
    LinearLayout content = new LinearLayout(a);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(a.dp(20), 0, a.dp(20), a.dp(6));
    ScrollView scroll = new ScrollView(a);
    scroll.addView(content);
    RadioGroup modes = new RadioGroup(a);
    content.addView(modes);
    String[] labels = {"全部页", "当前页（第 " + (plan.current + 1) + " 页）", "奇数页", "偶数页", "自定义页码"};
    for (String label : labels) {
      RadioButton b = new RadioButton(a);
      b.setId(View.generateViewId());
      b.setMinHeight(a.dp(44));
      b.setText(label);
      modes.addView(b);
    }
    modes.check(modes.getChildAt(plan.mode.ordinal()).getId());
    EditText pages = new EditText(a);
    pages.setHint("例如 1,3-5,8");
    pages.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    pages.setSingleLine();
    pages.setText(plan.expression);
    pages.setContentDescription("自定义页码，用逗号分隔");
    content.addView(pages);
    TextView hint = new TextView(a);
    hint.setText("按原页序打印，重复页码只算一次。");
    hint.setTextSize(13);
    content.addView(hint);
    TextView selected = new TextView(a);
    selected.setPadding(0, a.dp(8), 0, 0);
    selected.setTextSize(15);
    content.addView(selected);
    AlertDialog dialog =
        new AlertDialog.Builder(a)
            .setTitle("选择页码 · 共 " + plan.total + " 页")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", null)
            .create();
    dialog
        .getWindow()
        .setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dialog.setOnShowListener(
        d -> {
          Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
          PrintPages[] candidate = new PrintPages[1];
          Runnable refresh =
              () -> {
                try {
                  int index =
                      modes.indexOfChild(modes.findViewById(modes.getCheckedRadioButtonId()));
                  PrintPages.Mode mode = PrintPages.Mode.values()[index];
                  candidate[0] =
                      new PrintPages(
                          plan.total, plan.current, mode, pages.getText().toString(), plan.copies);
                  selected.setTextColor(a.green);
                  selected.setText(candidate[0].summary());
                } catch (IllegalArgumentException ex) {
                  candidate[0] = null;
                  selected.setTextColor(0xffb12b24);
                  selected.setText(ex.getMessage());
                }
                ok.setEnabled(candidate[0] != null);
              };
          int customId = modes.getChildAt(PrintPages.Mode.CUSTOM.ordinal()).getId();
          modes.setOnCheckedChangeListener(
              (g, id) -> {
                if (id == customId) pages.requestFocus();
                else pages.clearFocus();
                refresh.run();
              });
          pages.setOnClickListener(v -> modes.check(customId));
          pages.addTextChangedListener(
              new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                public void onTextChanged(CharSequence s, int start, int before, int count) {}

                public void afterTextChanged(Editable s) {
                  modes.check(customId);
                  refresh.run();
                }
              });
          ok.setOnClickListener(
              v -> {
                if (candidate[0] != null) {
                  if (a.currentPreview(expectedSource)) apply(candidate[0]);
                  dialog.dismiss();
                }
              });
          refresh.run();
        });
    dialog.show();
  }
}
