package mi.tiktokmi;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class LabCue {
    public int id;
    public long startMs, endMs;
    public String text = "", translation = "";
    public List<Integer> sourceIds = new ArrayList<>();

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

    LabCue copy() {
        LabCue copied = new LabCue(id, startMs, endMs, text, translation);
        if (sourceIds != null) copied.sourceIds.addAll(sourceIds);
        return copied;
    }

    JSONObject json() throws Exception {
        JSONObject value = new JSONObject().put("id", id).put("startMs", startMs).put("endMs", endMs)
            .put("text", clean(text)).put("translation", clean(translation));
        if (sourceIds != null && !sourceIds.isEmpty()) {
            JSONArray ids = new JSONArray();
            for (Integer sourceId : sourceIds) if (sourceId != null) ids.put(sourceId);
            value.put("sourceIds", ids);
        }
        return value;
    }

    static LabCue from(JSONObject value) {
        LabCue cue = new LabCue(value.optInt("id", 0), value.optLong("startMs", 0),
            value.optLong("endMs", 0), value.optString("text", ""), value.optString("translation", ""));
        JSONArray ids = value.optJSONArray("sourceIds");
        if (ids != null) for (int i = 0; i < ids.length(); i++) {
            Object id = ids.opt(i);
            if (id instanceof Number) cue.sourceIds.add(((Number) id).intValue());
        }
        return cue;
    }

    private static String clean(String value) { return value == null ? "" : value; }
}
