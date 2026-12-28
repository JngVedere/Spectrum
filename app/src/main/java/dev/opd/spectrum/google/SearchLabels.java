package dev.opd.spectrum.google;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Chinese texts that OPPO's search app gets from its server or keeps in code. */
public final class SearchLabels {
    private SearchLabels() {}

    /** Fixed ending of a long AI Search answer. A shorter replacement would restart the answer's typing animation. */
    public static final String CUT = "尚有更多内容未能完全展示，请进入对应应用内查看。";
    public static final String CUT_KO = " 표시하지 못한 내용이 더 있습니다. 해당 앱에서 확인하세요.";

    /**
     * Result tabs, section titles and engine names (an engine shows as its name + "搜索"), then card management
     * and the list of collected personal data.
     */
    private static final Map<String, String> LABELS = """
            本机=이 기기
            综合=전체
            应用=앱
            应用程序=앱
            本机应用=설치된 앱
            文件=파일
            日历=캘린더
            电话本=연락처
            信息=메시지
            便签=메모
            笔记=노트
            小红书=rednote
            百度=Baidu
            抖音=Douyin
            头条=Toutiao
            搜索:=검색:
            展开更多=더보기
            设置=설정
            小程序=미니 프로그램
            打开=열기
            扫一扫=QR 스캔
            打车出行=택시 호출
            公交出行=대중교통
            已复制=복사됨
            应用建议=앱 제안
            未下载应用推荐=미설치 앱 추천
            在“应用建议”中展示未下载应用=‘앱 제안’에 설치하지 않은 앱도 표시
            应用建议小卡=앱 제안 미니 카드
            在“应用建议”下方展示应用服务=‘앱 제안’ 아래에 앱 서비스 표시
            热搜应用=인기 검색 앱
            精选推荐=추천 콘텐츠
            便捷服务=편의 서비스
            热搜榜单=인기 검색 순위
            多平台热榜管理=플랫폼별 인기 순위 관리
            推荐卡片=추천 카드
            用户基本信息=사용자 기본 정보
            收集时间=수집 기간
            以下时间范围均不含今天的数据=아래 기간에는 오늘 데이터가 포함되지 않습니다
            7天=7일
            使用目的=사용 목적
            使用场景=사용 상황
            收集情况=수집 현황
            信息内容=정보 내용
            账号信息=계정 정보
            姓名=이름
            手机号码=휴대전화 번호
            电子邮箱=이메일
            QQ账号=QQ 계정
            收货地址=배송지
            银行账户=은행 계좌
            虚拟财产及交易信息=가상 자산 및 거래 정보
            用户使用过程信息=서비스 이용 중 수집하는 정보
            搜索词=검색어
            位置信息=위치 정보
            应用下载记录=앱 다운로드 기록
            已安装应用列表=설치된 앱 목록
            剪切板内容=클립보드 내용
            设备属性信息=기기 속성 정보
            其他=기타
            录音=녹음
            账号操作行为=계정 활동
            平台使用信息=플랫폼 이용 정보
            软件信息=소프트웨어 정보
            查询游戏预约状态、提供客户服务=게임 사전 예약 상태 조회, 고객 서비스 제공
            新游戏预约、联系客服=새 게임 사전 예약, 고객센터 문의
            以便我们联系您及发放活动奖励、使用支付功能=사용자 연락 및 이벤트 보상 지급, 결제 기능 사용
            参加活动、抽奖、用户调研自主填写、支付=이벤트·추첨 참여, 사용자 설문 직접 작성, 결제
            服务由欢太问卷提供=HeyTap 설문에서 제공하는 서비스
            查询游戏预约状态、以便我们联系您及发放活动奖励、使用支付功能=게임 사전 예약 상태 조회, 사용자 연락 및 이벤트 보상 지급, 결제 기능 사용
            查询游戏预约状态、参加活动、抽奖、用户调研自主填写、支付=게임 사전 예약 상태 조회, 이벤트·추첨 참여, 사용자 설문 직접 작성, 결제
            以便我们联系您及确认解决问题、使用支付功能=사용자 연락 및 문제 해결 확인, 결제 기능 사용
            帮助与反馈中用户自主填写、支付=도움말 및 피드백에서 직접 작성, 결제
            服务由帮助与反馈、安全支付应用提供=도움말 및 피드백, 안전 결제 앱에서 제공하는 서비스
            以便我们联系您及确认解决问题=사용자 연락 및 문제 해결 확인
            帮助与反馈中用户自主填写=도움말 및 피드백에서 직접 작성
            以便我们联系您及发放活动奖励=사용자 연락 및 이벤트 보상 지급
            参加活动、抽奖、用户调研自主填写=이벤트·추첨 참여, 사용자 설문 직접 작성
            实现支付功能=결제 기능 제공
            支付=결제
            服务由安全支付应用提供=안전 결제 앱에서 제공하는 서비스
            实现可币、可币券支付以及积分抵扣=OPPO 코인·코인 쿠폰 결제 및 포인트 차감
            支付、相关交易订单信息、支付记录查询=결제, 관련 거래 주문 정보, 결제 기록 조회
            为您提供高效便捷的搜索服务、个性化推荐=빠르고 편리한 검색 서비스, 맞춤 추천 제공
            搜索、开启个性化推荐=검색, 맞춤 추천 켜기
            检索附近美食、酒店、信息流个性化内容和广告推荐=주변 맛집·호텔 검색, 피드 맞춤 콘텐츠 및 광고 추천
            使用美食服务、酒店服务、信息流个性化内容和广告推荐=맛집·호텔 서비스 이용, 피드 맞춤 콘텐츠 및 광고 추천
            为您提供高效便捷的搜索服务、个性化推荐、信息流个性化广告推荐和使用=빠르고 편리한 검색 서비스, 맞춤 추천, 피드 맞춤 광고 추천 및 이용
            开启个性化推荐、信息流个性化广告=맞춤 추천 켜기, 피드 맞춤 광고
            检索本机应用、信息流个性化广告推荐和使用=기기 내 앱 검색, 피드 맞춤 광고 추천 및 이용
            搜索本机应用、信息流个性化广告=기기 내 앱 검색, 피드 맞춤 광고
            提供快捷输入服务、提升搜索体验=빠른 입력 제공, 검색 경험 개선
            搜索功能=검색 기능
            用于识别设备、帮助与反馈、通知推送、使用支付功能、信息流资讯推荐、个性化推荐、安全与风险控制、信息流个性化内容和广告推荐、在线内容搜索服务=기기 식별, 도움말 및 피드백, 푸시 알림, 결제 기능 사용, 피드 뉴스 추천, 맞춤 추천, 보안 및 위험 관리, 피드 맞춤 콘텐츠 및 광고 추천, 온라인 콘텐츠 검색 서비스
            帮助与反馈、通知推送服务、支付、美食服务、信息流资讯服务、开启个性化推荐、信息流个性化内容和广告推荐、在线内容搜索服务=도움말 및 피드백, 푸시 알림 서비스, 결제, 맛집 서비스, 피드 뉴스 서비스, 맞춤 추천 켜기, 피드 맞춤 콘텐츠 및 광고 추천, 온라인 콘텐츠 검색 서비스
            设备名称、 设备型号、设备SN码、OAID、VAID、AAID、ICCID、StdID、BUUID、APID=기기 이름, 기기 모델, 기기 일련번호, OAID, VAID, AAID, ICCID, StdID, BUUID, APID
            提供客户服务=고객 서비스 제공
            联系客服=고객센터 문의
            服务由帮助与反馈提供=도움말 및 피드백에서 제공하는 서비스
            用于提供个性化内容和广告服务、商业结算和针对信息流内容和广告的举报=맞춤 콘텐츠 및 광고 서비스 제공, 상업 정산, 피드 콘텐츠·광고 신고 처리
            信息流个性化广告=피드 맞춤 광고
            举报内容，举报类型=신고 내용, 신고 유형
            浏览记录=열람 기록
            软件事件信息（如重启、升级、错误、崩溃）、Token、软件版本号、软件签名、软件包名=소프트웨어 이벤트 정보(재시작, 업그레이드, 오류, 비정상 종료 등), 토큰, 소프트웨어 버전, 소프트웨어 서명, 패키지 이름
            用于安全与风险控制、提供个性化内容和广告服务、商业结算和针对信息流内容和广告的举报=보안 및 위험 관리, 맞춤 콘텐츠 및 광고 서비스 제공, 상업 정산, 피드 콘텐츠·광고 신고 처리
            信息流个性化广告、使用App过程中=피드 맞춤 광고, 앱 사용 중
            IP地址、 操作系统版本、网络运营商、网络类型、网络环境、Wi-Fi信息（SSID\\BSSID）、传感器信息=IP 주소, 운영체제 버전, 통신사, 네트워크 종류, 네트워크 환경, Wi-Fi 정보(SSID\\BSSID), 센서 정보
            """.lines().map(line -> line.split("=", 2)).collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));

    private static final Pattern ENGINE = Pattern.compile("(百度|抖音|头条|Google|Naver)搜索");

    /** The second line of a mini program: "微信小程序" or "微信小程序|2000 人使用过". */
    private static final Pattern MINI = Pattern.compile("微信小程序(?:\\s*\\|\\s*([\\d.]+)\\s*(万?)\\+?\\s*人使用过)?");

    private static final String IN_KOREAN = " (모든 내용을 한국어로만 답변해 주세요)";

    /** A question for the AI model, which otherwise answers some Korean questions in Chinese. */
    public static String question(String text) {
        boolean korean = text != null && text.codePoints().anyMatch(c -> c >= '가' && c <= '힣');
        return korean && !text.endsWith(IN_KOREAN) ? text + IN_KOREAN : text;
    }

    /** Null when the text stays as it is. */
    public static String label(String text) {
        Matcher mini = text.startsWith("微信小程序") ? MINI.matcher(text) : null; // Every text of the search app comes through here.
        if (mini != null && mini.matches()) {
            return "WeChat 미니 프로그램"
                    + (mini.group(1) == null ? "" : " · " + mini.group(1) + mini.group(2).replace('万', '만') + "명 사용");
        }
        String known = LABELS.get(text);
        if (known != null || !text.contains("搜索")) return known;
        Matcher engine = ENGINE.matcher(text);
        return engine.find() ? engine.replaceAll(m -> LABELS.getOrDefault(m.group(1), m.group(1))) : null;
    }
}
