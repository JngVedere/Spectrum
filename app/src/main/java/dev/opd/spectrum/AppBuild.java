package dev.opd.spectrum;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Tells builds of an app apart by their code across ROMs and updates. The version number can't: different builds
 * (such as the Chinese and global launcher, both 170050005) can share a code while mapping obfuscated names differently.
 */
public final class AppBuild {
    private AppBuild() {}

    /** The start of the SHA-256 of the checksums the APK stores for classes.dex, classes2.dex and so on. */
    public static String print(String apk) throws IOException {
        StringBuilder sums = new StringBuilder();
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry dex;
            for (int i = 1; (dex = zip.getEntry("classes" + (i == 1 ? "" : i) + ".dex")) != null; i++)
                sums.append(HexFormat.of().toHexDigits(dex.getCrc(), 8));
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sums.toString().getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        }
    }
}
