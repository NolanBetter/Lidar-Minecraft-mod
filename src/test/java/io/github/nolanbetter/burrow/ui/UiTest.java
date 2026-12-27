package io.github.nolanbetter.burrow.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UiTest {
    @Test
    void aSwitchTakesAsLongAtAnyFrameRate() throws InterruptedException {
        for (int millis : new int[]{1, 7, 33}) {
            Ui.frame();
            long start = System.nanoTime();
            for (float v = 0; v < 1; v = Ui.fade(v, true, Control.SWITCH)) {
                Thread.sleep(millis);
                Ui.frame();
            }
            long took = (System.nanoTime() - start) / 1_000_000;
            assertTrue(took >= 200 && took < 700, "with " + millis + " ms per frame it took " + took + " ms");
        }
    }
}
