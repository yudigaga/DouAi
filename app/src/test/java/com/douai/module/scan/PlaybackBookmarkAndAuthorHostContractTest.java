package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class PlaybackBookmarkAndAuthorHostContractTest {
    @Test public void supportedHostsHaveTheOrdinaryDetailRouteAndReadableAuthorAndSpeed() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        assumeTrue(HostAdaptation.is413Or417(HostApkTestProfile.profile(apk)));
        String prefix = "Lcom/ss/android/ugc/aweme/";
        String work = prefix + "feed/model/Aweme;";
        String player = prefix + "video/IPlayerManager;";
        String info = prefix + "video/IPlayerInfoProvider;";
        String router = "Lcom/bytedance/router/SmartRouter;";
        String route = "Lcom/bytedance/router/SmartRoute;";
        String routeCaller = prefix + "live/livehostimpl/LiveHostAction;";
        String detail = prefix + "detail/ui/DetailActivity;";
        String command = prefix + "player/sdk/api/PlayerCommand;";
        Set<String> wanted = new HashSet<>(List.of(work, player, info, router, route, routeCaller, detail));
        Map<String, ClassDef> types = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (var entry : HostApkTestProfile.dexEntries(zip)) {
                try (var in = new BufferedInputStream(zip.getInputStream(entry))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), in).getClasses()) {
                        if (wanted.remove(type.getType())) types.put(type.getType(), type);
                    }
                }
                if (wanted.isEmpty()) break;
            }
        }
        assertTrue("Missing host classes " + wanted, wanted.isEmpty());
        PlaybackReadingHostContractTest.method(types, work, "getAuthorUid", "Ljava/lang/String;");
        PlaybackReadingHostContractTest.method(types, player, "setSpeed", "V", "F");
        PlaybackReadingHostContractTest.method(types, info, "LJFF", "Ljava/lang/Object;", command);
        PlaybackReadingHostContractTest.method(types, router, "buildRoute", route,
                "Landroid/content/Context;", "Ljava/lang/String;");
        PlaybackReadingHostContractTest.method(types, route, "open", "V");
        boolean linkedDetailPath = false;
        for (var method : types.get(routeCaller).getMethods()) {
            if (method.getImplementation() == null) continue;
            Set<String> literals = new HashSet<>();
            for (var instruction : method.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction reference
                        && reference.getReference() instanceof StringReference string) literals.add(string.getString());
            }
            linkedDetailPath |= literals.contains("aweme://aweme/detail/") && literals.contains("extra_key_id");
        }
        assertTrue("Host constructs the ordinary detail path from a work ID", linkedDetailPath);
    }
}
