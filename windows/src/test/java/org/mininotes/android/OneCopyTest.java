package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * One copy only (decision 380e; the owner, 2026-12-22: "in the app we just have a representation of the element in the
 * folder"): a file of a folder kept outside is a row pointing at the file there, its bytes never also in the app's own
 * folder. On a folder held in memory, as FolderMirrorTest's, so it holds for the phone's places as for the PC's paths.
 */
public class OneCopyTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;private FolderMirrorTest.Memory folder;private FolderMirror mirror;

    @Before public void start() throws Exception {
        store=new NoteStore(new Context(temp.newFolder("pad").toPath().toFile()));store.getWritableDatabase();
        folder=new FolderMirrorTest.Memory();folder.makeFolder("/phone");
        mirror=new FolderMirror(store,folder,id->false,()->false);
    }
    @After public void stop(){store.close();}

    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static List<FolderMirror.Did> did(List<FolderMirror.Change> changes){List<FolderMirror.Did> all=new ArrayList<>();for(var c:changes)all.add(c.did());return all;}
    private NoteStore.Held named(String in,String name){for(NoteStore.Held f:store.filesOf(NoteStore.Branch.Kind.COLLECTION,in))if(f.name.equals(name))return f;return null;}
    private boolean inApp(String id){return store.fileFor(id).isFile();}
    private byte[] read(String id) throws IOException{return store.bytesOf(store.file(id));}

    /** A folder of the phone taken in, with one file in it: its id. */
    private String[] synced(String name,String text) throws Exception {
        folder.makeFolder("/phone/Work");folder.put("/phone/Work/"+name,text);
        FolderMirror.Link root=mirror.syncFolder("/phone/Work");
        NoteStore.Held f=named(root.id(),name);
        assertNotNull(f);
        return new String[]{root.id(),f.id};
    }

    @Test public void takenInIsARowOnlyAndEveryReaderReadsTheFileOutside() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        // A row with its size; no bytes in the app's own folder, and none counted as taking room here.
        assertFalse(inApp(id));
        assertEquals(6,store.file(id).bytes);
        assertEquals(0,store.weight());
        NoteStore.Where at=store.bytesAt(id);
        assertTrue(at.isOutside());assertEquals("/phone/Work/Budget.xlsx",at.outside());assertEquals("",at.why());
        // What is sent, opened, copied or saved is the file outside.
        assertArrayEquals(bytes("PK one"),read(id));
        ByteArrayOutputStream out=new ByteArrayOutputStream();store.copyOutside(at,out);
        assertArrayEquals(bytes("PK one"),out.toByteArray());
        // Changed outside: a new version here, still read from outside, still no copy in the app.
        long was=store.keptFileRevision(id);
        folder.put("/phone/Work/Budget.xlsx","PK two, longer");
        assertEquals(List.of(FolderMirror.Did.FILE_TAKEN),did(mirror.pass()));
        assertTrue(store.keptFileRevision(id)>was);
        assertEquals(14,store.file(id).bytes);
        assertArrayEquals(bytes("PK two, longer"),read(id));
        assertFalse(inApp(id));
        assertEquals(List.of(),mirror.pass());
    }

    @Test public void madeInTheAppIsWrittenOutAndOnlyKeptThere() throws Exception {
        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        mirror.keepFolder(work.id,"/phone");
        // Added in the app, or come from another device into the folder: written out at the next look, then the app's copy goes.
        NoteStore.Held made=store.addFileExact(work.id,"Photo.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        assertTrue(inApp(made.id));
        assertEquals(List.of(FolderMirror.Did.MADE),did(mirror.pass()));
        assertArrayEquals(bytes("JPEG"),folder.files.get("/phone/Work/Photo.jpg"));
        assertFalse(inApp(made.id));
        assertArrayEquals(bytes("JPEG"),read(made.id));
    }

    @Test public void aVersionThatArrivesIsWrittenOutsideOnly() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        FolderMirrorTest.arrives(store,id,got[0],"Budget.xlsx",bytes("PK from the phone"));
        // Never kept in the app beside the file outside: it waits, and the next look writes it there.
        assertFalse(inApp(id));
        assertEquals(List.of(FolderMirror.Did.WROTE),did(mirror.pass()));
        assertArrayEquals(bytes("PK from the phone"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertFalse(inApp(id));assertFalse(store.holdingFor(id).isFile());
        assertArrayEquals(bytes("PK from the phone"),read(id));
        assertEquals(List.of(),mirror.pass());
    }

    @Test public void changedOnBothSidesTheArrivedVersionWaitsUntilTheOwnerChooses() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        FolderMirrorTest.arrives(store,id,got[0],"Budget.xlsx",bytes("PK from the phone"));
        folder.put("/phone/Work/Budget.xlsx","PK from this PC");
        assertEquals(List.of(FolderMirror.Did.BOTH),did(mirror.pass()));
        assertEquals(Map.of(id,"Budget.xlsx"),mirror.filesAsked());
        // Neither replaced while it waits; the file outside is what is read.
        assertArrayEquals(bytes("PK from this PC"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK from the phone"),store.waitingBytes(id));
        assertEquals(List.of(),mirror.pass());
        // The one that came kept: written outside, and then there is one.
        assertEquals(FolderMirror.Did.WROTE,mirror.settleFile(id,false).did());
        assertArrayEquals(bytes("PK from the phone"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertFalse(store.holdingFor(id).isFile());assertFalse(inApp(id));
        assertEquals(Map.of(),mirror.filesAsked());

        // Again, and this time the file outside kept: the one that came is let go, and the file outside is a new version.
        FolderMirrorTest.arrives(store,id,got[0],"Budget.xlsx",bytes("PK again from the phone"));
        folder.put("/phone/Work/Budget.xlsx","PK again from this PC");
        assertEquals(List.of(FolderMirror.Did.BOTH),did(mirror.pass()));
        long was=store.keptFileRevision(id);
        assertEquals(FolderMirror.Did.FILE_TAKEN,mirror.settleFile(id,true).did());
        assertTrue(store.keptFileRevision(id)>was);
        assertFalse(store.holdingFor(id).isFile());assertFalse(inApp(id));
        assertArrayEquals(bytes("PK again from this PC"),read(id));
    }

    @Test public void readOnlyHereChangedOutsideIsSetAsideWhenANewVersionComes() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        // Somebody else's file, shared with this device to read only.
        store.getWritableDatabase().execSQL("UPDATE files SET theirs=1,origin=? WHERE id=?",new Object[]{"MxSomebody@127.0.0.1:9001",id});
        assertFalse(store.mayChangeFile(id));
        folder.put("/phone/Work/Budget.xlsx","PK changed here");
        assertEquals(List.of(FolderMirror.Did.READ_ONLY),did(mirror.pass()));
        assertEquals(List.of(),mirror.pass());
        // A new version comes: the words changed here are moved aside under a name of their own, never written over.
        FolderMirrorTest.arrives(store,id,got[0],"Budget.xlsx",bytes("PK from the owner"));
        List<FolderMirror.Change> changes=mirror.pass();
        assertEquals(FolderMirror.Did.SET_ASIDE,changes.get(0).did());
        assertEquals("Budget (changed here).xlsx",changes.get(0).name());
        assertArrayEquals(bytes("PK changed here"),folder.files.get("/phone/Work/Budget (changed here).xlsx"));
        assertArrayEquals(bytes("PK from the owner"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertFalse(store.holdingFor(id).isFile());assertFalse(inApp(id));
        assertEquals(Map.of(),mirror.filesAsked());
        // The file set aside is one of the folder's files from then on, and the next look leaves both as they are.
        mirror.pass();
        assertNotNull(named(got[0],"Budget (changed here).xlsx"));
        assertArrayEquals(bytes("PK changed here"),folder.files.get("/phone/Work/Budget (changed here).xlsx"));
        assertArrayEquals(bytes("PK from the owner"),folder.files.get("/phone/Work/Budget.xlsx"));
    }

    @Test public void theBinMovesTheBytesInAndPutBackWritesThemOutAgain() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        store.putAway(NoteStore.Branch.Kind.FILE,id,true,true);
        mirror.pass();
        // Moved, not copied: in the app's bin, and no longer outside.
        assertTrue(inApp(id));
        assertNull(folder.files.get("/phone/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK one"),read(id));
        assertNull("not drawn as lost",mirror.state(id));
        assertEquals(List.of(),mirror.pass());
        // Put back: written out again where it was, and the app's copy goes.
        store.restore(NoteStore.Branch.Kind.FILE,id);
        mirror.pass();
        assertArrayEquals(bytes("PK one"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertFalse(inApp(id));
        assertEquals("",mirror.state(id));
        assertEquals(List.of(),mirror.pass());
    }

    @Test public void anOlderCopyInTheAppGoesOnlyWhereItIsTheSameBytes() throws Exception {
        String[] got=synced("Same.txt","the same");String same=got[1];
        folder.put("/phone/Work/Other.txt","outside's words");
        mirror.pass();
        String other=named(got[0],"Other.txt").id;
        // As a build before one copy left them: a copy of each in the app's own folder, one of them not the same bytes.
        Files.write(store.fileFor(same).toPath(),bytes("the same"));
        Files.write(store.fileFor(other).toPath(),bytes("the app's words"));
        // The next run of the app looks at each once.
        FolderMirror next=new FolderMirror(store,folder,id->false,()->false);
        next.pass();
        assertFalse("the same bytes: the app's copy removed",inApp(same));
        assertTrue("not the same: kept as it is",inApp(other));
        assertArrayEquals(bytes("the app's words"),Files.readAllBytes(store.fileFor(other).toPath()));
        assertArrayEquals(bytes("outside's words"),folder.files.get("/phone/Work/Other.txt"));
        // Nothing else touched: the file outside of the one removed is still there, and read.
        assertArrayEquals(bytes("the same"),read(same));
    }

    @Test public void aDriveTakenAwaySaysNotConnectedAndComesBack() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        folder.unplug();
        mirror.pass();
        NoteStore.Where at=store.bytesAt(id);
        assertEquals(FolderMirror.DRIVE,at.why());
        try{read(id);fail();}catch(IOException said){assertEquals("Budget.xlsx is on the card, not connected",said.getMessage());}
        try{store.copyOutside(at,new ByteArrayOutputStream());fail();}catch(IOException said){assertTrue(said.getMessage().endsWith("not connected"));}
        // Nothing let go meanwhile: the row stays, and Keep it inside only is refused rather than leave a name with nothing behind it.
        assertNotNull(store.file(id));
        try{mirror.keepInsideOnly(got[0]);fail();}catch(IOException said){assertTrue(said.getMessage().endsWith("not connected"));}
        assertNotNull(mirror.kept(id));
        folder.plugIn();
        mirror.pass();
        assertArrayEquals(bytes("PK one"),read(id));
        // Kept inside only now it is back: copied in first, the file outside left as it is.
        mirror.keepInsideOnly(got[0]);
        assertTrue(inApp(id));assertArrayEquals(bytes("PK one"),read(id));
        assertArrayEquals(bytes("PK one"),folder.files.get("/phone/Work/Budget.xlsx"));
    }

    @Test public void movedOutOfTheFolderInTheAppIsCopiedInFirst() throws Exception {
        String[] got=synced("Budget.xlsx","PK one");String id=got[1];
        NoteStore.Shelf elsewhere=store.addCollectionIn(Things.HOME,"Elsewhere");
        store.moveInto(NoteStore.Branch.Kind.FILE,id,elsewhere.id);
        mirror.pass();
        // No longer the folder's: its own copy in the app, and the file outside left where it is.
        assertTrue(inApp(id));
        assertArrayEquals(bytes("PK one"),read(id));
        assertArrayEquals(bytes("PK one"),folder.files.get("/phone/Work/Budget.xlsx"));
    }
}
