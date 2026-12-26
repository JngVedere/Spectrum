package dev.opd.spectrum;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** {@code reset}: a soft reboot takes the clock back to automatic. */
record Gpu(UUID boot, int floor, int ifpc, boolean reset, List<Integer> rates) {
    static final int AUTO = -1;

    static Gpu parse(String output) {
        String[] fields = output.trim().split("\\s+");
        if (fields.length < 6 || !fields[0].equals("GPU")) throw new IllegalArgumentException();
        UUID boot = UUID.fromString(fields[1]);
        int floor = Integer.parseInt(fields[2]);
        int ifpc = switch (fields[3]) {
            case "0" -> 0;
            case "1" -> 1;
            case "unknown" -> -1;
            default -> throw new IllegalArgumentException();
        };
        if (!fields[4].matches("[01]")) throw new IllegalArgumentException();
        List<Integer> rates = Arrays.stream(fields, 5, fields.length)
                .map(Integer::valueOf).distinct().sorted().toList();
        if (!boot.toString().equals(fields[1]) || rates.get(0) <= 0 || rates.get(rates.size() - 1) > 3000
                || (floor != AUTO && !rates.contains(floor))) throw new IllegalArgumentException();
        return new Gpu(boot, floor, ifpc, fields[4].equals("1"), rates);
    }

    String toggleIfpc() {
        if (ifpc != 0 && ifpc != 1) throw new IllegalStateException();
        return "set -- ifpc " + boot + " " + ifpc + " " + (1 - ifpc) + "\n";
    }

    List<Integer> choices() {
        return List.of(AUTO, 1025, 1150, 1225).stream()
                .filter(mhz -> mhz == AUTO || rates.contains(mhz)).toList();
    }

    String arguments(int target) {
        if (target != AUTO && !rates.contains(target)) throw new IllegalArgumentException();
        return "set -- " + boot + " " + floor + " " + target + "\n";
    }
}
