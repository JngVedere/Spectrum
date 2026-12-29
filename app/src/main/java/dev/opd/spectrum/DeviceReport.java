package dev.opd.spectrum;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The text GitHub's form starts with, in English like the repository. It is for everyone to read, so it names no app the user chose. */
final class DeviceReport {
    private DeviceReport() {}

    /** GitHub answered 7200 characters with an error on 2026-12-29. Someone who has to sign in first gets the whole address encoded once more. */
    private static final int LIMIT = 6000;
    private static final String QUESTIONS = """
            ### What goes wrong?
            <!-- Which feature, and what happens? 한국어로 써도 됩니다. -->


            ### How can it be repeated?
            <!-- Step by step. Does it happen every time, and since when? -->


            ### Is this a device or firmware nobody has checked?
            <!-- What works and what does not. Leave it empty otherwise. -->


            ### Filled in by Spectrum
            """;

    /** {@code device} and {@code apps} are lines of their own; {@code features} is null when root didn't answer. */
    static String body(List<String> device, String features, String log, List<String> apps) {
        StringBuilder text = new StringBuilder(QUESTIONS);
        device.forEach(line -> text.append("- ").append(line).append('\n'));
        if (features == null) text.append("- Root: no answer\n");
        else {
            lines(log, line -> line.matches("(KernelSU|Zygisk Next|Vector): .*")).forEach(line -> text.append("- ").append(line).append('\n'));
            text.append("- Features on: ").append(features.isEmpty() ? "none" : features).append('\n');
        }
        apps.forEach(line -> text.append(line).append('\n'));
        if (features != null) {
            List<String> failed = lines(log, line -> line.startsWith("failed "));
            text.append("- Errors since the last start: ").append(failed.isEmpty() ? "none\n" : failed.size() + "\n");
            failed.stream().skip(Math.max(0, failed.size() - 8)).forEach(line -> text.append("  - `").append(line.substring(7).replace('`', '\'')).append("`\n"));
            text.append("- Hooks ready: ").append(lines(log, line -> line.startsWith("ready ")).stream()
                    .map(line -> line.substring(6).replaceFirst(" ready$", "").replaceFirst("^ready in system:", "system:")).collect(Collectors.joining(", ")));
        }
        return fit(text.toString().strip());
    }

    private static List<String> lines(String log, Predicate<String> wanted) {
        return log.lines().filter(wanted).toList();
    }

    /** The least important part is at the end. */
    static String fit(String text) {
        if (length(text) <= LIMIT) return text;
        int from = 0, to = text.length();
        while (to - from > 1) {
            int middle = (from + to) / 2;
            if (length(text.substring(0, middle) + "…") <= LIMIT) from = middle; else to = middle;
        }
        return text.substring(0, from) + "…";
    }

    static int length(String text) {
        return encode(encode(text)).length();
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20"); // As Uri.Builder does, or longer.
    }
}
