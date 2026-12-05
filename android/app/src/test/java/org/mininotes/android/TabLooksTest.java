package org.mininotes.android;

import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

/** Each tab's own lines and size (decision 349): what a tab follows, what a new tab starts with, renamed, removed, named twice. */
public class TabLooksTest {
    private static final String TWO="=== A ===\nfirst\n=== B ===\nsecond";

    @Test public void aTabWithNothingOfItsOwnFollowsTheNote() {
        TabLooks none=TabLooks.none();
        assertTrue(none.lines("A",true));
        assertFalse(none.lines("A",false));
        assertEquals(3,none.rung("A",3));
        assertEquals(Reading.NONE,none.rung("A",Reading.NONE));
        assertEquals("an unknown rung kept by the note is the device's",Reading.NONE,none.rung("A",42));
    }

    @Test public void aTabsOwnSayWinsAndEachPartFollowsOnItsOwn() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("B",7);
        assertFalse(looks.lines("A",true));
        assertTrue("B's lines follow the note",looks.lines("B",true));
        assertEquals("A's size follows the note",2,looks.rung("A",2));
        assertEquals(7,looks.rung("B",2));
        // Same as other notes on a tab is the device's size, even where the note has one of its own.
        assertEquals(Reading.NONE,looks.withRung("B",Reading.NONE).rung("B",5));
        // Following the note again in both, the tab has no look of its own left.
        assertTrue(looks.withLines("A",null).rows().keySet().equals(java.util.Set.of("B")));
        assertTrue(looks.withLines("A",null).withRung("B",null).isEmpty());
    }

    @Test public void aFirstTabWithNoNameIsKeptAsEmpty() {
        TabLooks looks=TabLooks.none().withLines(null,false);
        assertFalse(looks.lines("",true));
        assertFalse(looks.lines(null,true));
        assertEquals(java.util.Set.of(""),looks.rows().keySet());
    }

    @Test public void aNewTabStartsAsTheOneItWasAddedFrom() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("A",8);
        TabLooks added=looks.added("A","Page 3");
        assertFalse(added.lines("Page 3",true));
        assertEquals(8,added.rung("Page 3",Reading.NONE));
        // Added from a tab that follows the note: it follows the note too.
        TabLooks plain=looks.withRung("B",1).withRung("B",null).added("B","Page 3");
        assertNull(plain.of("Page 3"));
        assertTrue(plain.lines("Page 3",true));
    }

    @Test public void aRenamedTabKeepsItsLookAndANamedFirstTabToo() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("B",4);
        TabLooks renamed=looks.carried(TabFiles.carried(TWO,"=== Ideas ===\nfirst\n=== B ===\nsecond"));
        assertFalse(renamed.lines("Ideas",true));
        assertNull("the old name keeps nothing",renamed.of("A"));
        assertEquals(4,renamed.rung("B",Reading.NONE));
        // A plain note given a second tab: its first tab is named Page 1 and keeps its look.
        TabLooks first=TabLooks.none().withLines("",false);
        String was="words",now=Sections.add(was,null);
        assertFalse(first.carried(TabFiles.carried(was,now)).lines(Sections.FIRST,true));
    }

    @Test public void twoTabsSwappingNamesSwapLooks() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("B",4);
        Map<String,String> swap=new HashMap<>();swap.put("A","B");swap.put("B","A");
        TabLooks swapped=looks.carried(swap);
        assertFalse(swapped.lines("B",true));
        assertNull(swapped.of("B").rung);
        assertEquals(4,swapped.rung("A",Reading.NONE));
        assertTrue(swapped.lines("A",true));
        // Renamed onto a name another tab had: the renamed one's look is the one kept under it.
        TabLooks onto=looks.carried(Map.of("A","B"));
        assertFalse(onto.lines("B",true));
        assertEquals(1,onto.rows().size());
    }

    @Test public void aRemovedTabsLookGoesWithIt() {
        TabLooks looks=TabLooks.none().withLines("A",false).withLines("B",false);
        TabLooks kept=looks.kept(Sections.remove(TWO,1));
        assertFalse(kept.lines("A",true));
        assertNull(kept.of("B"));
        assertSame("nothing gone, nothing changed",looks,looks.kept(TWO));
    }

    @Test public void twoTabsWithOneNameShareTheFirstOnesLook() {
        String twice="=== A ===\nfirst\n=== A ===\nsecond";
        java.util.List<Sections.Section> tabs=Sections.of(twice);
        TabLooks looks=TabLooks.none().withLines(TabFiles.keyOf(tabs,1),false);
        assertFalse(looks.lines(TabFiles.keyOf(tabs,0),true));
        assertFalse(looks.lines(TabFiles.keyOf(tabs,1),true));
        assertEquals(1,looks.kept(twice).rows().size());
    }

    @Test public void theWholeNoteSetFromHomeIsWhatEveryTabFollowsAgain() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("A",6).withLines("B",true);
        TabLooks lines=looks.noteLines();
        assertTrue(lines.lines("A",true));assertFalse(lines.lines("A",false));
        assertEquals("their sizes stay their own",6,lines.rung("A",Reading.NONE));
        assertNull(lines.of("B"));
        TabLooks rungs=looks.noteRung();
        assertEquals(2,rungs.rung("A",2));
        assertFalse("their lines stay their own",rungs.lines("A",true));
        assertTrue(looks.noteLines().noteRung().isEmpty());
    }

    @Test public void aNoteOfOneTabIsChangedWhole() {
        assertTrue(TabLooks.wholeNote("just words"));
        assertTrue(TabLooks.wholeNote(""));
        assertTrue("one tab with a name is still one tab",TabLooks.wholeNote("=== Ideas ===\nwords"));
        assertFalse(TabLooks.wholeNote(TWO));
    }

    @Test public void whatTheNotebookKeepsIsReadBackTheSame() {
        TabLooks looks=TabLooks.none().withLines("A",false).withRung("B",Reading.NONE);
        assertEquals(looks,TabLooks.from(looks.rows()));
        Map<String,TabLooks.Look> rows=new HashMap<>();rows.put("C",new TabLooks.Look(null,null));rows.put("D",new TabLooks.Look(null,99));
        TabLooks read=TabLooks.from(rows);
        assertNull("a row saying nothing is no look",read.of("C"));
        assertEquals("an unknown rung read back is the device's",Reading.NONE,read.rung("D",3));
        assertSame(TabLooks.none(),TabLooks.from(null));
    }
}
