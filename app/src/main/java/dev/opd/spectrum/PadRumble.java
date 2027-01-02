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

    static void test(Activity activity, ToolRunner runner) {
        UsbManager usb = activity.getSystemService(UsbManager.class);
        if (usb != null) for (UsbDevice device : usb.getDeviceList().values()) {
            if (device.getVendorId() != 0x1532 || device.getProductId() != 0x0724) continue;
            if (usb.hasPermission(device)) runner.run(() -> pulse(usb, device), runner::message);
            else {
                runner.message(tr("USB 권한을 허용한 뒤 다시 누르세요."));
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
            runner.message(tr("%s · 150ms 진동을 보냈습니다.", pad.getName()));
            return;
        }
        runner.message(tr("진동 모터를 제공하는 외장 게임패드 또는 HID 모드의 Kishi V3 Pro를 연결하세요."));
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
                            throw new IOException(tr("Kishi가 진동 신호를 받지 못했습니다."));
                        }
                        Thread.sleep(30);
                    }
                    return tr("진동 신호를 보냈습니다. 컨트롤러가 떨렸는지 확인하세요.");
                } finally {
                    connection.releaseInterface(haptics);
                }
            } finally {
                connection.close();
            }
        }
        throw new IOException(tr("컨트롤러에 진동을 보낼 수 없습니다. 연결 모드를 확인하고, 컨트롤러를 쓰는 다른 앱을 닫으세요."));
    }
}
