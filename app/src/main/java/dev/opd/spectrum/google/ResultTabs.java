// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The web tabs of OPPO's search results that can be switched off, with Google as one more. */
public final class ResultTabs {
  private ResultTabs() {}

  public static final String GOOGLE = "google";
  /** Setting → name. */
  public static final Map<String, String> TABS = new LinkedHashMap<>();
  /** Setting → the app's ids for the tab. It turns "baidu" into "web" when there is no "web". */
  private static final Map<String, List<String>> IDS = Map.of(
      "result_tab_google", List.of(ResultTabs.GOOGLE),
      "result_tab_rednote", List.of("xhs"),
      "result_tab_baidu", List.of("web", "baidu", "baidu1"),
      "result_tab_bilibili", List.of("bilibili"));

  static {
    TABS.put("result_tab_google", "Google");
    TABS.put("result_tab_rednote", "rednote");
    TABS.put("result_tab_baidu", "Baidu");
    TABS.put("result_tab_bilibili", "bilibili");
  }

  /** The app's saved tab list with Google after the Apps tab, without the switched-off ones; a list it can't read stays as it is. */
  public static String of(String saved, Collection<String> off) {
    if (saved == null || saved.isEmpty()) return saved;
    try {
      JSONObject config = new JSONObject(saved);
      JSONArray all = new JSONArray(config.optString("tabItems")), left = new JSONArray();
      for (int i = 0; i < all.length(); i++) {
        String id = all.getJSONObject(i).optString("tabId");
        if (off.stream().noneMatch(key -> IDS.get(key).contains(id))) left.put(all.get(i));
        if (id.equals("app") && !off.contains("result_tab_google"))
          left.put(new JSONObject().put("tabId", GOOGLE).put("name", "Google").put("type", "h5").put("url", "https://www.google.com/search?q="));
      }
      return config.put("tabItems", left).toString();
    } catch (JSONException e) {
      return saved;
    }
  }
}
