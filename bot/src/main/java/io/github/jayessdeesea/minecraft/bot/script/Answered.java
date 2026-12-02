package io.github.jayessdeesea.minecraft.bot.script;

/** Where an act stands with the world: no answer yet, confirmed, refused and why, or past knowing. Waiting at its deadline is unanswered. */
public sealed interface Answered {

    Waiting WAITING = new Waiting();

    record Waiting() implements Answered {
    }

    /** Confirmed; {@code note} says how when it isn't the plain confirmation, "" when it is. */
    record Confirmed(String note) implements Answered {

        public Confirmed() {
            this("");
        }
    }

    record Refused(String why) implements Answered {
    }

    /** Its answer can no longer be known: an act given up as never answered. */
    record Unanswered(String why) implements Answered {
    }
}
