package com.douai.module.scan;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Validates existing scan results without initiating DEX decoding on the startup thread. */
public final class StartupHostCache {
    private StartupHostCache() { }

    public static boolean hasEarlyBehavior(HostAdaptation.Profile profile) {
        // Startup UI hooks can use an existing cache before Application.onCreate.
        return profile == HostAdaptation.PROFILE_406 || profile == HostAdaptation.PROFILE_408
                || profile == HostAdaptation.PROFILE_410 || HostAdaptation.is413Or417(profile);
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

    /** Only completed inventories can be shared. A late reader cannot replace a newer installation. */
    public static final class Inventory {
        private final AtomicReference<HostScanner.PreparedScan> current = new AtomicReference<>();
        private final AtomicInteger builds = new AtomicInteger();

        public int builds() { return builds.get(); }

        public HostScanner.PreparedScan obtain(List<File> archives, HostRuleSet rules) throws IOException {
            return obtain(archives, rules, new HostScanner());
        }

        HostScanner.PreparedScan obtain(List<File> archives, HostRuleSet rules, HostScanner scanner) throws IOException {
            HostScanner.PreparedScan seen = current.get();
            if (seen != null && seen.matches(archives, rules)) return seen;
            builds.incrementAndGet();
            HostScanner.PreparedScan prepared = scanner.prepare(archives, rules);
            if (!prepared.isCurrent()) throw new IOException("Host changed before inventory publication");
            if (current.compareAndSet(seen, prepared)) return prepared;
            HostScanner.PreparedScan winner = current.get();
            if (winner.matches(archives, rules) && prepared.getIdentity().equals(winner.getIdentity())) return winner;
            throw new IOException("Concurrent host inventory no longer matches the request");
        }
    }

    static boolean matchesRules(HostScanReport cached, HostRuleSet rules) {
        if (cached == null || cached.getResults().size() != rules.getRules().size()) return false;
        Set<String> expected = new HashSet<>();
        for (HostRule rule : rules.getRules()) expected.add(rule.getId());
        for (String id : cached.getResults().keySet()) {
            if (!expected.remove(id)) return false;
        }
        return expected.isEmpty();
    }
}
