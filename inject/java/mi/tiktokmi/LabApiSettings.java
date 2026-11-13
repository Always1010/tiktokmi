package mi.tiktokmi;

import android.app.Activity;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Explicit local credential management. Saving never claims a successful network test. */
final class LabApiSettings {
    interface Active { boolean getAsBoolean(); }
    interface Edit { void accept(String id); }
    private final Activity activity;
    private final String owner;
    private final Active active;
    private final Runnable saved;
    private final Edit edit;
    private final LinearLayout content;
    private EditText name, secret;
    private String originalName = "";
    private boolean saving, loaded;
    private android.app.AlertDialog dialog;

    LabApiSettings(Activity activity, LinearLayout parent, boolean editing, String id,
                   Active active, Runnable saved, Edit edit) {
        this.activity = activity; this.owner = LabPlayback.scope(); this.active = active;
        this.saved = saved; this.edit = edit;
        ScrollView scroll = new ScrollView(activity);
        content = LabUi.column(activity);
        int gap = LabUi.dp(activity, 20); content.setPadding(gap, gap, gap, gap);
        scroll.addView(content); parent.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        if (editing) buildEditor(id); else buildList();
    }
    private TextView hint(String value) {
        TextView view = LabUi.text(activity, value, 12, LabUi.MUTED);
        int gap = LabUi.dp(activity, 10); view.setPadding(0, gap, 0, gap); return view;
    }
    private boolean current() { return active.getAsBoolean() && owner.equals(LabPlayback.scope()); }
    private void buildList() {
        content.addView(LabUi.text(activity, "API 管理", 20, LabUi.INK));
        content.addView(hint("密钥仅加密保存在本机。保存状态与连接状态分别显示。"));
        content.addView(LabUi.item(activity, "add", "添加 API", "OpenAI 官方 API", false, () -> { if (current() && !saving) edit.accept(""); }));
        TextView state = hint("正在读取配置…"); content.addView(state);
        if (!Lab.enqueue(() -> {
            try {
                LabConfig.Profiles profiles = LabConfig.profiles(activity.getApplicationContext());
                Lab.MAIN.post(() -> {
                    if (!current()) return;
                    state.setText(profiles.entries.isEmpty() ? "还没有保存的 API\n添加 API Key 后，可生成字幕、总结和追问。" : profiles.entries.size() + " 个已保存 · 当前：" + profiles.selectedName());
                    for (LabConfig.Profile profile : profiles.entries) addCard(profile, profile.id.equals(profiles.active));
                });
            } catch (Exception e) { Lab.MAIN.post(() -> { if (current()) showRecovery(state); }); }
        })) state.setText("后台任务较多，请返回后重试");
    }
    private void showRecovery(TextView state) {
        state.setText("无法读取配置，请解锁设备后重试。若密钥已损坏，可清除全部 API 配置后重新添加。");
        content.addView(LabUi.item(activity, "delete", "清除全部 API 配置", "字幕、总结和资料会保留", false, () -> {
            if (!current()) return;
            dismiss(); dialog = LabUi.dialog(activity, "清除全部 API 配置？")
                .setMessage("全部已保存的 API Key 将永久删除。请确认你已另外保留密钥；此操作无法撤销。字幕、总结和资料不会删除。")
                .setPositiveButton("清除", (d, which) -> { if (current()) mutate(state, () -> LabConfig.resetProfiles(activity.getApplicationContext())); })
                .setNegativeButton("取消", null).create(); dialog.show();
        }));
    }
    private void addCard(LabConfig.Profile profile, boolean selected) {
        final String id = profile.id, title = profile.name;
        LinearLayout card = LabUi.column(activity);
        int pad = LabUi.dp(activity, 16); card.setPadding(pad, pad, pad, pad);
        card.setBackground(LabUi.touch(activity, LabUi.surface(activity), 16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.setMargins(0, LabUi.dp(activity, 12), 0, 0); content.addView(card, params);
        card.addView(LabUi.text(activity, profile.name + (selected ? " · 当前选用" : ""), 16, LabUi.INK));
        card.addView(hint("OpenAI · " + profile.mask + "\n已加密保存 · 未测试连接"));
        LinearLayout actions = LabUi.row(activity); card.addView(actions);
        actions.addView(LabUi.icon(activity, "edit", "编辑 API", () -> { if (current() && !saving) edit.accept(id); }));
        if (!selected) actions.addView(LabUi.button(activity, "设为当前", () -> mutate(actions, () -> LabConfig.selectProfile(activity.getApplicationContext(), id))));
        actions.addView(LabUi.icon(activity, "delete", "删除 API", () -> {
            if (!current() || saving) return;
            dismiss(); dialog = LabUi.dialog(activity, "删除「" + title + "」？")
                .setMessage(selected ? "删除后不再选用任何 API。已有任务继续使用发起时的配置，字幕和资料会保留。" : "字幕、解读和资料会保留。")
                .setPositiveButton("删除", (d, which) -> { if (current()) mutate(actions, () -> LabConfig.deleteProfile(activity.getApplicationContext(), id)); })
                .setNegativeButton("取消", null).create(); dialog.show();
        }));
    }
    private void mutate(View actions, Runnable mutation) {
        if (saving || !current()) return;
        saving = true; actions.setEnabled(false);
        if (!Lab.enqueue(() -> {
            String failure = null;
            try { if (!owner.equals(LabPlayback.scope())) throw new IllegalStateException(); mutation.run(); }
            catch (Exception e) { failure = "无法保存修改，请解锁设备并检查存储空间后重试"; }
            final String message = failure;
            Lab.MAIN.post(() -> {
                if (!current()) return;
                saving = false; actions.setEnabled(true);
                if (message == null) { content.removeAllViews(); buildList(); }
                else LabUi.notice(activity, message);
            });
        })) { saving = false; actions.setEnabled(true); LabUi.notice(activity, "后台任务较多，请稍后重试"); }
    }
    private void buildEditor(String id) {
        content.addView(hint(id.isEmpty() ? "添加 OpenAI API 配置" : "编辑 OpenAI API 配置"));
        name = LabUi.field(activity, "配置名称", true); name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)}); content.addView(name);
        secret = LabUi.field(activity, id.isEmpty() ? "API Key" : "填写新 API Key；留空保留现有密钥", false);
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        secret.setSaveEnabled(false); secret.setSaveFromParentEnabled(false); secret.setFreezesText(false);
        secret.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16000)});
        name.setSaveEnabled(false); name.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            secret.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            secret.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        content.addView(secret);
        content.addView(hint("密钥加密保存在本机，不参与系统备份。此配置共用于字幕翻译、总结和追问；模型在模型设置中选择。"));
        TextView status = hint(""); content.addView(status);
        Button save = new Button(activity); save.setText("保存 API"); save.setTextColor(LabUi.ink(activity)); content.addView(save);
        save.setOnClickListener(v -> save(id, save, status));
        loaded = id.isEmpty(); name.setEnabled(loaded); secret.setEnabled(loaded); save.setEnabled(loaded);
        if (!id.isEmpty() && !Lab.enqueue(() -> {
            try {
                LabConfig.Profiles profiles = LabConfig.profiles(activity.getApplicationContext());
                String title = null;
                for (LabConfig.Profile profile : profiles.entries) if (profile.id.equals(id)) title = profile.name;
                final String value = title;
                Lab.MAIN.post(() -> {
                    if (!current()) return;
                    if (value == null) { status.setText("此 API 已删除，请返回列表"); return; }
                    originalName = value; name.setText(value); loaded = true;
                    name.setEnabled(true); secret.setEnabled(true); save.setEnabled(true);
                });
            } catch (Exception e) { Lab.MAIN.post(() -> { if (current()) status.setText("无法读取配置，请返回重试；原有密钥已保留"); }); }
        })) status.setText("后台任务较多，请返回重试");
    }
    private void save(String id, Button button, TextView status) {
        if (saving || !loaded || !current()) return;
        String title = name.getText().toString().trim(), value = secret.getText().toString().trim();
        if (title.isEmpty()) { status.setText("请填写配置名称"); return; }
        if (id.isEmpty() && value.isEmpty()) { status.setText("请填写 API Key"); return; }
        saving = true; button.setEnabled(false); name.setEnabled(false); secret.setEnabled(false); status.setText("正在加密保存…");
        if (!Lab.enqueue(() -> {
            String failure = null;
            try {
                if (!owner.equals(LabPlayback.scope())) throw new IllegalStateException();
                LabConfig.saveProfile(activity.getApplicationContext(), id, title, value);
            } catch (LabConfig.KeyStorageException e) { failure = e.getMessage(); }
            catch (Exception e) { failure = "未能保存，请稍后重试"; }
            final String message = failure;
            Lab.MAIN.post(() -> {
                if (!current()) return;
                saving = false; button.setEnabled(true); name.setEnabled(true); secret.setEnabled(true);
                if (message == null) {
                    secret.setText(""); originalName = title; status.setText("已加密保存 · 未测试连接");
                    LabUi.notice(activity, "API 已加密保存"); saved.run();
                } else status.setText(message);
            });
        })) { saving = false; button.setEnabled(true); name.setEnabled(true); secret.setEnabled(true); status.setText("后台任务较多，请稍后重试；本次操作未执行"); }
    }
    boolean confirmLeave(Runnable leave) {
        if (saving) { LabUi.notice(activity, "正在保存，请稍候"); return true; }
        if (name == null || !loaded || (originalName.equals(name.getText().toString()) && secret.getText().length() == 0)) return false;
        dismiss(); dialog = LabUi.dialog(activity, "放弃未保存的修改？").setPositiveButton("放弃", (d, which) -> { if (current()) { clearSecret(); leave.run(); } }).setNegativeButton("继续编辑", null).create(); dialog.show();
        return true;
    }
    void dismiss() { if (dialog != null) { dialog.dismiss(); dialog = null; } }
    void clearSecret() { if (secret != null) secret.setText(""); }
}
