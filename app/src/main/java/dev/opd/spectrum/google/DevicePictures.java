// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import static dev.opd.spectrum.Lang.tr;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The pictures and list icons, all from OPPO's own apps, that a device can be given, and how that app names a Bluetooth device. */
public final class DevicePictures {
  private DevicePictures() {}

  /** Picture name in the app to Korean label, in the order shown. */
  public static final Map<String, String> ALL =
    labels(
      "bt_tws_homepage", "이어폰",
      "bt_ows_homepage", "오픈형 이어폰",
      "bt_neck_homepage", "넥밴드",
      "bt_headset_homepage_gradient", "헤드폰",
      "default_bt_airpods_a2dp", "헤드폰 2",
      "airpods_nomal_open_lid", "AirPods",
      "airpods_pro_open_lid", "AirPods Pro",
      "airpods_max", "AirPods Max",
      "bt_a2dp_homepage", "스피커",
      "default_car", "자동차",
      "default_keyboard", "키보드",
      "default_pencil", "펜",
      "default_watch", "시계",
      "default_wristband", "밴드",
      "default_phone", "휴대폰",
      "default_pad", "태블릿",
      "default_computer", "노트북",
      "default_imac", "모니터",
      "default_tv", "TV",
      "default_camera", "카메라");

  /** Icons for the Bluetooth list. "bt_" ones are in the Bluetooth settings app, each for light and dark; the rest in Settings. */
  public static final Map<String, String> ICONS =
    labels(
      "bt_headset_hfp_ic", "이어폰",
      "bt_headset_hfp_general_ic", "헤드폰",
      "ic_media_speaker_device", "스피커",
      "bt_car_ic", "자동차",
      "ic_default_controller", "게임패드",
      "bt_lockscreen_ime_ic", "키보드",
      "bt_pointing_hid_ic", "마우스",
      "bt_ic_tablet_pencil", "펜",
      "bt_watch_ic", "시계",
      "bt_cellphone_ic", "휴대폰",
      "ic_media_tablet", "태블릿",
      "bt_laptop_ic", "노트북",
      "bt_tv_ic", "TV",
      "bt_imaging_ic", "프린터",
      "bt_hearing_aid_ic", "보청기",
      "bt_headphones_a2dp_ic", "음악",
      "bt_network_pan_ic", "Bluetooth");

  private static final Map<String, String> DEVICE_ICONS =
    labels(
      "bt_headset_hfp_ic", "icon_tws_left_right",
      "bt_headset_hfp_general_ic", "icon_bt_homecard",
      "ic_media_speaker_device", "icon_bt_a2dp_homecard",
      "bt_car_ic", "icon_car",
      "bt_lockscreen_ime_ic", "icon_keyboard",
      "bt_ic_tablet_pencil", "icon_pencil",
      "bt_watch_ic", "icon_watch",
      "bt_cellphone_ic", "icon_phone",
      "ic_media_tablet", "icon_pad",
      "bt_laptop_ic", "icon_pc",
      "bt_tv_ic", "icon_tv");

  /** The device app's own icon for one of the Bluetooth list, or null: it has none for a mouse, gamepad and a few more. */
  public static String deviceIcon(String icon) {
    return DEVICE_ICONS.get(icon);
  }

  private static Map<String, String> labels(String... list) {
    Map<String, String> all = new LinkedHashMap<>();
    for (int i = 0; i < list.length; i += 2) all.put(list[i], list[i + 1]);
    return Collections.unmodifiableMap(all);
  }

  /** The label of a picture or an icon. */
  public static String label(String name) {
    return tr(ALL.getOrDefault(name, ICONS.getOrDefault(name, "기본")));
  }

  /** The app's id for a Bluetooth device: the MD5 of its address. */
  public static String id(String address) {
    try {
      byte[] sum = MessageDigest.getInstance("MD5").digest(address.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder();
      for (byte b : sum) hex.append(String.format(Locale.ROOT, "%02x", b));
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A device id as a file name; other kinds of devices have ids of any form. */
  public static String fileName(String id) {
    return id.matches("[A-Za-z0-9]{1,64}") ? id : id(id);
  }

  /** The file the device app shows a chosen picture from. */
  public static String file(String picture) {
    return "IMG_spectrum_" + picture + ".webp";
  }

  /** The picture such a file holds, or null for the app's own files. */
  public static String fromFile(String file) {
    for (String picture : ALL.keySet()) if (file(picture).equals(file)) return picture;
    return null;
  }
}
