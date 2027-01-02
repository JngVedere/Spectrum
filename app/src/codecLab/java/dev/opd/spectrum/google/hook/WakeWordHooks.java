// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.app.SearchManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.*;
import dev.opd.spectrum.google.GoogleSettings;
import java.lang.reflect.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.json.JSONObject;

/**
 * OPPO's wake-word app (com.oplus.ovoicemanager.wakeup 17.1.260). Its DSP model fits this tablet and takes a
 * word of the user's choice, unlike Google's. Spectrum has it learn "헤이 구글" and opens the Google assistant
 * where OPPO would open Breeno. The numbers are its AIDL transaction codes, which survive renamed classes.
 */
final class WakeWordHooks {
  private WakeWordHooks() {}

  static final String APP = "com.oplus.ovoicemanager.wakeup";
  static final String ACTION = "dev.opd.spectrum.WAKE_WORD";
  private static final String SWITCH = "persist.spectrum.wakeword";
  private static final String BREENO = "com.heytap.speechassist";
  private static final String SDK = "com.oplus.bot.speech.sdk.wakeup.BwvSdk";
  private static final String QOS = APP + ".quickoneshot.Qos";
  private static final String MONITOR = APP + ".OplusAudioRecordingMonitor";
  private static final String RECORD = APP + ".service.OVSHotwordRecord";
  private static final String TRAIN = APP + ".train.IOVoiceTrain";
  private static final String SYLLABLES = "[\"hei1\",\"yi1\",\"gu3\",\"gu1\"]"; // customKWPinyin below, as the app passes it on.
  private static final String SETTINGS = "ef78521ca91dcc21c66d13c775ba83f04764070a7d430e68391438d9a9b2e9f1";
  private static final int START = 1, STOP = 2, NEXT = 4, FORGET = 5, CUSTOM = 3;

  private static volatile boolean starting;
  private static volatile Lesson lesson; // Set on the main thread; a second start would reset the running engine.
  private static volatile Compatibility.RecordingStop recordingStop;

  static void install(ClassLoader cl) throws Exception {
    // Only root and OPPO's own apps may start this service, so the action needs no further check.
    Method command =
        cl.loadClass(APP + ".train.OVoiceTrainService")
            .getMethod("onStartCommand", Intent.class, int.class, int.class);
    HookEnv.hook(
        command,
        chain -> {
          Object result = chain.proceed();
          Intent intent = (Intent) chain.getArg(0);
          if (intent != null && ACTION.equals(intent.getAction()))
            run((Service) chain.getThisObject(), intent.getStringExtra("do"));
          return result;
        });
    Class<?> context = Class.forName("android.app.ContextImpl");
    for (String name : new String[] {"startForegroundService", "startActivity"})
      HookEnv.hook(
          context.getDeclaredMethod(name, Intent.class),
          chain -> {
            Intent intent = (Intent) chain.getArg(0);
            String state = HookEnv.property(SWITCH);
            boolean on = "1".equals(state), off = "0".equals(state);
            if ((!on && !off)
                || intent.getComponent() == null
                || !BREENO.equals(intent.getComponent().getPackageName())) return chain.proceed();
            if (on) {
              HookEnv.info("wake word heard");
              openAssistant((Context) chain.getThisObject());
            } else {
              HookEnv.info("wake word ignored (off)");
            }
            new Handler(Looper.getMainLooper()).post(WakeWordHooks::endRecording);
            return name.equals("startActivity") ? null : intent.getComponent();
          });
    // The lesson is refused while anyone records, and Google's own "Hey Google" does so whenever the screen is on.
    HookEnv.hook(
        AudioManager.class.getMethod("getParameters", String.class),
        chain -> starting && "get_record_pid".equals(chain.getArg(0)) ? "" : chain.proceed());
    // OPPO's lesson also waits for a Chinese command after the word and fails every step without one.
    HookEnv.hook(
        HookEnv.firstMethod(cl.loadClass(SDK), "SetHParams"),
        chain -> {
          Object setup = chain.getArg(0);
          Lesson active = lesson;
          if (active != null) {
            setup.getClass().getField("enable_oneshot_register").setBoolean(setup, false);
            if (setup.getClass().getField("mode").getInt(setup) == 0) active.started = true;
          }
          return chain.proceed();
        });
    try {
      installQuickOneshotGate(cl);
    } catch (Exception | LinkageError e) {
      HookEnv.error("Wake word QuickOneshot unchanged", e);
    }
    try {
      installRecordingCount(cl);
    } catch (Exception | LinkageError e) {
      HookEnv.error("Wake word recording count unchanged", e);
    }
    try {
      installSensitivity(cl);
    } catch (Exception | LinkageError e) {
      HookEnv.error("Wake word sensitivity unchanged", e);
    }
    try {
      installRecordingStop(cl);
    } catch (ClassNotFoundException | NoSuchMethodException missing) {
      HookEnv.info("Wake word recording stop unsupported");
    } catch (Exception | LinkageError e) {
      HookEnv.error("Wake word recording stop unchanged", e);
    }
    HookEnv.info("Wake word ready");
  }

  /**
   * At its start the app counts "Hey Google" listening as a recording, but Android never reports that one's end. The
   * count then stays above 0 and every wake word is dropped ("local_policy"). Count only what Android reports.
   */
  private static void installRecordingCount(ClassLoader cl) throws Exception {
    Method sync = HookEnv.pinnedMethod(cl, MONITOR, "j", AudioManager.class);
    Field count = HookEnv.pinnedField(cl, MONITOR, "c");
    if (!Compatibility.recordingCountReady(sync, count)) {
      HookEnv.info("Wake word recording count unchanged");
      return;
    }
    count.setAccessible(true);
    HookEnv.hook(sync, chain -> {
      Object result = chain.proceed();
      AudioManager audio = (AudioManager) chain.getArg(0);
      if (audio != null) count.setInt(chain.getThisObject(), audio.getActiveRecordingConfigurations().size());
      return result;
    });
    HookEnv.info("Wake word recording count ready");
  }

  /**
   * The app checks the word a second time at sensitivity 0.85, made for Mandarin: 17-22 of 24 Korean voices pass, at
   * 0.95 23-24 do. The voice check still follows. Only a changed copy of its settings file is used, for our word only.
   */
  private static void installSensitivity(ClassLoader cl) throws Exception {
    Class<?> sdk = cl.loadClass(SDK);
    Class<?> listener = cl.loadClass(SDK + "Listener");
    Method init = sdk.getDeclaredMethod("init", String.class, String.class, listener);
    Method reinit = sdk.getDeclaredMethod("reinit", String.class, String.class);
    if (!Compatibility.sensitivityReady(init, reinit, listener)) {
      HookEnv.info("Wake word sensitivity unchanged");
      return;
    }
    for (Method m : new Method[] {init, reinit})
      HookEnv.hook(m, chain -> {
        Object[] args = chain.getArgs().toArray();
        if (args[0] != null && args[1] != null && ((String) args[1]).contains(SYLLABLES)) args[0] = sensitive((String) args[0]);
        return chain.proceed(args);
      });
    HookEnv.info("Wake word sensitivity ready");
  }

  private static String sensitive(String config) {
    try {
      JSONObject json = new JSONObject(config);
      Path original = Paths.get(json.getString("irDat"));
      byte[] file = Files.readAllBytes(original);
      if (!SETTINGS.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file)))) {
        HookEnv.info("Wake word settings file is unknown");
        return config;
      }
      // The file is XORed and holds an MD5 of its text at 16: these bytes turn 0.85 into 0.95 and fix the MD5.
      byte[] md5 = HexFormat.of().parseHex("03b74ec9ff2120cde222c201b4b2fcc5");
      for (int i = 0; i < md5.length; i++) file[16 + i] ^= md5[i];
      file[571] ^= 1;
      Path copy = original.getParent().resolveSibling("spectrum_wake.dat"); // The app's own files folder.
      Files.write(copy, file);
      String changed = json.put("irDat", copy.toString()).toString();
      HookEnv.info("Wake word sensitivity raised");
      return changed;
    } catch (Exception e) {
      HookEnv.error("Wake word sensitivity unchanged", e);
      return config;
    }
  }

  /**
   * After the wake word the app records on for Breeno, and hears no new wake word until that ends 9.5 s later. Ends it
   * the way the app itself does when a wake is cancelled.
   */
  private static void installRecordingStop(ClassLoader cl) throws Exception {
    recordingStop = null;
    Method generation = HookEnv.pinnedMethod(cl, RECORD, "b");
    Method stop = HookEnv.pinnedMethod(cl, RECORD, "e", long.class);
    Compatibility.RecordingStop handle = Compatibility.recordingStop(generation, stop);
    if (handle == null) {
      HookEnv.info("Wake word recording stop unchanged");
      return;
    }
    recordingStop = handle;
    HookEnv.info("Wake word recording stop ready");
  }

  private static void endRecording() {
    Compatibility.RecordingStop stop = recordingStop;
    if (stop == null) return;
    try {
      if (stop.run()) HookEnv.info("Wake word recording ended");
    } catch (Exception | LinkageError e) {
      HookEnv.error("Wake word recording goes on", e);
    }
  }

  private static void installQuickOneshotGate(ClassLoader cl) throws Exception {
    Method gate = HookEnv.pinnedMethod(cl, QOS, "u", Context.class);
    if (!Compatibility.quickOneshotReady(gate)) {
      HookEnv.info("Wake word QuickOneshot unchanged");
      return;
    }
    // Breeno advertises QuickOneshot even when disabled. Its binder wait costs 3 s after voice verification.
    HookEnv.hook(gate, chain -> {
      Object supported = chain.proceed();
      if (!Boolean.TRUE.equals(supported)) return supported;
      Context caller = (Context) chain.getArg(0);
      boolean enabled = caller.getPackageManager().getApplicationInfo(BREENO, 0).enabled;
      return !GoogleSettings.skipBreenoQuickStart(HookEnv.property(SWITCH), enabled);
    });
    HookEnv.info("Wake word QuickOneshot gate ready");
  }

  /**
   * Per-feature target checks for {@link WakeWordHooks}. Kept in a nested class so JVM unit tests
   * can exercise it without loading {@code XposedInterface}.
   */
  static final class Compatibility {
    private Compatibility() {}

    static boolean quickOneshotReady(Method gate) {
      return matches(gate, true, boolean.class, Context.class);
    }

    static boolean recordingCountReady(Method sync, Field count) {
      return matches(sync, false, void.class, AudioManager.class)
          && count != null
          && !Modifier.isStatic(count.getModifiers())
          && !Modifier.isFinal(count.getModifiers())
          && count.getType() == int.class
          && count.getDeclaringClass().isAssignableFrom(sync.getDeclaringClass());
    }

    static boolean sensitivityReady(Method init, Method reinit, Class<?> listener) {
      return listener != null
          && matches(init, false, int.class, String.class, String.class, listener)
          && matches(reinit, false, int.class, String.class, String.class)
          && init.getDeclaringClass() == reinit.getDeclaringClass();
    }

    static RecordingStop recordingStop(Method generation, Method stop) {
      if (!matches(generation, false, long.class)
          || !matches(stop, false, void.class, long.class)
          || generation.getDeclaringClass() != stop.getDeclaringClass()) return null;
      Field instance = singletonField(generation.getDeclaringClass());
      if (instance == null) return null;
      instance.setAccessible(true);
      generation.setAccessible(true);
      stop.setAccessible(true);
      return new RecordingStop(generation.getDeclaringClass(), instance, generation, stop);
    }

    private static Field singletonField(Class<?> type) {
      // OVSHotwordRecord's static instance field shares the obfuscated name "e" with e(long), so it cannot share a
      // NameFinder key with the method; accept only a single static self-typed field on the pinned class.
      Field found = null;
      for (Field f : type.getDeclaredFields()) {
        if (!Modifier.isStatic(f.getModifiers()) || f.getType() != type) continue;
        if (found != null) return null;
        found = f;
      }
      return found;
    }

    private static boolean matches(Method method, boolean wantStatic, Class<?> returnType, Class<?>... params) {
      return method != null
          && Modifier.isStatic(method.getModifiers()) == wantStatic
          && !Modifier.isAbstract(method.getModifiers())
          && method.getReturnType() == returnType
          && Arrays.equals(method.getParameterTypes(), params);
    }

    static final class RecordingStop {
      final Class<?> type;
      final Field instance;
      final Method generation;
      final Method stop;

      private RecordingStop(Class<?> type, Field instance, Method generation, Method stop) {
        this.type = type;
        this.instance = instance;
        this.generation = generation;
        this.stop = stop;
      }

      boolean run() throws ReflectiveOperationException {
        Object recorder = instance.get(null);
        if (!type.isInstance(recorder)) return false;
        Object token = generation.invoke(recorder);
        stop.invoke(recorder, token);
        return true;
      }
    }
  }

  private static void run(Service service, String what) {
    try {
      if ("open".equals(what)) {
        openAssistant(service);
        service.stopSelf();
        return;
      }
      IBinder trainer = service.onBind(new Intent());
      if ("train".equals(what)) {
        if (lesson != null) {
          // OPPO's engine still ends the old lesson, so the new one starts after that.
          lesson.again = true;
          if (!lesson.over) call(trainer, STOP, null);
          return;
        }
        lesson = new Lesson(service, trainer);
        call(trainer, START, lesson);
      } else if ("stop".equals(what)) {
        if (lesson != null) lesson.again = false;
        call(trainer, STOP, null);
        if (lesson == null) service.stopSelf();
      } else if ("forget".equals(what)) {
        call(trainer, FORGET, null);
        service.stopSelf();
      }
    } catch (Throwable t) {
      HookEnv.error("wake word " + what + " failed", t);
      boolean started = lesson != null && lesson.started;
      if (lesson != null) lesson.main.removeCallbacksAndMessages(null); // Its time limit would end the next lesson.
      lesson = null;
      tell(service, "호출어 작업을 시작하지 못했습니다.", 0, true, false, started);
      service.stopSelf();
    }
  }

  private static void call(IBinder trainer, int code, IBinder lesson) throws RemoteException {
    Parcel in = Parcel.obtain(), out = Parcel.obtain();
    try {
      in.writeInterfaceToken(TRAIN);
      if (code == START) {
        in.writeInt(4);
        in.writeInt(CUSTOM);
        in.writeStrongBinder(lesson);
        Bundle word = new Bundle();
        word.putString("customKW", "헤이 구글");
        // The model only knows Mandarin syllables and wants at least four. Of 40 spellings this one matched the most
        // Korean voices (20 of 24); English "Hey Google" does not match it.
        word.putString("customKWPinyin", "hei1_yi1_gu3_gu1");
        in.writeInt(1);
        word.writeToParcel(in, 0);
      } else if (code == FORGET) in.writeInt(CUSTOM);
      starting = code == START;
      trainer.transact(code, in, out, 0);
      out.readException();
    } finally {
      starting = false;
      in.recycle();
      out.recycle();
    }
  }

  /** IOVoiceTrainCallback: shows what to do and asks for the next step. */
  private static final class Lesson extends Binder {
    private final Service service;
    private final IBinder trainer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int heard;
    private volatile boolean over, again, started;

    Lesson(Service service, IBinder trainer) {
      this.service = service;
      this.trainer = trainer;
      main.postDelayed(this::giveUp, 120_000);
    }

    @Override
    protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
      if (code < 1 || code > 8) return super.onTransact(code, in, out, flags);
      in.enforceInterface(TRAIN + "Callback");
      int first = in.dataAvail() >= 4 ? in.readInt() : 0, second = in.dataAvail() >= 4 ? in.readInt() : 0;
      if (code != 8) HookEnv.info("wake word lesson " + code + " " + first + " " + second); // 8 is the sound level
      switch (code) {
        case 1 -> {
          started = true;
          tell(service, "준비하고 있습니다. 안내가 나오면 말하세요.", 0, false, false, true);
          next(1500);
        }
        case 5 -> tell(service, "지금 “헤이 구글”이라고 말하세요. (%s/4)", heard + 1, false, false, true);
        case 6 -> {
          tell(service, "잘 들리지 않았습니다. 잠시 기다리세요.", 0, false, false, true);
          next(2500);
        }
        case 7 -> {
          heard++;
          tell(service, "들었습니다. 잠시 기다리세요.", 0, false, false, true);
          next(2000);
        }
        case 4 -> end("“헤이 구글” 등록을 마쳤습니다. 화면을 끄고 불러 보세요.", 0, true);
        case 2 -> end("등록하지 못했습니다. 오류 %s", first, false);
        case 3 -> end("등록을 멈췄습니다.", 0, false);
        default -> {}
      }
      if (out != null) out.writeNoException();
      return true;
    }

    private void next(long wait) {
      main.postDelayed(
          () -> {
            try {
              call(trainer, NEXT, null);
            } catch (Throwable t) {
              HookEnv.error("wake word lesson stopped", t);
            }
          },
          wait);
    }

    private void giveUp() {
      try {
        call(trainer, STOP, null);
      } catch (Throwable t) {
        HookEnv.error("wake word lesson did not stop", t);
      }
      end("등록 시간이 지났습니다. 다시 시도하세요.", 0, false); // Without an answer to STOP, no new lesson could start.
    }

    private void end(String text, int number, boolean learned) {
      over = true;
      main.removeCallbacksAndMessages(null);
      if (!again) tell(service, text, number, true, learned, started);
      main.postDelayed(
          () -> {
            if (lesson == this) lesson = null;
            if (again) run(service, "train");
            else service.stopSelf();
          },
          3000);
    }
  }

  /**
   * Spectrum shows it: ColorOS blocks this app's notifications, and with them its toasts. The text is in Korean, with
   * {@code number} for its %s, and Spectrum shows it in the language chosen there.
   */
  private static void tell(Context c, String text, int number, boolean done, boolean learned, boolean started) {
    c.sendBroadcast(
        new Intent(ACTION).setPackage("dev.opd.spectrum").putExtra("text", text).putExtra("number", number).putExtra("done", done)
            .putExtra("learned", learned).putExtra("started", started));
  }

  /** Only opens with one of {@link HookEnv#assistantGestures} on. */
  static void launchAssist(Context c, Bundle how) throws Exception {
    // ColorOS drops plain requests; SystemUiHooks lets through the power button's (6) and the corner swipe's (1).
    how.putInt("invocation_type", HookEnv.on(GoogleSettings.POWER_KEY) ? 6 : 1);
    HookEnv.firstMethod(SearchManager.class, "launchAssist").invoke(c.getSystemService(SearchManager.class), how);
  }

  private static void openAssistant(Context c) {
    try {
      Bundle how = new Bundle();
      how.putBoolean(ACTION, true); // AssistantHooks.installOneAnswer
      launchAssist(c, how);
      HookEnv.info("wake word asked for the assistant");
    } catch (Throwable t) {
      HookEnv.error("wake word could not open the assistant", t);
    }
  }
}
