package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.List;

final class LabAiSettings {
    interface Active { boolean get(); }
    private final Activity activity;
    private final Active active;
    private final String owner;
    private final boolean promptsPage;
    private final LinearLayout content;
    private final EditText[] promptFields = new EditText[5];
    private final String[] promptTitles = {"业务 Instructions", "纯字幕总结", "附图总结", "追问额外要求", "字幕翻译风格"};
    private LabAiConfig.Snapshot original;
    private OptionsEditor general, translation, summary, question;
    private TextView status;
    private String baseline = "";
    private boolean saving, loaded;
    private AlertDialog dialog;

    LabAiSettings(Activity activity, LinearLayout parent, boolean promptsPage, Active active) {
        this.activity = activity; this.promptsPage = promptsPage; this.active = active;
        owner = LabPlayback.scope();
        ScrollView scroll = new ScrollView(activity);
        content = LabUi.column(activity);
        int pad = LabUi.dp(activity, 20); content.setPadding(pad, pad, pad, pad);
        scroll.addView(content); parent.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        status = hint("正在读取设置…"); content.addView(status);
        if (!Lab.enqueue(() -> {
            LabAiConfig.Snapshot value = null;
            try { if (owner.equals(LabPlayback.scope())) value = LabAiConfig.load(activity.getApplicationContext()); }
            catch (Exception ignored) { }
            final LabAiConfig.Snapshot result = value;
            Lab.MAIN.post(() -> {
                if (!current()) return;
                if (result == null) { status.setText("无法读取设置，请返回重试；原有配置会保留"); return; }
                original = result.copy(); build(); loaded = true; baseline = signature();
            });
        })) status.setText("后台任务较多，请返回重试");
    }

    private boolean current() { return active.get() && owner.equals(LabPlayback.scope()) && !activity.isFinishing(); }
    private boolean editable() { return current() && loaded && !saving; }
    private TextView hint(String value) {
        TextView view = LabUi.text(activity, value, 12, LabUi.MUTED);
        int pad = LabUi.dp(activity, 9); view.setPadding(0, pad, 0, pad); return view;
    }
    private void build() {
        content.removeAllViews();
        LinearLayout heading = LabUi.row(activity);
        heading.addView(LabUi.text(activity, promptsPage ? "提示词与模板" : "模型与生成参数", 20, LabUi.INK), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(LabUi.icon(activity, "info", promptsPage ? "查看程序固定约束" : "生成参数说明", () -> {
            if (!editable()) return;
            if (promptsPage) showConstraints();
            else showText("生成参数说明", "通用配置可被翻译、总结和追问整组覆盖。追问未覆盖时继承总结的生效配置。\n\n服务默认表示请求不发送对应参数。输出预算包含推理 token；预算不足时请提高预算或降低推理档位。temperature 和 top_p 只能选用一种。GPT-6 系列只有明确选择 none 推理时才允许采样；其他组合会在保存时提示。\n\n预设模型会按已知能力筛选推理档位；自定义模型能力未经验证，服务仍可能拒绝参数。保存只修改本机设置，不发送 API 请求。");
        }));
        content.addView(heading);
        content.addView(hint("保存后仅用于新发起的任务。已有字幕和总结继续保留，重新生成时才会使用新设置；正在运行的任务沿用发起时的配置。"));
        if (promptsPage) buildPrompts(); else buildModels();
        status = hint(""); content.addView(status);
        content.addView(LabUi.button(activity, "保存设置", () -> save(null)));
    }

    private void buildPrompts() {
        String[] values = promptValues(original.prompts);
        String[] details = {
            "用于总结和追问的业务要求；程序固定的证据与时间规则单独保留。",
            "纯字幕总结的完整任务问题。默认按时间片段分段，以 [MM:SS] 开头。",
            "附图总结的完整任务问题，包含画面与字幕的使用要求。",
            "追加到追问 Instructions；用户实际输入的问题会单独发送。",
            "字幕翻译的风格要求；编号、完整性和 JSON 格式由程序保障。"
        };
        for (int i = 0; i < promptFields.length; i++) {
            final int index = i;
            LinearLayout row = LabUi.row(activity);
            row.addView(LabUi.text(activity, promptTitles[i], 15, LabUi.INK), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(LabUi.icon(activity, "info", "查看「" + promptTitles[i] + "」默认提示词", () -> {
                if (editable()) showText(promptTitles[index] + " · 当前默认", promptValues(LabAiConfig.defaultPrompts())[index]);
            }));
            row.addView(LabUi.icon(activity, "refresh", "恢复「" + promptTitles[i] + "」默认提示词", () -> {
                if (editable()) { promptFields[index].setText(promptValues(LabAiConfig.defaultPrompts())[index]); status.setText("已恢复到草稿，保存后生效"); }
            }));
            content.addView(row); content.addView(hint(details[i]));
            EditText field = LabUi.field(activity, promptTitles[i], true); field.setText(values[i]);
            field.setMinLines(3); field.setGravity(Gravity.TOP | Gravity.START);
            field.setContentDescription(promptTitles[i]);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16000)});
            promptFields[i] = field; content.addView(field);
        }
        content.addView(LabUi.item(activity, "folder", "选用或删除模板", "模板包含以上五项提示词；选用后保存才生效", false, this::choosePreset));
        content.addView(LabUi.item(activity, "add", "保存当前提示词为模板", "独立保存在本机，不改变当前生效设置", false, this::namePreset));
        content.addView(LabUi.item(activity, "refresh", "恢复全部默认提示词", "先放入草稿，保存后生效", false, () -> {
            if (!editable()) return;
            show(LabUi.dialog(activity, "恢复全部默认提示词？").setMessage("五项提示词草稿会替换为当前版本的默认值，已有模板会保留。")
                .setPositiveButton("恢复", (d, w) -> { if (editable()) applyPrompts(LabAiConfig.defaultPrompts(), "已恢复默认提示词草稿，保存后生效"); }).setNegativeButton("取消", null).create());
        }));
    }

    private void buildModels() {
        content.addView(hint("每项用途覆盖整组模型参数。关闭覆盖即继承；服务默认不会在请求中发送该参数。"));
        general = new OptionsEditor("通用配置", null, original.general, true);
        translation = new OptionsEditor("字幕翻译", "继承通用配置", original.resolve("translation"), original.translation != null);
        summary = new OptionsEditor("视频总结", "继承通用配置", original.resolve("summary"), original.summary != null);
        question = new OptionsEditor("追问", "继承总结的生效配置", original.resolve("question"), original.question != null);
    }

    private final class OptionsEditor {
        final String title;
        final Switch override;
        final LinearLayout fields;
        final EditText model, budget, sampling;
        final TextView reasoningValue, verbosityValue, samplingValue, modelState;
        String reasoning, verbosity;
        int samplingMode;
        boolean hasOverride;

        OptionsEditor(String title, String inherit, LabAiConfig.Options options, boolean enabled) {
            this.title = title; hasOverride = enabled;
            LinearLayout card = LabUi.column(activity);
            int pad = LabUi.dp(activity, 14); card.setPadding(pad, pad, pad, pad);
            card.setBackground(LabUi.background(activity, LabUi.surface(activity), 14));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.setMargins(0, pad, 0, 0); content.addView(card, params);
            card.addView(LabUi.text(activity, title, 17, LabUi.INK));
            if (inherit != null) {
                override = new Switch(activity); override.setText("单独设置"); override.setTextColor(LabUi.ink(activity));
                override.setContentDescription(title + "单独设置"); override.setChecked(enabled); card.addView(override);
                card.addView(hint(inherit + "；开启后可覆盖整组配置"));
            } else override = null;
            fields = LabUi.column(activity); card.addView(fields);
            LinearLayout modelRow = LabUi.row(activity);
            modelRow.addView(LabUi.text(activity, "模型 ID", 14, LabUi.INK), new LinearLayout.LayoutParams(0, -2, 1));
            modelRow.addView(LabUi.icon(activity, "article", title + "选择预设模型", this::chooseModel)); fields.addView(modelRow);
            model = field("模型 ID", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            model.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
            modelState = hint(""); fields.addView(modelState);
            model.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                public void onTextChanged(CharSequence s, int start, int before, int count) { updateModelState(); }
                public void afterTextChanged(android.text.Editable s) { }
            });
            reasoningValue = choice("推理档位", this::chooseReasoning);
            verbosityValue = choice("回答详略", () -> choose("回答详略", new String[]{"", "low", "medium", "high"}, verbosity, value -> { verbosity = value; refresh(); }));
            fields.addView(hint("最大输出 token · 0 或留空表示服务默认；初始为 6000，包含推理 token。"));
            budget = field("最大输出 token", InputType.TYPE_CLASS_NUMBER);
            samplingValue = choice("采样参数", this::chooseSampling);
            sampling = field("采样值", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            sampling.setContentDescription(title + "采样值");
            fields.addView(hint("temperature 范围 0–2；top_p 范围 0–1。服务默认时两者都不发送。"));
            set(options); fields.setVisibility(enabled ? View.VISIBLE : View.GONE);
            if (override != null) override.setOnCheckedChangeListener((button, checked) -> {
                if (!editable()) return;
                if (checked && !hasOverride) {
                    try {
                        OptionsEditor inherited = "追问".equals(title) && summary != null && summary.enabled() ? summary : general;
                        set(inherited.read()); hasOverride = true;
                    } catch (IllegalArgumentException e) {
                        override.setChecked(false); status.setText("请先修正继承配置：" + e.getMessage()); return;
                    }
                }
                fields.setVisibility(checked ? View.VISIBLE : View.GONE);
            });
        }
        EditText field(String label, int input) {
            EditText field = LabUi.field(activity, label, false); field.setInputType(input);
            field.setContentDescription(title + label); fields.addView(field); return field;
        }
        TextView choice(String title, Runnable action) {
            LinearLayout row = LabUi.row(activity);
            row.addView(LabUi.text(activity, title, 14, LabUi.INK), new LinearLayout.LayoutParams(0, -2, 1));
            TextView value = LabUi.text(activity, "", 13, LabUi.MUTED); row.addView(value);
            row.addView(LabUi.icon(activity, "edit", this.title + "选择" + title, () -> { if (editable()) action.run(); }));
            row.setOnClickListener(v -> { if (editable()) action.run(); }); row.setFocusable(true);
            fields.addView(row); return value;
        }
        boolean enabled() { return override == null || override.isChecked(); }
        void set(LabAiConfig.Options value) {
            model.setText(value.model); reasoning = clean(value.reasoning); verbosity = clean(value.verbosity);
            budget.setText(value.maxOutputTokens == 0 ? "" : String.valueOf(value.maxOutputTokens));
            samplingMode = value.temperature != null ? 1 : value.topP != null ? 2 : 0;
            sampling.setText(samplingMode == 1 ? String.valueOf(value.temperature) : samplingMode == 2 ? String.valueOf(value.topP) : "");
            refresh();
        }
        void refresh() {
            reasoningValue.setText(label(reasoning)); verbosityValue.setText(label(verbosity));
            samplingValue.setText(samplingMode == 1 ? "temperature" : samplingMode == 2 ? "top_p" : "服务默认");
            sampling.setVisibility(samplingMode == 0 ? View.GONE : View.VISIBLE);
            sampling.setHint(samplingMode == 1 ? "temperature · 0–2" : "top_p · 0–1");
            updateModelState();
        }
        void updateModelState() {
            String id = model.getText().toString().trim();
            modelState.setText(LabModels.indexOf(id) < 0 ? "自定义模型：能力未经验证，请核实服务支持的参数。" : "预设模型；推理档位按已知能力提供，保存时再次校验。");
        }
        void chooseModel() {
            if (!editable()) return;
            String[] choices = new String[LabModels.count() + 1];
            for (int i = 0; i < LabModels.count(); i++) choices[i] = LabModels.label(i);
            choices[LabModels.count()] = "自定义模型 ID";
            show(LabUi.dialog(activity, title + " · 选择模型").setItems(choices, (d, which) -> {
                if (!editable()) return;
                if (which == LabModels.count()) { model.requestFocus(); LabUi.notice(activity, "在模型 ID 中填写服务支持的模型名称"); }
                else { model.setText(LabModels.id(which)); status.setText("模型已放入草稿；请核对推理与采样参数后保存"); }
            }).setNegativeButton("取消", null).create());
        }
        void chooseReasoning() {
            choose("推理档位", LabAiConfig.efforts(model.getText().toString().trim()), reasoning, value -> { reasoning = value; refresh(); });
        }
        void chooseSampling() {
            show(LabUi.dialog(activity, title + " · 采样参数").setSingleChoiceItems(new String[]{"服务默认（两者都不发送）", "temperature", "top_p"}, samplingMode, (d, which) -> {
                if (!editable()) return;
                if (which != samplingMode) sampling.setText(""); samplingMode = which; refresh(); d.dismiss();
            }).setNegativeButton("取消", null).create());
        }
        LabAiConfig.Options read() {
            LabAiConfig.Options value = new LabAiConfig.Options();
            value.model = model.getText().toString().trim(); value.reasoning = reasoning; value.verbosity = verbosity;
            String count = budget.getText().toString().trim();
            try { value.maxOutputTokens = count.isEmpty() ? 0 : Integer.parseInt(count); }
            catch (NumberFormatException e) { throw new IllegalArgumentException(title + "：输出预算应为非负整数"); }
            if (value.maxOutputTokens < 0) throw new IllegalArgumentException(title + "：输出预算应为非负整数");
            if (samplingMode != 0) {
                double number;
                try { number = Double.parseDouble(sampling.getText().toString().trim()); }
                catch (NumberFormatException e) { throw new IllegalArgumentException(title + "：请填写采样数值"); }
                if (Double.isNaN(number) || Double.isInfinite(number) || (samplingMode == 1 ? number < 0 || number > 2 : number < 0 || number > 1))
                    throw new IllegalArgumentException(title + (samplingMode == 1 ? "：temperature 范围为 0–2" : "：top_p 范围为 0–1"));
                if (samplingMode == 1) value.temperature = number; else value.topP = number;
            }
            return value;
        }
        String signature() {
            return enabled() + ":" + part(model.getText().toString()) + part(reasoning) + part(verbosity) + part(budget.getText().toString()) + samplingMode + ":" + part(sampling.getText().toString());
        }
    }

    private interface Pick { void set(String value); }
    private void choose(String title, String[] values, String selected, Pick pick) {
        if (!editable()) return;
        String[] names = new String[values.length]; int checked = -1;
        for (int i = 0; i < values.length; i++) { names[i] = label(values[i]); if (clean(values[i]).equals(clean(selected))) checked = i; }
        show(LabUi.dialog(activity, title).setSingleChoiceItems(names, checked, (d, which) -> {
            if (editable()) pick.set(clean(values[which])); d.dismiss();
        }).setNegativeButton("取消", null).create());
    }
    private static String clean(String value) { return value == null ? "" : value; }
    private static String label(String value) { return clean(value).isEmpty() ? "服务默认（不发送）" : value; }
    private static String part(String value) { String text = clean(value); return text.length() + ":" + text; }
    private static String[] promptValues(LabAiConfig.Prompts prompts) {
        return new String[]{clean(prompts.instructions), clean(prompts.summary), clean(prompts.visual), clean(prompts.question), clean(prompts.translation)};
    }
    private LabAiConfig.Prompts readPrompts() {
        LabAiConfig.Prompts value = original.prompts.copy();
        value.instructions = promptFields[0].getText().toString(); value.summary = promptFields[1].getText().toString();
        value.visual = promptFields[2].getText().toString(); value.question = promptFields[3].getText().toString(); value.translation = promptFields[4].getText().toString();
        return value;
    }
    private void applyPrompts(LabAiConfig.Prompts prompts, String message) {
        String[] values = promptValues(prompts);
        for (int i = 0; i < promptFields.length; i++) promptFields[i].setText(values[i]);
        status.setText(message);
    }
    private String signature() {
        if (promptsPage) {
            StringBuilder value = new StringBuilder();
            for (EditText field : promptFields) value.append(part(field.getText().toString()));
            return value.toString();
        }
        return general.signature() + translation.signature() + summary.signature() + question.signature();
    }
    private LabAiConfig.Snapshot draft() {
        LabAiConfig.Snapshot value = original.copy();
        if (promptsPage) value.prompts = readPrompts();
        else {
            value.general = general.read(); value.translation = translation.enabled() ? translation.read() : null;
            value.summary = summary.enabled() ? summary.read() : null; value.question = question.enabled() ? question.read() : null;
        }
        LabAiConfig.validate(value); return value;
    }
    private void save(Runnable after) {
        if (!editable()) return;
        final LabAiConfig.Snapshot value;
        try { value = draft(); }
        catch (IllegalArgumentException e) { status.setText(e.getMessage()); return; }
        busy(true, "正在保存…");
        if (!Lab.enqueue(() -> {
            boolean ok = false;
            try { if (owner.equals(LabPlayback.scope())) ok = LabAiConfig.save(activity.getApplicationContext(), value); }
            catch (Exception ignored) { }
            final boolean success = ok;
            Lab.MAIN.post(() -> {
                if (!current()) return;
                busy(false, success ? "设置已保存；已有结果会保留，新任务使用新配置" : "保存失败，草稿已保留，请稍后重试");
                if (success) { original = value.copy(); baseline = signature(); if (after != null) after.run(); }
            });
        })) busy(false, "后台任务较多，草稿已保留，请稍后重试");
    }
    private void busy(boolean value, String message) {
        saving = value; enable(content, !value); status.setText(message);
    }
    private static void enable(View view, boolean value) {
        view.setEnabled(value);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) enable(group.getChildAt(i), value);
        }
    }

    private void choosePreset() {
        if (!editable()) return;
        final List<String> names;
        try { names = LabAiConfig.presetNames(activity); }
        catch (Exception e) { status.setText("无法读取模板，请稍后重试"); return; }
        if (names.isEmpty()) { LabUi.notice(activity, "还没有保存的模板"); return; }
        show(LabUi.dialog(activity, "选用或删除模板").setItems(names.toArray(new String[0]), (d, which) -> {
            if (!editable()) return;
            String name = names.get(which);
            show(LabUi.dialog(activity, name).setMessage("选用会替换五项提示词草稿；保存设置后生效。删除模板不会改变当前设置和草稿。")
                .setPositiveButton("选用", (choice, ignored) -> {
                    if (!editable()) return;
                    try {
                        LabAiConfig.Prompts prompts = LabAiConfig.loadPreset(activity, name);
                        if (prompts == null) status.setText("模板已不存在，请重新选择");
                        else applyPrompts(prompts, "模板已放入草稿，保存后生效");
                    } catch (Exception e) { status.setText("无法读取模板；当前草稿会保留"); }
                }).setNeutralButton("删除", (choice, ignored) -> confirmDeletePreset(name)).setNegativeButton("取消", null).create());
        }).setNegativeButton("取消", null).create());
    }
    private void namePreset() {
        if (!editable()) return;
        final LabAiConfig.Prompts prompts;
        try { prompts = draft().prompts.copy(); }
        catch (IllegalArgumentException e) { status.setText(e.getMessage()); return; }
        EditText name = LabUi.field(activity, "模板名称", false);
        name.setContentDescription("模板名称"); name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        AlertDialog next = LabUi.dialog(activity, "保存提示词模板").setView(name)
            .setMessage("只保存模板，不改变当前生效设置。同名模板会在确认后覆盖。")
            .setPositiveButton("保存模板", null).setNegativeButton("取消", null).create();
        show(next);
        next.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!editable()) return;
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("请填写模板名称"); return; }
            try {
                if (LabAiConfig.presetNames(activity).contains(title)) {
                    show(LabUi.dialog(activity, "覆盖同名模板？").setMessage("「" + title + "」会替换为当前提示词草稿。")
                        .setPositiveButton("覆盖", (d, w) -> writePreset(title, prompts)).setNegativeButton("取消", null).create());
                } else { dismiss(); writePreset(title, prompts); }
            } catch (Exception e) { name.setError("无法读取模板，请稍后重试"); }
        });
    }
    private void confirmDeletePreset(String name) {
        if (!editable()) return;
        show(LabUi.dialog(activity, "删除模板？").setMessage("删除「" + name + "」？当前设置和提示词草稿会保留。")
            .setPositiveButton("删除", (d, w) -> mutatePreset(name, null)).setNegativeButton("取消", null).create());
    }
    private void writePreset(String name, LabAiConfig.Prompts prompts) { mutatePreset(name, prompts); }
    private void mutatePreset(String name, LabAiConfig.Prompts prompts) {
        if (!editable()) return;
        busy(true, prompts == null ? "正在删除模板…" : "正在保存模板…");
        if (!Lab.enqueue(() -> {
            boolean ok = false; String failure = "模板操作失败，草稿已保留，请稍后重试";
            try {
                if (owner.equals(LabPlayback.scope())) ok = prompts == null ? LabAiConfig.deletePreset(activity.getApplicationContext(), name) : LabAiConfig.savePreset(activity.getApplicationContext(), name, prompts);
            } catch (IllegalArgumentException e) { failure = e.getMessage(); }
            catch (Exception ignored) { }
            final boolean success = ok; final String error = failure;
            Lab.MAIN.post(() -> { if (current()) busy(false, success ? (prompts == null ? "模板已删除，草稿保留" : "模板已保存；当前草稿仍需保存设置后生效") : error); });
        })) busy(false, "后台任务较多，草稿已保留，请稍后重试");
    }
    private void showConstraints() {
        LabAiConfig.Prompts blank = LabAiConfig.defaultPrompts().copy();
        blank.instructions = ""; blank.translation = ""; blank.question = "";
        showText("程序固定约束", "下面的证据、时间和字幕结构规则由程序保留，不被风格提示词覆盖。\n\n总结与追问\n" + LabAiConfig.instructions(blank, "summary")
            + "\n\n字幕翻译\n" + LabAiConfig.instructions(blank, "translation") + "\n\n字幕编号、数量和 JSON schema 还会由请求格式与结果校验保障。时间标签只能引用已提供字幕时间；总结按时间片段换行由默认提示词决定。");
    }
    private void showText(String title, String value) {
        ScrollView scroll = new ScrollView(activity); TextView text = LabUi.text(activity, value, 14, LabUi.INK);
        int pad = LabUi.dp(activity, 20); text.setPadding(pad, pad, pad, pad); text.setTextIsSelectable(true); scroll.addView(text);
        show(LabUi.dialog(activity, title).setView(scroll).setPositiveButton("知道了", null).create());
    }
    private void show(AlertDialog next) { dismiss(); dialog = next; next.show(); }
    boolean confirmLeave(Runnable leave) {
        if (saving) { LabUi.notice(activity, "正在保存，请稍候"); return true; }
        if (!loaded || !current() || baseline.equals(signature())) return false;
        show(LabUi.dialog(activity, "有未保存的修改").setMessage("保存后仅影响新任务，已有结果会保留。")
            .setPositiveButton("保存并离开", (d, w) -> save(leave))
            .setNeutralButton("放弃修改", (d, w) -> { if (current()) leave.run(); }).setNegativeButton("继续编辑", null).create());
        return true;
    }
    void dismiss() { if (dialog != null) { dialog.dismiss(); dialog = null; } }
}
