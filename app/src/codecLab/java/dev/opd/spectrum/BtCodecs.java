package dev.opd.spectrum;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.bluetooth.BluetoothCodecConfig;
import android.bluetooth.BluetoothCodecType;
import android.os.Build;
import android.os.Parcel;
import android.util.Log;
import dev.opd.spectrum.google.hook.HookEnv;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Vector entry of the codecLab build. libspectrum_bt registers L2HC and SSC in the Bluetooth stack;
 * this class names them for the framework and moves their audio off the QCOM offload path.
 */
@TargetApi(35) // loaded only by Vector on the Android 17 pad
public final class BtCodecs extends XposedModule {
    private static final String TAG = "SpectrumBt";
    private static final String[] STACKS = {"/system/lib64/libbluetooth_jni.so", "/apex/com.android.bt/lib64/libbluetooth_jni.so"};

    /** Codec places and object layout belong to the stack's code. Firmware we didn't verify is compared, once per process and only when asked. */
    private static final class Stack {
        static final String DIFFERENCE = Firmware.verified() ? null : difference();

        private static String difference() {
            try {
                System.loadLibrary("spectrum_codecs");
                for (String file : STACKS) if (Files.exists(Path.of(file))) return NativeCodecs.stackDifference(file);
                return "library";
            } catch (UnsatisfiedLinkError | RuntimeException unavailable) {
                return "check";
            }
        }
    }

    private record Codec(String name, long id) {}
    private static final Codec SSC = new Codec("SSC", 0x01030075ffL), L2HC = new Codec("L2HC", 0x4c37027dffL);
    // CODEC_ID_OPUS: audio service maps it to the software Bluetooth HAL instead of offloaded SBC.
    private static final long SOFTWARE_ROUTE = 0x0100e0ffL;

    private Map<Integer, Codec> loaded; // Bluetooth process only: fixed when the library registered them

    /** Codecs by place: what the Bluetooth process registered; elsewhere, those switched on in Spectrum now. */
    private Map<Integer, Codec> codecs() {
        if (loaded != null) return loaded;
        if (Stack.DIFFERENCE != null) return Map.of();
        int[] slots = CodecSlots.parse(HookEnv.property("persist.spectrum.bt.slots"));
        Map<Integer, Codec> codecs = new LinkedHashMap<>();
        if (!"0".equals(HookEnv.property("persist.spectrum.bt.ssc"))) codecs.put(slots[0], SSC);
        if (!"0".equals(HookEnv.property("persist.spectrum.bt.l2hc"))) codecs.put(slots[1], L2HC);
        return codecs;
    }

    /** Ours only use 8 to 15, so the stock codecs never start the comparison. */
    private Codec codec(int slot) {
        return slot < 8 || slot > 15 ? null : codecs().get(slot);
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        if (!Firmware.supported()) {
            log(Log.WARN, TAG, "unsupported Android " + Build.DISPLAY + "; module inactive");
            return;
        }
        // Other firmware waits for onPackageReady, where repeated crashes can be told.
        if (STACK.equals(param.getProcessName()) && Firmware.verified()) startStack();
        hook(BluetoothCodecType.class, "createFromType", chain -> {
            int slot = (Integer) chain.getArg(0);
            Codec codec = codec(slot);
            return codec != null ? type(slot, codec.id, codec.name) : chain.proceed();
        }, int.class);
        hook(BluetoothCodecConfig.class, "getCodecName", chain -> {
            Codec codec = codec((Integer) chain.getArg(0));
            return codec != null ? codec.name : chain.proceed();
        }, int.class);
    }

    private static final String STACK = "com.android.bluetooth";

    private void startStack() {
        System.loadLibrary("spectrum_bt");
        loaded = codecs();
        StringBuilder names = new StringBuilder("Bluetooth: ready:");
        loaded.forEach((slot, codec) -> names.append(' ').append(codec.name).append(' ').append(slot));
        log(Log.INFO, null, names.toString()); // tools.sh reads this line
        hook(BluetoothCodecType.class, "writeToParcel", chain -> {
            long id = ((BluetoothCodecType) chain.getThisObject()).getCodecId();
            for (Map.Entry<Integer, Codec> entry : loaded.entrySet()) {
                if (entry.getValue().id != id) continue;
                type(entry.getKey(), SOFTWARE_ROUTE, entry.getValue().name).writeToParcel((Parcel) chain.getArg(0), (Integer) chain.getArg(1));
                return null;
            }
            return chain.proceed();
        }, Parcel.class, int.class);
    }

    // ColorOS developer options list fixed codec rows; ours are added with value ADDED + their place.
    private static final int ADDED = 1000;
    private static final String DEVELOPMENT = "com.oplus.settings.feature.othersettings.development.";
    private static final String[] CODEC_LISTS = {
            "BluetoothAudioCodecPreferenceController", "NewBluetoothAudioCodecPreferenceController"};

    private boolean listed; // Vector reports a package again when Android reloads it; a second hook would add rows twice.

    @Override
    public synchronized void onPackageReady(PackageReadyParam param) {
        if (listed || !Firmware.supported()) return;
        if (STACK.equals(param.getPackageName()) && param.isFirstPackage() && !Firmware.verified()) {
            listed = true;
            boolean paused = HookEnv.paused(param.getApplicationInfo());
            if (!paused && Stack.DIFFERENCE == null) {
                startStack();
                return;
            }
            loaded = Map.of();
            log(Log.WARN, TAG, "codecs left out: " + (paused ? "Bluetooth kept crashing" : Stack.DIFFERENCE));
            log(Log.INFO, null, "Bluetooth: ready: " + (paused ? "paused" : "unknown")); // tools.sh reads this line
        }
        if (!"com.android.settings".equals(param.getPackageName())) return;
        listed = true;
        for (String name : CODEC_LISTS) {
            try {
                hookCodecList(Class.forName(DEVELOPMENT + name, false, param.getClassLoader()));
            } catch (ClassNotFoundException error) {
                log(Log.WARN, TAG, name + " missing", error);
            }
        }
        // The popup reads its rows from XML; copy the controller's edited rows into it.
        try {
            Class<?> base = Class.forName(DEVELOPMENT + "OplusAbstractBluetoothCodecListPreferenceController",
                    false, param.getClassLoader());
            hook(base, "updateState", chain -> {
                Object controller = chain.getThisObject();
                Object preference = field(base, "mPreference").get(controller);
                Object rows = field(base, "mListSummaries").get(controller);
                Object values = field(base, "mListValues").get(controller);
                if (preference != null && rows != null && values != null) {
                    Class<?> c = preference.getClass();
                    c.getMethod("setEntries", CharSequence[].class).invoke(preference, rows);
                    c.getMethod("setEntryValues", CharSequence[].class).invoke(preference, values);
                }
                return chain.proceed();
            }, preferenceClass(param.getClassLoader()));
        } catch (ReflectiveOperationException error) {
            log(Log.WARN, TAG, "codec list base missing", error);
        }
    }

    private static Class<?> preferenceClass(ClassLoader loader) throws ClassNotFoundException {
        return Class.forName("androidx.preference.Preference", false, loader);
    }

    private static java.lang.reflect.Field field(Class<?> owner, String name) throws NoSuchFieldException {
        java.lang.reflect.Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @SuppressLint("WrongConstant") // vendor codec types are outside the SDK enum
    private void hookCodecList(Class<?> list) {
        hook(list, "getListValues", chain -> {
            String[] values = (String[]) chain.proceed();
            for (int slot : codecs().keySet()) values = append(values, "" + (ADDED + slot));
            return values;
        });
        hook(list, "getListSummaries", chain -> {
            String[] rows = (String[]) chain.proceed();
            for (Codec codec : codecs().values()) rows = append(rows, codec.name);
            return rows;
        });
        hook(list, "getCurrentIndexByConfig", chain -> {
            BluetoothCodecConfig config = (BluetoothCodecConfig) chain.getArg(0);
            int slot = config == null ? -1 : config.getCodecType();
            if (!codecs().containsKey(slot)) return chain.proceed();
            return List.of((String[]) list.getMethod("getListValues").invoke(chain.getThisObject())).indexOf("" + (ADDED + slot));
        }, BluetoothCodecConfig.class);
        hook(list, "writeConfigurationValues", chain -> {
            String value = String.valueOf(chain.getArg(0));
            int slot = value.matches("10\\d\\d") ? Integer.parseInt(value) - ADDED : -1;
            Codec codec = codecs().get(slot);
            if (codec == null) return chain.proceed();
            Object controller = chain.getThisObject();
            Method selectable = list.getSuperclass().getDeclaredMethod("getSelectableByCodecType", int.class);
            selectable.setAccessible(true);
            BluetoothCodecConfig peer = (BluetoothCodecConfig) selectable.invoke(controller, slot);
            // L2HC: 48 kHz only (clean-room encoder); SSC: highest rate the earbuds offer.
            int rate = codec == L2HC ? BluetoothCodecConfig.SAMPLE_RATE_48000
                    : peer != null ? Integer.highestOneBit(peer.getSampleRate()) : 0;
            java.lang.reflect.Field field = list.getSuperclass().getDeclaredField("mBluetoothA2dpConfigStore");
            field.setAccessible(true);
            Object store = field.get(controller);
            Class<?> c = store.getClass();
            c.getMethod("setCodecType", BluetoothCodecType.class).invoke(store, type(slot, codec.id, codec.name));
            c.getMethod("setCodecPriority", int.class).invoke(store, BluetoothCodecConfig.CODEC_PRIORITY_HIGHEST);
            c.getMethod("setSampleRate", int.class).invoke(store, rate);
            c.getMethod("setBitsPerSample", int.class).invoke(store, BluetoothCodecConfig.BITS_PER_SAMPLE_24);
            c.getMethod("setChannelMode", int.class).invoke(store, BluetoothCodecConfig.CHANNEL_MODE_STEREO);
            return null;
        }, Object.class);
    }

    private static String[] append(String[] rows, String row) {
        String[] out = java.util.Arrays.copyOf(rows, rows.length + 1);
        out[rows.length] = row;
        return out;
    }

    private void hook(Class<?> owner, String name, XposedInterface.Hooker hooker, Class<?>... args) {
        try {
            Method method = owner.getDeclaredMethod(name, args);
            hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(hooker);
        } catch (ReflectiveOperationException | RuntimeException error) {
            log(Log.WARN, TAG, "hook " + owner.getSimpleName() + "." + name + " failed", error);
        }
    }

    // The constructor is hidden; the parcel form is (native index, codec ID, name).
    private static BluetoothCodecType type(int index, long id, String name) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeInt(index);
            parcel.writeLong(id);
            parcel.writeString(name);
            parcel.setDataPosition(0);
            return BluetoothCodecType.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
