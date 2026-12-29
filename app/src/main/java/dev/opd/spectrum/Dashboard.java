package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.NetflixPresets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class Dashboard {
    private static final int FLOOR = 1025;
    private static final boolean LAB = BuildConfig.BUILD_TYPE.equals("codecLab");
    private final Activity activity;
    private final Executor worker;
    private final RootControl root;
    private final LinearLayout summary, bulk, sections;
    private final RadioGroup tabs;
    private final int columns;
    private LinearLayout row;
    /** The cards in {@link #row}; the rest of it is empty. */
    private int filled;
    private final Consumer<RootControl.State> changed;
    private final Consumer<Boolean> onLoading;
    private volatile int generation;
    /** {@code quiet}: the read after a change leaves the other switches usable. */
    private boolean reading, quiet;
    /** A read is on the way, quiet or not; changing everything waits for it. */
    private boolean pending;
    /** Names of the cards with a change on the way. Changes still run one after another. */
    private final Set<String> working = new HashSet<>();
    private static final List<String> READS = LAB ? List.of("dashboard", "font", "lhdc", "wifi status", "audio") : List.of("google", "font", "lhdc", "wifi status");
    private static final String[] REPORTS = {"google", "netflix", "panel", "double", "browser", "market", "korean", "ota",
            "saved", "wakeword", "dock", "btphone", "wifiunlock", "ofrc"};
    /** The features without a card, and where they are. The cards only show a selection; the numbers above them count everything. */
    static final Map<String, int[]> OTHERS = new HashMap<>(Map.ofEntries(
            Map.entry("wakeword", new int[]{R.id.googleTab, R.string.assist_title}),
            Map.entry("rr", new int[]{R.id.appsTab, R.string.display_rates}),
            Map.entry("ofrc", new int[]{R.id.developerTab, R.string.ofrc_title}),
            Map.entry("keep", new int[]{R.id.appsTab, R.string.background_title}),
            Map.entry("audio", new int[]{R.id.appsTab, R.string.audio_title}),
            Map.entry("exmenu", new int[]{R.id.globalTab, R.string.exmenu_title}),
            Map.entry("filepicker", new int[]{R.id.linksTab, R.string.picker_title}),
            Map.entry("leftpage", new int[]{R.id.launcherTab, R.string.left_page_title}),
            Map.entry("grid", new int[]{R.id.launcherTab, R.string.grid_title}),
            Map.entry("dock", new int[]{R.id.launcherTab, R.string.dock_title}),
            Map.entry("theme.english", new int[]{R.id.displayTab, R.string.theme_title}),
            Map.entry("theme.region", new int[]{R.id.displayTab, R.string.theme_title}),
            Map.entry("theme.local", new int[]{R.id.displayTab, R.string.theme_title}),
            Map.entry("theme.trial", new int[]{R.id.displayTab, R.string.theme_title}),
            Map.entry("theme.update", new int[]{R.id.displayTab, R.string.theme_title}),
            Map.entry("capsule", new int[]{R.id.barTab, R.string.capsule_title}),
            Map.entry("bt.ssc", new int[]{R.id.audioTab, R.string.codecs}),
            Map.entry("bt.l2hc", new int[]{R.id.audioTab, R.string.codecs}),
            Map.entry("phone", new int[]{R.id.developerTab, R.string.bt_phone_title}),
            Map.entry("earbuds", new int[]{R.id.audioTab, R.string.earbuds_title}),
            Map.entry("power.menu", new int[]{R.id.inputTab, R.string.power_title}),
            Map.entry("split", new int[]{R.id.inputTab, R.string.split_title}),
            Map.entry("backtap", new int[]{R.id.developerTab, R.string.back_tap_title}),
            Map.entry("pen", new int[]{R.id.inputTab, R.string.pen_title}),
            Map.entry("penboost", new int[]{R.id.inputTab, R.string.pen_title}),
            Map.entry("bg.push", new int[]{R.id.performanceTab, R.string.background_title}),
            Map.entry("bg.relax", new int[]{R.id.performanceTab, R.string.background_title}),
            Map.entry("bg.services", new int[]{R.id.performanceTab, R.string.background_title}),
            Map.entry("hideroot", new int[]{R.id.systemTab, R.string.hide_root_title}),
            Map.entry("entry", new int[]{R.id.systemTab, R.string.entry_title}),
            Map.entry("unlock", new int[]{R.id.systemTab, R.string.wifi_unlock_title})));
    static {
        for (String key : BarOptions.keys()) OTHERS.put("bar." + key, new int[]{R.id.barTab, ToolsPanel.barCard(key)});
    }
    /** By tool action; null or missing while unknown. */
    private Map<String, String> values = Map.of();
    private RootControl.State state;

    private interface Change { void set(boolean on) throws IOException, InterruptedException; }

    /** A feature as last read. */
    private record Option(String name, String badge, int tab, int tool, boolean reversed) {}

    private final List<Option> options = new ArrayList<>();
    private final StockSettings stock;

    Dashboard(Activity activity, Executor worker, RootControl root, Consumer<RootControl.State> changed, Consumer<Boolean> onLoading) {
        this.activity = activity;
        this.worker = worker;
        this.root = root;
        this.changed = changed;
        this.onLoading = onLoading;
        stock = new StockSettings(activity.getApplicationContext(), root);
        summary = activity.findViewById(R.id.summary);
        bulk = activity.findViewById(R.id.bulk);
        sections = activity.findViewById(R.id.sections);
        tabs = activity.findViewById(R.id.tabs);
        columns = activity.getResources().getInteger(R.integer.card_columns);
    }

    void onReturn() {
        if (!reading && state != null && state.supported()) update(state);
    }

    void onLeave() {
        generation++; // Stop queued reads, never interrupt a confirmed change.
        pending = false;
        reading = false;
        syncLoading();
    }

    private void syncLoading() {
        onLoading.accept(reading);
    }

    void update(RootControl.State next) {
        state = next;
        int request = ++generation;
        pending = false;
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
        pending = true;
        syncLoading();
        worker.execute(() -> {
            if (generation != request || activity.isDestroyed()) return;
            Map<String, String> read = Collections.synchronizedMap(new HashMap<>());
            List<Callable<Void>> reads = new ArrayList<>();
            for (String key : READS) reads.add(() -> {
                try {
                    switch (key) {
                        case "dashboard" -> read.putAll(root.dashboard(REPORTS));
                        case "audio" -> read.put(key, stock.audioOn() ? "on" : "off");
                        case "font", "lhdc" -> read.put(key, root.overlay(key + " status", null));
                        default -> read.put(key, root.tool(key));
                    }
                } catch (IOException unavailable) {
                    // A missing result stays unknown, not off.
                }
                return null;
            });
            try {
                RootControl.together(reads);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            activity.runOnUiThread(() -> {
                if (generation != request || activity.isDestroyed()) return;
                reading = pending = false;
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
                if (message != null) popup(tr("완료하지 못했습니다")).message(message).primary(tr("닫기"), () -> {}).show();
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
                    if (!activity.isDestroyed()) ((MainActivity) activity).askSoftReboot(tr("Vector 대상을 추가했습니다. 소프트 재부팅하면 동작합니다.\n\n"));
                });
            }, true);
        }, () -> {
            working.remove(name);
            quiet = true;
            update(state);
            quiet = false;
        });
    }

    private List<Option> with(String badge) {
        return options.stream().filter(option -> option.badge.equals(badge)).toList();
    }

    private Popup popup(String title) {
        return new Popup(activity, R.drawable.nav_home, R.color.system_folder, title);
    }

    private void list(String badge, String label, int color) {
        List<Option> found = with(badge);
        List<Popup.Row> rows = new ArrayList<>();
        List<Option> shown = new ArrayList<>(); // Null for a heading, which can't be picked.
        int page = 0;
        for (Option option : found) {
            if (option.tab != page) {
                page = option.tab;
                rows.add(Popup.Row.heading(tabName(page)));
                shown.add(null);
            }
            rows.add(new Popup.Row(0, null, option.name, option.reversed ? help(R.string.default_on) : null, false, null, color));
            shown.add(option);
        }
        popup(tr("%s %s개", label, found.size())).pick(rows, -1, index -> open(shown.get(index).tab, shown.get(index).tool))
                .button(tr("닫기"), () -> {}).show();
    }

    /** Every setting Spectrum changed, on all pages, not just the cards here. */
    private void offAll(boolean pause) {
        if (busy()) return;
        all(stock::read, now -> {
            Map<String, String> values = now.values();
            List<StockSettings.Row> found = stock.rows(values, stock.off(values, key -> true));
            String unread = now.unread().isEmpty() ? "" : tr("\n# 확인하지 못해 그대로 두는 항목\n- ") + String.join("\n- ", now.unread());
            if (found.isEmpty() && !pause && stock.paused()) { // Also the way out when something can't be turned back on.
                popup(tr("일시 정지한 항목을 지울까요?")).message(tr("지금은 순정 상태입니다. 기억해 둔 %s개를 지우면 ‘다시 켜기’로 되돌릴 수 없습니다.", stock.remembered()) + unread)
                        .cancel().primary(tr("지우기"), () -> changeAll(values, values, () -> stock.remember(values, values), null)).show();
                return;
            }
            if (found.isEmpty()) {
                popup(tr("이미 순정 상태입니다")).message((stock.paused() ? tr("일시 정지한 항목만 남아 있습니다. ‘다시 켜기’로 되돌릴 수 있습니다.")
                        : tr("Spectrum이 바꾼 설정이 없습니다.")) + unread).primary(tr("닫기"), () -> {}).show();
                return;
            }
            List<StockSettings.Row> lines = byPage(found);
            boolean[] chosen = new boolean[lines.size()];
            List<Popup.Row> rows = new ArrayList<>();
            for (StockSettings.Row row : lines) {
                chosen[rows.size()] = true;
                rows.add(row.keys().isEmpty() ? Popup.Row.heading(row.label()) : new Popup.Row(row.label(), switch (row.keys().get(0)) {
                    case "ota" -> tr("끄면 시스템이 업데이트될 수 있습니다.");
                    case "grid" -> tr("6x4로 되돌리고 끕니다. 다시 켜면 크기와 아이콘 위치도 돌아옵니다.");
                    default -> row.detail();
                }));
            }
            popup(pause ? tr("모두 일시 정지할까요?") : tr("모두 끌까요?"))
                    .message((pause ? tr("순정 상태로 되돌립니다. ‘다시 켜기’를 누르면 지금 상태로 돌아옵니다.")
                            : tr("순정 상태로 되돌립니다. 다시 쓰려면 하나씩 켜야 합니다.")
                            + tr("\n- 앱별 주사율, 백그라운드, 펜 설정은 지워집니다.")
                            + (stock.paused() ? tr("\n- 일시 정지하며 기억해 둔 %s개도 지워져 ‘다시 켜기’를 쓸 수 없습니다.", stock.remembered()) : ""))
                            + (pause ? tr("\n체크를 푼 항목은 그대로 둡니다.") : tr("\n- 체크를 푼 항목은 그대로 둡니다.")) + unread)
                    .choose(rows, chosen).cancel().primary(pause ? tr("일시 정지") : tr("모두 끄기"), () -> {
                        Set<String> keys = new HashSet<>();
                        for (int i = 0; i < chosen.length; i++) if (chosen[i]) keys.addAll(lines.get(i).keys());
                        if (keys.isEmpty()) return;
                        Map<String, String> target = stock.off(values, keys::contains);
                        changeAll(values, target, () -> {
                            stock.byUser();
                            stock.remember(pause ? stock.back(values) : values, pause ? target : values); // On top of an earlier pause.
                        }, pause ? tr("일시 정지했습니다.") : tr("모두 껐습니다."));
                    }).show();
        });
    }

    /** What Spectrum changes and what its hooks logged, for a report. {@code done} gets null when root doesn't answer. */
    void diagnose(Consumer<Map.Entry<String, String>> done) {
        if (reading || pending || !working.isEmpty()) { // Not busy(): that also refuses without root.
            Toast.makeText(activity, R.string.loading, Toast.LENGTH_SHORT).show();
            return;
        }
        all(() -> {
            try {
                Map<String, String> now = stock.read().values();
                return Map.entry(SettingsBackup.brief(now, stock.off(now, key -> true)) + (stock.paused() ? " (paused)" : ""), root.tool("diagnose"));
            } catch (IOException refused) {
                return null; // The report is still worth sending.
            }
        }, done);
    }

    /** Everything back to stock, then Spectrum itself goes. It stays if something could not be turned off. */
    void uninstall() {
        if (busy()) return;
        all(stock::read, now -> {
            Map<String, String> values = now.values(), target = stock.off(values, key -> true);
            int count = stock.count(values, target);
            popup(tr("Spectrum을 삭제할까요?"))
                    .message((count == 0 ? tr("바꾼 설정이 없어 바로 삭제합니다.") : tr("바꾼 설정 %s개를 순정 상태로 되돌린 뒤 삭제합니다.", count))
                            + tr("\n- Spectrum에 저장한 설정도 지워집니다.")
                            + (Objects.equals(values.get("grid"), target.get("grid")) ? "" : tr("\n- 홈 화면이 6x4로 돌아갑니다."))
                            + tr("\n- 삭제한 뒤 소프트 재부팅해야 실행 중인 앱에서도 빠집니다.")
                            + (now.unread().isEmpty() ? "" : tr("\n# 확인하지 못해 그대로 두는 항목\n- ") + String.join("\n- ", now.unread())))
                    .cancel().primary(tr("모두 끄고 삭제"), () -> all(() -> {
                        stock.remember(stock.back(values), target); // In case it stays.
                        List<String> failed = stock.apply(values, target, ((MainActivity) activity).counting(root, count));
                        stock.settle();
                        if (failed.isEmpty()) root.tool("uninstall");
                        return failed;
                    }, failed -> {
                        if (failed.isEmpty()) Toast.makeText(activity, tr("Spectrum을 삭제합니다."), Toast.LENGTH_LONG).show();
                        else popup(tr("삭제하지 않았습니다")).message(tr("끄지 못한 항목이 있습니다. 지금 삭제하면 그대로 남습니다.\n- ") + String.join("\n- ", failed))
                                .button(tr("그래도 삭제"), () -> all(() -> root.tool("uninstall"), done -> {}))
                                .primary(tr("닫기"), this::onReturn).show();
                    })).show();
        });
    }

    /** {@code missing} are the Vector targets it still needs, or null: some switches take their app out when they go off. */
    private record Resume(Map<String, String> now, Map<String, String> target, MissingTargets missing) {}

    /** In the order of the pages, each under a line without keys that names its page. */
    private List<StockSettings.Row> byPage(List<StockSettings.Row> found) {
        Map<Integer, List<StockSettings.Row>> pages = new TreeMap<>();
        for (StockSettings.Row row : found)
            pages.computeIfAbsent(tabs.indexOfChild(tabs.findViewById(page(row.keys().get(0)))), page -> new ArrayList<>()).add(row);
        List<StockSettings.Row> lines = new ArrayList<>();
        pages.forEach((page, rows) -> {
            lines.add(new StockSettings.Row(tabName(tabs.getChildAt(page).getId()).toString(), null, List.of()));
            lines.addAll(rows);
        });
        return lines;
    }

    /** The page of a setting that can be paused, or 0. */
    static int page(String key) {
        String feature = SettingsBackup.feature(key);
        if (OTHERS.containsKey(feature)) return OTHERS.get(feature)[0];
        return switch (feature) {
            case "korean", "google.guard", "google.global", "google.homepage" -> R.id.globalTab;
            case "google.cts", "google.hotword", "google.powerkey", "google.cornerassist", "google.indicator", "google.hold", "google.delay", "google.area" -> R.id.googleTab;
            case "browser", "market" -> R.id.linksTab;
            case "widgets" -> R.id.launcherTab;
            case "font", "netflix" -> R.id.displayTab;
            case "steps", "block", "lhdc", "bt.slots" -> R.id.audioTab;
            case "power.app", "power.double" -> R.id.inputTab;
            case "floor", "ifpc", "wifi" -> R.id.performanceTab;
            case "ota", "hide" -> R.id.systemTab;
            default -> 0;
        };
    }

    private void resumeAll() {
        if (busy()) return;
        all(() -> {
            Map<String, String> now = stock.read().values(), target = stock.back(now);
            try {
                root.require("scopecheck", stock.targets(now, target));
            } catch (MissingTargets needed) {
                return new Resume(now, target, needed);
            }
            return new Resume(now, target, null);
        }, change -> {
            List<StockSettings.Row> found = stock.rows(change.now, change.target);
            Popup ask = popup(tr("다시 켤까요?"));
            List<String> notes = new ArrayList<>();
            if (found.stream().anyMatch(row -> row.keys().contains("ofrc"))) notes.add(activity.getString(R.string.ofrc_warn));
            if (stock.updateWaits()) notes.add(tr("설치된 업데이트가 아직 적용되지 않았습니다. 지금 켜고 전원 메뉴로 재시작하면 켜진 채로 업데이트됩니다."));
            if (change.missing != null) notes.add(tr("Vector 대상에 다시 추가할 앱: ") + String.join(", ", change.missing.names(activity)));
            if (found.isEmpty()) notes.add(tr("되돌릴 항목이 없습니다. 일시 정지한 뒤에 모두 직접 바꿨습니다."));
            if (!notes.isEmpty()) ask.message(String.join("\n", notes));
            if (!found.isEmpty()) ask.show(byPage(found).stream().map(row -> row.keys().isEmpty() ? Popup.Row.heading(row.label()) : new Popup.Row(row.label(), row.detail())).toList());
            ask.cancel().primary(found.isEmpty() ? activity.getString(android.R.string.ok) : tr("다시 켜기"), () -> changeAll(change.now, change.target, () -> {
                        if (change.missing != null) root.addTargets(change.missing.targets);
                        stock.byUser();
                    }, found.isEmpty() ? null : tr("다시 켰습니다."))).show();
        });
    }

    private boolean busy() {
        if (!reading && !pending && working.isEmpty() && state != null && state.supported()) return false;
        Toast.makeText(activity, R.string.loading, Toast.LENGTH_SHORT).show();
        return true;
    }

    private interface Step { void run() throws IOException, InterruptedException; }

    /** One after another; a failure doesn't stop the rest. What {@code first} remembers but couldn't be changed is settled at the end. */
    private void changeAll(Map<String, String> now, Map<String, String> target, Step first, String done) {
        all(() -> {
            first.run();
            List<String> failed = stock.apply(now, target, ((MainActivity) activity).counting(root, stock.count(now, target)));
            stock.settle();
            return Map.entry(failed, root.inspect());
        }, result -> {
            quiet = true;
            changed.accept(result.getValue());
            quiet = false;
            List<String> failed = result.getKey();
            if (done != null) ((MainActivity) activity).askSoftReboot(done + (failed.isEmpty() ? "" : tr("\n# 바꾸지 못한 항목\n- ") + String.join("\n- ", failed))
                    + tr("\n# 소프트 재부팅\nBluetooth, 글꼴, 시스템 기능까지 모두 반영하려면 필요합니다.\n"));
        });
    }

    /** Behind the centred mark, as it takes a while and concerns every page. */
    private <T> void all(Callable<T> job, Consumer<T> done) {
        int request = ++generation;
        reading = true;
        syncLoading();
        worker.execute(() -> {
            T result = null;
            String error = null;
            try {
                result = job.call();
            } catch (Exception e) {
                error = e instanceof IOException ? e.getMessage() : tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.");
            }
            T value = result;
            String problem = error;
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed()) return;
                if (generation == request) {
                    reading = false;
                    syncLoading();
                }
                if (problem == null) done.accept(value);
                else {
                    popup(tr("완료하지 못했습니다")).message(problem).primary(tr("닫기"), () -> {}).show();
                    onReturn();
                }
            });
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
            Toast.makeText(activity, tr("접근성 설정에서 Spectrum 볼륨 키 서비스를 켜야 동작합니다."), Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    /** From the reports, once for each render: the cards ask for them many times. */
    private Map<String, String> saved, googleValues;

    private void render() {
        saved = readSaved();
        googleValues = values.get("google") == null ? null : GoogleSettings.parseGetprop(values.get("google"));
        sections.removeAllViews();
        summary.removeAllViews();
        options.clear();
        RootControl.State now = state;
        Gpu gpu = now == null ? null : now.gpu();
        String wifi = values.get("wifi status"), codec = values.get("lhdc"), google = values.get("google"),
                netflix = values.get("netflix"), panel = values.get("panel"), power = values.get("double");
        if (LAB && google != null) guard(google);
        if (LAB) {
            section(tr("글로벌화"), R.drawable.nav_global, R.color.global_folder, R.id.globalTab);
            card(tr("한국어 보완"), help(R.string.korean_help),
                    toggle(values.get("korean")), R.id.globalTab, R.string.korean_title, change(on -> root.tool("koreanset " + (on ? 1 : 0))));
            integration(GoogleSettings.GUARD, tr("Google 앱 보호"), tr("HeyTap 스토어가 Google 앱을 끄거나 숨기지 못하게 합니다."), R.id.globalTab);
            integration(GoogleSettings.GLOBAL, tr("앱에 글로벌판으로 알리기"), tr("앱이 이 기기를 중국용으로 다루지 않게 합니다."), R.id.globalTab);
            integration(GoogleSettings.HOMEPAGE, tr("설정 첫 화면에 Google 서비스 표시"), tr("설정 첫 화면에서 Google 서비스를 바로 엽니다."), R.id.globalTab);
        }
        section("Google", R.drawable.nav_google, R.color.google_folder, R.id.googleTab);
        if (LAB) {
            integration(GoogleSettings.CTS, "Circle to Search", help(R.string.cts_help), R.id.googleTab);
            integration(GoogleSettings.HOTWORD, "Hey Google", tr("음성으로 Google 어시스턴트를 호출합니다."), R.id.googleTab);
            integration(GoogleSettings.POWER_KEY, tr("전원 버튼 어시스턴트"), tr("전원 버튼을 길게 눌러 어시스턴트를 호출합니다."), R.id.googleTab);
            integration(GoogleSettings.CORNER_ASSIST, tr("하단 모서리 스와이프"), tr("하단 모서리를 밀어 어시스턴트를 호출합니다."), R.id.googleTab);
            integration(GoogleSettings.INDICATOR, tr("페이지 표시기로 Gemini 열기"), tr("홈 화면의 ‘무엇이든 물어보세요’를 누르면 Breeno 대신 Gemini를 엽니다."), R.id.googleTab);
        }
        card(tr("Google 어시스턴트"), help(R.string.google_assist_help),
                google == null || google.startsWith("unknown\n") ? tr("미확인") : google.startsWith("google\n") ? tr("켜짐") : tr("꺼짐"),
                R.id.googleTab, R.string.google_assist_title, null);
        if (LAB) {
            section(tr("기본 앱"), R.drawable.nav_links, R.color.links_folder, R.id.linksTab);
            card(activity.getString(R.string.browser_title), help(R.string.browser_help),
                    toggle(values.get("browser")), R.id.linksTab, R.string.browser_title, change(on -> root.tool("browserset " + (on ? 1 : 0))));
            card(activity.getString(R.string.market_title), help(R.string.market_help),
                    toggle(values.get("market")), R.id.linksTab, R.string.market_title, change(on -> root.tool("marketset " + (on ? 1 : 0))));
            section(tr("홈 화면"), R.drawable.nav_launcher, R.color.launcher_folder, R.id.launcherTab);
            card(tr("위젯 모아보기에 앱 위젯"), help(R.string.panel_help),
                    panel == null ? tr("미확인") : panel.equals("on") ? tr("켜짐") : tr("꺼짐"), R.id.launcherTab, R.string.panel_title,
                    change(on -> root.tool("panelset " + (on ? 1 : 0))));
        }
        section(tr("화면 및 테마"), R.drawable.nav_display, R.color.display_folder, R.id.displayTab);
        card(tr("앱별 주사율"), help(R.string.rates_help), tr("앱별"), R.id.appsTab, R.string.display_rates, null);
        String font = values.get("font");
        String fontName = "active".equals(font) ? ToolsPanel.savedFontName(activity) : "";
        card(tr("시스템 글꼴"), help(R.string.font_help) + (fontName.isEmpty() ? "" : "\n" + FontPreview.activeLabel(fontName)),
                overlayStatus(font), R.id.displayTab, R.string.font_title, font == null || font.equals("stock") ? null : change(on -> {
                    root.overlay(on ? "font on" : "font off", null);
                    activity.runOnUiThread(() -> {
                        if (!activity.isDestroyed()) ((MainActivity) activity).askSoftReboot(tr("시스템과 앱에 글꼴을 반영하려면 소프트 재부팅이 필요합니다.\n\n"));
                    });
                }));
        if (LAB) {
            NetflixPresets.Preset nf = NetflixPresets.fromReport(netflix);
            card("Netflix HDR", help(R.string.netflix_help)
                            + (nf == null ? "" : tr("\n표시 기기 · ") + nf.label()),
                    netflix == null ? tr("미확인") : nf != null ? tr("켜짐") : tr("꺼짐"), R.id.displayTab, R.string.netflix_title,
                    change(on -> root.tool("nfset " + (on ? ToolsPanel.savedNetflix(activity) : "0"))));
        }
        section(tr("오디오"), R.drawable.nav_audio, R.color.audio_folder, R.id.audioTab);
        card(activity.getString(R.string.audio_title), help(R.string.audio_help), tr("앱별"), R.id.appsTab, R.string.audio_title, null);
        SharedPreferences prefs = activity.getSharedPreferences(VolumeKeys.PREFS, Activity.MODE_PRIVATE);
        boolean service = VolumeKeys.enabled(activity);
        int steps = prefs.getInt("steps", 0);
        String need = service ? "" : tr("\n접근성 서비스를 켜야 동작합니다.");
        card(tr("미세 볼륨"), (steps > 0 ? tr("음악 볼륨을 %s단계로 조절합니다.", steps) : tr("음악 볼륨을 더 잘게 조절합니다.")) + need,
                service && steps > 0 ? tr("켜짐") : tr("꺼짐"), R.id.audioTab, R.string.key_title, (v, on) -> volume(true, on));
        card(tr("볼륨 올림 키 차단"), tr("음악 재생 중 볼륨 올림 키 입력을 막습니다.") + need,
                service && prefs.getBoolean("block", false) ? tr("켜짐") : tr("꺼짐"), R.id.audioTab, R.string.key_title, (v, on) -> volume(false, on));
        card(activity.getString(R.string.codecs), help(R.string.codecs_help), tr("확인"), R.id.audioTab, R.string.codecs, null);
        card(tr("LHDC v3 허용 목록"), help(R.string.lhdc_help), overlayStatus(codec), R.id.audioTab, R.string.lhdc,
                codec == null || codec.equals("stock") ? null : change(on -> root.overlay(on ? "lhdc on" : "lhdc off", null)));
        section(tr("버튼 및 입력"), R.drawable.nav_controller, R.color.input_folder, R.id.inputTab);
        if (LAB) {
            card(tr("전원 버튼 두 번 누르기"), help(R.string.double_help) + (power == null || !power.startsWith("on") ? "" : "\n" + ToolsPanel.doubleState(activity, power)),
                    power == null ? tr("미확인") : power.startsWith("on") ? tr("켜짐") : tr("꺼짐"), R.id.inputTab, R.string.power_title,
                    change(on -> root.tool("doubleset " + (on ? 1 : 0))));
        }
        card(tr("컨트롤러 진동"), help(R.string.pad_help), tr("테스트"), R.id.inputTab, R.string.pad_title, null);
        section(tr("성능"), R.drawable.nav_gpu, R.color.gpu_folder, R.id.performanceTab);
        card(tr("GPU 최소 클럭"), gpu == null ? tr("GPU의 최소 동작 클럭을 설정합니다.") : tr("현재 · %s\n켜면 %s MHz, 끄면 시스템 자동", MainActivity.label(gpu.floor()), FLOOR),
                gpu == null ? tr("미확인") : gpu.floor() == Gpu.AUTO ? tr("꺼짐") : tr("켜짐"), R.id.performanceTab, R.string.floor,
                gpu == null || !gpu.choices().contains(FLOOR) ? null : change(on -> root.change(now, on ? FLOOR : Gpu.AUTO)));
        card(activity.getString(R.string.ifpc), tr("프레임 사이에 GPU를 쉬게 해 배터리를 아낍니다."),
                gpu == null || gpu.ifpc() < 0 ? tr("미확인") : gpu.ifpc() == 1 ? tr("켜짐") : tr("꺼짐"), R.id.performanceTab, R.string.ifpc,
                change(on -> root.toggleIfpc(gpu)));
        card(tr("Wi-Fi 저지연 모드"), help(R.string.wifi_help),
                switch (wifi == null ? "" : wifi) { case "4" -> tr("켜짐"); case "0" -> tr("꺼짐"); default -> tr("미확인"); },
                R.id.performanceTab, R.string.wifi_title, change(on -> root.tool("wifi " + (on ? "enabled" : "disabled"))));
        if (LAB) {
            section(tr("시스템"), R.drawable.nav_system, R.color.system_folder, R.id.systemTab);
            card(tr("시스템 업데이트 막기"), help(R.string.ota_help),
                    toggle(values.get("ota")), R.id.systemTab, R.string.ota_title, change(on -> root.tool("otaset " + (on ? 1 : 0))));
        }
        if (LAB) others();
        int paused = stock.remembered(key -> on(key) || stock.idle(key));
        stat(tr("켜짐"), tr("활성"), "", R.color.active);
        stat(tr("꺼짐"), tr("꺼짐"), paused == 0 ? "" : tr(" (일시 정지 %s개)", paused), R.color.inactive);
        stat(tr("미확인"), tr("미확인"), "", R.color.secondary_text);
        bulk.removeAllViews();
        if (now == null || !now.supported()) return;
        if (stock.pausedByUpdate()) {
            TextView why = new TextView(activity, null, 0, R.style.Copy);
            why.setText(R.string.update_paused);
            bulk.addView(why);
        }
        LinearLayout buttons = Controls.row(bulk);
        boolean idle = working.isEmpty();
        if (stock.paused()) Controls.button(buttons, tr("다시 켜기"), this::resumeAll).setEnabled(idle);
        Controls.button(buttons, tr("모두 일시 정지"), () -> offAll(true)).setEnabled(idle);
        Controls.button(buttons, tr("모두 끄기"), () -> offAll(false)).setEnabled(idle);
        int unused = unused();
        if (unused > 0 && state.step() == RootControl.Step.NONE && !stock.paused() && !Recommended.hidden(activity)) offerRecommended(unused, idle); // Paused, "resume" comes first.
    }

    /** How many recommended options are off, or 0 while that isn't known. */
    private int unused() {
        if (saved == null || values.get("korean") == null || values.get("dock") == null || values.get("ota") == null) return 0;
        return (int) Recommended.OPTIONS.keySet().stream().filter(key -> !on(key)).count();
    }

    private void offerRecommended(int unused, boolean idle) {
        View card = activity.getLayoutInflater().inflate(R.layout.tool_row, bulk, false);
        ((TextView) card.findViewById(R.id.toolTitle)).setText(R.string.recommend_title);
        ((TextView) card.findViewById(R.id.toolHelp)).setText(tr("추천 옵션 %s개 중 아직 쓰지 않는 %s개를 목록에서 확인하고 한 번에 적용합니다.", Recommended.OPTIONS.size(), unused));
        card.findViewById(R.id.toolStatus).setVisibility(View.GONE);
        LinearLayout buttons = Controls.row(card.findViewById(R.id.toolControls));
        Controls.button(buttons, tr("숨기기"), () -> {
            Recommended.hide(activity);
            bulk.removeView(card);
            Toast.makeText(activity, tr("설정 탭에서 언제든 다시 열 수 있습니다."), Toast.LENGTH_LONG).show();
        });
        Button use = Controls.button(buttons, activity.getString(R.string.recommend_use), this::recommend);
        Controls.fill(use, R.color.action_blue);
        use.setEnabled(idle);
        bulk.addView(card);
    }

    /** Shows the recommended options that are off, then applies the checked ones. */
    void recommend() {
        if (busy()) return;
        all(() -> {
            StockSettings.Now now = stock.read();
            Map<String, String> target = Recommended.over(now.values(), key -> true);
            try {
                root.require("scopecheck", stock.targets(now.values(), target));
            } catch (MissingTargets needed) {
                return Map.entry(now, String.join(", ", needed.names(activity)));
            }
            return Map.entry(now, "");
        }, read -> {
            Map<String, String> now = read.getKey().values();
            List<StockSettings.Row> lines = byPage(stock.rows(now, Recommended.over(now, key -> true)));
            List<String> unread = Recommended.OPTIONS.keySet().stream().filter(key -> !now.containsKey(key)).map(stock::title).sorted().toList();
            String left = unread.isEmpty() ? "" : tr("\n# 확인하지 못해 그대로 두는 항목\n- ") + String.join("\n- ", unread);
            if (lines.isEmpty()) {
                popup(tr("추천 옵션을 모두 쓰고 있습니다")).message(left.trim()).primary(tr("닫기"), () -> {}).show();
                return;
            }
            boolean[] chosen = new boolean[lines.size()];
            List<Popup.Row> rows = new ArrayList<>();
            for (StockSettings.Row row : lines) {
                chosen[rows.size()] = true;
                rows.add(row.keys().isEmpty() ? Popup.Row.heading(row.label()) : new Popup.Row(row.label(), Controls.warn(activity, row.detail(), switch (row.keys().get(0)) {
                    case "korean" -> R.string.korean_warn;
                    case "grid" -> R.string.grid_warn;
                    case "ota" -> R.string.ota_warn;
                    default -> 0;
                })));
            }
            popup(activity.getString(R.string.recommend_title)).message(tr("체크한 옵션을 한 번에 적용합니다. 체크를 푼 옵션은 그대로 둡니다.")
                            + (read.getValue().isEmpty() ? "" : "\n" + tr("Vector 대상에 추가할 앱: ") + read.getValue()) + left)
                    .choose(rows, chosen).cancel().primary(tr("적용"), () -> {
                        Set<String> keys = new HashSet<>();
                        for (int i = 0; i < chosen.length; i++) if (chosen[i]) keys.addAll(lines.get(i).keys());
                        if (keys.isEmpty()) return;
                        Map<String, String> target = Recommended.over(now, keys::contains);
                        changeAll(now, target, () -> {
                            try {
                                root.require("scopecheck", stock.targets(now, target));
                            } catch (MissingTargets needed) {
                                root.addTargets(needed.targets);
                            }
                        }, tr("추천 옵션을 적용했습니다."));
                    }).show();
        });
    }

    /** Only shown while crash protection keeps hooks out of SystemUI. */
    private void guard(String google) {
        boolean paused = google.contains("\npaused=");
        if (!paused && !google.contains("\nretry=")) return;
        row = null;
        card(activity.getString(R.string.guard_title), (paused ? tr("시스템 UI가 반복해서 비정상 종료되어 Spectrum 기능 없이 실행 중입니다.")
                        : tr("소프트 재부팅하면 Spectrum 기능이 다시 적용됩니다.")),
                paused ? GoogleSettings.paused() : tr("재부팅 필요"), 0, R.string.guard_title, paused ? change(on -> {
                    root.tool("guardretry");
                    activity.runOnUiThread(() -> {
                        if (!activity.isDestroyed()) ((MainActivity) activity).askSoftReboot(tr("보호를 풀었습니다. 소프트 재부팅하면 기능이 다시 적용됩니다.\n\n"));
                    });
                }) : null);
    }

    /** The phone link was on the Audio page before. Whoever uses it finds its new page without the seven taps, once. */
    private void movedPhone() {
        MainActivity main = (MainActivity) activity;
        SharedPreferences seen = activity.getPreferences(Activity.MODE_PRIVATE);
        if (values.get("btphone") == null || seen.getBoolean("phoneMoved", false)) return;
        seen.edit().putBoolean("phoneMoved", true).apply();
        if (!main.developer() && (on("phone") || activity.getSharedPreferences("paused", Activity.MODE_PRIVATE).contains("phone"))) main.developer(true);
    }

    private void others() {
        movedPhone();
        for (Map.Entry<String, int[]> other : OTHERS.entrySet()) {
            String key = other.getKey();
            String badge = switch (key) {
                case "wakeword", "dock", "audio" -> toggle(values.get(key));
                case "ofrc" -> kept(values.get(key));
                case "phone" -> kept(values.get("btphone"));
                case "unlock" -> kept(values.get("wifiunlock"));
                default -> saved == null ? tr("미확인") : SettingsBackup.on(saved, key) ? tr("켜짐") : tr("꺼짐");
            };
            if (other.getValue()[0] == R.id.developerTab && !((MainActivity) activity).developer()) continue;
            option(stock.title(key), badge, other.getValue()[0], other.getValue()[1], stock.reversed(key));
        }
        // In the order of the pages.
        options.sort(Comparator.comparingInt((Option option) -> tabs.indexOfChild(tabs.findViewById(option.tab))).thenComparing(Option::name));
    }

    private Map<String, String> readSaved() {
        try {
            return values.get("saved") == null ? null : SettingsBackup.read(values.get("saved"));
        } catch (IOException unreadable) {
            return null; // Stays unknown.
        }
    }

    /** For a feature the pause turned off: whether it is on again. */
    private boolean on(String feature) {
        SharedPreferences volume = activity.getSharedPreferences(VolumeKeys.PREFS, Activity.MODE_PRIVATE);
        Gpu gpu = state == null ? null : state.gpu();
        return switch (feature) {
            case "korean", "wakeword", "ota", "audio" -> toggle(values.get(feature)).equals(tr("켜짐"));
            case "dock" -> toggle(values.get(feature)).equals(tr("꺼짐"));
            case "font", "lhdc" -> overlayStatus(values.get(feature)).equals(tr("켜짐"));
            case "ofrc" -> kept(values.get(feature)).equals(tr("켜짐"));
            case "phone" -> kept(values.get("btphone")).equals(tr("켜짐"));
            case "unlock" -> kept(values.get("wifiunlock")).equals(tr("켜짐"));
            case "wifi" -> "4".equals(values.get("wifi status"));
            case "steps" -> volume.getInt("steps", 0) > 0;
            case "block" -> volume.getBoolean("block", false);
            case "floor" -> gpu != null && gpu.floor() != Gpu.AUTO;
            case "ifpc" -> gpu != null && gpu.ifpc() == 0;
            default -> saved != null && SettingsBackup.on(saved, feature);
        };
    }

    private static String kept(String report) {
        return report == null ? tr("미확인") : KeptList.used(report).isEmpty() ? tr("꺼짐") : tr("켜짐");
    }

    /** ColorOS has a {@code reversed} one on, so off is what Spectrum changes. */
    private void option(String name, String badge, int tab, int tool, boolean reversed) {
        options.add(new Option(name,
                !reversed ? badge : badge.equals(tr("켜짐")) ? tr("꺼짐") : badge.equals(tr("꺼짐")) ? tr("켜짐") : badge, tab, tool, reversed));
    }

    private static String toggle(String report) {
        return report == null ? tr("미확인") : report.lines().anyMatch("on"::equals) ? tr("켜짐") : tr("꺼짐");
    }

    private void integration(String key, String name, String detail, int tab) {
        String google = values.get("google");
        String raw = google == null ? null : googleValues.get(key);
        String working = google == null ? null : GoogleSettings.state(key, google, googleValues);
        boolean paused = working != null && working.startsWith(GoogleSettings.paused());
        card(name, detail + (working == null ? "" : "\n" + working),
                paused ? GoogleSettings.paused() : raw == null ? tr("미확인") : GoogleSettings.value(key, raw) == 1 ? tr("켜짐") : tr("꺼짐"), tab, GoogleControls.card(key),
                paused ? null : change(on -> root.saveGoogle(key, on ? 1 : 0)));
    }

    private BiConsumer<Switch, Boolean> change(Change change) {
        return (control, on) -> apply(control, change, on);
    }

    private static String overlayStatus(String value) {
        return value == null ? tr("미확인") : value.startsWith("active") ? tr("켜짐") : tr("꺼짐");
    }

    private String help(int text) { return activity.getString(text); }

    private int size(int dimen) { return activity.getResources().getDimensionPixelSize(dimen); }

    private void stat(String badge, String label, String note, int color) {
        int number = with(badge).size();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.card);
        box.setPadding(size(R.dimen.space_l), size(R.dimen.space_m), size(R.dimen.space_l), size(R.dimen.space_m));
        TextView value = new TextView(activity);
        value.setText(String.valueOf(number));
        value.setTextColor(activity.getColor(color));
        Controls.textSize(value, R.dimen.text_headline);
        box.addView(value);
        TextView caption = new TextView(activity);
        caption.setText(label + note);
        Controls.textSize(caption, R.dimen.text_body);
        caption.setTextColor(activity.getColor(R.color.secondary_text));
        box.addView(caption);
        if (number > 0) {
            box.setClipToOutline(true);
            box.setForeground(new RippleDrawable(activity.getColorStateList(R.color.ripple), null, new ColorDrawable(-1)));
            box.setContentDescription(tr("%s %s개%s 목록 보기", label, number, note));
            box.setOnClickListener(v -> list(badge, label, color));
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        if (summary.getChildCount() > 0) p.setMarginStart(size(R.dimen.space_s));
        summary.addView(box, p);
    }

    private void section(String title, int icon, int color, int tab) {
        row = null;
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, size(R.dimen.space_xl), 0, 0);
        ImageView image = new ImageView(activity);
        image.setBackgroundResource(R.drawable.drawer_icon);
        image.setBackgroundTintList(activity.getColorStateList(color));
        image.setForeground(activity.getDrawable(R.drawable.drawer_highlight));
        image.setImageResource(icon);
        int inset = size(R.dimen.space_s);
        image.setPadding(inset, inset, inset, inset);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(image, size(R.dimen.size_icon_box), size(R.dimen.size_icon_box));
        TextView label = new TextView(activity);
        label.setText(title);
        Controls.textSize(label, R.dimen.text_title);
        label.setTextColor(activity.getColor(R.color.primary_text));
        label.setAccessibilityHeading(true);
        label.setPaddingRelative(size(R.dimen.space_m), 0, 0, 0);
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        Button open = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        open.setText(R.string.open_page);
        open.setContentDescription(tr("%s 페이지 열기", title));
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
        open.setOnClickListener(v -> tabs.check(tab));
        header.addView(open);
        sections.addView(header);
    }

    private void card(String name, String detail, String badge, int tab, int tool, BiConsumer<Switch, Boolean> toggle) {
        boolean on = badge.equals(tr("켜짐")), disabled = badge.equals(tr("꺼짐")), reversed = tool == R.string.ifpc;
        // The assistant is a default app the user picks, no feature of Spectrum.
        if (tool != R.string.google_assist_title) option(name, badge, tab, tool, reversed);
        if (row == null || filled == columns) {
            row = new LinearLayout(activity);
            filled = 0;
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            int half = size(R.dimen.space_xs); // Each card brings half the gap.
            p.setMargins(-half, size(R.dimen.space_s), -half, 0);
            sections.addView(row, p);
            for (int i = 0; i < columns; i++) row.addView(new View(activity), cell()); // A last row that isn't full keeps its card width.
        }
        View card = activity.getLayoutInflater().inflate(R.layout.dashboard_card, row, false);
        row.removeViewAt(filled);
        row.addView(card, filled++, cell());
        TextView title = card.findViewById(R.id.cardTitle);
        title.setText(name);
        Controls.info(title, ToolsPanel.details(tool));
        ((TextView) card.findViewById(R.id.cardSummary)).setText(Controls.warn(activity, detail, ToolsPanel.caution(tool)));
        TextView pill = card.findViewById(R.id.cardBadge);
        pill.setText(badge);
        boolean active = reversed ? disabled : on, inactive = !reversed && disabled;
        Controls.pill(pill, activity.getColor(active ? R.color.active : inactive ? R.color.inactive : R.color.primary_text));
        if (reversed) ((TextView) card.findViewById(R.id.cardDefault)).setText(R.string.default_on);
        Button open = card.findViewById(R.id.cardOpen);
        if (tab == R.id.appsTab) open.setText(R.string.audio_apps);
        if (tab == 0) open.setVisibility(View.GONE);
        open.setContentDescription(tr("%s 자세히", name));
        open.setOnClickListener(v -> open(tab, tool));
        if (toggle != null && (on || disabled || badge.equals(GoogleSettings.paused()))) {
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

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        p.setMargins(size(R.dimen.space_xs), 0, size(R.dimen.space_xs), 0);
        return p;
    }

    private void open(int tab, int tool) {
        View card = activity.findViewById(R.id.content).findViewWithTag(tool);
        OptionSearch.show((MainActivity) activity, tab, card, card);
    }

    /** A tab only has its name as the description while the rail shows icons alone. */
    private CharSequence tabName(int id) {
        TextView tab = tabs.findViewById(id);
        return tab.getContentDescription() == null ? tab.getText() : tab.getContentDescription();
    }
}
