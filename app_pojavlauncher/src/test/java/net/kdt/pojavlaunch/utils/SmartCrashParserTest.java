package net.kdt.pojavlaunch.utils;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmartCrashParserTest {
    @Test public void usesLocalAnalyzerAndFormatsCopyableReport() {
        CrashAnalyzer.Result result=SmartCrashParser.parse("java.lang.OutOfMemoryError: Java heap space",137);
        assertEquals("Out Of Memory",result.category);
        String report=SmartCrashParser.formatReport(result,137);
        assertTrue(report.contains("Out Of Memory"));
        assertTrue(report.contains("Exit code: 137"));
        assertFalse(report.contains("java.lang.OutOfMemoryError"));
    }
}
