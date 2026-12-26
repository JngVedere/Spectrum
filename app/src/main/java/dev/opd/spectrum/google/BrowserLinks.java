package dev.opd.spectrum.google;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Web links that ColorOS apps send straight to OPPO's browser. */
public final class BrowserLinks {
    private BrowserLinks() {}

    public static final String OPPO = "com.heytap.browser";
    private static final Pattern URL = Pattern.compile("[?&]url=([^&#]*)");

    /** The web address in an app launch, or null when the launch is no web link meant for OPPO's browser. */
    public static String find(String target, String data) {
        if (data == null) return null;
        if (web(data)) return OPPO.equals(target) ? data : null;
        if (!data.startsWith("heytapbrowser://")) return null;
        Matcher url = URL.matcher(data);
        if (!url.find()) return null; // One of its own pages: novels, settings, ...
        try {
            String link = URLDecoder.decode(url.group(1), StandardCharsets.UTF_8);
            return web(link) ? link : null;
        } catch (IllegalArgumentException broken) {
            return null;
        }
    }

    private static boolean web(String link) {
        return link.startsWith("https://") || link.startsWith("http://");
    }
}
