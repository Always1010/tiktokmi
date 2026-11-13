package mi.tiktokmi;

import java.util.List;
import org.json.JSONObject;

final class LabCue {
    public int id;
    public long startMs, endMs;
    public String text = "", translation = "";

    LabCue() {}

    LabCue(int id, long startMs, long endMs, String text, String translation) {
        this.id = id;
        this.startMs = startMs;
        this.endMs = endMs;
        this.text = clean(text);
        this.translation = clean(translation);
    }

    static int index(List<LabCue> cues, long positionMs) {
        if (cues == null || positionMs < 0) return -1;
        for (int i = 0; i < cues.size(); i++) {
            LabCue cue = cues.get(i);
            if (cue != null && positionMs >= cue.startMs && positionMs < cue.endMs) return i;
        }
        return -1;
    }

    LabCue copy() { return new LabCue(id, startMs, endMs, text, translation); }

    JSONObject json() throws Exception {
        return new JSONObject().put("id", id).put("startMs", startMs).put("endMs", endMs)
            .put("text", clean(text)).put("translation", clean(translation));
    }

    static LabCue from(JSONObject value) {
        return new LabCue(value.optInt("id", 0), value.optLong("startMs", 0),
            value.optLong("endMs", 0), value.optString("text", ""), value.optString("translation", ""));
    }

    private static String clean(String value) { return value == null ? "" : value; }
}
