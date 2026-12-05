package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.util.*;
import org.mininotes.desktop.platform.content.Context;

/**
 * The PC's real notebook, replaying its log of 2026-11-24 10:39: the Pro typing a line in a long note, its saves made
 * against an agreement it had not yet heard was later, and a copy from another device taken in between. The line came
 * out three times (the owner: "sometime when we type the note sync with other device and text is duplicated"). See
 * Arriving.laterBase. Synthetic words; the shape of the log.
 */
public class DesktopTypedLateTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore pc;
    @After public void close(){if(pc!=null)pc.close();}
    private static final String PRO="MxProFixture@127.0.0.1:9201", GRAPHENE="MxGrapheneFixture@127.0.0.1:9203";

    private static final String AT_10427="--- Dev ---\n\nThe page scrolls only up and down\n\nHave to integrate";
    /** The Pro, half way through typing a line, with a typo. */
    private static final String AT_10429="--- Dev ---\n\nThe page scrolls only up and down\n\nThe app is zoomsble,\nHave to integrate";
    /** The Graphene's copy, on top of 10429: a word changed far from the line being typed. */
    private static final String AT_10430="--- Dev notes ---\n\nThe page scrolls only up and down\n\nThe app is zoomsble,\nHave to integrate";
    /** The Pro, the typo mended and the line typed on, saved against 10427. */
    private static final String AT_10434="--- Dev ---\n\nThe page scrolls only up and down\n\nThe app is zoomable, but we have to make sure\nHave to integrate";

    @Before public void theProTypesAndTheGrapheneCopiesInBetween() throws Exception {
        pc=new NoteStore(new Context(temp.newFolder("pc")));pc.getWritableDatabase();
        assertEquals(Arriving.What.NEW,pc.landed("n",PRO,10427,"Working",AT_10427,pc.someBook(),-1L).what);
        assertEquals(Arriving.What.NEWER,pc.landed("n",PRO,10429,"Working",AT_10429,pc.someBook(),10427L,
            Arrays.asList(Arriving.trace(AT_10429),Arriving.trace(AT_10427))).what);
        assertEquals(Arriving.What.NEWER,pc.landed("n",GRAPHENE,10430,"Working",AT_10430,pc.someBook(),-1L,
            Arrays.asList(Arriving.trace(AT_10430),Arriving.trace(AT_10429))).what);
        assertEquals("the PC took the Pro's 10429",10429,pc.agreedAt("n",PRO));
    }

    @Test public void theLineBeingTypedComesOutOnceAndTheOtherChangeStays() throws Exception {
        List<String> prosHistory=Arrays.asList(Arriving.trace(AT_10434),Arriving.trace(AT_10429),Arriving.trace(AT_10427));
        Arriving.Decision said=pc.landed("n",PRO,10434,"Working",AT_10434,pc.someBook(),10427L,prosHistory);
        assertEquals(Arriving.What.MERGED,said.what);
        assertFalse("nobody wrote over anybody",said.keepTheirs);
        assertEquals("--- Dev notes ---\n\nThe page scrolls only up and down\n\nThe app is zoomable, but we have to make sure\nHave to integrate",
            pc.get("n").body);
    }

    @Test public void whereTheProDoesNotSayItHeld10429TheOlderAgreementStaysTheBase() throws Exception {
        // A sender whose list does not name the text this PC believes they both had: the belief is not taken on trust, and
        // what each wrote since 10427 is kept, as before (both, never lost).
        List<String> notIt=Arrays.asList(Arriving.trace(AT_10434),Arriving.trace(AT_10427));
        Arriving.Decision said=pc.landed("n",PRO,10434,"Working",AT_10434,pc.someBook(),10427L,notIt);
        assertEquals(Arriving.What.MERGED,said.what);
        assertTrue(said.keepTheirs);
        String body=pc.get("n").body;
        assertTrue(body.contains("The app is zoomable, but we have to make sure"));
        assertTrue("nothing lost",body.contains("The app is zoomsble,"));
    }
}
