package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.Switch;
import dev.opd.spectrum.google.NetflixPresets;
import java.util.ArrayList;
import java.util.List;

/** Netflix preset switch, device choice and data clearing for the Display page. */
final class NetflixControls {
    private final ToolRunner runner;
    private final Switch netflix;

    NetflixControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        netflix = runner.toggle(box, netflixLabel(savedNetflix(runner.activity)),
                on -> netflix("nfset " + (on ? savedNetflix(runner.activity) : "0")));
        LinearLayout row = Controls.row(box);
        runner.action(row, R.string.netflix_title, tr("기기 선택"), this::chooseNetflixDevice);
        runner.action(row, R.string.netflix_title, tr("Netflix 데이터 지우기"), this::confirmNetflixClear);
    }

    void refresh() {
        netflix(null);
    }

    static String savedNetflix(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("netflix", Context.MODE_PRIVATE);
        return NetflixPresets.orDefault(prefs.getString("preset", NetflixPresets.DEFAULT)).id();
    }

    static void saveNetflix(Context context, String id) {
        context.getSharedPreferences("netflix", Context.MODE_PRIVATE).edit().putString("preset", id).apply();
    }

    private static String netflixLabel(String id) {
        NetflixPresets.Preset p = NetflixPresets.orDefault(id);
        return tr("%s로 표시\n%s", p.label(), tr(p.note()));
    }

    private void chooseNetflixDevice() {
        String currentId = savedNetflix(runner.activity);
        int checked = 0;
        List<Popup.Row> items = new ArrayList<>();
        for (int i = 0; i < NetflixPresets.ALL.size(); i++) {
            NetflixPresets.Preset p = NetflixPresets.ALL.get(i);
            items.add(new Popup.Row(p.label(), p.model() + "  ·  " + tr(p.note())));
            if (p.id().equals(currentId)) checked = i;
        }
        new Popup(runner.activity, R.drawable.nav_display, R.color.display_folder, tr("Netflix에 표시할 기기"))
                .note(tr("고르면 바로 적용됩니다."))
                .pick(items, checked, which -> netflix("nfset " + NetflixPresets.ALL.get(which).id())) // Remembered once it is on.
                .cancel().show();
    }

    private void confirmNetflixClear() {
        new Popup(runner.activity, R.drawable.nav_display, R.color.display_folder, tr("Netflix 데이터 지우기"))
                .message(tr("- Netflix에서 로그아웃됩니다.\n- 저장한 영상이 모두 지워집니다."))
                .cancel().primary(tr("지우기"), () -> runner.runOn(R.string.netflix_title, () -> runner.root.tool("nfclear"),
                        done -> runner.message(tr("Netflix 데이터를 지웠습니다. Netflix를 열어 다시 로그인하세요.")))).show();
    }

    /** Runs the change, if any, then reads the switch back. */
    private void netflix(String change) {
        runner.runOn(R.string.netflix_title, () -> {
            if (change != null) runner.root.tool(change);
            return runner.root.tool("netflix");
        }, state -> {
            NetflixPresets.Preset active = NetflixPresets.fromReport(state);
            boolean on = active != null;
            if (on) saveNetflix(runner.activity, active.id());
            NetflixPresets.Preset shown = on ? active : NetflixPresets.orDefault(savedNetflix(runner.activity));
            Controls.label(netflix, netflixLabel(shown.id()));
            netflix.setChecked(on);
            if (state.endsWith("ember")) runner.message(tr("Ember에서도 켜져 있습니다. 한쪽만 켜세요."));
            else if (change != null) runner.message((on ? tr("%s(으)로 켰습니다.", shown.label()) : tr("껐습니다."))
                    + tr(" Netflix 데이터를 지우고 다시 로그인하면 반영됩니다. 저장한 영상도 지워집니다."));
        });
    }
}
