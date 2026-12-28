package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

import static android.media.AudioManager.STREAM_MUSIC;

public final class VolumeKeys extends AccessibilityService {
    static final String PREFS = "media_keys";
    private int consumed;

    @Override protected boolean onKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        boolean up = key == KeyEvent.KEYCODE_VOLUME_UP;
        int bit = up ? 1 : 2;
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean handled = (consumed & bit) != 0;
            consumed &= ~bit;
            return handled;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null || audio.getMode() != AudioManager.MODE_NORMAL || !audio.isMusicActive()) return false;
        if (up && prefs.getBoolean("block", false)) {
            consumed |= bit;
            return true;
        }
        int steps = prefs.getInt("steps", 0);
        if (steps <= 0 || audio.isVolumeFixed()) return false;
        int max = audio.getStreamMaxVolume(STREAM_MUSIC);
        int min = audio.getStreamMinVolume(STREAM_MUSIC);
        if (steps > max - min) return false;
        int current = audio.getStreamVolume(STREAM_MUSIC);
        int next = DeviceOptions.volume(current, min, max, steps, up);
        try {
            audio.setStreamVolume(STREAM_MUSIC, next, AudioManager.FLAG_SHOW_UI);
            consumed |= bit;
            return true;
        } catch (SecurityException denied) {
            return false;
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() { consumed = 0; }

    static boolean enabled(Context context) {
        return context.getSystemService(AccessibilityManager.class)
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).stream()
                .anyMatch(s -> VolumeKeys.class.getName().equals(s.getResolveInfo().serviceInfo.name));
    }

    static void configure(Activity activity, LinearLayout box) {
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, MODE_PRIVATE);
        AudioManager audio = activity.getSystemService(AudioManager.class);
        int max = audio.getStreamMaxVolume(STREAM_MUSIC) - audio.getStreamMinVolume(STREAM_MUSIC);
        TextView help = new TextView(activity, null, 0, R.style.Copy);
        help.setText(R.string.key_disclosure);
        box.addView(help);
        Map<Integer, Button> choices = new HashMap<>();
        LinearLayout row = Controls.row(box);
        row.setContentDescription(tr("미세 볼륨"));
        for (int steps : new int[]{0, 20, 50, 100, 160}) {
            if (steps > max) continue;
            choices.put(steps, Controls.button(row, steps == 0 ? tr("시스템 기본 간격") : tr("%s단계", steps),
                    () -> prefs.edit().putInt("steps", steps).apply()));
        }
        Switch block = Controls.toggle(box, tr("미디어 재생 중 볼륨 올림 키 차단"),
                on -> prefs.edit().putBoolean("block", on).apply());
        Controls.button(Controls.row(box), tr("접근성 설정에서 서비스 켜기 / 끄기"),
                () -> activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        // The quick settings tile writes the same preferences.
        SharedPreferences.OnSharedPreferenceChangeListener render = (p, key) -> {
            choices.forEach((steps, b) -> Controls.highlight(b, steps == p.getInt("steps", 0)));
            block.setChecked(p.getBoolean("block", false));
        };
        block.setTag(render); // Preferences hold listeners weakly.
        prefs.registerOnSharedPreferenceChangeListener(render);
        render.onSharedPreferenceChanged(prefs, null);
    }
}
