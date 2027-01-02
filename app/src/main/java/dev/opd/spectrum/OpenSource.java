package dev.opd.spectrum;

import java.util.List;

/** {@code file} is the licence text in the assets, or null for a project that was only read. */
record OpenSource(String name, String use, String license, String url, String file) {
    private static final String GITHUB = "https://github.com/", GPL = "licenses/GPL-3.0.txt", APACHE = "licenses/Apache-2.0.txt",
            CTS = "THIRD_PARTY_LICENSE_COLORCTS.txt";

    /** Code in the app. A build without a part also lacks the text that comes with it. */
    static final List<OpenSource> USED = List.of(
            new OpenSource("Ember", "소프트 재부팅, Google 통합, 주사율, 테마 스토어", "GPL-3.0", GITHUB + "wolfdate25/ember", GPL),
            new OpenSource("Coogle", "Circle to Search, 어시스턴트 제스처", "GPL-3.0", GITHUB + "zopulus/coogle", GPL),
            new OpenSource("ColorCTS", "Circle to Search, 어시스턴트 호출", "MIT", GITHUB + "yunyanyou/ColorCTS", CTS),
            new OpenSource("CodecInjector", "SSC 코덱", "GPL-3.0", GITHUB + "wxxsfxyzm/CodecInjector", "licenses/CodecInjector-GPL-3.0.txt"),
            new OpenSource("HuaweiPods-ColorOS", "Bluetooth 코덱 등록, L2HC 연결", "GPL-3.0", GITHUB + "ByteJuno/HuaweiPods-ColorOS", "licenses/HuaweiPods-ColorOS-GPL-3.0.txt"),
            new OpenSource("l2hc-android-cleanroom", "L2HC 코덱", "MIT", GITHUB + "LostMyMind/l2hc-android-cleanroom", "licenses/L2HC-Android.txt"),
            new OpenSource("l2hc-native", "L2HC 인코더", "MIT", GITHUB + "LostMyMind/l2hc-android-cleanroom", "licenses/L2HC-native.txt"),
            new OpenSource("Opus (CELT)", "SSC 인코더", "BSD-3-Clause", "https://opus-codec.org", "licenses/Opus.txt"),
            new OpenSource("XZ Embedded", "Bluetooth 라이브러리 기호 읽기", "0BSD", "https://tukaani.org/xz/embedded.html", "licenses/XZ-Embedded.txt"),
            new OpenSource("AndroidHiddenApiBypass", "비공개 Android API 호출", "Apache-2.0", GITHUB + "LSPosed/AndroidHiddenApiBypass", APACHE),
            new OpenSource("libxposed API", "Vector 모듈 연결", "Apache-2.0", GITHUB + "libxposed/api", APACHE),
            new OpenSource("Rumblebridge", "Kishi V3 Pro 진동 형식", "MIT", GITHUB + "Mokomis/rumblebridge", "NOTICE-Rumblebridge.txt"),
            new OpenSource("OpdCTS", "OpdCTS 메뉴의 기능과 화면, 앱 아이콘", "GPL-3.0", GITHUB + "JngVedere/OPD2515_CST", GPL));

    /** Read while making it; no code taken. */
    static final List<OpenSource> READ = List.of(
            new OpenSource("Ember 1.0", "ColorOS 16용 원본", "GPL-3.0", GITHUB + "Mokomis/ember", null),
            new OpenSource("Vector", "후킹 환경의 동작", "GPL-3.0", GITHUB + "JingMatrix/Vector", null),
            new OpenSource("CodecInjectorL2HC", "L2HC 구현 비교", "GPL-3.0", GITHUB + "LostMyMind/CodecInjectorL2HC", null),
            new OpenSource("ColorOS Enhance", "ColorOS 17 기능 조사", "MIT", GITHUB + "Howard-Tse/ColorOS-Enhance", null),
            new OpenSource("ColorOS Lab", "권한 방식 비교", "MIT", GITHUB + "thesajidalam/coloroslab", null),
            new OpenSource("OPD2515 Refresh Manager", "주사율 조사", "GPL-3.0", GITHUB + "Mokomis/opd2515-refresh-manager", null),
            new OpenSource("Hz120Switch", "주사율 요청 방식", "라이선스 표시 없음", GITHUB + "Kangmori/Hz120Switch", null),
            new OpenSource("PadDisplay", "외부 디스플레이 제어", "GPL-3.0", GITHUB + "alexhuangblankad/PadDisplay", null),
            new OpenSource("Shizuku API", "권한 방식 비교", "MIT", GITHUB + "RikkaApps/Shizuku-API", null));

    /** The texts break their lines for a wide terminal; joined, they fit any popup. */
    static String reflow(String text) {
        StringBuilder all = new StringBuilder();
        for (String paragraph : text.replace("\r", "").strip().split("\n[ \t]*\n\\s*"))
            all.append(all.length() == 0 ? "" : "\n\n").append(paragraph.strip().replaceAll("\\s*\n\\s*", " "));
        return all.toString();
    }
}
