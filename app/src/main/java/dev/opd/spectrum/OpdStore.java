package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;
import static dev.opd.spectrum.OpdSetting.*;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Activity-free OpdCTS state controller of the OpdCTS pages.
 * Every root read/write shares {@link OpdStore#ORIGINALS} and runs on {@link RootControl#WORK}.
 */
final class OpdStore {
    static final String ORIGINALS = "opd-originals";

    /** Minimal root surface so JVM tests can exercise every branch without a shell. */
    interface Backend {
        Map<OpdSetting, String> opd(List<OpdSetting> keys) throws IOException, InterruptedException;
        void opdSet(OpdSetting key, String before, String value) throws IOException, InterruptedException;
    }

    /** Minimal key-value store abstraction over {@link SharedPreferences} for JVM tests. */
    interface Store {
        boolean contains(String key);
        String get(String key, String fallback);
        boolean putAll(Map<String, String> values);
        boolean removeAll(Iterable<String> keys);
    }

    private OpdStore() {}

    static Backend backend(RootControl root) {
        return new Backend() {
            @Override public Map<OpdSetting, String> opd(List<OpdSetting> keys) throws IOException, InterruptedException { return root.opd(keys); }
            @Override public void opdSet(OpdSetting key, String before, String value) throws IOException, InterruptedException { root.opdSet(key, before, value); }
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

    /** Saved values from before the first change for {@code keys}. */
    static Map<OpdSetting, String> originals(Store store, OpdSetting... keys) {
        Map<OpdSetting, String> before = new EnumMap<>(OpdSetting.class);
        for (OpdSetting key : keys) if (store.contains(key.key)) before.put(key, store.get(key.key, "null"));
        return before;
    }

    /**
     * Journals originals (when not restoring), writes all of {@code target} in order with rollback on partial failure,
     * and clears restore records when {@code restoring}.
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
}
