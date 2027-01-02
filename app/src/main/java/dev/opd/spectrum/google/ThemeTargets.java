// SPDX-License-Identifier: GPL-3.0-only
// Anchors adapted from Ember 1.4.1 (GPL-3.0-only), checked against Theme Store 17.11.21.
package dev.opd.spectrum.google;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds the obfuscated Theme Store methods to hook by the text and calls in their code. A store
 * update may break a match; a target counts only when exactly one method fits.
 */
public final class ThemeTargets {
  private ThemeTargets() {}

  public static final String REGION = "region", LOCAL = "local", TRIAL = "trial", UPDATE = "update", ENGLISH = "english";
  public static final String DESCRIPTION = "Lcom/nearme/themespace/download/model/DescriptionInfo;";
  public static final String EXPIRE_RECEIVER = "Lcom/nearme/themespace/trial/ThemeTrialExpireReceiver;";
  public static final Set<String> TRIAL_EXPIRE_ACTIONS =
      Set.of(
          "com.nearme.themespace.action.THEME_TRIAL_EXPIRE",
          "com.nearme.themespace.action.FONT_TRIAL_EXPIRE",
          "com.nearme.themespace.action.LIVE_WP_TRIAL_EXPIRE",
          "com.nearme.themespace.action.SKU_SYSTEMUI_TRIAL_EXPIRE",
          "com.nearme.themespace.action.SKU_LOCKSCREEN_TRIAL_EXPIRE");

  private static final String STRING = "Ljava/lang/String;";
  private static final String CONTEXT = "Landroid/content/Context;";
  private static final String INTENT = "Landroid/content/Intent;";
  private static final String USER_INFO = "Lcom/nearme/themespace/UserInfoManager;";
  private static final String[] NO_PARAMS = new String[0];
  private static final String[] RECEIVE_PARAMS = {CONTEXT, INTENT};
  private static final Call COUNTRY =
      new Call("Lcom/platform/usercenter/account/ams/ipc/AcAccountInfo;", "getCountry", NO_PARAMS, STRING);

  /** A method called in the code; any name fits when it is null. */
  private record Call(String owner, String name, String[] params, String ret) {}

  /** {@code exactParams} matches the whole signature; {@code param} requires one parameter of that type. */
  private record Target(
      String group,
      String name,
      String owner,
      String method,
      String[] exactParams,
      String param,
      String ret,
      List<String> texts,
      String without,
      List<Call> calls) {
    static Target text(String group, String name, String param, String ret, String... texts) {
      return new Target(group, name, null, null, null, param, ret, List.of(texts), null, List.of());
    }
  }

  private static final List<Target> TARGETS =
      List.of(
          new Target(REGION, "isChinaUser", USER_INFO, null, NO_PARAMS, null, "Z",
              List.of("not sim, check locale.", "can't get account info, check sim card."), ", is us: ", List.of()),
          new Target(REGION, "getCountry", USER_INFO, null, NO_PARAMS, null, STRING, List.of(), null,
              List.of(COUNTRY, new Call("Lcom/nearme/themespace/util/DeviceUtilKt;", null, NO_PARAMS, STRING))),
          new Target(REGION, "isNotChinaUser", null, null, NO_PARAMS, null, "Z", List.of("CN"), null,
              List.of(COUNTRY, new Call(STRING, "equalsIgnoreCase", new String[] {STRING}, "Z"))),
          Target.text(ENGLISH, "headers", null, "Ljava/util/Map;", "isBigScreen", "device_type", "marketName"),
          Target.text(ENGLISH, "requestHeaders", null, "V", "Ext-System", "Ins-SDK-Ver", "device_type"),
          Target.text(ENGLISH, "categoryPage", null, "Lcom/nearme/themespace/adapter/f$a;",
              "710", "11071", "/card/theme/v1/categories?type=4"),
          new Target(ENGLISH, "listGap", null, "getItemOffsets", null, "Landroid/graphics/Rect;", "V", List.of(), null,
              List.of(
                  new Call("Lcom/nearme/themespace/responsiveui/ResponsiveUiManager;", "isBigScreen", NO_PARAMS, "Z"),
                  new Call("Landroidx/recyclerview/widget/StaggeredGridLayoutManager;", null, NO_PARAMS, "I"))),
          Target.text(LOCAL, "check", DESCRIPTION, "I",
              "CoreResourceUtil checkResource , ciphertext == null",
              "basic theme app do not need checkResource forCore KeyInfo! "),
          Target.text(LOCAL, "checkCore", DESCRIPTION, "I", "CoreResourceUtil checkResource , ciphertext is null "),
          Target.text(LOCAL, "checkTheme", DESCRIPTION, "I",
              "basic theme app do not need checkResourceForCore KeyInfo! ", "checkTheme exception e = "),
          Target.text(TRIAL, "startTrial", null, "V", "startTrial, localProductInfo = "),
          Target.text(TRIAL, "checkTrial", null, "V", "checkTrial, delayTime = "),
          new Target(TRIAL, "expireReceiver", null, "onReceive", RECEIVE_PARAMS, null, "V",
              List.of("TrialAlarmManager onReceive, action = "), null, List.of()),
          Target.text(UPDATE, "checkUpgrade", null, "V",
              "check upgrade param can not be null", "checkUpgrade for package "),
          Target.text(UPDATE, "startDownload", null, "Z",
              "download upgrade param can not be null", "startDownload for package "),
          Target.text(UPDATE, "installUpgrade", null, "V", "install upgrade param can not be null", "install package "),
          Target.text(UPDATE, "playCheck", null, "V",
              "GooglePlayUpdateManager", "Please initialize first.", "\u68c0\u67e5\u66f4\u65b0\u5931\u8d25"),
          Target.text(UPDATE, "playStart", null, "Z",
              "GooglePlayUpdateManager", "checkForUpdate: activity is null or finish "));

  private static final Pattern CODE = Pattern.compile("classes\\d*\\.dex");

  /** Every target of the groups, by name; null when none or several methods fit. */
  public static Map<String, ThemeDex.MethodRef> scan(String apk, Set<String> groups) throws IOException {
    Map<Target, List<ThemeDex.MethodRef>> hits = new LinkedHashMap<>();
    for (Target t : TARGETS) if (groups.contains(t.group)) hits.put(t, new ArrayList<>());
    List<ThemeDex.MethodRef> fallbackReceiver = groups.contains(TRIAL) ? new ArrayList<>() : null;
    try (ZipFile zip = new ZipFile(apk)) {
      for (ZipEntry e : Collections.list(zip.entries())) {
        if (!CODE.matcher(e.getName()).matches()) continue;
        try (var in = zip.getInputStream(e)) {
          scan(in.readAllBytes(), hits, fallbackReceiver);
        }
      }
    }
    Map<String, ThemeDex.MethodRef> found = new LinkedHashMap<>();
    hits.forEach((t, refs) -> {
      ThemeDex.MethodRef ref = refs.size() == 1 ? refs.get(0) : null;
      // Manifest-declared receiver stays unobfuscated even if its log string changes; skip if >1 hits.
      if (ref == null && refs.isEmpty() && "expireReceiver".equals(t.name) && fallbackReceiver.size() == 1)
        ref = fallbackReceiver.get(0);
      found.put(t.name, ref);
    });
    return found;
  }

  private static void scan(
      byte[] bytes, Map<Target, List<ThemeDex.MethodRef>> hits, List<ThemeDex.MethodRef> fallbackReceiver) {
    ThemeDex dex = ThemeDex.parse(bytes);
    if (dex == null) return;
    List<Matcher> matchers = new ArrayList<>();
    hits.forEach((t, refs) -> {
      Matcher m = new Matcher(dex, t, refs);
      if (m.possible) matchers.add(m);
    });
    int fbOwner = fallbackReceiver == null ? -1 : dex.findTypeId(EXPIRE_RECEIVER);
    int fbName = fbOwner < 0 ? -1 : dex.findStringId("onReceive");
    int fbRet = fbName < 0 ? -1 : dex.findTypeId("V");
    int[] fbParams = fbRet < 0 ? null : typeIds(dex, RECEIVE_PARAMS);
    boolean checkFallback = fbParams != null;
    if (matchers.isEmpty() && !checkFallback) return;
    dex.forEachClass((type, data) -> dex.forEachMethod(data, (mid, code) -> {
      if (checkFallback
          && type == fbOwner
          && dex.methodNameIdx(mid) == fbName
          && dex.protoMatches(dex.methodProtoIdx(mid), fbParams, fbRet)) {
        fallbackReceiver.add(dex.methodRef(mid));
      }
      List<Matcher> open = new ArrayList<>();
      for (Matcher m : matchers) if (m.fits(type, mid)) open.add(m);
      if (open.isEmpty()) return;
      Set<Integer> texts = new HashSet<>(), calls = new HashSet<>();
      dex.scanCode(code, new ThemeDex.CodeVisitor() {
        @Override public void onString(int id) { texts.add(id); }
        @Override public void onInvoke(int id) { calls.add(id); }
      });
      for (Matcher m : open) if (m.matches(texts, calls)) m.refs.add(dex.methodRef(mid));
    }));
  }

  private static int[] typeIds(ThemeDex dex, String[] descs) {
    int[] ids = new int[descs.length];
    for (int i = 0; i < descs.length; i++) {
      ids[i] = dex.findTypeId(descs[i]);
      if (ids[i] < 0) return null;
    }
    return ids;
  }

  /** One target with its names turned into this DEX file's numbers. */
  private static final class Matcher {
    final ThemeDex dex;
    final Target target;
    final List<ThemeDex.MethodRef> refs;
    final int owner, method, ret, without;
    final int[] exactParams;
    final Set<Integer> texts = new HashSet<>();
    final List<Set<Integer>> calls = new ArrayList<>();
    final boolean possible;

    Matcher(ThemeDex dex, Target target, List<ThemeDex.MethodRef> refs) {
      this.dex = dex;
      this.target = target;
      this.refs = refs;
      owner = target.owner == null ? -1 : dex.findTypeId(target.owner);
      method = target.method == null ? -1 : dex.findStringId(target.method);
      ret = dex.findTypeId(target.ret);
      without = target.without == null ? -1 : dex.findStringId(target.without);
      exactParams = target.exactParams == null ? null : typeIds(dex, target.exactParams);
      for (String text : target.texts) texts.add(dex.findStringId(text));
      for (Call call : target.calls) {
        Set<Integer> ids = new HashSet<>();
        for (int id : dex.findMethodIdsByOwnerAndProto(call.owner, call.params, call.ret))
          if (call.name == null || call.name.equals(dex.methodRef(id).name())) ids.add(id);
        calls.add(ids);
      }
      possible = ret >= 0
          && !texts.contains(-1)
          && !calls.contains(Set.<Integer>of())
          && (target.owner == null || owner >= 0)
          && (target.method == null || method >= 0)
          && (target.exactParams == null || exactParams != null);
    }

    boolean fits(int type, int mid) {
      if ((owner >= 0 && owner != type) || (method >= 0 && dex.methodNameIdx(mid) != method)) return false;
      int proto = dex.methodProtoIdx(mid);
      if (exactParams != null) return dex.protoMatches(proto, exactParams, ret);
      if (dex.protoRetTypeIdx(proto) != ret) return false;
      if (target.param == null) return true;
      ThemeDex.MethodRef ref = dex.methodRef(mid);
      return ref != null && Collections.frequency(Arrays.asList(ref.params()), target.param) == 1;
    }

    boolean matches(Set<Integer> seen, Set<Integer> called) {
      if (!seen.containsAll(texts) || (without >= 0 && seen.contains(without))) return false;
      for (Set<Integer> any : calls) if (Collections.disjoint(any, called)) return false;
      return true;
    }
  }
}
