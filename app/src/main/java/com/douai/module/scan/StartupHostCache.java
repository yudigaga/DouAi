package com.douai.module.scan;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Validates existing scan results without initiating DEX decoding on the startup thread. */
public final class StartupHostCache {
    private StartupHostCache() { }

    public static boolean hasEarlyBehavior(HostAdaptation.Profile profile) {
        // Startup UI hooks can use an existing cache before Application.onCreate.
        return profile == HostAdaptation.PROFILE_406 || profile == HostAdaptation.PROFILE_408
                || profile == HostAdaptation.PROFILE_410 || profile == HostAdaptation.PROFILE_413;
    }

    public static HostScanReport load(File cacheFile, List<File> archives, HostRuleSet rules) throws IOException {
        return load(cacheFile, archives, rules, "");
    }

    public static HostScanReport load(File cacheFile, List<File> archives, HostRuleSet rules,
                                      String installationIdentity) throws IOException {
        if (cacheFile == null || !cacheFile.isFile()) return null;
        return load(cacheFile, new HostScanner().prepare(archives, rules, installationIdentity));
    }

    public static HostScanReport load(File cacheFile, HostScanner.PreparedScan prepared) throws IOException {
        if (cacheFile == null || !cacheFile.isFile() || prepared == null || !prepared.isCurrent()) return null;
        return prepared.loadCached(new HostScanCache(cacheFile));
    }

    static boolean matchesRules(HostScanReport cached, HostRuleSet rules) {
        if (cached == null || cached.getRuleResults().size() != rules.getRules().size()) return false;
        Set<String> expected = new HashSet<>();
        for (HostRule rule : rules.getRules()) expected.add(rule.getId());
        for (RuleScanResult result : cached.getRuleResults()) {
            if (!expected.remove(result.getRuleId())) return false;
        }
        return expected.isEmpty();
    }
}
