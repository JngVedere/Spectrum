package dev.opd.spectrum;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Text written in the code, which is Korean, in the language in use: the one chosen for Spectrum or, in a hook, the one of the
 * app it runs in. Everything else is in strings.xml. LangTest finds text that en.tsv lacks.
 */
public final class Lang {
    private Lang() {}

    /** Also reads as Korean where the list is out of reach. */
    private static final class English {
        static final Map<String, String> TEXT = read();

        private static Map<String, String> read() {
            try (InputStream in = Lang.class.getResourceAsStream("/spectrum/en.tsv")) {
                return in == null ? Map.of() : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException unreadable) {
                return Map.of();
            }
        }
    }

    /** {@code values} fill %s as in {@link String#format}; a text without them is taken as it is. */
    public static String tr(String korean, Object... values) {
        String text = Locale.getDefault().getLanguage().equals("ko") ? korean : English.TEXT.getOrDefault(korean, korean);
        return values.length == 0 ? text : String.format(text, values);
    }

    /** One text a line, Korean and English with a tab between them; "\n" is a line break. */
    static Map<String, String> parse(String list) {
        Map<String, String> text = new HashMap<>();
        list.lines().map(line -> line.replace("\\n", "\n").split("\t")).filter(pair -> pair.length == 2).forEach(pair -> text.put(pair[0], pair[1]));
        return text;
    }
}
