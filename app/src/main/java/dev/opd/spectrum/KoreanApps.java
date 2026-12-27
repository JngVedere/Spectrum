package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** The apps "한국어 보완" leaves alone. Kept as the ones left out, so an app that a later list adds is translated too. */
final class KoreanApps {
    private static final String SEARCH = "com.heytap.quicksearchbox", WIDGETS = "com.coloros.assistantscreen";

    private KoreanApps() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("kept", Context.MODE_PRIVATE);
    }

    static Set<String> skipped(Context context) {
        return Set.copyOf(prefs(context).getStringSet("koreanskip", Set.of()));
    }

    static void skip(Context context, Set<String> apps) throws IOException {
        if (!prefs(context).edit().putStringSet("koreanskip", Set.copyOf(apps)).commit()) throw new IOException(tr("목록을 저장하지 못했습니다. 바뀐 것은 없습니다."));
    }

    /** Each app in the list and how many texts it has there. */
    static Map<String, Integer> texts(String list) {
        Map<String, Integer> texts = new LinkedHashMap<>();
        String app = null;
        for (String line : list.split("\n")) {
            if (line.startsWith("@")) texts.put(app = line.substring(1), 0);
            else if (app != null && !line.isEmpty()) texts.merge(app, 1, Integer::sum);
        }
        return texts;
    }

    static String without(String list, Set<String> skipped) {
        if (skipped.isEmpty()) return list;
        StringBuilder rest = new StringBuilder();
        boolean keep = true;
        for (String line : list.split("\n")) {
            if (line.startsWith("@")) keep = !skipped.contains(line.substring(1));
            if (keep) rest.append(line).append('\n');
        }
        return rest.toString();
    }

    /** The hooks that stay off with their app, as tools.sh and SearchHooks read them: s for the search, AI search and help apps, w for the widget page. */
    static String off(Set<String> skipped) {
        return (skipped.contains(SEARCH) ? "s" : "") + (skipped.contains(WIDGETS) ? "w" : "");
    }

    /** What an app's row says. */
    static String detail(String app, int texts) {
        return tr("문구 %s개", String.format("%,d", texts)) + (app.equals(SEARCH) ? "  ·  " + tr("AI 검색과 도움말 포함") : "");
    }
}
