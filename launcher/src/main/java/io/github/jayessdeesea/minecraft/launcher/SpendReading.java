package io.github.jayessdeesea.minecraft.launcher;

/** What the launcher read of a session's spend from its transcripts: the spend, or why it couldn't be read. */
public sealed interface SpendReading {

    record Read(Spend spend) implements SpendReading {
    }

    record Unread(String why) implements SpendReading {
    }
}
