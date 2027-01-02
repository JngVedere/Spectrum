// SPDX-License-Identifier: GPL-3.0-only
// Structure adapted from ColorCTS ModuleMain (MIT, see THIRD_PARTY_LICENSE_COLORCTS.txt).
package dev.opd.spectrum.google.hook;

import dev.opd.spectrum.Firmware;
import dev.opd.spectrum.PhoneLinkPolicy;
import dev.opd.spectrum.RootTraces;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;
import dev.opd.spectrum.google.NetflixPresets;
import io.github.libxposed.api.XposedModule;
import java.util.HashSet;
import java.util.Set;

/**
 * Vector entry for Spectrum's Google integrations (ported from Ember). A switch's hooks are only
 * installed when it was on as the process started, and every hook checks the switch again when it
 * runs: turning something off applies straight away, turning it on needs a soft reboot.
 */
public final class GoogleModuleEntry extends XposedModule {
  private boolean systemInstalled;

  @Override
  public void onModuleLoaded(ModuleLoadedParam param) {
    HookEnv.init(this);
    // Some Vector boot paths load modules after the system-server lifecycle event.
    if (param.isSystemServer()) installSystem(Thread.currentThread().getContextClassLoader());
  }

  @Override
  public void onSystemServerStarting(SystemServerStartingParam param) {
    installSystem(param.getClassLoader());
  }

  private synchronized void installSystem(ClassLoader cl) {
    if (systemInstalled || cl == null || !Firmware.supported()) return;
    try {
      cl.loadClass("com.android.server.SystemServer");
    } catch (Throwable notServicesLoader) {
      return;
    }
    // Spectrum's soft reboot starts the count again, so the next one tries the hooks once more.
    if (!Firmware.verified() && Firmware.looping(HookEnv.property("sys.system_server.start_count"))) {
      HookEnv.info("unverified firmware keeps restarting; no hooks in system");
      return;
    }
    systemInstalled = true;
    run("restart guard", () -> AppGuardHooks.installBoot(cl));
    run("system update", () -> UpdateHooks.install(cl));
    run("uninstall", () -> RemovalHooks.install(cl));
    run("normal restart", () -> RestartHooks.install(cl));
    run("per-app refresh", () -> RefreshHooks.install(cl));
    run("game interpolation", () -> GameFrameHooks.install(cl));
    run("background", () -> BackgroundHooks.install(cl));
    run("power double press", () -> AssistantHooks.installDoublePress(cl));
    if (!Firmware.china()) run("power hold", () -> PowerHoldHooks.install(cl));
    run("pen", () -> PenHooks.install(cl));
    run("back tap", () -> BackTapHooks.install(cl));
    run("app update guard", () -> ThemeStoreHooks.installGuard(cl));
    run("file picker", () -> FilePickerHooks.install(cl));
    run("split gesture", () -> SplitGestureHooks.install(cl));
    run("display cutout", () -> CutoutHooks.install(cl));
    run("volume keys", () -> VolumeKeyHooks.install(cl));
    run("browser links", () -> BrowserHooks.install(cl));
    run("wifi unlock", () -> WifiUnlockHooks.installSystem(cl));
    run("power menu provider", () -> PowerMenuHooks.installSystem(cl));
    run("phone link microphone", () -> PhoneLinkHooks.installSystem(cl));
    if ("1".equals(HookEnv.property(RootTraces.KEY))) run("root hiding", () -> RootHideHooks.install(cl));
    if (Firmware.china() && HookEnv.on(GoogleSettings.CTS)) run("contextual search", () -> ContextualSearchHooks.install(cl));
    if (HookEnv.on(GoogleSettings.HOTWORD)) {
      run("Hey Google", () -> AssistantHooks.installHotword(cl));
      run("Hey Google single answer", () -> AssistantHooks.installOneAnswer(cl));
    }
    if (HookEnv.on(GoogleSettings.POWER_KEY)) run("power button", () -> AssistantHooks.installPowerKey(cl));
    if (HookEnv.on(GoogleSettings.HOTWORD)
        || HookEnv.on(GoogleSettings.POWER_KEY)
        || HookEnv.on(GoogleSettings.CORNER_ASSIST))
      run("keep Google awake", () -> AssistantHooks.installKeepAwake(cl));
    if (HookEnv.on(GoogleSettings.GLOBAL)) run("global edition", () -> GlobalHooks.install(cl));
    if (HookEnv.on(GoogleSettings.GUARD)) run("app guard", () -> AppGuardHooks.install(cl));
    // Spectrum's page reads this line to tell "saved" from "running".
    StringBuilder loaded = new StringBuilder("ready in system:");
    for (String key : GoogleSettings.KEYS)
      if (!GoogleSettings.HOMEPAGE.equals(key) && GoogleSettings.isSwitch(key) && HookEnv.on(key))
        loaded.append(' ').append(key.substring(GoogleSettings.PREFIX.length()));
    HookEnv.info(loaded.toString());
  }

  @Override
  public void onPackageReady(PackageReadyParam param) {
    // Athena's service declares android:process="system", so system_server loads its APK too.
    if (systemInstalled && BackgroundHooks.ATHENA.equals(param.getPackageName())) {
      run("Athena", () -> BackgroundHooks.installAthena(param.getClassLoader()));
      return;
    }
    if (systemInstalled && "com.android.server.telecom".equals(param.getPackageName())) {
      run("phone link redial", () -> PhoneLinkHooks.installTelecom(param.getClassLoader()));
      return;
    }
    if (systemInstalled && RootHideHooks.SETTINGS.equals(param.getPackageName())) {
      if ("1".equals(HookEnv.property(RootTraces.KEY)))
        run("debugging hiding", () -> RootHideHooks.installSettings(param.getClassLoader()));
      return;
    }
    if (!param.isFirstPackage() || !Firmware.supported()) return;
    HookEnv.app(param.getApplicationInfo());
    if (param.getPackageName().equals("com.android.settings")) {
      run("Google services row", () -> GlobalHooks.installSettings(param.getClassLoader()));
      run("Google services search", () -> GlobalHooks.installSettingsSearch(param.getClassLoader()));
      run("Settings entry", () -> SettingsPageHooks.install(param.getClassLoader()));
      run("Settings menus", () -> SettingsMenuHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(SettingsMenuHooks.NOTICES)) {
      run("Settings notices", () -> SettingsMenuHooks.installNotices(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(PhoneLinkHooks.PKG)) {
      if (!PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) {
        run("phone link", () -> PhoneLinkHooks.install(param.getClassLoader()));
        run("phone link call sound", () -> PhoneLinkHooks.installCallAudio(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(PhoneLinkHooks.INCALLUI)) {
      if (!PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) {
        run("phone link call label", () -> PhoneLinkHooks.installInCallUi(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(PhoneLinkUiHooks.CONTACTS)) {
      if (!PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) {
        run("phone link dialer banner", () -> PhoneLinkUiHooks.installContacts(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(PhoneLinkUiHooks.MMS)) {
      if (!PhoneLinkPolicy.parseTokens(HookEnv.property(PhoneLinkPolicy.KEY)).isEmpty()) {
        run("phone link messages", () -> PhoneLinkUiHooks.installMms(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(GameFrameHooks.COSA)) {
      run("game interpolation", () -> GameFrameHooks.installCosa(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(HookTargets.BATTERY)) {
      if (!Firmware.china()) run("AI battery", () -> BatteryHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals("com.netflix.mediaclient")) {
      NetflixPresets.Preset preset = NetflixPresets.find(HookEnv.property("persist.spectrum.netflix"));
      if (preset == null) return;
      run("Netflix", () -> GoogleAppSpoof.netflix(param.getClassLoader(), preset));
      HookEnv.info("Netflix identity ready: " + preset.id());
      return;
    }
    if (param.getPackageName().equals(PanelWidgetHooks.PANEL)) {
      boolean widgets = "1".equals(HookEnv.property("persist.spectrum.widgets")), korean = SearchHooks.korean('w');
      if (widgets || korean) run("panel cards", () -> PanelWidgetHooks.install(param.getClassLoader(), widgets, korean));
      if (korean) {
        run("panel Google Lens button", () -> LensHooks.installPanel(param.getClassLoader()));
        run("panel quick services", PanelWidgetHooks::installServices);
        run("panel recent apps", () -> PanelWidgetHooks.installRecent(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(DevicePictureHooks.DEVICES)) {
      if ("1".equals(HookEnv.property(DevicePictureHooks.SWITCH))) run("device pictures", () -> DevicePictureHooks.installDevices(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(DevicePictureHooks.WIRELESS)) {
      // Checks the switch each time the page opens, so this system app needs no restart.
      run("device picture setting", () -> DevicePictureHooks.installSettings(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(ThemeStoreHooks.STORE)) {
      run("Theme Store", () -> ThemeStoreHooks.install(param.getClassLoader(), param.getApplicationInfo().sourceDir));
      return;
    }
    if (param.getPackageName().equals(SearchHooks.STOCK)) {
      if (SearchHooks.korean('s')) {
        run("search box", () -> SearchHooks.install(param.getClassLoader()));
        run("Play search", () -> PlaySearchHooks.install(param.getClassLoader()));
        run("Google Calendar search", () -> CalendarSearchHooks.install(param.getClassLoader()));
        run("result tabs", () -> ResultTabHooks.install(param.getClassLoader()));
        run("Google Lens button", () -> LensHooks.install(param.getClassLoader()));
        run("AI answer text", () -> AiSearchHooks.installAnswer(param.getClassLoader()));
        run("Korean rankings", () -> RankHooks.install(param.getClassLoader()));
      }
      return;
    }
    if (param.getPackageName().equals(AiSearchHooks.APP)) {
      if (SearchHooks.korean('s')) run("AI Search language", () -> AiSearchHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(HelpHooks.APP)) {
      if (SearchHooks.korean('s')) run("help pages", () -> HelpHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(WakeWordHooks.APP)) {
      run("wake word", () -> WakeWordHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(GlobalHooks.PHOTOS)) {
      run("Quick Share button", () -> GlobalHooks.installPhotos(param.getClassLoader()));
      if (HookEnv.on(GoogleSettings.GLOBAL)) run("Google Lens in photos", () -> LensHooks.installPhotos(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(LensHooks.SIDEBAR)) {
      if (HookEnv.on(GoogleSettings.GLOBAL) && HookEnv.on(GoogleSettings.CTS))
        run("sidebar screen translation", () -> LensHooks.installSidebar(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals(MindSpaceHooks.APP)) {
      run("Mind Space", () -> MindSpaceHooks.install(param.getClassLoader()));
      return;
    }
    if (param.getPackageName().equals("com.android.launcher")) {
      run("dock icon", () -> LauncherHooks.installDock(param.getClassLoader()));
      // First: without it the launcher rearranges the icons.
      if ("1".equals(HookEnv.property(LauncherHooks.GRID)))
        run("tablet grid", () -> LauncherHooks.installGrid(param.getClassLoader()));
      if (Firmware.china()) run("left page", () -> DiscoverHooks.install(param.getClassLoader()));
      else run("Circle to Search tuning", () -> LauncherHooks.installGlobalCts(param.getClassLoader()));
      if (HookEnv.on(GoogleSettings.INDICATOR)) run("page indicator", () -> LauncherHooks.installIndicator(param.getClassLoader()));
    }
    // Before the pause below: it keeps SystemUI from crashing while a phone is linked.
    if (param.getPackageName().equals("com.android.systemui"))
      run("phone link SIM", () -> PhoneLinkHooks.installSystemUi(param.getClassLoader()));
    // Also with every switch off, or a saved pause could never clear. Not the launcher: without the grid hook it rearranges icons.
    if (param.getPackageName().equals("com.android.systemui") && HookEnv.paused(param.getApplicationInfo())) return;
    if (param.getPackageName().equals("com.android.systemui")) {
      run("wifi unlock ui", () -> WifiUnlockHooks.installSystemUi(param.getClassLoader()));
      run("notification snooze", () -> SettingsMenuHooks.installSnooze(param.getClassLoader()));
      if (!Firmware.china())
        run("Circle to Search tuning", () -> SystemUiHooks.installGlobalCts(param.getClassLoader()));
      if ("1".equals(HookEnv.property(PowerMenuHooks.KEY)))
        run("power menu", () -> PowerMenuHooks.install(param.getClassLoader()));
      if (StatusBarHooks.wanted()) {
        run("capsules", () -> CapsuleHooks.install(param.getClassLoader()));
        run("status bar", () -> StatusBarHooks.install(param.getClassLoader()));
      }
    }
    if (param.getPackageName().equals(ContextualSearchHooks.GSA) && (SearchHooks.korean('s') || SearchHooks.korean('w') || HookEnv.on(GoogleSettings.GLOBAL)))
      run("Google Lens links", LensHooks::installLinks);
    if (!Firmware.china()) return;
    boolean cts = HookEnv.on(GoogleSettings.CTS);
    boolean corner = HookEnv.on(GoogleSettings.CORNER_ASSIST);
    boolean power = HookEnv.on(GoogleSettings.POWER_KEY);
    if (!cts && !corner && !power) return;
    ClassLoader cl = param.getClassLoader();
    switch (param.getPackageName()) {
      case "com.android.systemui":
        run(
            "SystemUI",
            () -> {
              if (SystemUiHooks.install(cl)) HookEnv.info("Google integrations ready in systemui");
            });
        break;
      case "com.android.launcher":
        if (cts || corner)
          run(
              "launcher",
              () -> {
                if (LauncherHooks.install(cl)) HookEnv.info("Google integrations ready in launcher");
              });
        break;
      case ContextualSearchHooks.GSA:
        if (cts) {
          run("Google app", () -> GoogleAppSpoof.install(cl));
          run("scroll translation", () -> ScrollTranslateHooks.install(cl));
          HookEnv.info("Google integrations ready in google");
        }
        break;
      default:
    }
  }

  private interface Step {
    void run() throws Exception;
  }

  private static final Set<String> done = new HashSet<>();

  /** Once per process: Vector reports a package as ready again each time Android reloads it in the same process. */
  private static synchronized void run(String label, Step step) {
    if (done.contains(label)) return;
    try {
      step.run();
      done.add(label);
    } catch (Throwable t) {
      HookEnv.error(label + " hooks failed", t);
    }
  }
}
