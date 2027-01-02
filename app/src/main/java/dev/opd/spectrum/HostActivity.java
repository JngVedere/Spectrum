package dev.opd.spectrum;

import android.app.Activity;

/** What the pages and cards may ask of the activity around them, so that none of them depends on {@link MainActivity}. */
abstract class HostActivity extends Activity {
    /** Each tab with its page. */
    static final int[][] PAGES = {{R.id.homeTab, R.id.homePage}, {R.id.globalTab, R.id.globalPage}, {R.id.googleTab, R.id.googlePage},
            {R.id.appsTab, R.id.appsPage}, {R.id.linksTab, R.id.linksPage}, {R.id.launcherTab, R.id.launcherPage},
            {R.id.displayTab, R.id.displayPage}, {R.id.barTab, R.id.barPage}, {R.id.audioTab, R.id.audioPage}, {R.id.inputTab, R.id.inputPage},
            {R.id.performanceTab, R.id.performancePage}, {R.id.systemTab, R.id.systemPage},
            {R.id.opdTab, R.id.opdPage}, {R.id.opdToolsTab, R.id.opdToolsPage}, {R.id.opdGuardTab, R.id.opdGuardPage}, {R.id.opdAdvancedTab, R.id.opdAdvancedPage},
            {R.id.developerTab, R.id.developerPage}, {R.id.settingsTab, R.id.settingsPage}, {R.id.licensesTab, R.id.licensesPage}};

    /** {@code reason} is shown above the question. An empty reason marks nothing. */
    void askSoftReboot(String reason) { askSoftReboot("other", reason); }

    /** Marks {@code key} while asking, so a later off can clear the highlight. */
    abstract void askSoftReboot(String key, String reason);

    /** Marks or clears one option waiting for a soft reboot. Call on the main thread. */
    abstract void needsReboot(String key, boolean needed);

    /** Whether the hidden developer page is open. */
    abstract boolean developer();

    abstract void developer(boolean on);

    abstract void reloadApps();

    /** Root for {@code total} changes, with their progress on the screen. */
    abstract SettingsBackup.Root counting(RootControl root, int total);
}
