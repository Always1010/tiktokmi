package mi.tiktokmi;

import android.content.Context;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A reading projection; archived provider segments and their timestamps remain unchanged. */
final class LabSubtitleReading {
    private static final long SENTENCE_GAP_MS = 1500;
    private static final String ENDINGS = ".!?。！？", CLOSERS = "\"'”’）)]】」』";
    private static final String ABBREVIATIONS = "|mr|mrs|ms|dr|prof|sr|jr|vs|etc|e.g|i.e|";

    static boolean preferred(Context context) {
        try { return !"original".equals(LabConfig.prefs(context).getString("subtitle_segmentation", "sentence")); }
        catch (ClassCastException corrupt) { return true; }
    }

    static List<LabCue> display(Context context, LabRecord record) {
        return display(record, preferred(context));
    }

    static List<LabCue> display(LabRecord record, boolean sentence) {
        if (record == null) return Collections.emptyList();
        if (!sentence) return record.cues;
        if (savedValid(record)) return record.sentenceCues;
        return project(record.cues);
    }

    static int activeIndex(List<LabCue> cues, long position, boolean playing, boolean holdGaps) {
        int active = LabCue.index(cues, position);
        if (active >= 0 || cues == null || position < 0) return active;
        int previous = -1;
        for (int i = 0; i < cues.size(); i++) {
            LabCue cue = cues.get(i);
            if (cue == null || cue.endMs <= cue.startMs || cue.endMs > position) continue;
            if (previous < 0 || cue.endMs > cues.get(previous).endMs
                || cue.endMs == cues.get(previous).endMs && cue.startMs > cues.get(previous).startMs) previous = i;
        }
        if (previous < 0) return -1;
        return holdGaps || !playing || position - cues.get(previous).endMs < 800 ? previous : -1;
    }

    static boolean savedValid(LabRecord record) {
        if (record == null || record.sentenceCues == null || record.sentenceCues.isEmpty()
            || !fingerprint(record.cues).equals(record.sentenceSourceHash)) return false;
        for (LabCue cue : record.sentenceCues) if (cue == null || clean(cue.text).trim().isEmpty()
            || clean(cue.translation).trim().isEmpty() || cue.endMs <= cue.startMs) return false;
        return sameUnits(translationUnits(record.cues), record.sentenceCues);
    }

    static boolean sameUnits(List<LabCue> left, List<LabCue> right) {
        if (left == null || right == null || left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            LabCue a = left.get(i), b = right.get(i);
            if (a == null || b == null || a.id != b.id || a.startMs != b.startMs || a.endMs != b.endMs
                || !clean(a.text).equals(clean(b.text))
                || (a.sourceIds == null ? b.sourceIds != null : !a.sourceIds.equals(b.sourceIds))) return false;
        }
        return true;
    }

    static String fingerprint(List<LabCue> cues) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            if (cues != null) for (LabCue cue : cues) {
                if (cue == null) { update(digest, "null"); continue; }
                update(digest, Integer.toString(cue.id));
                update(digest, Long.toString(cue.startMs));
                update(digest, Long.toString(cue.endMs));
                update(digest, clean(cue.text));
            }
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) {
                result.append(Character.forDigit((value >>> 4) & 15, 16));
                result.append(Character.forDigit(value & 15, 16));
            }
            return result.toString();
        } catch (Exception unavailable) { throw new IllegalStateException("Subtitle fingerprint unavailable"); }
    }

    private static void update(MessageDigest digest, String value) throws Exception {
        byte[] bytes = value.getBytes("UTF-8");
        int length = bytes.length;
        digest.update((byte) (length >>> 24)); digest.update((byte) (length >>> 16));
        digest.update((byte) (length >>> 8)); digest.update((byte) length); digest.update(bytes);
    }

    static List<LabCue> translationUnits(List<LabCue> cues) {
        return project(cues, false);
    }

    static List<LabCue> project(List<LabCue> cues) { return project(cues, true); }

    private static List<LabCue> project(List<LabCue> cues, boolean translations) {
        List<LabCue> result = new ArrayList<>(), group = new ArrayList<>(), active = new ArrayList<>();
        if (cues == null) return result;
        for (LabCue cue : cues) if (cue != null && !clean(cue.text).trim().isEmpty()) active.add(cue);
        for (int i = 0; i < active.size(); i++) {
            LabCue cue = active.get(i);
            if (!group.isEmpty() && cue.startMs - group.get(group.size() - 1).endMs >= SENTENCE_GAP_MS) {
                append(result, group, translations, cue.startMs);
                group.clear();
            }
            group.add(cue);
            // Sharing a group keeps translated continuations intact. Source punctuation
            // still determines every resulting source sentence and translation request.
            if (endsSentence(cue.text) && (!translations || clean(cue.translation).trim().isEmpty() || endsSentence(cue.translation))) {
                append(result, group, translations, i + 1 < active.size() ? active.get(i + 1).startMs : cue.endMs);
                group.clear();
            }
        }
        if (!group.isEmpty()) append(result, group, translations, group.get(group.size() - 1).endMs);
        return result;
    }

    private static void append(List<LabCue> result, List<LabCue> group, boolean translations, long nextStart) {
        if (group.isEmpty()) return;
        Track source = new Track(group, false, nextStart);
        List<Range> ranges = sentences(source.text);
        boolean complete = translations;
        for (LabCue cue : group) if (clean(cue.translation).trim().isEmpty()) complete = false;
        Track chinese = complete ? new Track(group, true, nextStart) : null;
        List<Range> translated = chinese == null ? Collections.<Range>emptyList() : sentences(chinese.text);
        for (int i = 0; i < ranges.size(); i++) {
            Range range = ranges.get(i);
            long start = source.time(range.start, false), end = source.time(range.end, true);
            LabCue cue = new LabCue(result.size() + 1, start, Math.max(start + 1, end),
                source.text.substring(range.start, range.end), "");
            for (Piece piece : source.pieces) if (piece.start < range.end && piece.end > range.start)
                cue.sourceIds.add(piece.cue.id);
            if (chinese != null) {
                StringBuilder text = new StringBuilder();
                for (int j = 0; j < translated.size(); j++) {
                    Range target = translated.get(j);
                    boolean matches = translated.size() == ranges.size() ? i == j
                        : chinese.anchor(target.start, false) < source.anchor(range.end, true)
                        && chinese.anchor(target.end, true) > source.anchor(range.start, false);
                    if (matches) text.append(chinese.text.substring(target.start, target.end));
                }
                cue.translation = text.toString();
            }
            result.add(cue);
        }
    }

    private static final class Range {
        final int start, end; final boolean complete;
        Range(int start, int end, boolean complete) { this.start = start; this.end = end; this.complete = complete; }
    }

    private static final class Piece {
        final LabCue cue; final int start, end; final long nextStart;
        Piece(LabCue cue, int start, int end, long nextStart) {
            this.cue = cue; this.start = start; this.end = end; this.nextStart = nextStart;
        }
    }

    private static final class Track {
        final String text; final List<Piece> pieces = new ArrayList<>();
        Track(List<LabCue> cues, boolean translated, long nextStart) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < cues.size(); i++) {
                LabCue cue = cues.get(i);
                String part = clean(translated ? cue.translation : cue.text).trim();
                if (text.length() > 0 && !(isCjk(text.charAt(text.length() - 1)) && isCjk(part.charAt(0)))) text.append(' ');
                int start = text.length(); text.append(part);
                pieces.add(new Piece(cue, start, text.length(), i + 1 < cues.size() ? cues.get(i + 1).startMs : nextStart));
            }
            this.text = text.toString();
        }
        int pieceIndex(int offset, boolean end) {
            if (end) { for (int i = pieces.size() - 1; i >= 0; i--) if (pieces.get(i).start < offset) return i; }
            else { for (int i = 0; i < pieces.size(); i++) if (pieces.get(i).end > offset) return i; }
            return end ? pieces.size() - 1 : 0;
        }
        long time(int offset, boolean end) {
            Piece piece = pieces.get(pieceIndex(offset, end));
            double fraction = (offset - piece.start) / (double) (piece.end - piece.start);
            if (fraction >= 1) return piece.cue.endMs;
            // Internal boundaries are estimates from segment text, never word timestamps.
            long limit = Math.max(piece.cue.startMs, Math.min(piece.cue.endMs, piece.nextStart));
            return piece.cue.startMs + Math.round((limit - piece.cue.startMs) * Math.max(0, fraction));
        }
        double anchor(int offset, boolean end) {
            int index = pieceIndex(offset, end); Piece piece = pieces.get(index);
            return index + Math.max(0, Math.min(1, (offset - piece.start) / (double) (piece.end - piece.start)));
        }
    }

    private static boolean isCjk(char value) {
        return value >= '\u2E80' && value <= '\u9FFF' || value >= '\uF900' && value <= '\uFAFF'
            || "。！？，”’」』".indexOf(value) >= 0;
    }

    private static List<Range> sentences(String text) {
        List<Range> result = new ArrayList<>();
        int start = 0, index = 0;
        while (index < text.length()) {
            if (Character.isWhitespace(text.charAt(index)) && index == start) { start++; index++; continue; }
            if (!isSentenceEnd(text, index)) { index++; continue; }
            int end = index + 1;
            while (end < text.length() && (ENDINGS.indexOf(text.charAt(end)) >= 0 || CLOSERS.indexOf(text.charAt(end)) >= 0)) end++;
            result.add(new Range(start, end, true)); start = end; index = end;
        }
        int end = text.length(); while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        if (start < end) result.add(new Range(start, end, false));
        return result;
    }

    private static boolean isSentenceEnd(String text, int index) {
        char value = text.charAt(index);
        if (ENDINGS.indexOf(value) < 0) return false;
        if (value != '.') return true;
        char previous = index > 0 ? text.charAt(index - 1) : 0;
        char next = index + 1 < text.length() ? text.charAt(index + 1) : 0;
        if (previous == '.' || next == '.') {
            int after = index; while (after < text.length() && text.charAt(after) == '.') after++;
            while (after < text.length() && (Character.isWhitespace(text.charAt(after)) || CLOSERS.indexOf(text.charAt(after)) >= 0)) after++;
            if (after < text.length() && Character.isLowerCase(text.charAt(after))) return false;
        }
        if (Character.isDigit(previous) && Character.isDigit(next)) return false;
        if (Character.isLetter(previous) && Character.isLetterOrDigit(next)) return false;
        int wordStart = index;
        while (wordStart > 0 && (Character.isLetter(text.charAt(wordStart - 1)) || text.charAt(wordStart - 1) == '.')) wordStart--;
        String word = text.substring(wordStart, index);
        if (ABBREVIATIONS.contains("|" + word.toLowerCase(Locale.ROOT) + "|")) return false;
        if (word.length() == 1 && word.charAt(0) >= 'A' && word.charAt(0) <= 'Z' && !word.equals("I")) return false;
        if (word.indexOf('.') >= 0) {
            String[] initials = word.split("\\.", -1); boolean all = true;
            for (String initial : initials) if (initial.length() != 1 || !Character.isLetter(initial.charAt(0))) all = false;
            if (all) return false;
        }
        return true;
    }

    private static boolean endsSentence(String text) {
        List<Range> ranges = sentences(clean(text).trim());
        return !ranges.isEmpty() && ranges.get(ranges.size() - 1).complete;
    }

    private static String clean(String value) { return value == null ? "" : value; }
}
