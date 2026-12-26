// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.os.IBinder;
import dev.opd.spectrum.google.WifiUnlockPolicy;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the currently connected Wi-Fi via system Binder services and prints only its hashed token
 * and security type. Given the registered tokens, prints the names of those it can see instead, for the app to show
 * and not save. Never prints other SSIDs or any BSSID. Run as root by tools.sh.
 */
public final class WifiUnlockRead {
    private WifiUnlockRead() {}

    public static void main(String[] args) {
        try {
            android.system.Os.setuid(1000); // system UID can read unredacted WifiInfo without app location permission.
        } catch (android.system.ErrnoException | RuntimeException ignored) {
            // Continue as root if setuid fails.
        }
        try {
            WifiInfo info = currentWifiInfo();
            if (args.length == 1) {
                Map<String, String> names = new LinkedHashMap<>();
                List<String> tokens = WifiUnlockPolicy.parseTokens(args[0]);
                if (info != null) WifiUnlockPolicy.name(names, tokens, info.getSSID(), info.getBSSID());
                // The system's last scan, from "cmd wifi list-scan-results".
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).lines()
                        .forEach(line -> WifiUnlockPolicy.nameScanned(names, tokens, line));
                names.forEach((token, name) -> System.out.println("name " + token + " " + name));
            } else if (info == null) {
                System.out.println("reason disconnected");
            } else {
                String ssid = info.getSSID();
                String bssid = info.getBSSID();
                int sec = info.getCurrentSecurityType();
                System.out.println("security " + sec);
                if (WifiUnlockPolicy.normalizeSsid(ssid) == null || WifiUnlockPolicy.normalizeBssid(bssid) == null) {
                    System.out.println("reason redacted");
                } else if (!WifiUnlockPolicy.isSecureType(sec)) {
                    System.out.println("reason insecure");
                } else {
                    String token = WifiUnlockPolicy.token(ssid, bssid, sec);
                    if (token == null) System.out.println("reason unavailable");
                    else System.out.println("token " + token);
                }
            }
        } catch (Throwable unavailable) {
            System.out.println("reason unavailable");
        }
        System.out.println("end");
        System.out.flush();
    }

    private static WifiInfo currentWifiInfo() {
        // IConnectivityManager.getNetworkCapabilities redacts WifiInfo without a location-info callback; prefer IWifiManager.
        WifiInfo fromWm = fromWifiManager();
        if (unredacted(fromWm)) return fromWm;
        WifiInfo fromConn = fromConnectivity();
        if (unredacted(fromConn)) return fromConn;
        return fromWm != null ? fromWm : fromConn;
    }

    private static boolean unredacted(WifiInfo wi) {
        return wi != null
                && WifiUnlockPolicy.normalizeSsid(wi.getSSID()) != null
                && WifiUnlockPolicy.normalizeBssid(wi.getBSSID()) != null;
    }

    private static WifiInfo fromConnectivity() {
        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "connectivity");
            if (!(binder instanceof IBinder)) return null;
            Object cm = Class.forName("android.net.IConnectivityManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
            Class<?> iface = Class.forName("android.net.IConnectivityManager");
            Network[] nets = (Network[]) invokeFirst(iface, cm, "getAllNetworks");
            if (nets == null) return null;
            for (Network net : nets) {
                if (net == null) continue;
                NetworkCapabilities caps = networkCapabilities(iface, cm, net);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && caps.getTransportInfo() instanceof WifiInfo wi) {
                    return wi;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static NetworkCapabilities networkCapabilities(Class<?> iface, Object cm, Network net) throws Exception {
        for (Method m : iface.getMethods()) {
            if (!m.getName().equals("getNetworkCapabilities")) continue;
            int n = m.getParameterCount();
            if (n == 3) return (NetworkCapabilities) m.invoke(cm, net, "android", null);
            if (n == 2) return (NetworkCapabilities) m.invoke(cm, net, "android");
            if (n == 1) return (NetworkCapabilities) m.invoke(cm, net);
        }
        return null;
    }

    private static WifiInfo fromWifiManager() {
        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "wifi");
            if (!(binder instanceof IBinder)) return null;
            Object wm = Class.forName("android.net.wifi.IWifiManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
            Class<?> iface = Class.forName("android.net.wifi.IWifiManager");
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals("getConnectionInfo")) continue;
                int n = m.getParameterCount();
                Object info = n == 2 ? m.invoke(wm, "android", null) : n == 1 ? m.invoke(wm, "android") : null;
                if (info instanceof WifiInfo wi && wi.getNetworkId() != -1) return wi;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object invokeFirst(Class<?> iface, Object target, String name) throws Exception {
        for (Method m : iface.getMethods())
            if (m.getName().equals(name) && m.getParameterCount() == 0) return m.invoke(target);
        return null;
    }
}
