package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;
import static dev.opd.spectrum.OpdSetting.*;

import android.content.Context;
import android.content.SharedPreferences;
import dev.opd.spectrum.google.GoogleSettings;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Activity-free OpdCTS state controller shared by the panel, quick settings tiles, and home widgets.
 * Every root read/write shares {@link OpdStore#ORIGINALS} and runs on {@link RootControl#WORK}.
 */
final class OpdStore {
    static final String ORIGINALS = "opd-originals";
    static final String WIDGET_PREFS = "opd-widget-state";
    static final String KEY_REFRESH_REQUEST = "refresh_request";

    /** Minimal root surface so JVM tests can exercise every branch without a shell. */
    interface Backend {
        Map<OpdSetting, String> opd(List<OpdSetting> keys) throws IOException, InterruptedException;
        void opdSet(OpdSetting key, String before, String value) throws IOException, InterruptedException;
        String opdRate() throws IOException, InterruptedException;
        OpdRefreshRate.Change opdRateSet(String mode) throws IOException, InterruptedException;
        String tool(String action) throws IOException, InterruptedException;
        String saveGoogle(String key, int value) throws IOException, InterruptedException;
    }

    /** Minimal key-value store abstraction over {@link SharedPreferences} for JVM tests. */
    interface Store {
        boolean contains(String key);
        String get(String key, String fallback);
        boolean putAll(Map<String, String> values);
        boolean removeAll(Iterable<String> keys);
    }

    record ToggleResult(boolean ok, boolean on, boolean unsupported, String error) {}
    record RateResult(OpdRefreshRate.Change change, int hz, String error) {}
    record CtsResult(boolean ok, boolean on, boolean ready, boolean missingTargets, String subtitle, String error) {}

    private OpdStore() {}

    static Backend backend(RootControl root) {
        return new Backend() {
            @Override public Map<OpdSetting, String> opd(List<OpdSetting> keys) throws IOException, InterruptedException { return root.opd(keys); }
            @Override public void opdSet(OpdSetting key, String before, String value) throws IOException, InterruptedException { root.opdSet(key, before, value); }
            @Override public String opdRate() throws IOException, InterruptedException { return root.opdRate(); }
            @Override public OpdRefreshRate.Change opdRateSet(String mode) throws IOException, InterruptedException { return root.opdRateSet(mode); }
            @Override public String tool(String action) throws IOException, InterruptedException { return root.tool(action); }
            @Override public String saveGoogle(String key, int value) throws IOException, InterruptedException { return root.saveGoogle(key, value); }
        };
    }

    static Store store(SharedPreferences prefs) {
        return new Store() {
            @Override public boolean contains(String key) { return prefs.contains(key); }
            @Override public String get(String key, String fallback) { return prefs.getString(key, fallback); }
            @Override public boolean putAll(Map<String, String> values) {
                SharedPreferences.Editor edit = prefs.edit();
                values.forEach(edit::putString);
                return edit.commit();
            }
            @Override public boolean removeAll(Iterable<String> keys) {
                SharedPreferences.Editor edit = prefs.edit();
                for (String key : keys) edit.remove(key);
                return edit.commit();
            }
        };
    }

    static Store originalsStore(Context context) {
        return store(context.getApplicationContext().getSharedPreferences(ORIGINALS, Context.MODE_PRIVATE));
    }

    static Store widgetStore(Context context) {
        return store(context.getApplicationContext().getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE));
    }

    /** Saved values from before the first change for {@code keys}. */
    static Map<OpdSetting, String> originals(Store store, OpdSetting... keys) {
        Map<OpdSetting, String> before = new EnumMap<>(OpdSetting.class);
        for (OpdSetting key : keys) if (store.contains(key.key)) before.put(key, store.get(key.key, "null"));
        return before;
    }

    /**
     * Journals originals (when not restoring), writes all of {@code target} in order with rollback on partial failure,
     * and clears restore records when {@code restoring}. Used by both the panel and tiles/widgets.
     */
    static void apply(Store originals, Backend backend, Map<OpdSetting, String> target, Map<OpdSetting, String> before, boolean restoring)
            throws IOException, InterruptedException {
        if (target.isEmpty()) return;
        if (!restoring) {
            Map<String, String> keep = new java.util.LinkedHashMap<>();
            // A correction other than ours was chosen since the last time, so that one counts now.
            boolean chosen = target.containsKey(COLOR) && !gray(Map.of(READING, "1", COLOR, before.get(COLOR)));
            for (OpdSetting key : target.keySet())
                keep.put(key.key, chosen ? before.get(key) : originals.get(key.key, before.get(key)));
            if (!originals.putAll(keep)) throw new IOException(tr("지금 상태를 저장하지 못해 바꾸지 않았습니다."));
        }
        Deque<OpdSetting> written = new ArrayDeque<>();
        try {
            for (var step : target.entrySet()) {
                backend.opdSet(step.getKey(), before.get(step.getKey()), step.getValue());
                written.push(step.getKey());
            }
        } catch (IOException failed) {
            for (OpdSetting key : written) {
                try { backend.opdSet(key, target.get(key), before.get(key)); }
                catch (IOException ignored) {}
            }
            throw failed;
        }
        if (restoring) {
            List<String> drop = target.keySet().stream().map(k -> k.key).toList();
            if (!originals.removeAll(drop)) throw new IOException(tr("복원 기록을 지우지 못했습니다."));
        }
    }

    static ToggleResult readDim(Backend backend) {
        try {
            Map<OpdSetting, String> now = backend.opd(List.of(DIM));
            if (!now.containsKey(DIM)) return new ToggleResult(false, false, false, tr("설정값을 확인하지 못했습니다."));
            return new ToggleResult(true, "1".equals(now.get(DIM)), false, "");
        } catch (IOException | InterruptedException error) {
            return new ToggleResult(false, false, false, message(error));
        }
    }

    /** Toggles only {@link OpdSetting#DIM}, never writing {@link OpdSetting#LEVEL}. */
    static ToggleResult toggleDim(Store originals, Backend backend) {
        try {
            Map<OpdSetting, String> before = backend.opd(List.of(DIM));
            if (!before.containsKey(DIM)) return new ToggleResult(false, false, false, tr("설정값을 확인하지 못했습니다."));
            String wanted = "1".equals(before.get(DIM)) ? "0" : "1";
            Map<OpdSetting, String> target = Map.of(DIM, wanted);
            apply(originals, backend, target, before, false);
            Map<OpdSetting, String> after = backend.opd(List.of(DIM));
            if (!after.containsKey(DIM)) return new ToggleResult(false, false, false, tr("설정값을 확인하지 못했습니다."));
            boolean actualOn = "1".equals(after.get(DIM));
            if (!wanted.equals(after.get(DIM))) return new ToggleResult(false, actualOn, false, tr("변경한 설정이 유지되지 않았습니다."));
            return new ToggleResult(true, actualOn, false, "");
        } catch (IOException | InterruptedException error) {
            return new ToggleResult(false, false, false, message(error));
        }
    }

    static ToggleResult readReading(Backend backend) {
        try {
            Map<OpdSetting, String> now = backend.opd(List.of(READING, COLOR));
            if (!now.containsKey(READING) || !now.containsKey(COLOR))
                return new ToggleResult(false, false, true, tr("지원하지 않는 색 보정 값입니다."));
            return new ToggleResult(true, gray(now), false, "");
        } catch (IOException | InterruptedException error) {
            return new ToggleResult(false, false, false, message(error));
        }
    }

    /** Toggles grayscale reading mode using {@link OpdSetting#reading} and shared {@link OpdStore#ORIGINALS}. */
    static ToggleResult toggleReading(Store originals, Backend backend) {
        try {
            Map<OpdSetting, String> before = backend.opd(List.of(READING, COLOR));
            if (!before.containsKey(READING) || !before.containsKey(COLOR))
                return new ToggleResult(false, false, true, tr("지원하지 않는 색 보정 값입니다."));
            boolean next = !gray(before);
            Map<OpdSetting, String> target = OpdSetting.reading(next, originals(originals, READING, COLOR));
            boolean restoring = !next && target.size() > 1;
            apply(originals, backend, target, before, restoring);
            Map<OpdSetting, String> after = backend.opd(List.of(READING, COLOR));
            if (!after.containsKey(READING) || !after.containsKey(COLOR))
                return new ToggleResult(false, false, true, tr("설정값을 확인하지 못했습니다."));
            boolean actualOn = gray(after);
            if (!after.entrySet().containsAll(target.entrySet()))
                return new ToggleResult(false, actualOn, false, tr("변경한 설정이 유지되지 않았습니다."));
            return new ToggleResult(true, actualOn, false, "");
        } catch (IOException | InterruptedException error) {
            return new ToggleResult(false, false, false, message(error));
        }
    }

    /** Ends the rate this app forced, if any. The record stays when that fails, so the next read tries again. */
    static boolean releaseRefresh(Store widgetStore, Backend backend) throws IOException, InterruptedException {
        return !widgetStore.contains(KEY_REFRESH_REQUEST)
                || backend.opdRateSet("release") == OpdRefreshRate.Change.APPLIED && widgetStore.removeAll(List.of(KEY_REFRESH_REQUEST));
    }

    /** Reads actual ColorOS refresh rate; releases any stale global vote if ColorOS Settings changed the rate externally. */
    static int readRefreshRate(Store widgetStore, Backend backend) {
        try {
            String raw = backend.opdRate();
            if (!raw.equals(widgetStore.get(KEY_REFRESH_REQUEST, raw))) {
                try { releaseRefresh(widgetStore, backend); }
                catch (IOException | InterruptedException ignored) {}
            }
            return OpdRefreshRate.hzForMode(raw);
        } catch (IOException | InterruptedException error) {
            return OpdRefreshRate.UNKNOWN;
        }
    }

    /**
     * Cycles max refresh rate over {@code supported}, writes ColorOS Secure key + optional global screen-mode vote,
     * releases forced vote on Auto (0), and re-reads the actual setting value before returning.
     */
    static RateResult cycleRefreshRate(Store originals, Store widgetStore, Backend backend, int[] supported) {
        try {
            String beforeRaw = backend.opdRate();
            if (!RATE.valid(beforeRaw)) throw new IOException(tr("설정값을 확인하지 못했습니다.")); // Could not be given back.
            int current = OpdRefreshRate.hzForMode(beforeRaw);
            int next = OpdRefreshRate.nextRate(current, supported);
            return setRefreshRate(originals, widgetStore, backend, next, current, beforeRaw);
        } catch (IOException | InterruptedException error) {
            return new RateResult(OpdRefreshRate.Change.FAILED, OpdRefreshRate.UNKNOWN, message(error));
        }
    }

    /** Writes the chosen max refresh rate the same way the widget does. */
    static RateResult setRefreshRate(Store originals, Store widgetStore, Backend backend, int hz) {
        try {
            String beforeRaw = backend.opdRate();
            if (!RATE.valid(beforeRaw)) throw new IOException(tr("설정값을 확인하지 못했습니다.")); // Could not be given back.
            return setRefreshRate(originals, widgetStore, backend, hz, OpdRefreshRate.hzForMode(beforeRaw), beforeRaw);
        } catch (IOException | InterruptedException error) {
            return new RateResult(OpdRefreshRate.Change.FAILED, OpdRefreshRate.UNKNOWN, message(error));
        }
    }

    private static RateResult setRefreshRate(Store originals, Store widgetStore, Backend backend, int hz, int current, String beforeRaw)
            throws IOException, InterruptedException {
        String mode = OpdRefreshRate.modeForHz(hz);
        if (mode == null) return new RateResult(OpdRefreshRate.Change.FAILED, current, tr("지원하지 않는 작업입니다."));
        if (!originals.contains(RATE.key) && !originals.putAll(Map.of(RATE.key, beforeRaw)))
            throw new IOException(tr("지금 상태를 저장하지 못해 바꾸지 않았습니다."));
        OpdRefreshRate.Change change = backend.opdRateSet(mode);
        if (change == OpdRefreshRate.Change.APPLIED) { // Otherwise an earlier request may still be in force.
            if (hz != 0) widgetStore.putAll(Map.of(KEY_REFRESH_REQUEST, mode));
            else widgetStore.removeAll(List.of(KEY_REFRESH_REQUEST));
        }
        String afterRaw = backend.opdRate();
        int actual = OpdRefreshRate.hzForMode(afterRaw);
        if (!mode.equals(afterRaw)) return new RateResult(OpdRefreshRate.Change.FAILED, actual, tr("변경한 설정이 유지되지 않았습니다."));
        return new RateResult(change, actual, "");
    }

    static CtsResult readCts(Backend backend) {
        try {
            return parseCts(backend.tool("google"));
        } catch (IOException | InterruptedException error) {
            return new CtsResult(false, false, false, false, tr("루트 권한 필요"), message(error));
        }
    }

    static CtsResult toggleCts(Backend backend) {
        try {
            CtsResult now = parseCts(backend.tool("google"));
            if (!now.ok()) return now;
            String report = backend.saveGoogle(GoogleSettings.CTS, now.on() ? 0 : 1);
            return parseCts(report);
        } catch (MissingTargets missing) {
            return new CtsResult(false, false, false, true, tr("Vector 대상 추가 필요"), missing.getMessage());
        } catch (IOException | InterruptedException error) {
            return new CtsResult(false, false, false, false, tr("설정 변경 실패"), message(error));
        }
    }

    static CtsResult parseCts(String report) {
        Map<String, String> raw = GoogleSettings.parseGetprop(report);
        if (!raw.containsKey(GoogleSettings.CTS)) {
            return new CtsResult(false, false, false, false, tr("미확인"), tr("저장된 설정을 확인하지 못했습니다."));
        }
        boolean on = GoogleSettings.value(GoogleSettings.CTS, raw.get(GoogleSettings.CTS)) == 1;
        if (!on) return new CtsResult(true, false, true, false, tr("꺼짐"), "");
        GoogleSettings.Status status = GoogleSettings.status(GoogleSettings.CTS, report, raw);
        boolean ready = status.running();
        String subtitle = ready ? tr("사용 중") : status.reboot() ? tr("소프트 재부팅 필요")
                : status.text() != null ? status.text() : tr("사용 중");
        return new CtsResult(true, true, ready, false, subtitle, "");
    }

    private static String message(Exception error) {
        if (error instanceof InterruptedException) Thread.currentThread().interrupt();
        return error.getMessage() == null || error.getMessage().isEmpty() ? tr("설정값을 확인하지 못했습니다.") : error.getMessage();
    }
}
