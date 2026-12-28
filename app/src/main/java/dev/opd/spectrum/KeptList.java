package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;

/** A list, or the action of a back tap, in a system property. Switched off, the property is empty and Spectrum keeps the entries for the next time. */
enum KeptList {
    WIFI("wifiunlock"), PHONE("btphone"), GAMES("ofrc"), CAPSULES("capsule"), TAP("backtap");

    private final String action;

    KeptList(String action) {
        this.action = action;
    }

    /** The entries in use, from the root report; empty while the list is off. */
    static String used(String report) {
        return report.lines().filter(line -> line.startsWith("saved=")).findFirst().orElse("saved=").substring(6).trim();
    }

    private String current(String report) {
        if (this != TAP) return used(report);
        String value = BackTap.value(report);
        return value.equals(BackTap.OFF) ? "" : value;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("kept", Context.MODE_PRIVATE);
    }

    /** The entries a switched off list will have again. */
    String kept(Context context) {
        return prefs(context).getString(action, this == TAP ? BackTap.SHOT : "");
    }

    void keep(Context context, String entries) throws IOException {
        if (!prefs(context).edit().putString(action, entries).commit()) throw new IOException(tr("목록을 저장하지 못했습니다. 바뀐 것은 없습니다."));
    }

    /** Puts these entries to use; without any the list is empty for good. */
    void use(Context context, RootControl root, String entries) throws IOException, InterruptedException {
        if (entries.isEmpty()) keep(context, "");
        root.tool(action + "set " + (entries.isEmpty() ? "clear" : entries));
    }

    void set(Context context, RootControl root, boolean on) throws IOException, InterruptedException {
        String entries = on ? kept(context) : current(root.tool(action));
        if (on && entries.isEmpty()) throw new IOException(tr("저장된 목록이 없습니다. 먼저 추가하세요."));
        if (!on && RootControl.known(action + "set " + entries)) keep(context, entries); // A damaged list isn't worth keeping.
        root.tool(action + "set " + (on ? entries : this == TAP ? BackTap.OFF : "clear"));
    }
}
