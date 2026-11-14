package mi.tiktokmi;

import android.app.Activity;
import android.content.ClipData;
import android.os.Build;
import android.view.DragEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Saves each edit immediately, including order changes made with accessibility controls. */
final class LabMenuTools {
    interface Guard { boolean active(); }
    private final Activity activity;
    private final Guard guard;
    private final LinearLayout content;
    private final ScrollView scroll;
    private List<LabMenuItems.Tool> items;
    private static final class Drag {
        final LabMenuTools owner;
        final LabMenuItems.Tool tool;
        Drag(LabMenuTools owner, LabMenuItems.Tool tool) { this.owner = owner; this.tool = tool; }
    }
    LabMenuTools(Activity activity, LinearLayout parent, Guard guard) {
        this.activity = activity; this.guard = guard; items = LabMenuItems.read(activity);
        scroll = new ScrollView(activity); content = LabUi.column(activity);
        int padding = LabUi.dp(activity, 16); content.setPadding(padding, padding, padding, padding);
        scroll.addView(content); parent.addView(scroll, new LinearLayout.LayoutParams(-1, -1)); render();
    }
    private void update(List<LabMenuItems.Tool> next) {
        if (!guard.active()) return;
        LabMenuItems.save(activity, next); items = new ArrayList<>(next); render();
    }
    private void render() {
        int y = scroll.getScrollY(); content.removeAllViews();
        content.addView(LabUi.title(activity, "菜单工具"));
        content.addView(LabUi.text(activity, "长按拖动排序，也可以使用前移、后移按钮。更改自动保存。", 12, LabUi.MUTED));
        if (items.isEmpty()) content.addView(LabUi.text(activity, "还没有工具，从下方添加。", 14, LabUi.MUTED));
        for (LabMenuItems.Tool tool : items) {
            LinearLayout row = LabUi.row(activity);
            row.addView(LabUi.item(activity, tool.icon, tool.title, "点击调整或长按拖动", false, () -> showActions(tool)), new LinearLayout.LayoutParams(0, -2, 1));
            // The item is the drag handle; buttons remain separate accessible actions.
            View handle = row.getChildAt(0);
            handle.setOnLongClickListener(v -> {
                if (!guard.active()) return false;
                ClipData data = ClipData.newPlainText("menu-tool", tool.name());
                Drag drag = new Drag(this, tool);
                if (Build.VERSION.SDK_INT >= 24) return v.startDragAndDrop(data, new View.DragShadowBuilder(v), drag, 0);
                return v.startDrag(data, new View.DragShadowBuilder(v), drag, 0);
            });
            int index = items.indexOf(tool);
            View before = LabUi.icon(activity, "up", "前移" + tool.title, () -> move(tool, -1)); before.setEnabled(index > 0); row.addView(before);
            View after = LabUi.icon(activity, "down", "后移" + tool.title, () -> move(tool, 1)); after.setEnabled(index + 1 < items.size()); row.addView(after);
            row.addView(LabUi.icon(activity, "close", "移除" + tool.title, () -> {
                List<LabMenuItems.Tool> next = new ArrayList<>(items); next.remove(tool); update(next);
            }));
            row.setOnDragListener((v, event) -> {
                if (!(event.getLocalState() instanceof Drag)) return false;
                Drag drag = (Drag) event.getLocalState();
                if (drag.owner != this || !guard.active()) return false;
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_ENTERED: row.setBackgroundColor(LabUi.surface(activity)); break;
                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED: row.setBackgroundColor(0); break;
                    case DragEvent.ACTION_DRAG_LOCATION:
                        int[] point = new int[2], bounds = new int[2]; row.getLocationOnScreen(point); scroll.getLocationOnScreen(bounds);
                        float local = point[1] + event.getY() - bounds[1]; int edge = LabUi.dp(activity, 64);
                        if (local < edge) scroll.smoothScrollBy(0, -LabUi.dp(activity, 16));
                        else if (local > scroll.getHeight() - edge) scroll.smoothScrollBy(0, LabUi.dp(activity, 16));
                        break;
                    case DragEvent.ACTION_DROP:
                        row.setBackgroundColor(0); row.post(() -> update(LabMenuItems.move(items, drag.tool, tool))); break;
                }
                return true;
            });
            content.addView(row); content.addView(LabUi.line(activity));
        }
        TextView available = LabUi.title(activity, "可添加工具"); content.addView(available);
        boolean missing = false;
        for (LabMenuItems.Tool tool : LabMenuItems.Tool.values()) if (!items.contains(tool)) {
            missing = true;
            content.addView(LabUi.item(activity, "add", tool.title, "添加到菜单", false, () -> {
                List<LabMenuItems.Tool> next = new ArrayList<>(items); if (!next.contains(tool)) next.add(tool); update(next);
            }));
        }
        available.setVisibility(missing ? View.VISIBLE : View.GONE);
        content.addView(LabUi.text(activity, "截图选项独立保留；菜单底部始终可以进入编辑。", 12, LabUi.MUTED));
        content.addView(LabUi.button(activity, "恢复默认工具", () -> update(LabMenuItems.defaults())));
        scroll.post(() -> { if (guard.active()) scroll.scrollTo(0, y); });
    }
    private void showActions(LabMenuItems.Tool tool) {
        if (!guard.active()) return;
        List<String> names = new ArrayList<>();
        int index = items.indexOf(tool);
        if (index < 0) return;
        if (index > 0) names.add("前移");
        if (index + 1 < items.size()) names.add("后移");
        names.add("移除");
        LabUi.dialog(activity, tool.title).setItems(names.toArray(new String[0]), (dialog, which) -> {
            if (!guard.active()) return;
            String action = names.get(which);
            if ("前移".equals(action)) move(tool, -1);
            else if ("后移".equals(action)) move(tool, 1);
            else { List<LabMenuItems.Tool> next = new ArrayList<>(items); next.remove(tool); update(next); }
        }).setNegativeButton("取消", null).show();
    }
    private void move(LabMenuItems.Tool tool, int delta) {
        int target = items.indexOf(tool) + delta;
        if (target >= 0 && target < items.size()) update(LabMenuItems.move(items, tool, items.get(target)));
    }
}
