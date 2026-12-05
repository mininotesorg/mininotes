package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import javax.swing.text.DefaultEditorKit;

/**
 * Pictures in the writing on the PC (decision 353, docs/PICTURES.md): a picture put in where the cursor is, drawn on its own
 * line as tall as it needs, chosen with a click, made smaller and larger, moved, typed beside, taken out with Backspace, and
 * pasted on the page; a picture line whose file the note does not have stays words. A made-up notebook, offline.
 */
public class DesktopPictureLinesTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private Desktop pad;

    @Before public void start() throws Exception {
        Path folder=temp.newFolder("pad").toPath();
        SwingUtilities.invokeAndWait(()->{try{pad=new Desktop(folder,true);pad.show();}catch(Exception e){throw new RuntimeException(e);}});
        await(()->pad.page.isEditable()&&pad.store.latest()!=null);
        settle();
    }
    @After public void close() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            if(pad!=null&&pad.pictures.menuNow()!=null)pad.pictures.menuNow().setVisible(false);
            for(Window w:Window.getWindows())if(pad!=null&&w!=pad.frame&&w.isDisplayable())w.dispose();
        });
        if(pad!=null&&pad.frame.isDisplayable()){SwingUtilities.invokeAndWait(()->pad.shutdown(false));await(()->!pad.frame.isDisplayable());}
    }

    @Test public void aPictureIsPutInDrawnChosenMovedAndTakenOut() throws Exception {
        NoteStore.Note note=new NoteStore.Note();note.book=Things.HOME;note.title="Beach day";note.body="First line\nSecond line";pad.store.save(note);
        SwingUtilities.invokeAndWait(()->pad.open(note.id));settle();
        Path png=picture("Beach.png",400,200);

        // Picture here at the end of the first line: on a line of its own under it, the words after it under the picture.
        SwingUtilities.invokeAndWait(()->pad.attach(note.id,null,List.of(png),"First line".length()));
        settle();
        List<NoteStore.Held> kept=pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id);
        assertEquals(1,kept.size());
        String id=kept.get(0).id,line="![Beach](mininotes:file/"+id+"?w=100)";
        assertEquals("First line\n"+line+"\nSecond line",text());

        // Drawn as a picture once read: its own size (narrower than the page), its line as many ruled lines as it needs.
        PictureLines.Picture beach=PictureLines.parse(line);
        await(()->onEdt(()->pad.pictures.drawn(beach,1000).equals(new Dimension(400,200))));
        settle();
        assertTrue(onEdt(()->pad.page.onPicture(11)));
        int row=onEdt(()->pad.page.getFontMetrics(pad.page.getFont()).getHeight());
        int tall=onEdt(()->(int)Math.round(pad.page.modelToView2D(11+line.length()+1).getY()-pad.page.modelToView2D(11).getY()));
        assertTrue("the picture's line is as tall as the picture, in whole lines: "+tall,tall>=3*row&&tall%row==0);
        // The note's files say it is in the text.
        await(()->onEdt(()->named(pad.fileCards,"inTheText")!=null));

        // A picture line with a file the note does not have stays words.
        String other="![Other](mininotes:file/abc-123?w=50)";
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(pad.page.getDocument().getLength());pad.page.replaceSelection("\n"+other);});
        int otherAt=text().indexOf(other);
        assertFalse(onEdt(()->pad.page.onPicture(otherAt)));
        int one=onEdt(()->(int)Math.round(pad.page.modelToView2D(otherAt).getHeight()));
        assertEquals("words, one line tall",row,one);

        // A click on the picture chooses it: an outline, and its menu.
        Rectangle at=onEdt(()->pad.pictures.bounds(pad.pictures.spot(1)));
        assertNotNull(at);
        click(at.x+at.width/2,at.y+at.height/2);
        await(()->onEdt(()->pad.pictures.chosen()==1&&pad.pictures.menuNow()!=null));
        assertEquals(List.of(Say.t("Open"),Say.t("Smaller"),Say.t("Larger"),Say.t("Move up"),Say.t("Move down"),Say.t("Remove from the text")),
            onEdt(()->items(pad.pictures.menuNow())));

        // Smaller: half the page; it stays chosen, its menu under it again.
        act(()->pad.pictures.wider(pad.pictures.spot(1),false));
        assertTrue(text(),text().contains("![Beach](mininotes:file/"+id+"?w=50)"));
        await(()->onEdt(()->pad.pictures.chosen()==1&&pad.pictures.menuNow()!=null));
        // Move up: above the first line now.
        act(()->pad.pictures.move(pad.pictures.spot(1),-1));
        assertTrue(text(),text().startsWith("![Beach](mininotes:file/"+id+"?w=50)\nFirst line\n"));
        await(()->onEdt(()->pad.pictures.chosen()==0));
        // Larger: the whole page again (its own width, which is smaller).
        act(()->pad.pictures.wider(pad.pictures.spot(0),true));
        String whole="![Beach](mininotes:file/"+id+"?w=100)";
        assertTrue(text(),text().startsWith(whole+"\nFirst line\n"));
        SwingUtilities.invokeAndWait(()->{if(pad.pictures.menuNow()!=null)pad.pictures.menuNow().setVisible(false);});

        // Typed just before the picture: the words go on a line of their own above it, the cursor after them.
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(0);pad.page.replaceSelection("A");});
        assertTrue(text(),text().startsWith("A\n"+whole+"\nFirst line\n"));
        assertEquals(1,(int)onEdt(()->pad.page.getCaretPosition()));
        // Typed just after it: on a line of its own under it.
        int end=2+whole.length();
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(end);pad.page.replaceSelection("B");});
        assertTrue(text(),text().startsWith("A\n"+whole+"\nB\nFirst line\n"));
        // Backspace at the start of the line under the picture takes it out of the text; the file stays among the note's files.
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(end+1);pad.page.getActionMap().get(DefaultEditorKit.deletePrevCharAction).actionPerformed(null);});
        assertTrue(text(),text().startsWith("A\nB\nFirst line\n"));
        assertFalse(text().contains(whole));
        settle();
        assertEquals(1,pad.store.notAway(pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id)).size());
        await(()->onEdt(()->named(pad.fileCards,"inTheText")==null));

        // Copy all and Send as text say it as words.
        assertEquals("[picture: Beach]\nwords",PictureLines.plainNote(whole+"\nwords","[picture: {0}]"));
    }

    @Test public void aPicturePastedOnThePageGoesInTheWords() throws Exception {
        NoteStore.Note note=new NoteStore.Note();note.book=Things.HOME;note.title="Screens";note.body="Synthetic";pad.store.save(note);
        SwingUtilities.invokeAndWait(()->pad.open(note.id));settle();
        BufferedImage shot=new BufferedImage(120,80,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=shot.createGraphics();g.setColor(Color.ORANGE);g.fillRect(0,0,120,80);g.dispose();
        boolean[] took={false};
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(pad.page.getDocument().getLength());
            took[0]=pad.page.getTransferHandler().importData(new TransferHandler.TransferSupport(pad.page,new Clip(shot)));});
        assertTrue(took[0]);
        settle();
        List<NoteStore.Held> kept=pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id);
        assertEquals(1,kept.size());
        String words=text();
        assertTrue(words,words.startsWith("Synthetic\n![")&&words.contains("](mininotes:file/"+kept.get(0).id+"?w=100)"));
        List<PictureLines.Picture> in=PictureLines.in(words);
        assertEquals(1,in.size());
        await(()->onEdt(()->pad.page.onPicture(in.get(0).from)));
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------

    private Path picture(String name,int w,int h) throws Exception {
        BufferedImage made=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=made.createGraphics();g.setColor(new Color(70,130,180));g.fillRect(0,0,w,h);g.setColor(new Color(240,220,150));g.fillRect(0,h/2,w,h/2);g.dispose();
        Path file=temp.newFolder().toPath().resolve(name);
        assertTrue(javax.imageio.ImageIO.write(made,"png",file.toFile()));
        return file;
    }

    /** One of the chosen picture's menu lines pressed: the menu closed first, as a click on a line closes it. */
    private void act(Runnable doing) throws Exception {
        SwingUtilities.invokeAndWait(()->{JPopupMenu m=pad.pictures.menuNow();if(m!=null)m.setVisible(false);doing.run();});
        settle();
    }

    private void click(int x,int y) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            long now=System.currentTimeMillis();
            pad.page.dispatchEvent(new MouseEvent(pad.page,MouseEvent.MOUSE_PRESSED,now,MouseEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
            pad.page.dispatchEvent(new MouseEvent(pad.page,MouseEvent.MOUSE_RELEASED,now+40,0,x,y,1,false,MouseEvent.BUTTON1));
        });
        SwingUtilities.invokeAndWait(()->{});
    }

    private static List<String> items(JPopupMenu menu) {
        List<String> out=new java.util.ArrayList<>();
        for(Component c:menu.getComponents())if(c instanceof JMenuItem item)out.add(item.getText());
        return out;
    }

    private String text() throws Exception{return onEdt(()->pad.page.getText());}

    private static Component named(Container in,String name) {
        if(in==null)return null;
        for(Component c:in.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container k){Component f=named(k,name);if(f!=null)return f;}}
        return null;
    }

    /** What a clipboard would hold: a picture and nothing else. */
    private static final class Clip implements Transferable {
        private final Image picture;
        Clip(Image picture){this.picture=picture;}
        public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{DataFlavor.imageFlavor};}
        public boolean isDataFlavorSupported(DataFlavor flavor){return DataFlavor.imageFlavor.equals(flavor);}
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if(DataFlavor.imageFlavor.equals(flavor))return picture;
            throw new UnsupportedFlavorException(flavor);
        }
    }

    private void settle() throws Exception {
        for(int i=0;i<3;i++){pad.disk.flush(10000);SwingUtilities.invokeAndWait(()->{});}
        Thread.sleep(250);SwingUtilities.invokeAndWait(pad.frame::validate);
    }
    private static <T> T onEdt(Callable<T> read) throws Exception {
        Object[] got={null};Exception[] failed={null};
        SwingUtilities.invokeAndWait(()->{try{got[0]=read.call();}catch(Exception e){failed[0]=e;}});
        if(failed[0]!=null)throw failed[0];
        @SuppressWarnings("unchecked") T value=(T)got[0];return value;
    }
    private static void await(Callable<Boolean> condition) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<until){if(condition.call())return;Thread.sleep(40);}fail("Desktop did not finish in time");
    }
}
