package net.kdt.pojavlaunch.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Offline parser adapter for the launcher's existing CrashAnalyzer. */
public final class SmartCrashParser {
    private SmartCrashParser() { }
    @NonNull public static CrashAnalyzer.Result parse(@Nullable String log, int exitCode) {
        return CrashAnalyzer.analyse(log, exitCode);
    }
    @NonNull public static String formatReport(@Nullable CrashAnalyzer.Result result, int exitCode) {
        if (result == null) return "No crash analysis available.";
        StringBuilder report = new StringBuilder("DEVIL LAUNCHER crash report\n");
        report.append("Category: ").append(result.category).append('\n');
        report.append("Issue: ").append(result.title).append('\n');
        report.append("Details: ").append(result.explanation);
        if (result.culprit != null && !result.culprit.isEmpty()) report.append("\nCulprit: ").append(result.culprit);
        if (exitCode != -1) report.append("\nExit code: ").append(exitCode);
        for (String suggestion : result.suggestions) report.append("\n• ").append(suggestion);
        return report.toString();
    }
}
