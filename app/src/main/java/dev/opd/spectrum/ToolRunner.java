package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Shared async root-task queue, card status messaging, loading/enablement state, and MissingTargets retry
 * used by the tools screen and its feature controllers without reverse dependencies.
 */
final class ToolRunner {
    interface Step { void run() throws IOException, InterruptedException; }

    interface Page {
        void loading(int tab, boolean on);
        void reopen(int tab);
        void enableExtras();
        boolean allows(int card);
        boolean asksRebootItself();
    }

    final HostActivity activity;
    final Executor worker;
    final RootControl root;

    private final Map<Integer, LinearLayout> cards = new HashMap<>();
    private final Page page;

    private int current, selectedTab = R.id.homeTab, generation;
    /** The switch being tapped: only it waits for its change. Anything else holds its whole card. */
    private Switch tapped;
    /** Switches and cards with a change on the way. Changes still run one after another. */
    private final List<View> working = new ArrayList<>();
    /** Page reads on the way; they hold every card and show the centred mark. */
    private int reading;
    private boolean queued, ready;
    /** Collects the reads of a page while it opens. */
    private List<Callable<Void>> together;
    /** Runs once the page is read. */
    private Runnable last, picked;
    /** What the open tab still has to read, one card at a time. */
    private final Deque<Runnable> next = new ArrayDeque<>();

    ToolRunner(HostActivity activity, Executor worker, RootControl root, Page page) {
        this.activity = activity;
        this.worker = worker;
        this.root = root;
        this.page = page;
    }

    void register(int label, LinearLayout card) {
        cards.put(label, card);
    }

    LinearLayout card(int label) {
        return cards.get(label);
    }

    boolean busy(View place) {
        return place != null && working.contains(place);
    }

    int selectedTab() {
        return selectedTab;
    }

    void setSelectedTab(int tab) {
        selectedTab = tab;
    }

    boolean isReady() {
        return ready;
    }

    boolean isReading() {
        return reading > 0;
    }

    void setCurrent(int card) {
        current = card;
    }

    void queue(Runnable read) {
        next.add(read);
    }

    void queueAll(List<Runnable> reads) {
        next.addAll(reads);
    }

    void clearQueue() {
        next.clear();
    }

    void flushQueue() {
        last = picked;
        picked = null;
        readNext();
        syncLoading();
    }

    void syncLoading() {
        page.loading(selectedTab, reading > 0);
    }

    /** Resets transient queue/working state when root readiness changes. */
    void reset(boolean value, Runnable onReset) {
        ready = value;
        generation++;
        reading = 0;
        working.forEach(place -> Controls.loading(mark(place), false));
        working.clear();
        next.clear();
        last = null;
        onReset.run();
        for (LinearLayout card : cards.values()) {
            TextView status = card.findViewById(R.id.toolStatus);
            status.setText(R.string.tools_help);
            status.setVisibility(value ? TextView.GONE : TextView.VISIBLE);
        }
        enable();
        syncLoading();
    }

    void enable() {
        cards.forEach((label, card) -> Controls.enable(card.findViewById(R.id.toolControls), free(label)));
        page.enableExtras();
        for (View place : working) if (place instanceof Switch) place.setEnabled(false);
    }

    boolean free(int label) {
        if (!ready || reading != 0 || working.contains(cards.get(label))) return false;
        return page.allows(label);
    }

    private static TextView mark(View place) {
        return place instanceof Switch control ? control : place.findViewById(R.id.toolTitle);
    }

    Switch toggle(LinearLayout box, CharSequence title, Consumer<Boolean> action) {
        Switch[] control = new Switch[1];
        control[0] = Controls.toggle(box, title, on -> tap(control[0], () -> action.accept(on)));
        return control[0];
    }

    void tap(Switch control, Runnable action) {
        tapped = control;
        try {
            action.run();
        } finally {
            tapped = null;
        }
    }

    Button action(LinearLayout row, int label, String title, Runnable callback) {
        return Controls.button(row, title, () -> {
            if (!free(label)) return;
            current = label;
            callback.run();
        });
    }

    void message(String text) {
        message(current, text);
    }

    void message(int label, String text) {
        TextView status = cards.get(label).findViewById(R.id.toolStatus);
        status.setText(text);
        status.setVisibility(text.isEmpty() ? TextView.GONE : TextView.VISIBLE);
    }

    /** What the user picked on another screen. The activity may have started again behind it, so this waits for root. */
    void whenReady(Runnable task) {
        if (!ready) { picked = task; return; }
        task.run();
    }

    void pickDocument(Intent picker, int request) {
        try {
            activity.startActivityForResult(picker.addCategory(Intent.CATEGORY_OPENABLE), request);
        } catch (ActivityNotFoundException e) {
            message(tr("문서 선택기를 사용할 수 없습니다."));
        }
    }

    <T> void run(Callable<T> task, Consumer<T> done) {
        run(task, done, false);
    }

    /** Holds the whole page like a page read, for an import or undo that changes other cards too. */
    <T> void runPage(int card, Callable<T> task, Consumer<T> done) {
        current = card;
        run(task, done, true);
    }

    private <T> void run(Callable<T> task, Consumer<T> done, boolean holdPage) {
        if (!ready) return;
        int request = generation, card = current;
        // A page read and an import hold the page; everything else holds only its card.
        boolean wholePage = queued || holdPage;
        Switch control = tapped;
        View place = wholePage ? null : control != null ? control : cards.get(card);
        if (wholePage) reading++;
        else {
            working.add(place);
            Controls.loading(mark(place), true);
        }
        enable();
        syncLoading();
        int tab = selectedTab;
        Consumer<Runnable> finish = update -> activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed() || request != generation) return;
            if (wholePage) reading--;
            else {
                working.remove(place);
                Controls.loading(mark(place), working.contains(place));
            }
            enable();
            current = card;
            message("");
            try {
                update.run();
                if (wholePage) {
                    if (tab != selectedTab) page.reopen(selectedTab);
                    else readNext();
                }
            } finally {
                syncLoading();
            }
        });
        Runnable job = () -> {
            try {
                T result = task.call();
                finish.accept(() -> done.accept(result));
            } catch (MissingTargets missing) {
                finish.accept(() -> askTargets(missing, task, done, control, holdPage));
            } catch (Exception failure) {
                String reason = failure instanceof IOException ? failure.getMessage() : null;
                finish.accept(() -> message(reason == null ? tr("작업을 완료할 수 없습니다. 권한과 기기 상태를 확인하세요.") : reason));
            }
        };
        if (together == null) worker.execute(job);
        else together.add(() -> { job.run(); return null; });
    }

    /** For a dialog's button: another card's change may have ended while the dialog was open. */
    <T> void runOn(int card, Callable<T> task, Consumer<T> done) {
        current = card;
        run(task, done);
    }

    /** The refused task changed nothing, so it can simply run again once its targets are added. */
    private <T> void askTargets(MissingTargets missing, Callable<T> task, Consumer<T> done, Switch control, boolean holdPage) {
        int card = current;
        TargetsDialog.ask(missing, activity, () -> whenReady(() -> tap(control, () -> {
            current = card;
            run(() -> {
                root.addTargets(missing.targets);
                return task.call();
            }, result -> {
                done.accept(result);
                if (missing.reboot() && !page.asksRebootItself())
                    activity.askSoftReboot(tr("Vector 대상을 추가했습니다. 소프트 재부팅하면 동작합니다.\n\n"));
            }, holdPage);
        })), () -> message(card, tr("취소했습니다. 바뀐 것은 없습니다.")));
    }

    private void readNext() {
        if (reading > 0) return;
        queued = true;
        List<Callable<Void>> reads = together = new ArrayList<>();
        try {
            while (!next.isEmpty()) next.poll().run();
        } finally {
            together = null;
            if (!reads.isEmpty()) worker.execute(() -> {
                try {
                    RootControl.together(reads);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            });
            queued = false;
        }
        if (reading > 0 || last == null) return;
        Runnable task = last;
        last = null;
        queued = true;
        try {
            task.run(); // May be a change, so it waits for the reads.
        } finally {
            queued = false;
        }
    }
}
