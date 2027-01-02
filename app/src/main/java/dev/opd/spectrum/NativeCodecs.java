package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.Arrays;
import java.util.StringJoiner;

final class NativeCodecs {
    static final long SSC = 0x01030075ffL, L2HC = 0x4c37027dffL;
    private NativeCodecs() {}

    // One independent stream of 1–256 complete stereo PCM24LE frames, without A2DP packet headers.
    static synchronized native byte[] encode(long codecId, int hz, int kbps, byte[] pcm);

    /** The first function of this Bluetooth library that differs where our codecs depend on it, or null. */
    static synchronized native String stackDifference(String path);

    // The Bluetooth stack adds the 12-byte RTP header. The supplied MTU includes it.
    static byte[][] payloads(long id, byte[] frame, int mtu) {
        if (mtu <= 12 || mtu > 65535 || frame.length == 0) return null;
        if (id == SSC) return frame.length <= mtu - 12 ? new byte[][]{frame} : null;
        if (id != L2HC || mtu <= 13 || frame.length > 1200) return null;
        int capacity = mtu - 13;
        byte[][] packets = new byte[(frame.length + capacity - 1) / capacity][];
        for (int i = 0, offset = 0; i < packets.length; i++, offset += capacity) {
            int length = Math.min(capacity, frame.length - offset);
            packets[i] = new byte[length + 1];
            packets[i][0] = (byte) (i == 0 ? 1 : 0);
            System.arraycopy(frame, offset, packets[i], 1, length);
        }
        return packets;
    }

    record Check(String report, int passed) {}

    static Check check() {
        try {
            System.loadLibrary("spectrum_codecs");
            StringJoiner report = new StringJoiner("\n");
            int passed = test(report, "SSC", SSC, 48000, 88, 128, 192)
                    + test(report, "SSC UHQ", SSC, 96000, 152, 291, 584)
                    + test(report, "L2HC", L2HC, 48000, 320, 640, 960);
            return new Check(report.toString(), passed);
        } catch (UnsatisfiedLinkError unavailable) {
            return new Check(tr("코덱 파일을 불러올 수 없습니다. Spectrum을 다시 설치하세요."), 0);
        }
    }

    private static int test(StringJoiner report, String name, long id, int hz, int... rates) {
        int passed = 0;
        int frames = 8;
        int samples = frames * (id == SSC ? 864 : 480);
        byte[] pcm = new byte[samples * 6];
        for (int i = 0; i < samples * 2; i++) {
            int frequency = i % 2 == 0 ? 440 : 660;
            int value = (int) (2_000_000 * Math.sin(2 * Math.PI * frequency * (i / 2) / hz));
            for (int b = 0; b < 3; b++) pcm[i * 3 + b] = (byte) (value >> (8 * b));
        }
        StringJoiner results = new StringJoiner(", ");
        for (int rate : rates) {
            byte[] data = encode(id, hz, rate, pcm);
            int size = data == null ? 0 : data.length / frames;
            boolean valid = size > 4 && !Arrays.equals(data, 4, size, data, size + 4, 2 * size);
            for (int i = 0; valid && i < frames; i++) {
                byte[] frame = Arrays.copyOfRange(data, i * size, (i + 1) * size);
                byte[][] packets = payloads(id, frame, 672);
                valid = packets != null && (id == SSC ? frame[0] == (byte) 0xff : packets[0][0] == 1);
            }
            if (valid) passed++;
            results.add(rate + (valid ? " ✓" : tr(" 실패")));
        }
        report.add(name + " · " + (hz / 1000) + " kHz\n" + results + " kbps");
        return passed;
    }
}
