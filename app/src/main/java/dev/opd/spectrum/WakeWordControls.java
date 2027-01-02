package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Screen-off "Hey Google" wake-word toggle and voice training dialog. */
final class WakeWordControls {
    private final ToolRunner runner;
    private final BooleanSupplier opensAssistant;
    private final Switch toggle;
    private final Button learn, forget;
    private boolean known, learned;
    private Popup lesson;

    WakeWordControls(ToolRunner runner, LinearLayout assist, BooleanSupplier opensAssistant) {
        this.runner = runner;
        this.opensAssistant = opensAssistant;
        toggle = runner.toggle(assist, tr("화면 꺼짐 “Hey Google” 호출"), on -> {
            if (on && !learned) {
                runner.message(R.string.assist_title, tr("먼저 목소리를 등록하세요."));
                return;
            }
            load("wakewordset " + (on ? "enable" : "disable"));
        });
        LinearLayout row = Controls.row(assist);
        learn = Controls.button(row, tr("화면 꺼짐 “Hey Google” 등록"), () -> {
            if (!runner.free(R.string.assist_title)) return;
            if (learned) confirmRelearn();
            else startLearn();
        });
        forget = Controls.button(row, tr("등록한 목소리 지우기"), () -> {
            if (!runner.free(R.string.assist_title) || !learned) return;
            confirmForget();
        });
    }

    void reset() {
        known = false;
        learned = false;
    }

    void close() {
        if (lesson != null) lesson.dialog.dismiss();
    }

    boolean inLesson() {
        return lesson != null;
    }

    void enable() {
        boolean free = runner.free(R.string.assist_title);
        toggle.setEnabled(free && known);
        learn.setEnabled(free);
        forget.setEnabled(free && learned);
    }

    void refresh() {
        load(null);
    }

    void syncNeeds() {
        String problem = Packages.problem(runner.activity, GoogleSettings.GOOGLE);
        Controls.label(toggle, tr("화면 꺼짐 “Hey Google” 호출") + (!toggle.isChecked() ? "" : problem != null ? "\nGoogle · " + problem
                : opensAssistant.getAsBoolean() ? "" : "\n" + runner.activity.getString(R.string.wake_word_needs)));
    }

    /** Runs the change, if any, then reads the wake-word state back. */
    private void load(String change) {
        runner.runOn(R.string.assist_title, () -> {
            if (change != null) runner.root.tool(change);
            return List.of(runner.root.tool("wakeword").split("\n"));
        }, lines -> {
            known = true;
            learned = lines.contains("learned");
            toggle.setChecked(lines.contains("on"));
            syncNeeds();
            learn.setText(learned ? tr("목소리 다시 등록") : tr("화면 꺼짐 “Hey Google” 등록"));
            runner.enable();
            if ("wakewordset forget".equals(change))
                runner.message(tr("등록한 목소리를 지웠습니다. 화면이 꺼지면 더 듣지 않습니다."));
            else if ("wakewordset enable".equals(change))
                runner.message(tr("화면 꺼짐 “Hey Google” 호출을 켰습니다."));
            else if ("wakewordset disable".equals(change))
                runner.message(tr("화면 꺼짐 “Hey Google” 호출을 껐습니다. 등록한 목소리는 유지됩니다."));
        });
    }

    private void confirmForget() {
        new Popup(runner.activity, R.drawable.nav_google, R.color.google_folder, tr("등록한 목소리 지우기"))
                .message(tr("- 다시 쓰려면 목소리를 새로 등록해야 합니다.\n- 잠시 멈추려면 지우지 말고 스위치를 끄세요."))
                .cancel().primary(tr("지우기"), () -> load("wakewordset forget")).show();
    }

    private void confirmRelearn() {
        new Popup(runner.activity, R.drawable.nav_google, R.color.google_folder, tr("목소리 다시 등록"))
                .message(tr("- 새로 등록하면 기존 목소리가 바뀝니다.\n- 도중에 멈추면 기존 목소리도 지워질 수 있습니다."))
                .cancel().primary(tr("다시 등록"), this::startLearn).show();
    }

    /** Checked first, so the question about Vector's targets comes before the lesson and not over it. */
    private void startLearn() {
        String action = "wakewordset train";
        runner.runOn(R.string.assist_title, () -> {
            runner.root.require(action, HookTargets.of(action));
            return action;
        }, checked -> startLesson());
    }

    /** Shows each step WakeWordHooks sends from OPPO's wake-word app; closing the dialog early stops the lesson. */
    private void startLesson() {
        Popup popup = new Popup(runner.activity, R.drawable.nav_google, R.color.google_folder, tr("“헤이 구글” 등록"))
                .message(tr("준비하고 있습니다. 안내가 나오면 말하세요.")).button(tr("닫기"), () -> {});
        Dialog dialog = popup.dialog;
        dialog.setCanceledOnTouchOutside(false);
        lesson = popup;
        // Outlives the activity: the dialog's dismissal arrives after onDestroy.
        Context app = runner.activity.getApplicationContext();
        boolean[] over = {false}, started = {false};
        BroadcastReceiver steps = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent step) {
                popup.message(tr(step.getStringExtra("text"), step.getIntExtra("number", 0)));
                boolean done = step.getBooleanExtra("done", false);
                boolean ok = step.getBooleanExtra("learned", false);
                over[0] = done;
                // The old voice is gone now. Saved at once: Spectrum may not live to see the end of the lesson.
                if (step.getBooleanExtra("started", false) && !started[0]) {
                    started[0] = true;
                    runner.worker.execute(() -> {
                        try {
                            runner.root.tool("wakewordset clear");
                        } catch (IOException | InterruptedException ignored) {
                            // The card then still shows the old voice; a new lesson sets it right.
                        }
                    });
                }
                if (ok) runner.worker.execute(() -> {
                    try {
                        runner.root.tool("wakewordset on");
                    } catch (IOException | InterruptedException failed) {
                        runner.activity.runOnUiThread(() -> popup.message(tr("목소리는 등록했지만 호출어를 켜지 못했습니다. 다시 등록하세요.")));
                    }
                    runner.activity.runOnUiThread(() -> { if (!runner.activity.isDestroyed()) runner.whenReady(this::refreshLater); });
                });
            }

            private void refreshLater() {
                load(null);
            }
        };
        // Only system apps hold this permission, so no ordinary app can write in the dialog.
        app.registerReceiver(steps, new IntentFilter("dev.opd.spectrum.WAKE_WORD"),
                "android.permission.CAPTURE_AUDIO_HOTWORD", null, Context.RECEIVER_EXPORTED);
        dialog.setOnDismissListener(d -> {
            lesson = null;
            app.unregisterReceiver(steps);
            if (!over[0]) runner.worker.execute(() -> {
                try {
                    runner.root.tool("wakewordset stop");
                } catch (IOException | InterruptedException ignored) {
                    // The lesson also ends by itself after two minutes.
                }
                runner.activity.runOnUiThread(() -> { if (!runner.activity.isDestroyed()) runner.whenReady(this::refresh); });
            });
            else if (!runner.activity.isDestroyed()) runner.whenReady(this::refresh);
        });
        popup.show();
        runner.runOn(R.string.assist_title, () -> {
            try {
                return runner.root.tool("wakewordset train");
            } catch (IOException failed) {
                over[0] = true;
                runner.activity.runOnUiThread(dialog::dismiss); // The card shows why.
                throw new IOException(failed.getMessage()); // Never asks about targets here: the dialog is gone.
            }
        }, startedNow -> {});
    }
}
