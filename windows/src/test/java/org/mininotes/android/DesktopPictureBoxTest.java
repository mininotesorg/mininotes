package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;

/**
 * A picture in a box on the PC (decision 375; the owner, 2026-12-04: "We should also be able to past in box, images included
 * after a long press in a note" and "When a picture is in a text box, we have to make sure that the text written in the note
 * is moved around the picture"): a box whose words are a picture's line is drawn as the picture at the paper's left on its
 * row; the page's words on the lines beside it begin after it and the lines under its foot at the paper's left again; a box
 * of words on a covered row keeps clear of it; its menu makes it larger and smaller, moves it and takes it out, the file
 * staying with the note; Paste in a box keeps a copied picture with the note and puts it in a box; and a note nothing was
 * changed in is written letter for letter as it was. A made-up notebook, offline; events go to the window under test only.
 */
public class DesktopPictureBoxTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final Path SHOTS=Path.of("build","verification","gallery");
    private Desktop pad;

    @Before public void start() throws Exception {
        Files.createDirectories(SHOTS);
        Path folder=temp.newFolder("pad").toPath();
        SwingUtilities.invokeAndWait(()->{try{pad=new Desktop(folder,true);pad.show();pad.frame.setSize(1100,760);}catch(Exception e){throw new RuntimeException(e);}});
        await(()->pad.page.isEditable()&&pad.store.latest()!=null);settle();
    }
    @After public void close() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            if(pad!=null&&pad.blank.menuNow()!=null)pad.blank.menuNow().setVisible(false);
            for(Window w:Window.getWindows())if(pad!=null&&w!=pad.frame&&w.isDisplayable())w.dispose();
        });
        if(pad!=null&&pad.frame.isDisplayable()){SwingUtilities.invokeAndWait(()->pad.shutdown(false));await(()->!pad.frame.isDisplayable());}
    }

    @Test public void aPictureBoxIsDrawnAtTheLeftAndTheWordsGoRoundIt() throws Exception {
        StringBuilder words=new StringBuilder("Harbour notes");
        for(int i=2;i<=18;i++)words.append("\nLine ").append(i).append(" of the made-up list");
        String page=words.toString();
        NoteStore.Note note=note("Harbour",page);
        String id=keep(note,page,picture("Beach.png",400,200));
        // The picture in a box on the second line, half the page wide, and a box of words kept on a row it covers.
        String boxLine="⌖ 1 0 ![Beach](mininotes:file/"+id+"?w=50)",body=page+"\n"+boxLine+"\n⌖ 3 10 beside";
        rewrite(note,body);
        NoteStore.Note was=pad.store.get(note.id);
        open(note.id,page);
        await(()->onEdt(()->pad.blank.pictures().equals(List.of(0))&&pad.pictures.natural(id)!=null));settle();

        assertEquals("the page never shows a box line",page,text());
        Rectangle at=onEdt(()->pad.blank.pictureBounds(0));
        assertNotNull(at);
        int left=onEdt(()->pad.page.getInsets().left),h=onEdt(()->pad.page.getFontMetrics(pad.page.getFont()).getHeight());
        int paper=onEdt(()->pad.page.getWidth()-pad.page.getInsets().left-pad.page.getInsets().right);
        int[] size=PicturePage.size(paper,PictureLines.HALF,400,200,h,0);
        assertEquals("at the paper's left",left,at.x);
        assertEquals("on its row: the second line's top",(int)onEdt(()->lineStart(1).y),at.y);
        assertEquals("half the page wide, or as wide as the picture",size[0],at.width);assertEquals("in proportion",size[1],at.height);
        Component shown=onEdt(()->named(pad.page,"pictureBox"));
        assertNotNull("drawn by its own component, not a field",shown);assertEquals(at,onEdt(shown::getBounds));
        assertFalse("its words are not shown as words",onEdt(()->pad.blank.fields().get(0).isVisible()));

        // The words: the first line, above the picture, at the paper's left; each line whose top is above the picture's foot
        // after it; each under its foot at the paper's left again.
        int x0=onEdt(()->lineStart(0).x),foot=at.y+at.height,right=at.x+at.width,beside=0,under=0;
        for(int line=1;line<18;line++) {
            int index=line;Rectangle start=onEdt(()->lineStart(index));
            if(start.y<foot){beside++;assertTrue("line "+line+" begins after the picture: "+start.x+" against "+right,start.x>=right);}
            else{under++;assertEquals("line "+line+" under the picture begins at the paper's left",x0,start.x);}
            assertEquals("still on the ruled lines",0,(start.y-onEdt(()->lineStart(0).y))%h);
        }
        assertTrue("some lines are beside the picture: "+beside,beside>=2);assertTrue("and some under it: "+under,under>=1);
        // A click on words beside the picture lands on those words, and the caret is drawn where they are.
        Rectangle third=onEdt(()->lineStart(2));
        int clicked=onEdt(()->pad.page.viewToModel2D(new Point(third.x+1,third.y+h/2)));
        assertEquals("the click finds the line's first letter",(int)onEdt(()->pad.page.getDocument().getDefaultRootElement().getElement(2).getStartOffset()),clicked);

        // The box of words on a covered row begins after the picture, on its line.
        JTextComponent box=onEdt(()->pad.blank.fields().get(1));
        assertEquals("beside",onEdt(box::getText));assertTrue(onEdt(box::isVisible));
        assertTrue("clear of the picture: "+onEdt(box::getX)+" against "+right,onEdt(box::getX)>=right);
        assertEquals("on the fourth line's row",(int)onEdt(()->lineStart(3).y),(int)onEdt(box::getY));
        shoot("375-picture-in-a-box");

        // Nothing changed: the note is as it was, letter for letter, and is not written again.
        SwingUtilities.invokeAndWait(pad::goHome);settle();
        NoteStore.Note now=pad.store.get(note.id);
        assertEquals(body,now.body);assertEquals("not written again",was.revision,now.revision);
        assertEquals("the picture in a box is in the text",java.util.Set.of(id),PicturePage.inText(now.body));
    }

    @Test public void aLongParagraphGoesBesideThePictureThenUnderIt() throws Exception {
        StringBuilder words=new StringBuilder();
        for(int i=0;i<260;i++)words.append(i==0?"":" ").append("pebble");
        String page=words.toString();
        NoteStore.Note note=note("Shore",page);
        String id=keep(note,page,picture("Shell.png",300,300));
        rewrite(note,page+"\n⌖ 0 0 ![Shell](mininotes:file/"+id+"?w=33)");
        open(note.id,page);
        await(()->onEdt(()->pad.blank.pictures().equals(List.of(0))&&pad.pictures.natural(id)!=null));settle();
        Rectangle at=onEdt(()->pad.blank.pictureBounds(0));
        int foot=at.y+at.height,right=at.x+at.width;
        Rectangle first=onEdt(()->lineStart(0));
        assertEquals("the picture on the paragraph's first row",first.y,at.y);
        assertTrue("which begins after it",first.x>=right);
        // Row by row down the paragraph: beside the picture after it, under its foot from the paper's left.
        int length=page.length(),besideRows=0,underRows=0,textLeft=-1;
        for(int offset=0;offset<length;) {
            int from=offset;
            int start=onEdt(()->javax.swing.text.Utilities.getRowStart(pad.page,from)),end=onEdt(()->javax.swing.text.Utilities.getRowEnd(pad.page,from));
            Rectangle row=onEdt(()->pad.page.modelToView2D(start).getBounds());
            if(row.y<foot){besideRows++;assertTrue("a row beside the picture begins after it",row.x>=right);}
            else{underRows++;if(textLeft<0)textLeft=row.x;assertEquals("a row under the picture begins at the paper's left",textLeft,row.x);assertTrue(row.x<right);}
            offset=Math.max(end+1,from+1);
        }
        assertTrue("rows beside: "+besideRows,besideRows>=2);assertTrue("rows under: "+underRows,underRows>=2);
        assertEquals("as many rows beside it as reach its foot",Boxes.beside(at.y,foot,first.height),besideRows);
    }

    @Test public void theMenuMakesItLargerSmallerMovesItAndTakesItOut() throws Exception {
        String page="One\nTwo\nThree\nFour";
        NoteStore.Note note=note("Menu",page);
        String id=keep(note,page,picture("Boat.png",400,200));
        String link="![Boat](mininotes:file/"+id;
        rewrite(note,page+"\n⌖ 1 0 "+link+"?w=33)");
        open(note.id,page);
        await(()->onEdt(()->pad.blank.pictures().equals(List.of(0))&&pad.pictures.natural(id)!=null));settle();

        // A click on the picture opens its menu: a third wide, it can be made larger; on the second row, moved either way.
        Component shown=onEdt(()->named(pad.page,"pictureBox"));
        SwingUtilities.invokeAndWait(()->{
            long t=System.currentTimeMillis();
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_PRESSED,t,InputEvent.BUTTON1_DOWN_MASK,5,5,1,false,MouseEvent.BUTTON1));
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_RELEASED,t+40,0,5,5,1,false,MouseEvent.BUTTON1));
        });
        await(()->onEdt(()->pad.blank.menuNow()!=null));
        assertEquals(List.of(Say.t("Open"),Say.t("Larger"),Say.t("Move up"),Say.t("Move down"),Say.t("Remove from the text")),onEdt(()->items(pad.blank.menuNow())));
        for(Component line:onEdt(()->pad.blank.menuNow().getComponents()))if(line instanceof JMenuItem item)assertNotNull("every line wears its symbol: "+item.getText(),item.getIcon());
        int wide=onEdt(()->pad.blank.pictureBounds(0).width);

        // Larger: half the page, said in the tab's words.
        act(()->pad.blank.resize(0,true));
        await(()->pad.store.get(note.id).body.equals(page+"\n⌖ 1 0 "+link+"?w=50)"));
        assertTrue("drawn wider",onEdt(()->pad.blank.pictureBounds(0).width)>wide);
        assertEquals("the page's own words are not touched",page,text());
        String body=pad.store.get(note.id).body;
        assertEquals("who wrote what is as long as the words",body.length(),pad.store.writersOf(note.id,body).length());
        SwingUtilities.invokeAndWait(()->pad.blank.choose(0));
        assertEquals(List.of(Say.t("Open"),Say.t("Smaller"),Say.t("Move up"),Say.t("Move down"),Say.t("Remove from the text")),onEdt(()->items(pad.blank.menuNow())));
        // Smaller: a third again.
        act(()->pad.blank.resize(0,false));
        await(()->pad.store.get(note.id).body.equals(page+"\n⌖ 1 0 "+link+"?w=33)"));
        assertEquals(wide,(int)onEdt(()->pad.blank.pictureBounds(0).width));

        // Move down: the next row; the words beside it follow.
        act(()->pad.blank.move(0,1));
        await(()->pad.store.get(note.id).body.equals(page+"\n⌖ 2 0 "+link+"?w=33)"));
        assertEquals("on the third line now",(int)onEdt(()->lineStart(2).y),(int)onEdt(()->pad.blank.pictureBounds(0).y));
        assertEquals("the second line has the whole paper again",(int)onEdt(()->lineStart(0).x),(int)onEdt(()->lineStart(1).x));
        assertTrue("the third begins after the picture",onEdt(()->lineStart(2).x)>=onEdt(()->pad.blank.pictureBounds(0).x+pad.blank.pictureBounds(0).width));
        // Move up twice: the first row, where there is no Move up.
        act(()->pad.blank.move(0,-1));act(()->pad.blank.move(0,-1));
        await(()->pad.store.get(note.id).body.equals(page+"\n⌖ 0 0 "+link+"?w=33)"));
        SwingUtilities.invokeAndWait(()->pad.blank.choose(0));
        assertEquals(List.of(Say.t("Open"),Say.t("Larger"),Say.t("Move down"),Say.t("Remove from the text")),onEdt(()->items(pad.blank.menuNow())));

        // On a note only read, Open alone.
        act(()->pad.page.setEditable(false));
        SwingUtilities.invokeAndWait(()->pad.blank.choose(0));
        assertEquals(List.of(Say.t("Open")),onEdt(()->items(pad.blank.menuNow())));
        act(()->pad.blank.remove(0));
        assertEquals("nothing is taken out of a note only read",List.of(0),onEdt(()->pad.blank.pictures()));
        act(()->pad.page.setEditable(true));

        // Remove from the text: the box line goes, every line begins at the paper's left, and the file stays with the note.
        act(()->pad.blank.remove(0));
        await(()->pad.store.get(note.id).body.equals(page));
        assertEquals(List.of(),onEdt(()->pad.blank.pictures()));
        assertNull(onEdt(()->named(pad.page,"pictureBox")));
        int x0=onEdt(()->lineStart(3).x);
        for(int line=0;line<3;line++){int index=line;assertEquals(x0,(int)onEdt(()->lineStart(index).x));}
        assertEquals(1,pad.store.notAway(pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id)).size());
    }

    @Test public void pasteInABoxKeepsACopiedPictureAndPutsItInABox() throws Exception {
        String page="First line\nSecond\nThird";
        NoteStore.Note note=note("Pasted",page);
        open(note.id,page);
        // Picture files copied: kept with the note, in a box on the row clicked, a third of the page wide.
        Path png=picture("Pier.png",360,240);
        Point at=beside(1);
        SwingUtilities.invokeAndWait(()->pad.blank.pasteAt(at,List.of(png),null));
        await(()->pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id).size()==1);
        String id=pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id).get(0).id;
        String wanted=page+"\n⌖ 1 0 ![Pier](mininotes:file/"+id+"?w=33)";
        await(()->wanted.equals(pad.store.get(note.id).body));
        assertEquals("the page's words are as they were",page,text());
        await(()->onEdt(()->pad.blank.pictures().equals(List.of(0))&&pad.pictures.natural(id)!=null));settle();
        Rectangle drawn=onEdt(()->pad.blank.pictureBounds(0));
        assertEquals((int)onEdt(()->pad.page.getInsets().left),drawn.x);assertEquals((int)onEdt(()->lineStart(1).y),drawn.y);
        assertTrue("the second line begins after it",onEdt(()->lineStart(1).x)>=drawn.x+drawn.width);
        assertEquals("who wrote what is as long as the words",wanted.length(),pad.store.writersOf(note.id,wanted).length());

        // A picture copied, with no words to it: kept as a pasted picture is, and in a box under the first.
        BufferedImage shot=new BufferedImage(120,80,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=shot.createGraphics();g.setColor(Color.ORANGE);g.fillRect(0,0,120,80);g.dispose();
        Point lower=onEdt(()->{Rectangle end=pad.page.modelToView2D(pad.page.getDocument().getLength()).getBounds();return new Point(pad.page.getWidth()/2,end.y+end.height*12);});
        assertTrue("empty paper under the writing",onEdt(()->pad.blank.blankAt(lower)));
        SwingUtilities.invokeAndWait(()->pad.blank.pasteAt(lower,List.of(),shot));
        await(()->pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id).size()==2);
        await(()->Boxes.of(pad.store.get(note.id).body).boxes.size()==2);
        Boxes.Tab tab=Boxes.of(pad.store.get(note.id).body);
        assertEquals(page,tab.page);
        PictureLines.Picture second=Boxes.pictureOf(tab.boxes.get(1));
        assertNotNull("a picture's line in the box",second);assertEquals(PictureLines.THIRD,second.width);assertEquals(0,tab.boxes.get(1).percent);
        assertTrue("under the writing",tab.boxes.get(1).row>=3);
        await(()->onEdt(()->pad.blank.pictures().equals(List.of(0,1))));settle();
        // The page can be scrolled as far as the lower picture reaches.
        Rectangle low=onEdt(()->pad.blank.pictureBounds(1));
        assertTrue("the page is as tall as its lowest picture",onEdt(()->pad.page.getPreferredSize().height)>=low.y+low.height);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------

    private NoteStore.Note note(String title,String body) throws Exception {
        NoteStore.Note note=new NoteStore.Note();note.book=Things.HOME;note.title=title;note.body=body;pad.store.save(note);
        return note;
    }
    private void open(String id,String page) throws Exception {
        SwingUtilities.invokeAndWait(()->pad.open(id));await(()->onEdt(()->pad.page.getText().equals(page)&&pad.page.isEditable()));settle();
    }
    /** A made-up picture kept with a note, among its files only; its file's id. The note is left closed, on Home. */
    private String keep(NoteStore.Note note,String page,Path png) throws Exception {
        open(note.id,page);
        SwingUtilities.invokeAndWait(()->pad.attach(note.id,null,List.of(png)));
        await(()->pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id).size()==1);settle();
        SwingUtilities.invokeAndWait(pad::goHome);settle();
        return pad.store.filesOf(NoteStore.Branch.Kind.PAGE,note.id).get(0).id;
    }
    /** The note's words as another Mininotes would have written them, while it is closed. */
    private void rewrite(NoteStore.Note note,String body) throws Exception {
        NoteStore.Note now=pad.store.get(note.id);now.body=body;pad.store.save(now);
        assertEquals(body,pad.store.get(note.id).body);
    }
    /** Where a line of the page begins, as it is drawn. Called on the event thread. */
    private Rectangle lineStart(int line) throws Exception {
        Element e=pad.page.getDocument().getDefaultRootElement().getElement(line);
        return pad.page.modelToView2D(e.getStartOffset()).getBounds();
    }
    /** A point well to the right of the words of one line of the page. */
    private Point beside(int line) throws Exception {
        return onEdt(()->{
            Element e=pad.page.getDocument().getDefaultRootElement().getElement(line);
            Rectangle end=pad.page.modelToView2D(e.getEndOffset()-1).getBounds();
            int x=pad.page.getInsets().left+(pad.page.getWidth()-pad.page.getInsets().left-pad.page.getInsets().right)/2;
            assertTrue("the words end before the middle",end.x+40<x);
            return new Point(x,end.y+end.height/2);
        });
    }
    private Path picture(String name,int w,int h) throws Exception {
        BufferedImage made=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=made.createGraphics();g.setColor(new Color(70,130,180));g.fillRect(0,0,w,h);g.setColor(new Color(240,220,150));g.fillRect(0,h/2,w,h/2);g.dispose();
        Path file=temp.newFolder().toPath().resolve(name);
        assertTrue(javax.imageio.ImageIO.write(made,"png",file.toFile()));
        return file;
    }
    /** One of the picture's menu lines pressed: the menu closed first, as a click on a line closes it. */
    private void act(Runnable doing) throws Exception {
        SwingUtilities.invokeAndWait(()->{JPopupMenu m=pad.blank.menuNow();if(m!=null)m.setVisible(false);doing.run();});
        settle();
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
    private void shoot(String name) throws Exception {
        SwingUtilities.invokeAndWait(()->{try{
            BufferedImage image=new BufferedImage(Math.max(1,pad.frame.getWidth()),Math.max(1,pad.frame.getHeight()),BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();pad.frame.paint(g);g.dispose();
            javax.imageio.ImageIO.write(image,"png",SHOTS.resolve(name+".png").toFile());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private void settle() throws Exception {
        for(int i=0;i<3;i++){pad.disk.flush(10000);SwingUtilities.invokeAndWait(()->{});Thread.sleep(150);}
        SwingUtilities.invokeAndWait(pad.frame::validate);SwingUtilities.invokeAndWait(()->{});
    }
    private static <T> T onEdt(Callable<T> read) throws Exception {
        Object[] got={null};Throwable[] failed={null};
        SwingUtilities.invokeAndWait(()->{try{got[0]=read.call();}catch(Throwable e){failed[0]=e;}});
        if(failed[0] instanceof Error error)throw error;
        if(failed[0] instanceof Exception problem)throw problem;
        @SuppressWarnings("unchecked") T value=(T)got[0];return value;
    }
    private static void await(Callable<Boolean> condition) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
        while(System.nanoTime()<until){if(condition.call())return;Thread.sleep(40);}fail("Synthetic desktop did not finish");
    }
}
