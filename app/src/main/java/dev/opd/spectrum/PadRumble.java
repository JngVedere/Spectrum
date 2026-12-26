package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.hardware.usb.*;
import android.os.CombinedVibration;
import android.os.VibrationEffect;
import android.os.VibratorManager;
import android.view.InputDevice;

import java.io.IOException;
import java.util.HexFormat;

final class PadRumble {
    private PadRumble() {}

    static void test(Activity activity, ToolsPanel panel) {
        UsbManager usb = activity.getSystemService(UsbManager.class);
        if (usb != null) for (UsbDevice device : usb.getDeviceList().values()) {
            if (device.getVendorId() != 0x1532 || device.getProductId() != 0x0724) continue;
            if (usb.hasPermission(device)) panel.run(() -> pulse(usb, device), panel::message);
            else {
                panel.message(tr("USB 권한을 허용한 뒤 다시 누르세요."));
                usb.requestPermission(device, PendingIntent.getBroadcast(activity, 0,
                        new Intent("dev.opd.spectrum.USB").setPackage(activity.getPackageName()), PendingIntent.FLAG_IMMUTABLE));
            }
            return;
        }
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice pad = InputDevice.getDevice(id);
            if (pad == null || pad.isVirtual() || !pad.isExternal() || !pad.supportsSource(InputDevice.SOURCE_GAMEPAD)) continue;
            VibratorManager motors = pad.getVibratorManager();
            if (motors.getVibratorIds().length == 0) continue;
            motors.vibrate(CombinedVibration.createParallel(VibrationEffect.createOneShot(150, 80)));
            panel.message(tr("%s · 150ms 진동을 보냈습니다.", pad.getName()));
            return;
        }
        panel.message(tr("진동 모터를 제공하는 외장 게임패드 또는 HID 모드의 Kishi V3 Pro를 연결하세요."));
    }

    private static String pulse(UsbManager usb, UsbDevice pad) throws IOException, InterruptedException {
        for (int i = 0; i < pad.getInterfaceCount(); i++) {
            UsbInterface haptics = pad.getInterface(i);
            if (haptics.getId() != 4) continue;
            UsbEndpoint out = null;
            for (int j = 0; j < haptics.getEndpointCount(); j++) {
                UsbEndpoint ep = haptics.getEndpoint(j);
                if (ep.getAddress() == 0x04 && ep.getMaxPacketSize() >= 20) out = ep;
            }
            if (out == null) break;
            UsbDeviceConnection connection = usb.openDevice(pad);
            if (connection == null) break;
            try {
                if (!connection.claimInterface(haptics, false)) break;
                try {
                    // Rumblebridge protocol: 30 ms, both motors at 17/63, no mode or gain commands.
                    byte[] frame = HexFormat.of().parseHex("021300010e3d445222911488a28a3451a28d1460");
                    for (int k = 0; k < 5; k++) {
                        if (connection.bulkTransfer(out, frame, frame.length, 100) != frame.length) {
                            throw new IOException(tr("Kishi가 햅틱 프레임을 받지 못했습니다."));
                        }
                        Thread.sleep(30);
                    }
                    return tr("햅틱 프레임 전송 완료. 실제 진동 여부는 컨트롤러에서 확인하세요.");
                } finally {
                    connection.releaseInterface(haptics);
                }
            } finally {
                connection.close();
            }
        }
        throw new IOException(tr("햅틱 인터페이스를 사용할 수 없습니다. 연결 모드와 다른 앱의 사용 여부를 확인하세요."));
    }
}
