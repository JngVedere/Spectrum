// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import static dev.opd.spectrum.Lang.tr;

import java.util.*;
import java.util.regex.*;

/**
 * The Google integration settings: system properties written by root from Spectrum and read by
 * the hooks in system_server, Settings, SystemUI, the launcher and the Google app. Free of Android types so
 * the page, the hooks and the JVM tests share one set of names, ranges and defaults.
 *
 * <p>Every switch is off until the user turns it on. An unset or invalid property reads as its
 * default, so a hook never acts on a value Spectrum didn't write.
 */
public final class GoogleSettings {
  private GoogleSettings() {}

  public static final String PREFIX = "persist.spectrum.google.";
  public static final String GOOGLE = "com.google.android.googlequicksearchbox";
  public static final String GMS = "com.google.android.gms";

  /** Gesture-bar long-press opens Circle to Search; also spoofs a Pixel inside the Google app. */
  public static final String CTS = PREFIX + "cts";

  /** Long-press hold time in ms; 0 keeps ColorOS's own 800 ms. */
  public static final String HOLD = PREFIX + "hold";

  /** Wait between the long-press and opening the search, in ms. */
  public static final String DELAY = PREFIX + "delay";

  /** How much larger the long-press area is than ColorOS's: dp above it, five times that on each side. */
  public static final String AREA = PREFIX + "area";

  /** Bottom-left / bottom-right corner inward swipe opens the default digital assistant. */
  public static final String CORNER_ASSIST = PREFIX + "cornerassist";

  /** "Hey Google": hotword permissions and keeping Google as the voice service. */
  public static final String HOTWORD = PREFIX + "hotword";

  /** Holding the power button opens the default assistant instead of Breeno. */
  public static final String POWER_KEY = PREFIX + "powerkey";

  /** Tapping the home screen's page indicator opens Gemini where ColorOS would open Breeno. */
  public static final String INDICATOR = PREFIX + "indicator";

  /** Stop the HeyTap app store disabling or hiding Google's core apps. */
  public static final String GUARD = PREFIX + "guard";

  /** Tell apps other than OPPO's own that this isn't a China device. */
  public static final String GLOBAL = PREFIX + "global";

  /** Show the built-in Google services row on the ColorOS Settings home page. */
  public static final String HOMEPAGE = PREFIX + "homepage";

  public static final String CHINA_FLAG = "cn.google.services";

  private static final Pattern OPPO = Pattern.compile(".*\\b(oplus|coloros|heytap|oppo|nearme|opos)\\b.*"), NUMBER = Pattern.compile("\\d{1,5}"),
      SAVED = Pattern.compile("^\\[(" + Pattern.quote(PREFIX) + "[a-z]+)\\]: \\[([^\\]]*)\\]$", Pattern.MULTILINE);

  /** OPPO's own apps use the China flag to find Google services, so they keep seeing it. Takes a uid's name. */
  public static boolean isOppo(String name) {
    return OPPO.matcher(name).matches();
  }

  public static boolean skipBreenoQuickStart(String wakeWord, boolean breenoEnabled) {
    return "0".equals(wakeWord) || ("1".equals(wakeWord) && !breenoEnabled);
  }

  public static final int STOCK_HOLD_MS = 800;
  public static final int DEFAULT_DELAY_MS = 250;

  /** Every key, in the order the page and the status output use. */
  public static final List<String> KEYS =
      Collections.unmodifiableList(
          Arrays.asList(CTS, HOLD, DELAY, AREA, CORNER_ASSIST, HOTWORD, POWER_KEY, INDICATOR, GUARD, GLOBAL, HOMEPAGE));

  public static boolean isSwitch(String key) {
    return key.equals(CTS)
        || key.equals(CORNER_ASSIST)
        || key.equals(HOTWORD)
        || key.equals(POWER_KEY)
        || key.equals(INDICATOR)
        || key.equals(GUARD)
        || key.equals(GLOBAL)
        || key.equals(HOMEPAGE);
  }

  public static int defaultValue(String key) {
    known(key);
    if (key.equals(DELAY)) return DEFAULT_DELAY_MS;
    return 0;
  }

  /** Whether a value may be written for a key. Times outside the range are refused, not clamped. */
  public static boolean valid(String key, int value) {
    known(key);
    if (isSwitch(key)) return value == 0 || value == 1;
    if (key.equals(HOLD)) return value == 0 || (value >= 150 && value <= 2000);
    if (key.equals(AREA)) return value >= 0 && value <= 16;
    return value >= 0 && value <= 2000; // DELAY
  }

  /**
   * How far to move a touch that lands just outside the gesture bar's own area (22 dp high, as wide
   * as the bar) so that it falls inside; {0, 0} for every other touch.
   */
  public static float[] nudge(float x, float y, int width, int height, int bar, float density, int area) {
    float top = height - Math.round(22 * density), side = x - width / 2f;
    float over = Math.abs(side) - (bar / 2f - 1), above = top - y;
    if (area <= 0 || bar <= 0 || over > 5 * area * density || above > area * density) return new float[] {0, 0};
    return new float[] {over > 0 ? -Math.signum(side) * over : 0, above > 0 ? above : 0};
  }

  /** Throws unless a value may be written for a key. Call before any shell interpolation. */
  public static void check(String key, int value) {
    if (!valid(key, value))
      throw new IllegalArgumentException("Unsupported value " + value + " for " + key);
  }

  /** A raw property value as the hooks read it: unset, malformed or out of range → default. */
  public static int value(String key, String raw) {
    if (raw != null && NUMBER.matcher(raw).matches()) {
      int v = Integer.parseInt(raw);
      if (valid(key, v)) return v;
    }
    return defaultValue(key);
  }

  /** Reads `getprop` output into key → raw value for Spectrum's Google properties only. */
  public static Map<String, String> parseGetprop(String out) {
    Map<String, String> raw = new HashMap<>();
    Matcher m = SAVED.matcher(out);
    while (m.find()) if (KEYS.contains(m.group(1))) raw.put(m.group(1), m.group(2));
    return raw;
  }

  /** Effective values: what the hooks would act on for this `getprop` output. */
  public static Map<String, Integer> effective(Map<String, String> raw) {
    Map<String, Integer> out = new LinkedHashMap<>();
    for (String key : KEYS) out.put(key, value(key, raw.get(key)));
    return out;
  }

  /** Registered credential providers need not be primary; a selected transport need not be running. */
  public static String services(String report) {
    Map<String, String> fields = new HashMap<>();
    for (String line : report.split("\n")) {
      int sep = line.indexOf('=');
      if (sep > 0) fields.put(line.substring(0, sep), line.substring(sep + 1).trim());
    }
    String backup = switch (fields.getOrDefault("backup", "")) {
      case "Backup Manager currently enabled" -> tr("켜짐");
      case "Backup Manager currently disabled" -> tr("꺼짐");
      default -> tr("미확인");
    };
    return tr("자동 완성: ") + providers(fields.get("autofill_service"))
        + tr("\n비밀번호·패스키 기본: ") + providers(fields.get("credential_service_primary"))
        + tr("\n등록된 공급자: ") + providers(fields.get("credential_service"))
        + tr("\n기기 백업: ") + backup + tr(" · 백업 서비스: ") + providers(fields.get("transport"));
  }

  private static String providers(String components) {
    if (components == null || components.isEmpty()) return tr("미확인");
    if (components.equals("null")) return tr("미설정");
    Set<String> names = new LinkedHashSet<>();
    for (String component : components.split(":")) {
      if (!component.matches("[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+")) return tr("미확인");
      String pkg = component.substring(0, component.indexOf('/'));
      names.add(switch (pkg) {
        case GMS -> "Google";
        case "com.coloros.codebook" -> "OPPO CodeBook";
        default -> pkg;
      });
    }
    return String.join(", ", names);
  }

  /** Structured state for callers that branch on running/paused without comparing translated strings. */
  public enum HookState { OFF, RUNNING, REBOOT, PAUSED, OTHER }

  public record Status(HookState kind, String text) {
    public boolean running() { return kind == HookState.RUNNING; }
    public boolean reboot() { return kind == HookState.REBOOT; }
    public boolean paused() { return kind == HookState.PAUSED; }
  }

  /** Shown while CrashGuard keeps a process's hooks out. */
  public static String paused() { return tr("보호를 위해 잠시 꺼짐"); }

  /** Whether a process that runs this switch's hooks is "paused", or waits for a restart after "retry". */
  private static boolean guarded(String word, String key, String report) {
    return Set.of(CTS, CORNER_ASSIST, POWER_KEY).contains(key) && report.contains("\n" + word + "=systemui");
  }

  /** What a saved-on switch is really doing, from the root report: null when it is off. */
  public static String state(String key, String report) {
    return state(key, report, parseGetprop(report));
  }

  /** {@code raw} is parseGetprop(report), for a page that shows several switches. */
  public static String state(String key, String report, Map<String, String> raw) {
    return status(key, report, raw).text();
  }

  /** Structured equivalent of {@link #state(String, String, Map)}. */
  public static Status status(String key, String report, Map<String, String> raw) {
    if (value(key, raw.get(key)) != 1) return new Status(HookState.OFF, null);
    // This switch runs in Settings, not in the system_server boot report.
    if (HOMEPAGE.equals(key)) return new Status(HookState.OTHER, report.contains("\nhomepage=missing")
        ? tr("설정 앱의 Vector 대상을 확인하지 못했습니다. 껐다가 다시 켜세요.")
        : tr("설정 앱 첫 화면에서 확인하세요."));
    String name = key.substring(PREFIX.length());
    String missing = "unknown", loaded = "", assistant = "unknown", problem = null, ctsGlobal = null;
    for (String line : report.split("\n")) {
      line = line.trim();
      if (line.startsWith("gsa=")) problem = line.substring(4);
      if (line.startsWith("assistant=")) assistant = line.substring(10);
      if (line.equals("ember=" + name)) return new Status(HookState.OTHER, tr("Ember에서 같은 기능이 켜져 있어 Ember가 처리합니다."));
      if (line.startsWith("missing=")) missing = line.substring(8).trim();
      if (line.startsWith("loaded=")) loaded = line.substring(7);
      if (line.startsWith("cts=")) ctsGlobal = line.substring(4).trim();
    }
    if (CTS.equals(key) && ctsGlobal != null) {
      if (problem != null) return new Status(HookState.OTHER, "Google · " + problem);
      if (guarded("paused", key, report)) return new Status(HookState.PAUSED, paused() + tr(" · 개요 맨 위에서 다시 켜세요."));
      if (guarded("retry", key, report)) return new Status(HookState.REBOOT, tr("소프트 재부팅하면 동작합니다."));
      return switch (ctsGlobal) {
        case "ready" -> new Status(HookState.RUNNING, tr("동작 중"));
        case "missing" -> new Status(HookState.OTHER, tr("아직 동작하지 않음 · 껐다가 다시 켜면 필요한 Vector 대상을 추가합니다."));
        case "unknown" -> new Status(HookState.OTHER, tr("Vector 상태를 확인하지 못했습니다."));
        default -> new Status(HookState.REBOOT, tr("소프트 재부팅하면 동작합니다."));
      };
    }
    // These two open whatever assistant is chosen, the other three only Google's.
    boolean any = CORNER_ASSIST.equals(key) || POWER_KEY.equals(key), none = assistant.isEmpty() || assistant.equals("null");
    if (problem != null && (any ? none || assistant.startsWith(GOOGLE + "/") : Set.of(CTS, HOTWORD, INDICATOR).contains(key)))
      return new Status(HookState.OTHER, "Google · " + problem);
    if (any && none) return new Status(HookState.OTHER, tr("기본 어시스턴트를 정하면 동작합니다."));
    if (missing.equals("unknown")) return new Status(HookState.OTHER, tr("Vector 상태를 확인하지 못했습니다."));
    if (Arrays.stream(missing.split(" ")).anyMatch(HookTargets.of("gset " + name + " 1")::contains))
      return new Status(HookState.OTHER, tr("아직 동작하지 않음 · 껐다가 다시 켜면 필요한 Vector 대상을 추가합니다."));
    if (guarded("paused", key, report)) return new Status(HookState.PAUSED, paused() + tr(" · 개요 맨 위에서 다시 켜세요."));
    if (guarded("retry", key, report)) return new Status(HookState.REBOOT, tr("소프트 재부팅하면 동작합니다."));
    return Arrays.asList(loaded.trim().split(" ")).contains(name)
        ? new Status(HookState.RUNNING, tr("동작 중"))
        : new Status(HookState.REBOOT, tr("소프트 재부팅하면 동작합니다."));
  }

  private static void known(String key) {
    if (!KEYS.contains(key)) throw new IllegalArgumentException("Unknown Google setting");
  }
}
