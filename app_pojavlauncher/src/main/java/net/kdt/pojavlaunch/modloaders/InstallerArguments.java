package net.kdt.pojavlaunch.modloaders;

import java.util.ArrayList;
import java.util.List;

/** Argument transport and conservative quote parsing; no shell or command expansion. */
public final class InstallerArguments {
    public static final String EXTRA_ARGUMENTS = "installerArguments";
    private InstallerArguments() { }
    public static ArrayList<String> of(String... args) {
        ArrayList<String> result = new ArrayList<>();
        for (String arg : args) result.add(arg);
        return result;
    }
    public static List<String> parse(String input) {
        List<String> result = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\\' && i + 1 < input.length()) {
                char next = input.charAt(i + 1);
                if (next == '\\' || next == '"' || next == '\'' || (quote == 0 && Character.isWhitespace(next))) {
                    token.append(next); i++; started = true; continue;
                }
            }
            if (quote != 0) {
                if (c == quote) quote = 0; else token.append(c);
                started = true;
            } else if (c == '\'' || c == '"') {
                quote = c; started = true;
            } else if (Character.isWhitespace(c)) {
                if (started) { result.add(token.toString()); token.setLength(0); started = false; }
            } else { token.append(c); started = true; }
        }
        if (quote != 0) throw new IllegalArgumentException("Unclosed quote in Java arguments");
        if (started) result.add(token.toString());
        return result;
    }
}
