package dev.opd.spectrum;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothCodecType;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.os.Build;
import android.os.Bundle;

import java.util.Collection;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** ADB-only, silent check of the APK's encoder and Android's separate source codec list. */
public final class CodecProbe extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle results = new Bundle();
        results.putString("widevineBefore", MainActivity.widevine());
        NativeCodecs.Check check = NativeCodecs.check();
        results.putString("encoders", check.report());
        results.putInt("passed", check.passed());
        try {
            results.putString("a2dpSources", sources());
        } catch (Exception unavailable) {
            results.putString("a2dpSources", "unavailable: " + unavailable.getClass().getSimpleName());
        }
        results.putString("widevineAfter", MainActivity.widevine());
        finish(check.passed() == 9 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, results);
    }

    @SuppressLint("MissingPermission") // Only the ADB instrumentation session borrows shell permissions.
    private String sources() throws Exception {
        if (Build.VERSION.SDK_INT < 35) return "unsupported API";
        BluetoothManager manager = getTargetContext().getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) return "Bluetooth unavailable";
        UiAutomation automation = getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
        if (automation == null) return "no test automation";
        CompletableFuture<BluetoothProfile> connection = new CompletableFuture<>();
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (!connection.complete(proxy)) adapter.closeProfileProxy(profile, proxy);
            }
            @Override public void onServiceDisconnected(int profile) { connection.cancel(false); }
        };
        automation.adoptShellPermissionIdentity(Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_PRIVILEGED);
        try {
            if (!adapter.getProfileProxy(getTargetContext(), listener, BluetoothProfile.A2DP)) return "no proxy";
            BluetoothA2dp a2dp = (BluetoothA2dp) connection.get(5, TimeUnit.SECONDS);
            Collection<BluetoothCodecType> types = a2dp.getSupportedCodecTypes();
            StringJoiner names = new StringJoiner(", ");
            for (BluetoothCodecType type : types) {
                names.add(type.getCodecName() + "=0x" + Long.toHexString(type.getCodecId()));
            }
            return types.isEmpty() ? "empty response" : names.toString();
        } finally {
            automation.dropShellPermissionIdentity();
            if (!connection.cancel(false)) adapter.closeProfileProxy(BluetoothProfile.A2DP, connection.getNow(null));
        }
    }
}
