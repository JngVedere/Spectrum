package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.Manifest;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.net.wifi.WifiManager;
import android.net.wifi.ScanResult;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;
import dev.opd.spectrum.google.NetflixPresets;
import dev.opd.spectrum.google.PlayLinks;
import dev.opd.spectrum.google.WifiUnlockPolicy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

final class ToolsPanel {
    static final int FONT_REQUEST = 21, BT_REQUEST = 22, LENS_REQUEST = 23, SAVE_REQUEST = 24, LOAD_REQUEST = 25, PHONE_REQUEST = 26;
    private static final String GOOGLE = GoogleSettings.GOOGLE;
    private static final String FIND_HUB = "com.google.android.apps.adm";
    private final MainActivity activity;
    private final Executor worker;
    private final RootControl root;
    private final Map<Integer, LinearLayout> cards = new HashMap<>();
    private final Map<Button, Supplier<Intent[]>> shortcuts = new HashMap<>();
    private final Set<Button> unavailable = new HashSet<>();
    final AppCheck versions;
    private final Map<String, Switch> codecs = new LinkedHashMap<>();
    private final Map<String, Button> slots = new LinkedHashMap<>();
    private String codecReport = "";
    private final Map<String, Switch> cleanup = new LinkedHashMap<>();
    private final Consumer<Set<String>> onBackground;
    private Consumer<List<String>> onHideRoot;
    private final BiConsumer<Integer, Boolean> onLoading;
    private int current, selectedTab = R.id.homeTab, generation;
    /** The switch being tapped: only it waits for its change. Anything else holds its whole card. */
    private Switch tapped;
    /** Switches and cards with a change on the way. Changes still run one after another. */
    private final List<View> working = new ArrayList<>();
    /** Page reads on the way; they hold every card and show the centred mark. */
    private int reading;
    private boolean queued;
    /** Collects the reads of a page while it opens. */
    private List<Callable<Void>> together;
    /** Runs once the page is read. */
    private Runnable last;
    /** What the open tab still has to read, one card at a time. */
    private final Deque<Runnable> next = new ArrayDeque<>();
    private boolean ready;
    private GoogleControls integrations;
    private Switch pen, netflix, panel, grid, korean, ota, entry, exMenu, hideRoot, power, earbuds, boost, dock, powerMenu, split, picker, browser, market, wakeWord,
            font, wifi, lhdc, phone, unlock, audio, frames, backTap, date, seconds, btNumber, count, swipe, capsules, media;
    private final Map<String, Button> barButtons = new LinkedHashMap<>();
    private Map<String, String> barValues = BarOptions.read("");
    /** The chosen apps and their rules, also while the switch is off. */
    private Map<String, String> capsuleApps = Map.of();
    /** The apps ColorOS lets show pop-ups, also those without an icon. */
    private Set<String> popupApps = Set.of();
    Switch developer;
    private Button wakeWordLearn, wakeWordForget;
    private boolean wakeWordKnown, wakeWordLearned;
    private final Map<String, Switch> themes = new LinkedHashMap<>();
    private final Map<String, Button> leftPages = new LinkedHashMap<>();
    private Set<String> pens = Set.of(); // The chosen apps, also while the switch is off.
    private Set<String> games = Set.of(); // The same.
    private Set<String> background;
    private List<String> wifiUnlockTokens = List.of();
    private List<String> btPhoneTokens = List.of();
    private boolean phoneKnown;
    /** The LHDC v3 list, also while it is off. */
    private String lhdcList = "";
    private boolean fontSaved;
    private final AudioStore audioStore;
    private String doubleApp = "", doubleStatus = "", powerMenuStatus = "";
    private final Map<String, String> barNames = new LinkedHashMap<>();
    private Popup lesson;
    private Runnable picked;

    ToolsPanel(MainActivity activity, Executor worker, RootControl root, Runnable openApps,
            Consumer<Set<String>> onBackground, BiConsumer<Integer, Boolean> onLoading) {
        this.activity = activity;
        this.worker = worker;
        this.root = root;
        this.onBackground = onBackground;
        this.onLoading = onLoading;
        audioStore = new AudioStore(activity, root);
        versions = new AppCheck(activity);
        boolean lab = BuildConfig.BUILD_TYPE.equals("codecLab");
        // 2. 글로벌화 & 3. Google
        if (lab) {
            korean = toggle(card(R.id.globalPage, R.string.korean_title, R.string.korean_help), tr("남은 중국어·영어 번역"),
                    on -> korean(() -> root.tool("koreanset " + (on ? 1 : 0))));
            Controls.choice(korean, tr("앱 선택"), () -> {
                if (!free(R.string.korean_title)) return;
                current = R.string.korean_title;
                chooseKoreanApps();
            });
            LinearLayout cts = card(R.id.googlePage, R.string.cts_title, R.string.cts_help),
                    assist = card(R.id.googlePage, R.string.assist_title, R.string.assist_help),
                    box = card(R.id.globalPage, R.string.integrations, R.string.integrations_help);
            integrations = new GoogleControls(activity, cts, assist, box, this::saveGoogle);
            wakeWord = toggle(assist, tr("화면 꺼짐 “Hey Google” 호출"), on -> {
                if (on && !wakeWordLearned) {
                    message(R.string.assist_title, tr("먼저 목소리를 등록하세요."));
                    return;
                }
                wakeWord("wakewordset " + (on ? "enable" : "disable"));
            });
            LinearLayout word = Controls.row(assist);
            wakeWordLearn = Controls.button(word, tr("화면 꺼짐 “Hey Google” 등록"), () -> {
                if (!free(R.string.assist_title)) return;
                current = R.string.assist_title;
                if (wakeWordLearned) confirmRelearnWakeWord();
                else learnWakeWord();
            });
            wakeWordForget = Controls.button(word, tr("등록한 목소리 지우기"), () -> {
                if (!free(R.string.assist_title) || !wakeWordLearned) return;
                confirmForgetWakeWord();
            });
            action(Controls.row(box), R.string.integrations, tr("설정 새로고침"), () -> google(R.string.integrations, false));
            exMenu = toggle(card(R.id.globalPage, R.string.exmenu_title, R.string.exmenu_help), tr("숨긴 메뉴 표시"),
                    on -> exMenu("exmenuset " + (on ? 1 : 0)));
        }
        LinearLayout assistRow = Controls.row(card(R.id.googlePage, R.string.google_assist_title, R.string.google_assist_help));
        action(assistRow, R.string.google_assist_title, tr("기본 어시스턴트 설정"), () -> launch(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)));
        action(assistRow, R.string.google_assist_title, tr("Google 어시스턴트"), new Intent(Intent.ACTION_ASSIST).setPackage(GOOGLE));
        action(assistRow, R.string.google_assist_title, "Gemini", () -> new Intent[]{activity.getPackageManager().getLaunchIntentForPackage("com.google.android.apps.bard")});
        LinearLayout searchRow = Controls.row(card(R.id.googlePage, R.string.google_search_title, R.string.google_search_help));
        action(searchRow, R.string.google_search_title, "Google Lens", new Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).setPackage(GOOGLE));
        action(searchRow, R.string.google_search_title, tr("핸즈프리 음성 검색"), new Intent(Intent.ACTION_VOICE_COMMAND).setPackage(GOOGLE));
        shortcuts.put(action(searchRow, R.string.google_search_title, tr("이미지로 검색"), this::pickImage), () -> new Intent[]{imageSearch()});
        LinearLayout servicesCard = card(R.id.googlePage, R.string.google_services_title, R.string.google_services_help);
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
        // 5. 기본 앱 & 6. 홈 화면
        if (lab) {
            picker = toggle(card(R.id.linksPage, R.string.picker_title, R.string.picker_help), tr("OPPO 파일 강제 연결 막기"),
                    on -> picker("pickerset " + (on ? 1 : 0)));
            browser = toggle(card(R.id.linksPage, R.string.browser_title, R.string.browser_help), tr("OPPO 브라우저 강제 연결 막기"),
                    on -> browser("browserset " + (on ? 1 : 0)));
            market = toggle(card(R.id.linksPage, R.string.market_title, R.string.market_help), tr("Google Play 우선 연결"),
                    on -> market("marketset " + (on ? 1 : 0)));
            LinearLayout left = Controls.row(card(R.id.launcherPage, R.string.left_page_title, R.string.left_page_help));
            for (String[] option : new String[][] {{"stock", tr("위젯 모아서 보기")}, {"google", "Google Discover"}, {"none", tr("사용 안 함")}}) {
                String page = option[0];
                leftPages.put(page, Controls.button(left, option[1], () -> {
                    if (!leftPages.get(page).isSelected()) leftPage(page);
                }));
            }
            panel = toggle(card(R.id.launcherPage, R.string.panel_title, R.string.panel_help), tr("앱 위젯 추가 허용"),
                    on -> panel("panelset " + (on ? 1 : 0)));
            grid = toggle(card(R.id.launcherPage, R.string.grid_title, R.string.grid_help), tr("레이아웃 제한 풀기 (6x4 ~ 10x6)"),
                    on -> grid("gridset " + (on ? 1 : 0)));
            dock = toggle(card(R.id.launcherPage, R.string.dock_title, R.string.dock_help), tr("앱 검색 아이콘 표시"),
                    on -> dock("dockset " + (on ? 1 : 0)));
        }
        // 7. 화면 및 테마
        LinearLayout rates = card(R.id.displayPage, R.string.display_rates, R.string.rates_help);
        action(rates, R.string.display_rates, tr("앱별 주사율 설정"), openApps);
        LinearLayout fontBox = card(R.id.displayPage, R.string.font_title, R.string.font_help);
        font = toggle(fontBox, tr("고른 글꼴 사용"), this::font);
        action(Controls.row(fontBox), R.string.font_title, tr("글꼴 파일 선택"), this::pickFont);
        if (lab) {
            LinearLayout box = card(R.id.displayPage, R.string.netflix_title, R.string.netflix_help);
            netflix = toggle(box, netflixLabel(savedNetflix(activity)), on -> netflix("nfset " + (on ? savedNetflix(activity) : "0")));
            LinearLayout nfRow = Controls.row(box);
            action(nfRow, R.string.netflix_title, tr("기기 선택"), this::chooseNetflixDevice);
            action(nfRow, R.string.netflix_title, tr("Netflix 데이터 지우기"), this::confirmNetflixClear);
            LinearLayout theme = card(R.id.displayPage, R.string.theme_title, R.string.theme_help);
            for (String[] row : new String[][] {
                    {"english", tr("해외 스토어로 바꾸기\n메뉴와 콘텐츠가 영어로 나오는 글로벌 스토어를 엽니다.")},
                    {"region", tr("중국 지역 제한 풀기\n중국 외 계정으로도 목록을 봅니다.")},
                    {"local", tr("서명 없는 테마 적용 허용\n직접 만든 .theme 파일도 적용합니다.")},
                    {"trial", tr("5분 체험 만료 막기\n체험 중인 테마·글꼴·배경을 계속 씁니다.")},
                    {"update", tr("테마 스토어 업데이트 막기\n스토어 앱이 스스로 업데이트하지 못하게 합니다.")}})
                themes.put(row[0], toggle(theme, row[1], on -> theme("themeset " + row[0] + (on ? " 1" : " 0"))));
        }
        // 상태 표시줄
        if (lab) {
            LinearLayout clock = card(R.id.barPage, R.string.clock_title, R.string.clock_help);
            date = toggle(clock, tr("날짜 표시"), on -> bar("clock.date", on ? "1" : "0"));
            seconds = toggle(clock, tr("초 항상 표시"), on -> bar("clock.seconds", on ? "1" : "0"));
            choices(clock, "clock.size", tr("크기"), "clock.weight", tr("굵기"), "clock.side", tr("위치"));
            choices(card(R.id.barPage, R.string.percent_title, R.string.percent_help), "battery.size", tr("크기"), "battery.weight", tr("굵기"), "battery.side", tr("위치"));
            choices(card(R.id.barPage, R.string.speed_title, R.string.speed_help), "speed", tr("표시 방식"));
            LinearLayout icons = card(R.id.barPage, R.string.icons_title, R.string.icons_help);
            btNumber = toggle(icons, tr("Bluetooth 배터리를 숫자로 표시"), on -> bar("bt", on ? "1" : "0"));
            count = toggle(icons, tr("가려진 알림 개수 표시"), on -> bar("count", on ? "1" : "0"));
            LinearLayout iconRow = choices(icons, "gap", tr("간격"));
            barButtons.put("order", action(iconRow, R.string.icons_title, tr("순서"), this::chooseFirstIcon));
            barButtons.put("folded", action(iconRow, R.string.icons_title, tr("숨길 아이콘"), this::chooseFolded));
            action(Controls.row(card(R.id.barPage, R.string.app_popups_title, R.string.app_popups_help)), R.string.app_popups_title, tr("앱 선택"), this::choosePopups);
            swipe = toggle(card(R.id.barPage, R.string.swipe_title, R.string.swipe_help), tr("어느 쪽으로 밀어도 지우기"), on -> bar("swipe", on ? "1" : "0"));
            LinearLayout capsule = card(R.id.barPage, R.string.capsule_title, R.string.capsule_help);
            capsules = toggle(capsule, tr("고른 앱의 알림을 캡슐로 표시"), on -> {
                if (on && capsuleApps.isEmpty()) message(R.string.capsule_title, tr("먼저 앱을 선택하세요."));
                else capsule(() -> KeptList.CAPSULES.set(activity, root, on));
            });
            LinearLayout capsuleRow = Controls.row(capsule);
            action(capsuleRow, R.string.capsule_title, tr("모든 알림을 볼 앱"), () -> chooseCapsules("1"));
            action(capsuleRow, R.string.capsule_title, tr("진행률만 볼 앱"), () -> chooseCapsules("2"));
            choices(capsule, "capsule.time", tr("표시 시간"));
            LinearLayout look = card(R.id.barPage, R.string.capsule_look_title, R.string.capsule_look_help);
            media = toggle(look, tr("일시정지해도 미디어 캡슐 유지"), on -> bar("capsule.media", on ? "1" : "0"));
            choices(look, "capsule.corner", tr("모서리"), "capsule.border", tr("테두리"), "capsule.width", tr("너비"));
        }
        // 8. 오디오
        LinearLayout audioBox = card(R.id.audioPage, R.string.audio_title, R.string.audio_help);
        audio = toggle(audioBox, tr("고른 앱에 저지연 오디오 허용"), this::audio);
        action(Controls.row(audioBox), R.string.audio_title, activity.getString(R.string.audio_apps), openApps);
        VolumeKeys.configure(activity, card(R.id.audioPage, R.string.key_title, R.string.keys_help));
        LinearLayout codecBox = card(R.id.audioPage, R.string.codecs, 0);
        if (lab) for (String key : List.of("ssc", "l2hc"))
            codecs.put(key, toggle(codecBox, codecTitle(key), on -> bluetooth("btset " + key + (on ? " 1" : " 0"))));
        LinearLayout codec = Controls.row(codecBox);
        if (lab) {
            for (String key : codecs.keySet()) slots.put(key, action(codec, R.string.codecs, slotTitle(key), () -> pickSlot(key)));
            codec = Controls.row(codecBox);
            action(codec, R.string.codecs, tr("Bluetooth 다시 켜기"), this::confirmRestart);
        }
        action(codec, R.string.codecs, tr("개발자 옵션"), () -> bluetooth("btoptions"));
        LinearLayout lhdcBox = card(R.id.audioPage, R.string.lhdc, R.string.lhdc_help);
        lhdc = toggle(lhdcBox, tr("허용 목록 사용"), on -> {
            if (on && lhdcList.isEmpty()) message(R.string.lhdc, tr("먼저 이어폰을 추가하세요."));
            else lhdc(on ? "on" : "off");
        });
        LinearLayout lhdcRow = Controls.row(lhdcBox);
        action(lhdcRow, R.string.lhdc, tr("페어링 목록에서 추가"), this::requestDevices);
        action(lhdcRow, R.string.lhdc, tr("주소 직접 입력"), () -> prefixDialog(lhdcList));
        if (lab) {
            earbuds = toggle(card(R.id.audioPage, R.string.earbuds_title, R.string.earbuds_help), tr("기기 이미지 및 아이콘 변경"),
                    on -> earbuds("earbudsset " + (on ? 1 : 0)));
        }
        // 9. 버튼 및 입력
        if (lab) {
            LinearLayout powerBox = card(R.id.inputPage, R.string.power_title, R.string.power_help);
            power = toggle(powerBox, activity.getString(R.string.double_title), on -> power("doubleset " + (on ? 1 : 0)));
            action(Controls.row(powerBox), R.string.power_title, tr("앱 선택"), this::choosePowerApp);
            powerMenu = toggle(powerBox, powerMenuLabel(false), on -> powerMenu("powermenuset " + (on ? 1 : 0)));
            split = toggle(card(R.id.inputPage, R.string.split_title, R.string.split_help), tr("세로 화면에서도 제스처 사용"),
                    on -> split("splitset " + (on ? 1 : 0)));
            LinearLayout penBox = card(R.id.inputPage, R.string.pen_title, 0);
            pen = toggle(penBox, activity.getString(R.string.pen_help), on -> {
                if (on && pens.isEmpty()) message(R.string.pen_title, tr("먼저 앱을 선택하세요."));
                else pen("penswitch " + (on ? 1 : 0));
            });
            boost = toggle(penBox, tr("펜 입력 중 CPU/GPU 부스트 (UAH)\n펜이 화면에 닿아 있는 동안 ColorOS에 기본 노트 앱과 같은 부스트를 요청합니다. 배터리를 조금 더 씁니다."), on -> pen("penboost " + (on ? 1 : 0)));
            action(Controls.row(penBox), R.string.pen_title, tr("앱 선택"), this::choosePenApps);
        }
        LinearLayout pad = card(R.id.inputPage, R.string.pad_title, R.string.pad_help);
        action(pad, R.string.pad_title, tr("진동 테스트"), () -> PadRumble.test(activity, this));
        // 10. 성능 (GPU + 전역 백그라운드 + Wi-Fi 저지연)
        if (lab) {
            LinearLayout bg = card(R.id.performancePage, R.string.background_title, R.string.background_help);
            SettingsRows.BACKGROUND.forEach((key, label) -> {
                CharSequence text = activity.getText(label);
                cleanup.put(key, toggle(bg, text, on -> {
                    if (background != null) background(key, on, text.toString().split("\n")[0]);
                }));
            });
            Controls.choice(cleanup.get("push"), tr("앱 목록"), () -> affected("push"));
            Controls.choice(cleanup.get("services"), tr("앱 목록"), () -> affected("services"));
        }
        LinearLayout wifiBox = card(R.id.performancePage, R.string.wifi_title, R.string.wifi_help);
        wifi = toggle(wifiBox, tr("저지연 모드 사용"), on -> wifi(on ? "enabled" : "disabled"));
        action(Controls.row(wifiBox), R.string.wifi_title, tr("새로고침"), () -> wifi("status"));
        // 11. 시스템
        if (lab) {
            hideRoot = toggle(card(R.id.systemPage, R.string.hide_root_title, R.string.hide_root_help),
                    tr("루팅 숨기기 사용"), on -> hideRoot("hiderootset " + (on ? 1 : 0)));
            ota = toggle(card(R.id.systemPage, R.string.ota_title, R.string.ota_help), tr("시스템 업데이트 막기"),
                    on -> ota("otaset " + (on ? 1 : 0)));
            entry = toggle(card(R.id.systemPage, R.string.entry_title, R.string.entry_help), tr("시스템 및 업데이트에 Spectrum 표시"),
                    on -> entry("entryset " + (on ? 1 : 0)));
            LinearLayout unlockBox = card(R.id.systemPage, R.string.wifi_unlock_title, R.string.wifi_unlock_help);
            unlock = toggle(unlockBox, tr("신뢰 Wi-Fi에서 잠금 해제"), on -> {
                if (on && wifiUnlockTokens.isEmpty()) message(R.string.wifi_unlock_title, tr("먼저 Wi-Fi를 추가하세요."));
                else wifiUnlock(() -> KeptList.WIFI.set(activity, root, on), () -> {});
            });
            LinearLayout wifiUnlockBox = Controls.row(unlockBox);
            action(wifiUnlockBox, R.string.wifi_unlock_title, tr("현재 Wi-Fi 추가"), this::addCurrentWifiUnlock);
            action(wifiUnlockBox, R.string.wifi_unlock_title, tr("목록 관리"), this::manageWifiUnlock);
            LinearLayout backup = Controls.row(card(R.id.systemPage, R.string.backup_title, R.string.backup_help));
            action(backup, R.string.backup_title, tr("파일로 저장"), () -> pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, "spectrum-settings-" + LocalDate.now() + ".json"), SAVE_REQUEST));
            action(backup, R.string.backup_title, tr("파일에서 가져오기"),
                    () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), LOAD_REQUEST));
            action(backup, R.string.backup_title, tr("되돌리기"), this::undoSettings);
            // 12. 개발자 설정
            developer = toggle(developerCard(), tr("개발자 설정 사용"), this::developer);
            developer.setChecked(activity.developer());
            LinearLayout gameBox = card(R.id.developerPage, R.string.ofrc_title, R.string.ofrc_help);
            frames = toggle(gameBox, tr("게임 프레임 보간 사용"), on -> {
                if (on && games.isEmpty()) message(R.string.ofrc_title, tr("먼저 게임을 선택하세요."));
                else games(() -> KeptList.GAMES.set(activity, root, on));
            });
            action(Controls.row(gameBox), R.string.ofrc_title, tr("게임 선택"), this::chooseGames);
            LinearLayout tapBox = card(R.id.developerPage, R.string.back_tap_title, R.string.back_tap_help);
            backTap = toggle(tapBox, tr("뒷면 두드리기 사용"), on -> backTap(() -> KeptList.TAP.set(activity, root, on)));
            action(Controls.row(tapBox), R.string.back_tap_title, tr("동작 선택"), this::chooseBackTap);
            LinearLayout phoneBox = card(R.id.developerPage, R.string.bt_phone_title, R.string.bt_phone_help);
            phone = toggle(phoneBox, tr("전화 문자 연동 사용"), on -> {
                if (on && btPhoneTokens.isEmpty()) message(R.string.bt_phone_title, tr("먼저 원본 기기를 선택하세요."));
                else btPhone(() -> KeptList.PHONE.set(activity, root, on));
            });
            LinearLayout phoneRow = Controls.row(phoneBox);
            action(phoneRow, R.string.bt_phone_title, tr("원본 기기 선택"), this::requestPhoneLinkDevices);
            action(phoneRow, R.string.bt_phone_title, tr("Bluetooth 다시 켜기"), this::confirmRestart);
        }
        setReady(false);
    }

    /** The cards with an option that has a row in HookTargets. Vector itself runs on Zygisk Next, so they need both. */
    private static final Set<Integer> HOOKED = Set.of(R.string.korean_title, R.string.cts_title, R.string.assist_title, R.string.integrations,
            R.string.picker_title, R.string.browser_title, R.string.market_title, R.string.left_page_title, R.string.panel_title,
            R.string.grid_title, R.string.dock_title, R.string.display_rates, R.string.ofrc_title, R.string.netflix_title, R.string.theme_title, R.string.codecs,
            R.string.clock_title, R.string.percent_title, R.string.speed_title, R.string.icons_title, R.string.swipe_title, R.string.capsule_title, R.string.capsule_look_title,
            R.string.bt_phone_title, R.string.earbuds_title, R.string.power_title, R.string.split_title, R.string.back_tap_title, R.string.pen_title, R.string.background_title,
            R.string.hide_root_title, R.string.entry_title, R.string.exmenu_title, R.string.wifi_unlock_title);

    private LinearLayout card(int pageId, int label, int help) {
        LinearLayout page = activity.findViewById(pageId);
        LinearLayout card = (LinearLayout) activity.getLayoutInflater().inflate(R.layout.tool_row, page, false);
        card.setTag(label);
        TextView title = card.findViewById(R.id.toolTitle);
        title.setText(label);
        LinearLayout row = Controls.info(title, details(label));
        if (HOOKED.contains(label)) {
            row = Controls.beside(row);
            Controls.modules(row, "Zygisk Next", "Vector");
            versions.add(row, label);
        }
        TextView line = card.findViewById(R.id.toolHelp);
        if (help == 0) line.setVisibility(TextView.GONE);
        else line.setText(Controls.warn(activity, activity.getString(help), caution(label)));
        cards.put(label, card);
        page.addView(card);
        return card.findViewById(R.id.toolControls);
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
        cards.put(R.string.developer, card);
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
        if (!phoneKnown || phone.isChecked() || activity.getSharedPreferences("paused", Context.MODE_PRIVATE).contains("phone")) {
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
            } catch (IOException failure) {
                return failure; // An earlier switch may already be off. Read all three back.
            }
            StockSettings.forget(activity, "ofrc", "backtap", "phone");
            activity.developer(false);
            return null;
        }, failure -> {
            if (failure != null) message(failure.getMessage() != null ? failure.getMessage() : tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요."));
            else {
                developer.setChecked(false);
                if (selectedTab != R.id.developerTab) activity.findViewById(R.id.developerTab).setVisibility(View.GONE);
            }
            games(null);
            backTap(null);
            btPhone(null);
        });
    }

    /** What the (i) beside a card's title shows, here and on the dashboard. */
    static int details(int label) {
        if (label == R.string.wifi_title) return R.string.wifi_info;
        if (label == R.string.pad_title) return R.string.pad_info;
        if (label == R.string.display_rates) return R.string.rates_info;
        if (label == R.string.ofrc_title) return R.string.ofrc_info;
        if (label == R.string.font_title) return R.string.font_info;
        if (label == R.string.clock_title) return R.string.clock_info;
        if (label == R.string.percent_title) return R.string.percent_info;
        if (label == R.string.speed_title) return R.string.speed_info;
        if (label == R.string.icons_title) return R.string.icons_info;
        if (label == R.string.app_popups_title) return R.string.app_popups_info;
        if (label == R.string.swipe_title) return R.string.swipe_info;
        if (label == R.string.capsule_title) return R.string.capsule_info;
        if (label == R.string.capsule_look_title) return R.string.capsule_look_info;
        if (label == R.string.netflix_title) return R.string.netflix_info;
        if (label == R.string.left_page_title) return R.string.left_page_info;
        if (label == R.string.panel_title) return R.string.panel_info;
        if (label == R.string.grid_title) return R.string.grid_info;
        if (label == R.string.korean_title) return R.string.korean_info;
        if (label == R.string.ota_title) return R.string.ota_info;
        if (label == R.string.hide_root_title) return R.string.hide_root_info;
        if (label == R.string.entry_title) return R.string.entry_info;
        if (label == R.string.exmenu_title) return R.string.exmenu_info;
        if (label == R.string.wifi_unlock_title) return R.string.wifi_unlock_info;
        if (label == R.string.backup_title) return R.string.backup_info;
        if (label == R.string.pen_title) return R.string.pen_info;
        if (label == R.string.theme_title) return R.string.theme_info;
        if (label == R.string.codecs) return R.string.codecs_info;
        if (label == R.string.lhdc) return R.string.lhdc_info;
        if (label == R.string.bt_phone_title) return R.string.bt_phone_info;
        if (label == R.string.earbuds_title) return R.string.earbuds_info;
        if (label == R.string.key_title) return R.string.key_info;
        if (label == R.string.cts_title) return R.string.cts_info;
        if (label == R.string.assist_title) return R.string.assist_info;
        if (label == R.string.integrations) return R.string.integrations_info;
        if (label == R.string.power_title) return R.string.power_info;
        if (label == R.string.double_title) return R.string.double_info;
        if (label == R.string.back_tap_title) return R.string.back_tap_info;
        if (label == R.string.power_menu_title) return R.string.power_menu_info;
        if (label == R.string.split_title) return R.string.split_info;
        if (label == R.string.dock_title) return R.string.dock_info;
        if (label == R.string.picker_title) return R.string.picker_info;
        if (label == R.string.browser_title) return R.string.browser_info;
        if (label == R.string.market_title) return R.string.market_info;
        if (label == R.string.google_assist_title) return R.string.google_assist_info;
        if (label == R.string.google_search_title) return R.string.google_search_info;
        if (label == R.string.google_services_title) return R.string.google_services_info;
        if (label == R.string.background_title) return R.string.background_info;
        if (label == R.string.audio_title) return R.string.audio_info;
        if (label == R.string.floor || label == R.string.ifpc) return R.string.gpu_info;
        if (label == R.string.guard_title) return R.string.guard_info;
        throw new IllegalArgumentException("No details for this card");
    }

    /** The yellow line on a card, or 0. */
    static int caution(int label) {
        if (label == R.string.wifi_title) return R.string.wifi_warn;
        if (label == R.string.ofrc_title) return R.string.ofrc_warn;
        if (label == R.string.font_title) return R.string.font_warn;
        if (label == R.string.netflix_title) return R.string.netflix_warn;
        if (label == R.string.left_page_title) return R.string.left_page_warn;
        if (label == R.string.panel_title) return R.string.panel_warn;
        if (label == R.string.grid_title) return R.string.grid_warn;
        if (label == R.string.korean_title) return R.string.korean_warn;
        if (label == R.string.ota_title) return R.string.ota_warn;
        if (label == R.string.wifi_unlock_title) return R.string.wifi_unlock_warn;
        if (label == R.string.backup_title) return R.string.backup_warn;
        if (label == R.string.theme_title) return R.string.theme_warn;
        if (label == R.string.codecs) return R.string.codecs_warn;
        if (label == R.string.bt_phone_title) return R.string.bt_phone_warn;
        if (label == R.string.dock_title) return R.string.dock_warn;
        if (label == R.string.audio_title) return R.string.audio_ready;
        if (label == R.string.floor) return R.string.notice;
        if (label == R.string.ifpc) return R.string.ifpc_warn;
        return 0;
    }

    private Button action(LinearLayout row, int label, String title, Runnable callback) {
        return Controls.button(row, title, () -> {
            if (!free(label)) return;
            current = label;
            callback.run();
        });
    }

    private void action(LinearLayout row, int label, String title, Intent... intents) {
        action(row, label, title, () -> intents);
    }

    private void action(LinearLayout row, int label, String title, Supplier<Intent[]> intents) {
        shortcuts.put(action(row, label, title, () -> launch(intents.get())), intents);
    }

    private boolean canLaunch(Intent intent) {
        if (intent == null) return false;
        if ("package".equals(intent.getScheme()) && AppCheck.problem(activity, GoogleSettings.GMS) != null) return false;
        ResolveInfo resolved = activity.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        var page = resolved == null ? null : resolved.activityInfo;
        // Not page.enabled: that is the manifest's value, and disabled pages are never found.
        return page != null && page.exported && page.applicationInfo.enabled
                && (page.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SUSPENDED) == 0
                && (page.permission == null || activity.checkSelfPermission(page.permission) == PackageManager.PERMISSION_GRANTED);
    }

    void reopen() {
        open(selectedTab);
    }

    void open(int tab) {
        selectedTab = tab;
        versions.update();
        if (tab == R.id.googleTab) {
            unavailable.clear();
            shortcuts.forEach((button, intents) -> {
                if (Arrays.stream(intents.get()).noneMatch(this::canLaunch)) unavailable.add(button);
            });
        }
        if (!ready || reading > 0) {
            syncLoading();
            return;
        }
        next.clear();
        if (tab == R.id.performanceTab) next.add(() -> wifi("status"));
        if (tab == R.id.audioTab) next.addAll(List.of(() -> audio(null), () -> bluetooth(null)));
        if (tab == R.id.googleTab) next.add(() -> google(R.string.google_assist_title, true));
        if (tab == R.id.displayTab) next.add(() -> {
            current = R.string.font_title;
            run(() -> root.overlay("font status", null), this::showFont);
        });
        if (BuildConfig.BUILD_TYPE.equals("codecLab")) {
            if (tab == R.id.globalTab) next.addAll(List.of(() -> korean(null), () -> google(R.string.integrations, false), () -> exMenu(null)));
            if (tab == R.id.googleTab) next.add(() -> wakeWord(null));
            if (tab == R.id.linksTab) next.addAll(List.of(() -> picker(null), () -> browser(null), () -> market(null)));
            if (tab == R.id.launcherTab) next.addAll(List.of(() -> leftPage(null), () -> panel(null), () -> grid(null), () -> dock(null)));
            if (tab == R.id.displayTab) next.addAll(List.of(() -> netflix(null), () -> theme(null)));
            if (tab == R.id.barTab) next.addAll(List.of(() -> bar(null, null), () -> popups(null), () -> capsule(null)));
            if (tab == R.id.audioTab) next.add(() -> earbuds(null));
            if (tab == R.id.inputTab) next.addAll(List.of(() -> power(null), () -> powerMenu(null), () -> split(null), () -> pen(null)));
            if (tab == R.id.developerTab) next.addAll(List.of(() -> games(null), () -> backTap(null), () -> btPhone(null)));
            if (tab == R.id.performanceTab) next.add(() -> background(null, null, null));
            if (tab == R.id.systemTab) next.addAll(List.of(() -> hideRoot(null), () -> ota(null), () -> entry(null), () -> wifiUnlock(null, () -> {})));
        }
        last = picked;
        picked = null;
        readNext();
        syncLoading();
    }

    /** What the user picked on another screen. The activity may have started again behind it, so this waits for root. */
    private void whenReady(Runnable task) {
        if (!ready) { picked = task; return; }
        task.run();
    }

    /** The activity goes away, also when the screen turns. */
    void close() {
        if (lesson != null) lesson.dialog.dismiss();
    }

    void syncBackground(Set<String> report) {
        if (report == null) return;
        background = report;
        cleanup.forEach((key, control) -> control.setChecked(report.contains("on " + key)));
        enable();
    }

    private void background(String key, Boolean target, String title) {
        current = R.string.background_title;
        run(() -> {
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
            return push ? pushApps(found) : apps().stream().filter(app -> found.contains(app.getKey())).toList();
        }, apps -> {
            Popup popup = new Popup(activity, R.drawable.nav_gpu, R.color.gpu_folder, push ? tr("푸시 알림을 받게 되는 앱") : tr("서비스가 유지되는 앱"))
                    .message((push ? tr("자동 시작이 켜진 앱과 시스템 앱은 이 옵션 없이도 알림을 받아 목록에 없습니다.")
                            : tr("지금 서비스를 실행 중인 앱입니다. 실행 상태에 따라 목록이 바뀝니다."))
                            + (apps.isEmpty() ? "\n" + tr("지금은 해당하는 앱이 없습니다.") : ""));
            if (!apps.isEmpty()) popup.show(appRows(apps, Set.of()));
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

    private void readNext() {
        if (reading > 0) return;
        queued = true;
        List<Callable<Void>> reads = together = new ArrayList<>();
        try {
            while (!next.isEmpty()) next.poll().run();
        } finally {
            together = null;
            if (!reads.isEmpty()) worker.execute(() -> {
                try {
                    RootControl.together(reads);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            });
            queued = false;
        }
        if (reading > 0 || last == null) return;
        Runnable task = last;
        last = null;
        queued = true;
        try {
            task.run(); // May be a change, so it waits for the reads.
        } finally {
            queued = false;
        }
    }

    private void syncLoading() {
        onLoading.accept(selectedTab, reading > 0); // A read of the page just left is followed by this page's own.
    }

    void setReady(boolean value) {
        if (value && ready) return; // Checked again after a change on the overview or the GPU card.
        ready = value;
        generation++;
        reading = 0;
        working.forEach(place -> Controls.loading(mark(place), false));
        working.clear();
        next.clear();
        last = null;
        background = null;
        doubleApp = "";
        doubleStatus = "";
        powerMenuStatus = "";
        wakeWordKnown = false;
        wakeWordLearned = false;
        for (LinearLayout card : cards.values()) {
            TextView status = card.findViewById(R.id.toolStatus);
            status.setText(R.string.tools_help);
            status.setVisibility(value ? TextView.GONE : TextView.VISIBLE);
        }
        enable();
        syncLoading();
        if (value) open(selectedTab);
    }

    private void enable() {
        cards.forEach((label, card) -> Controls.enable(card.findViewById(R.id.toolControls), free(label)));
        unavailable.forEach(button -> button.setEnabled(false));
        if (integrations != null) integrations.enable(this::free);
        cleanup.values().forEach(control -> control.setEnabled(free(R.string.background_title) && background != null));
        if (wakeWord != null) {
            boolean free = free(R.string.assist_title);
            wakeWord.setEnabled(free && wakeWordKnown);
            wakeWordLearn.setEnabled(free);
            wakeWordForget.setEnabled(free && wakeWordLearned);
        }
        for (View place : working) if (place instanceof Switch) place.setEnabled(false);
    }

    private boolean free(int label) {
        if (!ready || reading != 0 || working.contains(cards.get(label))) return false;
        if (label == R.string.ofrc_title || label == R.string.back_tap_title || label == R.string.bt_phone_title)
            return activity.developer() && !working.contains(developer);
        if (label == R.string.developer) // Don't switch off while a picker is opening or a change is pending.
            return !working.contains(frames) && !working.contains(backTap) && !working.contains(phone)
                    && !working.contains(cards.get(R.string.ofrc_title)) && !working.contains(cards.get(R.string.back_tap_title))
                    && !working.contains(cards.get(R.string.bt_phone_title));
        return true;
    }

    private static TextView mark(View place) {
        return place instanceof Switch control ? control : place.findViewById(R.id.toolTitle);
    }

    private Switch toggle(LinearLayout box, CharSequence title, Consumer<Boolean> action) {
        Switch[] control = new Switch[1];
        control[0] = Controls.toggle(box, title, on -> tap(control[0], () -> action.accept(on)));
        return control[0];
    }

    private void tap(Switch control, Runnable action) {
        tapped = control;
        try {
            action.run();
        } finally {
            tapped = null;
        }
    }

    void message(String text) {
        message(current, text);
    }

    private void message(int label, String text) {
        TextView status = cards.get(label).findViewById(R.id.toolStatus);
        status.setText(text);
        status.setVisibility(text.isEmpty() ? TextView.GONE : TextView.VISIBLE);
    }

    <T> void run(Callable<T> task, Consumer<T> done) {
        if (!ready) return;
        int request = generation, card = current;
        // Importing settings changes other cards too, so it holds the page like a read.
        boolean page = queued || card == R.string.backup_title;
        Switch control = tapped;
        View place = page ? null : control != null ? control : cards.get(card);
        if (page) reading++;
        else {
            working.add(place);
            Controls.loading(mark(place), true);
        }
        enable();
        syncLoading();
        int tab = selectedTab;
        Consumer<Runnable> finish = update -> activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed() || request != generation) return;
            if (page) reading--;
            else {
                working.remove(place);
                Controls.loading(mark(place), working.contains(place));
            }
            enable();
            current = card;
            message("");
            try {
                update.run();
                if (page) {
                    if (tab != selectedTab) open(selectedTab);
                    else readNext();
                }
            } finally {
                syncLoading();
            }
        });
        Runnable job = () -> {
            try {
                T result = task.call();
                finish.accept(() -> done.accept(result));
            } catch (MissingTargets missing) {
                finish.accept(() -> askTargets(missing, task, done, control));
            } catch (Exception failure) {
                String reason = failure instanceof IOException ? failure.getMessage() : null;
                finish.accept(() -> message(reason == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : reason));
            }
        };
        if (together == null) worker.execute(job);
        else together.add(() -> { job.run(); return null; });
    }

    /** For a dialog's button: another card's change may have ended while the dialog was open. */
    private <T> void runOn(int card, Callable<T> task, Consumer<T> done) {
        current = card;
        run(task, done);
    }

    /** The refused task changed nothing, so it can simply run again once its targets are added. */
    private <T> void askTargets(MissingTargets missing, Callable<T> task, Consumer<T> done, Switch control) {
        int card = current;
        missing.ask(activity, () -> whenReady(() -> tap(control, () -> {
            current = card;
            run(() -> {
                root.addTargets(missing.targets);
                return task.call();
            }, result -> {
                done.accept(result);
                // Not over the voice lesson, which starts at once.
                if (missing.reboot() && lesson == null) activity.askSoftReboot(tr("Vector 대상을 추가했습니다. 소프트 재부팅하면 동작합니다.\n\n"));
            });
        })), () -> message(card, tr("취소했습니다. 바뀐 것은 없습니다.")));
    }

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

    private static String codecTitle(String key) {
        return key.equals("ssc") ? tr("SSC 활성화") : tr("L2HC 활성화");
    }

    private String slotTitle(String key) {
        return tr("%s 위치 · %s번", key.toUpperCase(Locale.ROOT), CodecSlots.saved(codecReport)[key.equals("ssc") ? 0 : 1]);
    }

    private void pickSlot(String key) {
        boolean ssc = key.equals("ssc");
        int[] now = CodecSlots.saved(codecReport);
        Set<Integer> offloaded = CodecSlots.offloaded(codecReport);
        List<Popup.Row> rows = new ArrayList<>();
        for (int slot = 0; slot < CodecSlots.NAMES.size(); slot++)
            rows.add(new Popup.Row(0, null, tr("%s번  ·  %s", slot, tr(CodecSlots.NAMES.get(slot))), CodecSlots.detail(slot, now, ssc, offloaded), !CodecSlots.free(slot)));
        new Popup(activity, R.drawable.dev_headphones, R.color.audio_folder, tr("%s 위치", key.toUpperCase(Locale.ROOT)))
                .note(tr("이름은 순정 상태에서 그 자리에 있는 코덱입니다. Bluetooth를 다시 켜면 옮겨집니다."))
                .pick(rows, now[ssc ? 0 : 1], slot -> bluetooth("btslots " + CodecSlots.move(now, ssc, slot))).cancel().show();
    }

    private void confirmRestart() {
        int card = current;
        new Popup(activity, R.drawable.dev_bluetooth, R.color.audio_folder, tr("Bluetooth 다시 켜기"))
                .message(tr("- 연결된 이어폰, 키보드, 펜이 잠시 끊깁니다.\n- 소리가 태블릿 스피커로 나올 수 있습니다."))
                .cancel().primary(tr("다시 켜기"), () -> {
                    if (card == R.string.bt_phone_title) btPhone(() -> root.tool("btrestart"));
                    else bluetooth("btrestart");
                }).show();
    }

    /** Runs the change, if any, then reads everything back. */
    private void bluetooth(String change) {
        current = R.string.codecs;
        run(() -> {
            if (change != null) root.tool(change);
            String report = root.tool("codecs");
            try {
                return new String[]{report, root.overlay("lhdc status", null), null};
            } catch (IOException e) {
                return new String[]{report, null, e.getMessage()};
            }
        }, result -> {
            codecReport = result[0];
            message(R.string.lhdc, DeviceOptions.lhdc(codecReport) + "\n" + (result[1] == null ? result[2] : lhdcState(result[1])));
            this.codecs.forEach((key, control) -> {
                String state = DeviceOptions.codecState(key, codecReport);
                Controls.label(control, codecTitle(key) + (state.isEmpty() ? "" : "\n" + state));
                control.setChecked(DeviceOptions.codecOn(key, codecReport));
            });
            slots.forEach((key, button) -> button.setText(slotTitle(key)));
        });
    }

    /** Shows the list's state on the switch and returns it as text. */
    private String lhdcState(String state) {
        boolean on = state.startsWith("active");
        int at = state.indexOf('=');
        lhdc.setChecked(on);
        lhdcList = at < 0 ? "" : state.substring(at + 1).trim();
        return tr("허용 목록  ·  ") + (lhdcList.isEmpty() ? tr("없음") : lhdcList + (on ? "" : tr(" (꺼짐)")));
    }

    private void lhdc(String change) {
        runOn(R.string.lhdc, () -> root.overlay("lhdc " + change, null),
                state -> message(lhdcState(state) + tr("\nBluetooth를 껐다 켜면 반영됩니다.")));
    }

    /** Runs the change, if any, then reads the apps back. */
    private void audio(Boolean on) {
        current = R.string.audio_title;
        run(() -> {
            if (on != null) audioStore.set(on);
            return new int[]{audioStore.load().changes().size(), audioStore.kept(), audioStore.skipped()};
        }, apps -> {
            audio.setChecked(apps[0] > 0);
            message(apps[0] > 0 ? tr("설정한 앱 %s개", apps[0]) + (apps[1] > 0 ? tr(" · 꺼 둔 앱 %s개", apps[1]) : "")
                    + (apps[2] > 0 ? tr(" · 제조사 정책 때문에 건너뛴 앱 %s개", apps[2]) : "") : apps[1] > 0 ? tr("꺼짐 · 저장된 앱 %s개", apps[1]) : tr("설정한 앱 없음"));
            if (on != null) activity.reloadApps();
        });
    }

    static String savedNetflix(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("netflix", Context.MODE_PRIVATE);
        return NetflixPresets.orDefault(prefs.getString("preset", NetflixPresets.DEFAULT)).id();
    }

    static void saveNetflix(Context context, String id) {
        context.getSharedPreferences("netflix", Context.MODE_PRIVATE).edit().putString("preset", id).apply();
    }

    private static String netflixLabel(String id) {
        NetflixPresets.Preset p = NetflixPresets.orDefault(id);
        return tr("%s로 표시\n%s", p.label(), tr(p.note()));
    }

    private void chooseNetflixDevice() {
        String currentId = savedNetflix(activity);
        int checked = 0;
        List<Popup.Row> items = new ArrayList<>();
        for (int i = 0; i < NetflixPresets.ALL.size(); i++) {
            NetflixPresets.Preset p = NetflixPresets.ALL.get(i);
            items.add(new Popup.Row(p.label(), p.model() + "  ·  " + tr(p.note())));
            if (p.id().equals(currentId)) checked = i;
        }
        new Popup(activity, R.drawable.nav_display, R.color.display_folder, tr("Netflix에 표시할 기기"))
                .note(tr("고르면 바로 적용됩니다."))
                .pick(items, checked, which -> netflix("nfset " + NetflixPresets.ALL.get(which).id())) // Remembered once it is on.
                .cancel().show();
    }

    private void confirmNetflixClear() {
        new Popup(activity, R.drawable.nav_display, R.color.display_folder, tr("Netflix 데이터 지우기"))
                .message(tr("- Netflix에서 로그아웃됩니다.\n- 저장한 영상이 모두 지워집니다."))
                .cancel().primary(tr("지우기"), () -> runOn(R.string.netflix_title, () -> root.tool("nfclear"),
                        done -> message(tr("Netflix 데이터를 지웠습니다. Netflix를 열어 다시 로그인하세요.")))).show();
    }

    /** Runs the change, if any, then reads the switch back. */
    private void netflix(String change) {
        current = R.string.netflix_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("netflix");
        }, state -> {
            NetflixPresets.Preset active = NetflixPresets.fromReport(state);
            boolean on = active != null;
            if (on) saveNetflix(activity, active.id());
            NetflixPresets.Preset shown = on ? active : NetflixPresets.orDefault(savedNetflix(activity));
            Controls.label(netflix, netflixLabel(shown.id()));
            netflix.setChecked(on);
            if (state.endsWith("ember")) message(tr("Ember에서도 켜져 있습니다. 한쪽만 켜세요."));
            else if (change != null) message((on ? tr("%s(으)로 켰습니다.", shown.label()) : tr("껐습니다."))
                    + tr(" Netflix 데이터를 지우고 다시 로그인하면 반영됩니다. 저장한 영상도 지워집니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void leftPage(String page) {
        current = R.string.left_page_title;
        run(() -> {
            if (page != null) root.tool("leftset " + page);
            return root.tool("leftpage").split("\n");
        }, lines -> {
            leftPages.forEach((key, button) -> Controls.highlight(button, key.equals(lines[0])));
            if (!lines[0].equals("google")) return;
            message(switch (lines.length > 1 ? lines[1] : "") {
                case "missing" -> tr("Vector 대상에 홈 화면이 없습니다. 다른 항목을 골랐다가 다시 고르면 추가할 수 있습니다.");
                case "Left page stock" -> tr("Discover를 연결하지 못해 순정 홈 화면을 사용합니다.");
                case "Left page attached" -> tr("Google Discover가 연결됐습니다.");
                case "Left page google" -> tr("Google Discover 연결 대기 중입니다.");
                default -> tr("선택을 저장했습니다. 홈 화면을 열어 확인하세요.");
            });
        });
    }

    private void panel(String change) {
        current = R.string.panel_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("panel");
        }, state -> {
            boolean on = state.equals("on");
            panel.setChecked(on);
            if (change != null) message(on ? tr("켰습니다. 패널의 + 버튼에서 앱 위젯을 추가하세요.") : tr("껐습니다. 추가한 앱 위젯은 패널에서 빠집니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void grid(String change) {
        current = R.string.grid_title;
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("grid").split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            grid.setChecked(on);
            if (change != null) message(on ? tr("켰습니다. 홈 화면을 길게 눌러 ‘레이아웃’에서 원하는 크기를 고르세요.") : tr("껐습니다. 기본 6x4 제한으로 돌아갑니다."));
            else if (on && lines.contains("Tablet grid missing")) message(tr("설치된 런처 버전에서 레이아웃 제한 메서드를 찾지 못했습니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void korean(Step change) {
        current = R.string.korean_title;
        run(() -> {
            if (change != null) change.run();
            return List.of(root.tool("korean").split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            korean.setChecked(on);
            message((change == null ? "" : (on ? tr("켰습니다.") : tr("껐습니다.")) + tr(" 알림 서랍과 빠른 설정까지 모두 바꾸려면 소프트 재부팅하세요.\n"))
                    .concat(on && !lines.contains("search") ? tr("OPPO 검색은 아직 바꾸지 못했습니다. Vector가 켜져 있는지 확인한 뒤 껐다 켜세요.") + "\n" : "")
                    .concat(koreanSkipped()).trim());
        });
    }

    private String koreanSkipped() {
        String names = String.join(", ", KoreanApps.skipped(activity).stream().map(this::koreanName).sorted(Collator.getInstance()).toList());
        return names.isEmpty() ? "" : tr("번역하지 않는 앱: %s", names);
    }

    /** Spectrum's own name for an app where it has one, as elsewhere in the app. */
    private String koreanName(String pkg) {
        String name = HookTargets.ALL.get(pkg);
        return name == null ? label(activity, pkg) : tr(name);
    }

    private void chooseKoreanApps() {
        run(() -> {
            List<Popup.Row> rows = new ArrayList<>();
            KoreanApps.texts(root.script(R.raw.korean)).forEach((pkg, texts) -> {
                if (AppCheck.present(activity, pkg)) rows.add(new Popup.Row(0, pkg, koreanName(pkg), KoreanApps.detail(pkg, texts)));
            });
            rows.sort(Comparator.comparing((Popup.Row row) -> row.title().toString(), Collator.getInstance()));
            return rows;
        }, rows -> {
            Set<String> before = KoreanApps.skipped(activity), selected = new HashSet<>();
            for (Popup.Row row : rows) if (!before.contains(row.app())) selected.add(row.app());
            new Popup(activity, R.drawable.nav_global, R.color.global_folder, tr("번역할 앱"))
                    .appPicker(rows, selected, null).cancel().primary(tr("적용"), () -> {
                        if (selected.isEmpty()) { // The choice stays for the next time.
                            korean(() -> root.tool("koreanset 0"));
                            return;
                        }
                        Set<String> skipped = new HashSet<>(before); // Also the apps that aren't installed now.
                        for (Popup.Row row : rows) if (selected.contains(row.app())) skipped.remove(row.app()); else skipped.add(row.app());
                        if (korean.isChecked() && skipped.equals(before)) return;
                        korean(() -> {
                            KoreanApps.skip(activity, skipped);
                            try {
                                root.tool("koreanset 1");
                            } catch (IOException failed) {
                                KoreanApps.skip(activity, before);
                                throw failed;
                            }
                        });
                    }).show();
        });
    }

    void onHideRoot(Consumer<List<String>> listener) {
        onHideRoot = listener;
    }

    /** Runs the change, if any, then reads the switch back. */
    private void hideRoot(String change) {
        current = R.string.hide_root_title;
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("hideroot").split("\n"));
        }, lines -> {
            boolean on = !lines.isEmpty() && "on".equals(lines.get(0));
            hideRoot.setChecked(on);
            if (onHideRoot != null) onHideRoot.accept(lines);
            if (on && !lines.contains("Root hiding ready")) message(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            else if (change != null) message(on ? tr("켰습니다. 이미 열려 있는 앱은 완전히 닫았다가 다시 여세요.") : tr("껐습니다. 앱을 다시 열면 원래대로 보입니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void ota(String change) {
        current = R.string.ota_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("ota");
        }, state -> {
            ota.setChecked(state.equals("on"));
            if (change != null) message(state.equals("on") ? tr("업데이트를 막았습니다.") : tr("다시 업데이트할 수 있습니다. 업데이트가 설치되면 Spectrum 기능은 자동으로 일시 정지됩니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void entry(String change) {
        current = R.string.entry_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("entry");
        }, state -> {
            entry.setChecked(state.equals("on"));
            if (change != null) message(state.equals("on") ? tr("켰습니다. 설정 앱의 ‘시스템 및 업데이트’ 맨 위에서 확인하세요.") : tr("껐습니다. 설정 앱에서 항목이 사라집니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void exMenu(String change) {
        current = R.string.exmenu_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("exmenu");
        }, state -> {
            exMenu.setChecked(state.equals("on"));
            if (change != null) message(state.equals("on") ? tr("켰습니다. 설정 앱에서 확인하세요.") : tr("껐습니다. 메뉴가 다시 숨겨집니다."));
        });
    }

    /** Runs the change, if any, then reads the apps back. */
    private void pen(String change) {
        current = R.string.pen_title;
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("pen").split("\n"));
        }, lines -> {
            Set<String> apps = new TreeSet<>();
            for (String line : lines) if (line.matches("(pen|off) .+")) apps.add(line.substring(4));
            pens = apps;
            boolean on = lines.stream().anyMatch(line -> line.startsWith("pen "));
            pen.setChecked(on);
            boost.setChecked(lines.contains("boost"));
            message((apps.isEmpty() ? tr("선택한 앱 없음") : tr("선택한 앱  ·  ") + String.join(", ", apps.stream().map(app -> label(activity, app)).toList()))
                    + (lines.contains("stale") ? tr("\nColorOS가 터치 설정을 새로 받았습니다. ‘앱 선택’에서 다시 저장하세요.") : "")
                    + (!on || lines.contains("Pen ready") ? "" : tr("\n화면 타이밍과 부스트는 소프트 재부팅하면 동작합니다.")));
        });
    }

    private void games(Step change) {
        runOn(R.string.ofrc_title, () -> {
            if (change != null) change.run();
            return root.tool("ofrc");
        }, this::gameStatus);
    }

    private void gameStatus(String report) {
        String used = KeptList.used(report);
        boolean on = !used.isEmpty();
        frames.setChecked(on);
        games = GameFrames.decode(on ? used : KeptList.GAMES.kept(activity));
        String names = String.join(", ", games.stream().map(pkg -> label(activity, pkg)).toList());
        String status = games.isEmpty() ? tr("선택한 게임 없음") : on ? tr("선택한 게임: %s", names) : tr("꺼짐  ·  저장된 게임: %s", names);
        if (!report.endsWith("ColorX ready")) status += "\n" + (Firmware.verified()
                ? tr("보간 기능 연결을 확인할 수 없습니다. 소프트 재부팅 후 다시 확인하세요.") : tr("이 펌웨어에서는 게임 보간을 지원하지 않습니다."));
        else if (report.contains("\nstale\n")) status += "\n" + tr("ColorOS 보간 프로그램이 업데이트되어 일부 앱에서 꺼졌습니다. ‘게임 선택’에서 다시 적용하세요.");
        else if (on) status += "\n" + tr("게임을 다시 열고 게임 지원에서 보간을 확인하세요.");
        message(status);
    }

    private void chooseGames() {
        run(() -> {
            String report = root.tool("ofrc"), used = KeptList.used(report);
            Set<String> saved = GameFrames.decode(used.isEmpty() ? KeptList.GAMES.kept(activity) : used);
            List<Popup.Row> rows = new ArrayList<>();
            boolean supported = Firmware.verified() || report.endsWith("ColorX ready");
            Set<String> pkgs = new LinkedHashSet<>(saved);
            if (supported) for (Map.Entry<String, String> app : apps())
                if (GameFrames.PACKAGES.contains(app.getKey()) || userApp(app.getKey())) pkgs.add(app.getKey());
            for (String pkg : pkgs) rows.add(new Popup.Row(0, pkg, label(activity, pkg), GameFrames.otherEdition(pkg) ? tr("다른 버전에만 보간 정보 있음")
                    : GameFrames.PACKAGES.contains(pkg) ? tr("ColorOS가 인식하는 게임") : null));
            rows.sort(Comparator.comparing((Popup.Row row) -> !saved.contains(row.app())).thenComparing(row -> !GameFrames.PACKAGES.contains(row.app()))
                    .thenComparing(Popup.Row::title, Collator.getInstance()));
            return Map.entry(report, rows);
        }, result -> {
            String report = result.getKey();
            gameStatus(report);
            List<Popup.Row> rows = result.getValue();
            if (rows.isEmpty()) {
                if (!Firmware.verified() && !report.endsWith("ColorX ready")) return;
                message(tr("보간을 요청할 게임이 설치되어 있지 않습니다."));
                return;
            }
            Set<String> saved = games, selected = new LinkedHashSet<>(saved);
            Runnable apply = () -> games(() -> KeptList.GAMES.use(activity, root, GameFrames.encode(selected)));
            new Popup(activity, R.drawable.nav_controller, R.color.display_folder, tr("게임 선택"))
                    .appPicker(rows, selected, null).cancel().primary(tr("적용"), () -> {
                        if (saved.equals(selected) && frames.isChecked() && !report.contains("\nstale")) return;
                        if (saved.containsAll(selected)) apply.run();
                        else new Popup(activity, R.drawable.nav_controller, R.color.display_folder, tr("게임 보간을 요청할까요?"))
                                .message(activity.getString(R.string.ofrc_confirm)).cancel()
                                .primary(tr("동의하고 적용"), apply).show();
                    }).show();
        });
    }

    /** Installed by the user, except Spectrum itself. */
    private boolean userApp(String pkg) {
        try {
            return !pkg.equals(activity.getPackageName())
                    && (activity.getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }

    private void choosePenApps() {
        run(this::apps, apps -> {
            apps.removeIf(app -> app.getKey().equals("com.coloros.note"));
            for (String app : pens) if (apps.stream().noneMatch(e -> e.getKey().equals(app))) apps.add(Map.entry(app, label(activity, app)));
            Set<String> selected = new LinkedHashSet<>(pens);
            new Popup(activity, R.drawable.dev_pen, R.color.input_folder, tr("펜 저지연을 적용할 앱"))
                    .appPicker(appRows(apps, selected), selected, null).cancel().primary(tr("적용"), () ->
                            pen(selected.isEmpty() ? "penset" : "penset " + String.join(" ", selected))).show();
        });
    }

    /** Runs the change, if any, then reads the switches back. */
    private void theme(String change) {
        current = R.string.theme_title;
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("theme").split("\n"));
        }, lines -> {
            themes.forEach((key, control) -> control.setChecked(lines.contains("on " + key)));
            String ready = lines.get(lines.size() - 1);
            if (change != null) message(change.endsWith("1") ? tr("켰습니다. 테마 스토어를 다시 여세요.") : tr("껐습니다."));
            else if (ready.startsWith("ready missing")) message(tr("설치된 테마 스토어 버전에서 일부 기능을 찾지 못했습니다."));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void dock(String change) {
        current = R.string.dock_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("dock");
        }, state -> {
            dock.setChecked(state.equals("on"));
            if (change != null) message(state.equals("on") ? tr("표시합니다.") : tr("숨겼습니다."));
        });
    }

    /** Runs the change, if any, then reads the switch and hook state back. */
    private void picker(String change) {
        current = R.string.picker_title;
        linkStatus(picker, "picker", change, "File picker ready", tr("켰습니다. 이제 Android 기본 파일 선택기를 씁니다."));
    }

    private void split(String change) {
        current = R.string.split_title;
        linkStatus(split, "split", change, "Split gesture ready", tr("켰습니다. 화면 위쪽 가운데에서 두 손가락으로 쓸어내리세요."));
    }

    static String powerMenuLabel(boolean on) {
        return on ? tr("전원 메뉴에서 소프트 재부팅\n원을 누르면 일반 재시작으로 바뀝니다.") : tr("전원 메뉴에서 소프트 재부팅");
    }

    static String joinStatus(String first, String second) {
        if (first == null || first.isEmpty()) return second == null ? "" : second;
        if (second == null || second.isEmpty()) return first;
        return first + "\n" + second;
    }

    private void showPowerStatus() {
        message(R.string.power_title, joinStatus(doubleStatus, powerMenuStatus));
    }

    private void powerMenu(String change) {
        current = R.string.power_title;
        run(() -> {
            try {
                if (change != null) root.tool(change);
                return new String[]{root.tool("powermenu"), null};
            } catch (MissingTargets missing) {
                throw missing;
            } catch (IOException failed) {
                return new String[]{null, failed.getMessage()};
            }
        }, result -> {
            if (result[0] != null) {
                List<String> lines = List.of(result[0].split("\n"));
                boolean on = lines.contains("on");
                powerMenu.setChecked(on);
                Controls.label(powerMenu, powerMenuLabel(on));
                if (on && !lines.contains("Power menu ready"))
                    powerMenuStatus = tr("전원 메뉴  ·  소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다.");
                else if (change != null)
                    powerMenuStatus = on
                            ? tr("전원 메뉴  ·  켰습니다. 전원 메뉴가 소프트 재부팅으로 열리며 가운데 원을 눌러 바꿀 수 있습니다.")
                            : tr("전원 메뉴  ·  껐습니다. ColorOS 기본 동작으로 돌아갑니다.");
                else powerMenuStatus = "";
            } else {
                powerMenuStatus = result[1] == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : result[1];
            }
            showPowerStatus();
        });
    }

    /** The card a status bar option is on. */
    static int barCard(String key) {
        return key.equals("speed") ? R.string.speed_title : key.equals("swipe") ? R.string.swipe_title : key.startsWith("clock.") ? R.string.clock_title : key.startsWith("battery.") ? R.string.percent_title
                : key.equals("capsule.time") ? R.string.capsule_title : key.startsWith("capsule.") ? R.string.capsule_look_title : R.string.icons_title;
    }

    /** One row of buttons, each with its name and present value; a tap offers the others. */
    private LinearLayout choices(LinearLayout box, String... keysAndNames) {
        LinearLayout row = Controls.row(box);
        for (int i = 0; i < keysAndNames.length; i += 2) {
            String key = keysAndNames[i], name = keysAndNames[i + 1];
            barNames.put(key, name);
            barButtons.put(key, action(row, barCard(key), name, () -> {
                List<String> values = List.copyOf(BarOptions.ALL.get(key).values().keySet());
                new Popup(activity, R.drawable.nav_bar, R.color.bar_folder, tr(BarOptions.ALL.get(key).name()))
                        .pick(values.stream().map(value -> new Popup.Row(BarOptions.label(key, value), null)).toList(),
                                values.indexOf(barValues.get(key)), index -> bar(key, values.get(index))).cancel().show();
            }));
        }
        return row;
    }

    /** Changes one option, if any, then reads them all back. */
    private void bar(String key, String value) {
        current = key == null ? R.string.clock_title : barCard(key);
        run(() -> {
            if (key != null) root.tool("barset " + key + " " + value);
            return root.tool("bar");
        }, report -> {
            barValues = BarOptions.read(report);
            date.setChecked(barValues.get("clock.date").equals("1"));
            seconds.setChecked(barValues.get("clock.seconds").equals("1"));
            btNumber.setChecked(barValues.get("bt").equals("1"));
            count.setChecked(barValues.get("count").equals("1"));
            swipe.setChecked(barValues.get("swipe").equals("1"));
            media.setChecked(barValues.get("capsule.media").equals("1"));
            barNames.forEach((option, name) -> barButtons.get(option).setText(name + "\n" + BarOptions.label(option, barValues.get(option))));
            boolean ready = report.endsWith("Status bar ready");
            for (int card : List.of(R.string.clock_title, R.string.percent_title, R.string.speed_title, R.string.icons_title, R.string.swipe_title, R.string.capsule_look_title)) {
                boolean on = barValues.entrySet().stream().anyMatch(option -> barCard(option.getKey()) == card && !option.getValue().equals("0"));
                List<String> lines = new ArrayList<>();
                if (card == R.string.icons_title) for (String list : List.of("order", "folded"))
                    if (!barValues.get(list).equals("0")) lines.add((list.equals("order") ? tr("맨 왼쪽부터 · ") : tr("숨김 · ")) + BarOptions.label(list, barValues.get(list)));
                if (on && !ready) lines.add(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
                else if (key != null && card == barCard(key)) lines.add(key.equals("order") ? tr("저장했습니다. 순서는 소프트 재부팅하면 바뀝니다.") : tr("적용했습니다."));
                message(card, String.join("\n", lines));
            }
            if ("capsule.time".equals(key)) message(R.string.capsule_title, tr("적용했습니다."));
        });
    }

    /** Sends one icon to the front; doing so for several, last one first, gives any order. */
    private void chooseFirstIcon() {
        List<Character> letters = List.copyOf(BarOptions.slotNames().keySet());
        String order = barValues.get("order");
        Popup popup = new Popup(activity, R.drawable.nav_bar, R.color.bar_folder, tr("맨 왼쪽으로 보낼 아이콘"))
                .message(order.equals("0") ? tr("고른 아이콘이 맨 왼쪽으로 갑니다.") : tr("지금 순서 · %s", BarOptions.label("order", order)))
                .pick(letters.stream().map(letter -> new Popup.Row(BarOptions.label("order", "" + letter), null)).toList(),
                        order.equals("0") ? letters.size() : letters.indexOf(order.charAt(0)), index -> bar("order", BarOptions.first(order, letters.get(index)))).cancel();
        if (!order.equals("0")) popup.button(tr("기본 순서"), () -> bar("order", "0"));
        popup.show();
    }

    private void chooseFolded() {
        List<Character> letters = List.copyOf(BarOptions.slotNames().keySet());
        boolean[] on = new boolean[letters.size()];
        for (int i = 0; i < on.length; i++) on[i] = barValues.get("folded").indexOf(letters.get(i)) >= 0;
        new Popup(activity, R.drawable.nav_bar, R.color.bar_folder, tr("상태 표시줄에서 숨길 아이콘"))
                .message(tr("알림창을 내리면 숨긴 아이콘도 보입니다."))
                .choose(letters.stream().map(letter -> new Popup.Row(BarOptions.label("folded", "" + letter), null)).toList(), on).cancel()
                .primary(tr("적용"), () -> {
                    StringBuilder folded = new StringBuilder();
                    for (int i = 0; i < on.length; i++) if (on[i]) folded.append(letters.get(i));
                    bar("folded", folded.length() == 0 ? "0" : folded.toString());
                }).show();
    }

    /** Runs the change, if any, then reads the list back. */
    private void capsule(Step change) {
        current = R.string.capsule_title;
        run(() -> {
            if (change != null) change.run();
            return root.tool("capsule");
        }, state -> {
            String used = KeptList.used(state);
            boolean on = !used.isEmpty();
            capsules.setChecked(on);
            capsuleApps = BarOptions.apps(on ? used : KeptList.CAPSULES.kept(activity));
            List<String> lines = new ArrayList<>();
            for (String rule : List.of("1", "2")) {
                String names = capsuleApps.keySet().stream().filter(app -> rule.equals(capsuleApps.get(app))).map(app -> label(activity, app)).collect(Collectors.joining(", "));
                if (!names.isEmpty()) lines.add((rule.equals("1") ? tr("모든 알림 · ") : tr("진행률만 · ")) + names);
            }
            if (on && !state.endsWith("Status bar ready")) lines.add(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            message(String.join("\n", lines));
        });
    }

    /** Runs the change, if any. Both ways print the apps that are on. */
    private void popups(String change) {
        runOn(R.string.app_popups_title, () -> {
            Set<String> on = AppPopups.read(root.tool(change == null ? "popups" : "popupset " + change));
            if (on == null) throw new IOException(tr("앱 알림 팝업 설정을 확인하지 못했습니다. 다시 시도하세요."));
            return Map.entry(on, apps().stream().filter(app -> on.contains(app.getKey())).count());
        }, read -> {
            popupApps = read.getKey();
            message(tr("팝업을 켠 앱 %s개", read.getValue()));
        });
    }

    private void choosePopups() {
        runOn(R.string.app_popups_title, this::apps, apps -> {
            Set<String> offered = apps.stream().map(Map.Entry::getKey).collect(Collectors.toSet()), selected = new LinkedHashSet<>(popupApps);
            selected.retainAll(offered);
            new Popup(activity, R.drawable.nav_bar, R.color.bar_folder, tr("알림을 팝업으로 볼 앱"))
                    .appPicker(appRows(apps, selected), selected, null).cancel().primary(tr("적용"), () -> {
                        String changes = AppPopups.changes(offered, popupApps, selected);
                        if (!changes.isEmpty()) popups(changes);
                    }).show();
        });
    }

    /** An app has one rule, so choosing it here takes it out of the other list. */
    private void chooseCapsules(String rule) {
        run(this::apps, apps -> {
            Set<String> selected = capsuleApps.keySet().stream().filter(app -> rule.equals(capsuleApps.get(app))).collect(Collectors.toCollection(LinkedHashSet::new));
            for (String app : selected) if (apps.stream().noneMatch(e -> e.getKey().equals(app))) apps.add(Map.entry(app, label(activity, app)));
            new Popup(activity, R.drawable.nav_bar, R.color.bar_folder, rule.equals("1") ? tr("모든 알림을 캡슐로 볼 앱") : tr("진행률 알림만 캡슐로 볼 앱"))
                    .appPicker(appRows(apps, selected), selected, null).cancel().primary(tr("적용"), () -> {
                        Map<String, String> next = new TreeMap<>(capsuleApps);
                        next.values().removeIf(rule::equals);
                        selected.forEach(app -> next.put(app, rule));
                        capsule(() -> KeptList.CAPSULES.use(activity, root, BarOptions.apps(next)));
                    }).show();
        });
    }

    private void browser(String change) {
        current = R.string.browser_title;
        linkStatus(browser, "browser", change, "Browser links ready", tr("켰습니다. 웹 링크가 기본 브라우저로 열립니다."));
    }

    private void market(String change) {
        current = R.string.market_title;
        linkStatus(market, "market", change, "Play links ready", tr("켰습니다. 앱 상세·검색 링크는 Google Play를 우선합니다."));
    }

    private void linkStatus(Switch control, String key, String change, String readyLine, String enabled) {
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool(key).split("\n"));
        }, lines -> {
            boolean on = lines.contains("on");
            control.setChecked(on);
            if (!lines.contains(readyLine)) message(tr("소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
            else if (change != null) message(on ? enabled : tr("껐습니다. ColorOS 기본 동작으로 돌아갑니다."));
        });
    }

    private interface Step { void run() throws IOException, InterruptedException; }

    /** Runs the change, if any, then reads the list back. */
    private void btPhone(Step change) {
        current = R.string.bt_phone_title;
        phoneKnown = false;
        List<String> before = btPhoneTokens;
        run(() -> {
            if (change != null) change.run();
            return root.tool("btphone");
        }, state -> {
            String used = KeptList.used(state);
            boolean on = !used.isEmpty();
            phoneKnown = true;
            phone.setChecked(on);
            btPhoneTokens = PhoneLinkPolicy.parseTokens(on ? used : KeptList.PHONE.kept(activity));
            boolean loaded = state.contains("Phone link ready");
            boolean removed = change != null && !btPhoneTokens.containsAll(before);
            if (on && loaded && removed) message(tr("원본 기기 %s대 · 뺀 기기는 Bluetooth를 다시 켜면 해제됩니다.", btPhoneTokens.size()));
            else if (on && loaded) message(tr("원본 기기 %s대 · 동작 중 (Bluetooth에서 기기를 연결하세요)", btPhoneTokens.size()));
            else if (on) message(tr("원본 기기 %s대 저장됨 · Bluetooth를 다시 켜면 동작합니다.", btPhoneTokens.size()));
            else message((btPhoneTokens.isEmpty() ? tr("원본 기기 없음") : tr("꺼짐 · 저장된 원본 기기 %s대", btPhoneTokens.size()))
                    + (loaded ? tr(" · Bluetooth를 다시 켜면 해제됩니다.") : ""));
        });
    }

    /** Runs the change, if any, then reads the switch back. */
    private void earbuds(String change) {
        current = R.string.earbuds_title;
        run(() -> {
            if (change != null) root.tool(change);
            return root.tool("earbuds");
        }, state -> {
            earbuds.setChecked(state.equals("on"));
            if (change != null) message(state.equals("on") ? tr("켰습니다. 내 기기에서 기기를 길게 눌러 이미지를 고르세요.") : tr("껐습니다. 원래 이미지로 보이며, 고른 이미지는 다시 켜면 돌아옵니다."));
        });
    }

    private void wakeWordNeeds() {
        String problem = AppCheck.problem(activity, GoogleSettings.GOOGLE);
        Controls.label(wakeWord, tr("화면 꺼짐 “Hey Google” 호출") + (!wakeWord.isChecked() ? "" : problem != null ? "\nGoogle · " + problem
                : integrations.opensAssistant() ? "" : "\n" + activity.getString(R.string.wake_word_needs)));
    }

    /** Runs the change, if any, then reads the wake-word state back. */
    private void wakeWord(String change) {
        current = R.string.assist_title;
        run(() -> {
            if (change != null) root.tool(change);
            return List.of(root.tool("wakeword").split("\n"));
        }, lines -> {
            wakeWordKnown = true;
            wakeWordLearned = lines.contains("learned");
            wakeWord.setChecked(lines.contains("on"));
            wakeWordNeeds();
            wakeWordLearn.setText(wakeWordLearned ? tr("목소리 다시 등록") : tr("화면 꺼짐 “Hey Google” 등록"));
            enable();
            if ("wakewordset forget".equals(change))
                message(tr("등록한 목소리를 지웠습니다. 화면이 꺼지면 더 듣지 않습니다."));
            else if ("wakewordset enable".equals(change))
                message(tr("화면 꺼짐 “Hey Google” 호출을 켰습니다."));
            else if ("wakewordset disable".equals(change))
                message(tr("화면 꺼짐 “Hey Google” 호출을 껐습니다. 등록한 목소리는 유지됩니다."));
        });
    }

    private void confirmForgetWakeWord() {
        new Popup(activity, R.drawable.nav_google, R.color.google_folder, tr("등록한 목소리 지우기"))
                .message(tr("- 다시 쓰려면 목소리를 새로 등록해야 합니다.\n- 잠시 멈추려면 지우지 말고 스위치를 끄세요."))
                .cancel().primary(tr("지우기"), () -> wakeWord("wakewordset forget")).show();
    }

    private void confirmRelearnWakeWord() {
        new Popup(activity, R.drawable.nav_google, R.color.google_folder, tr("목소리 다시 등록"))
                .message(tr("- 새로 등록하면 기존 목소리가 바뀝니다.\n- 도중에 멈추면 기존 목소리도 지워질 수 있습니다."))
                .cancel().primary(tr("다시 등록"), this::learnWakeWord).show();
    }

    /** Checked first, so the question about Vector's targets comes before the lesson and not over it. */
    private void learnWakeWord() {
        current = R.string.assist_title;
        String action = "wakewordset train";
        run(() -> {
            root.require(action, HookTargets.of(action));
            return action;
        }, checked -> startLesson());
    }

    /** Shows each step WakeWordHooks sends from OPPO's wake-word app; closing the dialog early stops the lesson. */
    private void startLesson() {
        Popup popup = new Popup(activity, R.drawable.nav_google, R.color.google_folder, tr("“헤이 구글” 등록"))
                .message(tr("준비하고 있습니다. 안내가 나오면 말하세요.")).button(tr("닫기"), () -> {});
        Dialog dialog = popup.dialog;
        dialog.setCanceledOnTouchOutside(false);
        lesson = popup;
        // Outlives the activity: the dialog's dismissal arrives after onDestroy.
        Context app = activity.getApplicationContext();
        boolean[] over = {false}, started = {false};
        BroadcastReceiver steps = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent step) {
                popup.message(tr(step.getStringExtra("text"), step.getIntExtra("number", 0)));
                boolean done = step.getBooleanExtra("done", false);
                boolean learned = step.getBooleanExtra("learned", false);
                over[0] = done;
                // The old voice is gone now. Saved at once: Spectrum may not live to see the end of the lesson.
                if (step.getBooleanExtra("started", false) && !started[0]) {
                    started[0] = true;
                    worker.execute(() -> {
                        try {
                            root.tool("wakewordset clear");
                        } catch (IOException | InterruptedException ignored) {
                            // The card then still shows the old voice; a new lesson sets it right.
                        }
                    });
                }
                if (learned) worker.execute(() -> {
                    try {
                        root.tool("wakewordset on");
                    } catch (IOException | InterruptedException failed) {
                        activity.runOnUiThread(() -> popup.message(tr("목소리는 등록했지만 호출어를 켜지 못했습니다. 다시 등록하세요.")));
                    }
                    activity.runOnUiThread(() -> { if (!activity.isDestroyed()) whenReady(() -> wakeWord(null)); });
                });
            }
        };
        // Only system apps hold this permission, so no ordinary app can write in the dialog.
        app.registerReceiver(steps, new IntentFilter("dev.opd.spectrum.WAKE_WORD"),
                "android.permission.CAPTURE_AUDIO_HOTWORD", null, Context.RECEIVER_EXPORTED);
        dialog.setOnDismissListener(d -> {
            lesson = null;
            app.unregisterReceiver(steps);
            if (!over[0]) worker.execute(() -> {
                try {
                    root.tool("wakewordset stop");
                } catch (IOException | InterruptedException ignored) {
                    // The lesson also ends by itself after two minutes.
                }
                activity.runOnUiThread(() -> { if (!activity.isDestroyed()) whenReady(() -> wakeWord(null)); });
            });
            else if (!activity.isDestroyed()) whenReady(() -> wakeWord(null));
        });
        popup.show();
        run(() -> {
            try {
                return root.tool("wakewordset train");
            } catch (IOException failed) {
                over[0] = true;
                activity.runOnUiThread(dialog::dismiss); // The card shows why.
                throw new IOException(failed.getMessage()); // Never asks about targets here: the dialog is gone.
            }
        }, startedNow -> {});
    }

    /** Runs the change, if any, then reads the switch and app back. */
    private void power(String change) {
        current = R.string.power_title;
        run(() -> {
            try {
                if (change != null) root.tool(change);
                return new String[]{root.tool("double"), null};
            } catch (MissingTargets missing) {
                throw missing;
            } catch (IOException failed) {
                return new String[]{null, failed.getMessage()};
            }
        }, result -> {
            doubleApp = result[0] == null ? "" : DeviceOptions.doubleApp(result[0]);
            if (result[0] != null) {
                power.setChecked(result[0].startsWith("on"));
                doubleStatus = doubleState(activity, result[0]);
            } else {
                doubleStatus = result[1] == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : result[1];
            }
            showPowerStatus();
        });
    }

    static String doubleState(Context context, String report) {
        String pkg = DeviceOptions.doubleApp(report);
        if (pkg.isEmpty()) return tr("열 앱을 선택하세요.");
        if (AppCheck.problem(context, pkg) != null || context.getPackageManager().getLaunchIntentForPackage(pkg) == null)
            return label(context, pkg) + "\n" + tr("이 앱을 열 수 없어 순정 동작을 유지합니다. 다른 앱을 선택하세요.");
        return tr("여는 앱  ·  ") + label(context, pkg) + (!report.startsWith("on") || report.endsWith("ready") ? ""
                : tr("\n소프트 재부팅하면 동작합니다. 그래도 안 되면 껐다가 다시 켜세요."));
    }

    static String label(Context context, String pkg) {
        PackageManager pm = context.getPackageManager();
        try { return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString(); }
        catch (PackageManager.NameNotFoundException removed) { return tr("%s (설치되지 않음)", pkg); }
    }

    /** Packages and names of all apps with an icon, by name. */
    private List<Map.Entry<String, String>> apps() {
        PackageManager pm = activity.getPackageManager();
        Map<String, String> labels = new HashMap<>();
        for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                PackageManager.ResolveInfoFlags.of(0)))
            labels.putIfAbsent(info.activityInfo.packageName, info.activityInfo.applicationInfo.loadLabel(pm).toString());
        List<Map.Entry<String, String>> apps = new ArrayList<>(labels.entrySet());
        apps.sort(Map.Entry.comparingByValue(Collator.getInstance()));
        return apps;
    }

    private void choosePowerApp() {
        run(this::apps, apps -> {
            showPowerStatus();
            Set<String> selected = Set.of(doubleApp);
            new Popup(activity, R.drawable.nav_apps, R.color.input_folder, tr("두 번 눌러 열 앱"))
                    .appPicker(appRows(apps, selected), selected, pkg -> power("doubleset " + pkg)).cancel().show();
        });
    }

    /** Picking an action also switches it on. */
    private void useBackTap(String choice) {
        backTap(() -> {
            root.tool("backtapset " + choice);
            KeptList.TAP.keep(activity, choice);
        });
    }

    /** Runs the change, if any, then reads the choice back. */
    private void backTap(Step change) {
        runOn(R.string.back_tap_title, () -> {
            if (change != null) change.run();
            return root.tool("backtap");
        }, this::backTapStatus);
    }

    private void backTapStatus(String report) {
        boolean on = !BackTap.value(report).equals(BackTap.OFF);
        backTap.setChecked(on);
        String action = BackTap.label(tapAction(report), pkg -> label(activity, pkg));
        message((on ? tr("동작  ·  %s", action) : tr("꺼짐  ·  동작: %s", action)) + (!on || report.endsWith("ready") ? ""
                : tr("\n소프트 재부팅하면 동작합니다. 그래도 안 되면 껐다가 다시 켜세요.")));
    }

    /** The action, also while the switch is off. */
    private String tapAction(String report) {
        String value = BackTap.value(report);
        return value.equals(BackTap.OFF) ? KeptList.TAP.kept(activity) : value;
    }

    private void chooseBackTap() {
        runOn(R.string.back_tap_title, () -> Map.entry(root.tool("backtap"), apps()), read -> {
            backTapStatus(read.getKey());
            String value = tapAction(read.getKey());
            boolean app = BackTap.app(value);
            List<Popup.Row> rows = new ArrayList<>();
            for (String action : BackTap.ACTIONS) rows.add(new Popup.Row(BackTap.label(action, pkg -> pkg), null));
            rows.add(new Popup.Row(tr("앱 열기"), app ? label(activity, value) : tr("열 앱을 고릅니다.")));
            new Popup(activity, R.drawable.nav_controller, R.color.input_folder, tr("두 번 두드렸을 때 할 동작"))
                    .pick(rows, app ? BackTap.ACTIONS.size() : BackTap.ACTIONS.indexOf(value), which -> {
                        if (which < BackTap.ACTIONS.size()) useBackTap(BackTap.ACTIONS.get(which));
                        else {
                            Set<String> selected = app ? Set.of(value) : Set.of();
                            new Popup(activity, R.drawable.nav_apps, R.color.input_folder, tr("두드려서 열 앱"))
                                    .appPicker(appRows(read.getValue(), selected), selected, this::useBackTap).cancel().show();
                        }
                    }).cancel().show();
        });
    }

    private static List<Popup.Row> appRows(List<Map.Entry<String, String>> apps, Set<String> selected) {
        // Stable: keep name order in each group and never move rows while the user is picking.
        return apps.stream().sorted(Comparator.comparing(app -> !selected.contains(app.getKey())))
                .map(app -> new Popup.Row(0, app.getKey(), app.getValue(), null)).toList();
    }

    /** What a paired device is, as far as it says so itself. */
    private static Popup.Row row(BluetoothDevice device, String detail) throws SecurityException {
        String name = device.getName();
        BluetoothClass type = device.getBluetoothClass();
        int major = type == null ? BluetoothClass.Device.Major.UNCATEGORIZED : type.getMajorDeviceClass();
        int kind = type == null ? 0 : type.getDeviceClass() & 0x3C, icon = R.drawable.dev_bluetooth;
        String what = tr("Bluetooth 기기");
        if (major == BluetoothClass.Device.Major.PHONE) { icon = R.drawable.dev_phone; what = tr("휴대폰"); }
        else if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) { icon = R.drawable.dev_headphones; what = tr("오디오 기기"); }
        else if (major == BluetoothClass.Device.Major.COMPUTER) {
            boolean tablet = kind == 0x10 || kind == 0x1C; // Handheld; tablet.
            icon = tablet ? R.drawable.dev_tablet : R.drawable.dev_computer;
            what = tablet ? tr("태블릿") : kind == 0x0C ? tr("노트북") : kind == 0x04 ? tr("데스크톱") : tr("컴퓨터");
        }
        else if (major == BluetoothClass.Device.Major.PERIPHERAL) {
            boolean pad = kind == 0x04 || kind == 0x08, pen = kind == 0x14 || kind == 0x1C; // Joystick, gamepad; tablet, pen.
            icon = pad ? R.drawable.nav_controller : pen ? R.drawable.dev_pen : R.drawable.dev_bluetooth;
            what = pad ? tr("컨트롤러") : pen ? tr("펜") : tr("입력 기기");
        }
        return new Popup.Row(icon, null, name == null || name.isBlank() ? tr("Bluetooth 기기") : name, detail == null ? what : what + "  ·  " + detail);
    }

    private void requestDevices() {
        withBluetooth(BT_REQUEST, this::pairedDevices);
    }

    private void requestPhoneLinkDevices() {
        withBluetooth(PHONE_REQUEST, this::pickPhoneLinkDevices);
    }

    private void withBluetooth(int request, Runnable pick) {
        if (activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) pick.run();
        else activity.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, request);
    }

    void permissionAnswered(int request) {
        if (request == BT_REQUEST) whenReady(this::pairedDevices);
        if (request == PHONE_REQUEST) whenReady(this::pickPhoneLinkDevices);
    }

    private void pairedDevices() {
        current = R.string.lhdc;
        if (activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            prefixDialog(lhdcList);
            return;
        }
        try {
            BluetoothManager manager = activity.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { message(tr("Bluetooth를 켜고 다시 시도하세요.")); return; }
            List<Popup.Row> names = new ArrayList<>();
            List<String> prefixes = new ArrayList<>();
            int likely = 0; // Earphones and headphones come first.
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String mac = device.getAddress();
                if (!BluetoothAdapter.checkBluetoothAddress(mac) || mac.equals("02:00:00:00:00:00")) continue;
                String prefix = mac.substring(0, 8).toLowerCase(Locale.ROOT);
                BluetoothClass type = device.getBluetoothClass();
                int at = type != null && DeviceOptions.earphones(type.getDeviceClass()) ? likely++ : names.size();
                names.add(at, row(device, prefix));
                prefixes.add(at, prefix);
            }
            if (names.isEmpty()) { prefixDialog(lhdcList); return; }
            Set<String> values = new TreeSet<>(lhdcList.isEmpty() ? List.of() : List.of(lhdcList.split(",")));
            boolean[] selected = new boolean[names.size()];
            for (int i = 0; i < selected.length; i++) selected[i] = values.contains(prefixes.get(i));
            new Popup(activity, R.drawable.dev_bluetooth, R.color.audio_folder, tr("페어링된 기기"))
                    .note(tr("LHDC v3로 연결할 이어폰을 고르세요."))
                    .choose(names, selected, likely).cancel().primary(tr("다음"), () -> {
                        values.removeAll(prefixes);
                        for (int i = 0; i < selected.length; i++) if (selected[i]) values.add(prefixes.get(i));
                        prefixDialog(String.join(", ", values));
                    }).show();
        } catch (SecurityException denied) { prefixDialog(lhdcList); }
    }

    private void pickPhoneLinkDevices() {
        if (!activity.developer()) return;
        current = R.string.bt_phone_title;
        if (activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            message(tr("Bluetooth 기기 목록 권한이 필요합니다."));
            return;
        }
        try {
            BluetoothManager manager = activity.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { message(tr("Bluetooth를 켜고 다시 시도하세요.")); return; }
            List<Popup.Row> names = new ArrayList<>();
            List<String> tokens = new ArrayList<>();
            int likely = 0; // Phones, tablets and laptops come first, with whatever is already picked.
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String token = PhoneLinkPolicy.token(device.getAddress());
                if (token == null || tokens.contains(token)) continue;
                BluetoothClass type = device.getBluetoothClass();
                boolean first = btPhoneTokens.contains(token) || type != null && PhoneLinkPolicy.likelySource(type.getDeviceClass());
                int at = first ? likely++ : names.size();
                names.add(at, row(device, null));
                tokens.add(at, token);
            }
            if (names.isEmpty()) { message(tr("먼저 설정에서 연동할 기기를 Bluetooth 페어링하세요.")); return; }
            boolean[] selected = new boolean[names.size()];
            for (int i = 0; i < tokens.size(); i++) selected[i] = btPhoneTokens.contains(tokens.get(i));
            new Popup(activity, R.drawable.dev_phone, R.color.audio_folder, tr("원본 기기 선택"))
                    .note(tr("최대 %s대까지 고를 수 있습니다.", PhoneLinkPolicy.MAX_DEVICES))
                    .choose(names, selected, likely).cancel().primary(tr("저장"), () -> {
                        List<String> chosen = new ArrayList<>();
                        for (int i = 0; i < selected.length; i++) if (selected[i]) chosen.add(tokens.get(i));
                        if (chosen.size() > PhoneLinkPolicy.MAX_DEVICES) {
                            message(R.string.bt_phone_title, tr("최대 %s대까지만 선택할 수 있습니다.", PhoneLinkPolicy.MAX_DEVICES));
                            return;
                        }
                        btPhone(() -> KeptList.PHONE.use(activity, root, PhoneLinkPolicy.serialize(chosen)));
                    }).show();
        } catch (SecurityException denied) { message(tr("Bluetooth 기기 목록을 읽을 수 없습니다.")); }
    }

    private void prefixDialog(String initial) {
        new Popup(activity, R.drawable.dev_headphones, R.color.audio_folder, tr("LHDC v3 허용 목록"))
                .field(tr("이어폰 Bluetooth 주소의 앞 세 칸을 입력하세요. 앞부분이 같은 모든 기기에 적용됩니다. 완전 재부팅하면 꺼집니다."),
                        "40:ed:98, 11:22:33", initial, tr("적용"), text -> {
            try {
                lhdc("apply " + DeviceOptions.prefixes(text));
                return null;
            } catch (IllegalArgumentException invalid) {
                return invalid.getMessage();
            }
        }).show();
    }

    static String savedFontName(Context context) {
        return FontPreview.sanitizeName(context.getSharedPreferences("font", Context.MODE_PRIVATE).getString("name", ""));
    }

    private static void saveFontName(Context context, String name) {
        String clean = FontPreview.sanitizeName(name);
        SharedPreferences.Editor edit = context.getSharedPreferences("font", Context.MODE_PRIVATE).edit();
        if (clean.isEmpty()) edit.remove("name");
        else edit.putString("name", clean);
        edit.apply();
    }

    private void showFont(String state) {
        boolean on = state.equals("active");
        font.setChecked(on);
        fontSaved = !state.equals("stock");
        String name = savedFontName(activity);
        message(on ? FontPreview.activeLabel(name) : tr("기본 글꼴 사용 중") + (fontSaved && !name.isEmpty() ? tr(" · 저장된 글꼴 - %s", name) : ""));
    }

    private void font(boolean on) {
        current = R.string.font_title;
        if (on && !fontSaved) {
            message(tr("먼저 글꼴 파일을 선택하세요."));
            return;
        }
        run(() -> root.overlay(on ? "font on" : "font off", null), state -> {
            showFont(state);
            fontChanged(on ? tr("고른 글꼴로 바꿨습니다.") : tr("기본 글꼴로 되돌렸습니다."));
        });
    }

    /** Zygote loads the system font once, so running and new apps keep the old one until it restarts. */
    private void fontChanged(String done) {
        message(done + tr(" 소프트 재부팅하면 화면에 반영됩니다."));
        activity.askSoftReboot(done + tr(" 시스템과 앱에 반영하려면 소프트 재부팅이 필요합니다.\n\n"));
    }

    private void pickFont() {
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), FONT_REQUEST);
        } catch (ActivityNotFoundException e) { message(tr("문서 선택기를 사용할 수 없습니다.")); }
    }

    void preview(Uri uri) {
        whenReady(() -> previewFont(uri));
    }

    private void previewFont(Uri uri) {
        current = R.string.font_title;
        run(() -> FontPreview.read(activity.getContentResolver(), uri), preview -> {
            TextView sample = new TextView(activity);
            sample.setTypeface(preview.typeface());
            Controls.textSize(sample, R.dimen.text_headline);
            sample.setTextColor(activity.getColor(R.color.primary_text));
            sample.setGravity(Gravity.CENTER);
            sample.setBackgroundResource(R.drawable.popup_field);
            int gap = Controls.size(sample, R.dimen.space_l);
            sample.setPadding(gap, gap, gap, gap);
            sample.setText("Spectrum 0123456789\n가나다 한글 테스트");
            String coverage = preview.korean() ? tr("한글 샘플 포함") : tr("한글은 기존 대체 글꼴 사용");
            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(sample, -1, -2);
            TextView notice = new TextView(activity, null, 0, R.style.Copy);
            notice.setPadding(0, gap, 0, 0);
            box.addView(notice, -1, -2);
            notice.setText(Paragraphs.of(activity, coverage + tr("\n- 신뢰하는 파일만 적용하세요.\n- 기본 글꼴(Roboto)만 잠시 바꿉니다.\n- 일부 화면은 바로 바뀌지 않을 수 있습니다.\n- 글자가 깨지면 완전 재부팅하세요. 원래대로 돌아옵니다.")));
            new Popup(activity, R.drawable.nav_display, R.color.display_folder, tr("시스템 글꼴 미리보기")).note(preview.name())
                    .view(box).cancel().primary(tr("임시 적용"), () -> runOn(R.string.font_title, () -> root.overlay("font apply", preview.data()),
                            result -> {
                                saveFontName(activity, preview.name());
                                showFont(result);
                                fontChanged(tr("임시 글꼴을 적용했습니다."));
                            })).show();
        });
    }

    private void wifi(String action) {
        current = R.string.wifi_title;
        run(() -> root.tool("wifi " + action), value -> {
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

    private SharedPreferences wifiUnlockNames() {
        return activity.getSharedPreferences("wifi_unlock", Context.MODE_PRIVATE);
    }

    private String wifiUnlockName(String token, int index) {
        String saved = wifiUnlockNames().getString(token, "");
        return saved.isEmpty() ? "Wi-Fi " + (index + 1) + " (" + token.substring(0, 4) + ")" : saved;
    }

    /** Runs the change, if any, then reads the list back. */
    private void wifiUnlock(Step change, Runnable saved) {
        current = R.string.wifi_unlock_title;
        run(() -> {
            if (change != null) change.run();
            return root.tool("wifiunlock");
        }, report -> {
            saved.run();
            renderWifiUnlock(report);
        });
    }

    private void renderWifiUnlock(String report) {
        String used = KeptList.used(report);
        boolean scopeOk = false, sysReady = false, uiReady = false, paused = false;
        for (String line : report.split("\n")) {
            if (line.equals("scope=ok")) scopeOk = true;
            else if (line.equals("system=ready")) sysReady = true;
            else if (line.equals("systemui=ready")) uiReady = true;
            else if (line.equals("paused=systemui")) paused = true;
        }
        boolean on = !used.isEmpty();
        unlock.setChecked(on);
        wifiUnlockTokens = WifiUnlockPolicy.parseTokens(on ? used : KeptList.WIFI.kept(activity));
        if (on && wifiUnlockTokens.isEmpty()) {
            message(tr("저장된 Wi-Fi 목록이 손상되어 동작하지 않습니다. 스위치를 끄고 다시 추가하세요."));
            return;
        }
        if (wifiUnlockTokens.isEmpty()) {
            message(tr("등록된 Wi-Fi 없음"));
            return;
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < wifiUnlockTokens.size(); i++) names.add(wifiUnlockName(wifiUnlockTokens.get(i), i));
        StringBuilder out = new StringBuilder(on ? tr("등록됨") : tr("꺼짐 · 저장됨")).append(" (" + names.size() + "/" + WifiUnlockPolicy.MAX_TOKENS + ")  ·  " + String.join(", ", names));
        if (!on) {
            message(out.toString());
            return;
        }
        if (paused) out.append(tr("\n반복 종료 보호로 시스템 UI 기능이 일시 중지되어 신뢰 해제도 꺼져 있습니다."));
        else if (!scopeOk) out.append(tr("\nVector 대상에 시스템 UI가 없어 동작하지 않습니다. 스위치를 껐다 켜면 추가할 수 있습니다."));
        else if (!sysReady || !uiReady) out.append(tr("\n소프트 재부팅하면 동작합니다. 이후에는 바로 켜고 끌 수 있습니다."));
        message(out.toString());
    }

    private void addCurrentWifiUnlock() {
        current = R.string.wifi_unlock_title;
        run(() -> root.tool("wifiunlock probe"), report -> {
            renderWifiUnlock(report);
            WifiUnlockPolicy.Probe probe = WifiUnlockPolicy.parseProbe(report);
            if (probe.token() == null) {
                String why = switch (probe.reason()) {
                    case "disconnected" -> tr("먼저 신뢰할 Wi-Fi에 연결하세요.");
                    case "redacted" -> tr("Wi-Fi 이름이나 주소를 읽을 수 없습니다. 위치 설정과 연결 상태를 확인하세요.");
                    case "insecure" -> tr("보안이 없는 Wi-Fi(%s)는 등록할 수 없습니다.", WifiUnlockPolicy.securityLabel(probe.securityType()));
                    default -> tr("현재 Wi-Fi 정보를 확인하지 못했습니다.");
                };
                message(why);
                return;
            }
            if (wifiUnlockTokens.contains(probe.token())) {
                message(tr("현재 연결된 Wi-Fi는 이미 등록되어 있습니다."));
                return;
            }
            if (wifiUnlockTokens.size() >= WifiUnlockPolicy.MAX_TOKENS) {
                message(tr("최대 %s개 Wi-Fi까지 등록할 수 있습니다. 먼저 목록에서 하나를 지우세요.", WifiUnlockPolicy.MAX_TOKENS));
                return;
            }
            new Popup(activity, R.drawable.nav_system, R.color.system_folder, tr("현재 Wi-Fi 추가"))
                    .note(tr("보안 방식: ") + WifiUnlockPolicy.securityLabel(probe.securityType()))
                    .field(Controls.warn(activity, "", R.string.wifi_unlock_warn), tr("별명 (선택, 예: 집 5G)"), "", tr("추가"), text -> {
                        String nextCsv;
                        try {
                            nextCsv = WifiUnlockPolicy.addToken(String.join(",", wifiUnlockTokens), probe.token());
                        } catch (IllegalArgumentException e) {
                            return e.getMessage();
                        }
                        String label = text.trim();
                        wifiUnlock(() -> KeptList.WIFI.use(activity, root, nextCsv), () -> {
                            if (!label.isEmpty()) wifiUnlockNames().edit().putString(probe.token(), label.length() > 24 ? label.substring(0, 24) : label).apply();
                        });
                        return null;
                    }).show();
        });
    }

    private void manageWifiUnlock() {
        current = R.string.wifi_unlock_title;
        if (wifiUnlockTokens.isEmpty()) {
            message(tr("등록된 Wi-Fi가 없습니다."));
            return;
        }
        run(() -> root.tool("wifiunlock names " + String.join(",", wifiUnlockTokens)), report -> {
            renderWifiUnlock(report);
            showWifiUnlock(WifiUnlockPolicy.parseNames(report));
        });
    }

    /** {@code names} has the network names that could be read now; they are shown and never saved. */
    private void showWifiUnlock(Map<String, String> names) {
        List<Popup.Row> rows = new ArrayList<>();
        List<String> tokens = wifiUnlockTokens; // A read replaces the list while the popup is open.
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i), name = names.get(token), label = wifiUnlockNames().getString(token, "");
            rows.add(new Popup.Row(label.isEmpty() ? tr("Wi-Fi %s (별명 없음)", i + 1) : label,
                    tr("이름: ") + (name == null ? tr("지금 주변에 없어 확인 불가") : name) + "  ·  ID: " + token.substring(0, 4)));
        }
        new Popup(activity, R.drawable.nav_system, R.color.system_folder, tr("등록된 Wi-Fi"))
                .note(tr("삭제할 Wi-Fi를 고르세요. Wi-Fi 이름은 보여 주기만 하고 저장하지 않습니다."))
                .pick(rows, -1, i -> confirmRemoveWifiUnlock(tokens.get(i), rows.get(i).title())).cancel().show();
    }

    private void confirmRemoveWifiUnlock(String token, CharSequence name) {
        new Popup(activity, R.drawable.nav_system, R.color.system_folder, tr("Wi-Fi 삭제")).note(name)
                .message(tr("- 이 Wi-Fi에서 더는 잠금이 풀리지 않습니다.\n- 다시 추가하려면 이 Wi-Fi에 연결해야 합니다."))
                .cancel().primary(tr("삭제"), () -> removeWifiUnlock(token)).show();
    }

    private void removeWifiUnlock(String removed) {
        String nextCsv = WifiUnlockPolicy.removeToken(String.join(",", wifiUnlockTokens), removed);
        boolean on = unlock.isChecked();
        wifiUnlock(() -> {
            if (on) KeptList.WIFI.use(activity, root, nextCsv);
            else KeptList.WIFI.keep(activity, nextCsv);
        }, () -> wifiUnlockNames().edit().remove(removed).apply());
    }

    void searchImage(Uri image) {
        current = R.string.google_search_title;
        if (!"content".equals(image.getScheme())) return;
        launch(imageSearch().putExtra(Intent.EXTRA_STREAM, image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private static Intent imageSearch() {
        return new Intent(Intent.ACTION_SEND).setType("image/*")
                .setClassName(GOOGLE, "com.google.android.apps.search.lens.LensShareEntryPointActivity");
    }

    private void pickImage() {
        pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*"), LENS_REQUEST);
    }

    private void pick(Intent picker, int request) {
        try {
            activity.startActivityForResult(picker.addCategory(Intent.CATEGORY_OPENABLE), request);
        } catch (ActivityNotFoundException e) { message(tr("문서 선택기를 사용할 수 없습니다.")); }
    }

    /** {@code missing} are the Vector targets the changes still need, or null. */
    private record Import(Map<String, String> now, Map<String, String> target, Set<String> skipped, MissingTargets missing) {}

    private String saved() throws IOException, InterruptedException {
        return SettingsBackup.write(SettingsBackup.read(root.tool("saved")), Build.DISPLAY);
    }

    void saveSettings(Uri file) {
        whenReady(() -> writeSettings(file));
    }

    private void writeSettings(Uri file) {
        current = R.string.backup_title;
        run(() -> {
            byte[] data = saved().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = activity.getContentResolver().openOutputStream(file, "wt")) {
                if (out == null) throw new IOException(tr("파일에 쓸 수 없습니다. 다른 위치를 고르세요."));
                out.write(data);
            }
            return data.length;
        }, size -> message(tr("설정을 저장했습니다.")));
    }

    void loadSettings(Uri file) {
        whenReady(() -> preview(() -> {
            try (InputStream in = activity.getContentResolver().openInputStream(file)) {
                byte[] data = in == null ? new byte[0] : in.readNBytes(SettingsBackup.MAX_BYTES + 1);
                if (data.length > SettingsBackup.MAX_BYTES) throw new IOException(tr("파일이 너무 큽니다. Spectrum 설정 파일인지 확인하세요."));
                return new String(data, StandardCharsets.UTF_8);
            }
        }, tr("설정 가져오기"), true));
    }

    private Path undoFile() {
        return activity.getNoBackupFilesDir().toPath().resolve("settings-before-import.json");
    }

    private void undoSettings() {
        if (Files.exists(undoFile())) preview(() -> new String(Files.readAllBytes(undoFile()), StandardCharsets.UTF_8), tr("가져오기 전으로 되돌리기"), false);
        else message(tr("되돌릴 설정이 없습니다. 파일을 가져온 적이 있어야 합니다."));
    }

    /** Shows what would change before anything does. An import keeps the current settings first, for the undo. */
    private void preview(Callable<String> file, String title, boolean keep) {
        current = R.string.backup_title;
        run(() -> {
            Map<String, String> wanted = SettingsBackup.parse(file.call()), now = SettingsBackup.read(root.tool("saved"));
            Set<String> installed = new HashSet<>(), skipped = new TreeSet<>();
            for (Map.Entry<String, String> app : apps()) installed.add(app.getKey());
            Map<String, String> target = SettingsBackup.target(now, wanted, installed::contains, skipped);
            if (!activity.developer()) target.put("backtap", now.getOrDefault("backtap", BackTap.OFF)); // Its features stay off with the page.
            MissingTargets missing = null;
            try {
                root.require("scopecheck", SettingsBackup.targets(now, target));
            } catch (MissingTargets needed) {
                missing = needed;
            }
            return new Import(now, target, skipped, missing);
        }, change -> {
            List<String> keys = SettingsBackup.changes(change.now, change.target);
            String skipped = skipped(change.skipped);
            if (keys.isEmpty()) { message(tr("바뀔 설정이 없습니다.") + skipped); return; }
            StringBuilder text = new StringBuilder();
            for (String key : keys) text.append("- ").append(SettingsBackup.describe(key, change.now, change.target, pkg -> label(activity, pkg))).append('\n');
            boolean ask = change.missing != null;
            if (ask) text.append(tr("\n이 설정에 필요해 Vector 대상에 추가할 앱: ")).append(String.join(", ", change.missing.names(activity))).append('\n');
            new Popup(activity, R.drawable.nav_system, R.color.system_folder, title).note(tr("바뀌는 설정 %s개", keys.size()))
                    .message(text + skipped + tr("\n바꾸는 동안 홈 화면, 설정 앱 등이 다시 시작될 수 있습니다."))
                    .cancel().primary(ask ? tr("수락") : tr("적용"), () -> applySettings(change, keep)).show();
        });
    }

    private void applySettings(Import change, boolean keep) {
        current = R.string.backup_title;
        run(() -> {
            if (change.missing != null) root.addTargets(change.missing.targets); // Without them nothing is imported.
            if (keep) Files.write(undoFile(), SettingsBackup.write(change.now, Build.DISPLAY).getBytes(StandardCharsets.UTF_8));
            root.many(true);
            try {
                return SettingsBackup.apply(change.now, change.target, change.skipped, pkg -> label(activity, pkg),
                        activity.counting(root, SettingsBackup.changes(change.now, change.target).size()));
            } finally {
                root.many(false);
            }
        }, result -> {
            message(tr("%s개를 바꿨습니다. 소프트 재부팅하면 모두 반영됩니다.", result.done())
                    + (result.failed().isEmpty() ? "" : tr("\n바꾸지 못함:\n") + String.join("\n", result.failed())) + skipped(result.skipped()));
            activity.reloadApps();
            next.add(() -> entry(null));
            next.add(() -> hideRoot(null));
        });
    }

    private static String skipped(Set<String> apps) {
        return apps.isEmpty() ? "" : tr("\n설치되지 않아 건너뛴 앱: ") + String.join(", ", apps);
    }

    private Intent[] backupSettings() {
        String action = "com.google.android.gms.backup.ACTION_BACKUP_SETTINGS";
        return new Intent[]{new Intent(action).setClassName(GoogleSettings.GMS, "com.google.android.gms.backup.component.BackupSettingsCollapsingActivity"),
                new Intent(action).setPackage(GoogleSettings.GMS),
                new Intent("android.settings.BACKUP_SETTINGS").setPackage("com.android.settings")};
    }

    private void google(int card, boolean services) {
        current = card;
        run(() -> root.tool(services ? "google services" : "google"), result -> showGoogle(result, services));
    }

    private void saveGoogle(String key, int value) {
        current = GoogleControls.card(key);
        tap(integrations.control(key), () -> run(() -> root.saveGoogle(key, value), result -> {
            showGoogle(result, true);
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
            wakeWordNeeds();
            enable();
            message(R.string.cts_title, valid ? "" : tr("저장된 설정을 확인하지 못했습니다. 새로고침하세요."));
        }
    }
}
