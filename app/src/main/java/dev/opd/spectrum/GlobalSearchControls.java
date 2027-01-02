package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.ComponentName;
import android.content.Intent;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;

/** Global search app choice and opening it, for the Launcher page. */
final class GlobalSearchControls {
    private final ToolRunner runner;
    private String lastGlobalSearch = "";

    GlobalSearchControls(ToolRunner runner, LinearLayout box) {
        this.runner = runner;
        LinearLayout row = Controls.row(box);
        runner.action(row, R.string.global_search_title, tr("검색 앱 선택"), this::chooseGlobalSearch);
        runner.action(row, R.string.global_search_title, tr("검색 열어보기"), this::openGlobalSearch);
    }

    void refresh() {
        globalSearch(null);
    }

    private void globalSearch(String target) {
        runner.runOn(R.string.global_search_title, () -> {
            if (target != null) runner.root.globalSearchSet(target);
            return runner.root.globalSearch();
        }, raw -> {
            lastGlobalSearch = GlobalSearch.normalize(raw);
            List<GlobalSearch.Provider> providers = GlobalSearch.discover(runner.activity);
            String note = target == null ? "" : GlobalSearch.DEFAULT.equals(target)
                    ? "\n" + tr("시스템 기본으로 돌렸습니다.")
                    : "\n" + tr("전역 검색 앱을 바꿨습니다. 홈 화면에서 아래로 쓸어내려 확인하세요.");
            String hint = providers.size() <= 1
                    ? "\n" + tr("다른 검색 앱을 쓰려면 Pixel Search처럼 전역 검색을 지원하는 앱을 설치하세요.") : "";
            if (lastGlobalSearch.isEmpty()) {
                String fallback = GlobalSearch.systemDefaultComponent(runner.activity);
                String head = fallback.isEmpty() ? tr("시스템 기본")
                        : tr("시스템 기본  ·  %s", GlobalSearch.displayName(fallback, providers));
                runner.message(head + note + hint);
            } else {
                String name = GlobalSearch.displayName(lastGlobalSearch, providers);
                runner.message(tr("현재  ·  %s", name) + note + hint);
            }
        });
    }

    private void chooseGlobalSearch() {
        runner.runOn(R.string.global_search_title, () -> runner.root.globalSearch(), raw -> {
            lastGlobalSearch = GlobalSearch.normalize(raw);
            List<GlobalSearch.Provider> providers = GlobalSearch.discover(runner.activity);
            List<Popup.Row> rows = new ArrayList<>();
            for (GlobalSearch.Provider p : providers) rows.add(new Popup.Row(0, p.pkg(), p.label(), p.detail()));
            rows.add(new Popup.Row(R.drawable.nav_home, null, tr("시스템 기본"),
                    tr("지정한 전역 검색 앱을 지우고 ColorOS 기본값으로 되돌립니다.")));
            int selected = GlobalSearch.selectedIndex(lastGlobalSearch, providers);
            new Popup(runner.activity, R.drawable.nav_home, R.color.launcher_folder, tr("전역 검색 앱"))
                    .pick(rows, selected, which -> globalSearch(which < providers.size()
                            ? providers.get(which).component() : GlobalSearch.DEFAULT))
                    .cancel().show();
        });
    }

    private void openGlobalSearch() {
        runner.setCurrent(R.string.global_search_title);
        String active = lastGlobalSearch.isEmpty() ? GlobalSearch.systemDefaultComponent(runner.activity) : lastGlobalSearch;
        Intent intent = new Intent(GlobalSearch.ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!active.isEmpty()) {
            ComponentName component = ComponentName.unflattenFromString(active);
            if (component != null) intent.setComponent(component);
        }
        try {
            runner.activity.startActivity(intent);
        } catch (RuntimeException failed) {
            runner.message(tr("설정한 전역 검색 앱을 열지 못했습니다."));
        }
    }
}
