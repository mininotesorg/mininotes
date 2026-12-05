package org.mininotes.android;

import static org.junit.Assert.*;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;

/** On a real notebook (decision 349): each tab's own lines and size, a new tab, a rename, and the whole note set from Home. */
public class TabLooksStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;
    @Before public void open() throws Exception {store=new NoteStore(new Context(temp.newFolder("pad")));store.getWritableDatabase();}
    @After public void close(){store.close();}

    private static final String TWO="=== A ===\nfirst\n=== B ===\nsecond";
    private NoteStore.Note note(String id,String body) throws Exception {
        NoteStore.Note n=new NoteStore.Note();n.id=id;n.book=Things.HOME;n.title=id;n.body=body;store.save(n);
        return n;
    }
    private int rows(String note) {
        try(org.mininotes.desktop.platform.database.Cursor c=store.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tab_looks WHERE note=?",new String[]{note})){c.moveToFirst();return c.getInt(0);}
    }

    @Test public void oneTabLinedAndTheOtherPlainEachAtItsOwnSize() throws Exception {
        note("n",TWO);
        assertTrue("every tab follows the note at first",store.linedOf("n","A")&&store.linedOf("n","B"));
        store.lined("n","B",false);store.size("n","B",7);
        assertTrue(store.linedOf("n","A"));
        assertFalse(store.linedOf("n","B"));
        assertEquals(Reading.NONE,store.rungOf("n","A"));
        assertEquals(7,store.rungOf("n","B"));
        // The note's own, what Home shows, is as it was.
        assertTrue(store.linedOf("n"));
        assertFalse(store.plain().contains("n"));
        assertFalse(store.rungs().containsKey("n"));
        // Opened, the note brings its tabs' looks with it; a save, which replaces its row, leaves them be.
        NoteStore.Note got=store.get("n");
        assertFalse(got.looks.lines("B",true));
        got.body=TWO+" more";store.save(got);
        assertEquals(7,store.rungOf("n","B"));
        // Same as other notes on one tab is the device's size there.
        store.size("n",5);store.size("n","A",Reading.NONE);
        assertEquals(Reading.NONE,store.rungOf("n","A"));
    }

    @Test public void aNewTabStartsAsTheTabItWasAddedFrom() throws Exception {
        note("n",TWO);
        store.lined("n","B",false);store.size("n","B",2);
        store.tabAdded("n","B","Page 3");
        assertFalse(store.linedOf("n","Page 3"));
        assertEquals(2,store.rungOf("n","Page 3"));
        // From a tab that follows the note, it follows the note too.
        store.tabAdded("n","A","Page 4");
        assertTrue(store.linedOf("n","Page 4"));
        assertEquals(Reading.NONE,store.rungOf("n","Page 4"));
    }

    @Test public void aRenamedTabKeepsItsLookAndARemovedOnesGoes() throws Exception {
        note("n",TWO);
        store.lined("n","B",false);store.lined("n","A",false);
        String renamed="=== A ===\nfirst\n=== Ideas ===\nsecond";
        store.tabsChanged("n",TWO,renamed);
        assertFalse(store.linedOf("n","Ideas"));
        assertTrue("the old name follows the note again",store.linedOf("n","B"));
        store.tabsChanged("n",renamed,Sections.remove(renamed,0));
        assertTrue(store.linedOf("n","A"));
        assertEquals(1,rows("n"));
    }

    @Test public void theWholeNoteSetFromHomeIsWhatEveryTabFollows() throws Exception {
        note("n",TWO);
        store.lined("n","A",false);store.lined("n","B",true);store.size("n","B",8);
        store.lined("n",false);
        assertFalse(store.linedOf("n","A"));
        assertFalse("B follows the note again",store.linedOf("n","B"));
        assertEquals("its size is still its own",8,store.rungOf("n","B"));
        assertTrue(store.plain().contains("n"));
        store.size("n",3);
        assertEquals(3,store.rungOf("n","B"));
        assertEquals(0,rows("n"));
    }

    @Test public void aRestoreBringsEachTabsLookBackAndAnAdditionDoesNot() throws Exception {
        note("n",TWO);
        store.lined("n","B",false);store.size("n","A",6);
        String backup=store.backup();
        store.lined("n",true);store.size("n",Reading.NONE);
        assertEquals(0,rows("n"));
        store.importBackup(backup,true);
        assertFalse(store.linedOf("n","B"));
        assertEquals(6,store.rungOf("n","A"));
        store.importBackup(backup,false);
        assertEquals("the copy an addition makes reads as the note",2,rowsAll());
        // Thrown away, a note's looks go with it.
        store.remove("n");
        assertEquals(0,rows("n"));
    }
    private int rowsAll() throws Exception {
        try(org.mininotes.desktop.platform.database.Cursor c=store.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tab_looks",null)){c.moveToFirst();return c.getInt(0);}
    }
}
