package dev.opd.spectrum;

import android.content.ComponentName;
import android.content.Intent;

/** Hidden pages of ColorOS 17, with the classes the original OpdCTS app opens. */
enum OpdLink {
    SPLIT_SCREEN("분할 화면 상세 설정", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$SplitScreenSettingActivity", false),
    VIEW_DRAG("드래그 앤 드롭(멀티창) 설정", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$OplusViewDrageSettingsActivity", false),
    SPECIAL_FEATURE("특수 기능 (플로팅 창·사이드바·분할)", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$SpecialFeatureActivity", false),
    LOCK_SETTING("최근 앱 스타일 · 잠금 앱 관리", "com.android.launcher", "com.oplus.quickstep.locksetting.ui.LockSettingActivity", false),
    DARK_MODE("다크모드 상세 설정", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$DarkModeSettingsActivity", false),
    EXTREME_REFRESH("초고주사율 / 극한 주사율 설정", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$ExtremeRefreshSettingsActivity", true),
    MOTION_SICKNESS("멀미 방지 (모션 큐)", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$MotionSicknessReliefSettingActivity", false),
    SMART_AUTO_ROTATE("얼굴 인식 자동 회전", "com.android.settings", "com.android.settings.Settings$SmartAutoRotateSettingsActivity", false),
    COLOR_MODE("AOSP 색상 모드", "com.android.settings", "com.android.settings.Settings$ColorModeActivity", true),
    COLOR_CONTRAST("색상 대비", "com.android.settings", "com.android.settings.Settings$ColorContrastActivity", false),
    ADAPTIVE_BRIGHTNESS("자동 밝기 설정", "com.android.settings", "com.android.settings.Settings$AdaptiveBrightnessActivity", true),
    ONE_HAND_OPLUS("ColorOS 한 손 모드", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$OneHandedActivity", true),
    ONE_HAND_AOSP("AOSP 한 손 모드", "com.android.settings", "com.android.settings.Settings$OneHandedSettingsActivity", true),
    NAVIGATION_BAR("시스템 내비게이션 상세", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$NavigationBarSettingsActivity", false),
    GESTURE_NAVIGATION("AOSP 제스처 탐색 설정", "com.android.settings", "com.android.settings.Settings$GestureNavigationSettingsActivity", false),
    TOUCHPAD_TUTORIAL("터치패드 제스처 튜토리얼", "com.android.systemui", "com.android.systemui.touchpad.tutorial.ui.view.TouchpadTutorialActivity", true),
    BATTERY_SAVER("배터리 · 전력 소비 관리", "com.android.settings", "com.android.settings.Settings$BatterySaverSettingsActivity", false),
    DISABLED_APPS("비활성화된 앱 관리", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$DisabledAppManagerActivity", false),
    HYPER_MODE("하이퍼 모드 설정", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$HyperModeSettingsActivity", true),
    POWER_MENU("전원 메뉴 설정", "com.android.settings", "com.android.settings.Settings$PowerMenuSettingsActivity", false),
    DOUBLE_EARPHONE("듀얼 블루투스 이어폰", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$DoubleEarphoneActivity", false),
    AUDIO_SHARING("Bluetooth LE Audio 공유", "com.android.settings", "com.android.settings.connecteddevice.audiosharing.AudioSharingActivity", true),
    HOLO_AUDIO("Holo Audio 공간 음향", "com.android.settings", "com.oplus.settings.OplusSettingsActivity$HoloAudioMainActivity", true),
    OREALITY("OReality 음향 효과", "com.android.settings", "com.android.settings.OrealityToSoundEffectsActivity", false),
    APP_BATTERY_USAGE("앱 배터리 사용량", "com.android.settings", "com.android.settings.Settings$AppBatteryUsageActivity", false),
    FLASH_NOTIFICATIONS("플래시 알림", "com.android.settings", "com.android.settings.Settings$FlashNotificationsActivity", false),
    TUNER("시스템 UI 튜너", "com.android.systemui", "com.android.systemui.DemoMode", false),
    REDUCE_BRIGHT("화면 더 어둡게", "com.android.settings", "com.android.settings.Settings$ReduceBrightColorsSettingsActivity", false);

    static final String WARNING = "⚠ 오포 패드 미니에서 정상적으로 동작하지 않을 수 있습니다.";

    final String title, pkg, cls;
    final boolean risky;

    OpdLink(String title, String pkg, String cls, boolean risky) {
        this.title = title;
        this.pkg = pkg;
        this.cls = cls;
        this.risky = risky;
    }

    ComponentName component() { return new ComponentName(pkg, cls); }

    Intent intent() { return new Intent().setComponent(component()); }
}
