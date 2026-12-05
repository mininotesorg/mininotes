package org.mininotes.android;

import static org.junit.Assert.*;
import org.junit.Test;

/** The people on an open note folded into one round with their count (decision 371). */
public class SyncStatusFoldTest {
    @Test public void twoOrMoreFoldUntilTheRoundIsTapped() {
        assertTrue(SyncStatus.folded(2,false));
        assertTrue(SyncStatus.folded(12,false));
        assertFalse(SyncStatus.folded(2,true));
        assertFalse(SyncStatus.folded(12,true));
    }
    @Test public void oneOrNobodyIsDrawnAsItIs() {
        assertFalse(SyncStatus.folded(1,false));
        assertFalse(SyncStatus.folded(0,false));
    }
}
