// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Korean for the Chinese names in ColorOS's assistant panel that are worth keeping. */
public final class PanelNames {
  private PanelNames() {}

  private static final Pattern PICTURE = Pattern.compile("^https://.*/([0-9a-f]{12})[0-9a-f]{20}\\.png");
  private static final Pattern RESOURCE = Pattern.compile("(?:@|android\\.resource://[^/]+/)(213\\d{7})");

  private static final Map<String, String> KOREAN =
      Map.ofEntries(
          // Tabs
          Map.entry("设备管理", "기기 관리"),
          Map.entry("个性组件", "꾸미기"),
          Map.entry("天气日历", "날씨·일정"),
          Map.entry("便捷生活", "생활"),
          Map.entry("办公学习", "업무·학습"),
          Map.entry("出行服务", "이동"),
          Map.entry("休闲兴趣", "여가"),
          Map.entry("每日看点", "오늘의 소식"),
          // Groups
          Map.entry("便签", "메모"),
          Map.entry("天气", "날씨"),
          Map.entry("应用使用时间", "앱 사용 시간"),
          Map.entry("文件管理", "파일 관리"),
          Map.entry("OPPO 健康", "OPPO 건강"),
          Map.entry("联系人", "연락처"),
          Map.entry("录音", "녹음"),
          Map.entry("设备空间", "내 기기"),
          Map.entry("时钟", "시계"),
          Map.entry("相册", "사진"),
          Map.entry("平板管家", "태블릿 관리"),
          Map.entry("电池", "배터리"),
          Map.entry("设备互联服务", "기기 연결"),
          Map.entry("日历", "캘린더"),
          Map.entry("小布建议", "앱 제안"),
          Map.entry("小布记忆", "음성 메모"),
          // Cards
          Map.entry("今日天气", "오늘 날씨"),
          Map.entry("屏幕使用时长", "화면 사용 시간"),
          Map.entry("用机时长周报", "주간 사용 시간"),
          Map.entry("娱乐时长统计", "게임·영상 사용 시간"),
          Map.entry("文件标签", "파일 태그"),
          Map.entry("设备互联", "기기 연결"),
          Map.entry("运动计步", "걸음 수"));

  /** Titles, descriptions and app names in the panel's quick services, which come from OPPO's server. */
  private static final Map<String, String> SERVICES = """
      交通出行=교통
      工具效率=도구
      购物娱乐=쇼핑·엔터테인먼트
      菜鸟裹裹=Cainiao 택배
      支付宝扫码=Alipay 스캔
      支付宝支付=Alipay 결제
      我的快递=내 택배
      我的账本=가계부
      我的证件=내 신분증
      市民中心=시민 센터
      经期管理=생리 주기 관리
      医疗健康=의료·건강
      库库AI=KuKu AI
      小说=소설
      视频=동영상
      备份=백업
      简单听记=음성 받아쓰기
      简单扫描=간편 스캔
      笔记=노트
      转存和订阅=저장 및 구독
      传输=전송
      最近文件=최근 파일
      铁路12306=철도 12306
      优惠加油=할인 주유
      机票预订=항공권 예약
      公交出行=대중교통
      打车出行=택시 호출
      识文=문자 인식
      拍照识物=사물 인식
      文本翻译=텍스트 번역
      秒开小游戏=미니게임
      电影演出=영화·공연
      找游戏=게임 찾기
      快手热榜=Kuaishou 인기 순위
      快递信息一眼知=택배 현황을 한눈에
      快捷充值更优惠=더 저렴하고 빠른 충전
      一键亮码随时付=결제 코드를 바로 열기
      快速扫码更便捷=빠르고 간편한 코드 스캔
      一键查寄快递=택배 조회와 발송
      违章信息随时查=위반 내역 조회
      随手记账日常理财=간편한 지출 기록
      经期记录智能预测=주기 기록과 예측
      一键查公积金社保=중국 주택기금·사회보험 조회
      一键缴费更安全=안전한 공과금 납부
      一站式便捷服务=한곳에서 이용하는 의료 서비스
      网盘AI助手=클라우드 AI 도우미
      网盘小说书架=클라우드 소설 책장
      查看最近的视频=최근 동영상 보기
      查看备份进度=백업 진행 상황 보기
      音频转文稿=음성을 텍스트로 변환
      智能扫描工具=스마트 스캔 도구
      视频生成笔记=동영상으로 노트 만들기
      转存和订阅共享=공유 파일 저장 및 구독
      查看传输文件=전송한 파일 보기
      访问最近文件=최근 파일 열기
      官方服务一键达=공식 서비스 바로가기
      一键导航最优油站=가까운 주유소 길 안내
      一键亮码快乘车=승차 코드를 바로 열기
      一点就乘车=탭 한 번으로 승차
      全球航班实时更新=전 세계 항공편 실시간 정보
      公交在哪一键知=버스 위치 확인
      一键叫车又快又省=빠르고 저렴한 택시 호출
      扫码结果快速达=스캔 결과를 빠르게 확인
      拍下全图秒转文字=사진 속 글자를 텍스트로 변환
      简洁高效算汇率=간편한 환율 계산
      一键拍图翻译=사진을 찍어 번역
      智慧识别万物=카메라로 사물 알아보기
      中英语音传译=중국어·영어 음성 통역
      身份关联一手掌握=신분증을 한곳에서 관리
      随时随地即时玩=언제 어디서나 바로 플레이
      精彩电影实时出票=영화표 실시간 예매
      官方游戏下载平台=공식 게임 다운로드
      真实、新鲜、美好=생생하고 새로운 소식
      Breeno 扫一扫=Breeno 스캔
      Breeno扫一扫=Breeno 스캔
      OPPO钱包=OPPO 지갑
      小布助手=Breeno
      小游戏=미니게임
      微信=WeChat
      快手=Kuaishou
      支付宝=Alipay
      游戏中心=게임 센터
      猫眼极速版=Maoyan
      百度网盘=Baidu Netdisk
      美柚=Meetyou
      腾讯元宝=Tencent Yuanbao
      计算器=계산기
      语音翻译=음성 번역
      豆包=Doubao
      飞常准查航班=VariFlight
      高德地图=Amap
      为提升服务质量，请反馈移除原因=서비스 품질 향상을 위해 제거하는 이유를 알려 주세요
      卡片使用问题=사용 중 문제
      展示信息问题=표시 정보 문제
      卡片不好看=디자인이 별로임
      广告体验=광고
      安全隐私问题=보안·개인정보
      其他原因=기타
      不需要该服务=필요 없는 서비스
      推荐时机不对=추천 시점이 안 맞음
      """.lines().map(line -> line.split("=", 2)).collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));

  /** Korean for a quick service's text, or null for any other text. Kept apart from the cards: those without a name are hidden. */
  public static String service(String text) {
    return SERVICES.get(text);
  }

  /** The drawable for a preview picture on OPPO's server. Its file name changes with its content. */
  public static String picture(String url) {
    Matcher file = PICTURE.matcher(url == null ? "" : url);
    return file.find() ? "panel_" + file.group(1) : null;
  }

  /** The number of a preview kept in an app ("@123" or "android.resource://app/123"), or 0. */
  public static int resource(String url) {
    Matcher id = RESOURCE.matcher(url == null ? "" : url);
    return id.matches() ? Integer.parseInt(id.group(1)) : 0;
  }

  /** The name to show, or null for one that is Chinese (or a bare resource number) and has no translation. */
  public static String korean(String name) {
    if (name == null) return null;
    boolean unreadable =
        name.startsWith("@")
            || name.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    return unreadable ? KOREAN.get(name) : name;
  }
}
