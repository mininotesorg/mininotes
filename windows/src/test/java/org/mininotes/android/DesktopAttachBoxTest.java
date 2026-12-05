package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;

/**
 * Attach a file's box (decision 363): the search bar finds a file kept anywhere in Mininotes and keeps it with the open note
 * as well, the one it came from staying where it is; From the clipboard keeps copied words as a text file, a picture as a
 * PNG, files as they are; the button is From this PC until a file found is chosen, then Attach. Made-up notes and files.
 */
public class DesktopAttachBoxTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final Path SHOTS=Path.of("build","verification","gallery");
    private Desktop pad;

    @Before public void start() throws Exception {
        Files.createDirectories(SHOTS);
        Path folder=temp.newFolder("pad").toPath();
        SwingUtilities.invokeAndWait(()->{try{pad=new Desktop(folder,true);pad.show();}catch(Exception e){throw new RuntimeException(e);}});
        await(()->pad.page.isEditable()&&pad.store.latest()!=null);
    }
    @After public void close() throws Exception {
        SwingUtilities.invokeAndWait(()->{for(Window w:Window.getWindows())if(w!=pad.frame&&w.isDisplayable())w.dispose();});
        if(pad!=null&&pad.frame.isDisplayable()){SwingUtilities.invokeAndWait(()->pad.shutdown(false));await(()->!pad.frame.isDisplayable());}
    }

    @Test public void whatIsCopiedBecomesFilesToKeep() throws Exception {
        Path given=temp.newFile("given.pdf").toPath();
        var picture=new java.awt.image.BufferedImage(8,8,java.awt.image.BufferedImage.TYPE_INT_RGB);
        long when=java.time.ZonedDateTime.of(2026,12,4,14,5,0,0,java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        // Files first, as they are; then the picture, a PNG named for when it came; then the words, a text file named by their first line.
        assertEquals(List.of(given),DesktopAttach.files(List.of(given),picture,"words",when));
        List<Path> png=DesktopAttach.files(List.of(),picture,"words",when);
        assertEquals("Picture 4 Dec, 14.05.png",png.get(0).getFileName().toString());
        assertNotNull(javax.imageio.ImageIO.read(png.get(0).toFile()));
        List<Path> text=DesktopAttach.files(List.of(),null,"Bread and milk\nEggs, six",when);
        assertEquals("Bread and milk.txt",text.get(0).getFileName().toString());
        assertEquals("Bread and milk\nEggs, six",Files.readString(text.get(0),StandardCharsets.UTF_8));
        assertTrue(DesktopAttach.files(List.of(),null,"  \n",when).isEmpty());
    }

    @Test public void aFileKeptElsewhereIsFoundAndKeptHereToo() throws Exception {
        String note=pad.store.latest().id;
        // A folder that keeps a file, and the open note, which keeps one of its own of nearly the same name.
        String kitchen=pad.store.addCollectionIn(Things.HOME,"Kitchen").id;
        keep(NoteStore.Branch.Kind.COLLECTION,kitchen,"map of the garden.txt","the garden");
        keep(NoteStore.Branch.Kind.PAGE,note,"map of here.txt","here already");
        List<List<Path>> taken=new ArrayList<>();
        JDialog box=onEdt(()->DesktopAttach.open(pad,pad.frame,"Attach a file",note,sources->{taken.add(sources);pad.attach(note,null,sources);}));
        JTextField find=named(box,"attachFind",JTextField.class);JButton main=named(box,"attachMain",JButton.class);
        @SuppressWarnings("unchecked") JList<NoteStore.Branch> found=named(box,"attachFound",JList.class);
        assertEquals("From this PC…",onEdt(main::getText));
        SwingUtilities.invokeAndWait(()->find.setText("map"));
        await(()->onEdt(()->found.getModel().getSize()==1));
        // The note's own file is not offered to it again; the folder's is, saying where it is.
        assertEquals("map of the garden.txt",onEdt(()->found.getModel().getElementAt(0).name));
        assertEquals("in Kitchen",onEdt(()->found.getModel().getElementAt(0).detail));
        SwingUtilities.invokeAndWait(()->found.setSelectedIndex(0));
        assertEquals("Attach",onEdt(main::getText));
        shoot(box,"363-attach-box");
        SwingUtilities.invokeAndWait(main::doClick);
        await(()->names(NoteStore.Branch.Kind.PAGE,note).contains("map of the garden.txt"));
        assertFalse(onEdt(box::isDisplayable));
        // A copy: the folder still keeps its own, and the note's says the same words.
        assertEquals(List.of("map of the garden.txt"),names(NoteStore.Branch.Kind.COLLECTION,kitchen));
        for(NoteStore.Held one:pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note))if(one.name.startsWith("map of the garden")) {
            var out=new java.io.ByteArrayOutputStream();DesktopFiles.copyOut(pad.context,pad.store.fileFor(one.id).toPath(),out);
            assertEquals("the garden",out.toString(StandardCharsets.UTF_8));
        }
    }

    @Test public void fromTheClipboardKeepsCopiedWordsAsATextFile() throws Exception {
        String note=pad.store.latest().id;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection("Synthetic list\nBread"),null);
        JDialog box=onEdt(()->DesktopAttach.open(pad,pad.frame,"Attach a file",note,sources->pad.attach(note,null,sources)));
        SwingUtilities.invokeAndWait(()->named(box,"attachClipboard",JButton.class).doClick());
        await(()->names(NoteStore.Branch.Kind.PAGE,note).contains("Synthetic list.txt"));
        assertFalse(onEdt(box::isDisplayable));
    }

    private void keep(NoteStore.Branch.Kind kind,String with,String name,String words) throws Exception {
        NoteStore.Held f=pad.store.opening(kind,with,name,"text/plain",words.length());
        DesktopFiles.keep(pad.context,words.getBytes(StandardCharsets.UTF_8),pad.store.fileFor(f.id).toPath());pad.store.keep(f);
    }
    private List<String> names(NoteStore.Branch.Kind kind,String with) {
        List<String> out=new ArrayList<>();for(NoteStore.Held one:pad.store.filesOf(kind,with))out.add(one.name);return out;
    }
    private static <T extends Component> T named(Container in,String name,Class<T> type) {
        for(Component c:in.getComponents()) {
            if(name.equals(c.getName())&&type.isInstance(c))return type.cast(c);
            if(c instanceof Container inner){T got=named(inner,name,type);if(got!=null)return got;}
        }
        return null;
    }
    private static void shoot(Window window,String name) throws Exception {
        SwingUtilities.invokeAndWait(()->{try{
            var image=new java.awt.image.BufferedImage(Math.max(1,window.getWidth()),Math.max(1,window.getHeight()),java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g=image.createGraphics();window.paint(g);g.dispose();
            javax.imageio.ImageIO.write(image,"png",SHOTS.resolve(name+".png").toFile());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private static <T> T onEdt(Callable<T> read) throws Exception {
        Object[] got={null};Exception[] failed={null};
        SwingUtilities.invokeAndWait(()->{try{got[0]=read.call();}catch(Exception e){failed[0]=e;}});
        if(failed[0]!=null)throw failed[0];
        @SuppressWarnings("unchecked") T t=(T)got[0];return t;
    }
    private static void await(Callable<Boolean> condition) throws Exception{long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);while(System.nanoTime()<until){if(condition.call())return;Thread.sleep(40);}fail("Synthetic desktop did not finish");}
}
