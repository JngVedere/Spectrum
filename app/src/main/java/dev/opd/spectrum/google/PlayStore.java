package dev.opd.spectrum.google;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;

/** Play Store search results, read from the data inside its web page: Google has no public search API. */
public final class PlayStore {
    private PlayStore() {}

    public record App(String id, String name, String icon, String score, String installs, String developer) {}

    private static final String DATA = "AF_initDataCallback({", START = "data:", END = ", sideChannel: {}});";

    /** Best match first; empty when the page has no apps, or a layout this doesn't know. */
    public static List<App> parse(String page) {
        return read(page, false);
    }

    /** The free chart of the games page, whose other sections are ads and picks. */
    public static List<App> chart(String page) {
        return read(page, true);
    }

    private static List<App> read(String page, boolean chart) {
        Map<String, App> found = new LinkedHashMap<>();
        for (int at = page.indexOf(DATA); at >= 0; at = page.indexOf(DATA, at + 1)) {
            int start = page.indexOf(START, at), end = page.indexOf(END, at);
            if (start < 0 || end < start) continue;
            try {
                JSONArray data = new JSONArray(page.substring(start + START.length(), end));
                if (chart) chart(data, found);
                else collect(data, found);
            } catch (JSONException ignored) {
                // Another kind of block.
            }
        }
        return new ArrayList<>(found.values());
    }

    private static void collect(JSONArray node, Map<String, App> found) {
        App app = listed(node);
        if (app == null) app = featured(node);
        if (app != null) {
            found.putIfAbsent(app.id, app);
            return;
        }
        for (int i = 0; i < node.length(); i++) if (node.opt(i) instanceof JSONArray child) collect(child, found);
    }

    /** The chart's apps come right after the section with its tabs. */
    private static void chart(JSONArray node, Map<String, App> found) {
        for (int i = 0; i < node.length() && found.isEmpty(); i++) {
            if (!(node.opt(i) instanceof JSONArray child) || !child.toString().contains("\"apps_topselling_free\"")) continue;
            chart(child, found);
            if (found.isEmpty() && node.opt(i + 1) instanceof JSONArray next) collect(next, found);
        }
    }

    private static App listed(JSONArray app) {
        String id = text(app, 0, 0), name = text(app, 3), icon = text(app, 1, 3, 2);
        return id.indexOf('.') < 0 || name.isEmpty() || !icon.startsWith("https://") ? null
                : new App(id, name, icon, text(app, 4, 0), installs(text(app, 15)), text(app, 14));
    }

    /** The large card for the app that was searched by name. */
    private static App featured(JSONArray app) {
        String name = text(app, 0, 0), icon = text(app, 95, 0, 3, 2), link = text(app, 41, 0, 2);
        int id = link.indexOf("details?id=");
        return id < 0 || name.isEmpty() || !icon.startsWith("https://") ? null
                : new App(link.substring(id + 11).split("&")[0], name, icon, text(app, 51, 0, 0), installs(text(app, 13, 0)), text(app, 68, 0));
    }

    private static String text(JSONArray node, int... path) {
        Object value = node;
        for (int i : path) value = value instanceof JSONArray array ? array.opt(i) : null;
        return value instanceof String text ? text : "";
    }

    /** "10,000,000+" as "1,000만+". */
    static String installs(String count) {
        String digits = count.replaceAll("\\D", "");
        if (digits.length() < 5 || digits.length() > 15) return count;
        long n = Long.parseLong(digits);
        return n >= 100_000_000 ? String.format(Locale.ROOT, "%,d억+", n / 100_000_000) : String.format(Locale.ROOT, "%,d만+", n / 10_000);
    }
}
