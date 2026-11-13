package mi.tiktokmi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A playback session retains the order of the results it was opened from. */
final class LabVideoQueue {
    final String scope;
    final List<String> ids;
    private int index;

    LabVideoQueue(String scope, List<String> ids, String selected) {
        this.scope = scope;
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (ids != null) for (String id : ids) if (id != null && !id.isEmpty() && id.length() <= 512) unique.add(id);
        this.ids = Collections.unmodifiableList(new ArrayList<>(unique));
        index = Math.max(0, this.ids.indexOf(selected));
    }
    String id() { return ids.isEmpty() ? "" : ids.get(index); }
    int index() { return index; }
    boolean canMove(int delta) { return index + delta >= 0 && index + delta < ids.size(); }
    boolean move(int delta) { if (!canMove(delta)) return false; index += delta; return true; }
    static List<LabRecord> filter(List<LabRecord> records, Set<String> offline, String filter, String tag, String query) {
        List<LabRecord> result = new ArrayList<>(); String needle = query.trim().toLowerCase(Locale.ROOT);
        for (LabRecord item : records) {
            if (filter.equals("favorites") && !item.favorite || filter.equals("offline") && !offline.contains(item.id)
                    || !tag.isEmpty() && !item.tags.contains(tag)) continue;
            String text = item.title + "\n" + item.author + "\n" + item.tags + "\n" + item.transcript + "\n" + item.summary + "\n" + item.visualSummary;
            if (needle.isEmpty() || text.toLowerCase(Locale.ROOT).contains(needle)) result.add(item);
        }
        return result;
    }
}
