package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.mininotes.desktop.platform.content.Context;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.util.*;

/**
 * The mark a folder kept in step wears in Explorer (decision 380), on folders in a temporary folder: written as Explorer
 * reads it, never over somebody else's desktop.ini, taken away leaving the folder as it was, and on every folder kept.
 */
public class DesktopFolderMarkTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private Path icon;
    private final List<Path> made=new ArrayList<>();

    @Before public void start() throws Exception {
        icon=temp.getRoot().toPath().resolve("app").resolve("folder.ico");
        DesktopFolderMark.iconAt(icon);
    }
    /** A read-only folder cannot be deleted on Windows: plain again, so the temporary folder goes. */
    @After public void stop() throws Exception {
        for(Path p:made)if(Files.isDirectory(p)){DosFileAttributeView v=dos(p);if(v!=null)v.setReadOnly(false);}
    }
    private Path folder(String name) throws Exception{Path p=temp.newFolder(name).toPath();made.add(p);return p;}
    private static DosFileAttributeView dos(Path p){return Files.getFileAttributeView(p,DosFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);}
    private static DosFileAttributes attributes(Path p) throws Exception{return dos(p).readAttributes();}

    @Test public void theIconIsAWindowsIconDrawnOnce() throws Exception {
        byte[] b=Files.readAllBytes(icon);
        assertTrue(b.length>1000);
        assertEquals(0,b[0]);assertEquals(0,b[1]);assertEquals(1,b[2]);assertEquals(0,b[3]);assertEquals(9,b[4]);
        // There already: left as it is, so every desktop.ini keeps pointing at the same file.
        long at=Files.getLastModifiedTime(icon).toMillis();
        Files.setLastModifiedTime(icon,java.nio.file.attribute.FileTime.fromMillis(at-60_000));
        DesktopFolderMark.iconAt(icon);
        assertEquals(at-60_000,Files.getLastModifiedTime(icon).toMillis());
    }

    @Test public void markedAsExplorerReadsIt() throws Exception {
        Path f=folder("Kept");
        assertEquals(DesktopFolderMark.Marked.MARKED,DesktopFolderMark.mark(f,icon,"Kept in step by Mininotes"));
        Path ini=f.resolve("desktop.ini");
        byte[] b=Files.readAllBytes(ini);
        assertEquals((byte)0xFF,b[0]);assertEquals((byte)0xFE,b[1]);
        String text=new String(b,2,b.length-2,StandardCharsets.UTF_16LE);
        assertTrue(text.contains("[.ShellClassInfo]\r\nIconResource="+icon.toAbsolutePath()+",0\r\nInfoTip=Kept in step by Mininotes\r\n"));
        assertTrue(text.contains("[Mininotes]\r\nSetReadOnly=1\r\n"));
        assertTrue(attributes(ini).isHidden());assertTrue(attributes(ini).isSystem());
        assertTrue(attributes(f).isReadOnly());
        assertTrue(DesktopFolderMark.marked(f));
        // Again: nothing to write. In another language: written again over its own.
        assertEquals(DesktopFolderMark.Marked.ALREADY,DesktopFolderMark.mark(f,icon,"Kept in step by Mininotes"));
        assertEquals(DesktopFolderMark.Marked.MARKED,DesktopFolderMark.mark(f,icon,"Synchronisé par Mininotes"));
        assertTrue(DesktopFolderMark.read(ini).contains("InfoTip=Synchronisé par Mininotes\r\n"));
        assertTrue("still remembers it set read-only",DesktopFolderMark.read(ini).contains("SetReadOnly=1"));
        // A file in a read-only folder is written as any other: the flag only tells Explorer to read desktop.ini.
        Files.writeString(f.resolve("note.md"),"x");assertEquals("x",Files.readString(f.resolve("note.md")));
    }

    @Test public void somebodyElsesDesktopIniIsNeverTouched() throws Exception {
        Path f=folder("Theirs");
        Path ini=f.resolve("desktop.ini");
        String theirs="[.ShellClassInfo]\r\nIconResource=C:\\Windows\\System32\\shell32.dll,4\r\n";
        Files.writeString(ini,theirs,StandardCharsets.ISO_8859_1);
        assertEquals(DesktopFolderMark.Marked.FOREIGN,DesktopFolderMark.mark(f,icon,"Kept in step by Mininotes"));
        assertEquals(theirs,Files.readString(ini,StandardCharsets.ISO_8859_1));
        assertFalse(attributes(f).isReadOnly());
        assertFalse(DesktopFolderMark.marked(f));
        // Nor taken away.
        assertFalse(DesktopFolderMark.unmark(f));
        assertEquals(theirs,Files.readString(ini,StandardCharsets.ISO_8859_1));
        assertEquals(DesktopFolderMark.Marked.NOT_A_FOLDER,DesktopFolderMark.mark(f.resolve("none"),icon,"x"));
    }

    @Test public void takenAwayTheFolderIsAsItWas() throws Exception {
        Path f=folder("Plain");
        DesktopFolderMark.mark(f,icon,"Kept in step by Mininotes");
        assertTrue(DesktopFolderMark.unmark(f));
        assertFalse(Files.exists(f.resolve("desktop.ini")));
        assertFalse("read-only cleared, as Mininotes set it",attributes(f).isReadOnly());
        assertFalse(DesktopFolderMark.unmark(f));
        // A folder read-only before stays read-only: Mininotes did not set it.
        Path g=folder("WasReadOnly");dos(g).setReadOnly(true);
        DesktopFolderMark.mark(g,icon,"Kept in step by Mininotes");
        assertTrue(DesktopFolderMark.read(g.resolve("desktop.ini")).contains("SetReadOnly=0"));
        assertTrue(DesktopFolderMark.unmark(g));
        assertFalse(Files.exists(g.resolve("desktop.ini")));
        assertTrue(attributes(g).isReadOnly());
    }

    @Test public void theMarkIsNeverTakenInNorWrittenOut() {
        // FolderMirror leaves desktop.ini aside on both sides, so a mark never travels to Mininotes or another device.
        assertFalse(FolderMirror.plainFile("desktop.ini"));
        assertFalse(FolderMirror.plainFile("Desktop.ini"));
    }

    @Test public void everyFolderKeptOnDiskAndItsFoldersAreMarked() throws Exception {
        NoteStore store=new NoteStore(new Context(temp.newFolder("pad").toPath().toFile()));store.getWritableDatabase();
        try {
            DesktopOnDisk disk=new DesktopOnDisk(store,id->false,()->false);
            Path picked=folder("Photos");Path sub=picked.resolve("Summer");Files.createDirectories(sub);made.add(sub);
            Files.writeString(sub.resolve("a.txt"),"a");
            DesktopOnDisk.Link root=disk.syncFolder(picked);
            DesktopFolderMark.keep(disk,()->icon);
            assertTrue(DesktopFolderMark.marked(picked));
            assertTrue("its folder too",DesktopFolderMark.marked(sub));
            // A folder made later in Explorer is one at the next look, and marked then.
            Path later=picked.resolve("Winter");Files.createDirectories(later);made.add(later);
            disk.pass();DesktopFolderMark.keep(disk,()->icon);
            assertTrue(DesktopFolderMark.marked(later));
            // Nothing of the mark was taken in.
            for(DesktopOnDisk.Link l:disk.links())assertNotEquals("desktop.ini",l.path().getFileName().toString().toLowerCase(Locale.ROOT));
            // Keep it inside only: every mark taken away.
            DesktopFolderMark.drop(disk,root.id());disk.keepInsideOnly(root.id());
            assertFalse(DesktopFolderMark.marked(picked));assertFalse(DesktopFolderMark.marked(sub));assertFalse(DesktopFolderMark.marked(later));
            assertFalse(attributes(picked).isReadOnly());
            assertEquals("a",Files.readString(sub.resolve("a.txt")));
        } finally {store.close();}
    }
}
