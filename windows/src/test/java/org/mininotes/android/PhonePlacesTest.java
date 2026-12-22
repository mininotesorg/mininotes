package org.mininotes.android;

import org.junit.*;
import static org.junit.Assert.*;
import java.util.List;

/**
 * The phone's places for what is kept outside (decision 379), as text: a tree from Android's folder picker, then a document id
 * of Android's own storage, taken apart without asking the phone.
 */
public class PhonePlacesTest {
    static final String TREE="content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMininotes";
    static final String CARD="content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic";
    static final String DRIVE="content://com.android.providers.drive.documents/tree/acc%3D1%3Bdoc%3Dabc";

    @Test public void aPlaceIsItsTreeAndItsId() {
        String w=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects");
        assertEquals(TREE,PhonePlaces.tree(w));
        assertEquals("primary:Documents/Mininotes/Projects",PhonePlaces.id(w));
        // An id may hold spaces: only the first one parts them, and a tree's address never has one.
        String spaced=PhonePlaces.where(TREE,"primary:Documents/Mininotes/My notes/A b.md");
        assertEquals("primary:Documents/Mininotes/My notes/A b.md",PhonePlaces.id(spaced));
        assertEquals("A b.md",PhonePlaces.name(spaced));
        assertEquals("com.android.externalstorage.documents",PhonePlaces.authority(TREE));
        assertEquals("primary:Documents/Mininotes",PhonePlaces.treeRoot(TREE));
        assertEquals("1A2B-3C4D:Music",PhonePlaces.treeRoot(CARD));
    }

    @Test public void childParentAndNameFromThePath() {
        String root=PhonePlaces.where(TREE,"primary:Documents/Mininotes");
        String projects=PhonePlaces.child(root,"Projects");
        assertEquals("primary:Documents/Mininotes/Projects",PhonePlaces.id(projects));
        assertEquals(TREE,PhonePlaces.tree(projects));
        String note=PhonePlaces.child(projects,"Plan.md");
        assertEquals("Plan.md",PhonePlaces.name(note));
        assertTrue(PhonePlaces.same(projects,PhonePlaces.parent(note)));
        // Above the tree's own folder it is only named: Documents, then the volume, then nothing.
        assertEquals("primary:Documents",PhonePlaces.id(PhonePlaces.parent(root)));
        String volume=PhonePlaces.parent(PhonePlaces.parent(root));
        assertEquals("primary:",PhonePlaces.id(volume));
        assertNull(PhonePlaces.name(volume));
        assertNull(PhonePlaces.parent(volume));
        // A child of a volume itself.
        assertEquals("1A2B-3C4D:Music",PhonePlaces.id(PhonePlaces.child(PhonePlaces.where(CARD,"1A2B-3C4D:"),"Music")));
    }

    @Test public void sameAndWithinWhicheverTreeReachedThem() {
        String a=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects/Plan.md");
        String b=PhonePlaces.where("content://com.android.externalstorage.documents/tree/primary%3ADocuments","primary:Documents/Mininotes/Projects/Plan.md");
        assertTrue(PhonePlaces.same(a,b));
        String folder=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects");
        assertTrue(PhonePlaces.within(a,folder));
        assertTrue(PhonePlaces.within(folder,folder));
        // A name that only begins the same is not inside it.
        assertFalse(PhonePlaces.within(PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects old/x.md"),folder));
        assertFalse(PhonePlaces.within(PhonePlaces.where(CARD,"1A2B-3C4D:Documents/Mininotes/Projects/x.md"),folder));
        assertFalse(PhonePlaces.same(folder,PhonePlaces.where(CARD,"1A2B-3C4D:Documents/Mininotes/Projects")));
        // Case does not count: Android's storage finds Projects as projects, as Windows does.
        assertTrue(PhonePlaces.same(folder,PhonePlaces.where(TREE,"primary:Documents/Mininotes/projects")));
        assertTrue(PhonePlaces.within(PhonePlaces.where(TREE,"primary:Documents/MININOTES/Projects/x.md"),folder));
    }

    @Test public void aFolderMovedTakesWhatIsInIt() {
        String was=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects");
        String now=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Work/Projects 2");
        String inside=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Projects/Week/Plan.md");
        assertEquals("primary:Documents/Mininotes/Work/Projects 2/Week/Plan.md",PhonePlaces.id(PhonePlaces.moved(inside,was,now)));
        assertEquals("primary:Documents/Mininotes/Work/Projects 2",PhonePlaces.id(PhonePlaces.moved(was,was,now)));
        assertTrue(PhonePlaces.order(was,now)<0);
    }

    @Test public void theLineThatSaysWhereItLives() {
        assertEquals("Documents \u203a Mininotes \u203a Projects",PhonePlaces.pathLine("primary:Documents/Mininotes/Projects","SD card"));
        assertEquals(List.of("Documents","Mininotes"),PhonePlaces.folders("primary:Documents/Mininotes/"));
        // On an SD card or a USB drive, the drive's own name first.
        assertEquals("SanDisk \u203a Music \u203a Live",PhonePlaces.pathLine("1A2B-3C4D:Music/Live","SanDisk"));
    }

    @Test public void onlyThePhonesOwnStorageIsTakenApart() {
        assertTrue(PhonePlaces.pathLikeTree(TREE));
        assertTrue(PhonePlaces.pathLikeTree(CARD));
        assertFalse(PhonePlaces.pathLikeTree(DRIVE));
        assertFalse(PhonePlaces.pathLike(PhonePlaces.where(DRIVE,"acc=1;doc=abc")));
        assertTrue(PhonePlaces.documentsItself("content://com.android.externalstorage.documents/tree/primary%3ADocuments"));
        assertFalse(PhonePlaces.documentsItself(TREE));
    }

    @Test public void theHiddenNamesOfAFileBeingWritten() {
        assertEquals(".Plan.md.mininotes-new",PhonePlaces.newName("Plan.md"));
        assertEquals(".Plan.md.mininotes-old",PhonePlaces.oldName("Plan.md"));
        // Left alone by every look: a name with a dot first is never taken in.
        assertFalse(FolderMirror.plainFile(PhonePlaces.newName("Budget.xlsx")));
    }

    /** The shared rules run on the phone's places: a folder kept, a note written in it, renamed, and its file followed. */
    @Test public void theSharedRulesRunOnThePhonesPlaces() throws Exception {
        org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();temp.create();
        NoteStore store=new NoteStore(new org.mininotes.desktop.platform.content.Context(temp.newFolder("pad")));store.getWritableDatabase();
        try {
            OnPhone phone=new OnPhone();phone.makeFolder(PhonePlaces.where(TREE,"primary:Documents/Mininotes"));
            FolderMirror mirror=new FolderMirror(store,phone,id->false,()->false);
            NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
            NoteStore.Note n=new NoteStore.Note();n.book=work.id;n.title="Plan";n.body="Monday";n.by=Writers.ME;store.save(n);
            FolderMirror.Link root=mirror.keepFolder(work.id,PhonePlaces.where(TREE,"primary:Documents/Mininotes"));
            assertEquals("primary:Documents/Mininotes/Work",PhonePlaces.id(root.where()));
            assertEquals("Documents \u203a Mininotes \u203a Work",PhonePlaces.pathLine(PhonePlaces.id(root.where()),""));
            String file=PhonePlaces.id(mirror.whereOf(n.id));
            assertEquals("primary:Documents/Mininotes/Work/Plan.md",file);
            // Renamed outside: followed by the id in its header.
            phone.move(mirror.whereOf(n.id),PhonePlaces.where(TREE,"primary:Documents/Mininotes/Work/Monday plan.md"));
            mirror.pass();
            assertEquals("primary:Documents/Mininotes/Work/Monday plan.md",PhonePlaces.id(mirror.whereOf(n.id)));
            assertEquals(List.of(),mirror.pass());
        } finally{store.close();temp.delete();}
    }

    /** The picker's New folder made a folder of the folder's name, and it was picked: that one is the folder, not one inside it. */
    @Test public void anEmptyFolderOfItsNamePickedIsTheFolderItself() throws Exception {
        org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();temp.create();
        NoteStore store=new NoteStore(new org.mininotes.desktop.platform.content.Context(temp.newFolder("pad")));store.getWritableDatabase();
        try {
            OnPhone phone=new OnPhone();
            String picked=PhonePlaces.where(TREE,"primary:Documents/Mininotes/Work");phone.makeFolder(picked);
            FolderMirror mirror=new FolderMirror(store,phone,id->false,()->false);
            NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
            assertEquals("primary:Documents/Mininotes/Work",PhonePlaces.id(mirror.keepFolderAt(work.id,picked).where()));
            // One with something in it already is not taken over: the folder goes inside it, as Keep as a folder does.
            phone.write(PhonePlaces.child(picked,"Old.txt"),new byte[]{1});
            NoteStore.Shelf other=store.addCollectionIn(Things.HOME,"Other");
            String full=PhonePlaces.where(TREE,"primary:Documents/Other");phone.makeFolder(full);phone.write(PhonePlaces.child(full,"Keep.txt"),new byte[]{2});
            assertEquals("primary:Documents/Other/Other",PhonePlaces.id(mirror.keepFolderAt(other.id,full).where()));
        } finally{store.close();temp.delete();}
    }

    /** FolderMirrorTest's folder in memory, its places the phone's: what the rules see of the phone. */
    static final class OnPhone implements FolderMirror.Access {
        private final FolderMirrorTest.Memory in=new FolderMirrorTest.Memory();
        private static String key(String where){return PhonePlaces.volume(PhonePlaces.id(where))+":"+PhonePlaces.path(PhonePlaces.id(where));}
        private FolderMirror.Entry back(FolderMirror.Entry e,String where){return e==null?null:new FolderMirror.Entry(where,e.name(),e.folder(),e.size(),e.modified());}
        @Override public FolderMirror.Entry stat(String where){return back(in.stat("/"+key(where)),where);}
        @Override public List<FolderMirror.Entry> list(String folder) throws java.io.IOException {
            List<FolderMirror.Entry> out=new java.util.ArrayList<>();
            for(FolderMirror.Entry e:in.list("/"+key(folder)))out.add(back(e,PhonePlaces.child(folder,e.name())));
            return out;
        }
        @Override public byte[] read(String where) throws java.io.IOException{return in.read("/"+key(where));}
        @Override public java.io.InputStream open(String where) throws java.io.IOException{return in.open("/"+key(where));}
        @Override public void write(String where,byte[] bytes) throws java.io.IOException{in.write("/"+key(where),bytes);}
        @Override public void makeFolder(String where){in.makeFolder("/"+key(where));}
        @Override public void move(String from,String to) throws java.io.IOException{in.move("/"+key(from),"/"+key(to));}
        @Override public String kind(String where){return null;}
        @Override public String child(String folder,String name){return PhonePlaces.child(folder,name);}
        @Override public String parent(String where){return PhonePlaces.parent(where);}
        @Override public String name(String where){return PhonePlaces.name(where);}
        @Override public boolean same(String a,String b){return PhonePlaces.same(a,b);}
        @Override public boolean within(String where,String folder){return PhonePlaces.within(where,folder);}
        @Override public String moved(String where,String was,String now){return PhonePlaces.moved(where,was,now);}
        @Override public int order(String a,String b){return PhonePlaces.order(a,b);}
        @Override public boolean away(String where){return false;}
        @Override public void delete(String where) throws java.io.IOException{in.delete("/"+key(where));}
        @Override public boolean removeFolder(String where) throws java.io.IOException{return in.removeFolder("/"+key(where));}
    }
}
