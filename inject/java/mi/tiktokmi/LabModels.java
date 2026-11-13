package mi.tiktokmi;

/** Offline choices for the laboratory's Responses requests; custom IDs remain available. */
final class LabModels {
    static final String DEFAULT_MODEL = "gpt-6-luna";
    private static final String[] IDS = {DEFAULT_MODEL, "gpt-6.1-terra", "gpt-6.1-sol"};
    private static final String[] LABELS = {"GPT-6 Luna · 默认", "GPT-6.1 Terra", "GPT-6.1 Sol"};

    private LabModels() {}
    static int count() { return IDS.length; }
    static String id(int index) { return IDS[index]; }
    static String label(int index) { return LABELS[index]; }
    static int indexOf(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return -1;
    }
    static String configured(String value) {
        String clean = value == null ? "" : value.trim();
        return clean.isEmpty() ? DEFAULT_MODEL : clean;
    }
    static boolean validModelId(String value) {
        return value != null && value.trim().matches("[a-zA-Z0-9_.:-]{1,128}");
    }
}
