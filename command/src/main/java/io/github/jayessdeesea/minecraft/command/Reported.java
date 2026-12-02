package io.github.jayessdeesea.minecraft.command;

import java.util.Objects;
import java.util.Optional;

/**
 * A soldier's SITREP with the stamp of the last report it sent that wasn't passing ({@link Kept}): the id of the tasking
 * its tick held when it first sent that report, or none. A report is filed only on the tasking it was made under
 * (docs/military-doctrine.md § 4, {@link TaskRegister}).
 */
public record Reported(SoldierStatus status, Optional<String> tasking) {

    public Reported {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(tasking, "tasking");
    }

    /**
     * The last report sent that wasn't passing, and the tasking it was first sent under: what stamps the next. A report
     * keeps the tasking it was first sent under while it stands - a CANTCO carried into the next tasking isn't that
     * one's, and one sent under none is filed on none.
     */
    public record Kept(Report report, Optional<String> under) {

        /** Nothing sent yet. */
        public static final Kept NONE_SENT = new Kept(null, Optional.empty());

        public Kept {
            Objects.requireNonNull(under, "under");
        }

        /**
         * After {@code sent}, sent {@code under} a tasking: a passing report ({@link Progress#passing}) neither takes nor
         * breaks the stamp; the same report keeps it, none included; any other takes {@code under}.
         */
        public Kept next(Report sent, Optional<String> under) {
            return Progress.passing(sent) || Objects.equals(report, sent) ? this : new Kept(sent, under);
        }
    }
}
