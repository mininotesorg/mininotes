package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.mininotes.desktop.platform.content.Context;

/**
 * Out of the bin, in the real notebook: what holds a thing once it is put back, for the window that says so (decision 370),
 * and a thing moved while in the bin then put back, as carrying it out does (decision 369). Made-up notes.
 */
public class PutBackStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;
    @Before public void open() throws Exception {store=new NoteStore(new Context(temp.newFolder("pad")));store.getWritableDatabase();}
    @After public void close(){store.close();}

    @Test public void whatHoldsAThingIsItsFolderItsNoteOrNothingOnHome() throws Exception {
        String kitchen=store.addCollectionIn(Things.HOME,"Kitchen").id;
        String soups=store.addCollectionIn(kitchen,"Soups").id;
        NoteStore.Note onHome=note(Things.HOME,"Loose"),inKitchen=note(kitchen,"Leek");
        assertNull(store.holder(NoteStore.Branch.Kind.PAGE,onHome.id));
        assertEquals("Kitchen",store.holder(NoteStore.Branch.Kind.PAGE,inKitchen.id).name);
        assertEquals(kitchen,store.holder(NoteStore.Branch.Kind.PAGE,inKitchen.id).id);
        assertEquals("Kitchen",store.holder(NoteStore.Branch.Kind.COLLECTION,soups).name);
        assertNull(store.holder(NoteStore.Branch.Kind.COLLECTION,kitchen));
        // A file kept with a note is held by the note; one kept with a folder, by the folder.
        NoteStore.Held map=store.opening(NoteStore.Branch.Kind.PAGE,inKitchen.id,"map.txt","text/plain",8);
        Files.write(store.fileFor(map.id).toPath(),"made up!".getBytes(StandardCharsets.UTF_8));store.keep(map);
        NoteStore.Branch holds=store.holder(NoteStore.Branch.Kind.FILE,map.id);
        assertEquals(NoteStore.Branch.Kind.PAGE,holds.kind);assertEquals("Leek",holds.name);
        NoteStore.Held list=store.opening(NoteStore.Branch.Kind.COLLECTION,soups,"list.txt","text/plain",8);
        Files.write(store.fileFor(list.id).toPath(),"made up!".getBytes(StandardCharsets.UTF_8));store.keep(list);
        holds=store.holder(NoteStore.Branch.Kind.FILE,list.id);
        assertEquals(NoteStore.Branch.Kind.COLLECTION,holds.kind);assertEquals("Soups",holds.name);
    }

    @Test public void movedWhileInTheBinThenPutBackItIsWhereItWasMovedTo() throws Exception {
        String kitchen=store.addCollectionIn(Things.HOME,"Kitchen").id,garden=store.addCollectionIn(Things.HOME,"Garden").id;
        NoteStore.Note leek=note(kitchen,"Leek");
        store.putAway(NoteStore.Branch.Kind.PAGE,leek.id,true,true);
        assertEquals(1,store.awayCount(true));
        store.moveInto(NoteStore.Branch.Kind.PAGE,leek.id,garden);store.restore(NoteStore.Branch.Kind.PAGE,leek.id);
        assertEquals(0,store.awayCount(true));
        assertEquals(garden,store.get(leek.id).book);assertFalse(store.get(leek.id).deleted);
        assertEquals("Synthetic leek",store.get(leek.id).body);
        // A folder binned with a note in it, carried onto Home: back with what it holds.
        store.putAway(NoteStore.Branch.Kind.COLLECTION,garden,true,true);
        store.moveInto(NoteStore.Branch.Kind.COLLECTION,garden,kitchen);store.restore(NoteStore.Branch.Kind.COLLECTION,garden);
        assertEquals(0,store.awayCount(true));
        assertEquals("Kitchen",store.holder(NoteStore.Branch.Kind.COLLECTION,garden).name);
        assertEquals(garden,store.get(leek.id).book);
    }

    private NoteStore.Note note(String in,String title) {
        NoteStore.Note one=new NoteStore.Note();one.book=in;one.title=title;one.body="Synthetic "+title.toLowerCase();store.save(one);return one;
    }
}
