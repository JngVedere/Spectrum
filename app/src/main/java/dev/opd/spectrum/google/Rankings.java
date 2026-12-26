package dev.opd.spectrum.google;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What Korea searches for now, read from public pages. Each reader throws or returns nothing when a page changes. */
public final class Rankings {
    private Rankings() {}

    /** A search word with its count or change, or (with an ID) a game. */
    public record Row(String name, String value, String detail, String icon, String id) {
        Row(String name, String value) {
            this(name, value, "", "", "");
        }
    }

    private static final Pattern TREND = Pattern.compile("<item>\\s*<title>(.*?)</title>.*?<ht:approx_traffic>(.*?)</ht:approx_traffic>", Pattern.DOTALL);

    /** Google Trends' RSS feed: newest first there, most searched first here. */
    public static List<Row> google(String rss) {
        List<Row> rows = new ArrayList<>();
        for (Matcher m = TREND.matcher(rss); m.find(); ) rows.add(new Row(unescape(m.group(1)), PlayStore.installs(m.group(2))));
        rows.sort(Comparator.comparingLong(row -> -number(row.value)));
        return rows;
    }

    /** Signal (signal.bz), an independent real-time ranking. Naver has had none since 2021. */
    public static List<Row> signal(String answer) throws JSONException {
        JSONArray words = new JSONObject(answer).getJSONArray("top10");
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < words.length(); i++) {
            JSONObject word = words.getJSONObject(i);
            rows.add(new Row(word.getString("keyword"), switch (word.optString("state")) {
                case "n" -> "NEW";
                case "+" -> "▲";
                case "-" -> "▼";
                default -> "";
            }));
        }
        return rows;
    }

    /** The request that Google Trends' first answer allows for the YouTube search words: {request, token}. */
    public static String[] youtubeRequest(String explore) throws JSONException {
        JSONArray widgets = new JSONObject(explore.substring(explore.indexOf('{'))).getJSONArray("widgets");
        for (int i = 0; i < widgets.length(); i++) {
            JSONObject widget = widgets.getJSONObject(i);
            if (widget.optString("id").equals("RELATED_QUERIES")) return new String[] {widget.getJSONObject("request").toString(), widget.getString("token")};
        }
        throw new JSONException("no YouTube words");
    }

    /** The second list is what rose most in a week; the first is always "노래", "먹방" and so on. */
    public static List<Row> youtube(String related) throws JSONException {
        JSONArray words = new JSONObject(related.substring(related.indexOf('{'))).getJSONObject("default")
                .getJSONArray("rankedList").getJSONObject(1).getJSONArray("rankedKeyword");
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < words.length(); i++) rows.add(new Row(words.getJSONObject(i).getString("query"), words.getJSONObject(i).optString("formattedValue")));
        return rows;
    }

    /** Google Play's free games chart; the value is the developer. */
    public static List<Row> games(String page) {
        List<Row> rows = new ArrayList<>();
        for (PlayStore.App app : PlayStore.chart(page)) {
            String score = app.score().isEmpty() ? "" : "★ " + app.score() + " · ";
            rows.add(new Row(app.name(), app.developer(), score + app.installs(), app.icon(), app.id()));
        }
        return rows;
    }

    private static long number(String count) {
        String digits = count.replaceAll("\\D", "");
        return digits.isEmpty() || digits.length() > 9 ? 0 : Long.parseLong(digits) * (count.contains("만") ? 10_000 : 1);
    }

    private static String unescape(String xml) {
        return xml.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&");
    }
}
