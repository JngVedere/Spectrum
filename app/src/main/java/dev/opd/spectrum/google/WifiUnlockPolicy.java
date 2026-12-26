// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import static dev.opd.spectrum.Lang.tr;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trusted Wi-Fi unlock rules shared by system_server/SystemUI hooks, the root probe, UI and JVM tests.
 * Stores only truncated SHA-256(ssid|bssid|securityType) hashes so home BSSIDs/SSIDs never sit in getprop.
 */
public final class WifiUnlockPolicy {
  private WifiUnlockPolicy() {}

  public static final String PROP = "persist.spectrum.wifi.unlock";
  public static final int MAX_TOKENS = 6;

  // WifiInfo.SECURITY_TYPE_* values from Android 12-17.
  public static final int SEC_UNKNOWN = -1;
  public static final int SEC_OPEN = 0;
  public static final int SEC_WEP = 1;
  public static final int SEC_PSK = 2;
  public static final int SEC_EAP = 3;
  public static final int SEC_SAE = 4;
  public static final int SEC_EAP_WPA3_192 = 5;
  public static final int SEC_OWE = 6;
  public static final int SEC_WAPI_PSK = 7;
  public static final int SEC_WAPI_CERT = 8;
  public static final int SEC_EAP_WPA3 = 9;
  public static final int SEC_OSEN = 10;
  public static final int SEC_PASSPOINT_R1_R2 = 11;
  public static final int SEC_PASSPOINT_R3 = 12;
  public static final int SEC_DPP = 13;

  public record Probe(String token, int securityType, String reason) {}

  /** Only authenticated encrypted Wi-Fi types are allowed; OPEN, WEP, OWE and unknown are rejected. */
  public static boolean isSecureType(int securityType) {
    return switch (securityType) {
      case SEC_PSK, SEC_EAP, SEC_SAE, SEC_EAP_WPA3_192, SEC_WAPI_PSK, SEC_WAPI_CERT,
          SEC_EAP_WPA3, SEC_OSEN, SEC_PASSPOINT_R1_R2, SEC_PASSPOINT_R3, SEC_DPP -> true;
      default -> false;
    };
  }

  public static String securityLabel(int securityType) {
    return switch (securityType) {
      case SEC_OPEN -> tr("개방형(Open)");
      case SEC_WEP -> tr("WEP(취약)");
      case SEC_OWE -> tr("개방형(OWE)");
      case SEC_PSK -> "WPA2 (PSK)";
      case SEC_SAE -> "WPA3 (SAE)";
      case SEC_EAP, SEC_EAP_WPA3, SEC_EAP_WPA3_192 -> "WPA2/3 Enterprise";
      case SEC_WAPI_PSK, SEC_WAPI_CERT -> "WAPI";
      case SEC_OSEN -> "OSEN";
      case SEC_PASSPOINT_R1_R2, SEC_PASSPOINT_R3 -> "Passpoint";
      case SEC_DPP -> "Wi-Fi Easy Connect";
      default -> tr("알 수 없음");
    };
  }

  /** Strips one pair of surrounding quotes and rejects redacted or malformed SSIDs. */
  public static String normalizeSsid(String raw) {
    if (raw == null || raw.isEmpty()) return null;
    String s = raw;
    if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
    if (s.isEmpty() || "<unknown ssid>".equalsIgnoreCase(s) || "0x".equalsIgnoreCase(s)) return null;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f || c == '|') return null;
    }
    return s;
  }

  /** Lowercases a unicast MAC and rejects Android's redacted default and broadcast/zero addresses. */
  public static String normalizeBssid(String raw) {
    if (raw == null) return null;
    String b = raw.trim().toLowerCase(Locale.ROOT);
    if (!b.matches("([0-9a-f]{2}:){5}[0-9a-f]{2}")) return null;
    if (b.equals("00:00:00:00:00:00") || b.equals("02:00:00:00:00:00") || b.equals("ff:ff:ff:ff:ff:ff")) return null;
    int first = Integer.parseInt(b.substring(0, 2), 16);
    if ((first & 1) != 0) return null; // Multicast bit is never a valid AP BSSID.
    return b;
  }

  /** 12-hex SHA-256 fingerprint binding SSID, BSSID and security type, or null if untrustworthy. */
  public static String token(String ssid, String bssid, int securityType) {
    String cleanSsid = normalizeSsid(ssid);
    String cleanBssid = normalizeBssid(bssid);
    if (cleanSsid == null || cleanBssid == null || !isSecureType(securityType)) return null;
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] digest = md.digest((cleanSsid + "|" + cleanBssid + "|" + securityType).getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder(12);
      for (int i = 0; i < 6; i++) hex.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
      return hex.toString();
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  public static boolean isValidToken(String token) {
    return token != null && token.matches("[0-9a-f]{12}");
  }

  /** Fails closed: any corrupt, duplicate, or oversized property value reads as empty. */
  public static List<String> parseTokens(String raw) {
    if (raw == null || raw.isEmpty()) return List.of();
    String[] parts = raw.split(",", -1);
    if (parts.length > MAX_TOKENS) return List.of();
    List<String> out = new ArrayList<>(parts.length);
    Set<String> seen = new HashSet<>();
    for (String p : parts) {
      if (!isValidToken(p) || !seen.add(p)) return List.of();
      out.add(p);
    }
    return Collections.unmodifiableList(out);
  }

  public static boolean containsToken(String raw, String token) {
    return isValidToken(token) && parseTokens(raw).contains(token);
  }

  public static boolean matches(String raw, String ssid, String bssid, int securityType) {
    String t = token(ssid, bssid, securityType);
    return t != null && containsToken(raw, t);
  }

  /** Appends one token if not already present; rejects corrupt saved state or more than MAX_TOKENS. */
  public static String addToken(String raw, String token) {
    if (!isValidToken(token)) throw new IllegalArgumentException(tr("올바르지 않은 Wi-Fi 식별값입니다."));
    List<String> existing = parseTokens(raw);
    if (raw != null && !raw.isEmpty() && existing.isEmpty())
      throw new IllegalArgumentException(tr("저장된 Wi-Fi 목록 형식이 손상되었습니다. 모두 끈 뒤 다시 등록하세요."));
    if (existing.contains(token)) return String.join(",", existing);
    if (existing.size() >= MAX_TOKENS)
      throw new IllegalArgumentException(tr("최대 %s개 Wi-Fi까지 등록할 수 있습니다.", MAX_TOKENS));
    List<String> next = new ArrayList<>(existing);
    next.add(token);
    return String.join(",", next);
  }

  public static String removeToken(String raw, String token) {
    List<String> existing = parseTokens(raw);
    List<String> next = new ArrayList<>(existing.size());
    for (String t : existing) if (!t.equals(token)) next.add(t);
    return String.join(",", next);
  }

  private static final Pattern SCANNED = Pattern.compile("\\s*(\\S+)\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\S.*?)\\s+(?:\\[[^\\[\\]\\s]+\\])+\\s*");

  /** Puts the network's name under its token if it is one of {@code tokens}, whichever security type it was saved with. */
  public static void name(Map<String, String> names, List<String> tokens, String ssid, String bssid) {
    for (int type = SEC_PSK; type <= SEC_DPP; type++) {
      String token = token(ssid, bssid, type);
      if (token != null && tokens.contains(token)) names.put(token, normalizeSsid(ssid));
    }
  }

  /** The same for one line of "cmd wifi list-scan-results". */
  public static void nameScanned(Map<String, String> names, List<String> tokens, String line) {
    Matcher m = SCANNED.matcher(line);
    if (m.matches()) name(names, tokens, m.group(2), m.group(1));
  }

  /** Token to network name, from the "name" lines of WifiUnlockRead. */
  public static Map<String, String> parseNames(String report) {
    Map<String, String> names = new HashMap<>();
    for (String line : report.split("\n"))
      if (line.matches("name [0-9a-f]{12} .+")) names.put(line.substring(5, 17), line.substring(18));
    return names;
  }

  /** Parses the end-terminated report from WifiUnlockRead.main(). */
  public static Probe parseProbe(String report) {
    if (report == null) return new Probe(null, SEC_UNKNOWN, "unavailable");
    String token = null, reason = null;
    int security = SEC_UNKNOWN;
    boolean ended = false;
    for (String line : report.split("\n")) {
      String s = line.trim();
      if (s.equals("end")) {
        ended = true;
        break;
      }
      if (s.startsWith("token ")) {
        String v = s.substring(6).trim();
        if (isValidToken(v)) token = v;
      } else if (s.startsWith("security ")) {
        try {
          security = Integer.parseInt(s.substring(9).trim());
        } catch (NumberFormatException ignored) {
          security = SEC_UNKNOWN;
        }
      } else if (s.startsWith("reason ")) {
        reason = s.substring(7).trim();
      }
    }
    if (!ended) return new Probe(null, SEC_UNKNOWN, "unavailable");
    if (token != null && isSecureType(security)) return new Probe(token, security, null);
    return new Probe(null, security, reason == null || reason.isEmpty() ? "unavailable" : reason);
  }
}
