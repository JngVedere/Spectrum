// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

/** What Gemini gets from a saved memory: each part once, blank line between them. */
public final class MemoryText {
    private MemoryText() {}

    // shortcut: longer memories are cut here, attach a text file instead if that ever matters.
    static final int MAX = 30000;

    public static String of(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            String text = part == null ? "" : part.strip();
            if (text.isEmpty() || out.indexOf(text) >= 0) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(text);
        }
        if (out.length() <= MAX) return out.toString();
        return out.substring(0, Character.isHighSurrogate(out.charAt(MAX - 1)) ? MAX - 1 : MAX);
    }
}
