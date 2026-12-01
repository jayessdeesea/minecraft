package io.github.jayessdeesea.minecraft.objectives;

import java.util.Optional;
import java.util.regex.Pattern;

/** A backlog item by its path from the repository's root, {@code backlog/<slug>.md}: the slug is the item's ID. */
public record ItemPath(String slug) {

    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final String DIR = "backlog/";
    private static final String MD = ".md";

    public ItemPath {
        if (!SLUG.matcher(slug).matches() || slug.equals("readme")) {
            throw new IllegalArgumentException("not an item's slug: " + slug);
        }
    }

    /** The item a trailer's value names, or empty when it names none: another directory, README, a slug not kebab-case. */
    public static Optional<ItemPath> parse(String path) {
        if (!path.startsWith(DIR) || !path.endsWith(MD) || path.length() <= DIR.length() + MD.length()) {
            return Optional.empty();
        }
        String slug = path.substring(DIR.length(), path.length() - MD.length());
        return SLUG.matcher(slug).matches() && !slug.equals("readme") ? Optional.of(new ItemPath(slug)) : Optional.empty();
    }

    /** The directory the item's relative links are read from. */
    public String directory() {
        return DIR;
    }

    @Override
    public String toString() {
        return DIR + slug + MD;
    }
}
