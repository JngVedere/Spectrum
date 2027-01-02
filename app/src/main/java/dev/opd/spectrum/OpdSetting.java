package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.io.IOException;
import java.util.ArrayList;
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
    EXTERNAL("global", "force_desktop_mode_on_external_displays", "외부 모니터 강제 데스크톱 모드", "0"),
    SPLIT("secure", "allow_resizeable_screen", "ColorOS 분할/자유형 창 리사이즈 허용", "1"),
    STARTUP("secure", "setting_app_startup_anim_speed", "앱 실행 애니메이션 속도", "null"),
    TASKBAR("system", "enable_launcher_taskbar", "하단 작업 표시줄 활성화", "1"),
    ALL_APPS("system", "enable_launcher_tools_allapps_entry", "작업 표시줄: 전체 앱 서랍 버튼", "0"),
    BREENO("system", "enable_launcher_tools_breeno_entry", "작업 표시줄: Breeno 버튼", "0"),
    DOCK("system", "enable_launcher_expand_area", "독 확장 영역", "0"),
    WHITE("global", "oplus_customize_reduce_white_point_key", "ColorOS 하드웨어 화이트 포인트 감소", "0"),
    WHITE_LEVEL("global", "oplus_customize_reduce_white_point_leval", "하드웨어 화이트 포인트 강도", "0.30"),
    DARK_BACK("global", "DarkMode_BackgroundMaxL", "다크모드 배경 최대 휘도", "null"),
    DARK_TEXT("global", "DarkMode_ForegroundMinL", "다크모드 텍스트 최소 휘도", "null"),
    MATERIAL("system", "system_material_blur_enable", "유리 질감 머티리얼 블러", "1"),
    STROKE("system", "system_material_stroke_enable", "유리 카드 테두리 스트로크", "1"),
    ANIM_BLUR("system", "animationBlurrySwitch", "화면 전환 애니메이션 블러", "1"),
    PULSE("secure", "display_single_pulse_eyeprotection_switch", "싱글 펄스 눈 보호 디밍", "1"),
    DOLBY("secure", "oplus_customize_dolby_enhance_brightness", "돌비/HDR 밝기 부스트", "0"),
    HZ60("secure", "sys_force_60Hz", "강제 60Hz 고정", "0"),
    OTI("secure", "settings_shutdown_adfr_oti", "ADFR 가변 주사율 OTI 비활성화", "0"),
    BACK("secure", "oplus_third_part_apps_predictive_back", "서드파티 앱 예측 뒤로가기", "0"),
    SPLIT_QS("system", "separate_noti_and_qs_enable", "알림창 · 제어센터 분리형", "false"),
    ICON_COLOR("system", "oplus_smallicon_use_app_icon", "알림 아이콘 앱 원본 색상 표시", "0"),
    HIDE_BAR("secure", "hide_gesture_bar_enable", "하단 제스처 바 숨김", "0"),
    EDGE("secure", "oplus_gesture_region_reduce_enable", "가장자리 제스처 오터치 폭 축소", "0"),
    REPLY("secure", "small_reply_settings", "알림 빠른 답장 플로팅 창", "0"),
    BARRAGE("secure", "barrage_switch", "전체화면 탄막 알림", "0"),
    FLUID("global", "media_fluid_disable_anim", "유체 클라우드 애니메이션 끄기", "0"),
    SPEED("system", "show_network_speed", "상태바 실시간 네트워크 속도", "1"),
    TO_TOP("system", "oplus_customize_double_click_to_top_effect", "상단바 터치 맨 위로 스크롤 활성화", "0"),
    CHARGE("system", "regular_charge_protection_open_power_level", "충전 상한선 보호 기준", "null"),
    COOL("system", "oplus_battery_cool_charge", "저발열 충전", "0"),
    POWER("global", "power_adaptive_mode", "적응형 전력 모드", "0"),
    APP_VOLUME("system", "multi_app_volume_switch", "앱별 개별 볼륨 조절", "1"),
    VOLUME_KEY("system", "volume_key_adaptive", "화면 회전에 따른 볼륨키 반전", "1"),
    RECOMMEND("secure", "settings_personalize_recommendations", "설정 내 맞춤형 추천", "1"),
    PRESCAN("global", "oplus_customize_apk_prescan_switch", "APK 설치 사전 스캔", "0"),
    UPLOAD("global", "upload_apk_enable", "미지 APK 서버 업로드", "1"),
    AD("secure", "ad_defender_switch", "광고 방어 스위치", "0"),
    SYSTEM_OPT("secure", "system_opt_enable", "시스템 최적화 비활성화 항목 표시", "0"),
    /** ColorOS keeps the name in four places; they change together. */
    NAME("global", "revise_device_name", "기기 이름", "null"),
    NAME_GLOBAL("global", "device_name", "기기 이름 (시스템)", "null"),
    NAME_BLUETOOTH("secure", "bluetooth_name", "블루투스 이름", "null"),
    NAME_TETHER("secure", "device_tether_name", "핫스팟 이름", "null"),
    /** Written through {@link OpdStore#setRefreshRate}, here and by the widget. */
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

    boolean scale() { return this == WINDOW || this == TRANSITION || this == DURATION; }

    boolean isName() { return owner() == NAME; }

    /** ColorOS saves this one switch as true or false. */
    String on() { return this == SPLIT_QS ? "true" : "1"; }

    String off() { return this == SPLIT_QS ? "false" : "0"; }

    /** Settings changed together are restored together. */
    OpdSetting owner() {
        if (this == COLOR) return READING;
        if (this == NAME_GLOBAL || this == NAME_BLUETOOTH || this == NAME_TETHER) return NAME;
        return this;
    }

    static List<OpdSetting> parts(OpdSetting owner) {
        List<OpdSetting> parts = new ArrayList<>();
        for (OpdSetting key : values()) if (key.owner() == owner) parts.add(key);
        return parts;
    }

    boolean valid(String value) {
        if (value == null) return false;
        if (value.equals("null")) return true;
        if (this == LEVEL) return value.matches("[0-9]{1,2}|100");
        if (this == COLOR) return value.matches("-1|0|1[123]"); // Another kind is left alone.
        if (this == RATE) return OpdRefreshRate.validMode(value);
        if (this == SPLIT_QS) return value.equals(on()) || value.equals(off());
        if (this == STARTUP) return value.matches("[0-9]");
        if (this == CHARGE) return value.matches("[0-9]{1,2}|100");
        if (this == WHITE_LEVEL) return value.matches("0(\\.[0-9]{1,8})?|1(\\.0{1,8})?");
        if (this == DARK_BACK || this == DARK_TEXT) return value.matches("[0-9]{1,3}(\\.[0-9]{1,8})?") && Double.parseDouble(value) <= 100;
        if (isName()) return validName(value);
        if (scale()) return value.matches("[0-9]{1,2}(\\.[0-9]{1,8})?") && Double.parseDouble(value) <= 20;
        return value.equals(on()) || value.equals(off());
    }

    static boolean validName(String value) {
        if (value == null || value.isEmpty() || value.length() > 64 || value.startsWith("-")) return false;
        if (Character.isWhitespace(value.charAt(0)) || Character.isSpaceChar(value.charAt(0))
                || Character.isWhitespace(value.charAt(value.length() - 1)) || Character.isSpaceChar(value.charAt(value.length() - 1))) return false;
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return false;
        return true;
    }

    String label(String value) {
        if (value == null) return tr("미확인");
        if (value.equals("null")) return tr("시스템 기본값");
        if (this == LEVEL) return value + "%";
        if (this == WHITE_LEVEL) return Math.round(Float.parseFloat(value) * 100) + "%";
        if (this == CHARGE) return value + "%";
        if (this == RATE) return OpdRefreshRate.label(OpdRefreshRate.hzForMode(value));
        if (this == STARTUP) return value.equals("0") ? tr("빠름") : value.equals("1") ? tr("부드러움") : value;
        if (this == DARK_BACK || this == DARK_TEXT) return value;
        if (isName()) return value;
        if (scale()) return value + "×";
        return value.equals(on()) ? tr("켜짐") : tr("꺼짐");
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

    /** Parses the three tables printed by {@code opdall}; settings not listed are null. */
    static Map<OpdSetting, String> parseAll(String report) throws IOException {
        String[] lines = report.split("\n", -1);
        if (lines.length == 0 || !lines[lines.length - 1].equals("end")) throw new IOException(tr("설정값을 확인하지 못했습니다."));
        Map<OpdSetting, String> values = new EnumMap<>(OpdSetting.class);
        for (OpdSetting key : values()) values.put(key, "null");
        String table = null;
        for (int i = 0; i < lines.length - 1; i++) {
            String line = lines[i];
            if (line.startsWith("= ")) {
                table = line.substring(2);
                continue;
            }
            int at = line.indexOf('=');
            if (at < 0 || table == null) continue;
            String name = line.substring(0, at), value = line.substring(at + 1);
            for (OpdSetting key : values()) {
                if (!key.table.equals(table) || !key.key.equals(name)) continue;
                if (key.valid(value)) values.put(key, value); else values.remove(key);
                break;
            }
        }
        return values;
    }
}
