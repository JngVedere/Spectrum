package dev.opd.spectrum;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** Pure allowlist and policy rules for Bluetooth HFP/PBAP/MAP Client phone linking. Shared by hooks and JVM tests. */
public final class PhoneLinkPolicy {
    private PhoneLinkPolicy() {}

    public static final String KEY = "persist.spectrum.bt.phone";
    public static final int MAX_DEVICES = 4;
    public static final int HFP_CLIENT = 16;
    public static final int PBAP_CLIENT = 17;
    public static final int MAP_CLIENT = 18;
    public static final int[] PROFILES = {HFP_CLIENT, PBAP_CLIENT, MAP_CLIENT};

    public static final int POLICY_UNKNOWN = -1;
    public static final int POLICY_ALLOWED = 100;

    // Standard Bluetooth SIG server UUIDs advertised by phones (never by earbuds/headsets).
    public static final String UUID_HFP_AG = "0000111f-0000-1000-8000-00805f9b34fb";
    public static final String UUID_PBAP_PSE = "0000112f-0000-1000-8000-00805f9b34fb";
    public static final String UUID_MAS = "00001132-0000-1000-8000-00805f9b34fb";

    private static final String TOKEN = "[0-9a-f]{12}";
    private static final String MAC = "[0-9A-F]{2}(:[0-9A-F]{2}){5}";

    /** A phone, tablet or laptop by its Bluetooth class; earbuds, pens, desktops and unknown ones are not. */
    public static boolean likelySource(int deviceClass) {
        int major = deviceClass & 0x1F00, minor = deviceClass & 0xFC;
        return major == 0x200 || major == 0x100 && minor != 0x04 && minor != 0x08 && minor != 0x18; // Not a desktop, server or wearable.
    }

    /** 12-hex SHA-256 token of a valid Bluetooth MAC, or null for masked/invalid addresses. */
    public static String token(String mac) {
        if (mac == null) return null;
        String upper = mac.trim().toUpperCase(Locale.ROOT);
        if (!upper.matches(MAC)
                || upper.equals("00:00:00:00:00:00")
                || upper.equals("02:00:00:00:00:00")
                || upper.equals("FF:FF:FF:FF:FF:FF")) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(upper.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(12);
            for (int i = 0; i < 6; i++) out.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Parses comma-separated device tokens. Any invalid entry fails closed and returns an empty list. */
    public static List<String> parseTokens(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String part : raw.split(",", -1)) {
            if (!part.matches(TOKEN) || !out.add(part) || out.size() > MAX_DEVICES) return List.of();
        }
        return new ArrayList<>(out);
    }

    public static String serialize(Collection<String> tokens) {
        if (tokens == null || tokens.isEmpty()) return "";
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String part : tokens) {
            if (part == null || !part.matches(TOKEN) || out.size() >= MAX_DEVICES) return "";
            out.add(part);
        }
        return String.join(",", out);
    }

    public static boolean matchesDevice(String savedRaw, String mac) {
        String id = token(mac);
        return id != null && parseTokens(savedRaw).contains(id);
    }

    /** Client profiles to allow for a remote device advertising {@code remoteUuids}. */
    public static List<Integer> profilesForRemoteUuids(Collection<String> remoteUuids) {
        List<Integer> matched = new ArrayList<>(3);
        if (remoteUuids == null || remoteUuids.isEmpty()) return matched;
        boolean hfp = false, pbap = false, map = false;
        for (String raw : remoteUuids) {
            if (raw == null) continue;
            String uuid = raw.trim().toLowerCase(Locale.ROOT);
            if (UUID_HFP_AG.equals(uuid)) hfp = true;
            else if (UUID_PBAP_PSE.equals(uuid)) pbap = true;
            else if (UUID_MAS.equals(uuid)) map = true;
        }
        if (hfp) matched.add(HFP_CLIENT);
        if (pbap) matched.add(PBAP_CLIENT);
        if (map) matched.add(MAP_CLIENT);
        return matched;
    }

    /** Only promote unset (-1) policies so an explicit user disable (0) is respected. */
    public static boolean shouldPromotePolicy(int currentPolicy) {
        return currentPolicy == POLICY_UNKNOWN;
    }

    /** AudioManager.MODE_RINGTONE or MODE_IN_CALL. Internet calls (3) use the microphone in the usual shared way. */
    public static boolean isCallMode(int mode) {
        return mode == 1 || mode == 2;
    }

    public static boolean isClientProfile(int profile) {
        return profile == HFP_CLIENT || profile == PBAP_CLIENT || profile == MAP_CLIENT;
    }

    /** Replaces hardcoded "iPhone" call labels with a generic phone label for non-iPhone linked devices. */
    public static String replaceIphoneLabel(String text, boolean korean) {
        if (text == null || !text.contains("iPhone")) return text;
        if (korean) return text.replace("iPhones", "휴대전화").replace("iPhone", "휴대전화");
        return text.replace("iPhones", "phones").replace("iPhone", "phone");
    }

    /** Status banner replacing ColorOS's "Communication sharing not connected" card while a chosen phone is linked. */
    public static String connectedBanner(String deviceName, boolean korean) {
        String name = deviceName == null ? "" : deviceName.trim();
        if (name.isEmpty()) name = korean ? "휴대전화" : "phone";
        return korean ? name + "에 연결되었습니다." : "Connected to " + name + ".";
    }

    /** The user's own country where the app falls back to China. */
    public static String homeCountry(String fallback) {
        String home = Locale.getDefault().getCountry();
        return "CN".equals(fallback) && !home.isEmpty() ? home : fallback;
    }

    /** Older conversations cached a Chinese area even though the actual display number is domestic. */
    public static String linkedArea(String area, String displayNumber) {
        Locale locale = Locale.getDefault();
        if ("KR".equals(locale.getCountry()) && Locale.CHINA.getDisplayCountry(locale).equals(area)
                && displayNumber != null && displayNumber.matches("010[- ]?[0-9]{4}[- ]?[0-9]{4}")) {
            return Locale.KOREA.getDisplayCountry(locale);
        }
        return area;
    }

    /** MAP pushes are already seen. Only the download parser sets the wire length, even when FOLDER is absent. */
    public static boolean isLocalMapPush(String folder, int parsedLength, boolean seen) {
        return folder == null && parsedLength == 0 && seen;
    }

    /** Only replace a stale sender on a single-phone tablet with no other SIM, even an inactive one. */
    public static boolean soleSender(int remoteId, List<Integer> subscriptions, String saved) {
        return remoteId > 0 && subscriptions != null && subscriptions.equals(List.of(remoteId))
                && parseTokens(saved).size() == 1;
    }

    /** ColorOS Messages can see Bluetooth mirrors even after their virtual SIM has been removed. */
    public static String syncSelection(String selection, List<Integer> subscriptions) {
        if (selection == null || selection.isBlank() || subscriptions == null) return selection;
        StringBuilder keep = new StringBuilder("(").append(selection)
                .append(") AND (creator IS NULL OR creator <> 'com.android.bluetooth' OR sub_id IS NULL OR sub_id <= 0");
        for (int id : subscriptions) if (id > 0) keep.append(" OR sub_id = ").append(id);
        return keep.append(')').toString();
    }

    /** Joins multipart SMS chunks into one MAP Client body string. */
    public static String joinSmsParts(List<String> parts) {
        if (parts == null || parts.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String part : parts) if (part != null) out.append(part);
        return out.toString();
    }
}
