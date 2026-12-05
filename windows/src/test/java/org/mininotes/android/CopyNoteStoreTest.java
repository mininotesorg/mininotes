package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.mininotes.desktop.platform.content.Context;

/**
 * A note copied into a folder (decision 366), in the real notebook: a note of its own with the same title and words, its
 * files copied under their tabs, the first note left exactly as it was; a note that is gone copies nothing. Made-up notes.
 */
public class CopyNoteStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;
    @Before public void open() throws Exception {store=new NoteStore(new Context(temp.newFolder("pad")));store.getWritableDatabase();}
    @After public void close(){store.close();}

    @Test public void aCopyIsANoteOfItsOwnWithItsFiles() throws Exception {
        String kitchen=store.addCollectionIn(Things.HOME,"Kitchen").id;
        NoteStore.Note first=new NoteStore.Note();first.title="Synthetic recipe";first.book=Things.HOME;
        first.body="Flour\n"+Sections.line("Later",1)+"\nSugar";store.save(first);
        NoteStore.Held map=store.opening(NoteStore.Branch.Kind.PAGE,first.id,"map.txt","text/plain",8);
        Files.write(store.fileFor(map.id).toPath(),"made up!".getBytes(StandardCharsets.UTF_8));store.keep(map);store.tabFile(map.id,"Later");

        String copied=store.copyNote(first.id,kitchen);
        assertNotNull(copied);assertNotEquals(first.id,copied);
        NoteStore.Note copy=store.get(copied);
        assertEquals("Synthetic recipe",copy.title);assertEquals(first.body,copy.body);assertEquals(kitchen,copy.book);
        List<NoteStore.Held> files=store.filesOf(NoteStore.Branch.Kind.PAGE,copied);
        assertEquals(1,files.size());assertEquals("map.txt",files.get(0).name);assertNotEquals(map.id,files.get(0).id);
        assertEquals("made up!",Files.readString(store.fileFor(files.get(0).id).toPath()));
        assertEquals("under the tab it was under","Later",store.tabOf(files.get(0).id));
        // The first note is as it was, with its own file.
        assertEquals(Things.HOME,store.get(first.id).book);
        assertEquals(1,store.filesOf(NoteStore.Branch.Kind.PAGE,first.id).size());
        assertEquals(map.id,store.filesOf(NoteStore.Branch.Kind.PAGE,first.id).get(0).id);
        // A change to the copy is the copy's.
        copy.body="Other";store.save(copy);
        assertEquals(first.body,store.get(first.id).body);
        // Onto Home, and a note that is not there.
        assertEquals(Things.HOME,store.get(store.copyNote(first.id,Sharing.EVERYTHING)).book);
        assertNull(store.copyNote("no-such-note",kitchen));
    }
}
