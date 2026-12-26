package dev.opd.spectrum;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.Arrays;

final class AudioStore {
    record State(AudioPolicy original, boolean hadOverride, AudioPolicy current, String expected) {}

    private final AtomicFile backup;
    private final RootControl root;

    AudioStore(Context context, RootControl root) {
        this.root = root;
        backup = new AtomicFile(new File(context.getNoBackupFilesDir(), "audio-original"));
    }

    State load() throws IOException, InterruptedException {
        byte[] response = root.audio("read", null);
        int offset = 0;
        while (offset < response.length && response[offset] != '\n') offset++;
        if (offset >= response.length) throw new IOException("오디오 정책 응답이 불완전합니다.");
        String mode = new String(response, 0, offset, java.nio.charset.StandardCharsets.US_ASCII);
        boolean online = mode.equals("online");
        if (!online && !mode.equals("stock")) throw new IOException("오디오 정책을 읽을 수 없습니다.");
        AudioPolicy current = new AudioPolicy(Arrays.copyOfRange(response, offset + 1, response.length));
        String expected = online ? current.digest() : "absent";
        if (!backup.getBaseFile().exists()) return new State(current, online, current, expected);
        try (DataInputStream in = new DataInputStream(backup.openRead())) {
            boolean hadOverride = in.readBoolean();
            String before = in.readUTF(), after = in.readUTF(), originalHash = in.readUTF();
            AudioPolicy original = new AudioPolicy(in.readNBytes(1048577));
            if (!originalHash.equals(original.digest())) throw new IOException("오디오 백업이 손상되었습니다.");
            if (expected.equals(hadOverride ? originalHash : "absent")) {
                backup.delete();
                return new State(current, online, current, expected);
            }
            if (!expected.equals(before) && !expected.equals(after)) {
                throw new IOException("다른 도구가 오디오 정책을 바꿨습니다. 덮어쓰지 않습니다.");
            }
            return new State(original, hadOverride, current, expected);
        }
    }

    void save(State state, String pkg, boolean on) throws IOException, InterruptedException {
        AudioPolicy next = state.current().with(pkg, on);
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
            throw new IOException("오디오 백업을 검증하지 못해 적용하지 않았습니다.");
        }
        root.audio("save " + state.expected() + " " + target, target.equals("absent") ? null : next.bytes());
        if (restore) backup.delete();
    }
}
