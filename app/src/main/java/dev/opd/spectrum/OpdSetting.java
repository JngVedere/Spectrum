package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.io.IOException;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Only these Settings rows and numeric values can reach the privileged command. */
enum OpdSetting {
    DIM("secure", "reduce_bright_colors_activated", "딥 다크 모드", "0"),
    /** ColorOS turns 0 to 100 into a strength of 25 to 90; without a value it uses 50, which is 39 here. */
    LEVEL("secure", "reduce_bright_colors_level", "딥 다크 강도", "39"),
    /** Android's color correction. Reading mode is its grayscale, see {@link #reading}; COLOR is the kind of correction and has no control. */
    READING("secure", "accessibility_display_daltonizer_enabled", "독서 모드 (흑백)", "0"),
    COLOR("secure", "accessibility_display_daltonizer", "색 보정 종류", "12"),
    ROTATE("secure", "show_rotation_suggestions", "회전 잠금 중 회전 제안", "1"),
    WINDOW("global", "window_animation_scale", "창 애니메이션", "1.0"),
    TRANSITION("global", "transition_animation_scale", "화면 전환 애니메이션", "1.0"),
    DURATION("global", "animator_duration_scale", "애니메이터 길이", "1.0"),
    RAM("secure", "allow_memory_info_display", "최근 앱에 메모리 정보 표시", "0"),
    BLUR("secure", "is_desktop_wallpaper_blur_enable", "홈 화면 배경 흐리게", "0"),
    ADD("global", "is_add_app_to_workspace_for_drawer_mode", "서랍 모드에서 새 앱을 홈 화면에 추가", "0"),
    WIDGET("global", "launcher_support_card_no_padding", "위젯 여백 제거 허용", "1"),
    FILES("system", "enable_launcher_tools_filemanager_entry", "작업 표시줄에 파일 관리자 표시", "0"),
    SEARCH("system", "enable_launcher_tools_globalsearch_entry", "작업 표시줄에 전역 검색 표시", "1"),
    FREEFORM("global", "enable_freeform_support", "자유형 창 지원", "0"),
    RESIZE("global", "force_resizable_activities", "모든 앱의 창 크기 조절 허용", "0"),
    MULTI("global", "enable_non_resizable_multi_window", "크기 조절 미지원 앱도 멀티 윈도우 허용", "0"),
    SHRINK("system", "setting_zoomwindow_game_shrink", "게임 중 플로팅 창 자동 축소", "0"),
    /** Changed by the widget, so it has no control here. "원복" gives it back. */
    RATE("secure", OpdRefreshRate.KEY, "최대 주사율", "0");

    final String table, key, title, fallback;
    private static final String GRAY = "0";
    static final List<String> SCALES = List.of("0", "0.5", "1.0", "1.5", "2.0");

    OpdSetting(String table, String key, String title, String fallback) {
        this.table = table;
        this.key = key;
        this.title = title;
        this.fallback = fallback;
    }

    boolean scale() { return fallback.equals("1.0"); }

    boolean valid(String value) {
        if (this == LEVEL) return value.matches("null|[0-9]{1,2}|100");
        if (this == COLOR) return value.matches("null|-1|0|1[123]"); // Another kind is left alone.
        if (this == RATE) return OpdRefreshRate.validMode(value);
        return value.equals("null") || (scale() ? value.matches("[0-9]{1,2}(\\.[0-9]{1,8})?") && Double.parseDouble(value) <= 20
                : value.equals("0") || value.equals("1"));
    }

    String label(String value) {
        if (value.equals("null")) return tr("시스템 기본값");
        if (this == LEVEL) return value + "%";
        if (this == RATE) return OpdRefreshRate.label(OpdRefreshRate.hzForMode(value));
        return scale() ? value + "×" : value.equals("1") ? tr("켜짐") : tr("꺼짐");
    }

    static boolean gray(Map<OpdSetting, String> values) {
        return "1".equals(values.get(READING)) && GRAY.equals(values.get(COLOR));
    }

    /** What to write for reading mode, in order: the screen never shows a correction nobody chose. {@code saved} is from before it was on. */
    static Map<OpdSetting, String> reading(boolean on, Map<OpdSetting, String> saved) {
        Map<OpdSetting, String> target = new LinkedHashMap<>();
        if (on) {
            target.put(COLOR, GRAY);
            target.put(READING, "1");
        } else if (!saved.containsKey(COLOR) || !saved.containsKey(READING) || gray(saved)) target.put(READING, "0"); // It was on already.
        else if (saved.get(READING).equals("1")) { // Back to the user's own correction.
            target.put(COLOR, saved.get(COLOR));
            target.put(READING, "1");
        } else {
            target.put(READING, saved.get(READING));
            target.put(COLOR, saved.get(COLOR));
        }
        return target;
    }

    static Map<OpdSetting, String> parse(List<OpdSetting> keys, String report) throws IOException {
        String[] lines = report.split("\n", -1);
        Map<OpdSetting, String> values = new EnumMap<>(OpdSetting.class);
        if (lines.length != keys.size() + 1 || !lines[keys.size()].equals("end")) throw new IOException(tr("설정값을 확인하지 못했습니다."));
        for (int i = 0; i < keys.size(); i++) {
            OpdSetting key = keys.get(i);
            if (key.valid(lines[i])) values.put(key, lines[i]);
        }
        return values;
    }
}
