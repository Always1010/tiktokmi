package mi.tiktokmi;

import android.content.Context;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class LabMenuItems {
    private static final String KEY = "menu_tools";
    enum Tool {
        CAPTIONS("captions", "双语字幕"), SUMMARY("article", "AI 总结"),
        FAVORITE("star_outline", "收藏"), DOWNLOAD("download", "离线保存"),
        LIBRARY("folder", "我的资料库"), SETTINGS("tune", "实验设置"),
        API("key", "API 管理"), SUBTITLES("captions", "字幕设置"), APPEARANCE("palette", "浮球与小窗");
        final String icon, title;
        Tool(String icon, String title) { this.icon = icon; this.title = title; }
    }
    static List<Tool> defaults() {
        return new ArrayList<>(Arrays.asList(Tool.CAPTIONS, Tool.SUMMARY, Tool.FAVORITE, Tool.DOWNLOAD,
                Tool.LIBRARY, Tool.SETTINGS));
    }
    static List<Tool> read(Context context) {
        try { return decode(LabConfig.prefs(context).getString(KEY, null)); }
        catch (ClassCastException corrupt) { return defaults(); }
    }
    static List<Tool> decode(String saved) {
        if (saved == null) return defaults();
        List<Tool> result = new ArrayList<>();
        for (String id : saved.split(",")) {
            try {
                Tool tool = "HISTORY".equals(id.trim()) ? Tool.LIBRARY : Tool.valueOf(id.trim());
                if (!result.contains(tool)) result.add(tool);
            } catch (IllegalArgumentException unknown) { }
        }
        return result;
    }
    static void save(Context context, List<Tool> items) {
        StringBuilder value = new StringBuilder();
        for (Tool tool : new java.util.LinkedHashSet<>(items)) {
            if (tool == null) continue;
            if (value.length() > 0) value.append(',');
            value.append(tool.name());
        }
        LabConfig.prefs(context).edit().putString(KEY, value.toString()).apply();
    }
    static List<Tool> move(List<Tool> items, Tool source, Tool target) {
        List<Tool> result = new ArrayList<>(items);
        int from = result.indexOf(source), to = result.indexOf(target);
        if (from >= 0 && to >= 0 && from != to) { result.remove(from); result.add(to, source); }
        return result;
    }
}
