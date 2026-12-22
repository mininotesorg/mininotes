package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * A folder kept outside never loses what is in it (HANDSHAKE: never silently lose writing), in the cases a review found
 * (decision 380a): a folder made again where one in the bin was, a folder renamed that holds only folders, a file missing
 * for a moment or only unreadable, a file put back from the Recycle Bin, a thing lost before deleting travelled, a name
 * differing only in case on the phone, and letting go of a folder whose file cannot be read.
 */
public class MirrorSafetyTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;private FolderMirrorTest.Memory folder;private FolderMirror mirror;
    private final long[] now={1_000_000_000L};
    private NoteStore.Shelf work,old;private NoteStore.Note plan,memo;private NoteStore.Held sheet;

    @Before public void start() throws Exception {
        store=new NoteStore(new Context(temp.newFolder("pad")));store.getWritableDatabase();
        folder=new FolderMirrorTest.Memory();folder.makeFolder("/pc");
        mirror=new FolderMirror(store,folder,id->false,()->false);mirror.clock=()->now[0];
        work=store.addCollectionIn(Things.HOME,"Work");
        plan=note("Plan","Step one",work.id);
        sheet=store.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        old=store.addCollectionIn(work.id,"Old");
        memo=note("Memo","Kept",old.id);
        mirror.keepFolder(work.id,"/pc");
        assertTrue(folder.files.containsKey("/pc/Work/Old/Memo.md"));
    }
    @After public void stop(){store.close();}

    private NoteStore.Note note(String title,String body,String in) {
        NoteStore.Note n=new NoteStore.Note();n.title=title;n.body=body;n.book=in;store.save(n);return store.get(n.id);
    }
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static List<FolderMirror.Did> did(List<FolderMirror.Change> changes){List<FolderMirror.Did> all=new ArrayList<>();for(var c:changes)all.add(c.did());return all;}
    /** Looks as time goes by, each long enough after the one before for a thing missing to count as deleted. */
    private List<FolderMirror.Did> settle() {
        List<FolderMirror.Did> all=new ArrayList<>();
        for(int round=0;round<4;round++){now[0]+=FolderMirror.GONE_FOR;all.addAll(did(mirror.pass()));}
        return all;
    }
    private NoteStore.Held named(String in,String name){for(NoteStore.Held f:store.filesOf(NoteStore.Branch.Kind.COLLECTION,in))if(f.name.equals(name))return f;return null;}

    // ---- 1: a folder made again where one in the bin was ---------------------------------------------------------------

    @Test public void aFolderMadeAgainWhereABinnedOneWasIsANewFolderAndNothingIsDeleted() throws Exception {
        store.putAway(NoteStore.Branch.Kind.COLLECTION,old.id,true,true);
        settle();
        assertFalse(folder.folders.contains("/pc/Work/Old"));
        // Made again outside, with new things in it.
        folder.makeFolder("/pc/Work/Old");
        folder.put("/pc/Work/Old/Fresh.md","Fresh words");
        folder.put("/pc/Work/Old/Photo.jpg","JPEG");
        settle();
        assertEquals("Fresh words",NoteFile.read(folder.text("/pc/Work/Old/Fresh.md")).body());
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Old/Photo.jpg"));
        NoteStore.Note fresh=store.get(NoteFile.read(folder.text("/pc/Work/Old/Fresh.md")).id());
        assertFalse(fresh.deleted);
        assertNotEquals(old.id,fresh.book);
        assertFalse(store.thingBinned(fresh.book));
        assertTrue(store.thingBinned(old.id));
        // The one in the bin, put back, comes back beside it under a free name; the new one keeps its own.
        store.restore(NoteStore.Branch.Kind.COLLECTION,old.id);
        settle();
        assertEquals("Kept",NoteFile.read(folder.text("/pc/Work/Old (2)/Memo.md")).body());
        assertEquals("Fresh words",NoteFile.read(folder.text("/pc/Work/Old/Fresh.md")).body());
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Old/Photo.jpg"));
    }

    @Test public void aFolderInTheBinThatCannotBeTakenAwayKeepsWhatIsPutInIt() throws Exception {
        // Something Mininotes leaves alone is in it, so the folder cannot be taken away outside.
        folder.put("/pc/Work/Old/.keep","x");
        store.putAway(NoteStore.Branch.Kind.COLLECTION,old.id,true,true);
        settle();
        assertTrue(folder.folders.contains("/pc/Work/Old"));
        assertNotEquals(FolderMirror.BINNED,mirror.kept(old.id).lost());
        folder.put("/pc/Work/Old/Photo.jpg","JPEG");
        folder.put("/pc/Work/Old/Later.md","Later words");
        settle();
        // Never taken into the bin and deleted outside.
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Old/Photo.jpg"));
        assertTrue(folder.text("/pc/Work/Old/Later.md").contains("Later words"));
        // Put back, what was put there meanwhile is taken in.
        store.restore(NoteStore.Branch.Kind.COLLECTION,old.id);
        settle();
        assertArrayEquals(bytes("JPEG"),store.bytesOf(named(old.id,"Photo.jpg")));
        assertEquals("Kept",NoteFile.read(folder.text("/pc/Work/Old/Memo.md")).body());
    }

    // ---- 2: a folder renamed outside that holds only folders ----------------------------------------------------------

    @Test public void aFolderHoldingOnlyFoldersRenamedOutsideIsFollowed() throws Exception {
        NoteStore.Shelf box=store.addCollectionIn(work.id,"Box");
        NoteStore.Shelf inner=store.addCollectionIn(box.id,"Inner");
        NoteStore.Note deep=note("Deep","Deep words",inner.id);
        NoteStore.Shelf pics=store.addCollectionIn(box.id,"Pics");
        NoteStore.Held sea=store.addFileExact(pics.id,"Sea.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        settle();
        assertTrue(folder.files.containsKey("/pc/Work/Box/Inner/Deep.md"));
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Box/Pics/Sea.jpg"));
        folder.move("/pc/Work/Box","/pc/Work/Crate");
        settle();
        assertFalse(store.thingBinned(box.id));assertFalse(store.thingBinned(inner.id));assertFalse(store.get(deep.id).deleted);
        assertFalse(store.fileAway(sea.id));
        assertEquals(List.of(),store.mirrorCard().bins());
        assertEquals("Deep words",NoteFile.read(folder.text("/pc/Work/Crate/Inner/Deep.md")).body());
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Crate/Pics/Sea.jpg"));
        assertEquals("/pc/Work/Crate",mirror.kept(box.id).where());
        assertEquals("Crate",store.nameOf(box.id,true));
    }

    @Test public void whatMovedOutOfAFolderDeletedOutsideIsNotBinnedWithIt() throws Exception {
        NoteStore.Shelf sub=store.addCollectionIn(old.id,"Sub");
        NoteStore.Note low=note("Low","Low words",sub.id);
        NoteStore.Held pic=store.addFileExact(old.id,"Pic.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        settle();
        // Sub and Pic.jpg moved out of Old, then Old deleted outside.
        folder.move("/pc/Work/Old/Sub","/pc/Work/Sub");
        folder.move("/pc/Work/Old/Pic.jpg","/pc/Work/Pic.jpg");
        folder.files.remove("/pc/Work/Old/Memo.md");folder.removeFolder("/pc/Work/Old");
        settle();
        assertTrue(store.thingBinned(old.id));
        assertFalse(store.thingBinned(sub.id));assertFalse(mirror.binnedWithin(work.id,sub.id));
        assertFalse(store.get(low.id).deleted);
        assertEquals("Low words",NoteFile.read(folder.text("/pc/Work/Sub/Low.md")).body());
        assertFalse(store.fileAway(pic.id));assertFalse(mirror.binnedWithin(work.id,store.file(pic.id).note));
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Pic.jpg"));
    }

    // ---- 3: missing for a moment, or only unreadable -------------------------------------------------------------------

    @Test public void aFileMissingForAMomentIsNotDeleted() throws Exception {
        // A sync client deletes it and writes it again: two looks see it missing, under a second apart.
        folder.delete("/pc/Work/Budget.xlsx");
        assertEquals(List.of(),did(mirror.pass()));
        now[0]+=700;
        assertEquals(List.of(),did(mirror.pass()));
        assertFalse(store.fileAway(sheet.id));
        folder.put("/pc/Work/Budget.xlsx","PK one");
        settle();
        assertFalse(store.fileAway(sheet.id));
        assertEquals("",mirror.state(sheet.id));
        // Missing long enough, over two looks, it is deleted.
        folder.delete("/pc/Work/Budget.xlsx");
        mirror.pass();
        now[0]+=FolderMirror.GONE_FOR;
        assertEquals(List.of(FolderMirror.Did.DELETED),did(mirror.pass()));
    }

    @Test public void aFileOrNoteThatCannotBeReadIsNotDeleted() throws Exception {
        folder.denied.add("/pc/Work/Budget.xlsx");folder.denied.add("/pc/Work/Plan.md");
        settle();
        assertFalse(store.fileAway(sheet.id));assertFalse(store.get(plan.id).deleted);
        assertArrayEquals(bytes("PK one"),folder.files.get("/pc/Work/Budget.xlsx"));
        assertTrue(folder.files.containsKey("/pc/Work/Plan.md"));
        assertEquals(List.of(),store.mirrorCard().bins());
        folder.denied.clear();
        settle();
        assertEquals("",mirror.state(sheet.id));assertEquals("",mirror.state(plan.id));
    }

    // ---- 3 and 5: what comes back after it was put in the bin ---------------------------------------------------------

    @Test public void aFileRestoredToItsPlaceIsPutBackNotDeletedAgain() throws Exception {
        folder.delete("/pc/Work/Budget.xlsx");
        settle();
        assertTrue(store.fileInBin(sheet.id));
        // Restored from the Recycle Bin, where it was.
        folder.put("/pc/Work/Budget.xlsx","PK one");
        settle();
        assertArrayEquals(bytes("PK one"),folder.files.get("/pc/Work/Budget.xlsx"));
        assertFalse(store.fileInBin(sheet.id));
        assertEquals("",mirror.state(sheet.id));
        assertEquals(1,store.filesOf(NoteStore.Branch.Kind.COLLECTION,work.id).size());
    }

    @Test public void aFileBinnedInTheAppAndBroughtBackElsewhereIsPutBack() throws Exception {
        store.putAway(NoteStore.Branch.Kind.FILE,sheet.id,true,true);
        settle();
        assertNull(folder.files.get("/pc/Work/Budget.xlsx"));
        // The same bytes put back outside, in another of its folders.
        folder.put("/pc/Work/Old/Budget.xlsx","PK one");
        settle();
        assertArrayEquals(bytes("PK one"),folder.files.get("/pc/Work/Old/Budget.xlsx"));
        assertFalse(store.fileInBin(sheet.id));
        assertEquals(old.id,store.file(sheet.id).note);
        assertEquals("/pc/Work/Old/Budget.xlsx",mirror.kept(sheet.id).where());
    }

    @Test public void anotherFileWhereABinnedOneWasIsNewAndTheBinnedOneKeepsItsBytes() throws Exception {
        store.putAway(NoteStore.Branch.Kind.FILE,sheet.id,true,true);
        settle();
        folder.put("/pc/Work/Budget.xlsx","PK other");
        settle();
        assertArrayEquals(bytes("PK other"),folder.files.get("/pc/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK one"),store.bytesOf(store.file(sheet.id)));
        assertTrue(store.fileInBin(sheet.id));
    }

    @Test public void aNoteRestoredToItsPlaceIsPutBackNotDeletedAgain() throws Exception {
        String words=folder.text("/pc/Work/Plan.md");
        folder.files.remove("/pc/Work/Plan.md");
        settle();
        assertTrue(store.get(plan.id).deleted);
        folder.put("/pc/Work/Plan.md",words);
        settle();
        assertFalse(store.get(plan.id).deleted);
        assertEquals(plan.id,NoteFile.read(folder.text("/pc/Work/Plan.md")).id());
        assertEquals("",mirror.state(plan.id));
    }

    // ---- 6: lost before, never a deletion -----------------------------------------------------------------------------

    @Test public void whatWasLostBeforeIsNeverTakenForADeletion() throws Exception {
        folder.files.remove("/pc/Work/Plan.md");folder.delete("/pc/Work/Budget.xlsx");
        folder.files.remove("/pc/Work/Old/Memo.md");folder.removeFolder("/pc/Work/Old");
        // As an older version left them: lost, gone or on a drive not connected.
        store.getWritableDatabase().execSQL("UPDATE ondisk SET lost=? WHERE id IN (?,?)",new Object[]{FolderMirror.GONE,plan.id,old.id});
        store.getWritableDatabase().execSQL("UPDATE ondisk SET lost=? WHERE id=?",new Object[]{FolderMirror.DRIVE,sheet.id});
        settle();
        assertFalse(store.get(plan.id).deleted);assertFalse(store.fileAway(sheet.id));assertFalse(store.thingBinned(old.id));
        assertEquals(List.of(),store.mirrorCard().bins());
        assertEquals(FolderMirror.GONE,mirror.state(plan.id));
    }

    // ---- 8 and 9: letting go, and putting back with nothing to write ---------------------------------------------------

    @Test public void lettingGoOfAFolderWhoseFileCannotBeReadLetsGoOfTheRest() throws Exception {
        NoteStore.Held photo=store.addFileExact(work.id,"Photo.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        settle();
        assertFalse(store.fileFor(photo.id).isFile());
        // Budget.xlsx deleted outside: in the bin, with no bytes left on this device.
        folder.delete("/pc/Work/Budget.xlsx");
        settle();
        assertTrue(store.fileInBin(sheet.id));
        assertEquals(List.of("Budget.xlsx"),mirror.keepInsideOnly(work.id));
        assertNull(mirror.kept(work.id));
        assertArrayEquals(bytes("JPEG"),store.bytesOf(store.file(photo.id)));
        assertArrayEquals(bytes("JPEG"),folder.files.get("/pc/Work/Photo.jpg"));
    }

    @Test public void putBackWithNoBytesHereIsSaidOnce() throws Exception {
        folder.delete("/pc/Work/Budget.xlsx");
        settle();
        store.restore(NoteStore.Branch.Kind.FILE,sheet.id);
        List<FolderMirror.Did> said=settle();
        assertEquals(1,Collections.frequency(said,FolderMirror.Did.NOT_BACK));
    }

    // ---- 4: the phone, where case does not count ----------------------------------------------------------------------

    @Test public void aNameChangedOnlyInCaseOnThePhoneIsTheSameFile() throws Exception {
        String tree="content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMininotes";
        CaseBlind phone=new CaseBlind();phone.makeFolder(PhonePlaces.where(tree,"primary:Documents/Mininotes"));
        NoteStore other=new NoteStore(new Context(temp.newFolder("phonepad")));other.getWritableDatabase();
        try {
            FolderMirror onPhone=new FolderMirror(other,phone,id->false,()->false);onPhone.clock=()->now[0];
            NoteStore.Shelf box=other.addCollectionIn(Things.HOME,"Box");
            NoteStore.Held f=other.addFileExact(box.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
            onPhone.keepFolder(box.id,PhonePlaces.where(tree,"primary:Documents/Mininotes"));
            phone.move(PhonePlaces.where(tree,"primary:Documents/Mininotes/Box/Budget.xlsx"),PhonePlaces.where(tree,"primary:Documents/Mininotes/Box/budget.xlsx"));
            for(int round=0;round<4;round++){now[0]+=FolderMirror.GONE_FOR;onPhone.pass();}
            assertEquals(1,other.filesOf(NoteStore.Branch.Kind.COLLECTION,box.id).size());
            assertFalse(other.fileAway(f.id));
            assertArrayEquals(bytes("PK one"),phone.in.files.get("/primary:Documents/Mininotes/Box/budget.xlsx"));
        } finally{other.close();}
    }

    /** The phone's storage as Android gives it: a name found whatever its case, kept in the case it was made in. */
    static final class CaseBlind implements FolderMirror.Access {
        final FolderMirrorTest.Memory in=new FolderMirrorTest.Memory();
        private String at(String where) {
            String p="/"+PhonePlaces.volume(PhonePlaces.id(where))+":"+PhonePlaces.path(PhonePlaces.id(where));
            for(String f:in.files.keySet())if(f.equalsIgnoreCase(p))return f;
            for(String f:in.folders)if(f.equalsIgnoreCase(p))return f;
            return p;
        }
        private FolderMirror.Entry back(FolderMirror.Entry e,String where){return e==null?null:new FolderMirror.Entry(where,e.name(),e.folder(),e.size(),e.modified());}
        @Override public FolderMirror.Entry stat(String where){return back(in.stat(at(where)),where);}
        @Override public List<FolderMirror.Entry> list(String folder) throws IOException {
            List<FolderMirror.Entry> out=new ArrayList<>();
            for(FolderMirror.Entry e:in.list(at(folder)))out.add(back(e,PhonePlaces.child(folder,e.name())));
            return out;
        }
        @Override public byte[] read(String where) throws IOException{return in.read(at(where));}
        @Override public InputStream open(String where) throws IOException{return in.open(at(where));}
        @Override public void write(String where,byte[] bytes) throws IOException{in.write(at(where),bytes);}
        @Override public void makeFolder(String where){in.makeFolder(at(where));}
        @Override public void move(String from,String to) throws IOException {
            String a=at(from),b=at(to);
            // Only the case changed: the same file, renamed.
            if(a.equalsIgnoreCase(b)&&in.files.containsKey(a)) {
                String renamed=b.substring(0,b.lastIndexOf('/')+1)+PhonePlaces.name(to);
                in.files.put(renamed,in.files.remove(a));in.times.put(renamed,in.times.remove(a));
                return;
            }
            in.move(a,b);
        }
        @Override public String kind(String where){return null;}
        @Override public String child(String folder,String name){return PhonePlaces.child(folder,name);}
        @Override public String parent(String where){return PhonePlaces.parent(where);}
        @Override public String name(String where){return PhonePlaces.name(where);}
        @Override public boolean same(String a,String b){return PhonePlaces.same(a,b);}
        @Override public boolean within(String where,String folder){return PhonePlaces.within(where,folder);}
        @Override public String moved(String where,String was,String now){return PhonePlaces.moved(where,was,now);}
        @Override public int order(String a,String b){return PhonePlaces.order(a,b);}
        @Override public boolean away(String where){return false;}
        @Override public void delete(String where) throws IOException{in.delete(at(where));}
        @Override public boolean removeFolder(String where) throws IOException{return in.removeFolder(at(where));}
    }
}
