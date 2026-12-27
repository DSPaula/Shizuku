package dev.dspaula.ext.features.updater;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares Shizuku-style version names (e.g. 13.6.0.r1100.d950de53 vs v13.6.0.r1105.abc1234)
 * and standard semantic versions (e.g. 13.6.0 vs 14.0.0).
 */
public final class UpdateVersionComparator {

    private static final Pattern REVISION_PATTERN = Pattern.compile("(?:^|[._-])r(\\d+)(?:$|[._-])");

    private UpdateVersionComparator() {
        throw new AssertionError("No instances");
    }

    public static boolean isNewer(@Nullable String candidateTag, @Nullable String currentVersion) {
        if (candidateTag == null || candidateTag.trim().isEmpty()) {
            return false;
        }
        if (currentVersion == null || currentVersion.trim().isEmpty()) {
            return true;
        }

        String normalizedCandidate = stripPrefix(candidateTag);
        String normalizedCurrent = stripPrefix(currentVersion);

        int[] candidateSemver = extractNumericPrefix(normalizedCandidate);
        int[] currentSemver = extractNumericPrefix(normalizedCurrent);
        int maxLen = Math.max(candidateSemver.length, currentSemver.length);
        for (int i = 0; i < maxLen; i++) {
            int c = i < candidateSemver.length ? candidateSemver[i] : 0;
            int cur = i < currentSemver.length ? currentSemver[i] : 0;
            if (c != cur) {
                return c > cur;
            }
        }

        Integer candidateRev = extractRevision(normalizedCandidate);
        Integer currentRev = extractRevision(normalizedCurrent);
        if (candidateRev != null && currentRev != null && !candidateRev.equals(currentRev)) {
            return candidateRev > currentRev;
        }
        if (candidateRev != null && currentRev == null) {
            return true;
        }
        return false;
    }

    private static String stripPrefix(String raw) {
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            return s.substring(1);
        }
        return s;
    }

    private static int[] extractNumericPrefix(String version) {
        List<Integer> parts = new ArrayList<>();
        String[] tokens = version.split("\\.");
        for (String token : tokens) {
            if (token.matches("\\d+")) {
                try {
                    parts.add(Integer.parseInt(token));
                } catch (NumberFormatException ignored) {
                    break;
                }
            } else {
                Matcher leading = Pattern.compile("^(\\d+).*").matcher(token);
                if (leading.matches()) {
                    try {
                        parts.add(Integer.parseInt(leading.group(1)));
                    } catch (NumberFormatException ignored) {
                    }
                }
                break;
            }
        }
        int[] out = new int[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            out[i] = parts.get(i);
        }
        return out;
    }

    @Nullable
    private static Integer extractRevision(String version) {
        Matcher m = REVISION_PATTERN.matcher(version);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
