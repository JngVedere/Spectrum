package dev.opd.spectrum;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Android compatibility overrides, not display density or the game service's own resolution. */
final class OpdScale {
    static final String PREFIX = "scale:", GATE = "DOWNSCALED";
    static final List<Integer> PERCENT = List.of(100, 90, 85, 80, 75, 70, 65, 60, 55, 50, 45, 40, 35, 30);
    private static final String INVERSE = "DOWNSCALED_INVERSE";
    private static final Pattern NAME = Pattern.compile("name=(DOWNSCALED(?:_INVERSE)?|DOWNSCALE_[0-9]+);");
    private static final Set<String> FLAGS = new HashSet<>(Set.of(GATE, INVERSE));
    static {
        for (int percent : PERCENT) if (percent != 100) FLAGS.add("DOWNSCALE_" + percent);
    }

    static boolean writable(String flag) { return FLAGS.contains(flag) && !flag.equals(INVERSE); }

    record State(Set<String> raw, Set<String> active, Set<String> blocked) {
        boolean editable(Set<String> owned) {
            return blocked.isEmpty() && raw.equals(active) && owned.containsAll(raw);
        }

        int percent() {
            if (active.contains(GATE)) for (int p : PERCENT) if (active.contains("DOWNSCALE_" + p)) return p;
            return 100;
        }
    }

    /** Keep unevaluated overrides too: Android can leave them behind after an uninstall. */
    static State parse(String dump, String pkg) throws IOException {
        Set<String> found = new HashSet<>(), raw = new HashSet<>(), active = new HashSet<>(), blocked = new HashSet<>();
        for (String line : dump.split("\n")) {
            Matcher match = NAME.matcher(line);
            if (!match.find()) continue;
            String flag = match.group(1);
            if (!FLAGS.contains(flag) || !line.contains("; disabled") || !found.add(flag)) throw new IOException();
            read(line, "rawOverrides", pkg, flag, raw, blocked);
            read(line, "packageOverrides", pkg, flag, active, blocked);
        }
        if (!found.equals(FLAGS)) throw new IOException();
        return new State(raw, active, blocked);
    }

    private static void read(String line, String field, String pkg, String flag, Set<String> on, Set<String> blocked) throws IOException {
        int at = line.indexOf(field + "=");
        if (at < 0) return;
        int start = at + field.length() + 1, end = line.indexOf('}', start);
        if (end < 0 || line.charAt(start) != '{') throw new IOException();
        for (String item : line.substring(start + 1, end).split(",")) {
            if (item.isBlank()) continue;
            int equals = item.indexOf('=');
            if (equals < 1) throw new IOException();
            if (!pkg.equals(item.substring(0, equals).trim())) continue;
            if (writable(flag) && item.substring(equals + 1).trim().equals("true")) on.add(flag);
            else blocked.add(flag);
        }
    }

    record Edit(String flag, boolean enable) {}

    static List<Edit> plan(State state, Set<String> owned, int percent) throws IOException {
        boolean reset = percent == 100;
        if (!PERCENT.contains(percent) || !reset && !state.editable(owned)) throw new IOException();
        List<Edit> edits = new ArrayList<>();
        String factor = "DOWNSCALE_" + percent;
        if (!reset && !state.raw.contains(factor)) edits.add(new Edit(factor, true));
        if (!reset && !state.raw.contains(GATE)) edits.add(new Edit(GATE, true));
        for (String flag : owned) {
            if (!writable(flag) || state.blocked.contains(flag) || state.active.contains(flag) && !state.raw.contains(flag)) throw new IOException();
            if (state.raw.contains(flag) && (reset || !flag.equals(GATE) && !flag.equals(factor))) edits.add(new Edit(flag, false));
        }
        return edits;
    }

}
