package mi.tiktokmi;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits display copies only; saved cues and their translations remain intact. */
final class LabSubtitlePages {
    interface Fits { boolean fits(String chinese, String original); }
    private LabSubtitlePages() { }
    static List<String[]> split(String chinese, String original, Fits fits) {
        List<String> zh = characters(chinese), source = new ArrayList<>();
        Matcher words = Pattern.compile("\\s*\\S+\\s*|\\s+").matcher(original);
        while (words.find()) source.add(words.group());
        List<String[]> result = search(zh, source, fits);
        if (result != null) return result;
        // An unbroken URL or identifier may need a character boundary as well.
        source = characters(original); result = search(zh, source, fits);
        return result != null ? result : partition(zh, source, Math.max(1, Math.max(zh.size(), source.size())), null);
    }
    private static List<String[]> search(List<String> zh, List<String> source, Fits fits) {
        int maximum = Math.max(1, Math.max(zh.size(), source.size())), high = 1, low = 1;
        List<String[]> result = partition(zh, source, high, fits);
        while (result == null && high < maximum) { low = high + 1; high = high > maximum / 2 ? maximum : high * 2; result = partition(zh, source, high, fits); }
        if (result == null) return null;
        while (low < high) {
            int middle = low + (high - low) / 2; List<String[]> candidate = partition(zh, source, middle, fits);
            if (candidate == null) low = middle + 1; else { high = middle; result = candidate; }
        }
        return result;
    }
    private static List<String[]> partition(List<String> zh, List<String> source, int count, Fits fits) {
        List<String[]> pages = new ArrayList<>();
        for (int page = 0; page < count; page++) {
            String[] pair = {join(zh, (int)((long)page * zh.size() / count), (int)((long)(page + 1) * zh.size() / count)), join(source, (int)((long)page * source.size() / count), (int)((long)(page + 1) * source.size() / count))};
            if (fits != null && !fits.fits(pair[0], pair[1])) return null; pages.add(pair);
        }
        return pages;
    }
    private static List<String> characters(String text) {
        List<String> values = new ArrayList<>();
        for (int at = 0; at < text.length();) { int next = text.offsetByCodePoints(at, 1); values.add(text.substring(at, next)); at = next; }
        return values;
    }
    private static String join(List<String> values, int start, int end) { StringBuilder result = new StringBuilder(); for (int i = start; i < end; i++) result.append(values.get(i)); return result.toString(); }
}
