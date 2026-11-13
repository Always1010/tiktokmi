package mi.tiktokmi;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class LabRecord {
    String scope = "", id = "", title = "", author = "", shareUrl = "", coverUrl = "";
    String transcript = "", summary = "", visualSummary = "", mediaHash = "", error = "";
    String asrModel = "";
    String summaryGeneration = "", visualGeneration = "", lastGeneration = "";
    List<String> sources = new ArrayList<>(), tags = new ArrayList<>();
    List<LabCue> cues = new ArrayList<>();
    List<LabCue> sentenceCues = new ArrayList<>(), sentenceDraft = new ArrayList<>();
    String sentenceSourceHash = "", sentenceDraftSourceHash = "";
    boolean sentenceTranslationPending;
    List<Message> messages = new ArrayList<>();
    long durationMs, createdAt, updatedAt;
    boolean favorite, transcriptionComplete;
    String timing = "chunks";

    static final class Message {
        String role, text;
        long at;

        Message(String role, String text) {
            this.role = clean(role);
            this.text = clean(text);
            at = System.currentTimeMillis();
        }
    }

    String key() { return clean(scope) + ":" + clean(id); }

    boolean hasSubtitles() {
        if (!transcriptionComplete || cues == null || cues.isEmpty()) return false;
        for (LabCue cue : cues) if (cue != null && !clean(cue.text).trim().isEmpty()) return true;
        return false;
    }

    boolean bilingualComplete() {
        if (!hasSubtitles()) return false;
        for (LabCue cue : cues)
            if (cue == null || clean(cue.translation).trim().isEmpty()) return false;
        return true;
    }

    LabRecord copy() {
        LabRecord r = new LabRecord();
        r.scope = clean(scope); r.id = clean(id); r.title = clean(title); r.author = clean(author);
        r.shareUrl = clean(shareUrl); r.coverUrl = clean(coverUrl); r.transcript = clean(transcript);
        r.summary = clean(summary); r.visualSummary = clean(visualSummary); r.mediaHash = clean(mediaHash);
        r.error = clean(error); r.timing = clean(timing); r.asrModel = clean(asrModel);
        r.summaryGeneration = clean(summaryGeneration); r.visualGeneration = clean(visualGeneration); r.lastGeneration = clean(lastGeneration);
        r.durationMs = durationMs; r.createdAt = createdAt; r.updatedAt = updatedAt;
        r.favorite = favorite; r.transcriptionComplete = transcriptionComplete;
        if (sources != null) for (String source : sources) if (source != null) r.sources.add(source);
        if (tags != null) for (String tag : tags) if (tag != null) r.tags.add(tag);
        if (cues != null) for (LabCue cue : cues) if (cue != null) r.cues.add(cue.copy());
        if (sentenceCues != null) for (LabCue cue : sentenceCues) if (cue != null) r.sentenceCues.add(cue.copy());
        if (sentenceDraft != null) for (LabCue cue : sentenceDraft) if (cue != null) r.sentenceDraft.add(cue.copy());
        r.sentenceSourceHash = clean(sentenceSourceHash); r.sentenceDraftSourceHash = clean(sentenceDraftSourceHash);
        r.sentenceTranslationPending = sentenceTranslationPending;
        if (messages != null) for (Message m : messages) if (m != null) {
            Message copied = new Message(m.role, m.text); copied.at = m.at; r.messages.add(copied);
        }
        return r;
    }

    JSONObject json() throws Exception {
        LabRecord r = copy();
        JSONObject value = new JSONObject().put("version", 1).put("scope", r.scope).put("id", r.id)
            .put("title", r.title).put("author", r.author).put("shareUrl", r.shareUrl)
            .put("coverUrl", r.coverUrl).put("transcript", r.transcript).put("summary", r.summary)
            .put("visualSummary", r.visualSummary).put("mediaHash", r.mediaHash).put("error", r.error)
            .put("asrModel", r.asrModel)
            .put("summaryGeneration", r.summaryGeneration).put("visualGeneration", r.visualGeneration).put("lastGeneration", r.lastGeneration)
            .put("durationMs", r.durationMs).put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)
            .put("favorite", r.favorite).put("transcriptionComplete", r.transcriptionComplete).put("timing", r.timing);
        value.put("sources", strings(r.sources)).put("tags", strings(r.tags));
        JSONArray cueArray = new JSONArray(), messageArray = new JSONArray();
        for (LabCue cue : r.cues) cueArray.put(cue.json());
        JSONArray sentences = new JSONArray(), draft = new JSONArray();
        for (LabCue cue : r.sentenceCues) sentences.put(cue.json());
        for (LabCue cue : r.sentenceDraft) draft.put(cue.json());
        value.put("sentenceCues", sentences).put("sentenceDraft", draft)
            .put("sentenceSourceHash", r.sentenceSourceHash).put("sentenceDraftSourceHash", r.sentenceDraftSourceHash)
            .put("sentenceTranslationPending", r.sentenceTranslationPending);
        for (Message m : r.messages)
            messageArray.put(new JSONObject().put("role", m.role).put("text", m.text).put("at", m.at));
        return value.put("cues", cueArray).put("messages", messageArray);
    }

    static LabRecord from(JSONObject value) throws Exception {
        if (value.optInt("version", 0) != 1) throw new IllegalArgumentException("Unsupported library record");
        LabRecord r = new LabRecord();
        r.scope = value.getString("scope"); r.id = value.getString("id");
        r.title = value.optString("title", ""); r.author = value.optString("author", "");
        r.shareUrl = value.optString("shareUrl", ""); r.coverUrl = value.optString("coverUrl", "");
        r.transcript = value.optString("transcript", ""); r.summary = value.optString("summary", "");
        r.visualSummary = value.optString("visualSummary", ""); r.mediaHash = value.optString("mediaHash", "");
        r.error = value.optString("error", ""); r.timing = value.optString("timing", "chunks");
        r.asrModel = value.optString("asrModel", "");
        r.summaryGeneration = value.optString("summaryGeneration", ""); r.visualGeneration = value.optString("visualGeneration", ""); r.lastGeneration = value.optString("lastGeneration", "");
        r.durationMs = value.optLong("durationMs", 0); r.createdAt = value.optLong("createdAt", 0);
        r.updatedAt = value.optLong("updatedAt", 0); r.favorite = value.optBoolean("favorite", false);
        r.transcriptionComplete = value.optBoolean("transcriptionComplete", false);
        readStrings(value.optJSONArray("sources"), r.sources); readStrings(value.optJSONArray("tags"), r.tags);
        JSONArray cues = value.optJSONArray("cues"), messages = value.optJSONArray("messages");
        if (cues != null) for (int i = 0; i < cues.length(); i++) {
            JSONObject cue = cues.optJSONObject(i);
            if (cue == null) throw new IllegalArgumentException("Invalid subtitle record");
            r.cues.add(LabCue.from(cue));
        }
        readCues(value.optJSONArray("sentenceCues"), r.sentenceCues);
        readCues(value.optJSONArray("sentenceDraft"), r.sentenceDraft);
        r.sentenceSourceHash = value.optString("sentenceSourceHash", "");
        r.sentenceDraftSourceHash = value.optString("sentenceDraftSourceHash", "");
        r.sentenceTranslationPending = value.optBoolean("sentenceTranslationPending", false);
        if (messages != null) for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.optJSONObject(i);
            if (m == null) continue;
            Message message = new Message(m.optString("role", ""), m.optString("text", ""));
            message.at = m.optLong("at", 0); r.messages.add(message);
        }
        return r;
    }

    private static JSONArray strings(List<String> values) {
        JSONArray array = new JSONArray();
        for (String value : values) array.put(value);
        return array;
    }

    private static void readCues(JSONArray values, List<LabCue> target) {
        if (values == null) return;
        for (int i = 0; i < values.length(); i++) {
            JSONObject cue = values.optJSONObject(i);
            if (cue == null) { target.clear(); return; }
            target.add(LabCue.from(cue));
        }
    }

    private static void readStrings(JSONArray array, List<String> result) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            Object value = array.opt(i);
            if (value instanceof String) result.add((String) value);
        }
    }

    private static String clean(String value) { return value == null ? "" : value; }
}
