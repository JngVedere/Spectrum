package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** System font switch, file picker, and preview dialog for the Display page. */
final class FontControls {
    static final int REQUEST = 21;

    private final ToolRunner runner;
    private final Switch toggle;
    private boolean saved;

    FontControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        toggle = runner.toggle(box, tr("고른 글꼴 사용"), this::toggle);
        runner.action(Controls.row(box), R.string.font_title, tr("글꼴 파일 선택"), this::pick);
    }

    static String savedName(Context context) {
        return FontPreview.sanitizeName(context.getSharedPreferences("font", Context.MODE_PRIVATE).getString("name", ""));
    }

    private static void saveName(Context context, String name) {
        String clean = FontPreview.sanitizeName(name);
        SharedPreferences.Editor edit = context.getSharedPreferences("font", Context.MODE_PRIVATE).edit();
        if (clean.isEmpty()) edit.remove("name");
        else edit.putString("name", clean);
        edit.apply();
    }

    void refresh() {
        runner.runOn(R.string.font_title, () -> runner.root.overlay("font status", null), this::show);
    }

    void preview(Uri uri) {
        runner.whenReady(() -> openPreview(uri));
    }

    private void show(String state) {
        boolean on = state.equals("active");
        toggle.setChecked(on);
        saved = !state.equals("stock");
        String name = savedName(runner.activity);
        runner.message(on ? FontPreview.activeLabel(name) : tr("기본 글꼴 사용 중") + (saved && !name.isEmpty() ? tr(" · 저장된 글꼴 - %s", name) : ""));
    }

    private void toggle(boolean on) {
        if (on && !saved) {
            runner.message(R.string.font_title, tr("먼저 글꼴 파일을 선택하세요."));
            return;
        }
        runner.runOn(R.string.font_title, () -> runner.root.overlay(on ? "font on" : "font off", null), state -> {
            show(state);
            changed(on ? tr("고른 글꼴로 바꿨습니다.") : tr("기본 글꼴로 되돌렸습니다."));
        });
    }

    /** Zygote loads the system font once, so running and new apps keep the old one until it restarts. */
    private void changed(String done) {
        runner.message(done + tr(" 소프트 재부팅하면 화면에 반영됩니다."));
        runner.activity.askSoftReboot(done + tr(" 시스템과 앱에 반영하려면 소프트 재부팅이 필요합니다.\n\n"));
    }

    private void pick() {
        runner.pickDocument(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), REQUEST);
    }

    private void openPreview(Uri uri) {
        runner.runOn(R.string.font_title, () -> FontPreview.read(runner.activity.getContentResolver(), uri), preview -> {
            TextView sample = new TextView(runner.activity);
            sample.setTypeface(preview.typeface());
            Controls.textSize(sample, R.dimen.text_headline);
            sample.setTextColor(runner.activity.getColor(R.color.primary_text));
            sample.setGravity(Gravity.CENTER);
            sample.setBackgroundResource(R.drawable.popup_field);
            int gap = Controls.size(sample, R.dimen.space_l);
            sample.setPadding(gap, gap, gap, gap);
            sample.setText("Spectrum 0123456789\n가나다 한글 테스트");
            String coverage = preview.korean() ? tr("한글 샘플 포함") : tr("한글은 기존 대체 글꼴 사용");
            LinearLayout box = new LinearLayout(runner.activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(sample, -1, -2);
            TextView notice = new TextView(runner.activity, null, 0, R.style.Copy);
            notice.setPadding(0, gap, 0, 0);
            box.addView(notice, -1, -2);
            notice.setText(Paragraphs.of(runner.activity, coverage + tr("\n- 신뢰하는 파일만 적용하세요.\n- 기본 글꼴(Roboto)만 잠시 바꿉니다.\n- 일부 화면은 바로 바뀌지 않을 수 있습니다.\n- 글자가 깨지면 완전 재부팅하세요. 원래대로 돌아옵니다.")));
            new Popup(runner.activity, R.drawable.nav_display, R.color.display_folder, tr("시스템 글꼴 미리보기")).note(preview.name())
                    .view(box).cancel().primary(tr("임시 적용"), () -> runner.runOn(R.string.font_title, () -> runner.root.overlay("font apply", preview.data()),
                            result -> {
                                saveName(runner.activity, preview.name());
                                show(result);
                                changed(tr("임시 글꼴을 적용했습니다."));
                            })).show();
        });
    }
}
