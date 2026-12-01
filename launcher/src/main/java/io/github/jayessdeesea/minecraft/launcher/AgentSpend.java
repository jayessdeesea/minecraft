package io.github.jayessdeesea.minecraft.launcher;

/** What one agent of a session spent: its context at its last turn, by the agent's transcript name. */
public record AgentSpend(String agent, long tokens) {
}
