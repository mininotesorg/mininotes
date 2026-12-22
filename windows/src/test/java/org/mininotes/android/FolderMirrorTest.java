package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.*;

/**
 * The logic shared by both apps for what is kept outside (decision 379), on a folder held in memory: no disk, no Windows,
 * places that are plain strings as the phone's are, and case that counts (MirrorSafetyTest has the phone's, where it does not). What it shows is that the
 * decisions do not lean on the PC's paths: taken in, written out, asked when both changed, followed when renamed, lost when
 * deleted, and what other programs leave beside a file left alone.
 */
public class FolderMirrorTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;private Memory folder;private FolderMirror mirror;

    @Before public void start() throws Exception {
        store=new NoteStore(new Context(temp.newFolder("pad").toPath().toFile()));store.getWritableDatabase();
        folder=new Memory();folder.makeFolder("/phone");
        mirror=new FolderMirror(store,folder,id->false,()->false);
    }
    @After public void stop(){store.close();}

    /**
     * A folder in memory. Every write moves the clock on a second, from well in the past, so each change is seen by its time
     * and is long enough ago to count as settled, without any test waiting.
     */
    static final class Memory implements FolderMirror.Access {
        final Map<String,byte[]> files=new TreeMap<>();final Map<String,Long> times=new HashMap<>();final Set<String> folders=new TreeSet<>();
        private long clock=System.currentTimeMillis()-3_600_000;
        private long tick(){return clock+=1000;}
        /** Places there but refused when asked about one by one, as Windows refuses a file another program holds or bars. */
        final Set<String> denied=new HashSet<>();
        @Override public FolderMirror.Entry stat(String where){return denied.contains(where)?null:seen(where);}
        private FolderMirror.Entry seen(String where) {
            if(folders.contains(where))return new FolderMirror.Entry(where,name(where),true,0,times.getOrDefault(where,0L));
            byte[] b=files.get(where);
            return b==null?null:new FolderMirror.Entry(where,name(where),false,b.length,times.get(where));
        }
        @Override public List<FolderMirror.Entry> list(String dir) throws IOException {
            if(!folders.contains(dir))throw new NoSuchFileException(dir);
            List<FolderMirror.Entry> out=new ArrayList<>();
            for(String f:folders)if(dir.equals(parent(f)))out.add(seen(f));
            for(String f:files.keySet())if(dir.equals(parent(f)))out.add(seen(f));
            return out;
        }
        @Override public byte[] read(String where) throws IOException {
            if(denied.contains(where))throw new java.nio.file.AccessDeniedException(where);
            byte[] b=files.get(where);if(b==null)throw new NoSuchFileException(where);return b.clone();
        }
        @Override public InputStream open(String where) throws IOException{return new ByteArrayInputStream(read(where));}
        @Override public void write(String where,byte[] bytes) throws IOException {
            if(folders.contains(where))throw new IOException("a folder is there");
            makeFolder(parent(where));files.put(where,bytes.clone());times.put(where,tick());
        }
        @Override public void makeFolder(String where) {
            for(String at=where;at!=null&&folders.add(at);at=parent(at))times.put(at,tick());
        }
        @Override public void move(String from,String to) throws IOException {
            if(stat(to)!=null)throw new IOException("something is there already");
            if(files.containsKey(from)){files.put(to,files.remove(from));times.put(to,times.remove(from));return;}
            if(!folders.contains(from))throw new NoSuchFileException(from);
            for(String f:new ArrayList<>(folders))if(within(f,from)){folders.remove(f);folders.add(moved(f,from,to));}
            for(String f:new ArrayList<>(files.keySet()))if(within(f,from)){String g=moved(f,from,to);files.put(g,files.remove(f));times.put(g,times.remove(f));}
        }
        @Override public String kind(String where){return null;}
        @Override public String child(String dir,String name){return dir+"/"+name;}
        @Override public String parent(String where){int slash=where.lastIndexOf('/');return slash<=0?null:where.substring(0,slash);}
        @Override public String name(String where){return where.substring(where.lastIndexOf('/')+1);}
        @Override public boolean same(String a,String b){return a.equals(b);}
        @Override public boolean within(String where,String dir){return where.equals(dir)||where.startsWith(dir+"/");}
        @Override public String moved(String where,String was,String now){return now+where.substring(was.length());}
        @Override public int order(String a,String b){return a.compareTo(b);}
        @Override public boolean away(String where){return unplugged;}
        @Override public void delete(String where) throws IOException {
            if(files.remove(where)==null)throw new NoSuchFileException(where);times.remove(where);
        }
        @Override public String drive(String where){return "the card";}
        @Override public boolean removeFolder(String where) throws IOException {
            if(!folders.contains(where))throw new NoSuchFileException(where);
            for(String f:folders)if(where.equals(parent(f)))return false;
            for(String f:files.keySet())if(where.equals(parent(f)))return false;
            folders.remove(where);times.remove(where);return true;
        }
        /** The whole folder taken away, as an SD card or a USB drive is: nothing there to see, and said to be unplugged. */
        boolean unplugged;
        private final Map<String,byte[]> putAside=new TreeMap<>();private final Set<String> foldersAside=new TreeSet<>();
        void unplug(){unplugged=true;putAside.putAll(files);files.clear();foldersAside.addAll(folders);folders.clear();}
        void plugIn(){unplugged=false;files.putAll(putAside);putAside.clear();folders.addAll(foldersAside);foldersAside.clear();}

        /** As another program saves there: the bytes, and a newer time. */
        void put(String where,String text) throws IOException{write(where,text.getBytes(StandardCharsets.UTF_8));}
        String text(String where){return new String(files.get(where),StandardCharsets.UTF_8);}
    }

    private NoteStore.Note note(String title,String body,String in) {
        NoteStore.Note n=new NoteStore.Note();n.title=title;n.body=body;n.book=in;store.save(n);return store.get(n.id);
    }
    /** As the owner types in Mininotes: the next revision, new words. */
    private void type(String id,String body) {
        NoteStore.Note n=store.get(id).copy();n.body=body;n.revision++;n.updated=System.currentTimeMillis();n.by=Writers.ME;store.save(n);
    }
    private static List<FolderMirror.Did> did(List<FolderMirror.Change> changes){List<FolderMirror.Did> all=new ArrayList<>();for(var c:changes)all.add(c.did());return all;}
    private NoteStore.Held named(String in,String name){for(NoteStore.Held f:store.filesOf(NoteStore.Branch.Kind.COLLECTION,in))if(f.name.equals(name))return f;return null;}
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}

    @Test public void aFolderIsWrittenOutAndWhatIsPutThereIsTakenInButNotWhatOtherProgramsLeave() throws Exception {
        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        NoteStore.Note plan=note("Plan","Step one",work.id);
        FolderMirror.Link root=mirror.keepFolder(work.id,"/phone");
        // The place is the platform's own string, kept as it was given.
        assertEquals("/phone/Work",root.where());
        assertEquals("Step one",NoteFile.read(folder.text("/phone/Work/Plan.md")).body());
        assertEquals("/phone/Work/Plan.md",mirror.kept(plan.id).where());
        // Put there by another app: a picture taken in exactly, a .md made a note, a folder made a folder.
        folder.put("/phone/Work/Photo.jpg","JPEG bytes");
        folder.put("/phone/Work/Ideas.md","An idea");
        folder.makeFolder("/phone/Work/Old");
        // Left by other programs, never taken in: Word's lock, a download not finished, a temporary file, hidden files.
        folder.put("/phone/Work/~$Plan.docx","lock");folder.put("/phone/Work/Film.mp4.part","half");
        folder.put("/phone/Work/Saving.tmp","half");folder.put("/phone/Work/.nomedia","");folder.put("/phone/Work/desktop.ini","[.ShellClassInfo]");
        folder.makeFolder("/phone/Work/.thumbnails");folder.put("/phone/Work/.thumbnails/1.jpg","thumb");
        List<FolderMirror.Did> did=did(mirror.pass());
        assertEquals(3,did.size());
        assertTrue(did.containsAll(List.of(FolderMirror.Did.ADDED,FolderMirror.Did.FILE_ADDED)));
        assertArrayEquals(bytes("JPEG bytes"),store.bytesOf(named(work.id,"Photo.jpg")));
        for(String left:new String[]{"~$Plan.docx","Film.mp4.part","Saving.tmp",".nomedia","desktop.ini"})assertNull(left,named(work.id,left));
        assertEquals(List.of(),mirror.pass());
        // The note made from Ideas.md has its id written into the file, so it is known wherever it goes.
        String ideas=NoteFile.read(folder.text("/phone/Work/Ideas.md")).id();
        assertEquals("An idea",store.get(ideas).body);assertEquals(work.id,store.get(ideas).book);
    }

    @Test public void changedOutsideIsTakenInAndChangedInTheAppIsWrittenOut() throws Exception {
        NoteStore.Note n=note("Shopping","Bread",Things.HOME);
        FolderMirror.Link l=mirror.keepNote(n.id,"/phone");
        assertEquals("/phone/Shopping.md",l.where());
        // Changed by another app: taken in as the owner's edit.
        folder.put(l.where(),"---\nmininotes: "+n.id+"\n---\nBread\nMilk");
        assertEquals(List.of(FolderMirror.Did.TOOK_IN),did(mirror.pass()));
        assertEquals("Bread\nMilk",store.get(n.id).body);
        assertEquals(List.of(),mirror.pass());
        // Changed in the app: written out.
        type(n.id,"Bread\nMilk\nEggs");
        assertEquals(List.of(FolderMirror.Did.WROTE),did(mirror.pass()));
        assertEquals("Bread\nMilk\nEggs",NoteFile.read(folder.text(l.where())).body());

        // The same both ways for a file of any kind.
        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        NoteStore.Held sheet=store.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        mirror.keepFolder(work.id,"/phone");
        assertArrayEquals(bytes("PK one"),folder.files.get("/phone/Work/Budget.xlsx"));
        folder.put("/phone/Work/Budget.xlsx","PK two");
        assertEquals(List.of(FolderMirror.Did.FILE_TAKEN),did(mirror.pass()));
        assertArrayEquals(bytes("PK two"),store.bytesOf(store.file(sheet.id)));
        // Replaced in the app: written over the file outside at once, its one copy (decision 380e), so a look finds nothing to do.
        store.replaceFile(sheet.id,sheet.kind,new ByteArrayInputStream(bytes("PK three")),true);
        assertArrayEquals(bytes("PK three"),folder.files.get("/phone/Work/Budget.xlsx"));
        assertFalse(store.fileFor(sheet.id).isFile());
        assertEquals(List.of(),mirror.pass());
    }

    @Test public void changedOnBothSidesIsAskedAndNothingIsReplaced() throws Exception {
        NoteStore.Note n=note("Shopping","Bread",Things.HOME);
        FolderMirror.Link l=mirror.keepNote(n.id,"/phone");
        type(n.id,"Bread\nfrom the app");
        String outside="---\nmininotes: "+n.id+"\n---\nBread\nfrom outside";
        folder.put(l.where(),outside);
        assertEquals(List.of(FolderMirror.Did.BOTH),did(mirror.pass()));
        assertEquals(FolderMirror.ASK,mirror.state(n.id));
        assertEquals("Bread\nfrom the app",store.get(n.id).body);assertEquals(outside,folder.text(l.where()));
        // Asked once; looking again changes nothing until the owner answers.
        assertEquals(List.of(),mirror.pass());
        assertEquals("Bread\nfrom the app",store.get(n.id).body);assertEquals(outside,folder.text(l.where()));

        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        NoteStore.Held sheet=store.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        mirror.keepFolder(work.id,"/phone");
        // A version from another device, and one saved outside meanwhile: the one that came waits, the file outside stays.
        arrives(store,sheet.id,work.id,"Budget.xlsx",bytes("PK from the app"));
        folder.put("/phone/Work/Budget.xlsx","PK from outside");
        assertEquals(List.of(FolderMirror.Did.BOTH),did(mirror.pass()));
        assertEquals(Map.of(sheet.id,"Budget.xlsx"),mirror.filesAsked());
        assertArrayEquals(bytes("PK from the app"),store.waitingBytes(sheet.id));
        assertArrayEquals(bytes("PK from outside"),folder.files.get("/phone/Work/Budget.xlsx"));
        // The owner's answer: the one outside. Then the two agree and nothing is asked.
        assertEquals(FolderMirror.Did.FILE_TAKEN,mirror.settleFile(sheet.id,true).did());
        assertArrayEquals(bytes("PK from outside"),store.bytesOf(store.file(sheet.id)));
        assertEquals(Map.of(),mirror.filesAsked());
    }

    @Test public void renamedOutsideIsFollowed() throws Exception {
        NoteStore.Note n=note("Shopping","Bread",Things.HOME);
        FolderMirror.Link l=mirror.keepNote(n.id,"/phone");
        folder.move(l.where(),"/phone/Groceries.md");
        assertEquals(List.of(FolderMirror.Did.TOOK_IN),did(mirror.pass()));
        assertEquals("/phone/Groceries.md",mirror.kept(n.id).where());assertEquals("Groceries",store.get(n.id).title);
        assertEquals("",mirror.state(n.id));

        // A file of any kind is followed by its bytes, and takes the name it has now.
        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        NoteStore.Held sheet=store.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        mirror.keepFolder(work.id,"/phone");
        folder.makeFolder("/phone/Work/2026");
        folder.move("/phone/Work/Budget.xlsx","/phone/Work/2026/Budget final.xlsx");
        List<FolderMirror.Did> did=did(mirror.pass());
        assertTrue(did.toString(),did.contains(FolderMirror.Did.FOUND));
        assertEquals("/phone/Work/2026/Budget final.xlsx",mirror.kept(sheet.id).where());
        assertEquals("Budget final.xlsx",store.file(sheet.id).name);
        // Followed, not taken in a second time, and in Mininotes where it is outside, so it is not moved back.
        String year=store.file(sheet.id).note;
        assertEquals("2026",store.nameOf(year,true));
        assertEquals(0,store.filesOf(NoteStore.Branch.Kind.COLLECTION,work.id).size());
        assertEquals(1,store.filesOf(NoteStore.Branch.Kind.COLLECTION,year).size());
        assertEquals(List.of(),mirror.pass());
        assertEquals("/phone/Work/2026/Budget final.xlsx",mirror.kept(sheet.id).where());
    }

    @Test public void aNoteKeptOnItsOwnDeletedOutsideIsLostNotDeleted() throws Exception {
        NoteStore.Note n=note("Shopping","Bread",Things.HOME);
        FolderMirror.Link l=mirror.keepNote(n.id,"/phone");
        folder.files.remove(l.where());
        assertEquals(List.of(FolderMirror.Did.LOST),did(mirror.pass()));
        assertEquals(FolderMirror.GONE,mirror.state(n.id));
        assertEquals("Bread",store.get(n.id).body);assertFalse(store.get(n.id).deleted);
        // Said once.
        assertEquals(List.of(),mirror.pass());
    }

    /**
     * In a folder kept outside, deleting travels (the owner, 2026-12-22, answer a): a file deleted there is put in the bin in
     * Mininotes at a look GONE_FOR after the one that first found it gone, never at once (a move by copying is followed first).
     */
    @Test public void aFileDeletedFromAFolderKeptOutsideGoesToTheBin() throws Exception {
        long[] now={1_000_000_000L};mirror.clock=()->now[0];
        NoteStore.Shelf work=store.addCollectionIn(Things.HOME,"Work");
        NoteStore.Held sheet=store.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        mirror.keepFolder(work.id,"/phone");
        folder.files.remove("/phone/Work/Budget.xlsx");
        assertEquals("first found gone: nothing yet",List.of(),mirror.pass());
        assertFalse(store.fileAway(sheet.id));
        now[0]+=FolderMirror.GONE_FOR;
        assertEquals(List.of(FolderMirror.Did.DELETED),did(mirror.pass()));
        assertTrue(store.fileInBin(sheet.id));
        assertNull("not drawn as lost",mirror.state(sheet.id));
        assertEquals(List.of(),mirror.pass());
        // Not written out again: it is in the bin.
        assertNull(folder.files.get("/phone/Work/Budget.xlsx"));
    }

    /** From a folder's + (the owner, 2026-12-22): the folder of this device made there, never inside one kept already. */
    @Test public void aFolderSyncedFromAPlusIsMadeWhereThePlusIs() throws Exception {
        NoteStore.Shelf projects=store.addCollectionIn(Things.HOME,"Projects");
        assertTrue(mirror.maySyncInto(projects.id));assertTrue(mirror.maySyncInto(Things.HOME));assertTrue(mirror.maySyncInto(null));
        folder.makeFolder("/phone/Work");folder.put("/phone/Work/plan.md","# Plan");
        FolderMirror.Link work=mirror.syncFolder("/phone/Work",projects.id);
        assertEquals(projects.id,store.collectionOf(work.id()));
        // The folder kept, and one inside it, take no other folder of this device.
        NoteStore.Shelf inside=store.addCollectionIn(work.id(),"Inside");
        mirror.pass();
        assertFalse(mirror.maySyncInto(work.id()));assertFalse(mirror.maySyncInto(inside.id));
        folder.makeFolder("/phone/Other");
        try{mirror.syncFolder("/phone/Other",work.id());fail("one kept folder inside another");}catch(IllegalStateException refused){/* said */}
        try{mirror.syncFolder("/phone/Other",inside.id);fail("inside a kept folder's folder");}catch(IllegalStateException refused){/* said */}
        // Home, as before, from the menu with no +.
        assertEquals("",store.collectionOf(mirror.syncFolder("/phone/Other").id()));
    }

    /** When each version came: always later than the one before, as Windows' clock can say the same millisecond twice. */
    private static final java.util.concurrent.atomic.AtomicLong LAST_CAME=new java.util.concurrent.atomic.AtomicLong();
    /** A new version of a file, as it comes from another of the owner's devices: fetched, then taken. */
    static void arrives(NoteStore store,String id,String in,String name,byte[] plain) throws IOException {
        String from="MxOtherDevice@127.0.0.1:9890";
        long replaces=LAST_CAME.updateAndGet(last->Math.max(last+1,System.currentTimeMillis()+60_000));
        store.getWritableDatabase().execSQL("INSERT OR REPLACE INTO incoming(id,note,origin,name,kind,bytes,manifest,tried,tries,declined,alone,owner,replaces,until,accepted)"
            +" VALUES(?,?,?,?,?,?,'',0,0,0,1,'',?,0,1)",new Object[]{id,in,from,name,"application/octet-stream",plain.length,replaces});
        assertTrue(store.fileArrived(new NoteStore.Incoming(id,in,from,name,"application/octet-stream",plain.length,"",0L,0),plain));
    }
}
