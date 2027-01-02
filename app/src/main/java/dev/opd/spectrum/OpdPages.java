package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;
import static dev.opd.spectrum.OpdSetting.*;

import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.List;

/** Builds the four OpdCTS pages: home, tools, protection and advanced settings. */
final class OpdPages {
    private final OpdPanel panel;
    private final HostActivity activity;
    private final OpdStyle style;

    OpdPages(OpdPanel panel) {
        this.panel = panel;
        this.activity = panel.activity;
        this.style = panel.style;
    }

    void build() {
        home();
        tools();
        guard();
        advanced();
    }

    private void home() {
        LinearLayout home = panel.page(R.id.opdPage, R.string.opd_home);
        LinearLayout state = style.section(home, tr("권한 및 원복"));
        panel.access = style.new Status(state, R.drawable.opd_shield, tr("루트 권한"), tr("루트 권한으로 설정을 변경합니다."),
                () -> activity.findViewById(R.id.check).performClick());
        panel.restore = style.restoreRow(state, tr("변경한 설정"),
                tr("처음 바꾸기 전 값을 이 기기에 보관합니다. Spectrum의 설정 백업과 모두 끄기에는 포함되지 않습니다."), panel::restore);

        LinearLayout license = style.section(home, tr("라이선스"));
        style.appRow(license, R.drawable.opd_icon, "OpdCTS", tr("기반 버전 %s · GPL-3.0-only", OpdPanel.BASE_VERSION));
        style.action(license, tr("라이선스 전문"), null, () -> new Popup(activity, style, "OpdCTS").note("GPL-3.0-only")
                .text(OpenSource.reflow(SettingsPanel.asset(activity, "licenses/GPL-3.0.txt")))
                .primary(tr("닫기"), () -> {}).show());
        style.action(license, tr("소스 코드"), null, () -> SettingsPanel.browse(activity, "https://github.com/JngVedere/OPD2515_CST"));

        LinearLayout about = style.section(home, tr("OPDCTS란?"));
        style.note(about, tr("OpdCTS는 같은 개발자가 만든 비루팅 앱입니다."), false);
        style.note(about, tr("OpdCTS를 쓰던 분이 Spectrum에서도 익숙한 화면으로 같은 기능을 쓸 수 있도록 원본의 기능을 같은 UI로 옮겨 왔습니다."), false);
    }

    private void tools() {
        LinearLayout tools = panel.page(R.id.opdToolsPage, R.string.opd_tools);
        LinearLayout display = style.section(tools, tr("디스플레이"));
        panel.opdLinkRow(display, OpdLink.REDUCE_BRIGHT);
        LinearLayout reading = style.option(display);
        panel.switchIn(reading, READING);
        panel.rateChoice(display);
        LinearLayout anim = style.fold(display, tr("애니메이션 배율"), tr("1×가 기본 속도입니다. 값이 작을수록 빠릅니다."), false);
        for (OpdSetting key : List.of(WINDOW, TRANSITION, DURATION))
            panel.choice(anim, key, OpdSetting.SCALES, tr("1×가 기본 속도입니다. 값이 작을수록 빠릅니다."), false);
        panel.switchRow(display, ROTATE, false);

        LinearLayout bar = style.section(tools, tr("상단 알림창"));
        style.action(bar, tr("빠른 설정 타일 · 홈 위젯 안내"), null, this::tiles);
        panel.opdLinkRow(bar, OpdLink.FLASH_NOTIFICATIONS);
        panel.opdLinkRow(bar, OpdLink.TUNER);

        LinearLayout device = style.section(tools, tr("기기 설정"));
        panel.nameAction = style.action(device, tr("기기 이름 변경"),
                tr("온라인 인증 없이 바꿉니다. 블루투스와 핫스팟 이름도 함께 바뀝니다."), panel::rename);
        panel.linkRow(device, tr("개발자 옵션"), new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).setPackage("com.android.settings"));
        LinearLayout opt = panel.switchRow(device, SYSTEM_OPT, false);
        style.note(opt, tr("개발자 옵션의 ‘Disable system optimization’은 원래 영어에서만 보입니다. 켜면 한국어에서도 보입니다."), true);
        panel.linkRow(device, tr("언어 설정"), new Intent(Settings.ACTION_LOCALE_SETTINGS).setPackage("com.android.settings"));
        panel.linkRow(device, tr("접근성"), new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).setPackage("com.android.settings"));
        panel.linkRow(device, tr("기기 정보"), new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).setPackage("com.android.settings"));
        panel.linkRow(device, tr("음성 입력"), new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).setPackage("com.android.settings"));

        LinearLayout experimental = style.section(tools, tr("실험적 기능"));
        LinearLayout scale = style.fold(experimental, activity.getString(R.string.opd_scale), tr("앱마다 그리는 해상도를 낮춰 그래픽 부담을 줄입니다."), false);
        panel.resolution = new OpdScalePicker(activity, panel.root, panel.originals, style, scale);
    }

    private void guard() {
        LinearLayout guard = panel.page(R.id.opdGuardPage, R.string.opd_guard);
        LinearLayout privacy = style.section(guard, tr("개인정보"));
        panel.linkRow(privacy, tr("광고 추적"), new Intent("oplus.intent.action.settings.OAID_MAIN").setPackage("com.android.settings"));
        LinearLayout permissions = style.section(guard, tr("권한 설정"));
        panel.linkRow(permissions, tr("다른 앱 위에 표시"), new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        panel.linkRow(permissions, tr("기기 및 앱 알림"), new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        panel.linkRow(permissions, tr("숨겨진 보안 설정 열기"), new Intent(Settings.ACTION_SECURITY_SETTINGS));
        panel.linkRow(permissions, tr("보안"), new Intent(Settings.ACTION_SECURITY_SETTINGS).setPackage("com.android.settings"));
        LinearLayout apps = style.section(guard, tr("앱 관리"));
        panel.opdLinkRow(apps, OpdLink.APP_BATTERY_USAGE);
        panel.linkRow(apps, tr("앱 관리"), new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS).setPackage("com.android.settings"));
        panel.linkRow(apps, tr("기본 앱"), new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).setPackage("com.android.settings"));
    }

    private void advanced() {
        LinearLayout advanced = panel.page(R.id.opdAdvancedPage, R.string.opd_advanced);
        LinearLayout search = style.section(advanced, tr("검색"));
        style.action(search, tr("OpdCTS 옵션 검색"), null, () -> OptionSearch.open(activity));
        LinearLayout detailed = style.section(advanced, tr("ColorOS 17 상세 설정"));

        LinearLayout layout = style.fold(detailed, tr("레이아웃 · 창 관리"), tr("자유형 창 · 멀티 윈도우 · 플로팅 창"), true);
        style.warning(layout, tr("일부 앱은 화면이 깨질 수 있습니다. 문제가 생기면 OpdCTS에서 변경 전 값으로 복원하세요."));
        for (OpdSetting key : List.of(FREEFORM, RESIZE, MULTI, EXTERNAL, SPLIT, SHRINK))
            panel.switchRow(layout, key, key == EXTERNAL);
        links(layout, List.of(OpdLink.SPLIT_SCREEN, OpdLink.VIEW_DRAG, OpdLink.SPECIAL_FEATURE));

        LinearLayout launcher = style.fold(detailed, tr("홈 화면 · 런처 · 태스크바"), tr("최근 앱 메모리 정보 · 위젯 여백 · 작업 표시줄 버튼"), true);
        style.warning(launcher, tr("ColorOS 버전에 따라 값이 저장되어도 적용되지 않을 수 있습니다.")).setTextColor(style.secondary);
        panel.choice(launcher, STARTUP, List.of("0", "1", "null"), "", false);
        for (OpdSetting key : List.of(RAM, BLUR, ADD, WIDGET, TASKBAR)) panel.switchRow(launcher, key, false);
        style.note(launcher, tr("아래 버튼은 작업 표시줄이 켜져 있어야 보입니다."), false);
        for (OpdSetting key : List.of(ALL_APPS, FILES, SEARCH, BREENO, DOCK)) panel.switchRow(launcher, key, false);
        links(launcher, List.of(OpdLink.LOCK_SETTING));

        LinearLayout display = style.fold(detailed, tr("디스플레이 · 다크모드 · 블러 · 색감"), tr("화이트 포인트 · 다크모드 휘도 · 주사율"), true);
        LinearLayout white = style.option(display);
        panel.switchIn(white, WHITE);
        panel.sliderIn(white);
        panel.choice(display, DARK_BACK, List.of("0.0", "8.0", "15.0", "20.0"), "", false);
        panel.choice(display, DARK_TEXT, List.of("100.0", "88.0", "80.0"), "", false);
        for (OpdSetting key : List.of(MATERIAL, STROKE, ANIM_BLUR, PULSE)) panel.switchRow(display, key, false);
        panel.switchRow(display, DOLBY, true);
        LinearLayout hz = panel.switchRow(display, HZ60, false);
        style.note(hz, tr("켜면 앱별 주사율과 최대 주사율 설정이 적용되지 않을 수 있습니다."), false);
        panel.switchRow(display, OTI, false);
        links(display, List.of(OpdLink.DARK_MODE, OpdLink.EXTREME_REFRESH, OpdLink.MOTION_SICKNESS, OpdLink.SMART_AUTO_ROTATE,
                OpdLink.COLOR_MODE, OpdLink.COLOR_CONTRAST, OpdLink.ADAPTIVE_BRIGHTNESS));

        LinearLayout gesture = style.fold(detailed, tr("제스처 · 상태바 · 알림 · 사이드바"), tr("예측 뒤로가기 · 네트워크 속도 · 제어센터 분리 · 맨 위로 스크롤"), true);
        for (OpdSetting key : List.of(BACK, SPLIT_QS)) panel.switchRow(gesture, key, false);
        panel.switchRow(gesture, ICON_COLOR, true);
        for (OpdSetting key : List.of(HIDE_BAR, EDGE, REPLY, BARRAGE, FLUID, SPEED)) panel.switchRow(gesture, key, false);
        LinearLayout top = panel.switchRow(gesture, TO_TOP, false);
        style.note(top, tr("한 번 재부팅해야 적용됩니다."), false);
        links(gesture, List.of(OpdLink.ONE_HAND_OPLUS, OpdLink.ONE_HAND_AOSP, OpdLink.NAVIGATION_BAR, OpdLink.GESTURE_NAVIGATION,
                OpdLink.TOUCHPAD_TUTORIAL));

        LinearLayout battery = style.fold(detailed, tr("배터리 · 충전 · 오디오 · 프라이버시"), tr("충전 상한 · 오디오 · 추천/스캔"), true);
        panel.choice(battery, CHARGE, List.of("80", "85", "90", "95", "100"), "", false);
        for (OpdSetting key : List.of(COOL, POWER, APP_VOLUME, VOLUME_KEY, RECOMMEND)) panel.switchRow(battery, key, false);
        if (!Features.shows("installscan")) panel.switchRow(battery, PRESCAN, false);
        panel.switchRow(battery, UPLOAD, false);
        panel.switchRow(battery, AD, false);
        links(battery, List.of(OpdLink.BATTERY_SAVER, OpdLink.DISABLED_APPS, OpdLink.HYPER_MODE, OpdLink.POWER_MENU,
                OpdLink.DOUBLE_EARPHONE, OpdLink.AUDIO_SHARING, OpdLink.HOLO_AUDIO, OpdLink.OREALITY));
    }

    private void tiles() {
        String title = tr("빠른 설정 타일 · 홈 위젯 안내");
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        style.note(list, tr("빠른 설정을 내린 뒤 편집(연필) 화면의 ‘더 많은 타일’에서도 추가할 수 있습니다."), false);
        LinearLayout card = style.dialogCard(list);
        tile(card, OpdBarTile.class, tr("제스처 바를 길게 눌러 여는 서클 투 서치를 켜고 끕니다."));
        tile(card, OpdLaunchTile.Search.class, tr("서클 투 서치를 엽니다. 잠겨 있으면 잠금을 푼 뒤 열립니다."));
        tile(card, OpdLaunchTile.Assistant.class, tr("Gemini를 엽니다. 잠겨 있으면 잠금을 푼 뒤 열립니다."));
        tile(card, OpdDimTile.class, tr("화면을 가장 낮은 밝기보다 더 어둡게 합니다."));
        tile(card, OpdKeepAwakeTile.class, tr("켜 두면 화면이 자동으로 꺼지지 않습니다."));
        tile(card, OpdReadingTile.class, tr("화면을 흑백으로 바꿉니다."));
        style.subHeading(list, tr("홈 화면 위젯"));
        style.note(list, tr("홈 화면을 길게 눌러 ‘위젯’에서 Spectrum을 고르세요."), false);
        LinearLayout widgets = style.dialogCard(list);
        style.textRow(widgets, activity.getString(R.string.opd_widget_label) + " 3×1", activity.getString(R.string.opd_widget_desc));
        style.textRow(widgets, activity.getString(R.string.opd_widget_4x2_label), activity.getString(R.string.opd_widget_desc));
        new Popup(activity, style, title).view(list).primary(tr("닫기"), () -> {}).show();
    }

    private void tile(LinearLayout card, Class<?> service, String description) {
        ComponentName component = new ComponentName(activity, service);
        ServiceInfo info;
        try {
            info = activity.getPackageManager().getServiceInfo(component, 0);
        } catch (PackageManager.NameNotFoundException missing) {
            return;
        }
        String name = activity.getString(info.labelRes);
        style.tileRow(card, info.icon, name, description, () -> addTile(component, name, info.icon));
    }

    private void addTile(ComponentName component, String label, int icon) {
        StatusBarManager manager = activity.getSystemService(StatusBarManager.class);
        manager.requestAddTileService(component, label, Icon.createWithResource(activity, icon), activity.getMainExecutor(), result -> {
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                Toast.makeText(activity, tr("이미 추가된 타일입니다."), Toast.LENGTH_SHORT).show();
            else if (result >= 1000)
                Toast.makeText(activity, tr("타일을 추가할 수 없습니다. 빠른 설정 편집 화면에서 추가하세요."), Toast.LENGTH_LONG).show();
        });
    }

    private void links(LinearLayout fold, List<OpdLink> links) {
        if (links.stream().noneMatch(panel::canOpen)) return;
        style.subHeading(fold, tr("바로가기"));
        for (OpdLink link : links) panel.opdLinkRow(fold, link);
    }
}
