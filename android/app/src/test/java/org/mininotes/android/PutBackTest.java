package org.mininotes.android;

import static org.junit.Assert.*;
import org.junit.Test;

/** What is said over the link once a thing is put back (decision 370). */
public class PutBackTest {
    @Test public void itSaysWhereItIsBack() {
        assertEquals("It is back on Home:",PutBack.said(null));
        assertEquals("It is back on Home:",PutBack.said(" "));
        assertEquals("It is back in “Kitchen”:",PutBack.said("Kitchen"));
    }
}
