package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Intent;
import android.graphics.Insets;
import android.media.MediaDrm;
import android.media.UnsupportedSchemeException;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import dev.opd.spectrum.google.HookTargets;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

public final class MainActivity extends HostActivity {
    private RootControl root;
    /** The notice about missing modules shows once each time the app starts. */
    private static boolean warned;
    private TextView status, details, gpu;
    private Button check, pageCheck, kernelsu, restore;
    private LinearLayout choose;
    private boolean supported;
    /** Back from the background with nothing picked, so what is on the screen may be old. */
    private boolean returned;
    private Switch ifpc;
    private Gpu lastGpu;
    private AppsPanel apps;
    private ToolsPanel tools;
    private Dashboard dashboard;
    private SettingsPanel settings;
    private LoadingState loading;
    private View actions;
    private LinearLayout screen;
    private OpdPanel opd;
    private int selected = R.id.homeTab, previous = View.NO_ID;
    /** Second Back before this time closes the app; 0 means the first Back has not been pressed. */
    private long closeUntil;
    /** Last touch in window coordinates, or null before any real touch. */
    private float[] lastTouch;
    /** The touch point for the reveal of the menu leaving through Back, or null for the exit button. */
    private float[] backAt;
    private final OnBackAnimationCallback back = new OnBackAnimationCallback() {
        @Override public void onBackStarted(BackEvent event) { rememberBackTouch(event); }
        @Override public void onBackProgressed(BackEvent event) { rememberBackTouch(event); }
        @Override public void onBackCancelled() {}
        @Override public void onBackInvoked() { back(); }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT < 35) getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        screen = findViewById(R.id.screen);
        WallpaperBackdrop.attach(this, screen);
        View loadingView = findViewById(R.id.loading);
        TextView loadingText = findViewById(R.id.loadingText);
        loading = new LoadingState(R.id.homeTab, R.id.appsTab,
                show -> {
                    loadingView.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (!show) loadingText.setText(R.string.loading);
                });
        if (savedInstanceState != null) previous = savedInstanceState.getInt("beforeOpd", View.NO_ID);
        setupNavigation(screen);
        paintReboot();
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left, 0, bars.right, bars.bottom); // The pages reach behind the status bar.
            int top = bars.top + getResources().getDimensionPixelSize(R.dimen.space_s);
            this.<PageScroll>findViewById(R.id.content).setStatusBar(bars.top);
            View list = findViewById(R.id.appsPage);
            list.setPadding(list.getPaddingLeft(), top, list.getPaddingRight(), list.getPaddingBottom());
            if (getResources().getBoolean(R.bool.wide)) {
                View rail = findViewById(R.id.navigation);
                ((LinearLayout.LayoutParams) rail.getLayoutParams()).topMargin = top;
                rail.requestLayout();
            }
            return insets;
        });
        TextView device = findViewById(R.id.device);
        device.setText(getString(R.string.device, Build.MODEL, Build.VERSION.RELEASE));
        ((TextView) findViewById(R.id.firmware)).setText(Build.DISPLAY);
        root = new RootControl(this);
        SupportCard support = new SupportCard(this, () -> tools.versions.update(), done -> dashboard.diagnose(done));
        status = findViewById(R.id.status);
        details = findViewById(R.id.details);
        Controls.fill(findViewById(R.id.kernelsu), R.color.action_blue);
        gpu = findViewById(R.id.gpu);
        actions = findViewById(R.id.actions);
        choose = findViewById(R.id.choose);
        restore = findViewById(R.id.restore);
        check = findViewById(R.id.check);
        pageCheck = findViewById(R.id.pageCheck);
        kernelsu = findViewById(R.id.kernelsu);
        pageCheck.setOnClickListener(v -> check.performClick());
        ifpc = Controls.toggle(findViewById(R.id.gpuCard), getString(R.string.ifpc) + "\n" + getString(R.string.ifpc_warn)
                + " (" + getString(R.string.default_on) + ")", on -> refresh(true, null, () -> root.toggleIfpc(lastGpu)));
        ifpc.setVisibility(View.GONE);
        Controls.info(findViewById(R.id.floorTitle), R.string.gpu_info);
        findViewById(R.id.gpuCard).setTag(R.string.floor);
        ((TextView) findViewById(R.id.gpuNotice)).setText(Controls.warn(this, "", R.string.notice));
        Controls.info(findViewById(R.id.appsTitle), R.string.apps_info);
        RadioGroup tabs = findViewById(R.id.tabs);
        Runnable openApps = () -> tabs.check(R.id.appsTab);
        apps = new AppsPanel(this, RootControl.WORK, root, loading::apps);
        tools = new ToolsPanel(this, RootControl.WORK, root, openApps, apps::syncBackground, loading::tools);
        apps.onBackground(tools::syncBackground);
        tools.onHideRoot(apps::syncHideRoot);
        settings = new SettingsPanel(this, RootControl.WORK, () -> dashboard.recommend(), () -> dashboard.uninstall(), support::report);
        dashboard = new Dashboard(this, RootControl.WORK, root, state -> show(state, null), loading::dashboard);
        findViewById(R.id.softReboot).setOnClickListener(v -> askSoftReboot(""));
        findViewById(R.id.optionSearch).setOnClickListener(v -> OptionSearch.open(this));
        check.setOnClickListener(v -> {
            readDrm();
            refresh(false, null, null);
        });
        if (developer()) showDeveloper();
        if (savedInstanceState == null) {
            openTab(getIntent());
            settings.look();
        }
        if (Updates.finished(this)) askSoftReboot(tr("새 버전을 설치했습니다. 바뀐 기능을 모두 적용하려면 소프트 재부팅이 필요합니다.\n\n"));
        check.performClick(); // KernelSU keeps an earlier approval, so opening the app is enough.
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
            rememberTouch(event.getX(), event.getY());
        return super.dispatchTouchEvent(event);
    }

    private void rememberTouch(float x, float y) {
        if (Float.isFinite(x) && Float.isFinite(y) && !(x == 0f && y == 0f)) lastTouch = new float[]{x, y};
    }

    private void rememberBackTouch(BackEvent event) {
        float x = event.getTouchX(), y = event.getTouchY();
        if (!Float.isFinite(x) || !Float.isFinite(y) || (x == 0f && y == 0f)) return;
        View decor = getWindow().getDecorView();
        int[] at = new int[2];
        decor.getLocationOnScreen(at);
        x -= at[0];
        y -= at[1];
        if (!Float.isFinite(x) || !Float.isFinite(y) || x < 0 || y < 0 || x >= decor.getWidth() || y >= decor.getHeight()) return;
        rememberTouch(x, y);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("beforeOpd", previous);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openTab(intent);
    }

    /** The Settings page names the tab that holds what it can't show itself. */
    private void openTab(Intent intent) {
        String name = intent.getStringExtra("tab");
        int tab = name == null ? 0 : tab(name);
        RadioGroup tabs = findViewById(R.id.tabs);
        if (tab != 0 && tabs.findViewById(tab) != null) tabs.check(tab);
    }

    static int tab(String name) {
        return switch (name) {
            case "home" -> R.id.homeTab;
            case "global" -> R.id.globalTab;
            case "google" -> R.id.googleTab;
            case "apps" -> R.id.appsTab;
            case "links" -> R.id.linksTab;
            case "launcher" -> R.id.launcherTab;
            case "display" -> R.id.displayTab;
            case "bar" -> R.id.barTab;
            case "audio" -> R.id.audioTab;
            case "input" -> R.id.inputTab;
            case "performance" -> R.id.performanceTab;
            case "system" -> R.id.systemTab;
            default -> 0;
        };
    }

    @Override boolean developer() {
        return getPreferences(MODE_PRIVATE).getBoolean("developer", false);
    }

    /** Turned off, the tab stays until another one is opened. The switch on its page also turns its features off. */
    @Override void developer(boolean on) {
        getPreferences(MODE_PRIVATE).edit().putBoolean("developer", on).apply();
        if (!on) return;
        tools.developer.setChecked(true);
        showDeveloper();
        View tab = findViewById(R.id.developerTab);
        tab.post(() -> reveal(tab)); // Once it has its place.
    }

    private void showDeveloper() {
        View tab = findViewById(R.id.developerTab);
        if (tab != null && !OpdPanel.page(selected)) tab.setVisibility(View.VISIBLE); // Its features only exist in the codecLab build.
    }

    @Override protected void onRestart() {
        super.onRestart();
        returned = true;
        settings.look();
    }

    @Override protected void onStart() {
        super.onStart();
        WallpaperBackdrop.refreshIfChanged(this, screen);
    }

    @Override protected void onResume() {
        super.onResume();
        boolean reload = returned && check.isEnabled(); // Otherwise a check or a GPU change is still running.
        returned = false;
        if (reload) {
            tools.reopen();
            refresh(supported, null, null); // Also reads the overview or the app list again if it is open.
        } else if (findViewById(R.id.homePage).getVisibility() == View.VISIBLE) dashboard.onReturn();
        else if (findViewById(R.id.googlePage).getVisibility() == View.VISIBLE) tools.open(R.id.googleTab);
        else if (findViewById(R.id.globalPage).getVisibility() == View.VISIBLE) tools.open(R.id.globalTab);
        else if (findViewById(R.id.launcherPage).getVisibility() == View.VISIBLE) tools.open(R.id.launcherTab); // The launcher's settings change it too.
    }

    @Override protected void onDestroy() {
        if (opd != null) opd.style.cancelReveal();
        tools.close();
        super.onDestroy();
    }

    /** Shows which of the {@code total} settings is being changed in the loading mark. */
    @Override SettingsBackup.Root counting(RootControl root, int total) {
        Set<String> started = new HashSet<>(); // Some take more than one action.
        return new SettingsBackup.Root() {
            @Override public String tool(String action) throws IOException, InterruptedException {
                return root.setting(action);
            }

            @Override public void changing(List<String> keys) {
                started.addAll(keys);
                String text = getString(R.string.loading_count, Math.min(started.size(), total), total);
                runOnUiThread(() -> ((TextView) findViewById(R.id.loadingText)).setText(text));
            }
        };
    }

    @Override void askSoftReboot(String key, String reason) {
        if (!reason.isEmpty()) needsReboot(key, true);
        String note = reason;
        if (reason.isEmpty() && RebootNeeded.any(this)) note = tr("바꾼 옵션 중 소프트 재부팅해야 적용되는 것이 있습니다.") + "\n\n";
        new Popup(this, R.drawable.nav_reboot, R.color.system_folder, getString(R.string.soft_reboot_ask))
                .message(note + getString(R.string.soft_reboot_notice))
                .button(getString(reason.isEmpty() ? android.R.string.cancel : R.string.later), () -> Updates.seen(this))
                .onCancel(() -> Updates.seen(this))
                .primary(getString(R.string.soft_reboot), () -> {
                    Updates.seen(this);
                    softReboot();
                }).show();
    }

    @Override void needsReboot(String key, boolean needed) {
        RebootNeeded.set(this, key, needed);
        paintReboot();
    }

    /** The navigation button shows a pending soft reboot by state, not only by colour. */
    private void paintReboot() {
        Button button = findViewById(R.id.softReboot);
        if (button == null) return;
        boolean needed = RebootNeeded.any(this);
        String name = needed ? tr("소프트 재부팅 필요") : getString(R.string.soft_reboot);
        button.setActivated(needed);
        button.setContentDescription(name);
        button.setTooltipText(needed ? name : null);
    }

    private void softReboot() {
        root(root::softReboot, () -> Toast.makeText(this, tr("소프트 재부팅을 시작합니다…"), Toast.LENGTH_LONG).show());
    }

    private void root(Step step, Runnable done) {
        RootControl.WORK.execute(() -> {
            String error = null;
            try {
                step.run();
            } catch (IOException | InterruptedException e) {
                error = String.valueOf(e.getMessage());
            }
            String problem = error;
            runOnUiThread(() -> {
                kernelsu.setEnabled(true);
                if (isDestroyed()) return;
                if (problem == null) done.run();
                else new Popup(this, R.drawable.nav_reboot, R.color.system_folder, tr("완료하지 못했습니다"))
                        .message(problem).primary(tr("닫기"), () -> {}).show();
            });
        });
    }

    private void readDrm() {
        TextView drm = findViewById(R.id.drm);
        RootControl.WORK.execute(() -> {
            String level = widevine();
            runOnUiThread(() -> drm.setText(level));
        });
    }

    private void setupNavigation(LinearLayout screen) {
        View content = findViewById(R.id.pages);
        ScrollView scroll = findViewById(R.id.content);
        RadioGroup tabs = findViewById(R.id.tabs);
        LinearLayout fixed = findViewById(R.id.fixed);
        if (!BuildConfig.BUILD_TYPE.equals("codecLab")) for (int empty : new int[]{R.id.globalTab, R.id.linksTab, R.id.launcherTab, R.id.systemTab, R.id.developerTab})
            tabs.removeView(findViewById(empty));
        else for (int i = 0; i < tabs.getChildCount(); i++) {
            View item = tabs.getChildAt(i);
            if (!Firmware.showsTab(item.getId())) item.setVisibility(View.GONE);
        }
        if (getResources().getBoolean(R.bool.wide)) {
            screen.setOrientation(LinearLayout.HORIZONTAL);
            screen.bringChildToFront(content);
            content.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
            NavigationRail rail = findViewById(R.id.rail);
            rail.setupVertical(findViewById(R.id.navigation), tabs, fixed);
            content.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                int inset = Math.max(0, (r - l - getResources().getDimensionPixelSize(R.dimen.content_max_width)) / 2);
                if (v.getPaddingLeft() != inset || v.getPaddingRight() != inset) v.setPadding(inset, 0, inset, 0);
            });
        } else {
            ScrollView navigation = findViewById(R.id.rail);
            navigation.removeView(tabs);
            HorizontalScrollView strip = new HorizontalScrollView(this);
            strip.setHorizontalScrollBarEnabled(false);
            strip.setFillViewport(true);
            navigation.addView(strip);
            strip.addView(tabs, -2, -2);
            int width = getResources().getDimensionPixelSize(R.dimen.nav_item_width);
            for (int i = 0; i < tabs.getChildCount(); i++) {
                tabs.getChildAt(i).setLayoutParams(new RadioGroup.LayoutParams(width, -2));
            }
            for (int i = 0; i < fixed.getChildCount(); i++) { // Leaves the tabs most of the bar.
                TextView item = (TextView) fixed.getChildAt(i);
                item.setContentDescription(item.getText());
                NavigationRail.iconOnly(item);
                item.getLayoutParams().width = getResources().getDimensionPixelSize(R.dimen.size_touch);
            }
        }
        findViewById(R.id.opdExit).setOnClickListener(v -> leaveOpd());
        List<RadioButton> below = List.of(findViewById(R.id.settingsTab), findViewById(R.id.licensesTab)); // The scrolling tabs' group doesn't reach them.
        IntConsumer show = checked -> {
            boolean inside = OpdPanel.page(checked);
            boolean changeMenu = inside != OpdPanel.page(selected);
            Runnable startReveal = null;
            if (changeMenu) {
                if (inside) {
                    if (previous == View.NO_ID) previous = selected;
                    if (opd == null) opd = new OpdPanel(this, root);
                    startReveal = opd.style.prepareReveal(screen, findViewById(R.id.opdTab), null);
                    opd.open(supported);
                } else {
                    startReveal = opd.style.prepareReveal(screen, findViewById(R.id.opdExit), backAt);
                    previous = View.NO_ID;
                }
                NavigationRail.rename(findViewById(R.id.opdTab), getString(inside ? R.string.opd_home : R.string.opd),
                        getDrawable(inside ? R.drawable.opd_home : R.drawable.nav_opd));
                opd.style.frame(screen, inside);
                for (int i = 0; i < tabs.getChildCount(); i++) {
                    View item = tabs.getChildAt(i);
                    int id = item.getId();
                    boolean visible = inside ? OpdPanel.page(id) : !OpdPanel.page(id) || id == R.id.opdTab;
                    if (!Firmware.showsTab(id)) visible = false;
                    if (id == R.id.developerTab && !developer()) visible = false;
                    item.setVisibility(visible ? View.VISIBLE : View.GONE);
                }
                for (int i = 0; i < fixed.getChildCount(); i++) {
                    View item = fixed.getChildAt(i);
                    item.setVisibility(inside == (item.getId() == R.id.opdExit) ? View.VISIBLE : View.GONE);
                }
            }
            selected = checked;
            for (int[] page : PAGES) findViewById(page[1]).setVisibility(page[0] == checked ? View.VISIBLE : View.GONE);
            View tab = tabs.findViewById(checked), developer = findViewById(R.id.developerTab);
            if (developer != null && checked != R.id.developerTab && !developer()) developer.setVisibility(View.GONE);
            if (tab != null) {
                if (changeMenu) tab.post(() -> { if (selected == checked) reveal(tab); });
                else reveal(tab);
            }
            scroll.setVisibility(checked == R.id.appsTab ? View.GONE : View.VISIBLE);
            pageCheck.setVisibility(checked == R.id.homeTab || checked == R.id.appsTab || checked == R.id.settingsTab || checked == R.id.licensesTab || inside || supported ? View.GONE : View.VISIBLE);
            if (checked != R.id.appsTab) {
                getWindow().getInsetsController().hide(WindowInsets.Type.ime());
                scroll.scrollTo(0, 0);
            }
            if (startReveal != null) startReveal.run();
            loading.batch(() -> {
                loading.tab(checked);
                tools.open(checked);
                if (checked == R.id.homeTab) dashboard.onReturn();
                else dashboard.onLeave();
                if (checked == R.id.appsTab) apps.open();
            });
        };
        tabs.setOnCheckedChangeListener((group, checked) -> {
            RadioButton tab = group.findViewById(checked);
            if (tab == null || !tab.isChecked()) return; // clearCheck reports the old tab once more.
            for (RadioButton other : below) other.setChecked(false);
            show.accept(checked);
        });
        for (RadioButton tab : below) tab.setOnCheckedChangeListener((button, on) -> {
            if (!on) return;
            tabs.clearCheck();
            for (RadioButton other : below) if (other != tab) other.setChecked(false);
            show.accept(tab.getId());
        });
    }

    void back() {
        if (OpdPanel.page(selected)) {
            closeUntil = 0;
            backAt = lastTouch;
            leaveOpd();
            backAt = null;
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now < closeUntil) finish();
        else {
            closeUntil = now + 2000;
            Toast.makeText(this, tr("한 번 더 누르면 앱을 닫습니다."), Toast.LENGTH_SHORT).show();
        }
    }

    private void leaveOpd() {
        RadioButton target = findViewById(previous);
        if (target == null || previous == R.id.developerTab && !developer()) target = findViewById(R.id.homeTab);
        target.setChecked(true);
    }

    /** Scrolls the bar to the tab. */
    private static void reveal(View tab) {
        tab.requestRectangleOnScreen(new android.graphics.Rect(0, 0, tab.getWidth(), tab.getHeight()));
    }

    @Override void reloadApps() {
        apps.reload();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        returned = false; // Reading the page again would clear what the picked file has to say.
        if (requestCode == FontControls.REQUEST) tools.preview(data.getData());
        if (requestCode == ToolsPanel.LENS_REQUEST) tools.searchImage(data.getData());
        if (requestCode == SettingsBackupControls.SAVE_REQUEST) tools.saveSettings(data.getData());
        if (requestCode == SettingsBackupControls.LOAD_REQUEST) tools.loadSettings(data.getData());
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        tools.permissionAnswered(requestCode);
    }

    static String widevine() {
        UUID scheme = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed");
        try (MediaDrm drm = new MediaDrm(scheme)) {
            String level = drm.getPropertyString("securityLevel");
            return level.isBlank() ? tr("확인 불가") : level;
        } catch (UnsupportedSchemeException | RuntimeException unavailable) {
            return tr("확인 불가");
        }
    }

    private void lockChanges() {
        supported = false;
        actions.setVisibility(View.GONE);
        ifpc.setVisibility(View.GONE);
        dashboard.update(null);
        apps.setReady(false);
        tools.setReady(false);
        if (OpdPanel.page(selected)) opd.open(false);
    }

    private interface Step { void run() throws IOException, InterruptedException; }

    /** Runs the change, if any, then reads everything back. {@code keep} leaves the pages usable meanwhile, {@code target} is the clock it sets, or null. */
    private void refresh(boolean keep, Integer target, Step change) {
        if (change == null) loading.refreshing(true);
        if (keep) gpuWorking(true);
        else lockChanges();
        check.setEnabled(false);
        pageCheck.setEnabled(false);
        status.setText(change == null ? tr("루트 확인 중…") : tr("GPU 설정 변경 중…"));
        details.setText(tr("권한 요청이 뜨면 루트 관리자에서 승인 여부를 선택하세요."));
        RootControl.WORK.execute(() -> {
            try {
                if (change != null) change.run();
                RootControl.State state = root.inspect();
                runOnUiThread(() -> show(state, target));
            } catch (IOException | InterruptedException e) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    gpuWorking(false);
                    lockChanges(); // Don't reuse the old GPU state.
                    tools.versions.modules(null);
                    loading.refreshing(false);
                    status.setText(change == null ? tr("루트 확인 실패") : tr("변경 결과 확인 필요"));
                    details.setText(e.getMessage());
                    offerKernelSu();
                    gpu.setText(change == null ? getString(R.string.unavailable)
                            : status.getText() + "\n" + details.getText());
                    check.setText(R.string.again);
                    check.setEnabled(true);
                    pageCheck.setEnabled(true);
                    pageCheck.setText(R.string.again);
                    if (!findViewById(R.id.homePage).isShown() && !OpdPanel.page(selected)) pageCheck.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    /** Where root is allowed, or where to get it. Coming back checks again. */
    private void offerKernelSu() {
        next(manager() != null ? tr("KernelSU 열기") : tr("KernelSU 받기"), this::openKernelSu);
    }

    private Intent manager() {
        return Stream.of("me.weishu.kernelsu", "com.rifsxd.ksunext", "com.sukisu.ultra")
                .map(getPackageManager()::getLaunchIntentForPackage).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private void openKernelSu() {
        Intent manager = manager();
        if (manager == null) SettingsPanel.browse(this, "https://github.com/tiann/KernelSU");
        else startActivity(manager);
    }

    /** The one thing to do now, beside the root state. */
    private void next(String label, Runnable action) {
        kernelsu.setText(label);
        kernelsu.setOnClickListener(v -> action.run());
        kernelsu.setVisibility(View.VISIBLE);
    }

    /** From root to running hooks, one step at a time. */
    private void guide(RootControl.State state) {
        switch (state.step()) {
            case INSTALL -> {
                status.setText(R.string.modules_title);
                next(tr("설치 방법"), () -> installModules(state));
            }
            case REBOOT -> {
                status.setText(tr("소프트 재부팅이 필요합니다"));
                details.setText(tr("모듈은 설치됐지만 아직 실행되지 않았습니다."));
                next(getString(R.string.soft_reboot), () -> askSoftReboot(""));
            }
            case ENABLE -> {
                status.setText(tr("Vector에서 Spectrum이 꺼져 있습니다"));
                details.setText(tr("켜고 소프트 재부팅하면 기능을 쓸 수 있습니다."));
                next(tr("켜기"), this::enable);
            }
            case NONE -> {}
        }
    }

    private void installModules(RootControl.State state) {
        Popup popup = new Popup(this, R.drawable.nav_home, R.color.system_folder, getString(R.string.modules_title))
                .note(state.modules()).message(getString(R.string.modules_missing));
        for (String name : state.absent()) popup.button(tr("%s 받기", name), () -> SettingsPanel.browse(this, "https://github.com/"
                + (name.equals("Vector") ? "JingMatrix/Vector" : "Dr-TSNG/ZygiskNext") + "/releases/latest"));
        if (manager() != null) popup.primary(tr("KernelSU 열기"), this::openKernelSu);
        else popup.primary(tr("닫기"), () -> {});
        popup.show();
    }

    private void enable() {
        kernelsu.setEnabled(false);
        root(() -> root.addTargets(List.of(HookTargets.SYSTEM)), () -> {
            askSoftReboot(tr("Vector에서 Spectrum을 켰습니다. 소프트 재부팅하면 동작합니다.\n\n"));
            check.performClick();
        });
    }

    /** A GPU change holds only its own card. */
    private void gpuWorking(boolean on) {
        Controls.loading(findViewById(R.id.floorTitle), on);
        Controls.enable(actions, !on);
        ifpc.setEnabled(!on);
    }

    private void show(RootControl.State state, Integer target) {
        if (isDestroyed()) return;
        gpuWorking(false);
        if (state == null) { // The dashboard could not verify a change. Don't reuse the old GPU or root state.
            lockChanges();
            loading.refreshing(false);
            status.setText(tr("변경 결과 확인 필요"));
            details.setText(tr("루트와 기기 상태를 다시 확인하세요."));
            gpu.setText(R.string.unavailable);
            if (!findViewById(R.id.homePage).isShown() && !OpdPanel.page(selected)) pageCheck.setVisibility(View.VISIBLE);
            return;
        }
        WallpaperBackdrop.refreshIfChanged(this, screen);
        status.setText(tr("루트 권한 승인됨"));
        kernelsu.setVisibility(View.GONE);
        details.setText(state.supported() ? state.modules().replace("\n", "   /   ") : state.note());
        if (state.supported() && BuildConfig.BUILD_TYPE.equals("codecLab")) guide(state);
        dashboard.update(state);
        tools.versions.modules(state.missing());
        if (state.step() == RootControl.Step.INSTALL && state.supported() && !warned && BuildConfig.BUILD_TYPE.equals("codecLab")) {
            warned = true;
            installModules(state);
        }
        check.setText(R.string.again);
        check.setEnabled(true);
        supported = state.supported();
        pageCheck.setEnabled(true);
        pageCheck.setText(R.string.again);
        if (supported) pageCheck.setVisibility(View.GONE);
        apps.setReady(state.supported());
        tools.setReady(state.supported());
        if (OpdPanel.page(selected)) opd.open(supported);
        loading.refreshing(false);
        actions.setVisibility(View.GONE);
        ifpc.setVisibility(View.GONE);
        Gpu current = lastGpu = state.gpu();
        if (current == null) {
            gpu.setText(state.note());
            return;
        }
        if (current.ifpc() >= 0) {
            ifpc.setChecked(current.ifpc() == 1);
            ifpc.setVisibility(View.VISIBLE);
        }
        String result = target == null ? "" : current.floor() == target ? tr("변경 확인됨\n") : tr("변경한 값이 유지되지 않았습니다.\n");
        gpu.setText(getString(R.string.gpu_values, result, Gpu.label(current.floor()), Gpu.label(state.original())));
        boolean noPresets = current.choices().size() == 1 && current.floor() == Gpu.AUTO;
        if (noPresets) gpu.append(getString(R.string.no_presets));
        if (noPresets && current.floor() == state.original()) return;
        actions.setVisibility(View.VISIBLE);
        choose.setVisibility(noPresets ? View.GONE : View.VISIBLE);
        choose.removeAllViews();
        LinearLayout row = Controls.row(choose);
        for (int mhz : current.choices()) {
            Button option = Controls.button(row, Gpu.label(mhz), () -> {
                if (mhz != current.floor()) confirm(state, mhz);
            });
            Controls.highlight(option, mhz == current.floor());
        }
        restore.setVisibility(current.floor() == state.original() ? View.GONE : View.VISIBLE);
        restore.setOnClickListener(v -> confirm(state, state.original()));
    }

    private void confirm(RootControl.State state, int target) {
        new Popup(this, R.drawable.nav_gpu, R.color.gpu_folder, getString(R.string.floor))
                .note(Gpu.label(state.gpu().floor()) + " → " + Gpu.label(target))
                .message(Controls.warn(this, "", R.string.notice))
                .cancel().primary(tr("적용"), () -> refresh(true, target, () -> root.change(state, target))).show();
    }
}
