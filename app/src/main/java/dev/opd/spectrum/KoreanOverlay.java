package dev.opd.spectrum;

import android.content.om.FabricatedOverlay;
import android.content.om.OverlayIdentifier;
import android.os.IBinder;
import android.util.TypedValue;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Run as root by tools.sh. Android deletes every overlay the shell made when system_server starts,
 * and "cmd overlay fabricate" makes only those, so this registers them as Spectrum's own.
 */
public final class KoreanOverlay {
    /** Texts in one overlay: a binder call holds 1 MB, and the largest one sent so far had 1,280. */
    static final int PART = 1500;

    private KoreanOverlay() {}

    /** "on PACKAGE…" puts the list on stdin over those packages; "off PACKAGE…" removes theirs. */
    public static void main(String[] args) throws Exception {
        List<String> packages = List.of(args).subList(1, args.length);
        if (args[0].equals("off")) {
            for (String target : packages) {
                Object change = transaction();
                change.getClass().getMethod("unregisterFabricatedOverlay", OverlayIdentifier.class)
                        .invoke(change, overlay(target, target).getIdentifier());
                commit(change);
            }
            return;
        }
        FabricatedOverlay overlay = null;
        String target = null;
        int texts = 0;
        BufferedReader list = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line; (line = list.readLine()) != null; ) {
            if (line.startsWith("@")) {
                register(overlay);
                target = line.substring(1);
                overlay = packages.contains(target) ? overlay(target, target) : null;
                texts = 0;
            } else if (overlay != null) {
                if (texts > 0 && texts % PART == 0) {
                    register(overlay);
                    overlay = overlay(target + ".part" + (texts / PART + 1), target);
                }
                texts++;
                int tab = line.indexOf('\t');
                overlay.setResourceValue(target + ":string/" + line.substring(0, tab), TypedValue.TYPE_STRING,
                        unescape(line.substring(tab + 1)), "ko");
            }
        }
        register(overlay);
    }

    static String unescape(String text) {
        if (text.indexOf('\\') < 0) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                c = text.charAt(++i);
                c = c == 'n' ? '\n' : c == 't' ? '\t' : c == 'r' ? '\r' : c;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static FabricatedOverlay overlay(String name, String target) throws Exception {
        FabricatedOverlay overlay = new FabricatedOverlay("spectrum.ko." + name, target);
        FabricatedOverlay.class.getMethod("setOwningPackage", String.class).invoke(overlay, "android");
        return overlay;
    }

    /** One part at a time: all of them together don't fit in one binder call. */
    private static void register(FabricatedOverlay overlay) throws Exception {
        if (overlay == null) return;
        Object change = transaction();
        change.getClass().getMethod("registerFabricatedOverlay", FabricatedOverlay.class).invoke(change, overlay);
        change.getClass().getMethod("setEnabled", OverlayIdentifier.class, boolean.class, int.class)
                .invoke(change, overlay.getIdentifier(), true, 0);
        commit(change);
    }

    private static Object transaction() throws Exception {
        return Class.forName("android.content.om.OverlayManagerTransaction$Builder").getConstructor().newInstance();
    }

    private static void commit(Object builder) throws Exception {
        Object change = builder.getClass().getMethod("build").invoke(builder);
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "overlay");
        Object service = Class.forName("android.content.om.IOverlayManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        Class.forName("android.content.om.IOverlayManager").getMethod("commit", change.getClass()).invoke(service, change);
    }
}
