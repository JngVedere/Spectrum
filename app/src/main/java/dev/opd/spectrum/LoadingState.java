package dev.opd.spectrum;

import java.util.function.Consumer;

/** Coordinates the single centred loading mark across root refresh, overview, apps and tool pages. */
final class LoadingState {
    private final int homeTab, appsTab;
    private final Consumer<Boolean> onChange;
    private int tab, toolsTab, batch;
    private boolean refreshing, dashboard, everyPage, apps, tools, shown;

    LoadingState(int homeTab, int appsTab, Consumer<Boolean> onChange) {
        this.homeTab = homeTab;
        this.appsTab = appsTab;
        this.tab = homeTab;
        this.onChange = onChange;
    }

    void batch(Runnable changes) {
        batch++;
        try {
            changes.run();
        } finally {
            if (--batch == 0) sync();
        }
    }

    void tab(int tab) {
        this.tab = tab;
        sync();
    }

    void refreshing(boolean active) {
        refreshing = active;
        sync();
    }

    void dashboard(boolean active, boolean everyPage) {
        dashboard = active;
        this.everyPage = everyPage;
        sync();
    }

    void apps(boolean active) {
        apps = active;
        sync();
    }

    void tools(int tab, boolean active) {
        toolsTab = active ? tab : 0;
        tools = active;
        sync();
    }

    boolean visible() {
        return refreshing
                || (dashboard && (everyPage || tab == homeTab))
                || (apps && tab == appsTab)
                || (tools && toolsTab == tab);
    }

    private void sync() {
        if (batch > 0) return;
        boolean next = visible();
        if (next == shown) return;
        shown = next;
        onChange.accept(next);
    }
}
