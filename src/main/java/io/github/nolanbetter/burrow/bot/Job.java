package io.github.nolanbetter.burrow.bot;

import java.util.Map;

/** Something the player asked for. Ticked only while it is safe to work. */
public interface Job {
    String title();

    /** What is happening right now, in a few words. */
    String status();

    /** 0 to 1, or negative when there is no end to count towards. */
    default float progress() { return -1; }

    /** Running totals for the status panel. */
    default Map<String, Integer> counts() { return Map.of(); }

    void tick(Bot bot);

    /** Called after an interruption such as a fight. */
    default void resume() {}
}
