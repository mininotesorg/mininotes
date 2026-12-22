package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * One folder kept outside on two devices of the owner's, a PC and a phone, each with its own folder in memory: deleted on one
 * side, deleted in the other's folder too, its bytes in a bin first; put back on one side, back in both (the owner,
 * 2026-12-22, answer a). What goes between them is the mirrors card, read back from its bytes as a device reads it, and a
 * file's new version as it arrives. A drive unplugged, a rename, and a device that may only read never delete anything.
 */
public class MirrorDeletionTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final String PC_AT="MxThePc@127.0.0.1:9101",PHONE_AT="MxThePhone@127.0.0.1:9102";
    private NoteStore pc,phone;private FolderMirrorTest.Memory pcDisk,phoneDisk;private FolderMirror pcMirror,phoneMirror;
    private NoteStore.Shelf work,old;private NoteStore.Note plan,memo;private NoteStore.Held sheet;
    /** The time both mirrors read: a thing missing is deleted only once it has been missing GONE_FOR. */
    private static final long[] now={1_000_000_000L};

    @Before public void start() throws Exception {
        File padPc=temp.newFolder("pc"),padPhone=temp.newFolder("phone");
        pc=open(padPc);
        work=pc.addCollectionIn(Things.HOME,"Work");
        plan=note(pc,"Plan","Step one",work.id);
        sheet=pc.addFileExact(work.id,"Budget.xlsx",null,new ByteArrayInputStream(bytes("PK one")));
        old=pc.addCollectionIn(work.id,"Old");
        memo=note(pc,"Memo","Kept",old.id);
        pc.close();
        // The same folder on the phone, as it is once the two have sent each other everything: the same ids.
        copy(padPc.toPath(),padPhone.toPath());
        pc=open(padPc);phone=open(padPhone);
        pc.pairedWith(PHONE_AT,"Phone",true,new byte[32],new byte[32]);
        phone.pairedWith(PC_AT,"Laptop",true,new byte[32],new byte[32]);
        pcDisk=new FolderMirrorTest.Memory();pcDisk.makeFolder("/pc");
        phoneDisk=new FolderMirrorTest.Memory();phoneDisk.makeFolder("/phone");
        pcMirror=new FolderMirror(pc,pcDisk,id->false,()->false);pcMirror.clock=()->now[0];
        phoneMirror=new FolderMirror(phone,phoneDisk,id->false,()->false);phoneMirror.clock=()->now[0];
        pcMirror.keepFolder(work.id,"/pc");phoneMirror.keepFolder(work.id,"/phone");
        assertArrayEquals(bytes("PK one"),pcDisk.files.get("/pc/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK one"),phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        assertTrue(pcDisk.files.containsKey("/pc/Work/Old/Memo.md"));assertTrue(phoneDisk.files.containsKey("/phone/Work/Old/Memo.md"));
    }
    @After public void stop(){pc.close();phone.close();}

    private static NoteStore open(File pad){NoteStore s=new NoteStore(new Context(pad));s.getWritableDatabase();return s;}
    private static void copy(Path from,Path to) throws Exception {
        try(var all=Files.walk(from)) {
            for(Path p:(Iterable<Path>)all::iterator) {
                Path there=to.resolve(from.relativize(p).toString());
                if(Files.isDirectory(p))Files.createDirectories(there);else Files.copy(p,there);
            }
        }
    }
    private static NoteStore.Note note(NoteStore store,String title,String body,String in) {
        NoteStore.Note n=new NoteStore.Note();n.title=title;n.body=body;n.book=in;store.save(n);return store.get(n.id);
    }
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static List<FolderMirror.Did> did(List<FolderMirror.Change> changes){List<FolderMirror.Did> all=new ArrayList<>();for(var c:changes)all.add(c.did());return all;}
    /** The card one device sends, read by the other from its bytes, as it travels. How many it did there. */
    private static int card(NoteStore from,String fromAt,NoteStore to) {
        MirrorCard.Card read=MirrorCard.open(MirrorCard.wrap(from.mirrorCard()));
        assertNotNull(read);
        return to.mirrorCardArrived(fromAt,read);
    }
    /** Several looks, as time goes by: a deletion is believed only once missing GONE_FOR, a look that finds it says nothing. */
    private static List<FolderMirror.Did> settle(FolderMirror mirror) {
        List<FolderMirror.Did> all=new ArrayList<>();
        for(int round=0;round<4;round++){now[0]+=FolderMirror.GONE_FOR;all.addAll(did(mirror.pass()));}
        return all;
    }

    @Test public void aFileDeletedOutsideTravelsToTheOtherFolderAndBinAndPutBackRestoresBoth() throws Exception {
        pcDisk.delete("/pc/Work/Budget.xlsx");
        // Once missing could be a program saving it: nothing yet.
        assertEquals(List.of(),did(pcMirror.pass()));
        now[0]+=FolderMirror.GONE_FOR;
        assertEquals(List.of(FolderMirror.Did.DELETED),did(pcMirror.pass()));
        assertTrue(pc.fileInBin(sheet.id));
        assertEquals(1,card(pc,PC_AT,phone));
        assertTrue(phone.fileInBin(sheet.id));
        settle(phoneMirror);
        // Gone from the phone's folder too, its bytes in the phone's bin first.
        assertNull(phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK one"),phone.bytesOf(phone.file(sheet.id)));
        // The same word again changes nothing.
        assertEquals(0,card(pc,PC_AT,phone));

        // Put back on the PC, whose bytes went with the file: the phone puts it back from its bin and writes it out again,
        assertTrue(pc.fileInBin(sheet.id));
        pc.restore(NoteStore.Branch.Kind.FILE,sheet.id);
        settle(pcMirror);
        assertEquals(1,card(pc,PC_AT,phone));
        assertFalse(phone.fileInBin(sheet.id));
        settle(phoneMirror);
        assertArrayEquals(bytes("PK one"),phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        // and as a new version from the phone, which the PC writes in its folder when it arrives.
        FolderMirrorTest.arrives(pc,sheet.id,work.id,"Budget.xlsx",bytes("PK one"));
        settle(pcMirror);
        assertArrayEquals(bytes("PK one"),pcDisk.files.get("/pc/Work/Budget.xlsx"));
        assertEquals("",pcMirror.state(sheet.id));
    }

    @Test public void aNoteDeletedOutsideTravelsAndPutBackRestoresBoth() throws Exception {
        pcDisk.files.remove("/pc/Work/Plan.md");
        settle(pcMirror);
        assertTrue(pc.get(plan.id).deleted);
        assertEquals(1,card(pc,PC_AT,phone));
        assertTrue(phone.get(plan.id).deleted);
        settle(phoneMirror);
        assertFalse(phoneDisk.files.containsKey("/phone/Work/Plan.md"));
        // Its words are kept in the bin on both.
        assertEquals("Step one",phone.get(plan.id).body);

        pc.restore(NoteStore.Branch.Kind.PAGE,plan.id);
        settle(pcMirror);
        assertEquals("Step one",NoteFile.read(pcDisk.text("/pc/Work/Plan.md")).body());
        assertEquals(1,card(pc,PC_AT,phone));
        assertFalse(phone.get(plan.id).deleted);
        settle(phoneMirror);
        assertEquals("Step one",NoteFile.read(phoneDisk.text("/phone/Work/Plan.md")).body());
    }

    @Test public void aSubfolderDeletedOutsideTravelsWithAllItHolds() throws Exception {
        pcDisk.files.remove("/pc/Work/Old/Memo.md");pcDisk.removeFolder("/pc/Work/Old");
        settle(pcMirror);
        assertTrue(pc.thingBinned(old.id));
        assertEquals(1,card(pc,PC_AT,phone));
        assertTrue(phone.thingBinned(old.id));
        settle(phoneMirror);
        assertFalse(phoneDisk.files.containsKey("/phone/Work/Old/Memo.md"));
        assertFalse(phoneDisk.folders.contains("/phone/Work/Old"));
        // The note inside is still there, in the binned folder, with its words.
        assertEquals("Kept",phone.get(memo.id).body);

        pc.restore(NoteStore.Branch.Kind.COLLECTION,old.id);
        settle(pcMirror);
        assertTrue(pcDisk.folders.contains("/pc/Work/Old"));
        assertEquals(1,card(pc,PC_AT,phone));
        assertFalse(phone.thingBinned(old.id));
        settle(phoneMirror);
        assertTrue(phoneDisk.folders.contains("/phone/Work/Old"));
        assertEquals("Kept",NoteFile.read(phoneDisk.text("/phone/Work/Old/Memo.md")).body());
    }

    @Test public void deletedInTheAppReachesTheOtherFolder() throws Exception {
        pc.putAway(NoteStore.Branch.Kind.FILE,sheet.id,true,true);
        settle(pcMirror);
        assertNull(pcDisk.files.get("/pc/Work/Budget.xlsx"));
        assertEquals(1,card(pc,PC_AT,phone));
        settle(phoneMirror);
        assertNull(phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        assertArrayEquals(bytes("PK one"),phone.bytesOf(phone.file(sheet.id)));
    }

    @Test public void aDriveTakenAwayNeverDeletes() throws Exception {
        phoneDisk.unplug();
        for(int round=0;round<4;round++)phoneMirror.pass();
        assertFalse(phone.fileInBin(sheet.id));assertFalse(phone.get(plan.id).deleted);assertFalse(phone.thingBinned(old.id));
        assertEquals(List.of(),phone.mirrorCard().bins());
        assertEquals(0,card(phone,PHONE_AT,pc));
        phoneDisk.plugIn();
        settle(phoneMirror);
        assertArrayEquals(bytes("PK one"),phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        assertTrue(phoneDisk.files.containsKey("/phone/Work/Plan.md"));
    }

    @Test public void aRenameIsFollowedNotDeleted() throws Exception {
        pcDisk.move("/pc/Work/Budget.xlsx","/pc/Work/Budget 2026.xlsx");
        pcDisk.move("/pc/Work/Old","/pc/Work/Older");
        settle(pcMirror);
        assertFalse(pc.fileInBin(sheet.id));assertFalse(pc.thingBinned(old.id));assertFalse(pc.get(memo.id).deleted);
        assertEquals(List.of(),pc.mirrorCard().bins());
        assertEquals("/pc/Work/Budget 2026.xlsx",pcMirror.kept(sheet.id).where());
        // A folder holding only files, renamed: followed by its files.
        NoteStore.Shelf pics=pc.addCollectionIn(work.id,"Pics");
        pc.addFileExact(pics.id,"Sea.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        settle(pcMirror);
        assertArrayEquals(bytes("JPEG"),pcDisk.files.get("/pc/Work/Pics/Sea.jpg"));
        pcDisk.move("/pc/Work/Pics","/pc/Work/Pictures");
        settle(pcMirror);
        assertFalse(pc.thingBinned(pics.id));
        assertEquals(List.of(),pc.mirrorCard().bins());
        assertArrayEquals(bytes("JPEG"),pcDisk.files.get("/pc/Work/Pictures/Sea.jpg"));
    }

    @Test public void aDeviceThatOnlyReadsDoesNotSendADeletion() throws Exception {
        phone.getWritableDatabase().execSQL("UPDATE files SET theirs=1,origin=? WHERE id=?",new Object[]{"MxSomebody@127.0.0.1:9001",sheet.id});
        assertFalse(phone.mayChangeFile(sheet.id));
        phoneDisk.delete("/phone/Work/Budget.xlsx");
        settle(phoneMirror);
        // Lost here, with words, never in the bin, and nothing said to the PC.
        assertFalse(phone.fileInBin(sheet.id));
        assertEquals(FolderMirror.GONE,phoneMirror.state(sheet.id));
        assertEquals(List.of(),phone.mirrorCard().bins());
        assertEquals(0,card(phone,PHONE_AT,pc));
        assertArrayEquals(bytes("PK one"),pcDisk.files.get("/pc/Work/Budget.xlsx"));
    }

    @Test public void copyToAKeptFolderIsWrittenOut() throws Exception {
        NoteStore.Shelf loose=pc.addCollectionIn(Things.HOME,"Loose");
        NoteStore.Note idea=note(pc,"Idea","Copied words",loose.id);
        NoteStore.Held photo=pc.addFileExact(loose.id,"Sea.jpg",null,new ByteArrayInputStream(bytes("JPEG")));
        String noteCopy=pc.copyNote(idea.id,work.id);
        String fileCopy=pc.copyFile(photo.id,work.id);
        String folderCopy=pc.copyFolder(loose.id,work.id);
        assertNotNull(noteCopy);assertNotNull(fileCopy);assertNotNull(folderCopy);
        settle(pcMirror);
        assertEquals("Copied words",NoteFile.read(pcDisk.text("/pc/Work/Idea.md")).body());
        assertArrayEquals(bytes("JPEG"),pcDisk.files.get("/pc/Work/Sea.jpg"));
        assertEquals("Copied words",NoteFile.read(pcDisk.text("/pc/Work/Loose/Idea.md")).body());
        assertArrayEquals(bytes("JPEG"),pcDisk.files.get("/pc/Work/Loose/Sea.jpg"));
        // The originals stay where they were, and a folder is never copied inside itself.
        assertEquals(loose.id,pc.get(idea.id).book);
        try{pc.copyFolder(work.id,old.id);fail("copied inside itself");}catch(IllegalArgumentException|IllegalStateException refused){}
    }

    @Test public void aMirrorKeptOnTwoDevicesStaysInStepThroughAnArrival() throws Exception {
        // Each says where it keeps the folder, and the other shows it.
        pcMirror.refreshStates();phoneMirror.refreshStates();
        card(pc,PC_AT,phone);card(phone,PHONE_AT,pc);
        phoneMirror.refreshStates();pcMirror.refreshStates();
        assertEquals("Laptop",phoneMirror.elsewhere(work.id).get(0)[0]);
        assertEquals("/pc/Work",phoneMirror.elsewhere(work.id).get(0)[1]);
        assertEquals("Phone",pcMirror.elsewhere(work.id).get(0)[0]);
        // A folder inside it is there too, under it: the other device's line and its name.
        assertEquals("/pc/Work/Old",phoneMirror.elsewhere(old.id).get(0)[1]);
        assertEquals("C:\\Users\\Me\\Work\\Old",FolderMirror.below("C:\\Users\\Me\\Work","Old"));
        assertEquals("Documents \u203a Mininotes \u203a Work \u203a Old",FolderMirror.below("Documents \u203a Mininotes \u203a Work","Old"));
        // Changed in the PC's folder: a new version there, which arrives on the phone and is written in its folder.
        pcDisk.put("/pc/Work/Budget.xlsx","PK two");
        assertEquals(List.of(FolderMirror.Did.FILE_TAKEN),did(pcMirror.pass()));
        FolderMirrorTest.arrives(phone,sheet.id,work.id,"Budget.xlsx",pc.bytesOf(pc.file(sheet.id)));
        assertEquals(List.of(FolderMirror.Did.WROTE),did(phoneMirror.pass()));
        assertArrayEquals(bytes("PK two"),phoneDisk.files.get("/phone/Work/Budget.xlsx"));
        assertEquals(List.of(),phoneMirror.pass());
        assertFalse(phone.fileFor(sheet.id).isFile());
    }

    @Test public void aCardReadsBackWholeAndADamagedOneIsLeft() {
        MirrorCard.Card card=new MirrorCard.Card(List.of(new MirrorCard.Kept("w1","C:\\Users\\Me\\Work")),
            List.of(new MirrorCard.Bin(MirrorCard.NOTE,"n1",true,10),new MirrorCard.Bin(MirrorCard.FILE,"f1",false,30),new MirrorCard.Bin(MirrorCard.FOLDER,"w2",true,20)));
        MirrorCard.Card read=MirrorCard.open(MirrorCard.wrap(card));
        assertEquals(card.kept(),read.kept());
        // The newest first.
        assertEquals(List.of(card.bins().get(1),card.bins().get(2),card.bins().get(0)),read.bins());
        byte[] cut=Arrays.copyOf(MirrorCard.wrap(card),12);
        assertNull(MirrorCard.open(cut));
        assertFalse(MirrorCard.isCard(bytes("Hello")));
    }
}
