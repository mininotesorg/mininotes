package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.awt.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;

/**
 * The search bar in Settings and settings in the main search (decision 367), in the window: a word typed in the bar keeps the
 * sections that say it and puts the others away, emptied they are all back; a word no section says is said so; the main
 * search lists the section, and opening it opens Settings with that section alone.
 */
public class DesktopSettingsFindTest {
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

    @Test public void theBarKeepsTheSectionsThatAnswer() throws Exception {
        // The box waits while it is open, so it is opened from the window's own thread and looked at from here.
        SwingUtilities.invokeLater(()->DesktopSettings.open(pad));
        JDialog box=settings();
        JTextField bar=named(box,"settingsFind",JTextField.class);
        assertTrue(onEdt(()->heading(box,"Language").isVisible()&&heading(box,"Sync").isVisible()&&heading(box,"Writing colours").isVisible()));
        SwingUtilities.invokeAndWait(()->bar.setText("send changes"));
        SwingUtilities.invokeAndWait(()->{
            assertTrue("the section that says it stays",heading(box,"Sync").isVisible());
            assertFalse(heading(box,"Language").isVisible());assertFalse(heading(box,"Writing colours").isVisible());assertFalse(heading(box,"Sharing").isVisible());
            assertFalse(named(box,"settingsNone",JLabel.class).isVisible());
        });
        Thread.sleep(300);shoot(box,"367-settings-found");
        // Without capitals or accents, by a heading; then a word nothing says; then emptied.
        SwingUtilities.invokeAndWait(()->{bar.setText("SHARÍNG");assertTrue(heading(box,"Sharing").isVisible());assertFalse(heading(box,"Sync").isVisible());});
        SwingUtilities.invokeAndWait(()->{bar.setText("giraffe");assertFalse(heading(box,"Sharing").isVisible());
            assertTrue(named(box,"settingsNone",JLabel.class).isVisible());assertEquals("Nothing found for “giraffe”.",named(box,"settingsNone",JLabel.class).getText());});
        SwingUtilities.invokeAndWait(()->{bar.setText("");
            for(String one:new String[]{"Language","Security","Sync","Sharing","Window","Writing colours"})assertTrue(one,heading(box,one).isVisible());
            assertFalse(named(box,"settingsNone",JLabel.class).isVisible());});
        SwingUtilities.invokeAndWait(box::dispose);
    }

    @Test public void theMainSearchListsASectionAndOpensSettingsOnIt() throws Exception {
        SwingUtilities.invokeAndWait(()->{pad.goHome();pad.home.search.setText("sharing");});
        await(()->onEdt(()->named(pad.frame,"settingRow",DesktopHome.SettingRow.class)!=null));
        DesktopHome.SettingRow row=onEdt(()->named(pad.frame,"settingRow",DesktopHome.SettingRow.class));
        assertEquals("Sharing",row.section);
        Thread.sleep(200);shoot(pad.frame,"367-search-finds-settings");
        SwingUtilities.invokeLater(row::go);
        JDialog box=settings();
        SwingUtilities.invokeAndWait(()->{
            assertEquals("Sharing",named(box,"settingsFind",JTextField.class).getText());
            assertTrue(heading(box,"Sharing").isVisible());assertFalse(heading(box,"Language").isVisible());
            box.dispose();});
    }

    private static JDialog settings() throws Exception {
        JDialog[] got={null};
        await(()->{SwingUtilities.invokeAndWait(()->{for(Window w:Window.getWindows())if(w instanceof JDialog d&&d.isShowing()&&"Settings".equals(d.getTitle()))got[0]=d;});return got[0]!=null;});
        return got[0];
    }
    /** One of the page's own headings, by its words. */
    private static Component heading(Container in,String words) {
        for(Component c:in.getComponents()) {
            if(c instanceof DesktopUi.Text text&&text.getFont().isBold()&&words.equals(text.getText()))return c;
            if(c instanceof Container inner){Component got=heading(inner,words);if(got!=null)return got;}
        }
        return null;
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
