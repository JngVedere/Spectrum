package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.*;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class AudioStore {
    record State(AudioPolicy original, boolean hadOverride, AudioPolicy current, String expected) {
        Map<String, Boolean> changes() { return current.changes(original); }
    }

    /** The changed apps while the switch is off, as "package 1" or "package 0". */
    private static final String KEPT = "audio";
    /** Those the maker's policy didn't let through the last time; tried again at the next. */
    private static final String SKIPPED = "audio_skipped";
    private final SharedPreferences prefs;

    private final AtomicFile backup;
    private final RootControl root;

    AudioStore(Context context, RootControl root) {
        this.root = root;
        prefs = context.getSharedPreferences("kept", Context.MODE_PRIVATE);
        backup = new AtomicFile(new File(context.getNoBackupFilesDir(), "audio-original"));
    }

    State load() throws IOException, InterruptedException {
        byte[] response = root.audio("read", null);
        int offset = 0;
        while (offset < response.length && response[offset] != '\n') offset++;
        if (offset >= response.length) throw new IOException(tr("오디오 정책 응답이 불완전합니다."));
        String mode = new String(response, 0, offset, java.nio.charset.StandardCharsets.US_ASCII);
        boolean online = mode.equals("online");
        if (!online && !mode.equals("stock")) throw new IOException(tr("오디오 정책을 읽을 수 없습니다."));
        AudioPolicy current = new AudioPolicy(Arrays.copyOfRange(response, offset + 1, response.length));
        String expected = online ? current.digest() : "absent";
        if (!backup.getBaseFile().exists()) return new State(current, online, current, expected);
        try (DataInputStream in = new DataInputStream(backup.openRead())) {
            boolean hadOverride = in.readBoolean();
            String before = in.readUTF(), after = in.readUTF(), originalHash = in.readUTF();
            AudioPolicy original = new AudioPolicy(in.readNBytes(1048577));
            if (!originalHash.equals(original.digest())) throw new IOException(tr("오디오 백업이 손상되었습니다."));
            if (expected.equals(hadOverride ? originalHash : "absent")) {
                backup.delete();
                return new State(current, online, current, expected);
            }
            if (!expected.equals(before) && !expected.equals(after)) {
                throw new IOException(tr("다른 도구가 오디오 정책을 바꿨습니다. 덮어쓰지 않습니다."));
            }
            return new State(original, hadOverride, current, expected);
        }
    }

    /** How many apps the switch would bring back. */
    int kept() {
        return stored(KEPT).size();
    }

    int skipped() {
        return stored(SKIPPED).size();
    }

    private Set<String> stored(String key) {
        return new TreeSet<>(prefs.getStringSet(key, Set.of()));
    }

    /** Off puts the original policy back and keeps the apps; on applies them to it again. */
    void set(boolean on) throws IOException, InterruptedException {
        State state = load();
        Set<String> kept = stored(KEPT), skipped = new TreeSet<>();
        AudioPolicy next = on ? state.current() : state.original();
        if (on) {
            kept.addAll(stored(SKIPPED));
            if (kept.isEmpty()) throw new IOException(tr("저장된 앱이 없습니다. 먼저 대상 앱을 고르세요."));
            for (String app : kept) {
                String pkg = app.substring(0, app.length() - 2);
                if (next.level(pkg) < 0) skipped.add(app);
                else next = next.with(pkg, app.endsWith("1"));
            }
            if (skipped.size() == kept.size()) throw new IOException(tr("저장된 앱을 모두 제조사 정책이 따로 정하고 있어 켤 수 없습니다. 목록은 그대로 둡니다."));
        } else {
            Map<String, Boolean> changes = state.changes();
            if (changes.isEmpty()) return;
            kept.removeIf(app -> changes.containsKey(app.substring(0, app.length() - 2)));
            changes.forEach((pkg, allowed) -> kept.add(pkg + (allowed ? " 1" : " 0")));
            if (!prefs.edit().putStringSet(KEPT, kept).commit()) throw new IOException(tr("앱 목록을 저장하지 못했습니다. 바뀐 것은 없습니다."));
        }
        save(state, next);
        if (on) prefs.edit().remove(KEPT).putStringSet(SKIPPED, skipped).apply();
    }

    void save(State state, String pkg, boolean on) throws IOException, InterruptedException {
        save(state, state.current().with(pkg, on));
        // Chosen by hand since, so the kept choice for this app no longer counts.
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : new String[]{KEPT, SKIPPED}) {
            Set<String> apps = stored(key);
            if (apps.removeIf(app -> app.startsWith(pkg + " "))) edit.putStringSet(key, apps);
        }
        edit.apply();
    }

    private void save(State state, AudioPolicy next) throws IOException, InterruptedException {
        // Back to the first list: put the original file back instead of an equivalent copy.
        boolean restore = next.sameApps(state.original());
        if (restore) next = state.original();
        String target = restore && !state.hadOverride() ? "absent" : next.digest();
        if (target.equals(state.expected())) return;
        // Persist both sides of the pending write so an interrupted operation is recoverable.
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(buffer)) {
            out.writeBoolean(state.hadOverride());
            out.writeUTF(state.expected());
            out.writeUTF(target);
            out.writeUTF(state.original().digest());
            out.write(state.original().bytes());
        }
        FileOutputStream file = backup.startWrite();
        try {
            buffer.writeTo(file);
            file.getFD().sync();
            backup.finishWrite(file);
        } catch (IOException error) {
            backup.failWrite(file);
            throw error;
        }
        if (!Arrays.equals(backup.readFully(), buffer.toByteArray())) {
            throw new IOException(tr("오디오 백업을 검증하지 못해 적용하지 않았습니다."));
        }
        root.audio("save " + state.expected() + " " + target, target.equals("absent") ? null : next.bytes());
        if (restore) backup.delete();
    }
}
