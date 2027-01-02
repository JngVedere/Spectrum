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
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OPPO's search app (verified on 11.67.4.20) finds events only through ColorOS Calendar. With Google Calendar installed,
 * its calendar results come from Android's own calendar storage, which has the events of every account, and open in Google Calendar.
 */
final class CalendarSearchHooks {
  private CalendarSearchHooks() {}

  private static final String QSB = "com.heytap.quicksearchbox.", GOOGLE = "com.google.android.calendar";
  private static final String KEY = "calendar", TITLE = "Google 캘린더";
  /** Marks our rows: the app then opens them through its own "open event" method, with only the ID. */
  private static final String OURS = "spectrum:";

  static void install(ClassLoader cl) throws Exception {
    Constructor<?> newEvent;
    Method setId, setSourceProvider, setSubTitle, setMatchLight, setMatchDark, setIcon;
    Method light, dark, icon, limit, search, openEvent;
    try {
      Class<?> event = cl.loadClass(QSB + "core.localsearch.data.CalendarEventObject");
      newEvent = event.getConstructor(String.class);
      setId = event.getMethod("setId", String.class);
      setSourceProvider = event.getMethod("setSourceProvider", String.class);
      setSubTitle = event.getMethod("setSubTitle", String.class);
      setMatchLight = event.getMethod("setNameWithMatchBg", SpannableString.class);
      setMatchDark = event.getMethod("setNameWithMatchDarkBg", SpannableString.class);
      setIcon = event.getMethod("setIcon", Drawable.class);
      light = HookEnv.pinnedMethod(cl, "jg.c", "b", String.class, String.class);
      dark = HookEnv.pinnedMethod(cl, "jg.c", "f", String.class, String.class);
      icon = HookEnv.pinnedMethod(cl, QSB + "common.utils.AppIconUtil", "i", String.class);

      Class<?> source = cl.loadClass(QSB + "core.localsearch.source.CalendarSource");
      Class<?> params = cl.loadClass(QSB + "core.localsearch.SearchParams");
      Class<?> result = cl.loadClass(QSB + "core.localsearch.SearchResult");
      limit = source.getDeclaredMethod("resolveLimit", params);
      search = source.getDeclaredMethod("getSearchResult", String.class, params, result);
      openEvent = HookEnv.pinnedMethod(cl, "com.heytap.common.utils.e", "a", Context.class, String.class);
    } catch (ReflectiveOperationException otherBuild) {
      HookEnv.info("Google Calendar search skipped");
      return;
    }
    if (!Compatibility.ready(
        newEvent, setId, setSourceProvider, setSubTitle, setMatchLight, setMatchDark, setIcon,
        light, dark, icon, limit, search, openEvent)) {
      HookEnv.info("Google Calendar search skipped");
      return;
    }
    limit.setAccessible(true);
    HookEnv.hook(
        search,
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
              Object row = newEvent.newInstance(name);
              setId.invoke(row, OURS + id + ":" + begin + ":" + end);
              setSourceProvider.invoke(row, OURS);
              setSubTitle.invoke(row, DateUtils.formatDateRange(app, begin, end,
                  DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL
                      | (found.getInt(4) == 1 ? DateUtils.FORMAT_UTC : DateUtils.FORMAT_SHOW_TIME)));
              setMatchLight.invoke(row, light.invoke(null, query, name));
              setMatchDark.invoke(row, dark.invoke(null, query, name));
              setIcon.invoke(row, icon.invoke(null, GOOGLE));
              rows.add(row);
            }
          }
          return rows;
        });
    HookEnv.hook(
        openEvent,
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
    try {
      Class<?> preference = cl.loadClass("androidx.preference.Preference");
      Method key = preference.getMethod("getKey");
      Method setTitle = preference.getMethod("setTitle", CharSequence.class);
      Method setPrefIcon = preference.getMethod("setIcon", Drawable.class);
      if (Compatibility.preferenceReady(key, setTitle, setPrefIcon)) {
        HookEnv.hook(
            setTitle,
            chain -> KEY.equals(key.invoke(chain.getThisObject())) && installed(HookEnv.application())
                ? chain.proceed(new Object[] {TITLE})
                : chain.proceed());
        HookEnv.hook(
            setPrefIcon,
            chain -> {
              Drawable stock = (Drawable) chain.getArg(0);
              Context app = HookEnv.application();
              if (stock == null || !KEY.equals(key.invoke(chain.getThisObject())) || !installed(app)) return chain.proceed();
              Drawable google = (Drawable) icon.invoke(null, GOOGLE);
              if (google == null) return chain.proceed();
              // Same size as the app's icon: the page doesn't scale them.
              Bitmap image = Bitmap.createBitmap(
                  Math.max(1, stock.getIntrinsicWidth()), Math.max(1, stock.getIntrinsicHeight()), Bitmap.Config.ARGB_8888);
              google.setBounds(0, 0, image.getWidth(), image.getHeight());
              google.draw(new Canvas(image));
              return chain.proceed(new Object[] {new BitmapDrawable(app.getResources(), image)});
            });
      } else {
        HookEnv.info("Google Calendar settings skipped");
      }
    } catch (ReflectiveOperationException unavailable) {
      HookEnv.info("Google Calendar settings skipped");
    }
    HookEnv.info("Google Calendar search ready");
  }

  private static boolean installed(Context app) {
    return app.getPackageManager().getLaunchIntentForPackage(GOOGLE) != null;
  }

  /** Entry-point verification kept in a nested class so JVM tests can run without {@code XposedInterface}. */
  static final class Compatibility {
    private Compatibility() {}

    static boolean ready(
        Constructor<?> newEvent,
        Method setId,
        Method setSourceProvider,
        Method setSubTitle,
        Method setMatchLight,
        Method setMatchDark,
        Method setIcon,
        Method light,
        Method dark,
        Method icon,
        Method limit,
        Method search,
        Method openEvent) {
      if (newEvent == null || !Arrays.equals(newEvent.getParameterTypes(), new Class<?>[] {String.class})) return false;
      Class<?> event = newEvent.getDeclaringClass();
      return setter(event, setId, String.class)
          && setter(event, setSourceProvider, String.class)
          && setter(event, setSubTitle, String.class)
          && setter(event, setMatchLight, SpannableString.class)
          && setter(event, setMatchDark, SpannableString.class)
          && setter(event, setIcon, Drawable.class)
          && matches(light, false, true, SpannableString.class, String.class, String.class)
          && matches(dark, false, true, SpannableString.class, String.class, String.class)
          && !light.equals(dark)
          && matches(icon, false, true, null, String.class)
          && Drawable.class.isAssignableFrom(icon.getReturnType())
          && matches(limit, false, false, int.class)
          && limit.getParameterCount() == 1
          && search != null
          && !Modifier.isAbstract(search.getModifiers())
          && !Modifier.isStatic(search.getModifiers())
          && search.getParameterCount() == 3
          && search.getParameterTypes()[0] == String.class
          && search.getParameterTypes()[1] == limit.getParameterTypes()[0]
          && List.class.isAssignableFrom(search.getReturnType())
          && matches(openEvent, true, true, void.class, Context.class, String.class);
    }

    static boolean preferenceReady(Method key, Method setTitle, Method setIcon) {
      return matches(key, false, false, String.class)
          && matches(setTitle, true, false, void.class, CharSequence.class)
          && matches(setIcon, true, false, void.class, Drawable.class);
    }

    private static boolean setter(Class<?> owner, Method method, Class<?> param) {
      return method != null
          && !Modifier.isStatic(method.getModifiers())
          && !Modifier.isAbstract(method.getModifiers())
          && method.getDeclaringClass().isAssignableFrom(owner)
          && Arrays.equals(method.getParameterTypes(), new Class<?>[] {param});
    }

    private static boolean matches(
        Method method, boolean hooked, boolean isStatic, Class<?> returnType, Class<?>... params) {
      return method != null
          && (!hooked || !Modifier.isAbstract(method.getModifiers()))
          && Modifier.isStatic(method.getModifiers()) == isStatic
          && (returnType == null || method.getReturnType() == returnType)
          && (params.length == 0 && method.getParameterCount() == 1 && returnType == int.class
              || Arrays.equals(method.getParameterTypes(), params));
    }
  }
}
