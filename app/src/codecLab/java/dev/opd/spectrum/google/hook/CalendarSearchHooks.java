// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Instances;
import android.text.SpannableString;
import android.text.format.DateUtils;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OPPO's search app 11.67.4 finds events only through ColorOS Calendar. With Google Calendar installed, its calendar
 * results come from Android's own calendar storage, which has the events of every account, and open in Google Calendar.
 */
final class CalendarSearchHooks {
  private CalendarSearchHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", GOOGLE = "com.google.android.calendar";
  private static final String KEY = "calendar", TITLE = "Google 캘린더";
  /** Marks our rows: the app then opens them through its own "open event" method, with only the ID. */
  private static final String OURS = "spectrum:";

  static void install(ClassLoader cl) throws Exception {
    Class<?> event = cl.loadClass(QSB + "core.localsearch.data.CalendarEventObject");
    Class<?> marks = cl.loadClass("jg.c");
    Method light = marks.getMethod("b", String.class, String.class), dark = marks.getMethod("f", String.class, String.class);
    Method icon = cl.loadClass(QSB + "common.utils.AppIconUtil").getMethod("i", String.class);

    Class<?> source = cl.loadClass(QSB + "core.localsearch.source.CalendarSource");
    Class<?> params = cl.loadClass(QSB + "core.localsearch.SearchParams");
    Method limit = source.getDeclaredMethod("resolveLimit", params);
    limit.setAccessible(true);
    HookEnv.hook(
        source.getDeclaredMethod("getSearchResult", String.class, params, cl.loadClass(QSB + "core.localsearch.SearchResult")),
        chain -> {
          Context app = HookEnv.application();
          if (!installed(app)) return chain.proceed();
          String query = (String) chain.getArg(0);
          int max = (Integer) limit.invoke(chain.getThisObject(), chain.getArg(1));
          List<Object> rows = new ArrayList<>();
          Set<Long> seen = new HashSet<>();
          long now = System.currentTimeMillis();
          Uri.Builder uri = Instances.CONTENT_SEARCH_URI.buildUpon();
          ContentUris.appendId(uri, now);
          ContentUris.appendId(uri, now + 365 * DateUtils.DAY_IN_MILLIS);
          try (Cursor found = app.getContentResolver().query(
              uri.appendPath(query).build(),
              new String[] {Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY},
              Instances.VISIBLE + "=1", null, Instances.BEGIN + " ASC")) {
            while (found != null && rows.size() < max && found.moveToNext()) {
              long id = found.getLong(0), begin = found.getLong(2), end = found.getLong(3);
              if (!seen.add(id)) continue; // A repeating event shows once, at its next time.
              String name = found.isNull(1) ? "" : found.getString(1);
              Object row = event.getConstructor(String.class).newInstance(name);
              set(row, "setId", String.class, OURS + id + ":" + begin + ":" + end);
              set(row, "setSourceProvider", String.class, OURS);
              set(row, "setSubTitle", String.class, DateUtils.formatDateRange(app, begin, end,
                  DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL
                      | (found.getInt(4) == 1 ? DateUtils.FORMAT_UTC : DateUtils.FORMAT_SHOW_TIME)));
              set(row, "setNameWithMatchBg", SpannableString.class, light.invoke(null, query, name));
              set(row, "setNameWithMatchDarkBg", SpannableString.class, dark.invoke(null, query, name));
              set(row, "setIcon", Drawable.class, icon.invoke(null, GOOGLE));
              rows.add(row);
            }
          }
          return rows;
        });
    HookEnv.hook(
        cl.loadClass("com.heytap.common.utils.e").getMethod("a", Context.class, String.class),
        chain -> {
          String id = String.valueOf(chain.getArg(1));
          if (!id.startsWith(OURS)) return chain.proceed();
          String[] time = id.substring(OURS.length()).split(":");
          HookEnv.application().startActivity(
              new Intent(Intent.ACTION_VIEW, Uri.withAppendedPath(CalendarContract.Events.CONTENT_URI, time[0]))
                  .setPackage(GOOGLE)
                  .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, Long.parseLong(time[1]))
                  .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, Long.parseLong(time[2]))
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
          return null;
        });

    // The search range settings.
    Class<?> preference = cl.loadClass("androidx.preference.Preference");
    Method key = preference.getMethod("getKey");
    HookEnv.hook(
        preference.getMethod("setTitle", CharSequence.class),
        chain -> KEY.equals(key.invoke(chain.getThisObject())) && installed(HookEnv.application())
            ? chain.proceed(new Object[] {TITLE})
            : chain.proceed());
    HookEnv.hook(
        preference.getMethod("setIcon", Drawable.class),
        chain -> {
          Drawable stock = (Drawable) chain.getArg(0);
          Context app = HookEnv.application();
          if (stock == null || !KEY.equals(key.invoke(chain.getThisObject())) || !installed(app)) return chain.proceed();
          // Same size as the app's icon: the page doesn't scale them.
          Bitmap image = Bitmap.createBitmap(
              Math.max(1, stock.getIntrinsicWidth()), Math.max(1, stock.getIntrinsicHeight()), Bitmap.Config.ARGB_8888);
          Drawable google = (Drawable) icon.invoke(null, GOOGLE);
          google.setBounds(0, 0, image.getWidth(), image.getHeight());
          google.draw(new Canvas(image));
          return chain.proceed(new Object[] {new BitmapDrawable(app.getResources(), image)});
        });
    HookEnv.info("Google Calendar search ready");
  }

  private static boolean installed(Context app) {
    return app.getPackageManager().getLaunchIntentForPackage(GOOGLE) != null;
  }

  private static void set(Object target, String setter, Class<?> type, Object value) throws Exception {
    target.getClass().getMethod(setter, type).invoke(target, value);
  }
}
