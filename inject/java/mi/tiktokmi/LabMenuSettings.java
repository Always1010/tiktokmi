package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/** Native controls and a local scene using the same menu renderer as the floating menu. */
final class LabMenuSettings {
    private LabMenuSettings() {}
    static void build(Activity activity, LinearLayout parent) { new Editor(activity, parent); }
    static void savePending(LinearLayout parent) {
        if (parent == null) return;
        for (int i = 0; i < parent.getChildCount(); i++) {
            Object editor = parent.getChildAt(i).getTag();
            if (editor instanceof Editor) ((Editor) editor).commit();
        }
    }

    private static final class Editor {
        final Activity activity;
        final LinearLayout controls;
        final ScrollView scroll;
        final Preview preview;
        final TextView caption;
        LabMenuAppearance appearance;
        boolean dirty, disposed;

        Editor(Activity activity, LinearLayout parent) {
            this.activity = activity;
            appearance = LabMenuAppearance.read(activity);
            LinearLayout root = LabUi.column(activity);
            root.setTag(this);
            LinearLayout heading = LabUi.row(activity);
            heading.setPadding(dp(20), dp(10), dp(16), dp(6));
            caption = LabUi.text(activity, "实时预览 · 缩略显示", 12, LabUi.MUTED);
            heading.addView(caption, new LinearLayout.LayoutParams(-1, -2));
            root.addView(heading);
            preview = new Preview(activity, caption);
            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, 0, .85f);
            previewParams.setMargins(dp(16), 0, dp(16), dp(8));
            root.addView(preview, previewParams);
            controls = LabUi.column(activity);
            controls.setPadding(dp(20), dp(4), dp(20), dp(24));
            scroll = new ScrollView(activity); scroll.setFillViewport(false); scroll.addView(controls);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1.3f));
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { disposed = false; preview.render(appearance); }
                @Override public void onViewDetachedFromWindow(View view) { commit(); disposed = true; }
            });
            parent.addView(root, new LinearLayout.LayoutParams(-1, 0, 1));
            renderControls(); preview.render(appearance);
        }

        private int dp(float value) { return LabUi.dp(activity, value); }
        private void change(LabMenuAppearance next) {
            if (disposed) return;
            appearance = next; dirty = true; preview.render(next);
        }
        private void commit() { if (dirty) { appearance.save(activity); dirty = false; } }
        private void choose(LabMenuAppearance next) { if (!disposed) { change(next); commit(); renderControls(); } }
        private void section(String title) {
            TextView text = LabUi.text(activity, title, 12, LabUi.MUTED);
            text.setPadding(0, dp(15), 0, dp(8)); controls.addView(text);
        }
        private void renderControls() {
            int y = scroll.getScrollY(); controls.removeAllViews();
            section("菜单面板");
            controls.addView(LabUi.item(activity, "palette", "背景颜色", appearance.colorText(), false, this::chooseColor));
            slider("面板透明度", 0, 0, 100, "%", "0% · 实心", "100% · 全透明");
            slider("菜单大小", 1, 30, 150, "%", "30%", "150%");
            section("背景效果");
            slider("背景模糊强度", 2, 0, 100, "%", "0% · 关闭", "100% · 最强");
            controls.addView(LabUi.item(activity, "gradient", "背景压暗", appearance.dimPercent < 0 ? "自动" : "手动调整", false, () -> {
                LabUi.dialog(activity, "背景压暗").setSingleChoiceItems(new String[]{"自动", "手动调整"}, appearance.dimPercent < 0 ? 0 : 1, (dialog, which) -> {
                    int value = which == 0 ? -1 : appearance.effectiveDimPercent(preview.blurSupported());
                    choose(appearance.withDimPercent(value)); dialog.dismiss();
                }).setNegativeButton("取消", null).show();
            }));
            if (appearance.dimPercent >= 0) slider("压暗程度", 3, 0, 100, "%", "0% · 不压暗", "100% · 全黑");
            section("面板形状");
            slider("面板圆角", 4, 0, 100, "dp", "0 · 直角", "100");
            TextView reset = LabUi.button(activity, "恢复默认外观", () -> {
                if (disposed) return;
                LabMenuAppearance.reset(activity); appearance = new LabMenuAppearance(); dirty = false;
                renderControls(); preview.render(appearance); LabUi.notice(activity, "已恢复默认外观");
            });
            LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(-1, -2);
            resetParams.topMargin = dp(20); controls.addView(reset, resetParams);
            scroll.post(() -> { if (!disposed) scroll.scrollTo(0, y); });
        }

        private int value(int property) {
            switch (property) {
                case 0: return appearance.transparency;
                case 1: return appearance.sizePercent;
                case 2: return appearance.blurStrength;
                case 3: return appearance.dimPercent;
                default: return appearance.cornerRadiusDp;
            }
        }
        private LabMenuAppearance update(int property, int value) {
            switch (property) {
                case 0: return appearance.withTransparency(value);
                case 1: return appearance.withSizePercent(value);
                case 2: return appearance.withBlurStrength(value);
                case 3: return appearance.withDimPercent(value);
                default: return appearance.withCornerRadiusDp(value);
            }
        }
        private void slider(String title, int property, int min, int max, String unit, String start, String end) {
            LinearLayout block = LabUi.column(activity);
            block.setPadding(0, dp(10), 0, dp(8));
            LinearLayout heading = LabUi.row(activity);
            heading.addView(LabUi.text(activity, title, 14, LabUi.INK), new LinearLayout.LayoutParams(0, -2, 1));
            TextView number = LabUi.text(activity, value(property) + " " + unit, 14, LabUi.INK);
            number.setPadding(dp(12), dp(8), dp(8), dp(8)); number.setMinHeight(dp(44));
            number.setGravity(Gravity.CENTER); number.setBackground(LabUi.touch(activity, 0, 8));
            number.setFocusable(true); number.setContentDescription(title + "，" + value(property) + " " + unit + "，点击输入数值");
            if (Build.VERSION.SDK_INT >= 26) number.setTooltipText("输入数值");
            number.setOnClickListener(v -> editNumber(title, property, min, max, unit));
            heading.addView(number); block.addView(heading);
            SeekBar bar = new SeekBar(activity); bar.setMax(max - min); bar.setProgress(value(property) - min);
            bar.setContentDescription(title); bar.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity)));
            bar.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity)));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                boolean dragging;
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser || disposed) return;
                    int next = progress + min;
                    number.setText(next + " " + unit);
                    number.setContentDescription(title + "，" + next + " " + unit + "，点击输入数值");
                    change(update(property, next)); if (!dragging) commit();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) { dragging = true; }
                @Override public void onStopTrackingTouch(SeekBar seekBar) { dragging = false; commit(); }
            });
            block.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));
            LinearLayout ends = LabUi.row(activity);
            ends.addView(LabUi.text(activity, start, 11, LabUi.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
            ends.addView(LabUi.text(activity, end, 11, LabUi.MUTED)); block.addView(ends);
            controls.addView(block); controls.addView(LabUi.line(activity));
        }

        private void editNumber(String title, int property, int min, int max, String unit) {
            EditText input = LabUi.field(activity, min + "–" + max + " " + unit, false);
            input.setInputType(InputType.TYPE_CLASS_NUMBER); input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
            input.setText(Integer.toString(value(property))); input.selectAll();
            AlertDialog dialog = LabUi.dialog(activity, title).setView(input).setNegativeButton("取消", null).setPositiveButton("确定", null).show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    int value = Integer.parseInt(input.getText().toString().trim());
                    if (value < min || value > max) throw new NumberFormatException();
                    choose(update(property, value)); dialog.dismiss();
                } catch (NumberFormatException invalid) { input.setError("请输入 " + min + "–" + max + " 之间的数值"); }
            });
        }

        private void chooseColor() {
            String[] choices = {"浅灰", "白色", "深灰", "黑色", "自定义 #RRGGBB"};
            int[] colors = {LabMenuAppearance.DEFAULT_BACKGROUND, 0xFFFFFFFF, 0xFF262626, 0xFF000000};
            int selected = 4;
            for (int i = 0; i < colors.length; i++) if (appearance.backgroundColor == colors[i]) selected = i;
            LabUi.dialog(activity, "背景颜色").setSingleChoiceItems(choices, selected, (dialog, which) -> {
                dialog.dismiss();
                if (which < colors.length) choose(appearance.withBackgroundColor(colors[which]));
                else editColor();
            }).setNegativeButton("取消", null).show();
        }
        private void editColor() {
            EditText input = LabUi.field(activity, "#RRGGBB", false);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)}); input.setText(appearance.colorText()); input.selectAll();
            AlertDialog dialog = LabUi.dialog(activity, "背景颜色").setView(input).setNegativeButton("取消", null).setPositiveButton("确定", null).show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try { choose(appearance.withBackgroundColor(LabMenuAppearance.parseColor(input.getText().toString()))); dialog.dismiss(); }
                catch (IllegalArgumentException invalid) { input.setError("请输入 #RRGGBB 格式的颜色"); }
            });
        }
    }

    private static final class Preview extends FrameLayout {
        final LinearLayout sample;
        final View shade;
        final ScrollView menuScroll;
        final TextView caption;
        LabMenuAppearance appearance = new LabMenuAppearance();
        java.util.function.Consumer<Boolean> blurListener;

        Preview(Context context, TextView caption) {
            super(context); this.caption = caption;
            setBackground(LabUi.background(context, LabUi.surface(context), 12)); setClipToOutline(true);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            sample = LabUi.column(context); sample.setPadding(dp(16), dp(12), dp(16), dp(12)); sample.setBackgroundColor(LabUi.surface(context));
            sample.addView(LabUi.title(context, "我的收藏"));
            TextView scene = LabUi.text(context, "旅行中的风景\n\n一段值得记住的对话\n\n今天学到的新知识", 14, LabUi.INK);
            scene.setPadding(dp(12), dp(14), dp(12), dp(14)); scene.setBackground(LabUi.background(context, LabUi.paper(context), 12));
            LinearLayout.LayoutParams sceneParams = new LinearLayout.LayoutParams(-1, -2); sceneParams.topMargin = dp(12); sample.addView(scene, sceneParams);
            addView(sample, new FrameLayout.LayoutParams(-1, -1));
            shade = new View(context); shade.setBackgroundColor(0xFF000000); addView(shade, new FrameLayout.LayoutParams(-1, -1));
            menuScroll = new ScrollView(context); menuScroll.setFillViewport(false);
            addView(menuScroll, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        }
        int dp(float value) { return LabUi.dp(getContext(), value); }
        boolean blurSupported() {
            if (Build.VERSION.SDK_INT < 31) return false;
            try {
                WindowManager windows = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
                return windows != null && windows.isCrossWindowBlurEnabled();
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
        void render(LabMenuAppearance next) {
            appearance = next;
            boolean supported = blurSupported();
            if (Build.VERSION.SDK_INT >= 31) {
                float radius = next.blurRadiusDp() * getResources().getDisplayMetrics().density * .58f;
                sample.setRenderEffect(supported && radius > 0 ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null);
            }
            caption.setText(supported ? "实时预览 · 缩略显示" : "实时预览 · 背景模糊暂不可用");
            shade.setAlpha(next.effectiveDimPercent(supported) / 100f);
            java.util.List<LabMenuItems.Tool> tools = LabMenuItems.read(getContext());
            String[] icons = new String[tools.size() + 1], labels = new String[tools.size() + 1];
            Runnable[] actions = new Runnable[labels.length];
            for (int i = 0; i < tools.size(); i++) { icons[i] = tools.get(i).icon; labels[i] = tools.get(i).title; }
            icons[tools.size()] = "edit"; labels[tools.size()] = "编辑菜单";
            for (int i = 0; i < actions.length; i++) actions[i] = () -> {};
            android.widget.CheckBox screenshots = new android.widget.CheckBox(getContext());
            screenshots.setText("附带视频截图");
            screenshots.setChecked(LabConfig.prefs(getContext()).getBoolean(LabSummaryWindow.SCREENSHOTS, false));
            screenshots.setClickable(false); screenshots.setFocusable(false);
            View menu = LabMenuView.create(getContext(), next, icons, labels, actions, screenshots);
            menuScroll.removeAllViews(); menuScroll.addView(new PreviewScale(getContext(), menu)); positionMenu();
        }
        private void positionMenu() {
            if (getWidth() == 0 || getHeight() == 0 || menuScroll.getChildCount() == 0) return;
            int width = Math.max(1, Math.min(Math.round(LabMenuView.preferredWidth(getContext(), appearance) * .58f), getWidth() - dp(16)));
            View menu = menuScroll.getChildAt(0);
            menu.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            menuScroll.setLayoutParams(new FrameLayout.LayoutParams(width, Math.max(1, Math.min(menu.getMeasuredHeight(), getHeight() - dp(16))), Gravity.CENTER));
        }
        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { super.onSizeChanged(w, h, oldw, oldh); positionMenu(); }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (Build.VERSION.SDK_INT >= 31 && blurListener == null) {
                try {
                    WindowManager manager = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
                    if (manager != null) {
                        blurListener = enabled -> { if (isAttachedToWindow()) render(appearance); };
                        manager.addCrossWindowBlurEnabledListener(getContext().getMainExecutor(), blurListener);
                    }
                } catch (RuntimeException | LinkageError unavailable) { blurListener = null; }
            }
            render(appearance);
        }
        @Override protected void onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 31 && blurListener != null) {
                try {
                    WindowManager manager = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
                    if (manager != null) manager.removeCrossWindowBlurEnabledListener(blurListener);
                } catch (RuntimeException | LinkageError ignored) { }
            }
            blurListener = null;
            super.onDetachedFromWindow();
        }
    }

    /** Scaled measurement keeps native scrolling and hit testing aligned in a small preview. */
    private static final class PreviewScale extends FrameLayout {
        PreviewScale(Context context, View menu) { super(context); addView(menu, new FrameLayout.LayoutParams(-1, -2)); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            View child = getChildAt(0);
            int width = Math.max(1, Math.round(MeasureSpec.getSize(widthSpec) / .58f));
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(resolveSize((int) Math.ceil(child.getMeasuredWidth() * .58f), widthSpec), resolveSize((int) Math.ceil(child.getMeasuredHeight() * .58f), heightSpec));
        }
        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            View child = getChildAt(0); child.setPivotX(0); child.setPivotY(0); child.setScaleX(.58f); child.setScaleY(.58f);
            child.layout(0, 0, child.getMeasuredWidth(), child.getMeasuredHeight());
        }
    }
}
