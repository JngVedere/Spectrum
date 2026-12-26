package dev.opd.spectrum;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.NetflixPresets;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class Dashboard {
    private static final int FLOOR = 1025;
    private static final boolean LAB = BuildConfig.BUILD_TYPE.equals("codecLab");
    private final Activity activity;
    private final Executor worker;
    private final RootControl root;
    private final LinearLayout summary, sections;
    private final RadioGroup tabs;
    private final int columns;
    private LinearLayout row;
    private final Consumer<RootControl.State> changed;
    private final Consumer<Boolean> onLoading;
    private int active, off, unknown;
    private volatile int generation;
    /** {@code quiet}: the read after a change leaves the other switches usable. */
    private boolean reading, quiet;
    /** Names of the cards with a change on the way. Changes still run one after another. */
    private final Set<String> working = new HashSet<>();
    private static final List<String> READS = List.of(LAB ? "dashboard" : "google", "font", "lhdc", "wifi status");
    /** By tool action; null or missing while unknown. */
    private Map<String, String> values = Map.of();
    private RootControl.State state;

    private interface Change { void set(boolean on) throws IOException, InterruptedException; }

    Dashboard(Activity activity, Executor worker, RootControl root, Consumer<RootControl.State> changed, Consumer<Boolean> onLoading) {
        this.activity = activity;
        this.worker = worker;
        this.root = root;
        this.changed = changed;
        this.onLoading = onLoading;
        summary = activity.findViewById(R.id.summary);
        sections = activity.findViewById(R.id.sections);
        tabs = activity.findViewById(R.id.tabs);
        int width = activity.getResources().getConfiguration().screenWidthDp;
        LinearLayout.LayoutParams rail = (LinearLayout.LayoutParams) activity.findViewById(R.id.navigation).getLayoutParams();
        int usable = width - (rail.width > 0 ? Math.round((rail.width + rail.leftMargin + rail.rightMargin)
                / activity.getResources().getDisplayMetrics().density) : 0);
        columns = usable >= 1000 ? 3 : usable >= 560 ? 2 : 1;
    }

    void onReturn() {
        if (!reading && state != null && state.supported()) update(state);
    }

    void onLeave() {
        generation++; // Stop queued reads, never interrupt a confirmed change.
        reading = false;
        syncLoading();
    }

    private void syncLoading() {
        onLoading.accept(reading);
    }

    void update(RootControl.State next) {
        state = next;
        int request = ++generation;
        if (next == null || !next.supported()) {
            reading = false;
            values = Map.of();
            render();
            syncLoading();
            return;
        }
        if (tabs.getCheckedRadioButtonId() != R.id.homeTab) {
            reading = false;
            syncLoading();
            return;
        }
        // Keep the last values visible but don't accept changes based on them.
        reading |= !quiet;
        syncLoading();
        worker.execute(() -> {
            Map<String, String> read = new HashMap<>();
            for (String key : READS) {
                if (generation != request || activity.isDestroyed()) return;
                try {
                    switch (key) {
                        case "dashboard" -> read.putAll(root.dashboard());
                        case "font", "lhdc" -> read.put(key, root.overlay(key + " status", null));
                        default -> read.put(key, root.tool(key));
                    }
                } catch (IOException unavailable) {
                    // A missing result stays unknown, not off. Still check independent sources.
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            activity.runOnUiThread(() -> {
                if (generation != request || activity.isDestroyed()) return;
                reading = false;
                values = read;
                render();
                syncLoading();
            });
        });
    }

    private void apply(Switch control, Change change, boolean on) {
        String name = control.getContentDescription().toString();
        if (working.contains(name)) return;
        if (reading || state == null || !state.supported()) {
            Toast.makeText(activity, R.string.loading, Toast.LENGTH_SHORT).show();
            return;
        }
        working.add(name);
        generation++; // The read after this change covers an earlier one.
        control.setEnabled(false);
        Controls.loading(control, true);
        worker.execute(() -> {
            String error = null;
            RootControl.State next = null;
            try {
                change.set(on);
            } catch (MissingTargets missing) {
                activity.runOnUiThread(() -> askTargets(missing, control, change));
                return;
            } catch (IOException | InterruptedException e) {
                error = String.valueOf(e.getMessage());
            }
            try {
                next = root.inspect();
            } catch (IOException | InterruptedException e) {
                error = String.valueOf(e.getMessage());
            }
            String message = error;
            RootControl.State result = next;
            activity.runOnUiThread(() -> {
                working.remove(name);
                if (activity.isDestroyed()) return;
                if (message != null) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                quiet = true;
                changed.accept(result);
                quiet = false;
            });
        });
    }

    /** Nothing was changed yet; the switch already shows its old position. */
    private void askTargets(MissingTargets missing, Switch control, Change change) {
        String name = control.getContentDescription().toString();
        missing.ask(activity, () -> {
            working.remove(name);
            apply(control, on -> {
                root.addTargets(missing.targets);
                change.set(on);
                if (missing.reboot()) activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed()) ((MainActivity) activity).askSoftReboot("Vector 대상을 추가했습니다. 소프트 재부팅하면 동작합니다.\n\n");
                });
            }, true);
        }, () -> {
            working.remove(name);
            quiet = true;
            update(state);
            quiet = false;
        });
    }

    /** Volume keys need no root, only the accessibility service the user turns on. */
    private void volume(boolean fine, boolean on) {
        SharedPreferences prefs = activity.getSharedPreferences(VolumeKeys.PREFS, Activity.MODE_PRIVATE);
        SharedPreferences.Editor edit = prefs.edit();
        int steps = prefs.getInt("steps", 0);
        if (!fine) edit.putBoolean("block", on);
        else if (!on) edit.putInt("last", steps).putInt("steps", 0);
        else if (steps == 0) edit.putInt("steps", Math.max(20, prefs.getInt("last", 100)));
        edit.apply();
        render();
        if (on && !VolumeKeys.enabled(activity)) {
            Toast.makeText(activity, "접근성 설정에서 Spectrum 볼륨 키 서비스를 켜야 동작합니다.", Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    private void render() {
        sections.removeAllViews();
        summary.removeAllViews();
        active = off = unknown = 0;
        RootControl.State now = state;
        Gpu gpu = now == null ? null : now.gpu();
        String wifi = values.get("wifi status"), codec = values.get("lhdc"), google = values.get("google"),
                netflix = values.get("netflix"), panel = values.get("panel"), power = values.get("double");
        if (LAB && google != null) guard(google);
        if (LAB) {
            section("글로벌화", R.drawable.nav_global, R.color.global_folder, R.id.globalTab);
            card("한국어 보완", help(R.string.korean_help),
                    toggle(values.get("korean")), R.id.globalTab, R.string.korean_title, change(on -> root.tool("koreanset " + (on ? 1 : 0))));
            integration(GoogleSettings.GUARD, "Google 앱 보호", "HeyTap 스토어가 Google 앱을 끄거나 숨기지 못하게 합니다.", R.id.globalTab);
            integration(GoogleSettings.GLOBAL, "앱에 글로벌판으로 알리기", "앱이 이 기기를 중국용으로 다루지 않게 합니다.", R.id.globalTab);
            integration(GoogleSettings.HOMEPAGE, "설정 첫 화면에 Google 서비스 표시", "설정 첫 화면에서 Google 서비스를 바로 엽니다.", R.id.globalTab);
        }
        section("Google", R.drawable.nav_google, R.color.google_folder, R.id.googleTab);
        if (LAB) {
            integration(GoogleSettings.CTS, "Circle to Search", help(R.string.cts_help), R.id.googleTab);
            integration(GoogleSettings.HOTWORD, "Hey Google", "음성으로 Google 어시스턴트를 호출합니다.", R.id.googleTab);
            integration(GoogleSettings.POWER_KEY, "전원 버튼 어시스턴트", "전원 버튼을 길게 눌러 어시스턴트를 호출합니다.", R.id.googleTab);
            integration(GoogleSettings.CORNER_ASSIST, "모서리 스와이프", "하단 모서리를 밀어 어시스턴트를 호출합니다.", R.id.googleTab);
        }
        card("Google 어시스턴트", help(R.string.google_assist_help),
                google == null || google.startsWith("unknown\n") ? "미확인" : google.startsWith("google\n") ? "켜짐" : "꺼짐",
                R.id.googleTab, R.string.google_assist_title, null);
        if (LAB) {
            section("기본 앱", R.drawable.nav_links, R.color.links_folder, R.id.linksTab);
            card("웹 링크를 기본 브라우저로", help(R.string.browser_help),
                    toggle(values.get("browser")), R.id.linksTab, R.string.browser_title, change(on -> root.tool("browserset " + (on ? 1 : 0))));
            card(activity.getString(R.string.market_title), help(R.string.market_help),
                    toggle(values.get("market")), R.id.linksTab, R.string.market_title, change(on -> root.tool("marketset " + (on ? 1 : 0))));
            section("홈 화면", R.drawable.nav_launcher, R.color.launcher_folder, R.id.launcherTab);
            card("위젯 모아보기에 앱 위젯", help(R.string.panel_help),
                    panel == null ? "미확인" : panel.equals("on") ? "켜짐" : "꺼짐", R.id.launcherTab, R.string.panel_title,
                    change(on -> root.tool("panelset " + (on ? 1 : 0))));
        }
        section("화면 및 테마", R.drawable.nav_display, R.color.display_folder, R.id.displayTab);
        card("앱별 주사율", help(R.string.rates_help), "앱별", R.id.appsTab, R.string.display_rates, null);
        String font = values.get("font");
        String fontName = "active".equals(font) ? ToolsPanel.savedFontName(activity) : "";
        card("시스템 글꼴", help(R.string.font_help) + (fontName.isEmpty() ? "" : "\n" + FontPreview.activeLabel(fontName)),
                overlayStatus(font), R.id.displayTab, R.string.font_title, null);
        if (LAB) {
            NetflixPresets.Preset nf = NetflixPresets.fromReport(netflix);
            card("Netflix HDR", help(R.string.netflix_help)
                            + (nf == null ? "" : "\n표시 기기 · " + nf.label()),
                    netflix == null ? "미확인" : nf != null ? "켜짐" : "꺼짐", R.id.displayTab, R.string.netflix_title,
                    change(on -> root.tool("nfset " + (on ? ToolsPanel.savedNetflix(activity) : "0"))));
        }
        section("오디오", R.drawable.nav_audio, R.color.audio_folder, R.id.audioTab);
        card("저지연 오디오", help(R.string.audio_help), "앱별", R.id.appsTab, R.string.audio_title, null);
        SharedPreferences prefs = activity.getSharedPreferences(VolumeKeys.PREFS, Activity.MODE_PRIVATE);
        boolean service = VolumeKeys.enabled(activity);
        int steps = prefs.getInt("steps", 0);
        String need = service ? "" : "\n접근성 서비스를 켜야 동작합니다.";
        card("미세 볼륨", (steps > 0 ? "음악 볼륨을 " + steps + "단계로 조절합니다." : "음악 볼륨을 더 잘게 조절합니다.") + need,
                service && steps > 0 ? "켜짐" : "꺼짐", R.id.audioTab, R.string.key_title, (v, on) -> volume(true, on));
        card("볼륨 올림 키 차단", "음악 재생 중 볼륨 올림 키 입력을 막습니다." + need,
                service && prefs.getBoolean("block", false) ? "켜짐" : "꺼짐", R.id.audioTab, R.string.key_title, (v, on) -> volume(false, on));
        card("Bluetooth 코덱", help(R.string.codecs_help), "확인", R.id.audioTab, R.string.codecs, null);
        card("LHDC v3 허용 목록", help(R.string.lhdc_help), overlayStatus(codec), R.id.audioTab, R.string.lhdc, null);
        section("버튼 및 입력", R.drawable.nav_controller, R.color.input_folder, R.id.inputTab);
        if (LAB) {
            card("전원 버튼 두 번 누르기", help(R.string.double_help) + (power == null || !power.startsWith("on") ? "" : "\n" + ToolsPanel.doubleState(activity, power)),
                    power == null ? "미확인" : power.startsWith("on") ? "켜짐" : "꺼짐", R.id.inputTab, R.string.power_title,
                    change(on -> root.tool("doubleset " + (on ? 1 : 0))));
        }
        card("컨트롤러 진동", help(R.string.pad_help), "테스트", R.id.inputTab, R.string.pad_title, null);
        section("성능", R.drawable.nav_gpu, R.color.gpu_folder, R.id.performanceTab);
        card("GPU 최소 클럭", gpu == null ? "GPU의 최소 동작 클럭을 설정합니다." : "현재 · " + MainActivity.label(gpu.floor())
                        + "\n켜면 " + FLOOR + " MHz, 끄면 시스템 자동",
                gpu == null ? "미확인" : gpu.floor() == Gpu.AUTO ? "꺼짐" : "켜짐", R.id.performanceTab, R.string.floor,
                gpu == null || !gpu.choices().contains(FLOOR) ? null : change(on -> root.change(now, on ? FLOOR : Gpu.AUTO)));
        card("프레임 간 절전", "프레임 사이에 GPU를 쉬게 해 배터리를 아낍니다.",
                gpu == null || gpu.ifpc() < 0 ? "미확인" : gpu.ifpc() == 1 ? "켜짐" : "꺼짐", R.id.performanceTab, R.string.ifpc_on,
                change(on -> root.toggleIfpc(gpu)));
        card("Wi-Fi 저지연 모드", help(R.string.wifi_help),
                switch (wifi == null ? "" : wifi) { case "4" -> "켜짐"; case "0" -> "꺼짐"; default -> "미확인"; },
                R.id.performanceTab, R.string.wifi_title, change(on -> root.tool("wifi " + (on ? "enabled" : "disabled"))));
        if (LAB) {
            section("시스템", R.drawable.nav_system, R.color.system_folder, R.id.systemTab);
            card("시스템 업데이트 막기", help(R.string.ota_help),
                    toggle(values.get("ota")), R.id.systemTab, R.string.ota_title, change(on -> root.tool("otaset " + (on ? 1 : 0))));
        }
        stat(active, "활성", activity.getColor(R.color.active));
        stat(off, "꺼짐", activity.getColor(R.color.inactive));
        stat(unknown, "미확인", activity.getColor(R.color.secondary_text));
    }

    /** Only shown while crash protection keeps hooks out of SystemUI. */
    private void guard(String google) {
        boolean paused = google.contains("\npaused=");
        if (!paused && !google.contains("\nretry=")) return;
        row = null;
        card(activity.getString(R.string.guard_title), (paused ? "시스템 UI가 반복해서 비정상 종료되어 Spectrum 기능 없이 실행 중입니다."
                        : "소프트 재부팅하면 Spectrum 기능이 다시 적용됩니다."),
                paused ? GoogleSettings.PAUSED : "재부팅 필요", 0, R.string.guard_title, paused ? change(on -> {
                    root.tool("guardretry");
                    activity.runOnUiThread(() -> {
                        if (!activity.isDestroyed()) ((MainActivity) activity).askSoftReboot("보호를 풀었습니다. 소프트 재부팅하면 기능이 다시 적용됩니다.\n\n");
                    });
                }) : null);
    }

    private static String toggle(String report) {
        return report == null ? "미확인" : report.lines().anyMatch("on"::equals) ? "켜짐" : "꺼짐";
    }

    private void integration(String key, String name, String detail, int tab) {
        String google = values.get("google");
        String raw = google == null ? null : GoogleSettings.parseGetprop(google).get(key);
        String working = google == null ? null : GoogleSettings.state(key, google);
        boolean paused = working != null && working.startsWith(GoogleSettings.PAUSED);
        card(name, detail + (working == null ? "" : "\n" + working),
                paused ? GoogleSettings.PAUSED : raw == null ? "미확인" : GoogleSettings.value(key, raw) == 1 ? "켜짐" : "꺼짐", tab, GoogleControls.card(key),
                paused ? null : change(on -> root.saveGoogle(key, on ? 1 : 0)));
    }

    private BiConsumer<Switch, Boolean> change(Change change) {
        return (control, on) -> apply(control, change, on);
    }

    private static String overlayStatus(String value) {
        return value == null ? "미확인" : value.startsWith("active") ? "켜짐" : "꺼짐";
    }

    private String help(int text) { return activity.getString(text); }

    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

    private void stat(int number, String label, int color) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.card);
        box.setPadding(dp(16), dp(12), dp(12), dp(12));
        TextView value = new TextView(activity);
        value.setText(String.valueOf(number));
        value.setTextColor(color);
        value.setTextSize(26);
        box.addView(value);
        TextView caption = new TextView(activity);
        caption.setText(label);
        caption.setTextSize(13);
        caption.setTextColor(activity.getColor(R.color.secondary_text));
        box.addView(caption);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        if (summary.getChildCount() > 0) p.setMarginStart(dp(12));
        summary.addView(box, p);
    }

    private void section(String title, int icon, int color, int tab) {
        row = null;
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(16), 0, 0);
        ImageView image = new ImageView(activity);
        image.setBackgroundResource(R.drawable.drawer_icon);
        image.setBackgroundTintList(activity.getColorStateList(color));
        image.setForeground(activity.getDrawable(R.drawable.drawer_highlight));
        image.setImageResource(icon);
        image.setPadding(dp(7), dp(7), dp(7), dp(7));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(image, dp(36), dp(36));
        TextView label = new TextView(activity);
        label.setText(title);
        label.setTextSize(20);
        label.setTextColor(activity.getColor(R.color.primary_text));
        label.setAccessibilityHeading(true);
        label.setPaddingRelative(dp(10), 0, 0, 0);
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        Button open = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        open.setText(R.string.open_page);
        open.setContentDescription(title + " 페이지 열기");
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
        open.setOnClickListener(v -> tabs.check(tab));
        header.addView(open);
        sections.addView(header);
    }

    private void card(String name, String detail, String badge, int tab, int tool, BiConsumer<Switch, Boolean> toggle) {
        if (row == null || row.getChildCount() == columns) {
            row = new LinearLayout(activity);
            row.setWeightSum(columns);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(-dp(6), dp(8), -dp(6), dp(4));
            sections.addView(row, p);
        }
        View card = activity.getLayoutInflater().inflate(R.layout.dashboard_card, row, false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        p.setMargins(dp(6), 0, dp(6), 0);
        row.addView(card, p);
        TextView title = card.findViewById(R.id.cardTitle);
        title.setText(name);
        Controls.info(title, ToolsPanel.details(tool));
        ((TextView) card.findViewById(R.id.cardSummary)).setText(Controls.warn(activity, detail, ToolsPanel.caution(tool)));
        TextView pill = card.findViewById(R.id.cardBadge);
        pill.setText(badge);
        boolean on = badge.equals("켜짐"), disabled = badge.equals("꺼짐");
        if (on) active++; else if (disabled) off++; else if (badge.equals("미확인")) unknown++;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(on ? 0x99003f36 : disabled ? 0x99492534 : 0x55122335);
        pill.setBackground(bg);
        pill.setTextColor(activity.getColor(on ? R.color.active : disabled ? R.color.inactive : R.color.primary_text));
        Button open = card.findViewById(R.id.cardOpen);
        if (tab == R.id.appsTab) open.setText(R.string.audio_apps);
        if (tab == 0) open.setVisibility(View.GONE);
        open.setContentDescription(name + " 자세히");
        open.setOnClickListener(v -> {
            tabs.check(tab);
            View target = activity.findViewById(R.id.content).findViewWithTag(tool);
            if (target != null) target.post(() -> target.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, target.getWidth(), target.getHeight())));
        });
        if (toggle != null && (on || disabled || badge.equals(GoogleSettings.PAUSED))) {
            Switch control = card.findViewById(R.id.cardSwitch);
            control.setVisibility(View.VISIBLE);
            control.setContentDescription(name);
            control.setChecked(on);
            Controls.tapOnly(control);
            control.setEnabled(!working.contains(name));
            Controls.loading(control, working.contains(name));
            control.setOnClickListener(v -> {
                control.setChecked(on);
                toggle.accept(control, !on);
            });
        }
    }
}
