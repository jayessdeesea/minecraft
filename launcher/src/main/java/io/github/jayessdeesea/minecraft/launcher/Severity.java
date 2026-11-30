package io.github.jayessdeesea.minecraft.launcher;

/**
 * How soon a finding wants a session: a PAGE - a death, a fault, the garrison or its store down - at the next pass,
 * skipping the cap's spacing but not its count; a DIG within the spacing and outside the reserve.
 */
public enum Severity {
    PAGE,
    DIG
}
