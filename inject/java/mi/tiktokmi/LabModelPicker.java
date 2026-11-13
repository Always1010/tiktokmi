package mi.tiktokmi;

import android.app.Activity;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Changing a choice edits the settings draft; its owner decides when to save it. */
final class LabModelPicker {
    private final Activity activity;
    private final LinearLayout root;
    private final EditText custom;
    private int selected;

    LabModelPicker(Activity activity, String current) {
        this.activity = activity;
        String model = LabModels.configured(current);
        selected = LabModels.indexOf(model);
        root = LabUi.column(activity);
        custom = LabUi.field(activity, "模型 ID", false);
        custom.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        custom.setContentDescription("自定义解读模型 ID");
        custom.setText(selected < 0 ? model : "");
        custom.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        render();
    }

    View view() { return root; }
    String selectedModel() { return selected < 0 ? custom.getText().toString().trim() : LabModels.id(selected); }

    private void render() {
        root.removeAllViews();
        root.addView(LabUi.item(activity, "article", "解读模型",
            selected < 0 ? "自定义模型" : LabModels.label(selected), false, this::choose));
        custom.setVisibility(selected < 0 ? View.VISIBLE : View.GONE);
        root.addView(custom);
    }
    private void choose() {
        String[] choices = new String[LabModels.count() + 1];
        for (int i = 0; i < LabModels.count(); i++) choices[i] = LabModels.label(i);
        choices[LabModels.count()] = "自定义模型";
        LabUi.dialog(activity, "解读模型").setSingleChoiceItems(choices,
            selected < 0 ? LabModels.count() : selected, (dialog, which) -> {
                selected = which == LabModels.count() ? -1 : which;
                custom.setError(null); render(); dialog.dismiss();
                if (selected < 0) custom.requestFocus();
            }).setNegativeButton("取消", null).show();
    }
}
