package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.awt.Point;
import java.awt.event.*;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.text.JTextComponent;

/**
 * The blank sheet on the PC (decision 352, docs/SHEET.md): Write in a box or Paste in a box, from a right-click on empty paper,
 * makes a box (a plain click never does, the owner, 2026-12-01), kept as a
 * {@code ⌖ row % words} line after the tab's words; the page never shows box lines; an empty box is not kept; lines written
 * above a box move it; a read only note shows boxes and refuses them; a note with no box is written byte for byte as before.
 * Synthetic notebook; events go to the window under test only.
 */
public class DesktopSheetTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private Desktop pad;

    @Before public void start() throws Exception {
        Path folder=temp.newFolder("pad").toPath();
        SwingUtilities.invokeAndWait(()->{try{pad=new Desktop(folder,true);pad.show();pad.frame.setSize(1100,760);}catch(Exception e){throw new RuntimeException(e);}});
        await(()->pad.page.isEditable()&&pad.store.latest()!=null);settle();
    }
    @After public void close() throws Exception {if(pad!=null&&pad.frame.isDisplayable()){SwingUtilities.invokeAndWait(()->pad.shutdown(false));await(()->!pad.frame.isDisplayable());}}

    private NoteStore.Note opened(String body,String page) throws Exception {
        NoteStore.Note note=new NoteStore.Note();note.book=Things.HOME;note.title="Sheet";note.body=body;pad.store.save(note);
        open(note.id,page);
        return note;
    }
    private void open(String id,String page) throws Exception {
        SwingUtilities.invokeAndWait(()->pad.open(id));await(()->pad.page.getText().equals(page)&&pad.page.isEditable());settle();
    }
    private List<JTextComponent> boxes() throws Exception {Object[] got={null};SwingUtilities.invokeAndWait(()->got[0]=pad.blank.fields());@SuppressWarnings("unchecked") List<JTextComponent> out=(List<JTextComponent>)got[0];return out;}

    /** A press and release on the page at a point. */
    private void click(int x,int y) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            long t=System.currentTimeMillis();
            pad.page.dispatchEvent(new MouseEvent(pad.page,MouseEvent.MOUSE_PRESSED,t,InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
            pad.page.dispatchEvent(new MouseEvent(pad.page,MouseEvent.MOUSE_RELEASED,t+60,0,x,y,1,false,MouseEvent.BUTTON1));
            pad.page.dispatchEvent(new MouseEvent(pad.page,MouseEvent.MOUSE_CLICKED,t+60,0,x,y,1,false,MouseEvent.BUTTON1));
        });
    }
    /** A point well to the right of the words of one line of the page. */
    private Point beside(int line) throws Exception {
        int[] at=new int[2];
        SwingUtilities.invokeAndWait(()->{try{
            javax.swing.text.Element e=pad.page.getDocument().getDefaultRootElement().getElement(line);
            Rectangle end=pad.page.modelToView2D(e.getEndOffset()-1).getBounds();
            at[0]=pad.page.getInsets().left+(pad.page.getWidth()-pad.page.getInsets().left-pad.page.getInsets().right)/2;
            assertTrue("the words end before the middle",end.x+40<at[0]);
            at[1]=end.y+end.height/2;
        }catch(Exception e){throw new RuntimeException(e);}});
        return new Point(at[0],at[1]);
    }
    /** A click well to the right of the words of one line of the page. */
    private void clickBeside(int line) throws Exception {Point at=beside(line);click(at.x,at.y);}
    /** Write in a box, chosen from the right-click menu there. */
    private void writeBeside(int line) throws Exception {Point at=beside(line);SwingUtilities.invokeAndWait(()->pad.blank.writeAt(at));}
    private void type(JTextComponent field,String words) throws Exception {
        SwingUtilities.invokeAndWait(()->{for(char c:words.toCharArray())
            field.dispatchEvent(new KeyEvent(field,KeyEvent.KEY_TYPED,System.currentTimeMillis(),0,KeyEvent.VK_UNDEFINED,c));});
    }

    @Test public void aNoteWithNoBoxIsWrittenAsBefore() throws Exception {
        // Odd shapes the box reader must leave alone: Windows line ends, a ⌖ that is not a box, an empty tab.
        String body="One\r\n⌖ 3 60\n⌖ hello\n=== B ===\n";
        NoteStore.Note note=opened(body,"One\r\n⌖ 3 60\n⌖ hello");
        NoteStore.Note was=pad.store.get(note.id);
        SwingUtilities.invokeAndWait(pad::goHome);settle();
        NoteStore.Note now=pad.store.get(note.id);
        assertEquals(body,now.body);assertEquals("not written again",was.revision,now.revision);
        // Written in: only the letter typed changes.
        open(note.id,"One\r\n⌖ 3 60\n⌖ hello");
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(3);pad.page.replaceSelection("!");});
        String wanted="One!\r\n⌖ 3 60\n⌖ hello\n=== B ===\n";
        await(()->wanted.equals(pad.store.get(note.id).body));
        assertEquals(wanted.length(),pad.store.writersOf(note.id,wanted).length());
    }

    @Test public void writeInABoxAndTypingMakesABox() throws Exception {
        NoteStore.Note note=opened("First line\nSecond","First line\nSecond");
        writeBeside(0);
        await(()->boxes().size()==1);
        assertEquals("nothing is written before anything is typed","First line\nSecond",pad.store.get(note.id).body);
        type(boxes().get(0),"Budget");
        await(()->pad.store.get(note.id).body.startsWith("First line\nSecond\n⌖ 0 "));
        String body=pad.store.get(note.id).body;
        Boxes.Tab tab=Boxes.of(body);
        assertEquals("First line\nSecond",tab.page);
        assertEquals(1,tab.boxes.size());assertEquals("Budget",tab.boxes.get(0).words);assertEquals(0,tab.boxes.get(0).row);
        assertTrue("about the middle ("+tab.boxes.get(0).percent+")",tab.boxes.get(0).percent>=40&&tab.boxes.get(0).percent<=60);
        assertEquals("the page never shows a box line","First line\nSecond",pad.page.getText());
        assertEquals("who wrote what is as long as the words",body.length(),pad.store.writersOf(note.id,body).length());
        // Opened again: the box is there, beside the first line.
        SwingUtilities.invokeAndWait(pad::goHome);settle();
        open(note.id,"First line\nSecond");
        await(()->boxes().size()==1);
        assertEquals("Budget",boxes().get(0).getText());
        int[] y=new int[2];
        SwingUtilities.invokeAndWait(()->{try{y[0]=pad.blank.fields().get(0).getY();y[1]=pad.page.modelToView2D(0).getBounds().y;}catch(Exception e){throw new RuntimeException(e);}});
        assertEquals("on the first line's row",y[1],y[0]);
    }

    @Test public void aClickBesideTheWordsMakesNoBoxAndTypingGoesOnTheLine() throws Exception {
        // The owner, 2026-12-01: "Even when we input text, it seem if we are not at the line first position, it put it in a box".
        NoteStore.Note note=opened("First line\nSecond","First line\nSecond");
        clickBeside(0);settle();
        assertEquals("no box",0,boxes().size());
        assertEquals("the cursor at the end of the line clicked beside","First line".length(),pad.page.getCaretPosition());
        SwingUtilities.invokeAndWait(()->pad.page.replaceSelection("!"));
        await(()->"First line!\nSecond".equals(pad.store.get(note.id).body));
    }

    @Test public void pasteInABoxPutsTheClipboardOnOneLineInABox() throws Exception {
        NoteStore.Note note=opened("First line\nSecond","First line\nSecond");
        Point at=beside(0);SwingUtilities.invokeAndWait(()->pad.blank.pasteAt(at,"Pasted\nwords"));
        await(()->boxes().size()==1);
        await(()->Boxes.of(pad.store.get(note.id).body).boxes.size()==1);
        Boxes.Tab tab=Boxes.of(pad.store.get(note.id).body);
        assertEquals("First line\nSecond",tab.page);assertEquals("Pasted words",tab.boxes.get(0).words);assertEquals(0,tab.boxes.get(0).row);
    }

    @Test public void anEmptyBoxIsNotKept() throws Exception {
        NoteStore.Note note=opened("Words here","Words here");
        NoteStore.Note was=pad.store.get(note.id);
        writeBeside(0);
        await(()->boxes().size()==1);
        SwingUtilities.invokeAndWait(pad::goHome);settle();
        NoteStore.Note now=pad.store.get(note.id);
        assertEquals("Words here",now.body);assertEquals(was.revision,now.revision);
    }

    @Test public void linesWrittenAboveMoveTheBox() throws Exception {
        NoteStore.Note note=opened("a\nb\n⌖ 1 50 box","a\nb");
        await(()->boxes().size()==1);
        SwingUtilities.invokeAndWait(()->{pad.page.setCaretPosition(0);pad.page.replaceSelection("new\n");});
        await(()->"new\na\nb\n⌖ 2 50 box".equals(pad.store.get(note.id).body));
        // Written in, the box's words go with it.
        type(boxes().get(0)," more");
        await(()->"new\na\nb\n⌖ 2 50 box more".equals(pad.store.get(note.id).body));
    }

    @Test public void aBoxInATabTravelsWithItsTab() throws Exception {
        NoteStore.Note note=opened("=== A ===\nfirst\n⌖ 0 50 here\n=== B ===\nsecond","first");
        await(()->boxes().size()==1);
        SwingUtilities.invokeAndWait(()->pad.switchTab(1));settle();
        assertEquals("second",pad.page.getText());assertEquals(0,boxes().size());
        SwingUtilities.invokeAndWait(()->pad.switchTab(0));settle();
        assertEquals("first",pad.page.getText());assertEquals(1,boxes().size());
        assertEquals("=== A ===\nfirst\n⌖ 0 50 here\n=== B ===\nsecond",pad.store.get(note.id).body);
    }

    @Test public void findGoesIntoABox() throws Exception {
        opened("Groceries\n⌖ 3 60 Budget: 40","Groceries");
        await(()->boxes().size()==1);
        SwingUtilities.invokeAndWait(pad::findInNote);SwingUtilities.invokeAndWait(()->pad.findBar.typeForTest("budget"));settle();
        assertEquals(1,pad.findBar.found());
        assertEquals("Budget",boxes().get(0).getSelectedText());
        SwingUtilities.invokeAndWait(()->pad.findBar.typeForTest("60"));settle();
        assertEquals("the row and percent are not words",0,pad.findBar.found());
    }

    @Test public void aReadOnlyNoteShowsBoxesAndRefusesThem() throws Exception {
        NoteStore.Note note=opened("Read\n⌖ 0 50 shown","Read");
        await(()->boxes().size()==1);
        SwingUtilities.invokeAndWait(()->pad.page.setEditable(false));settle();
        assertFalse("not written in",boxes().get(0).isEditable());
        assertEquals("shown",boxes().get(0).getText());
        boolean[] blank={true};
        SwingUtilities.invokeAndWait(()->blank[0]=pad.blank.blankAt(new Point(pad.page.getWidth()/2,pad.page.getInsets().top+5)));
        assertFalse("no new box",blank[0]);
        clickBeside(0);settle();
        assertEquals(1,boxes().size());
        assertEquals("Read\n⌖ 0 50 shown",pad.store.get(note.id).body);
    }

    private void settle() throws Exception{for(int n=0;n<3;n++){pad.disk.flush(10000);SwingUtilities.invokeAndWait(()->{});Thread.sleep(150);}}
    private static void await(Callable<Boolean> condition) throws Exception{long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);while(System.nanoTime()<until){if(condition.call())return;Thread.sleep(40);}fail("Synthetic desktop did not finish");}
}
