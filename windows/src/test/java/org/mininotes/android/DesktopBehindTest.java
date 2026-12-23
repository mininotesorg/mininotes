package org.mininotes.android;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;

/**
 * A real notebook handed an earlier save of the PC's by a device that passed it on, after it took the later save from
 * the PC itself (the owner, 2026-12-23: the paragraph being typed came back several times over; see {@link Behind}).
 * Synthetic notes only; nothing is sent.
 */
public class DesktopBehindTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final String PC="MxPcFixture@127.0.0.1:9301", PRO="MxProFixture@127.0.0.1:9302";
    private static final String BEFORE="Market\nBuy something for the soup: carrots and leeks.\nBack by noon.";
    private static final String SAVE_ONE="Market\nThe stall by the bridge has the best veg carrots and leeks.\nBack by noon.";
    private static final String SAVE_TWO="Market\nThe stall by the bridge has the best vegetables of all. carrots and leeks.\nBack by noon.";

    private NoteStore open(String name) throws Exception {
        NoteStore store=new NoteStore(new Context(temp.newFolder(name)));
        NoteStore.Note note=new NoteStore.Note();note.id="n";note.book=store.someBook();note.title="Market";note.body=BEFORE;note.revision=12426;
        store.save(note);
        return store;
    }
    private static List<String> traces(String... texts) {
        List<String> out=new java.util.ArrayList<>();for(String one:texts)out.add(Arriving.trace(one));return out;
    }

    @Test public void theEarlierSavePassedOnIsBehindTheLaterOneTakenFromThePc() throws Exception {
        try(NoteStore store=open("third")) {
            String book=store.get("n").book;
            assertEquals(Arriving.What.NEWER,store.landed("n",PC,12428,"Market",SAVE_TWO,book,12426L,traces(SAVE_TWO,SAVE_ONE,BEFORE)).what);
            Arriving.Decision said=store.landed("n",PRO,12427,"Market",SAVE_ONE,book,12426L,traces(SAVE_ONE,BEFORE));
            assertEquals("the paragraph twice, one of them half typed",Arriving.What.OLDER,said.what);
            assertEquals(SAVE_TWO,store.get("n").body);
            assertEquals("a revision nobody wrote",12428L,store.get("n").revision);
        }
    }

    @Test public void whatItWasToldIsSaidOnwardSoTheDeviceHoldingTheEarlierSaveTakesTheLaterOne() throws Exception {
        List<String> said;
        try(NoteStore third=open("third")) {
            third.landed("n",PC,12428,"Market",SAVE_TWO,third.get("n").book,12426L,traces(SAVE_TWO,SAVE_ONE,BEFORE));
            said=third.history("n");
            assertTrue("the save it never held, and was told of",said.contains(Arriving.trace(SAVE_ONE)));
            assertEquals("what it says now comes first",Arriving.trace(SAVE_TWO),said.get(0));
        }
        try(NoteStore pro=open("pro")) {
            String book=pro.get("n").book;
            pro.landed("n",PC,12427,"Market",SAVE_ONE,book,12426L,traces(SAVE_ONE,BEFORE));
            Arriving.Decision taken=pro.landed("n","MxThirdFixture@127.0.0.1:9303",12428,"Market",SAVE_TWO,book,12426L,said);
            assertEquals(Arriving.What.NEWER,taken.what);
            assertEquals(SAVE_TWO,pro.get("n").body);
            assertEquals(12428L,pro.get("n").revision);
        }
    }

    @Test public void anotherPersonsWritingInTheSameLineIsStillKeptBesideIt() throws Exception {
        try(NoteStore store=open("third")) {
            String book=store.get("n").book, theirs=BEFORE.replace("carrots and leeks.","carrots and beans.");
            store.landed("n",PC,12428,"Market",SAVE_TWO,book,12426L,traces(SAVE_TWO,SAVE_ONE,BEFORE));
            Arriving.Decision said=store.landed("n",PRO,12427,"Market",theirs,book,12426L,traces(theirs,BEFORE));
            assertEquals(Arriving.What.MERGED,said.what);
            String now=store.get("n").body;
            assertTrue(now.contains("vegetables of all.")&&now.contains("carrots and beans."));
        }
    }

    @Test public void whatItIsToldIsKeptWithoutTheTextItSaysNow() throws Exception {
        try(NoteStore store=open("third")) {
            store.landed("n",PC,12428,"Market",SAVE_TWO,store.get("n").book,12426L,traces(SAVE_TWO,SAVE_ONE,BEFORE));
            try(var c=store.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM behind WHERE note='n'",null)){c.moveToFirst();assertEquals(2,c.getInt(0));}
        }
    }
}
