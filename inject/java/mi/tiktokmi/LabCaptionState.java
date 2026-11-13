package mi.tiktokmi;

/** Caption visibility follows the selected video across foreground view recreation. */
final class LabCaptionState {
    private String key = "";
    private Boolean override;

    void select(String next) {
        if (next.equals(key)) return;
        key = next;
        override = null;
    }

    void clear() {
        key = "";
        override = null;
    }

    void set(String expectedKey, boolean visible) {
        if (!expectedKey.isEmpty() && expectedKey.equals(key)) override = visible;
    }

    boolean wanted(String expectedKey, boolean automatic) {
        return expectedKey.equals(key) && override != null ? override : automatic;
    }
}
