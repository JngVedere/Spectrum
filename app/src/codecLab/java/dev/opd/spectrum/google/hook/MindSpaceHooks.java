// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google.hook;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import dev.opd.spectrum.google.GoogleSettings;
import dev.opd.spectrum.google.MemoryText;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Mind Space (Breeno Memory 17.7.2): "Gemini로 보내기" in a memory's share dialog. */
final class MindSpaceHooks {
  private MindSpaceHooks() {}

  static final String APP = "com.oplus.aimemory";
  private static final String GEMINI = "com.google.android.apps.bard";

  static void install(ClassLoader cl) throws Exception {
    Class<?> builder = cl.loadClass("com.coui.appcompat.dialog.COUIAlertDialogBuilder");
    Class<?> page = cl.loadClass("com.oplus.aimemory.business.detail.MemoryDetailFragment");
    Class<?> model = cl.loadClass("com.oplus.aimemory.business.detail.MemoryDetailViewModel");
    Class<?> memory = cl.loadClass("com.oplus.aimemory.db.bean.MemoryWithDetails");
    Method items = builder.getMethod("setItems", CharSequence[].class, DialogInterface.OnClickListener.class);
    Method provider = cl.loadClass("androidx.core.content.FileProvider")
        .getMethod("getUriForFile", Context.class, String.class, File.class);
    Method activity = page.getMethod("requireActivity");
    Method getModel = null;
    for (Method m : page.getDeclaredMethods())
      if (m.getReturnType() == model && m.getParameterCount() == 0) getModel = m;
    getModel.setAccessible(true);
    Method pageModel = getModel;
    Field open = ofType(model, memory);

    // The dialog's "share via link" button is the only one in the app whose listener holds the memory page.
    HookEnv.hook(
        builder.getMethod("setNeutralButton", int.class, DialogInterface.OnClickListener.class),
        chain -> {
          Object listener = chain.getArg(1);
          Field owner = listener == null ? null : ofType(listener.getClass(), page);
          if (owner != null && HookEnv.on(GoogleSettings.GLOBAL)) {
            Object shown = owner.get(listener);
            Activity host = (Activity) activity.invoke(shown);
            if (!HookEnv.canOpen(host, share("text/plain")) && !HookEnv.canOpen(host, share("image/*"))) return chain.proceed();
            DialogInterface.OnClickListener send = (dialog, which) -> {
              dialog.dismiss();
              Activity from = null;
              try {
                from = (Activity) activity.invoke(shown);
                send(from, open.get(pageModel.invoke(shown)), provider);
              } catch (Throwable t) {
                HookEnv.error("Gemini share failed", t);
                if (from != null)
                  Toast.makeText(from, t instanceof ActivityNotFoundException ? tr("Gemini 앱을 설치해 주세요") : tr("Gemini로 보내지 못했어요"), Toast.LENGTH_SHORT).show();
              }
            };
            items.invoke(chain.getThisObject(), new CharSequence[] {tr("Gemini로 보내기")}, send);
          }
          return chain.proceed();
        });
    HookEnv.info("Mind Space ready");
  }

  private static Intent share(String type) {
    return new Intent(Intent.ACTION_SEND).setPackage(GEMINI).setType(type);
  }

  private static void send(Activity from, Object details, Method provider) throws Exception {
    if (!HookEnv.on(GoogleSettings.GLOBAL)) return;
    Object memory = get(details, "getMemory");
    Object summary = get(memory, "getDataAbstract");
    String text = MemoryText.of(
        (String) get(summary, "getTitle"), (String) get(summary, "getSummary"), (String) get(memory, "getDataText"), (String) get(memory, "getNotes"));
    Intent intent = share("text/plain").putExtra(Intent.EXTRA_TEXT, text);
    Uri image = HookEnv.canOpen(from, share("image/*")) ? image(from, (List<?>) get(details, "getImageList"), provider) : null;
    if (image != null) {
      intent.setType("image/*").putExtra(Intent.EXTRA_STREAM, image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      intent.setClipData(ClipData.newRawUri(null, image));
    } else if (text.isEmpty()) throw new IllegalStateException("nothing to send");
    if (!HookEnv.canOpen(from, intent)) throw new ActivityNotFoundException();
    from.startActivity(intent);
  }

  /** The memory's first picture, copied to the folder the app already shares pictures from; null if it isn't on the device. */
  private static Uri image(Context context, List<?> images, Method provider) throws Exception {
    for (Object entry : images) {
      Uri uri = Uri.parse(String.valueOf(entry));
      if (uri.getScheme() == null) uri = Uri.fromFile(new File(uri.toString()));
      File copy = new File(context.getCacheDir(), "share_image/" + new File(String.valueOf(uri.getPath())).getName());
      copy.getParentFile().mkdirs();
      try (InputStream in = context.getContentResolver().openInputStream(uri)) {
        Files.copy(in, copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return (Uri) provider.invoke(null, context, APP + ".fileprovider", copy);
      } catch (IOException | SecurityException e) {
        HookEnv.error("picture not on the device: " + uri.getScheme() + " " + uri.getAuthority(), e);
      }
    }
    return null;
  }

  private static Object get(Object from, String getter) throws Exception {
    return from == null ? null : from.getClass().getMethod(getter).invoke(from);
  }

  private static Field ofType(Class<?> cls, Class<?> type) {
    for (Field f : cls.getDeclaredFields())
      if (f.getType() == type) {
        f.setAccessible(true);
        return f;
      }
    return null;
  }
}
