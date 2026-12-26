// SPDX-License-Identifier: GPL-3.0-only
// Presets adapted from Ember 1.4.1 (GPL-3.0-only).
package dev.opd.spectrum.google;

import java.util.*;

/** Device identity presets for Netflix HDR10 / Dolby Vision spoofing inside Netflix only. */
public final class NetflixPresets {
  private NetflixPresets() {}

  public record Preset(
      String id,
      String label,
      String note,
      String manufacturer,
      String brand,
      String model,
      String device,
      String product) {}

  public static final String DEFAULT = "oneplus_12";

  public static final List<Preset> ALL =
      List.of(
          new Preset(
              "oppo_find_n3",
              "OPPO Find N3",
              "같은 브랜드(OPPO) · Dolby Vision · HDR10",
              "OPPO",
              "OPPO",
              "CPH2499",
              "OP5958L1",
              "CPH2499"),
          new Preset(
              "lenovo_p12_pro",
              "Lenovo Tab P12 Pro",
              "태블릿 · Dolby Vision · HDR10",
              "LENOVO",
              "Lenovo",
              "Lenovo TB-Q706F",
              "TB-Q706F",
              "TB-Q706F"),
          new Preset(
              "galaxy_tab_s9_ultra",
              "Galaxy Tab S9 Ultra",
              "태블릿 · HDR10",
              "samsung",
              "samsung",
              "SM-X910",
              "gts9uwifi",
              "gts9uwifixx"),
          new Preset(
              "xiaomi_pad_6",
              "Xiaomi Pad 6",
              "글로벌 태블릿 · Dolby Vision · HDR10",
              "Xiaomi",
              "Xiaomi",
              "23043RP34G",
              "pipa",
              "pipa_global"),
          new Preset(
              "oneplus_12",
              "OnePlus 12",
              "OPLUS 계열 · Dolby Vision · HDR10",
              "OnePlus",
              "OnePlus",
              "CPH2581",
              "OP5929L1",
              "CPH2581"),
          new Preset(
              "pixel_9_pro",
              "Pixel 9 Pro",
              "HDR10",
              "Google",
              "google",
              "Pixel 9 Pro",
              "caiman",
              "caiman"));

  private static final Map<String, Preset> BY_ID;

  static {
    Map<String, Preset> map = new LinkedHashMap<>();
    for (Preset p : ALL) map.put(p.id, p);
    BY_ID = Collections.unmodifiableMap(map);
  }

  /** Active preset for a saved property value, or null when off. Legacy "1" maps to OnePlus 12. */
  public static Preset find(String raw) {
    if (raw == null) return null;
    String key = raw.trim();
    if ("1".equals(key)) return BY_ID.get(DEFAULT);
    return BY_ID.get(key);
  }

  /** Parses the first line of {@code tools.sh netflix} ("on <id>" or "off"). */
  public static Preset fromReport(String report) {
    if (report == null) return null;
    String first = report.split("\n", 2)[0].trim();
    if (!first.startsWith("on ")) return first.equals("on") ? BY_ID.get(DEFAULT) : null;
    return find(first.substring(3));
  }

  public static Preset orDefault(String id) {
    Preset p = find(id);
    return p != null ? p : BY_ID.get(DEFAULT);
  }
}
