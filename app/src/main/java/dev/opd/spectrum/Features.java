package dev.opd.spectrum;

import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.NetflixPresets;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Every feature, once: on which card, how the settings file saves it and whether Spectrum recommends it. */
final class Features {
    private Features() {}

    /** How the settings file keeps it: the root action a value is added to, its label, the values that action takes and what an unset property means. A choice does nothing while its switch is off. */
    record Saved(String command, String label, Pattern values, String unset, boolean choice) {}

    /** What a row doesn't name, the feature doesn't have. */
    static final class Feature {
        private final String key;
        private final int card;
        private Integer tab;
        private boolean listed;
        private Saved saved;
        private Set<String> perApp;
        private String recommended;

        private Feature(String key, int card) {
            this.key = key;
            this.card = card;
        }

        String key() { return key; }
        int card() { return card; }
        /** Only if it isn't its card's, or null; {@link FeatureMeta#tabOf} answers for every feature. */
        Integer tab() { return tab; }
        boolean isListed() { return listed; }
        /** Null if the settings file leaves it out. */
        Saved saved() { return saved; }
        /** The values of a feature that is set for each app, or null. */
        Set<String> perApp() { return perApp; }
        /** The value Spectrum recommends, or null. */
        String recommended() { return recommended; }

        /** Another tab than its card's; 0 if there is no page for it. */
        private Feature tab(int id) { tab = id; return this; }
        /** Among the overview's other features, because it has no card there. */
        private Feature listed() { listed = true; return this; }
        private Feature saved(String command, String label) { return saved(command, label, "[01]", "0"); }
        private Feature saved(String command, String label, String values, String unset) {
            saved = new Saved(command, label, Pattern.compile(values), unset, false);
            return this;
        }
        private Feature choice(String command, String label, String values, String unset) {
            saved = new Saved(command, label, Pattern.compile(values), unset, true);
            return this;
        }
        private Feature perApp(String... values) { perApp = Set.of(values); return this; }
        private Feature recommended(String value) { recommended = value; return this; }
    }

    private static final String APP = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";
    static final Pattern PACKAGE = Pattern.compile(APP);
    private static final Map<String, Feature> ROWS = new LinkedHashMap<>();
    /** Every feature; the saved ones are in the order they are applied, and the last two restart the home screen. */
    static final Map<String, Feature> ALL = Collections.unmodifiableMap(ROWS);

    private static Feature add(String key, int card) {
        Feature feature = new Feature(key, card);
        if (ROWS.put(key, feature) != null) throw new IllegalStateException(key);
        return feature;
    }

    /** The card a status bar option is on. */
    private static int barCard(String key) {
        return key.equals("speed") ? R.string.speed_title : key.equals("swipe") ? R.string.swipe_title
                : key.startsWith("clock.") ? R.string.clock_title : key.startsWith("battery.") ? R.string.percent_title
                : key.equals("capsule.time") ? R.string.capsule_title
                : key.startsWith("capsule.") ? R.string.capsule_look_title : R.string.icons_title;
    }

    static {
        add("rr", R.string.display_rates).tab(R.id.appsTab).listed().perApp("1", "2", "3", "4");
        add("keep", R.string.background_title).tab(R.id.appsTab).listed().perApp("1");
        add("audio", R.string.audio_title).tab(R.id.appsTab).listed();

        add("google.cts", R.string.cts_title).saved("gset cts", "Circle to Search").recommended("1");
        // tools.sh takes less than GoogleSettings.valid does.
        add("google.hold", R.string.cts_title).choice("gset hold", "길게 누르는 시간", "0|1[5-9]0|[2-9][0-9]0|1000", "0");
        add("google.delay", R.string.cts_title).choice("gset delay", "실행 지연", "0|[1-9]0|[1-4][0-9]0|500", "" + GoogleSettings.DEFAULT_DELAY_MS);
        add("google.area", R.string.cts_title).choice("gset area", "터치 영역", "[0-9]|1[0-6]", "0");
        add("google.cornerassist", R.string.assist_title).saved("gset cornerassist", "하단 모서리 스와이프");
        add("google.hotword", R.string.assist_title).saved("gset hotword", "Hey Google").recommended("1");
        add("google.powerkey", R.string.assist_title).saved("gset powerkey", "전원 버튼 어시스턴트").recommended("1");
        add("google.indicator", R.string.assist_title).saved("gset indicator", "페이지 표시기로 Gemini 열기");
        add("google.guard", R.string.integrations).saved("gset guard", "Google 앱 보호").recommended("1");
        add("google.global", R.string.integrations).saved("gset global", "앱에 글로벌판으로 알리기").recommended("1");
        add("google.homepage", R.string.integrations).saved("gset homepage", "설정 첫 화면에 Google 서비스 표시").recommended("1");
        add("exmenu", R.string.exmenu_title).listed().saved("exmenuset", "글로벌 시스템 설정").recommended("1");
        add("filepicker", R.string.picker_title).listed().saved("pickerset", "Android 파일 선택기").recommended("1");
        add("browser", R.string.browser_title).saved("browserset", "웹 링크를 기본 브라우저로 열기").recommended("1");
        add("market", R.string.market_title).saved("marketset", "앱 링크를 Google Play로 열기").recommended("1");
        add("netflix", R.string.netflix_title).saved("nfset", "Netflix HDR", "0|" + NetflixPresets.ALL.stream().map(NetflixPresets.Preset::id).collect(Collectors.joining("|")), "0");
        add("theme.english", R.string.theme_title).listed().saved("themeset english", "테마 스토어 · 해외 스토어");
        add("theme.region", R.string.theme_title).listed().saved("themeset region", "테마 스토어 · 중국 지역 제한 풀기").recommended("1");
        add("theme.local", R.string.theme_title).listed().saved("themeset local", "테마 스토어 · 서명 없는 테마").recommended("1");
        add("theme.trial", R.string.theme_title).listed().saved("themeset trial", "테마 스토어 · 체험 만료 막기").recommended("1");
        add("theme.update", R.string.theme_title).listed().saved("themeset update", "테마 스토어 · 업데이트 막기").recommended("1");
        add("bt.ssc", R.string.codecs).listed().saved("btset ssc", "SSC 코덱", "[01]", "1");
        add("bt.l2hc", R.string.codecs).listed().saved("btset l2hc", "L2HC 코덱", "[01]", "1");
        add("bt.slots", R.string.codecs).choice("btslots", "SSC·L2HC 위치", CodecSlots.VALUES, CodecSlots.DEFAULT);
        add("earbuds", R.string.earbuds_title).listed().saved("earbudsset", "블루투스 기기 이미지 및 아이콘").recommended("1");
        add("power.app", R.string.power_title).choice("doubleset", "전원 버튼 두 번 누르기 · 앱", APP, null);
        add("power.double", R.string.power_title).saved("doubleset", "전원 버튼 두 번 누르기"); // After the app: picking one switches it on.
        add("power.menu", R.string.power_title).listed().saved("powermenuset", "전원 메뉴에서 소프트 재부팅").recommended("1");
        add("split", R.string.split_title).listed().saved("splitset", "세로 화면 분할 보기 제스처");
        add("backtap", R.string.back_tap_title).listed().saved("backtapset", "뒷면 두 번 두드리기", "0|shot|media|" + APP, BackTap.OFF);
        add("penboost", R.string.pen_title).listed().saved("penboost", "펜 입력 중 CPU/GPU 부스트 (UAH)");
        BarOptions.ALL.forEach((key, option) -> add("bar." + key, barCard(key)).listed()
                .saved("barset " + key, option.name(), option.values().isEmpty() ? "0|[A-N]{1,14}" : String.join("|", option.values().keySet()), "0"));
        add("bg.push", R.string.background_title).listed().saved("keepset push", "백그라운드 · 푸시").recommended("1");
        add("bg.relax", R.string.background_title).listed().saved("keepset relax", "백그라운드 · 메모리 정리 완화").recommended("1");
        add("bg.services", R.string.background_title).listed().saved("keepset services", "백그라운드 · 서비스 유지").recommended("1");
        add("hideroot", R.string.hide_root_title).listed().saved("hiderootset", "루팅 숨기기").recommended("1");
        add("entry", R.string.entry_title).listed().saved("entryset", "설정 앱에 Spectrum 표시").recommended("1");
        add("widgets", R.string.panel_title).saved("panelset", "위젯 모아보기에 앱 위젯").recommended("1");
        add("grid", R.string.grid_title).listed().saved("gridset", "태블릿 홈 화면 레이아웃").recommended("1");
        add("leftpage", R.string.left_page_title).listed().saved("leftset", "홈 화면 왼쪽 페이지", "stock|google|none", "stock");

        add("korean", R.string.korean_title).recommended("1");
        add("wakeword", R.string.assist_title).listed();
        add("ofrc", R.string.ofrc_title).listed();
        add("dock", R.string.dock_title).listed().recommended("0"); // Takes ColorOS's search icon off the taskbar.
        add("capsule", R.string.capsule_title).listed().perApp("1", "2");
        add("pen", R.string.pen_title).listed().perApp("1", "2");
        add("hide", R.string.hide_root_title).perApp("0", "1");
        add("phone", R.string.bt_phone_title).listed();
        add("unlock", R.string.wifi_unlock_title).listed();
        add("font", R.string.font_title);
        add("lhdc", R.string.lhdc);
        add("steps", R.string.key_title);
        add("block", R.string.key_title);
        add("floor", R.string.floor);
        add("ifpc", R.string.ifpc);
        add("wifi", R.string.wifi_title);
        add("ota", R.string.ota_title).recommended("1");
    }

    /** The package a per-app key is about, or null. */
    static String app(String key) {
        int dot = key.indexOf('.');
        // The length also keeps a hostile name from exhausting the regex.
        return dot > 0 && key.length() <= 255 && ALL.containsKey(key.substring(0, dot))
                && ALL.get(key.substring(0, dot)).perApp() != null
                && PACKAGE.matcher(key.substring(dot + 1)).matches() ? key.substring(dot + 1) : null;
    }

    /** rr, pen, keep or hide, or "" when the key isn't about an app. */
    static String kind(String key) {
        return app(key) == null ? "" : key.substring(0, key.indexOf('.'));
    }

    static String feature(String key) {
        return app(key) == null ? key : kind(key);
    }
}
