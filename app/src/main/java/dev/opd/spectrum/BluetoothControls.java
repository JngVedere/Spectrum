package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.pm.PackageManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Bluetooth codecs, LHDC v3 whitelist, and Bluetooth Phone Link controls. */
final class BluetoothControls {
    static final int LHDC_REQUEST = 22, PHONE_REQUEST = 26;

    private final ToolRunner runner;
    private final Map<String, Switch> codecs = new LinkedHashMap<>();
    private final Map<String, Button> slots = new LinkedHashMap<>();
    private final Switch lhdc;
    private Switch phone;
    private String codecReport = "";
    /** The LHDC v3 list, also while it is off. */
    private String lhdcList = "";
    private List<String> btPhoneTokens = List.of();
    private boolean phoneKnown;

    BluetoothControls(ToolRunner runner, LinearLayout codecBox, LinearLayout lhdcBox, boolean lab) {
        this.runner = runner;
        if (lab) for (String key : List.of("ssc", "l2hc"))
            codecs.put(key, runner.toggle(codecBox, codecTitle(key), on -> bluetooth("btset " + key + (on ? " 1" : " 0"))));
        LinearLayout codec = Controls.row(codecBox);
        if (lab) {
            for (String key : codecs.keySet()) slots.put(key, runner.action(codec, R.string.codecs, slotTitle(key), () -> pickSlot(key)));
            codec = Controls.row(codecBox);
            runner.action(codec, R.string.codecs, tr("Bluetooth 다시 켜기"), () -> confirmRestart(R.string.codecs));
        }
        runner.action(codec, R.string.codecs, tr("개발자 옵션"), () -> bluetooth("btoptions"));
        lhdc = runner.toggle(lhdcBox, tr("허용 목록 사용"), on -> {
            if (on && lhdcList.isEmpty()) runner.message(R.string.lhdc, tr("먼저 이어폰을 추가하세요."));
            else lhdc(on ? "on" : "off");
        });
        LinearLayout lhdcRow = Controls.row(lhdcBox);
        runner.action(lhdcRow, R.string.lhdc, tr("페어링 목록에서 추가"), () -> withBluetooth(LHDC_REQUEST, this::pairedDevices));
        runner.action(lhdcRow, R.string.lhdc, tr("주소 직접 입력"), () -> prefixDialog(lhdcList));
    }

    void attachPhoneLink(LinearLayout phoneBox) {
        phone = runner.toggle(phoneBox, tr("전화 문자 연동 사용"), on -> {
            if (on && btPhoneTokens.isEmpty()) runner.message(R.string.bt_phone_title, tr("먼저 원본 기기를 선택하세요."));
            else btPhone(() -> KeptList.PHONE.set(runner.activity, runner.root, on));
        });
        LinearLayout phoneRow = Controls.row(phoneBox);
        runner.action(phoneRow, R.string.bt_phone_title, tr("원본 기기 선택"), () -> withBluetooth(PHONE_REQUEST, this::pickPhoneLinkDevices));
        runner.action(phoneRow, R.string.bt_phone_title, tr("Bluetooth 다시 켜기"), () -> confirmRestart(R.string.bt_phone_title));
    }

    Switch phoneSwitch() {
        return phone;
    }

    boolean phoneKnown() {
        return phoneKnown;
    }

    boolean phoneChecked() {
        return phone != null && phone.isChecked();
    }

    void refreshBluetooth() {
        bluetooth(null);
    }

    void refreshPhoneLink() {
        btPhone(null);
    }

    void permissionAnswered(int request) {
        if (request == LHDC_REQUEST) runner.whenReady(this::pairedDevices);
        if (request == PHONE_REQUEST) runner.whenReady(this::pickPhoneLinkDevices);
    }

    private static String codecTitle(String key) {
        return key.equals("ssc") ? tr("SSC 활성화") : tr("L2HC 활성화");
    }

    private String slotTitle(String key) {
        return tr("%s 위치 · %s번", key.toUpperCase(Locale.ROOT), CodecSlots.saved(codecReport)[key.equals("ssc") ? 0 : 1]);
    }

    private void pickSlot(String key) {
        boolean ssc = key.equals("ssc");
        int[] now = CodecSlots.saved(codecReport);
        Set<Integer> offloaded = CodecSlots.offloaded(codecReport);
        List<Popup.Row> rows = new ArrayList<>();
        for (int slot = 0; slot < CodecSlots.NAMES.size(); slot++)
            rows.add(new Popup.Row(0, null, tr("%s번  ·  %s", slot, tr(CodecSlots.NAMES.get(slot))), CodecSlots.detail(slot, now, ssc, offloaded), !CodecSlots.free(slot)));
        new Popup(runner.activity, R.drawable.dev_headphones, R.color.audio_folder, tr("%s 위치", key.toUpperCase(Locale.ROOT)))
                .note(tr("이름은 순정 상태에서 그 자리에 있는 코덱입니다. Bluetooth를 다시 켜면 옮겨집니다."))
                .pick(rows, now[ssc ? 0 : 1], slot -> bluetooth("btslots " + CodecSlots.move(now, ssc, slot))).cancel().show();
    }

    private void confirmRestart(int card) {
        new Popup(runner.activity, R.drawable.dev_bluetooth, R.color.audio_folder, tr("Bluetooth 다시 켜기"))
                .message(tr("- 연결된 이어폰, 키보드, 펜이 잠시 끊깁니다.\n- 소리가 태블릿 스피커로 나올 수 있습니다."))
                .cancel().primary(tr("다시 켜기"), () -> {
                    if (card == R.string.bt_phone_title) btPhone(() -> runner.root.tool("btrestart"));
                    else bluetooth("btrestart");
                }).show();
    }

    /** Runs the change, if any, then reads everything back. */
    private void bluetooth(String change) {
        runner.runOn(R.string.codecs, () -> {
            if (change != null) runner.root.tool(change);
            String report = runner.root.tool("codecs");
            try {
                return new String[]{report, runner.root.overlay("lhdc status", null), null};
            } catch (IOException e) {
                return new String[]{report, null, e.getMessage()};
            }
        }, result -> {
            codecReport = result[0];
            runner.message(R.string.lhdc, DeviceOptions.lhdc(codecReport) + "\n" + (result[1] == null ? result[2] : lhdcState(result[1])));
            codecs.forEach((key, control) -> {
                String state = DeviceOptions.codecState(key, codecReport);
                Controls.label(control, codecTitle(key) + (state.isEmpty() ? "" : "\n" + state));
                control.setChecked(DeviceOptions.codecOn(key, codecReport));
            });
            slots.forEach((key, button) -> button.setText(slotTitle(key)));
        });
    }

    /** Shows the list's state on the switch and returns it as text. */
    private String lhdcState(String state) {
        boolean on = state.startsWith("active");
        int at = state.indexOf('=');
        lhdc.setChecked(on);
        lhdcList = at < 0 ? "" : state.substring(at + 1).trim();
        return tr("허용 목록  ·  ") + (lhdcList.isEmpty() ? tr("없음") : lhdcList + (on ? "" : tr(" (꺼짐)")));
    }

    private void lhdc(String change) {
        runner.runOn(R.string.lhdc, () -> runner.root.overlay("lhdc " + change, null),
                state -> runner.message(lhdcState(state) + tr("\nBluetooth를 껐다 켜면 반영됩니다.")));
    }

    /** Runs the change, if any, then reads the list back. */
    private void btPhone(ToolRunner.Step change) {
        phoneKnown = false;
        List<String> before = btPhoneTokens;
        runner.runOn(R.string.bt_phone_title, () -> {
            if (change != null) change.run();
            return runner.root.tool("btphone");
        }, state -> {
            String used = DeviceOptions.used(state);
            boolean on = !used.isEmpty();
            phoneKnown = true;
            phone.setChecked(on);
            btPhoneTokens = PhoneLinkPolicy.parseTokens(on ? used : KeptList.PHONE.kept(runner.activity));
            boolean loaded = state.contains("Phone link ready");
            boolean removed = change != null && !btPhoneTokens.containsAll(before);
            if (on && loaded && removed) runner.message(tr("원본 기기 %s대 · 뺀 기기는 Bluetooth를 다시 켜면 해제됩니다.", btPhoneTokens.size()));
            else if (on && loaded) runner.message(tr("원본 기기 %s대 · 동작 중 (Bluetooth에서 기기를 연결하세요)", btPhoneTokens.size()));
            else if (on) runner.message(tr("원본 기기 %s대 저장됨 · Bluetooth를 다시 켜면 동작합니다.", btPhoneTokens.size()));
            else runner.message((btPhoneTokens.isEmpty() ? tr("원본 기기 없음") : tr("꺼짐 · 저장된 원본 기기 %s대", btPhoneTokens.size()))
                    + (loaded ? tr(" · Bluetooth를 다시 켜면 해제됩니다.") : ""));
        });
    }

    /** What a paired device is, as far as it says so itself. */
    private static Popup.Row row(BluetoothDevice device, String detail) throws SecurityException {
        String name = device.getName();
        BluetoothClass type = device.getBluetoothClass();
        int major = type == null ? BluetoothClass.Device.Major.UNCATEGORIZED : type.getMajorDeviceClass();
        int kind = type == null ? 0 : type.getDeviceClass() & 0x3C, icon = R.drawable.dev_bluetooth;
        String what = tr("Bluetooth 기기");
        if (major == BluetoothClass.Device.Major.PHONE) { icon = R.drawable.dev_phone; what = tr("휴대폰"); }
        else if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) { icon = R.drawable.dev_headphones; what = tr("오디오 기기"); }
        else if (major == BluetoothClass.Device.Major.COMPUTER) {
            boolean tablet = kind == 0x10 || kind == 0x1C; // Handheld; tablet.
            icon = tablet ? R.drawable.dev_tablet : R.drawable.dev_computer;
            what = tablet ? tr("태블릿") : kind == 0x0C ? tr("노트북") : kind == 0x04 ? tr("데스크톱") : tr("컴퓨터");
        }
        else if (major == BluetoothClass.Device.Major.PERIPHERAL) {
            boolean pad = kind == 0x04 || kind == 0x08, pen = kind == 0x14 || kind == 0x1C; // Joystick, gamepad; tablet, pen.
            icon = pad ? R.drawable.nav_controller : pen ? R.drawable.dev_pen : R.drawable.dev_bluetooth;
            what = pad ? tr("컨트롤러") : pen ? tr("펜") : tr("입력 기기");
        }
        return new Popup.Row(icon, null, name == null || name.isBlank() ? tr("Bluetooth 기기") : name, detail == null ? what : what + "  ·  " + detail);
    }

    private void withBluetooth(int request, Runnable pick) {
        if (runner.activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) pick.run();
        else runner.activity.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, request);
    }

    private void pairedDevices() {
        if (runner.activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            prefixDialog(lhdcList);
            return;
        }
        try {
            BluetoothManager manager = runner.activity.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { runner.message(R.string.lhdc, tr("Bluetooth를 켜고 다시 시도하세요.")); return; }
            List<Popup.Row> names = new ArrayList<>();
            List<String> prefixes = new ArrayList<>();
            int likely = 0; // Earphones and headphones come first.
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String mac = device.getAddress();
                if (!BluetoothAdapter.checkBluetoothAddress(mac) || mac.equals("02:00:00:00:00:00")) continue;
                String prefix = mac.substring(0, 8).toLowerCase(Locale.ROOT);
                BluetoothClass type = device.getBluetoothClass();
                int at = type != null && DeviceOptions.earphones(type.getDeviceClass()) ? likely++ : names.size();
                names.add(at, row(device, prefix));
                prefixes.add(at, prefix);
            }
            if (names.isEmpty()) { prefixDialog(lhdcList); return; }
            Set<String> values = new TreeSet<>(lhdcList.isEmpty() ? List.of() : List.of(lhdcList.split(",")));
            boolean[] selected = new boolean[names.size()];
            for (int i = 0; i < selected.length; i++) selected[i] = values.contains(prefixes.get(i));
            new Popup(runner.activity, R.drawable.dev_bluetooth, R.color.audio_folder, tr("페어링된 기기"))
                    .note(tr("LHDC v3로 연결할 이어폰을 고르세요."))
                    .choose(names, selected, likely).cancel().primary(tr("다음"), () -> {
                        values.removeAll(prefixes);
                        for (int i = 0; i < selected.length; i++) if (selected[i]) values.add(prefixes.get(i));
                        prefixDialog(String.join(", ", values));
                    }).show();
        } catch (SecurityException denied) { prefixDialog(lhdcList); }
    }

    private void pickPhoneLinkDevices() {
        if (!runner.activity.developer()) return;
        if (runner.activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            runner.message(R.string.bt_phone_title, tr("Bluetooth 기기 목록 권한이 필요합니다."));
            return;
        }
        try {
            BluetoothManager manager = runner.activity.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { runner.message(R.string.bt_phone_title, tr("Bluetooth를 켜고 다시 시도하세요.")); return; }
            List<Popup.Row> names = new ArrayList<>();
            List<String> tokens = new ArrayList<>();
            int likely = 0; // Phones, tablets and laptops come first, with whatever is already picked.
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String token = PhoneLinkPolicy.token(device.getAddress());
                if (token == null || tokens.contains(token)) continue;
                BluetoothClass type = device.getBluetoothClass();
                boolean first = btPhoneTokens.contains(token) || type != null && PhoneLinkPolicy.likelySource(type.getDeviceClass());
                int at = first ? likely++ : names.size();
                names.add(at, row(device, null));
                tokens.add(at, token);
            }
            if (names.isEmpty()) { runner.message(R.string.bt_phone_title, tr("먼저 설정에서 연동할 기기를 Bluetooth 페어링하세요.")); return; }
            boolean[] selected = new boolean[tokens.size()];
            for (int i = 0; i < tokens.size(); i++) selected[i] = btPhoneTokens.contains(tokens.get(i));
            new Popup(runner.activity, R.drawable.dev_phone, R.color.audio_folder, tr("원본 기기 선택"))
                    .note(tr("최대 %s대까지 고를 수 있습니다.", PhoneLinkPolicy.MAX_DEVICES))
                    .choose(names, selected, likely).cancel().primary(tr("저장"), () -> {
                        List<String> chosen = new ArrayList<>();
                        for (int i = 0; i < selected.length; i++) if (selected[i]) chosen.add(tokens.get(i));
                        if (chosen.size() > PhoneLinkPolicy.MAX_DEVICES) {
                            runner.message(R.string.bt_phone_title, tr("최대 %s대까지만 선택할 수 있습니다.", PhoneLinkPolicy.MAX_DEVICES));
                            return;
                        }
                        btPhone(() -> KeptList.PHONE.use(runner.activity, runner.root, PhoneLinkPolicy.serialize(chosen)));
                    }).show();
        } catch (SecurityException denied) { runner.message(R.string.bt_phone_title, tr("Bluetooth 기기 목록을 읽을 수 없습니다.")); }
    }

    private void prefixDialog(String initial) {
        new Popup(runner.activity, R.drawable.dev_headphones, R.color.audio_folder, tr("LHDC v3 허용 목록"))
                .field(tr("이어폰 Bluetooth 주소의 앞 세 칸을 입력하세요. 앞부분이 같은 모든 기기에 적용됩니다. 완전 재부팅하면 꺼집니다."),
                        "40:ed:98, 11:22:33", initial, tr("적용"), text -> {
            try {
                lhdc("apply " + DeviceOptions.prefixes(text));
                return null;
            } catch (IllegalArgumentException invalid) {
                return invalid.getMessage();
            }
        }).show();
    }
}
