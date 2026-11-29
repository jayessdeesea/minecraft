package io.github.jayessdeesea.minecraft.landing;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which jar is installed, and its one home: {@code landing.args}, a Java argument file of one line,
 * {@code -jar "<path>"}, its path in forward slashes - inside quotes the launcher reads a backslash as an escape. Every
 * jar is named by the commit it was built from, {@code landing-<sha>.jar}, so one name is one tree, and a process's jar
 * is never written over: an install writes a jar beside the others and replaces the args file whole.
 */
public final class InstalledJar {

    /** The name of the jar a process started before any args file was written. */
    public static final String BEFORE_ARGS = "landing.jar";

    private static final String PREFIX = "landing-";
    private static final String SUFFIX = ".jar";
    private static final Pattern ARGS = Pattern.compile("-jar \"([^\"\\\\\\r\\n]+)\"\n");

    private InstalledJar() {
    }

    /** The jar built from {@code builtFrom}. */
    public static String name(Sha builtFrom) {
        return PREFIX + builtFrom.value() + SUFFIX;
    }

    /** The commit a jar of this name was built from; none for a name not of the form {@link #name} writes. */
    public static Optional<Sha> builtFrom(String fileName) {
        if (!fileName.startsWith(PREFIX) || !fileName.endsWith(SUFFIX)) {
            return Optional.empty();
        }
        String sha = fileName.substring(PREFIX.length(), fileName.length() - SUFFIX.length());
        return Sha.valid(sha) ? Optional.of(Sha.parse(sha)) : Optional.empty();
    }

    /** The args file's text naming {@code jar}, an absolute path; its backslashes written as forward slashes. */
    public static String argsText(String jar) {
        String slashed = jar.replace('\\', '/');
        if (slashed.contains("\"") || slashed.contains("\n") || slashed.contains("\r")) {
            throw new IllegalArgumentException("a jar's path with a quote or a line break cannot be an argument file's: " + jar);
        }
        return "-jar \"" + slashed + "\"\n";
    }

    /** The jar an args file's text names; none for any text not in the form {@link #argsText} writes. */
    public static Optional<String> named(String argsText) {
        Matcher m = ARGS.matcher(argsText);
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** A path's last part, either slash its separator. */
    public static String fileName(String path) {
        int at = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(at + 1);
    }

    /** Whether two paths name one file on this machine's file system: either slash, and case, the same. */
    public static boolean same(String a, String b) {
        return a.replace('\\', '/').equalsIgnoreCase(b.replace('\\', '/'));
    }
}
