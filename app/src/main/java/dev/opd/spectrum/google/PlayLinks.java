// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import java.net.URI;
import java.net.URISyntaxException;

/** Only implicit app details and search links, not every link handled by a store. */
public final class PlayLinks {
    private PlayLinks() {}

    public static final String PLAY = "com.android.vending";

    public static boolean accepts(String caller, String data) {
        if (caller == null || PLAY.equals(caller) || "com.heytap.market".equals(caller)
                || "com.oppo.market".equals(caller) || data == null) return false;
        if (!data.startsWith("market://") && !data.startsWith("https://play.google.com/store/")) return false;
        URI uri;
        try {
            uri = new URI(data);
        } catch (URISyntaxException invalid) {
            return false;
        }
        String path = uri.getRawPath();
        boolean details;
        if ("market".equals(uri.getScheme())) {
            if (!"".equals(path) && !"/".equals(path)) return false;
            details = "details".equals(uri.getRawAuthority());
            if (!details && !"search".equals(uri.getRawAuthority())) return false;
        } else {
            details = "/store/apps/details".equals(path);
            if (!details && !"/store/search".equals(path)) return false;
        }
        String query = uri.getRawQuery();
        if (query == null) return false;
        String prefix = details ? "id=" : "q=";
        boolean found = false;
        for (String param : query.split("&")) {
            if (param.startsWith("c=") && !param.equals("c=apps")) return false;
            if (!param.startsWith(prefix)) continue;
            if (found || param.length() == prefix.length()) return false;
            found = true;
        }
        return found;
    }
}
