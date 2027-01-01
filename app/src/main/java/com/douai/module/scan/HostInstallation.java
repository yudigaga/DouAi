package com.douai.module.scan;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Installation stamps supplement DEX/rule identity, including module-only updates. */
public final class HostInstallation {
    private HostInstallation() { }

    /** A cheap process-local freshness check; module upgrades do not change host DEX semantics. */
    public static String hostIdentity(List<File> hostArchives) throws IOException {
        if (hostArchives == null || hostArchives.isEmpty()) throw new IOException("Host archives unavailable");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("douai-host-installation-v1\n".getBytes(StandardCharsets.UTF_8));
            List<File> archives = new ArrayList<>(hostArchives);
            archives.sort(Comparator.comparing(File::getAbsolutePath));
            for (File archive : archives) stamp(digest, archive);
            return hex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public static String identity(String moduleVersion, File moduleApk, List<File> hostArchives)
            throws IOException {
        if (moduleVersion == null || hostArchives == null || hostArchives.isEmpty()) {
            throw new IOException("Installation metadata unavailable");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(("douai-installation-v1\n" + moduleVersion + "\n").getBytes(StandardCharsets.UTF_8));
            stamp(digest, moduleApk);
            List<File> archives = new ArrayList<>(hostArchives);
            archives.sort(Comparator.comparing(File::getAbsolutePath));
            for (File archive : archives) stamp(digest, archive);
            return hex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static String hex(byte[] bytes) {
        String digits = "0123456789abcdef";
        char[] result = new char[bytes.length * 2];
        int offset = 0;
        for (byte value : bytes) {
            result[offset++] = digits.charAt((value & 255) >>> 4);
            result[offset++] = digits.charAt(value & 15);
        }
        return new String(result);
    }

    private static void stamp(MessageDigest digest, File archive) throws IOException {
        if (archive == null || !archive.isFile()) throw new IOException("Installed APK unavailable");
        String value = archive.getCanonicalPath() + "|" + archive.length() + "|" + archive.lastModified() + "\n";
        digest.update(value.getBytes(StandardCharsets.UTF_8));
    }
}
