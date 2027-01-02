package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.Display;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 3-button home screen widget: Deep Dark Mode, Keep Awake, and Max Refresh Rate one-tap cycle.
 * Zero background polling (updatePeriodMillis=0): redrawn only on system update, resize, or state change.
 * Button clicks route through the non-exported {@link Action} receiver via explicit immutable PendingIntents.
 */
public class OpdWidget extends AppWidgetProvider {
    static final String ACTION_DIM = "dev.opd.spectrum.OPD_WIDGET_DIM";
    static final String ACTION_AWAKE = "dev.opd.spectrum.OPD_WIDGET_AWAKE";
    static final String ACTION_RATE = "dev.opd.spectrum.OPD_WIDGET_RATE";
    private static final Class<?>[] PROVIDERS = {OpdWidget.class, Wide4x2.class};

    private static final AtomicBoolean DIM_BUSY = new AtomicBoolean();
    private static final AtomicBoolean RATE_BUSY = new AtomicBoolean();
    private static ContentObserver rateObserver;

    /** ColorOS widget stack requires spanY >= 2 and matching declared cell size (4x2). */
    public static final class Wide4x2 extends OpdWidget {}

    /** Switches to the vertical 3-button stack when resized taller than wide (e.g. 1x3, 2x3). */
    static boolean useVertical(int widthDp, int heightDp) {
        return widthDp > 0 && heightDp > 0 && heightDp * 10 >= widthDp * 12;
    }

    /** Drops the second text line when the cell is tight so icons and labels stay unclipped. */
    static boolean useCompact(int widthDp, int heightDp, boolean vertical) {
        if (vertical) return heightDp > 0 && heightDp < 180;
        return (widthDp > 0 && widthDp < 190) || (heightDp > 0 && heightDp < 72);
    }

    static boolean isAllowedAction(String action) {
        return ACTION_DIM.equals(action) || ACTION_AWAKE.equals(action) || ACTION_RATE.equals(action);
    }

    @Override public void onEnabled(Context context) {
        watchRefreshRate(context);
        refreshAsync(context, null);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        watchRefreshRate(context);
        refreshAsync(context, goAsync());
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int widgetId, Bundle options) {
        watchRefreshRate(context);
        refreshAsync(context, goAsync());
    }

    /** Notifies tiles and widgets after an OpdSetting change. */
    static void changed(Context context, boolean dimChanged, boolean readingChanged) {
        Context app = context.getApplicationContext();
        if (dimChanged) {
            TileService.requestListeningState(app, new ComponentName(app, OpdDimTile.class));
            refresh(app);
        }
        if (readingChanged) {
            TileService.requestListeningState(app, new ComponentName(app, OpdReadingTile.class));
        }
    }

    /** Refreshes all instances of both 3x1 and 4x2 widgets from real current settings on the serialized worker. */
    static void refresh(Context context) {
        refreshAsync(context, null);
    }

    private static void refreshAsync(Context context, PendingResult pending) {
        if (context == null) {
            if (pending != null) pending.finish();
            return;
        }
        Context app = context.getApplicationContext();
        if (!hasInstances(app)) {
            if (pending != null) pending.finish();
            return;
        }
        RootControl.WORK.execute(() -> {
            try {
                OpdStore.Backend backend = OpdStore.backend(new RootControl(app));
                OpdStore.ToggleResult dim = OpdStore.readDim(backend);
                int hz = OpdStore.readRefreshRate(OpdStore.widgetStore(app), backend);
                renderAll(app, dim.ok() ? dim.on() : null, OpdKeepAwakeService.active(), hz);
            } finally {
                if (pending != null) pending.finish();
            }
        });
    }

    private static boolean hasInstances(Context app) {
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) return false;
        for (Class<?> provider : PROVIDERS) {
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, provider));
            if (ids != null && ids.length > 0) return true;
        }
        return false;
    }

    static void renderAll(Context app, Boolean dimOn, boolean awakeOn, int hz) {
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) return;
        for (Class<?> provider : PROVIDERS) {
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, provider));
            if (ids == null || ids.length == 0) continue;
            for (int widgetId : ids) {
                Bundle options = manager.getAppWidgetOptions(widgetId);
                int widthDp = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
                int heightDp = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                RemoteViews views = buildViews(app, widthDp, heightDp, dimOn, awakeOn, hz);
                manager.updateAppWidget(widgetId, views);
            }
        }
    }

    static RemoteViews buildViews(Context context, int widthDp, int heightDp, Boolean dimOn, boolean awakeOn, int hz) {
        boolean vertical = useVertical(widthDp, heightDp);
        boolean compact = useCompact(widthDp, heightDp, vertical);
        RemoteViews views = new RemoteViews(context.getPackageName(), vertical ? R.layout.opd_widget_vertical : R.layout.opd_widget);
        int textColor = context.getColor(R.color.widget_text);
        int subColor = context.getColor(R.color.widget_sub);
        int activeColor = context.getColor(R.color.widget_active);
        String on = tr("켜짐"), off = tr("꺼짐"), unknown = "-";

        boolean dimActive = Boolean.TRUE.equals(dimOn);
        String dimState = dimOn == null ? unknown : dimActive ? on : off;
        bindButton(context, views, R.id.widget_btn_dim, R.id.widget_icon_dim, R.id.widget_label_dim, R.id.widget_state_dim,
                tr("딥 다크"), tr("다크"), dimState, dimActive, compact, textColor, subColor, activeColor, ACTION_DIM, 1);

        bindButton(context, views, R.id.widget_btn_awake, R.id.widget_icon_awake, R.id.widget_label_awake, R.id.widget_state_awake,
                tr("켜진채 유지"), tr("유지"), awakeOn ? on : off, awakeOn, compact, textColor, subColor, activeColor, ACTION_AWAKE, 2);

        boolean rateActive = hz > 0;
        String rateState = OpdRefreshRate.label(hz);
        bindButton(context, views, R.id.widget_btn_rate, R.id.widget_icon_rate, R.id.widget_label_rate, R.id.widget_state_rate,
                tr("주사율"), rateState, rateState, rateActive, compact, textColor, subColor, activeColor, ACTION_RATE, 3);
        return views;
    }

    private static void bindButton(Context context, RemoteViews views, int btn, int icon, int title, int sub,
            String label, String compactLabel, String state, boolean active, boolean compact,
            int textColor, int subColor, int activeColor, String action, int requestCode) {
        views.setInt(btn, "setBackgroundResource", active ? R.drawable.opd_widget_btn_active : R.drawable.opd_widget_btn_idle);
        views.setInt(icon, "setColorFilter", active ? activeColor : textColor);
        views.setTextViewText(title, compact ? compactLabel : label);
        views.setTextColor(title, active ? activeColor : textColor);
        views.setViewVisibility(sub, compact ? View.GONE : View.VISIBLE);
        views.setTextViewText(sub, state);
        views.setTextColor(sub, active ? activeColor : subColor);
        views.setContentDescription(btn, label + " " + state);
        Intent intent = new Intent(context, Action.class).setAction(action);
        PendingIntent tap = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(btn, tap);
    }

    private static int[] deviceSupportedRates(Context context) {
        try {
            DisplayManager dm = context.getSystemService(DisplayManager.class);
            Display display = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (display == null) return OpdRefreshRate.RATES.clone();
            Display.Mode[] modes = display.getSupportedModes();
            float[] rates = new float[modes.length];
            for (int i = 0; i < modes.length; i++) rates[i] = modes[i].getRefreshRate();
            return OpdRefreshRate.supportedRates(rates);
        } catch (RuntimeException unavailable) {
            return OpdRefreshRate.RATES.clone();
        }
    }

    /** Releases our forced global refresh vote and updates widgets when ColorOS Settings changes the refresh key. */
    private static synchronized void watchRefreshRate(Context context) {
        if (rateObserver != null) return;
        Context app = context.getApplicationContext();
        rateObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override public void onChange(boolean selfChange) {
                RootControl.WORK.execute(() -> {
                    OpdStore.Backend backend = OpdStore.backend(new RootControl(app));
                    OpdStore.ToggleResult dim = OpdStore.readDim(backend);
                    int hz = OpdStore.readRefreshRate(OpdStore.widgetStore(app), backend);
                    renderAll(app, dim.ok() ? dim.on() : null, OpdKeepAwakeService.active(), hz);
                });
            }
        };
        try {
            app.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(OpdRefreshRate.KEY), false, rateObserver);
        } catch (RuntimeException unavailable) {
            rateObserver = null;
        }
    }

    /** Internal, non-exported click target for widget buttons; refuses every action outside the allowlist. */
    public static final class Action extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !isAllowedAction(intent.getAction())) return;
            String action = intent.getAction();
            Context app = context.getApplicationContext();
            Handler main = new Handler(Looper.getMainLooper());

            if (ACTION_AWAKE.equals(action)) {
                if (OpdKeepAwakeService.active()) {
                    OpdKeepAwakeService.stop(app);
                } else {
                    try {
                        app.startForegroundService(new Intent(app, OpdKeepAwakeService.class));
                    } catch (RuntimeException refused) {
                        refresh(app);
                        Toast.makeText(app, tr("‘켜진채 유지’를 켜지 못했습니다."), Toast.LENGTH_LONG).show();
                    }
                }
                return;
            }

            if (ACTION_DIM.equals(action)) {
                if (!DIM_BUSY.compareAndSet(false, true)) return;
                PendingResult pending = goAsync();
                RootControl.WORK.execute(() -> {
                    try {
                        OpdStore.Backend backend = OpdStore.backend(new RootControl(app));
                        OpdStore.ToggleResult result = OpdStore.toggleDim(OpdStore.originalsStore(app), backend);
                        int hz = OpdStore.readRefreshRate(OpdStore.widgetStore(app), backend);
                        if (result.ok()) {
                            renderAll(app, result.on(), OpdKeepAwakeService.active(), hz);
                            TileService.requestListeningState(app, new ComponentName(app, OpdDimTile.class));
                        } else {
                            OpdStore.ToggleResult actual = OpdStore.readDim(backend);
                            renderAll(app, actual.ok() ? actual.on() : null, OpdKeepAwakeService.active(), hz);
                            main.post(() -> Toast.makeText(app, result.error(), Toast.LENGTH_SHORT).show());
                        }
                    } finally {
                        DIM_BUSY.set(false);
                        pending.finish();
                    }
                });
                return;
            }

            if (ACTION_RATE.equals(action)) {
                if (!RATE_BUSY.compareAndSet(false, true)) return;
                PendingResult pending = goAsync();
                int[] supported = deviceSupportedRates(app);
                RootControl.WORK.execute(() -> {
                    try {
                        OpdStore.Backend backend = OpdStore.backend(new RootControl(app));
                        OpdStore.RateResult result = OpdStore.cycleRefreshRate(OpdStore.originalsStore(app), OpdStore.widgetStore(app), backend, supported);
                        OpdStore.ToggleResult dim = OpdStore.readDim(backend);
                        renderAll(app, dim.ok() ? dim.on() : null, OpdKeepAwakeService.active(), result.hz());
                        String toast = switch (result.change()) {
                            case FAILED -> result.error();
                            case COLOROS_ONLY -> tr("최대 주사율: %s", OpdRefreshRate.label(result.hz()));
                            case APPLIED -> tr("전역 최대 주사율: %s", OpdRefreshRate.label(result.hz()));
                        };
                        main.post(() -> Toast.makeText(app, toast, Toast.LENGTH_SHORT).show());
                    } finally {
                        RATE_BUSY.set(false);
                        pending.finish();
                    }
                });
            }
        }
    }
}
