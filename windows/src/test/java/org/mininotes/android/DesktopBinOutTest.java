package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.awt.Point;
import java.awt.event.*;
import java.nio.file.*;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.swing.*;

/**
 * Out of the bin, on the PC. A thing carried out of the bin's card is put back where it is let go: on a folder, into it; in
 * an empty cell of Home, there (decision 369). Put back from its menu, a small window says where it is back, with its name
 * as a link that opens it (decision 370). Synthetic notebook; pictures saved beside the gallery's.
 */
public class DesktopBinOutTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final Path SHOTS=Path.of("build","verification","gallery");
    private Desktop pad;private NoteStore store;private String kitchen,ideas,bills;

    @Before public void start() throws Exception {
        Files.createDirectories(SHOTS);
        Path folder=temp.newFolder("pad").toPath();
        SwingUtilities.invokeAndWait(()->{try{pad=new Desktop(folder,true);pad.show();}catch(Exception e){throw new RuntimeException(e);}});
        await(()->pad.page.isEditable()&&pad.store.latest()!=null);settle();
        store=pad.store;
        kitchen=store.addCollection("Kitchen").id;
        note(Things.HOME,"Shopping");ideas=note(Things.HOME,"Ideas").id;bills=note(kitchen,"Bills").id;
        store.putAway(NoteStore.Branch.Kind.PAGE,ideas,true,true);store.putAway(NoteStore.Branch.Kind.PAGE,bills,true,true);
        SwingUtilities.invokeAndWait(()->{pad.goHome();pad.refresh();});settle();
    }
    @After public void close() throws Exception {
        SwingUtilities.invokeAndWait(()->{for(Window w:Window.getWindows())if(w!=pad.frame&&w.isDisplayable())w.dispose();});
        if(pad!=null&&pad.frame.isDisplayable()){SwingUtilities.invokeAndWait(()->pad.shutdown(false));await(()->!pad.frame.isDisplayable());}
    }

    @Test public void carriedOutOfTheBinItIsPutBackWhereItIsLetGo() throws Exception {
        DesktopHome.Icons home=pad.home.grid;
        assertEquals(2,onEdt(()->store.awayCount(true)).intValue());
        openBin();
        DesktopHome.Icons card=pad.home.folder.grid;
        // Ideas, out of the card and onto Kitchen: the card steps aside, Kitchen is ringed and said; let go, it is in Kitchen.
        SwingUtilities.invokeAndWait(()->{
            DesktopHome.Tile from=tile(card,"Ideas");
            assertEquals(DesktopHome.Where.AWAY,from.where);
            press(from);dragTo(from,pad.frame.getLayeredPane(),4,pad.frame.getLayeredPane().getHeight()/2);
            assertTrue("carried",pad.home.carry.carrying());
            DesktopHome.Tile onto=tile(home,"Kitchen");
            dragTo(from,onto,onto.getWidth()/2,onto.getHeight()/2);
            assertTrue("Kitchen ringed",onto.target);
            assertTrue(pad.status.getText(),pad.status.getText().startsWith("Let go to move it into “Kitchen”"));
        });
        Thread.sleep(200);shoot(pad.frame,"369-out-of-the-bin");
        SwingUtilities.invokeAndWait(()->{DesktopHome.Tile onto=tile(home,"Kitchen");letGo(onto,onto.getWidth()/2,onto.getHeight()/2);});
        settle();
        assertEquals("one left in the bin",1,onEdt(()->store.awayCount(true)).intValue());
        assertEquals(kitchen,onEdt(()->store.get(ideas).book));
        assertFalse(onEdt(()->store.get(ideas).deleted));

        // Bills, binned in Kitchen, out of the card into an empty cell of Home: put back there, on Home.
        SwingUtilities.invokeAndWait(()->{if(pad.home.folder.isOpen())pad.home.folder.close();});settle();
        openBin();
        SwingUtilities.invokeAndWait(()->{
            DesktopHome.Tile from=tile(pad.home.folder.grid,"Bills");
            press(from);dragTo(from,pad.frame.getLayeredPane(),4,pad.frame.getLayeredPane().getHeight()/2);
            Rectangle r=home.cellBounds(2,3);
            dragTo(from,home,r.x+r.width/2,r.y+40);
            assertEquals(r,home.landing);
            assertTrue(pad.status.getText(),pad.status.getText().startsWith("Let go to move it into Home, here"));
            letGo(home,r.x+r.width/2,r.y+40);
        });
        settle();
        assertEquals("the bin is empty",0,onEdt(()->store.awayCount(true)).intValue());
        assertEquals(Things.HOME,onEdt(()->store.get(bills).book));
        SwingUtilities.invokeAndWait(()->assertEquals("in the cell it was let go in",home.cellBounds(2,3),tile(home,"Bills").getBounds()));
    }

    @Test public void letGoOverTheBinsOwnCardItStaysInTheBin() throws Exception {
        openBin();
        SwingUtilities.invokeAndWait(()->{
            DesktopHome.Icons card=pad.home.folder.grid;
            DesktopHome.Tile from=tile(card,"Ideas"),other=tile(card,"Bills");
            press(from);dragTo(from,other,other.getWidth()/2,other.getHeight()/2);
            assertFalse("nothing in the bin takes it",other.target);
            letGo(other,other.getWidth()/2,other.getHeight()/2);
        });
        settle();
        assertEquals(2,onEdt(()->store.awayCount(true)).intValue());
        assertTrue(onEdt(()->store.get(ideas).deleted));
    }

    @Test public void putBackSaysWhereItIsWithALinkThatOpensIt() throws Exception {
        openBin();
        JPopupMenu offered=onEdt(()->pad.home.menuFor(tile(pad.home.folder.grid,"Bills").thing,DesktopHome.Where.AWAY));
        SwingUtilities.invokeAndWait(()->((JMenuItem)offered.getComponent(0)).doClick());settle();
        JDialog[] box={null};
        await(()->{SwingUtilities.invokeAndWait(()->{for(Window w:Window.getWindows())if(w instanceof JDialog d&&d.isShowing()&&"putBackBox".equals(d.getName()))box[0]=d;});return box[0]!=null;});
        assertFalse(onEdt(()->store.get(bills).deleted));
        JButton link=onEdt(()->named(box[0],"putBackLink",JButton.class));
        SwingUtilities.invokeAndWait(()->{
            assertEquals("Put back",box[0].getTitle());
            assertEquals("It is back in “Kitchen”:",named(box[0],"putBackSaid",DesktopUi.Text.class).getText());
            assertEquals("Bills",link.getText());
        });
        Thread.sleep(200);shoot(box[0],"370-put-back");
        SwingUtilities.invokeAndWait(link::doClick);settle();
        await(()->onEdt(()->"Bills".equals(pad.title.getText())));
        assertFalse("the window is gone",onEdt(()->box[0].isDisplayable()));
    }

    private void openBin() throws Exception {
        NoteStore.Branch bin=onEdt(()->tile(pad.home.grid,"Bin").thing);
        SwingUtilities.invokeAndWait(()->pad.home.opened(bin,DesktopHome.Where.HOME));settle();
        assertTrue(onEdt(()->pad.home.folder.isOpen()&&pad.home.folder.inBin()));
    }
    private NoteStore.Note note(String in,String title) {
        NoteStore.Note one=new NoteStore.Note();one.book=in;one.title=title;one.body="Synthetic "+title.toLowerCase();store.save(one);return one;
    }
    private static DesktopHome.Tile tile(DesktopHome.Icons grid,String name) {
        for(DesktopHome.Tile one:grid.tiles)if(name.equals(one.thing.name))return one;
        throw new AssertionError("no icon "+name);
    }
    private void press(DesktopHome.Tile from) {
        Point start=from.getLocationOnScreen();
        pad.home.carry.press(from,new MouseEvent(from,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,
            20,20,start.x+20,start.y+20,1,false,MouseEvent.BUTTON1));
    }
    private void dragTo(DesktopHome.Tile from,Component over,int x,int y) {
        Point to=over.getLocationOnScreen();to.translate(x,y);
        pad.home.carry.drag(new MouseEvent(from,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,0,0,to.x,to.y,1,false,MouseEvent.BUTTON1));
    }
    private void letGo(Component over,int x,int y) {
        Point to=over.getLocationOnScreen();to.translate(x,y);
        pad.home.carry.release(new MouseEvent(over,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,0,0,to.x,to.y,1,false,MouseEvent.BUTTON1));
    }
    private void settle() throws Exception {
        for(int i=0;i<3;i++){pad.disk.flush(10000);SwingUtilities.invokeAndWait(()->{});}
        Thread.sleep(250);SwingUtilities.invokeAndWait(pad.frame::validate);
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
        @SuppressWarnings("unchecked") T value=(T)got[0];return value;
    }
    private static void await(Callable<Boolean> condition) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<until){if(condition.call())return;Thread.sleep(40);}fail("Desktop did not finish in time");
    }
}
