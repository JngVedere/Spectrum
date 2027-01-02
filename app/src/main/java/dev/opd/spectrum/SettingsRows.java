package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.NetflixPresets;

import java.util.*;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/** What the Spectrum page in the Settings app lists. Anything needing a picker or a slider opens the app instead. */
final class SettingsRows {
    static final class Row {
        final String type, key, title;
        String summary = "", warn, info, value, page, tab, confirm;
        /** The root action a value is added to, or the Google setting. */
        String command;
        /** Shown after switching on or choosing. */
        String done;
        boolean enabled = true, on;
        /** Settings reads this only when it opens a page, so its open pages are made again. */
        boolean reopen;
        List<String> values = List.of(), labels = List.of();

        Row(String type, String key, String title) {
            this.type = type;
            this.key = key;
            this.title = title;
        }

        private void status(String text) {
            if (text != null && !text.isEmpty()) summary += (summary.isEmpty() ? "" : "\n") + text;
        }
    }

    private final String reboot = tr("소프트 재부팅하면 동작합니다.");
    final String title;
    final List<Row> rows = new ArrayList<>();
    private final Map<String, String> states;
    private final IntFunction<String> text;

    /** The root reads a page needs. */
    static String[] reads(String page) {
        return switch (page) {
            case "home" -> new String[0];
            case "global" -> Firmware.showsPage("global") ? new String[]{"korean", "google", "exmenu"} : new String[0];
            case "google" -> Features.shows("wakeword") ? new String[]{"google", "wakeword"} : new String[]{"google"};
            case "links" -> Firmware.showsPage("links") ? new String[]{"picker", "browser", "market"} : new String[0];
            case "launcher" -> Features.shows("widgets") ? new String[]{"leftpage", "panel", "grid", "dock"} : new String[]{"leftpage", "grid", "dock"};
            case "display" -> Features.shows("netflix") ? new String[]{"netflix", "theme"} : new String[]{"awake"};
            case "audio" -> new String[]{"codecs", "earbuds"};
            case "input" -> Features.shows("power.hold") ? new String[]{"double", "powermenu", "holdmenu", "split", "pen"} : new String[]{"double", "powermenu", "split", "pen"};
            case "performance" -> new String[]{"keep"};
            case "system" -> new String[]{"hideroot", "ota", "entry"};
            default -> throw new IllegalArgumentException("Unknown page");
        };
    }

    /** The row a value may be written to, looked up in the list itself so nothing else gets through. */
    static Row check(String page, String key, String value) {
        for (Row row : new SettingsRows(page, Map.of(), id -> "", pkg -> "", NetflixPresets.DEFAULT).rows) {
            List<String> allowed = row.type.equals("switch") ? List.of("0", "1") : row.values;
            if (value != null && row.key.equals(key) && allowed.contains(value)) return row;
        }
        throw new IllegalArgumentException("Unknown row or value");
    }

    /** persist.spectrum.bg.* switches, in screen order. */
    static final Map<String, Integer> BACKGROUND = new java.util.TreeMap<>(Map.of(
            "push", R.string.background_push, "relax", R.string.background_relax, "services", R.string.background_services));

    /** Theme Store toggles shared by the app and SettingsRows: {key, title, help}. */
    static final String[][] THEMES = {
            {"english", "해외 스토어로 바꾸기", "메뉴와 콘텐츠가 영어로 나오는 글로벌 스토어를 엽니다."},
            {"region", "중국 지역 제한 풀기", "중국 외 계정으로도 목록을 봅니다."},
            {"local", "서명 없는 테마 적용 허용", "직접 만든 .theme 파일도 적용합니다."},
            {"trial", "5분 체험 만료 막기", "체험 중인 테마·글꼴·배경을 계속 씁니다."},
            {"update", "테마 스토어 업데이트 막기", "스토어 앱이 스스로 업데이트하지 못하게 합니다."}
    };

    static final String PEN_BOOST_TITLE = "펜 입력 중 CPU/GPU 부스트 (UAH)";
    static final String PEN_BOOST_HELP = "펜이 화면에 닿아 있는 동안 ColorOS에 기본 노트 앱과 같은 부스트를 요청합니다. 배터리를 조금 더 씁니다.";

    /** Google integration toggles shared by Dashboard, GoogleControls and SettingsRows: key -> {title, help}. */
    static final Map<String, String[]> GOOGLE_ITEMS = Map.of(
            GoogleSettings.GUARD, new String[]{"Google 앱 보호", "HeyTap 스토어가 Google 앱을 끄거나 숨기지 못하게 합니다."},
            GoogleSettings.GLOBAL, new String[]{"앱에 글로벌판으로 알리기", "앱이 이 기기를 중국용으로 다루지 않게 합니다."},
            GoogleSettings.HOMEPAGE, new String[]{"설정 첫 화면에 Google 서비스 표시", "설정 첫 화면에서 Google 서비스를 바로 엽니다."},
            GoogleSettings.HOTWORD, new String[]{"Hey Google", "음성으로 Google 어시스턴트를 호출합니다."},
            GoogleSettings.POWER_KEY, new String[]{"전원 버튼 어시스턴트", "전원 버튼을 길게 눌러 어시스턴트를 호출합니다."},
            GoogleSettings.CORNER_ASSIST, new String[]{"하단 모서리 스와이프", "하단 모서리를 밀어 어시스턴트를 호출합니다."},
            GoogleSettings.INDICATOR, new String[]{"페이지 표시기로 Gemini 열기", "홈 화면의 ‘무엇이든 물어보세요’를 누르면 Breeno 대신 Gemini를 엽니다."});

    static String googleTitle(String key) {
        return tr(GOOGLE_ITEMS.get(key)[0]);
    }

    static String googleHelp(String key) {
        return tr(GOOGLE_ITEMS.get(key)[1]);
    }

    /** Rows whose state is missing from {@code states} are disabled. {@code app} names a package, {@code netflix} is the saved device. */
    SettingsRows(String page, Map<String, String> states, IntFunction<String> words, UnaryOperator<String> app, String netflix) {
        this.states = states;
        IntFunction<String> text = this.text = id -> words.apply(FeatureMeta.wording(id));
        switch (page) {
            case "home" -> {
                title = text.apply(R.string.brand);
                group(tr("기능"));
                if (Firmware.showsPage("global")) jump("global", R.string.global, tr("한국어 보완, 내수용 제한 해제"));
                jump("google", R.string.google, Features.shows("google.hotword") ? tr("Circle to Search, Hey Google, 전원 버튼 어시스턴트") : tr("Circle to Search, Google 서비스"));
                open("apps", R.string.apps_title, tr("앱마다 주사율, 저지연 오디오, 백그라운드 유지, 루팅 숨기기"), "apps");
                if (Firmware.showsPage("links")) jump("links", R.string.links, tr("파일 선택기, 기본 브라우저, Google Play"));
                jump("launcher", R.string.launcher, Features.shows("widgets") ? tr("왼쪽 페이지, 앱 위젯, 레이아웃, 작업 표시줄") : tr("왼쪽 페이지, 레이아웃, 작업 표시줄"));
                jump("display", R.string.display, Features.shows("netflix") ? tr("Netflix HDR, 테마 스토어, 글꼴") : tr("화면 자동 꺼짐, 글꼴"));
                open("bar", R.string.bar, tr("시계, 배터리 숫자, 아이콘, 알림 캡슐"), "bar");
                jump("audio", R.string.sound, tr("Bluetooth 코덱, 블루투스 기기 이미지 및 아이콘, 볼륨 키"));
                jump("input", R.string.input, tr("전원 버튼, 펜 저지연"));
                jump("performance", R.string.performance, tr("백그라운드, GPU, Wi-Fi 저지연"));
                jump("system", R.string.system, tr("루팅 숨기기, 시스템 업데이트 막기, 신뢰 Wi-Fi"));
                group("Spectrum");
                open("app", tr("Spectrum 앱 열기"), tr("모든 기능과 현재 상태를 봅니다."), "home");
                Row reboot = add("reboot", "reboot", text.apply(R.string.soft_reboot));
                reboot.summary = tr("켠 기능 중 일부는 소프트 재부팅한 뒤 동작합니다.");
                reboot.confirm = text.apply(R.string.soft_reboot_notice);
            }
            case "global" -> {
                title = text.apply(R.string.global);
                if (!Firmware.showsPage("global")) break;
                Row korean = toggle("korean", R.string.korean_title, "koreanset");
                korean.reopen = true;
                if (korean.on && !has("korean", "search"))
                    korean.status(tr("OPPO 검색은 아직 바꾸지 못했습니다. Vector가 켜져 있는지 확인한 뒤 껐다 켜세요."));
                group(text.apply(R.string.integrations));
                google(GoogleSettings.GUARD).info = text.apply(R.string.integrations_info);
                google(GoogleSettings.GLOBAL);
                google(GoogleSettings.HOMEPAGE).reopen = true;
                toggle("exmenu", R.string.exmenu_title, "exmenuset").reopen = true;
            }
            case "google" -> {
                title = text.apply(R.string.google);
                group(text.apply(R.string.cts_title));
                google(GoogleSettings.CTS, tr("제스처 바 길게 누르기"), text.apply(R.string.cts_help)).info = text.apply(R.string.cts_info);
                open("cts_more", tr("누르는 시간과 터치 영역"), tr("길게 누르는 시간, 실행 지연, 터치 영역을 조절합니다."), "google");
                if (Features.shows("google.hotword")) {
                    group(text.apply(R.string.assist_title));
                    google(GoogleSettings.HOTWORD).info = text.apply(R.string.assist_info);
                    Row power = google(GoogleSettings.POWER_KEY);
                    Row corner = google(GoogleSettings.CORNER_ASSIST);
                    google(GoogleSettings.INDICATOR);
                    boolean learned = has("wakeword", "learned");
                    Row wake = part("wakeword", tr("화면 꺼짐 “Hey Google” 호출"),
                            states.containsKey("wakeword") && !learned ? tr("먼저 목소리를 등록하세요.")
                                    : tr("화면이 꺼져 있을 때 “헤이 구글”로 어시스턴트를 엽니다."),
                            "wakeword", "on", "wakewordset");
                    if (wake.on && power.enabled && !power.on && !corner.on) wake.status(text.apply(R.string.wake_word_needs));
                    open("wake_word", learned ? tr("화면 꺼짐 “Hey Google” 호출 등록됨") : tr("화면 꺼짐 “Hey Google” 등록"),
                            learned ? tr("목소리를 다시 등록하거나 지웁니다.") : tr("목소리를 등록하거나 지웁니다."), "google");
                }
                group(tr("바로가기"));
                open("google_more", tr("어시스턴트 · 검색 도구 · Google 서비스"), tr("기본 어시스턴트, Google Lens, 자동 완성, 백업 화면을 엽니다."), "google");
            }
            case "links" -> {
                title = text.apply(R.string.links);
                if (!Firmware.showsPage("links")) break;
                link("picker", R.string.picker_title);
                link("browser", R.string.browser_title);
                link("market", R.string.market_title);
            }
            case "launcher" -> {
                title = text.apply(R.string.launcher);
                Row left = describe(choice("leftpage", text.apply(R.string.left_page_title), LeftPage.COMMAND,
                        List.of("stock", "google", "none"), List.of(LeftPage.widgets(), "Google Discover", tr("사용 안 함"))),
                        R.string.left_page_title, FeatureMeta.help(R.string.left_page_title));
                left.enabled = states.containsKey("leftpage");
                left.value = first("leftpage", "stock");
                if (has("leftpage", "missing")) left.status(tr("Vector 대상에 홈 화면이 없습니다. 다른 항목을 골랐다가 다시 고르면 추가할 수 있습니다."));
                if (has("leftpage", "Left page stock")) left.status(tr("Discover를 연결하지 못해 순정 홈 화면을 사용합니다."));
                if (Features.shows("widgets")) toggle("panel", R.string.panel_title, "panelset").done = Firmware.china()
                        ? tr("켰습니다. 패널의 + 버튼에서 앱 위젯을 추가하세요.")
                        : tr("켰습니다. Shelf의 + 목록에서 앱 위젯을 추가하세요. 새로 설치한 앱은 Shelf를 다시 시작해야 보입니다.");
                Row grid = toggle("grid", R.string.grid_title, "gridset");
                grid.done = tr("켰습니다. 홈 화면을 길게 눌러 ‘레이아웃’에서 원하는 크기를 고르세요.");
                if (has("grid", "Tablet grid missing")) grid.status(tr("설치된 런처 버전에서 레이아웃 제한을 찾지 못했습니다."));
                toggle("dock", R.string.dock_title, "dockset");
            }
            case "display" -> {
                title = text.apply(R.string.display);
                if (Features.shows("netflix")) {
                    String done = tr(" Netflix 데이터를 지우고 다시 로그인하면 반영됩니다. 저장한 영상도 지워집니다.");
                    NetflixPresets.Preset active = NetflixPresets.fromReport(states.get("netflix"));
                    group(text.apply(R.string.netflix_title));
                    Row hdr = toggle("netflix", R.string.netflix_title, "nfset");
                    hdr.on = active != null;
                    hdr.done = tr("켰습니다.") + done;
                    if (has("netflix", "ember")) hdr.status(tr("Ember에서도 켜져 있습니다. 한쪽만 켜세요."));
                    Row device = choice("netflix_device", tr("Netflix에 표시할 기기"), "nfset",
                            NetflixPresets.ALL.stream().map(NetflixPresets.Preset::id).toList(),
                            NetflixPresets.ALL.stream().map(p -> p.label() + " · " + tr(p.note())).toList());
                    NetflixPresets.Preset shown = active != null ? active : NetflixPresets.orDefault(netflix);
                    device.enabled = hdr.enabled;
                    device.value = shown.id();
                    device.summary = tr("기기를 고르면 Netflix HDR도 켜집니다.");
                    device.done = tr("이 기기로 켰습니다.") + done;
                    open("netflix_data", tr("Netflix 데이터 지우기"), tr("Spectrum의 화면 및 테마 탭에서 지웁니다."), "display");
                    group(text.apply(R.string.theme_title));
                    for (String[] item : THEMES) {
                        Row theme = part("theme_" + item[0], tr(item[1]), tr(item[2]), "theme", "on " + item[0], "themeset " + item[0]);
                        theme.done = tr("켰습니다. 테마 스토어를 다시 여세요.");
                        if (item == THEMES[0]) describe(theme, R.string.theme_title, 0);
                    }
                } else {
                    group(text.apply(R.string.awake_title));
                    toggle("awake", R.string.awake_title, "awakeset");
                }
                group(tr("Spectrum에서 설정"));
                open("rates", R.string.display_rates, text.apply(R.string.rates_help), "apps");
                open("font", R.string.font_title, text.apply(R.string.font_help), "display");
            }
            case "audio" -> {
                title = text.apply(R.string.sound);
                group(tr("Bluetooth 코덱"));
                String[][] codecs = {{"ssc", tr("SSC 활성화"), tr("Galaxy Buds용 고음질 코덱")}, {"l2hc", tr("L2HC 활성화"), tr("Huawei 이어폰용 고음질 코덱")}};
                for (String[] item : codecs) {
                    Row codec = part(item[0], item[1], item[2], "codecs", "saved " + item[0] + " 1", "btset " + item[0]);
                    if (codec.enabled) {
                        String state = DeviceOptions.codecState(item[0], states.get("codecs"));
                        if (!state.isEmpty()) codec.status(state);
                    }
                    if (item == codecs[0]) describe(codec, R.string.codecs, 0);
                }
                open("bluetooth", tr("Bluetooth 다시 켜기 · 코덱 확인"), tr("연결된 코덱을 보고 바꾼 설정을 적용합니다."), "audio");
                open("lhdc", R.string.lhdc, text.apply(R.string.lhdc_help), "audio");
                group(tr("기기와 볼륨"));
                toggle("earbuds", R.string.earbuds_title, "earbudsset").done = tr("켰습니다. 내 기기에서 기기를 길게 눌러 이미지를 고르세요.");
                open("keys", R.string.key_title, text.apply(R.string.keys_help), "audio");
                open("audio", R.string.audio_title, text.apply(R.string.audio_help), "apps");
            }
            case "input" -> {
                title = text.apply(R.string.input);
                group(text.apply(R.string.power_title));
                Row power = toggle("double", R.string.double_title, "doubleset");
                String pkg = DeviceOptions.doubleApp(states.getOrDefault("double", ""));
                if (power.on && !has("double", "ready")) power.status(this.reboot);
                open("double_app", tr("두 번 눌러 열 앱"), pkg.isEmpty() ? tr("열 앱을 먼저 선택하세요.") : app.apply(pkg), "input");
                link("powermenu", R.string.power_menu_title);
                if (Features.shows("power.hold")) link("holdmenu", R.string.hold_menu_title);
                group(text.apply(R.string.split_title));
                link("split", R.string.split_title);
                group(text.apply(R.string.pen_title));
                String pens = states.getOrDefault("pen", "");
                String chosen = pens.lines().filter(line -> line.matches("(pen|off) .+")).map(line -> app.apply(line.substring(4))).collect(Collectors.joining(", "));
                Row pen = part("pen", text.apply(R.string.pen_help), "", "pen", "", "penswitch");
                pen.on = pens.lines().anyMatch(line -> line.startsWith("pen "));
                describe(pen, R.string.pen_title, 0);
                if (pen.on && !has("pen", "Pen ready")) pen.status(this.reboot);
                if (has("pen", "touch_reboot")) pen.status(tr("펜 설정을 저장했습니다. 터치 설정을 적용하려면 소프트 재부팅하세요."));
                Row boost = part("penboost", tr(PEN_BOOST_TITLE), tr(PEN_BOOST_HELP), "pen", "boost", "penboost");
                if (boost.on && !has("pen", "Pen ready")) boost.status(this.reboot);
                Row apps = open("pen_apps", tr("펜 저지연을 적용할 앱"), chosen.isEmpty() ? tr("먼저 앱을 선택하세요.") : chosen, "input");
                if (has("pen", "stale")) apps.status(tr("ColorOS가 터치 설정을 새로 받았습니다. 앱을 다시 저장하세요."));
                group(text.apply(R.string.pad_title));
                open("pad", R.string.pad_title, text.apply(R.string.pad_help), "input");
            }
            case "performance" -> {
                title = text.apply(R.string.performance);
                group(text.apply(R.string.background_title));
                String missing = DeviceOptions.backgroundState(Set.copyOf(states.getOrDefault("keep", "").lines().toList()));
                BACKGROUND.forEach((name, label) -> {
                    String[] lines = text.apply(label).split("\n", 2);
                    Row row = part(name, lines[0], lines.length > 1 ? lines[1] : "", "keep", "on " + name, "keepset " + name);
                    if (label == R.string.background_push) describe(row, R.string.background_title, 0);
                    if (row.on) row.status(missing);
                });
                group(tr("Spectrum에서 설정"));
                open("gpu", tr("GPU 최소 클럭 · 프레임 간 절전"), tr("GPU의 최소 동작 클럭과 절전을 정합니다."), "performance");
                open("wifi", R.string.wifi_title, text.apply(R.string.wifi_help), "performance");
            }
            case "system" -> {
                title = text.apply(R.string.system);
                link("hideroot", R.string.hide_root_title);
                toggle("ota", R.string.ota_title, "otaset").reopen = true;
                Row entry = toggle("entry", R.string.entry_title, "entryset");
                if (entry.on) entry.confirm = tr("끄면 설정 앱에서 이 페이지가 사라집니다. 다시 켜려면 Spectrum 앱의 ‘시스템’ 탭을 여세요.");
                Row unlock = open("wifi_unlock", R.string.wifi_unlock_title, text.apply(R.string.wifi_unlock_help), "system");
                describe(unlock, R.string.wifi_unlock_title, 0);
            }
            default -> throw new IllegalArgumentException("Unknown page");
        }
    }

    private Row add(String type, String key, String title) {
        Row row = new Row(type, key, title);
        rows.add(row);
        return row;
    }

    private void group(String title) {
        add("group", "group_" + rows.size(), title);
    }

    private void jump(String page, int title, String summary) {
        Row row = add("jump", page, text.apply(title));
        row.summary = summary;
        row.page = page;
    }

    private Row open(String key, int title, String summary, String tab) {
        return open(key, text.apply(title), summary, tab);
    }

    private Row open(String key, String title, String summary, String tab) {
        Row row = add("open", key, title);
        row.summary = summary;
        row.tab = tab;
        return row;
    }

    private Row choice(String key, String title, String command, List<String> values, List<String> labels) {
        Row row = add("choice", key, title);
        row.command = command;
        row.values = values;
        row.labels = labels;
        return row;
    }

    /** A card with one switch, whose report starts with "on" or "off". */
    private Row toggle(String action, int title, String command) {
        Row row = part(action, text.apply(title), "", action, "on", command);
        return describe(row, title, FeatureMeta.help(title));
    }

    /** A switch that is on while the report has a line. */
    private Row part(String key, String title, String summary, String action, String line, String command) {
        Row row = add("switch", key, title);
        row.command = command;
        row.enabled = states.containsKey(action);
        row.on = has(action, line);
        row.summary = summary;
        return row;
    }

    /** The app's help, yellow line and details for the card of the same name. */
    private Row describe(Row row, int label, int help) {
        if (help != 0) row.summary = text.apply(help);
        int warn = FeatureMeta.caution(label);
        if (warn != 0) row.warn = text.apply(warn);
        row.info = text.apply(FeatureMeta.details(label));
        return row;
    }

    private void link(String action, int title) {
        Row row = toggle(action, title, action + "set");
        if (row.on && !has(action, RootActions.ready(action))) row.status(this.reboot);
    }

    private Row google(String key) {
        return google(key, googleTitle(key), googleHelp(key));
    }

    private Row google(String key, String title, String help) {
        Row row = add("switch", key.substring(GoogleSettings.PREFIX.length()), title);
        String report = states.getOrDefault("google", "");
        Map<String, String> raw = GoogleSettings.parseGetprop(report);
        row.command = key;
        row.enabled = raw.containsKey(key);
        row.on = GoogleSettings.value(key, raw.get(key)) == 1;
        row.summary = help;
        GoogleSettings.Status working = GoogleSettings.status(key, report, raw);
        if (!working.running()) row.status(working.text());
        return row;
    }

    private boolean has(String action, String line) {
        return DeviceOptions.hasLine(states.get(action), line);
    }

    private String first(String action, String missing) {
        return states.getOrDefault(action, missing).lines().findFirst().orElse(missing);
    }
}
