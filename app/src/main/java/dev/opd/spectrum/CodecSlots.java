package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Places 0-19 of the pad's A2DP source codecs, read from libbluetooth_jni.so of OPD2515_17.0.1.201(CN01). */
final class CodecSlots {
    static final int SSC = 15, L2HC = 14; // Defaults, both empty in the stock system; cpp/bt/codecs.cpp has the same ones.
    static final String DEFAULT = SSC + "," + L2HC, VALUES = "(8|9|1[0-5]),(8|9|1[0-5])";
    static final List<String> NAMES = List.of("SBC", "AAC", "aptX", "aptX HD", "LDAC", "LC3", "Opus", "시스템 예약",
            "빈 자리", "빈 자리", "빈 자리", "빈 자리", "빈 자리", "빈 자리", "빈 자리", "빈 자리",
            "aptX Adaptive", "aptX TWS+", "LHDC v3", "LHDC v5");

    private CodecSlots() {}

    /** The stack offloads by place, so a codec put where an offloaded one lives would be silent. 17 is Android's aptX TWS+. */
    static boolean free(int slot) {
        return slot >= 8 && slot <= 15;
    }

    /** Two free places, never the same one twice. */
    static boolean valid(String slots) {
        return slots.matches(VALUES) && !slots.substring(0, slots.indexOf(',')).equals(slots.substring(slots.indexOf(',') + 1));
    }

    /** Places of SSC and L2HC from the saved "15,14"; anything else means the defaults. */
    static int[] parse(String saved) {
        if (saved == null || !valid(saved)) return new int[]{SSC, L2HC};
        String[] slots = saved.split(",");
        return new int[]{Integer.parseInt(slots[0]), Integer.parseInt(slots[1])};
    }

    static int[] saved(String report) {
        return parse(report.lines().filter(line -> line.startsWith("slots ")).findFirst().orElse("slots ").substring(6));
    }

    /** The new value with one codec moved; the two trade places when the other one is there. */
    static String move(int[] now, boolean ssc, int slot) {
        int mine = now[ssc ? 0 : 1], other = now[ssc ? 1 : 0];
        if (other == slot) other = mine;
        return ssc ? slot + "," + other : other + "," + slot;
    }

    static Set<Integer> offloaded(String report) {
        Set<Integer> slots = new HashSet<>();
        report.lines().filter(line -> line.matches("offload \\d{1,2} .*")).forEach(line -> slots.add(Integer.parseInt(line.split(" ")[1])));
        return slots;
    }

    /** What a place is used for, for the list that moves SSC or L2HC. */
    static String detail(int slot, int[] now, boolean ssc, Set<Integer> offloaded) {
        List<String> parts = new ArrayList<>();
        if (!free(slot)) parts.add(tr("시스템이 사용 중"));
        if (offloaded.contains(slot)) parts.add(tr("오프로딩"));
        if (slot == SSC) parts.add(tr("SSC 기본값"));
        if (slot == L2HC) parts.add(tr("L2HC 기본값"));
        if (slot == now[ssc ? 0 : 1]) parts.add(tr("지금 위치"));
        if (slot == now[ssc ? 1 : 0]) parts.add(tr("지금 %s 위치, 고르면 서로 바꿈", ssc ? "L2HC" : "SSC"));
        return parts.isEmpty() ? null : String.join("  ·  ", parts);
    }
}
