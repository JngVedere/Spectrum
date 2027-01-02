package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.net.wifi.ScanResult;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.PlayLinks;

import java.io.IOException;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class ToolsPanel {
    static final int LENS_REQUEST = 23;
    private static final String GOOGLE = GoogleSettings.GOOGLE;
    private static final String FIND_HUB = "com.google.android.apps.adm";
    private final HostActivity activity;
    private final RootControl root;
    private final ToolRunner runner;
    private final Map<Button, Supplier<Intent[]>> shortcuts = new HashMap<>();
    private final Set<Button> unavailable = new HashSet<>();
    final AppCheck versions;
    private final Map<String, Switch> cleanup = new LinkedHashMap<>();
    private final Map<Integer, List<Runnable>> reads = new LinkedHashMap<>();
    private final Consumer<Set<String>> onBackground;
    private Consumer<List<String>> onHideRoot;
    private GoogleControls integrations;
    private WakeWordControls wakeWordControls;
    private StatusBarControls statusBarControls;
    private FontControls fontControls;
    private BluetoothControls bluetoothControls;
    private WifiUnlockControls wifiUnlockControls;
    private SettingsBackupControls backupControls;
    private PowerControls powerControls;
    private GameControls gameControls;
    private BackTapControls backTapControls;
    private Switch pen, installScan, hideRoot, grid, entry, aiBattery, boost, wifi, audio, volumeBlock;
    private final Map<Integer, Button> volumeSteps = new LinkedHashMap<>();
    /** The apps whose landscape display cutout is hidden. */
    private Set<String> cutoutApps = Set.of();
    Switch developer;
    private final Map<String, Switch> themes = new LinkedHashMap<>();
    private final Map<String, Button> leftPages = new LinkedHashMap<>();
    private Set<String> pens = Set.of(); // The chosen apps, also while the switch is off.
    private Set<String> background;
    private final AudioStore audioStore;

    private final class Pages implements ToolRunner.Page {
        private final BiConsumer<Integer, Boolean> onLoading;

        Pages(BiConsumer<Integer, Boolean> onLoading) {
            this.onLoading = onLoading;
        }

        @Override public void loading(int tab, boolean on) { onLoading.accept(tab, on); }
        @Override public void reopen(int tab) { open(tab); }
        @Override public void enableExtras() { ToolsPanel.this.enableExtras(); }
        @Override public boolean allows(int card) { return allowCard(card); }
        @Override public boolean asksRebootItself() { return wakeWordControls != null && wakeWordControls.inLesson(); }
    }

    ToolsPanel(HostActivity activity, Executor worker, RootControl root, Runnable openApps,
            Consumer<Set<String>> onBackground, BiConsumer<Integer, Boolean> onLoading) {
        this.activity = activity;
        this.root = root;
        this.onBackground = onBackground;
        runner = new ToolRunner(activity, worker, root, new Pages(onLoading));
        audioStore = new AudioStore(activity, root);
        versions = new AppCheck(activity);
        boolean lab = BuildConfig.BUILD_TYPE.equals("codecLab");
        // 2. 글로벌화 & 3. Google
        if (lab) {
            KoreanControls koreanControls = new KoreanControls(runner, card(R.id.globalPage, R.string.korean_title));
            if (Firmware.showsTab(R.id.globalTab)) onOpen(R.id.globalTab, koreanControls::refresh);
            LinearLayout cts = card(R.id.googlePage, R.string.cts_title),
                    assist = card(R.id.googlePage, R.string.assist_title),
                    box = card(R.id.globalPage, R.string.integrations);
            integrations = new GoogleControls(activity, cts, assist, box, this::saveGoogle);
            wakeWordControls = new WakeWordControls(runner, assist, () -> integrations.opensAssistant());
            if (Firmware.showsTab(R.id.globalTab)) onOpen(R.id.globalTab, () -> google(R.string.integrations, false));
            action(Controls.row(box), R.string.integrations, tr("설정 새로고침"), () -> google(R.string.integrations, false));
            plain(R.id.globalPage, R.string.exmenu_title, tr("숨긴 메뉴 표시"), "exmenu",
                    tr("켰습니다. 설정 앱에서 확인하세요."), tr("껐습니다. 메뉴가 다시 숨겨집니다."), Firmware.showsTab(R.id.globalTab));
        }
        LinearLayout assistRow = Controls.row(card(R.id.googlePage, R.string.google_assist_title));
        action(assistRow, R.string.google_assist_title, tr("기본 어시스턴트 설정"), () -> launch(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)));
        action(assistRow, R.string.google_assist_title, tr("Google 어시스턴트"), new Intent(Intent.ACTION_ASSIST).setPackage(GOOGLE));
        action(assistRow, R.string.google_assist_title, "Gemini", () -> new Intent[]{activity.getPackageManager().getLaunchIntentForPackage("com.google.android.apps.bard")});
        onOpen(R.id.googleTab, () -> google(R.string.google_assist_title, true));
        if (lab && Features.shows("wakeword")) onOpen(R.id.googleTab, wakeWordControls::refresh);
        LinearLayout searchRow = Controls.row(card(R.id.googlePage, R.string.google_search_title));
        action(searchRow, R.string.google_search_title, "Google Lens", new Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).setPackage(GOOGLE));
        action(searchRow, R.string.google_search_title, tr("핸즈프리 음성 검색"), new Intent(Intent.ACTION_VOICE_COMMAND).setPackage(GOOGLE));
        shortcuts.put(action(searchRow, R.string.google_search_title, tr("이미지로 검색"), this::pickImage), () -> new Intent[]{imageSearch()});
        LinearLayout servicesCard = card(R.id.googlePage, R.string.google_services_title);
        LinearLayout servicesRow = Controls.row(servicesCard);
        Uri gms = Uri.fromParts("package", GoogleSettings.GMS, null);
        action(servicesRow, R.string.google_services_title, tr("자동 완성 설정"), new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, gms).setPackage("com.android.settings"));
        action(servicesRow, R.string.google_services_title, tr("비밀번호·패스키 설정"), new Intent(Settings.ACTION_CREDENTIAL_PROVIDER, gms).setPackage("com.android.settings"));
        action(servicesRow, R.string.google_services_title, tr("Google 백업 설정"), backupSettings());
        servicesRow = Controls.row(servicesCard);
        action(servicesRow, R.string.google_services_title, tr("이 태블릿 찾기 설정"),
                new Intent("com.google.android.gms.settings.FIND_MY_DEVICE_SETTINGS").setPackage(GoogleSettings.GMS),
                new Intent("com.google.android.gms.settings.ADM_SETTINGS").setPackage(GoogleSettings.GMS));
        action(servicesRow, R.string.google_services_title, tr("Find Hub 앱"), () -> new Intent[]{
                activity.getPackageManager().getLaunchIntentForPackage(FIND_HUB),
                new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + FIND_HUB)).setPackage(PlayLinks.PLAY)});
        if (!Firmware.china()) action(servicesRow, R.string.google_services_title, tr("모션 지원 열기"),
                new Intent("com.google.android.gms.motionsicknessassist.settings.MOTION_SICKNESS_ASSIST").setPackage(GoogleSettings.GMS));
        // 5. 기본 앱 & 6. 홈 화면
        if (lab) {
            boolean links = Firmware.showsTab(R.id.linksTab);
            hooked(R.id.linksPage, R.string.picker_title, tr("OPPO 파일 강제 연결 막기"), "picker",
                    tr("켰습니다. 이제 Android 기본 파일 선택기를 씁니다."), links);
            hooked(R.id.linksPage, R.string.browser_title, tr("OPPO 브라우저 강제 연결 막기"), "browser",
                    tr("켰습니다. 웹 링크가 기본 브라우저로 열립니다."), links);
            hooked(R.id.linksPage, R.string.market_title, tr("Google Play 우선 연결"), "market",
                    tr("켰습니다. 앱 상세·검색 링크는 Google Play를 우선합니다."), links);
            LinearLayout left = Controls.row(card(R.id.launcherPage, R.string.left_page_title));
            for (String[] option : new String[][] {{"stock", LeftPage.widgets()}, {"google", "Google Discover"}, {"none", tr("사용 안 함")}}) {
                String page = option[0];
                leftPages.put(page, Controls.button(left, option[1], () -> {
                    if (!leftPages.get(page).isSelected()) leftPage(page);
                }));
            }
            onOpen(R.id.launcherTab, () -> leftPage(null));
            GlobalSearchControls globalSearchControls = new GlobalSearchControls(runner, card(R.id.launcherPage, R.string.global_search_title));
            onOpen(R.id.launcherTab, globalSearchControls::refresh);
            plain(R.id.launcherPage, R.string.panel_title, tr("앱 위젯 추가 허용"), "panel",
                    Firmware.china() ? tr("켰습니다. 패널의 + 버튼에서 앱 위젯을 추가하세요.")
                            : tr("켰습니다. Shelf의 + 목록에서 앱 위젯을 추가하세요. 새로 설치한 앱은 Shelf를 다시 시작해야 보입니다."),
                    Firmware.china() ? tr("껐습니다. 추가한 앱 위젯은 패널에서 빠집니다.")
                            : tr("껐습니다. 추가한 앱 위젯은 Shelf에서 빠집니다."),
                    Features.shows("widgets"));
            grid = toggle(card(R.id.launcherPage, R.string.grid_title), tr("레이아웃 제한 풀기 (6x4 ~ 10x6)"),
                    on -> grid("gridset " + (on ? 1 : 0)));
            onOpen(R.id.launcherTab, () -> grid(null));
            plain(R.id.launcherPage, R.string.dock_title, tr("앱 검색 아이콘 표시"), "dock",
                    tr("표시합니다."), tr("숨겼습니다."));
        }
        // 7. 화면 및 테마
        LinearLayout rates = card(R.id.displayPage, R.string.display_rates);
        action(rates, R.string.display_rates, tr("앱별 주사율 설정"), openApps);
        if (lab) {
            action(Controls.row(card(R.id.displayPage, R.string.cutout_title)), R.string.cutout_title, tr("앱 선택"), this::chooseCutoutApps);
        }
        fontControls = new FontControls(runner, card(R.id.displayPage, R.string.font_title));
        onOpen(R.id.displayTab, fontControls::refresh);
        if (lab) onOpen(R.id.displayTab, () -> cutout(null));
        if (lab && Features.shows("awake")) plain(R.id.displayPage, R.string.awake_title, tr("화면 자동으로 끄지 않기"), "awake",
                tr("켰습니다. 전원 버튼을 누를 때까지 화면이 켜져 있습니다."), tr("껐습니다. 전에 쓰던 시간으로 돌아갑니다."));
        if (lab) {
            NetflixControls netflixControls = new NetflixControls(runner, card(R.id.displayPage, R.string.netflix_title));
            if (Features.shows("netflix")) onOpen(R.id.displayTab, netflixControls::refresh);
            LinearLayout theme = card(R.id.displayPage, R.string.theme_title);
            for (String[] row : SettingsRows.THEMES)
                themes.put(row[0], toggle(theme, tr(row[1]) + "\n" + tr(row[2]), on -> theme("themeset " + row[0] + (on ? " 1" : " 0"))));
            if (Features.shows("theme.english")) onOpen(R.id.displayTab, () -> theme(null));
        }
        // 상태 표시줄
        if (lab) {
            statusBarControls = new StatusBarControls(runner,
                    card(R.id.barPage, R.string.clock_title),
                    card(R.id.barPage, R.string.percent_title),
                    card(R.id.barPage, R.string.speed_title),
                    card(R.id.barPage, R.string.icons_title),
                    card(R.id.barPage, R.string.app_popups_title),
                    card(R.id.barPage, R.string.swipe_title),
                    card(R.id.barPage, R.string.capsule_title),
                    card(R.id.barPage, R.string.capsule_look_title));
            onOpen(R.id.barTab, statusBarControls::refreshBar);
            onOpen(R.id.barTab, statusBarControls::refreshPopups);
            onOpen(R.id.barTab, statusBarControls::refreshCapsules);
        }
        // 8. 오디오
        LinearLayout audioBox = card(R.id.audioPage, R.string.audio_title);
        audio = toggle(audioBox, tr("고른 앱에 저지연 오디오 허용"), this::audio);
        onOpen(R.id.audioTab, () -> audio(null));
        action(Controls.row(audioBox), R.string.audio_title, activity.getString(R.string.audio_apps), openApps);
        if (lab) {
            LinearLayout keyBox = card(R.id.audioPage, R.string.key_title);
            AudioManager audioManager = activity.getSystemService(AudioManager.class);
            int maxVolume = audioManager == null ? 160 : audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) - audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC);
            LinearLayout volumeRow = Controls.row(keyBox);
            volumeRow.setContentDescription(tr("미세 볼륨"));
            for (int steps : new int[]{0, 20, 50, 100, 160}) {
                if (steps > maxVolume) continue;
                volumeSteps.put(steps, action(volumeRow, R.string.key_title, steps == 0 ? tr("시스템 기본 간격") : tr("%s단계", steps),
                        () -> volume("volumeset steps " + steps)));
            }
            volumeBlock = toggle(keyBox, tr("미디어 재생 중 볼륨 올림 키 차단"), on -> volume("volumeset block " + (on ? 1 : 0)));
        }
        bluetoothControls = new BluetoothControls(runner,
                card(R.id.audioPage, R.string.codecs),
                card(R.id.audioPage, R.string.lhdc), lab);
        onOpen(R.id.audioTab, bluetoothControls::refreshBluetooth);
        if (lab) onOpen(R.id.audioTab, () -> volume(null));
        if (lab) {
            plain(R.id.audioPage, R.string.earbuds_title, tr("기기 이미지 및 아이콘 변경"), "earbuds",
                    tr("켰습니다. 내 기기에서 기기를 길게 눌러 이미지를 고르세요."), tr("껐습니다. 원래 이미지로 보이며, 고른 이미지는 다시 켜면 돌아옵니다."));
        }
        // 9. 버튼 및 입력
        if (lab) {
            LinearLayout powerBox = card(R.id.inputPage, R.string.power_title);
            powerControls = new PowerControls(runner, powerBox);
            onOpen(R.id.inputTab, powerControls::refresh);
            if (Features.shows("power.hold")) hooked(R.id.inputPage, R.string.hold_menu_title, tr("계속 누르면 전원 메뉴 열기"), "holdmenu",
                    tr("켰습니다. 전원 버튼을 2.5초 동안 눌러 보세요."));
            hooked(R.id.inputPage, R.string.split_title, tr("세로 화면에서도 제스처 사용"), "split",
                    tr("켰습니다. 화면 위쪽 가운데에서 두 손가락으로 쓸어내리세요."));
            LinearLayout penBox = card(R.id.inputPage, R.string.pen_title);
            pen = toggle(penBox, activity.getString(R.string.pen_help), on -> {
                if (on && pens.isEmpty()) message(R.string.pen_title, tr("먼저 앱을 선택하세요."));
                else pen("penswitch " + (on ? 1 : 0));
            });
            boost = toggle(penBox, tr(SettingsRows.PEN_BOOST_TITLE) + "\n" + tr(SettingsRows.PEN_BOOST_HELP), on -> pen("penboost " + (on ? 1 : 0)));
            action(Controls.row(penBox), R.string.pen_title, tr("앱 선택"), this::choosePenApps);
            onOpen(R.id.inputTab, () -> pen(null));
        }
        LinearLayout pad = card(R.id.inputPage, R.string.pad_title);
        action(pad, R.string.pad_title, tr("진동 테스트"), () -> PadRumble.test(activity, runner));
        // 10. 성능 (GPU + 전역 백그라운드 + Wi-Fi 저지연)
        if (lab) {
            LinearLayout bg = card(R.id.performancePage, R.string.background_title);
            SettingsRows.BACKGROUND.forEach((key, label) -> {
                CharSequence text = activity.getText(label);
                cleanup.put(key, toggle(bg, text, on -> {
                    if (background != null) background(key, on, text.toString().split("\n")[0]);
                }));
            });
            Controls.choice(cleanup.get("push"), tr("앱 목록"), () -> affected("push"));
            Controls.choice(cleanup.get("services"), tr("앱 목록"), () -> affected("services"));
        }
        LinearLayout wifiBox = card(R.id.performancePage, R.string.wifi_title);
        wifi = toggle(wifiBox, tr("저지연 모드 사용"), on -> wifi(on ? "enabled" : "disabled"));
        onOpen(R.id.performanceTab, () -> wifi("status"));
        action(Controls.row(wifiBox), R.string.wifi_title, tr("새로고침"), () -> wifi("status"));
        if (lab) onOpen(R.id.performanceTab, () -> background(null, null, null));
        // 11. 시스템
        if (lab) {
            if (Features.shows("battery")) {
                card(R.id.systemPage, R.string.battery_title);
                onOpen(R.id.systemTab, this::battery);
            }
            if (Features.shows("localeregion")) {
                LinearLayout localeRow = Controls.row(card(R.id.systemPage, R.string.locale_region_title));
                action(localeRow, R.string.locale_region_title, tr("지역 선택"), this::chooseLocaleRegion);
                action(localeRow, R.string.locale_region_title, tr("원래대로"), this::restoreLocaleRegion);
                onOpen(R.id.systemTab, () -> localeRegion(null, false));
            }
            if (Features.shows("installscan")) {
                installScan = toggle(card(R.id.systemPage, R.string.install_scan_title),
                        tr("ColorOS 앱 설치 검사 건너뛰기"), on -> installScan("installscanset " + (on ? 1 : 0)));
                onOpen(R.id.systemTab, () -> installScan(null));
            }
            hideRoot = toggle(card(R.id.systemPage, R.string.hide_root_title),
                    tr("루팅 숨기기 사용"), on -> hideRoot("hiderootset " + (on ? 1 : 0)));
            onOpen(R.id.systemTab, () -> hideRoot(null));
            plain(R.id.systemPage, R.string.ota_title, tr("시스템 업데이트 막기"), "ota",
                    tr("업데이트를 막았습니다."), tr("다시 업데이트할 수 있습니다. 업데이트가 설치되면 Spectrum 기능은 자동으로 일시 정지됩니다."));
            entry = plain(R.id.systemPage, R.string.entry_title, tr("시스템 및 업데이트에 Spectrum 표시"), "entry",
                    tr("켰습니다. 설정 앱의 ‘시스템 및 업데이트’ 맨 위에서 확인하세요."), tr("껐습니다. 설정 앱에서 항목이 사라집니다."));
            wifiUnlockControls = new WifiUnlockControls(runner, card(R.id.systemPage, R.string.wifi_unlock_title));
            onOpen(R.id.systemTab, wifiUnlockControls::refresh);
            backupControls = new SettingsBackupControls(runner, card(R.id.systemPage, R.string.backup_title), () -> {
                runner.queue(() -> reread(entry, R.string.entry_title, "entry"));
                runner.queue(() -> hideRoot(null));
            });
            // 12. 개발자 설정
            developer = toggle(developerCard(), tr("개발자 설정 사용"), this::developer);
            developer.setChecked(activity.developer());
            LinearLayout gameBox = card(R.id.developerPage, R.string.ofrc_title);
            gameControls = new GameControls(runner, gameBox);
            LinearLayout tapBox = card(R.id.developerPage, R.string.back_tap_title);
            backTapControls = new BackTapControls(runner, tapBox);
            if (Features.shows("battery.ai")) aiBattery = plain(R.id.developerPage, R.string.ai_battery_title, tr("요약 카드 표시"), "aibattery",
                    tr("켰습니다. ColorOS 설정의 배터리 화면을 다시 열어 확인하세요."), tr("껐습니다. 배터리 화면을 다시 열면 카드가 사라집니다."));
            onOpen(R.id.developerTab, gameControls::refresh);
            onOpen(R.id.developerTab, backTapControls::refresh);
            bluetoothControls.attachPhoneLink(card(R.id.developerPage, R.string.bt_phone_title));
            onOpen(R.id.developerTab, bluetoothControls::refreshPhoneLink);
            for (int hidden : Features.hiddenCards()) {
                View card = runner.card(hidden);
                if (card != null) ((LinearLayout) card.getParent()).removeView(card);
            }
        }
        setReady(false);
    }

    private LinearLayout card(int pageId, int label) {
        FeatureMeta.Card meta = FeatureMeta.card(label);
        LinearLayout page = activity.findViewById(pageId);
        LinearLayout card = (LinearLayout) activity.getLayoutInflater().inflate(R.layout.tool_row, page, false);
        card.setTag(label);
        TextView title = card.findViewById(R.id.toolTitle);
        title.setText(FeatureMeta.wording(label));
        LinearLayout row = Controls.info(title, meta.infoRes());
        if (meta.needsModules()) {
            row = Controls.beside(row);
            Controls.modules(row, "Zygisk Next", "Vector");
            versions.add(row, label);
        }
        TextView line = card.findViewById(R.id.toolHelp);
        int help = meta.help();
        if (help == 0) line.setVisibility(TextView.GONE);
        else line.setText(Controls.warn(activity, activity.getString(FeatureMeta.wording(help)), meta.warnRes()));
        runner.register(label, card);
        page.addView(card);
        return card.findViewById(R.id.toolControls);
    }

    private void onOpen(int tab, Runnable read) {
        reads.computeIfAbsent(tab, key -> new ArrayList<>()).add(read);
    }

    private Switch plain(int page, int label, String text, String action, String on, String off) {
        return plain(page, label, text, action, on, off, true);
    }

    private Switch plain(int page, int label, String text, String action, String on, String off, boolean readOnOpen) {
        LinearLayout box = card(page, label);
        Switch[] control = new Switch[1];
        control[0] = runner.toggle(box, text, value -> plain(control[0], label, action, action + "set " + (value ? 1 : 0), on, off));
        if (readOnOpen) onOpen(FeatureMeta.card(label).tab(), () -> plain(control[0], label, action, null, on, off));
        return control[0];
    }

    private void plain(Switch control, int label, String action, String change, String on, String off) {
        runner.runOn(label, () -> {
            if (change != null) root.tool(change);
            return root.tool(action).equals("on");
        }, value -> {
            control.setChecked(value);
            if (change != null) message(value ? on : off);
        });
    }

    private void reread(Switch control, int label, String action) {
        plain(control, label, action, null, null, null);
    }

    private Switch hooked(int page, int label, String text, String action, String on) {
        return hooked(page, label, text, action, on, true);
    }

    private Switch hooked(int page, int label, String text, String action, String on, boolean readOnOpen) {
        LinearLayout box = card(page, label);
        Switch[] control = new Switch[1];
        control[0] = runner.toggle(box, text, value -> linkStatus(control[0], label, action, action + "set " + (value ? 1 : 0), on));
        if (readOnOpen) onOpen(FeatureMeta.card(label).tab(), () -> linkStatus(control[0], label, action, null, on));
        return control[0];
    }

    private void linkStatus(Switch control, int label, String action, String change, String enabled) {
        runner.runOn(label, () -> {
            if (change != null) root.tool(change);
            return List.of(root.tool(action).split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            control.setChecked(on);
            boolean reboot = !lines.contains(RootActions.ready(action));
            if (change != null) runner.activity.needsReboot(action, DeviceOptions.hookedNeedsReboot(lines, RootActions.ready(action)));
            if (reboot) message(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            else if (change != null) message(on ? enabled : tr("껐습니다. ColorOS 기본 동작으로 돌아갑니다."));
        });
    }

    /** Only the switch: the page's title says what it is for. */
    private LinearLayout developerCard() {
        LinearLayout page = activity.findViewById(R.id.developerPage);
        LinearLayout card = (LinearLayout) activity.getLayoutInflater().inflate(R.layout.tool_row, page, false);
        card.findViewById(R.id.toolTitle).setVisibility(TextView.GONE);
        card.findViewById(R.id.toolHelp).setVisibility(TextView.GONE);
        card.setPadding(card.getPaddingLeft(), 0, card.getPaddingRight(), 0); // The row's own height leaves as much above the switch as beside it.
        card.findViewById(R.id.toolStatus).setPadding(0, Controls.size(card, R.dimen.space_l), 0, 0);
        LinearLayout only = card.findViewById(R.id.toolControls);
        ((LinearLayout.LayoutParams) only.getLayoutParams()).topMargin = 0;
        runner.register(R.string.developer, card);
        page.addView(card);
        return only;
    }

    /** The features go off first; if one can't, the page stays on and says why. */
    private void developer(boolean on) {
        if (on) {
            activity.developer(true);
            enable();
            return;
        }
        if (!bluetoothControls.phoneKnown() || bluetoothControls.phoneChecked() || activity.getSharedPreferences("paused", Context.MODE_PRIVATE).contains("phone")) {
            new Popup(activity, R.drawable.nav_developer, R.color.system_folder, tr("개발자 설정을 끌까요?"))
                    .message(tr("전화 문자 연동을 포함한 개발자 기능이 모두 꺼집니다. 고른 원본 기기는 남습니다.\n연동을 완전히 해제하려면 Bluetooth를 껐다 켜세요."))
                    .cancel().primary(tr("끄기"), () -> tap(developer, this::disableDeveloper)).show();
        } else disableDeveloper();
    }

    private void disableDeveloper() {
        runOn(R.string.developer, () -> {
            try {
                KeptList.GAMES.set(activity, root, false);
                KeptList.TAP.set(activity, root, false);
                KeptList.PHONE.set(activity, root, false);
                if (aiBattery != null) root.tool("aibatteryset 0");
            } catch (IOException failure) {
                return failure; // An earlier switch may already be off. Read them all back.
            }
            StockSettings.forget(activity, "ofrc", "backtap", "phone", "battery.ai");
            activity.developer(false);
            return null;
        }, failure -> {
            if (failure != null) message(failure.getMessage() != null ? failure.getMessage() : tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요."));
            else {
                developer.setChecked(false);
                if (runner.selectedTab() != R.id.developerTab) activity.findViewById(R.id.developerTab).setVisibility(View.GONE);
            }
            gameControls.refresh();
            backTapControls.refresh();
            bluetoothControls.refreshPhoneLink();
            if (aiBattery != null) reread(aiBattery, R.string.ai_battery_title, "aibattery");
        });
    }

    private Button action(LinearLayout row, int label, String title, Runnable callback) {
        return runner.action(row, label, title, callback);
    }

    private void action(LinearLayout row, int label, String title, Intent... intents) {
        action(row, label, title, () -> intents);
    }

    private void action(LinearLayout row, int label, String title, Supplier<Intent[]> intents) {
        shortcuts.put(action(row, label, title, () -> launch(intents.get())), intents);
    }

    private boolean canLaunch(Intent intent) {
        if (intent == null) return false;
        if ("package".equals(intent.getScheme()) && Packages.problem(activity, GoogleSettings.GMS) != null) return false;
        ResolveInfo resolved = activity.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        var page = resolved == null ? null : resolved.activityInfo;
        // Not page.enabled: that is the manifest's value, and disabled pages are never found.
        return page != null && page.exported && page.applicationInfo.enabled
                && (page.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SUSPENDED) == 0
                && (page.permission == null || activity.checkSelfPermission(page.permission) == PackageManager.PERMISSION_GRANTED);
    }

    void reopen() {
        open(runner.selectedTab());
    }

    void open(int tab) {
        runner.setSelectedTab(tab);
        versions.update();
        if (tab == R.id.googleTab) {
            unavailable.clear();
            shortcuts.forEach((button, intents) -> {
                if (Arrays.stream(intents.get()).noneMatch(this::canLaunch)) unavailable.add(button);
            });
        }
        if (!runner.isReady() || runner.isReading()) {
            runner.syncLoading();
            return;
        }
        runner.clearQueue();
        List<Runnable> openReads = reads.get(tab);
        if (openReads != null) runner.queueAll(openReads);
        runner.flushQueue();
    }

    /** The activity goes away, also when the screen turns. */
    void close() {
        if (wakeWordControls != null) wakeWordControls.close();
    }

    void syncBackground(Set<String> report) {
        if (report == null) return;
        background = report;
        cleanup.forEach((key, control) -> control.setChecked(report.contains("on " + key)));
        enable();
    }

    private void background(String key, Boolean target, String title) {
        runner.runOn(R.string.background_title, () -> {
            try {
                if (key != null) root.tool("keepset " + key + (target ? " 1" : " 0"));
                return Set.copyOf(List.of(root.tool("keep").split("\n")));
            } catch (MissingTargets refused) {
                throw refused;
            } catch (Exception failed) {
                activity.runOnUiThread(() -> background = null); // Block the switches if the saved values are unknown.
                throw failed;
            }
        }, report -> {
            syncBackground(report);
            if (onBackground != null) onBackground.accept(report);
            String missing = DeviceOptions.backgroundState(report);
            if (key != null) {
                runner.activity.needsReboot("keep", DeviceOptions.backgroundNeedsReboot(report));
                boolean saved = report.contains("on " + key);
                message(R.string.background_title, title + (saved ? tr(" 켜짐") : tr(" 꺼짐"))
                        + (missing.isEmpty() ? "" : " · " + missing));
            } else {
                message(R.string.background_title, missing);
            }
        });
    }

    /** Shows the apps the switch changes, whether it is on or off. */
    private void affected(String key) {
        if (!free(R.string.background_title)) return;
        boolean push = key.equals("push");
        runOn(R.string.background_title, () -> {
            Set<String> found = BackgroundApps.read(root.tool("bgapps"), push ? "auto" : "service");
            if (found == null) throw new IOException(tr("앱 목록을 확인하지 못했습니다. 다시 시도하세요."));
            return push ? pushApps(found) : AppList.installed(activity).stream().filter(app -> found.contains(app.getKey())).toList();
        }, apps -> {
            Popup popup = new Popup(activity, R.drawable.nav_gpu, R.color.gpu_folder, push ? tr("푸시 알림을 받게 되는 앱") : tr("서비스가 유지되는 앱"))
                    .message((push ? tr("자동 시작이 켜진 앱과 시스템 앱은 이 옵션 없이도 알림을 받아 목록에 없습니다.")
                            : tr("지금 서비스를 실행 중인 앱입니다. 실행 상태에 따라 목록이 바뀝니다."))
                            + (apps.isEmpty() ? "\n" + tr("지금은 해당하는 앱이 없습니다.") : ""));
            if (!apps.isEmpty()) popup.show(AppList.rows(apps, Set.of()));
            popup.primary(tr("닫기"), () -> {}).show();
        });
    }

    /** Apps with Google's push receiver that ColorOS would not wake: system apps and those with auto start are woken anyway. */
    private List<Map.Entry<String, String>> pushApps(Set<String> auto) {
        PackageManager pm = activity.getPackageManager();
        Map<String, String> labels = new HashMap<>();
        for (ResolveInfo info : pm.queryBroadcastReceivers(new Intent(BackgroundPolicy.PUSH), PackageManager.ResolveInfoFlags.of(0))) {
            var app = info.activityInfo.applicationInfo;
            if (BackgroundPolicy.push(BackgroundPolicy.PUSH, info.activityInfo.permission) && (app.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !auto.contains(app.packageName))
                labels.putIfAbsent(app.packageName, app.loadLabel(pm).toString());
        }
        return labels.entrySet().stream().sorted(Map.Entry.comparingByValue(Collator.getInstance())).toList();
    }

    void setReady(boolean value) {
        if (value && runner.isReady()) return; // Checked again after a change on the overview or the GPU card.
        runner.reset(value, () -> {
            background = null;
            if (powerControls != null) powerControls.reset();
            if (wakeWordControls != null) wakeWordControls.reset();
        });
        if (value) open(runner.selectedTab());
    }

    private void enableExtras() {
        unavailable.forEach(button -> button.setEnabled(false));
        if (integrations != null) integrations.enable(runner::free);
        cleanup.values().forEach(control -> control.setEnabled(runner.free(R.string.background_title) && background != null));
        if (wakeWordControls != null) wakeWordControls.enable();
    }

    private boolean allowCard(int label) {
        if (label == R.string.ofrc_title || label == R.string.back_tap_title || label == R.string.bt_phone_title || label == R.string.ai_battery_title)
            return activity.developer() && !runner.busy(developer);
        if (label == R.string.developer) // Don't switch off while a picker is opening or a change is pending.
            return !runner.busy(aiBattery) && !runner.busy(gameControls.frames()) && !runner.busy(backTapControls.backTap())
                    && !runner.busy(bluetoothControls.phoneSwitch())
                    && !runner.busy(runner.card(R.string.ofrc_title)) && !runner.busy(runner.card(R.string.back_tap_title))
                    && !runner.busy(runner.card(R.string.bt_phone_title));
        return true;
    }

    private void enable() { runner.enable(); }

    private boolean free(int label) { return runner.free(label); }

    private Switch toggle(LinearLayout box, CharSequence title, Consumer<Boolean> action) { return runner.toggle(box, title, action); }

    private void tap(Switch control, Runnable action) { runner.tap(control, action); }

    private void message(String text) { runner.message(text); }

    private void message(int label, String text) { runner.message(label, text); }

    private <T> void run(Callable<T> task, Consumer<T> done) { runner.run(task, done); }

    private <T> void runOn(int card, Callable<T> task, Consumer<T> done) { runner.runOn(card, task, done); }

    private void launch(Intent... candidates) {
        for (Intent intent : candidates) {
            if (intent == null) continue;
            try {
                activity.startActivity(new Intent(intent));
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // An update may have removed the activity or made it private.
            }
        }
        message(tr("이 기기에서 해당 앱 또는 설정을 열 수 없습니다."));
    }

    /** Runs the change, if any, then reads the apps back. */
    private void audio(Boolean on) {
        runner.runOn(R.string.audio_title, () -> {
            if (on != null) audioStore.set(on);
            return new int[]{audioStore.load().changes().size(), audioStore.kept(), audioStore.skipped()};
        }, apps -> {
            audio.setChecked(apps[0] > 0);
            message(apps[0] > 0 ? tr("설정한 앱 %s개", apps[0]) + (apps[1] > 0 ? tr(" · 꺼 둔 앱 %s개", apps[1]) : "")
                    + (apps[2] > 0 ? tr(" · 제조사 정책 때문에 건너뛴 앱 %s개", apps[2]) : "") : apps[1] > 0 ? tr("꺼짐 · 저장된 앱 %s개", apps[1]) : tr("설정한 앱 없음"));
            if (on != null) activity.reloadApps();
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void leftPage(String page) {
        runner.runOn(R.string.left_page_title, () -> {
            if (page != null) root.tool(LeftPage.COMMAND + " " + page);
            return root.tool("leftpage").split("\n");
        }, lines -> {
            leftPages.forEach((key, button) -> Controls.highlight(button, key.equals(lines[0])));
            if (!Firmware.china() && page != null) message(tr("선택을 저장했습니다. 홈 화면을 열어 확인하세요."));
            if (!Firmware.china() || !lines[0].equals("google")) return;
            message(switch (lines.length > 1 ? lines[1] : "") {
                case "missing" -> tr("Vector 대상에 홈 화면이 없습니다. 다른 항목을 골랐다가 다시 고르면 추가할 수 있습니다.");
                case "Left page stock" -> tr("Discover를 연결하지 못해 순정 홈 화면을 사용합니다.");
                case "Left page attached" -> tr("Google Discover가 연결됐습니다.");
                case "Left page google" -> tr("Google Discover 연결 대기 중입니다.");
                default -> tr("선택을 저장했습니다. 홈 화면을 열어 확인하세요.");
            });
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void grid(String change) {
        runner.runOn(R.string.grid_title, () -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("grid").split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            grid.setChecked(on);
            if (change != null) message(on ? tr("켰습니다. 홈 화면을 길게 눌러 ‘레이아웃’에서 원하는 크기를 고르세요.") : tr("껐습니다. 기본 6x4 제한으로 돌아갑니다."));
            else if (on && lines.contains("Tablet grid missing")) message(tr("설치된 런처 버전에서 레이아웃 제한 메서드를 찾지 못했습니다."));
        });
    }

    void onHideRoot(Consumer<List<String>> listener) {
        onHideRoot = listener;
    }

    /** Runs the change, if any, then reads the switch back. */
    private void hideRoot(String change) {
        runner.runOn(R.string.hide_root_title, () -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("hideroot").split("\n"));
        }, lines -> {
            boolean on = !lines.isEmpty() && "on".equals(lines.get(0));
            hideRoot.setChecked(on);
            if (onHideRoot != null) onHideRoot.accept(lines);
            boolean reboot = on && !lines.contains(RootActions.ready("hideroot"));
            if (change != null) runner.activity.needsReboot("hideroot", reboot);
            if (reboot) message(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            else if (change != null) message(on ? tr("켰습니다. 이미 열려 있는 앱은 완전히 닫았다가 다시 여세요.") : tr("껐습니다. 앱을 다시 열면 원래대로 보입니다."));
        });
    }

    /** Runs the change, if any, then reads the switch and running verifier state back. */
    private void installScan(String change) {
        runner.runOn(R.string.install_scan_title, () -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("installscan").split("\n"));
        }, lines -> {
            boolean on = lines.contains("on"), reboot = lines.contains("reboot");
            installScan.setChecked(on);
            if (reboot) {
                String note = on
                        ? tr("소프트 재부팅하면 반영됩니다. 재부팅 전에는 앱 설치마다 약 17초 지연될 수 있습니다.")
                        : tr("원래대로 돌렸습니다. 소프트 재부팅하면 반영됩니다.");
                message(note);
                if (change != null) activity.askSoftReboot("installscan", note + "\n\n");
            } else if (change != null) {
                activity.needsReboot("installscan", false);
                message(on ? tr("ColorOS 앱 설치 검사를 건너뜁니다.") : tr("ColorOS 기본 앱 설치 검사로 돌렸습니다."));
            }
        });
    }

    /** Runs the change, if any, then reads the apps back. */
    private void pen(String change) {
        runner.runOn(R.string.pen_title, () -> {
            String changed = change == null ? "" : root.tool(change);
            return Map.entry(changed, List.of(root.tool("pen").split("\n")));
        }, result -> {
            List<String> lines = result.getValue();
            Set<String> apps = new TreeSet<>();
            for (String line : lines) if (line.matches("(pen|off) .+")) apps.add(line.substring(4));
            pens = apps;
            boolean on = lines.stream().anyMatch(line -> line.startsWith("pen "));
            boolean touchReboot = lines.contains("touch_reboot") || result.getKey().contains("touch_reboot");
            pen.setChecked(on);
            boost.setChecked(lines.contains("boost"));
            if (change != null) runner.activity.needsReboot("pen", touchReboot || (on && !lines.contains("Pen ready")));
            message((apps.isEmpty() ? tr("선택한 앱 없음") : tr("선택한 앱  ·  ") + String.join(", ", apps.stream().map(app -> Packages.label(activity, app)).toList()))
                    + (lines.contains("stale") ? tr("\nColorOS가 터치 설정을 새로 받았습니다. ‘앱 선택’에서 다시 저장하세요.") : "")
                    + (touchReboot ? "\n" + tr("펜 설정을 저장했습니다. 터치 설정을 적용하려면 소프트 재부팅하세요.") : "")
                    + (!on || lines.contains("Pen ready") ? "" : tr("\n화면 타이밍과 부스트는 소프트 재부팅하면 동작합니다.")));
        });
    }

    private void choosePenApps() {
        run(() -> AppList.installed(activity), apps -> {
            apps.removeIf(app -> app.getKey().equals("com.coloros.note"));
            for (String app : pens) if (apps.stream().noneMatch(e -> e.getKey().equals(app))) apps.add(Map.entry(app, Packages.label(activity, app)));
            Set<String> selected = new LinkedHashSet<>(pens);
            new Popup(activity, R.drawable.dev_pen, R.color.input_folder, tr("펜 저지연을 적용할 앱"))
                    .appPicker(AppList.rows(apps, selected), selected, null).cancel().primary(tr("적용"), () ->
                            pen(selected.isEmpty() ? "penset" : "penset " + String.join(" ", selected))).show();
        });
    }

    /** Runs the change, if any, then reads the switches back. */
    private void theme(String change) {
        runner.runOn(R.string.theme_title, () -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("theme").split("\n"));
        }, lines -> {
            themes.forEach((key, control) -> control.setChecked(lines.contains("on " + key)));
            String ready = lines.get(lines.size() - 1);
            if (change != null) message(change.endsWith("1") ? tr("켰습니다. 테마 스토어를 다시 여세요.") : tr("껐습니다."));
            else if (ready.startsWith("ready missing")) message(tr("설치된 테마 스토어 버전에서 일부 기능을 찾지 못했습니다."));
        });
    }

    private void cutout(String change) {
        runOn(R.string.cutout_title, () -> {
            if (change != null) root.tool("cutoutset " + change);
            return root.tool("cutout");
        }, state -> {
            String used = DeviceOptions.used(state);
            cutoutApps = used.isEmpty() ? Set.of() : new LinkedHashSet<>(List.of(used.split(",")));
            boolean hooked = state.contains("Cutout ready");
            boolean reboot = !cutoutApps.isEmpty() && !hooked;
            if (change != null) runner.activity.needsReboot("cutout", reboot);
            String summary = cutoutApps.isEmpty() ? tr("선택한 앱 없음") : tr("컷아웃을 숨긴 앱 %s개", cutoutApps.size());
            message(summary + (reboot ? tr("\n소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다.") : ""));
        });
    }

    private void chooseCutoutApps() {
        runOn(R.string.cutout_title, () -> AppList.installed(activity), apps -> {
            Set<String> selected = new LinkedHashSet<>(cutoutApps);
            for (String app : selected) if (apps.stream().noneMatch(e -> e.getKey().equals(app))) apps.add(Map.entry(app, Packages.label(activity, app)));
            new Popup(activity, R.drawable.nav_display, R.color.display_folder, tr("컷아웃을 숨길 앱"))
                    .appPicker(AppList.rows(apps, selected), selected, null).cancel().primary(tr("적용"), () -> {
                        List<String> sorted = new ArrayList<>(selected);
                        Collections.sort(sorted);
                        cutout(sorted.isEmpty() ? "clear" : String.join(",", sorted));
                    }).show();
        });
    }

    private void localeRegion(String regionCode, boolean restore) {
        runner.runOn(R.string.locale_region_title, () -> {
            String[] state = root.localeRegion();
            String now = state[0], saved = state[1];
            if (restore) {
                if (!LocaleRegion.validTags(saved)) return new String[] {now, "", "none"};
                root.localeRegionSet(true, saved, "");
                state = root.localeRegion();
                return new String[] {state[0], state[1], "restored"};
            }
            if (regionCode != null) {
                String target = LocaleRegion.withRegion(now, regionCode);
                String keep = saved.isEmpty() && !target.equals(now) ? now : "";
                root.localeRegionSet(false, target, keep);
                state = root.localeRegion();
                return new String[] {state[0], state[1], "changed"};
            }
            return new String[] {state[0], state[1], ""};
        }, result -> {
            Locale ui = activity.getResources().getConfiguration().getLocales().get(0);
            String shown = LocaleRegion.displayPrimary(result[0], ui);
            if ("none".equals(result[2])) {
                message(tr("현재  ·  %s", shown) + "\n" + tr("저장된 원래 로케일이 없습니다."));
            } else if ("restored".equals(result[2])) {
                message(tr("이전 로케일(%s)로 돌렸습니다.", shown));
            } else if ("changed".equals(result[2])) {
                message(tr("지역을 %s로 바꿨습니다.", shown));
            } else {
                message(shown.isEmpty() ? "" : tr("현재  ·  %s", shown));
            }
        });
    }

    private void chooseLocaleRegion() {
        runOn(R.string.locale_region_title, root::localeRegion, state -> {
            Locale ui = activity.getResources().getConfiguration().getLocales().get(0);
            String currentCode = LocaleRegion.regionOf(state[0]);
            List<LocaleRegion.Entry> entries = LocaleRegion.available(ui, currentCode);
            List<Popup.Row> rows = new ArrayList<>(entries.size());
            int selected = -1;
            for (int i = 0; i < entries.size(); i++) {
                LocaleRegion.Entry entry = entries.get(i);
                if (entry.code().equals(currentCode)) selected = i;
                rows.add(new Popup.Row(entry.name(), entry.code()));
            }
            new Popup(activity, R.drawable.nav_system, R.color.system_folder, tr("언어 지역"))
                    .pick(rows, selected, which -> localeRegion(entries.get(which).code(), false))
                    .cancel().show();
        });
    }

    private void restoreLocaleRegion() {
        localeRegion(null, true);
    }

    private void battery() {
        runner.runOn(R.string.battery_title, () -> DeviceOptions.battery(root.tool("battery")), this::message);
    }

    private void volume(String change) {
        runner.runOn(R.string.key_title, () -> {
            if (change != null) root.tool(change);
            return root.tool("volume");
        }, report -> {
            int steps = DeviceOptions.volumeSteps(report);
            boolean block = DeviceOptions.volumeBlock(report);
            volumeSteps.forEach((step, b) -> Controls.highlight(b, step == steps));
            volumeBlock.setChecked(block);
            boolean reboot = DeviceOptions.volumeNeedsReboot(report);
            if (change != null) runner.activity.needsReboot("volume", reboot);
            if (reboot) message(tr("저장했습니다. 소프트 재부팅하면 동작합니다."));
            else if (change != null) message(tr("적용했습니다."));
            else message("");
        });
    }

    void permissionAnswered(int request) {
        bluetoothControls.permissionAnswered(request);
    }

    void preview(Uri uri) {
        fontControls.preview(uri);
    }

    private void wifi(String action) {
        runner.runOn(R.string.wifi_title, () -> root.tool("wifi " + action), value -> {
            wifi.setChecked(value.equals("4"));
            WifiManager manager = activity.getSystemService(WifiManager.class);
            String mode = switch (value) { case "4" -> tr("저지연"); case "0" -> tr("기본"); default -> tr("기타 또는 확인 불가"); };
            String summary = tr("현재 동작 모드  ·  ") + mode;
            try {
                if (manager != null) summary += "\nWi-Fi 7  ·  " + (manager.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11BE) ? tr("지원") : tr("미확인"))
                        + "\n6 GHz  ·  " + (manager.is6GHzBandSupported() ? tr("지원") : tr("미확인"));
            } catch (SecurityException | UnsupportedOperationException unavailable) {
                summary += tr("\n무선 규격 확인 불가");
            }
            message(summary);
        });
    }

    void searchImage(Uri image) {
        runner.setCurrent(R.string.google_search_title);
        if (!"content".equals(image.getScheme())) return;
        launch(imageSearch().putExtra(Intent.EXTRA_STREAM, image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private static Intent imageSearch() {
        return new Intent(Intent.ACTION_SEND).setType("image/*")
                .setClassName(GOOGLE, "com.google.android.apps.search.lens.LensShareEntryPointActivity");
    }

    private void pickImage() {
        runner.pickDocument(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*"), LENS_REQUEST);
    }

    void saveSettings(Uri file) {
        if (backupControls != null) backupControls.save(file);
    }

    void loadSettings(Uri file) {
        if (backupControls != null) backupControls.load(file);
    }

    private Intent[] backupSettings() {
        String action = "com.google.android.gms.backup.ACTION_BACKUP_SETTINGS";
        return new Intent[]{new Intent(action).setClassName(GoogleSettings.GMS, "com.google.android.gms.backup.component.BackupSettingsCollapsingActivity"),
                new Intent(action).setPackage(GoogleSettings.GMS),
                new Intent("android.settings.BACKUP_SETTINGS").setPackage("com.android.settings")};
    }

    private void google(int card, boolean services) {
        runner.runOn(card, () -> root.tool(services ? "google services" : "google"), result -> showGoogle(result, services));
    }

    private void saveGoogle(String key, int value) {
        tap(integrations.control(key), () -> runner.runOn(GoogleControls.card(key), () -> root.saveGoogle(key, value), result -> {
            showGoogle(result, true);
            integrations.markReboot(key, result);
            message(tr("저장했습니다."));
        }));
    }

    private void showGoogle(String result, boolean services) {
        if (services) {
            String[] lines = result.split("\n");
            String state = lines[0].equals("google") ? tr("기본 어시스턴트: Google") : tr("기본 어시스턴트: Google 외 또는 미설정");
            state += lines.length > 1 && lines[1].equals("5") ? tr("\n전원 길게 누르기: 어시스턴트 설정값") : tr("\n전원 버튼 설정 미확인");
            message(R.string.google_assist_title, state);
            message(R.string.google_services_title, GoogleSettings.services(result));
        }
        if (integrations != null) {
            boolean valid = integrations.render(result);
            if (wakeWordControls != null) wakeWordControls.syncNeeds();
            enable();
            message(R.string.cts_title, valid ? "" : tr("저장된 설정을 확인하지 못했습니다. 새로고침하세요."));
        }
    }
}
