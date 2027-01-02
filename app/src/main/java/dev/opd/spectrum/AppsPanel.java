package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import java.io.IOException;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class AppsPanel extends BaseAdapter {
    private record App(String pkg, String label, Drawable icon, boolean installed, boolean system, boolean home,
            boolean shizuku, boolean hideDefault, boolean hideable, boolean sharedUid) {}
    private final HostActivity activity;
    private final Executor worker;
    private final RootControl root;
    private final AudioStore store;
    private final EditText search;
    private final Switch custom;
    private final TextView status, count;
    private final View hideHeader;
    private final Button reload;
    private final List<App> visible = new ArrayList<>();
    private List<App> installed = List.of();
    private Map<String, Integer> rates;
    private AudioStore.State audio;
    /** Lines of the "keep" report; null when unread or in a build without the hooks. */
    private Set<String> background;
    private boolean hideRootOn;
    /** Per-app "persist.spectrum.hide.<pkg>" overrides; null when unread or in a build without the hooks. */
    private Map<String, Boolean> hideOverrides;
    private Consumer<Set<String>> onBackground;
    private final Consumer<Boolean> onLoading;
    private final boolean lab = BuildConfig.BUILD_TYPE.equals("codecLab");
    private boolean ready, busy, loaded;
    /** "option package" for each change on the way. Changes still run one after another. */
    private final Set<String> working = new HashSet<>();
    /** The policy the next audio change starts from; set on the worker, so a waiting change sees the one before it. */
    private volatile AudioStore.State savedAudio;

    AppsPanel(HostActivity activity, Executor worker, RootControl root, Consumer<Boolean> onLoading) {
        this.activity = activity;
        this.worker = worker;
        this.root = root;
        this.onLoading = onLoading;
        store = new AudioStore(activity, root);
        status = activity.findViewById(R.id.appStatus);
        count = activity.findViewById(R.id.appCount);
        reload = activity.findViewById(R.id.reloadApps);
        reload.setOnClickListener(v -> load());
        search = activity.findViewById(R.id.searchApps);
        custom = activity.findViewById(R.id.customApps);
        activity.findViewById(R.id.keepHeader).setVisibility(lab ? View.VISIBLE : View.GONE);
        hideHeader = activity.findViewById(R.id.hideHeader);
        hideHeader.setVisibility(View.GONE);
        ListView list = activity.findViewById(R.id.appList);
        list.setClipToOutline(true);
        list.setItemsCanFocus(true);
        list.setAdapter(this);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        custom.setOnCheckedChangeListener((v, checked) -> filter());
        setReady(false);
    }

    void onBackground(Consumer<Set<String>> listener) {
        onBackground = listener;
    }

    void syncBackground(Set<String> report) {
        if (report == null) return;
        background = report;
        if (loaded && !busy) filter();
    }

    void syncHideRoot(List<String> lines) {
        if (lines == null || lines.isEmpty()) return;
        boolean on = "on".equals(lines.get(0));
        Map<String, Boolean> map = RootTraces.parseOverrides(lines);
        boolean needReload = on && !map.isEmpty()
                && map.keySet().stream().anyMatch(pkg -> installed.stream().noneMatch(a -> a.pkg.equals(pkg)));
        hideRootOn = on;
        hideOverrides = map;
        if (!loaded || busy) return;
        if (needReload) reload();
        else filter();
    }

    void setReady(boolean value) {
        ready = value;
        reload();
    }

    /** The next time the tab opens, or now if it is open. */
    void reload() {
        loaded = false;
        if (activity.findViewById(R.id.appsPage).getVisibility() == View.VISIBLE) open();
    }

    void open() {
        if (!loaded && !busy) load();
        else filter();
    }

    private void load() {
        if (busy) return;
        boolean inspect = ready;
        busy = true;
        onLoading.accept(true);
        filter();
        worker.execute(() -> {
            Map<String, Integer> overrides = null;
            AudioStore.State policy = null;
            Set<String> report = null;
            List<String> hideReport = null;
            List<String> notes = new ArrayList<>();
            savedAudio = null;
            if (!inspect) notes.add(tr("개요에서 루트 권한을 확인하면 설정을 변경할 수 있습니다."));
            try {
                if (inspect) {
                    try { overrides = DeviceOptions.rates(root.tool("rates")); }
                    catch (IOException e) { notes.add(tr("주사율: ") + e.getMessage()); }
                    try { savedAudio = policy = store.load(); }
                    catch (IOException e) { notes.add(tr("오디오: ") + e.getMessage()); }
                    if (lab) {
                        try { report = Set.copyOf(List.of(root.tool("keep").split("\n"))); }
                        catch (IOException e) { notes.add(tr("백그라운드: ") + e.getMessage()); }
                        try { hideReport = List.of(root.tool("hideroot").split("\n")); }
                        catch (IOException e) { notes.add(tr("루팅 숨기기: ") + e.getMessage()); }
                    }
                }
                boolean hideOn = hideReport != null && !hideReport.isEmpty() && "on".equals(hideReport.get(0));
                boolean hideReadyFlag = hideReport != null && hideReport.contains(RootActions.ready("hideroot"));
                Map<String, Boolean> hideMap = hideReport == null ? null : RootTraces.parseOverrides(hideReport);
                PackageManager pm = activity.getPackageManager();
                Set<String> homes = new HashSet<>();
                Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
                for (ResolveInfo info : pm.queryIntentActivities(home, PackageManager.ResolveInfoFlags.of(0)))
                    homes.add(info.activityInfo.packageName);
                Map<String, PackageInfo> packages = new HashMap<>();
                for (PackageInfo pi : pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS)))
                    packages.put(pi.packageName, pi);
                Map<String, App> apps = new HashMap<>();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for (ResolveInfo info : pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))) {
                    String pkg = info.activityInfo.packageName;
                    if (AudioPolicy.validPackage(pkg) && !apps.containsKey(pkg))
                        apps.put(pkg, buildApp(pm, packages, homes, pkg, info.loadLabel(pm).toString(), info.loadIcon(pm)));
                }
                Set<String> changed = new HashSet<>();
                if (overrides != null) overrides.forEach((pkg, mode) -> { if (mode != 0) changed.add(pkg); });
                if (report != null) for (String line : report) if (line.startsWith("keep ")) changed.add(line.substring(5));
                if (hideOn && hideMap != null) changed.addAll(hideMap.keySet());
                // Keep removed packages visible so their overrides can still be cleared.
                for (String pkg : changed) if (!apps.containsKey(pkg))
                    apps.put(pkg, buildApp(pm, packages, homes, pkg, pkg, pm.getDefaultActivityIcon()));
                if (policy != null) for (String pkg : apps.keySet()) if (policy.current().level(pkg) > 0) changed.add(pkg);
                List<App> rows = new ArrayList<>(apps.values());
                rows.sort(Comparator.comparing((App app) -> !changed.contains(app.pkg))
                        .thenComparing(App::label, Collator.getInstance()).thenComparing(App::pkg));
                AudioStore.State state = policy;
                Map<String, Integer> modes = overrides;
                Set<String> saved = report;
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    if (inspect != ready) { busy = false; load(); return; }
                    installed = rows;
                    rates = modes;
                    audio = state;
                    background = saved;
                    hideRootOn = hideOn;
                    hideOverrides = hideMap;
                    loaded = true;
                    if (saved != null && onBackground != null) onBackground.accept(saved);
                    String missing = saved == null ? "" : DeviceOptions.backgroundState(saved);
                    if (!missing.isEmpty()) notes.add(missing);
                    if (hideOn && !hideReadyFlag) notes.add(tr("루팅 숨기기: 소프트 재부팅하면 동작합니다."));
                    finish(notes.isEmpty() ? tr("누르면 바로 적용됩니다.") : String.join("\n", notes));
                });
            } catch (InterruptedException | RuntimeException e) {
                activity.runOnUiThread(() -> finish(tr("앱 목록을 읽지 못했습니다. 새로고침하세요.")));
            }
        });
    }

    private void start(String change) {
        working.add(change);
        notifyDataSetChanged();
    }

    /** {@code message} is null to keep the last one. */
    private void done(String change, String message) {
        working.remove(change);
        if (activity.isDestroyed() || activity.isFinishing()) return;
        if (message != null) status.setText(message);
        filter();
    }

    private void finish(String message) {
        if (activity.isDestroyed() || activity.isFinishing()) return;
        busy = false;
        onLoading.accept(false);
        status.setText(message);
        filter();
    }

    private boolean showHide() {
        return lab && hideRootOn;
    }

    private static App buildApp(PackageManager pm, Map<String, PackageInfo> packages, Set<String> homes,
            String pkg, String label, Drawable icon) {
        PackageInfo pi = packages.get(pkg);
        if (pi == null) try {
            pi = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS));
        } catch (PackageManager.NameNotFoundException ignored) {}
        if (pi == null) return new App(pkg, label, icon, false, false, false, false, false, true, false);
        ApplicationInfo ai = pi.applicationInfo;
        boolean system = ai != null && (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        List<String> perms = pi.requestedPermissions == null ? List.of() : List.of(pi.requestedPermissions);
        boolean shizuku = RootTraces.usesShizuku(perms);
        boolean hideDefault = RootTraces.shouldHideFrom(pkg, system, perms);
        boolean lowUid = ai != null && ai.uid % 100000 < 10000;
        String[] uidPkgs = (pi.sharedUserId != null && ai != null && !lowUid) ? pm.getPackagesForUid(ai.uid) : null;
        boolean sharedUid = uidPkgs != null && uidPkgs.length > 1;
        return new App(pkg, label, icon, true, system, homes.contains(pkg), shizuku, hideDefault, !lowUid && !sharedUid, sharedUid);
    }

    private void filter() {
        visible.clear();
        hideHeader.setVisibility(showHide() ? View.VISIBLE : View.GONE);
        String query = search.getText().toString();
        for (App app : installed) {
            boolean changed = (audio != null && audio.current().level(app.pkg) > 0)
                    || (rates != null && rates.getOrDefault(app.pkg, 0) != 0) || on("keep " + app.pkg)
                    || (showHide() && hideOverrides != null && hideOverrides.containsKey(app.pkg));
            if (DeviceOptions.matchesApp(app.label, app.pkg, query, custom.isChecked(), changed)) visible.add(app);
        }
        count.setText(activity.getString(R.string.apps_count, visible.size(), installed.size()));
        reload.setEnabled(!busy);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return visible.size(); }
    @Override public App getItem(int position) { return visible.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View row, ViewGroup parent) {
        if (row == null) row = activity.getLayoutInflater().inflate(R.layout.app_row, parent, false);
        App app = getItem(position);
        String pkg = app.pkg;
        ((ImageView) row.findViewById(R.id.appIcon)).setImageDrawable(app.icon);
        TextView label = row.findViewById(R.id.appLabel);
        label.setText(app.label);
        Controls.loading(label, working.stream().anyMatch(change -> change.endsWith(" " + pkg)));
        ((TextView) row.findViewById(R.id.appPackage)).setText(pkg);
        View name = row.findViewById(R.id.appName);
        name.setContentDescription(tr("%s, %s, 알림 상태 확인", app.label, pkg));
        name.setOnClickListener(v -> checkNotices(app));
        name.setEnabled(!busy && !working.contains("notices " + pkg));
        Button rate = row.findViewById(R.id.appRate);
        int mode = rates == null ? -1 : rates.getOrDefault(pkg, 0);
        rate.setText(rateLabel(mode));
        rate.setContentDescription(tr("%s 주사율 %s", app.label, rate.getText()));
        rate.setEnabled(!busy && ready && !working.contains("rate " + pkg) && mode >= 0 && mode < DeviceOptions.HZ.size());
        Controls.highlight(rate, mode > 0);
        rate.setOnClickListener(v -> chooseRate(app, mode));
        Switch toggle = row.findViewById(R.id.appAudio);
        int level = audio == null ? -1 : audio.current().level(pkg);
        String state = switch (level) { case 2 -> tr("허용"); case 1 -> tr("일부 허용"); case 0 -> tr("꺼짐"); default -> audio == null ? "—" : tr("제조사 설정"); };
        Controls.tapOnly(toggle);
        toggle.setChecked(level == 2);
        toggle.jumpDrawablesToCurrentState();
        toggle.setEnabled(!busy && ready && !working.contains("audio " + pkg) && level >= 0);
        toggle.setContentDescription(tr("%s 저지연 오디오 %s", app.label, state));
        toggle.setOnClickListener(v -> {
            toggle.setChecked(level == 2);
            setAudio(app, level != 2);
        });
        TextView audioState = row.findViewById(R.id.appAudioState);
        audioState.setText(state);
        audioState.setVisibility(level == 0 || level == 2 ? View.GONE : View.VISIBLE);
        row.findViewById(R.id.appKeepBox).setVisibility(lab ? View.VISIBLE : View.GONE);
        Switch keep = row.findViewById(R.id.appKeep);
        Controls.tapOnly(keep);
        keep.setChecked(on("keep " + pkg));
        keep.jumpDrawablesToCurrentState();
        keep.setEnabled(!busy && ready && !working.contains("keepset " + pkg) && background != null);
        keep.setContentDescription(tr("%s 백그라운드 유지", app.label));
        keep.setOnClickListener(v -> setBackground("keepset " + pkg, keep.isChecked(), tr("%s 백그라운드 유지", app.label)));
        View hideBox = row.findViewById(R.id.appHideBox);
        hideBox.setVisibility(showHide() ? View.VISIBLE : View.GONE);
        Switch hide = row.findViewById(R.id.appHide);
        TextView hideState = row.findViewById(R.id.appHideState);
        if (app.hideable) {
            hide.setVisibility(View.VISIBLE);
            hideState.setVisibility(View.GONE);
            boolean effective = hideEffective(app);
            Controls.tapOnly(hide);
            hide.setChecked(effective);
            hide.jumpDrawablesToCurrentState();
            hide.setEnabled(!busy && ready && !working.contains("hideset " + pkg) && hideOverrides != null);
            hide.setContentDescription(tr("%s 루팅 숨기기", app.label));
            hide.setOnClickListener(v -> {
                hide.setChecked(effective);
                if (!app.installed) { setHide(app, false); return; }
                boolean target = !effective;
                if (target) confirmHideOn(app);
                else setHide(app, false);
            });
        } else {
            hide.setVisibility(View.GONE);
            hideState.setVisibility(View.VISIBLE);
            hideState.setContentDescription(tr("%s 루팅 숨기기 불가", app.label));
            hideState.setOnClickListener(v -> Toast.makeText(activity, app.sharedUid
                    ? tr("다른 앱과 권한을 함께 쓰는 앱이라 루팅을 숨길 수 없습니다.") : tr("시스템 권한으로 동작하는 앱이라 루팅을 숨길 수 없습니다."),
                    Toast.LENGTH_SHORT).show());
        }
        return row;
    }

    private boolean hideEffective(App app) {
        if (!app.hideable) return false;
        Boolean override = hideOverrides == null ? null : hideOverrides.get(app.pkg);
        return override != null ? override : app.hideDefault;
    }

    private void confirmHideOn(App app) {
        String warning = RootTraces.warning(app.pkg, app.system, app.home, app.shizuku,
                app.pkg.equals(activity.getPackageName()));
        if (warning == null) { setHide(app, true); return; }
        new Popup(activity, R.drawable.nav_system, R.color.system_folder, tr("루팅 숨기기")).note(app.label).message(warning)
                .cancel().primary(tr("켜기"), () -> setHide(app, true)).show();
    }

    private void setHide(App app, boolean target) {
        if (!ready || busy || hideOverrides == null) return;
        boolean clear = !app.installed || target == app.hideDefault;
        String value = clear ? "clear" : (target ? "1" : "0"), change = "hideset " + app.pkg;
        start(change);
        worker.execute(() -> {
            List<String> saved = null;
            String message;
            boolean readyAfter = false;
            try {
                root.tool(change + " " + value);
                saved = List.of(root.tool("hideroot").split("\n"));
                readyAfter = saved.contains(RootActions.ready("hideroot"));
                if (!app.installed) message = tr("%s 루팅 숨기기 설정을 해제했습니다.", app.label);
                else message = tr("%s 루팅 숨기기 %s", app.label, target ? tr("켜짐") : tr("꺼짐"))
                        + (clear ? tr(" (기본값)") : "") + (readyAfter ? "" : tr(" · 소프트 재부팅하면 동작합니다."));
            } catch (IOException | InterruptedException e) {
                message = e.getMessage();
            }
            List<String> verified = saved;
            boolean hideReady = readyAfter;
            String result = message;
            activity.runOnUiThread(() -> {
                if (verified != null && !verified.isEmpty()) {
                    boolean hideOn = "on".equals(verified.get(0));
                    hideRootOn = hideOn;
                    hideOverrides = RootTraces.parseOverrides(verified);
                    activity.needsReboot("hideroot", hideOn && !hideReady);
                }
                done(change, result);
            });
        });
    }

    private boolean on(String line) {
        return background != null && background.contains(line);
    }

    /** Saves one switch and reads everything back; filter() moves the switch to the saved value. */
    private void setBackground(String action, boolean on, String title) {
        if (!ready || busy || background == null) return;
        start(action);
        worker.execute(() -> {
            Set<String> saved = null;
            String message;
            boolean missing = false;
            try {
                root.tool(action + (on ? " 1" : " 0"));
                saved = Set.copyOf(List.of(root.tool("keep").split("\n")));
                String state = DeviceOptions.backgroundState(saved);
                missing = DeviceOptions.backgroundNeedsReboot(saved);
                message = title + (on ? tr(" 켜짐") : tr(" 꺼짐")) + (state.isEmpty() ? "" : " · " + state);
            } catch (IOException | InterruptedException e) {
                message = e.getMessage();
            }
            Set<String> verified = saved;
            boolean waiting = missing;
            String result = message;
            activity.runOnUiThread(() -> {
                if (verified != null) {
                    background = verified;
                    if (onBackground != null) onBackground.accept(verified);
                    activity.needsReboot("keep", waiting);
                }
                done(action, result);
            });
        });
    }

    /** Reads this one app's settings, once per tap. */
    private void checkNotices(App app) {
        if (busy) return;
        boolean inspect = ready;
        String change = "notices " + app.pkg;
        start(change);
        worker.execute(() -> {
            NotificationCheck.App state = null;
            String report = "", note = inspect ? "" : tr("루트 권한을 확인하면 나머지 항목도 읽습니다.");
            try {
                ApplicationInfo info = activity.getPackageManager().getApplicationInfo(app.pkg, 0);
                AppOpsManager ops = activity.getSystemService(AppOpsManager.class);
                state = new NotificationCheck.App(info.enabled, (info.flags & ApplicationInfo.FLAG_STOPPED) != 0,
                        (info.flags & ApplicationInfo.FLAG_SUSPENDED) != 0, (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0,
                        // The same question Android asks before it shows a notification.
                        read(() -> activity.checkPermission(Manifest.permission.POST_NOTIFICATIONS, -1, info.uid) == PackageManager.PERMISSION_GRANTED),
                        read(() -> activity.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(app.pkg)),
                        read(() -> ops.unsafeCheckOpRawNoThrow("android:run_any_in_background", info.uid, app.pkg)),
                        read(() -> ops.unsafeCheckOpRawNoThrow("android:run_in_background", info.uid, app.pkg)),
                        read(() -> activity.getSystemService(NotificationManager.class).getCurrentInterruptionFilter()));
                if (inspect) report = root.tool("notices " + app.pkg + " " + info.uid);
            } catch (PackageManager.NameNotFoundException removed) {
                note = tr("%s 앱을 찾을 수 없습니다.", app.label);
            } catch (IOException | InterruptedException e) {
                note = e.getMessage();
            }
            NotificationCheck.App facts = state;
            String result = report, message = note;
            activity.runOnUiThread(() -> {
                done(change, facts == null ? message : null);
                if (facts != null && !activity.isDestroyed() && !activity.isFinishing()) showNotices(app, facts, result, message);
            });
        });
    }

    private static <T> T read(Callable<T> value) {
        try {
            return value.call();
        } catch (Exception unreadable) {
            return null;
        }
    }

    private void showNotices(App app, NotificationCheck.App facts, String report, String note) {
        LinearLayout box = (LinearLayout) activity.getLayoutInflater().inflate(R.layout.notices, new FrameLayout(activity), false);
        Controls.info(box.findViewById(R.id.noticeTitle), R.string.notice_info);
        ((TextView) box.findViewById(R.id.noticeDelivery)).setText(notices(NotificationCheck.delivery(facts, report)));
        ((TextView) box.findViewById(R.id.noticeDisplay)).setText(notices(NotificationCheck.display(facts, report)));
        ((TextView) box.findViewById(R.id.noticeLimit)).setText((note.isEmpty() ? "" : note + "\n") + activity.getString(R.string.notice_limit));
        LinearLayout pages = Controls.row(box);
        Controls.button(pages, tr("앱 알림 설정"), () -> openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, app.pkg)));
        Controls.button(pages, tr("앱 정보"), () -> openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.pkg, null))));
        Controls.button(pages, tr("방해 금지"), () -> openSettings(new Intent("android.settings.ZEN_MODE_SETTINGS")));
        for (int i = 0; i < pages.getChildCount(); i++) Controls.fill((Button) pages.getChildAt(i), R.color.raised);
        new Popup(activity, R.drawable.nav_apps, R.color.system_folder, app.label).view(box).button(tr("닫기"), () -> {}).show();
    }

    private CharSequence notices(List<NotificationCheck.Item> items) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        for (NotificationCheck.Item item : items) {
            if (text.length() > 0) text.append('\n');
            String line = " · " + item.title() + ": " + item.detail();
            switch (item.state()) {
                case FINE -> text.append(tr("정상")).append(line);
                case CHECK -> text.append("⚠\uFE0E " + tr("주의") + line, new ForegroundColorSpan(activity.getColor(R.color.warning)), 0);
                case UNKNOWN -> text.append(tr("확인 못함")).append(line);
            }
        }
        return text;
    }

    private void openSettings(Intent page) {
        try {
            activity.startActivity(page.setPackage("com.android.settings"));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, tr("이 설정 화면을 열 수 없습니다."), Toast.LENGTH_SHORT).show();
        }
    }

    private static String rateLabel(int mode) {
        if (mode < 0) return "—";
        if (mode >= DeviceOptions.HZ.size()) return tr("기타 정책");
        return mode == 0 ? tr("자동") : DeviceOptions.HZ.get(mode) + " Hz";
    }

    private void chooseRate(App app, int before) {
        List<Integer> modes = new ArrayList<>(List.of(0));
        Arrays.stream(activity.getDisplay().getSupportedModes()).mapToInt(m -> Math.round(m.getRefreshRate()))
                .distinct().sorted().map(DeviceOptions.HZ::indexOf).filter(id -> id > 0).forEach(modes::add);
        List<Popup.Row> rows = modes.stream().map(mode -> new Popup.Row(rateLabel(mode), null)).toList();
        new Popup(activity, R.drawable.nav_display, R.color.display_folder, tr("주사율")).note(app.label)
                .pick(rows, modes.indexOf(before), index -> setRate(app, before, modes.get(index))).cancel().show();
    }

    private void setRate(App app, int before, int mode) {
        if (!ready || busy) return;
        String change = "rate " + app.pkg;
        start(change);
        worker.execute(() -> {
            try {
                root.tool("rate " + app.pkg + " " + before + " " + mode);
                activity.runOnUiThread(() -> {
                    rates.put(app.pkg, mode);
                    done(change, app.label + " · " + rateLabel(mode) + (mode == 0 ? tr(" · 시스템 정책을 따릅니다.")
                            : lab ? tr(" 적용. 재부팅 후에도 유지하려면 Vector에서 Spectrum이 켜져 있어야 합니다.")
                            : tr(" 적용. 일반 빌드에서는 재부팅 후 유지되지 않습니다.")));
                });
            } catch (IOException | InterruptedException e) {
                activity.runOnUiThread(() -> done(change, e.getMessage()));
            }
        });
    }

    private void setAudio(App app, boolean on) {
        if (!ready || busy || audio == null) return;
        String change = "audio " + app.pkg;
        start(change);
        worker.execute(() -> {
            String message = tr("%s 저지연 오디오 %s · 일부는 재부팅 후 반영됩니다.", app.label, on ? tr("허용") : tr("해제"));
            AudioStore.State after = null;
            try {
                AudioStore.State before = savedAudio;
                if (before == null) throw new IOException(tr("오디오 정책을 읽을 수 없습니다."));
                store.save(before, app.pkg, on);
            } catch (IOException | InterruptedException e) {
                message = e.getMessage();
            }
            try {
                after = store.load();
            } catch (IOException | InterruptedException e) {
                message = e.getMessage();
            }
            savedAudio = after;
            String result = message;
            AudioStore.State verified = after;
            activity.runOnUiThread(() -> {
                audio = verified;
                done(change, result);
            });
        });
    }
}
