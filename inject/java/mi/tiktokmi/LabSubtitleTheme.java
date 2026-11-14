package mi.tiktokmi;

/** Stable subtitle palette IDs shared by both subtitle settings entry points. */
final class LabSubtitleTheme {
    static final String[] IDS = {"auto", "cinema", "paper", "forest", "ocean", "plum", "rose", "sand", "custom"};
    static final String[] NAMES = {"随主题", "影院黑", "纸张白", "松林绿", "雾海蓝", "暮光紫", "玫瑰粉", "暖砂", "自定义"};
    private static final int[] BACKGROUNDS = {0xFF17191E, 0xFF17191E, 0xFFF5F3EF, 0xFF183E34, 0xFF172F4A, 0xFF352B46, 0xFF472D3B, 0xFFEFE2CA, 0xFF17191E};
    private static final int[] FOREGROUNDS = {0xFFFFFFFF, 0xFFFFFFFF, 0xFF24252B, 0xFFEDF7E5, 0xFFE9F3FF, 0xFFF4EDFF, 0xFFFFF0F3, 0xFF483C2C, 0xFFFFFFFF};
    private LabSubtitleTheme() { }
    static int index(String id) { for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i; return 1; }
    static String normalize(String id) { return IDS[index(id)]; }
    static int background(String id, boolean night, int custom) {
        int index = index(id); return index == 8 ? custom | 0xFF000000 : BACKGROUNDS[index == 0 ? night ? 1 : 2 : index];
    }
    static int foreground(String id, boolean night, int custom) {
        int index = index(id); return index == 8 ? custom | 0xFF000000 : FOREGROUNDS[index == 0 ? night ? 1 : 2 : index];
    }
    static int alpha(int color, int percent) { return (color & 0x00FFFFFF) | (Math.max(0, Math.min(100, percent)) * 255 / 100 << 24); }
    static int controlInk(int background) {
        double light = .2126 * linear(background >> 16 & 255) + .7152 * linear(background >> 8 & 255) + .0722 * linear(background & 255);
        return light > .179 ? 0xFF000000 : 0xFFFFFFFF;
    }
    private static double linear(int channel) {
        double value = channel / 255.; return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
    static int color(String value, int fallback) {
        if (value == null || !value.matches("#[0-9a-fA-F]{6}")) return fallback;
        return 0xFF000000 | Integer.parseInt(value.substring(1), 16);
    }
    static String hex(int color) { return String.format(java.util.Locale.ROOT, "#%06X", color & 0xFFFFFF); }
}
