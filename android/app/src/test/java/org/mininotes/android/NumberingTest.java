package org.mininotes.android;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * Numbers for a list (a person using Mininotes on Parlons!, 2026-11-15: "is it possible to get sequence number
 * automatically?"): in the margin, in the words on Enter, and the date and time. Made-up words only.
 */
public class NumberingTest {

    @Test public void theMarginCountsEveryLineWithWordsAndSkipsEmptyOnes() {
        assertArrayEquals(new int[]{1,2,0,3,4},Numbering.margin("on behalf of all\nby virtue of\n\nprefer A to B\ntake credit for"));
        assertArrayEquals("nothing, nothing",new int[]{0},Numbering.margin(""));
        assertArrayEquals("spaces only are empty",new int[]{1,0,2},Numbering.margin("one\n   \ntwo"));
    }

    @Test public void aPictureLineHasNoNumber() {
        String picture=PictureLines.line(new PictureLines.Picture("beach",java.util.UUID.randomUUID().toString(),PictureLines.HALF));
        assertTrue(PictureLines.isLine(picture));
        assertArrayEquals(new int[]{1,0,2},Numbering.margin("before\n"+picture+"\nafter"));
    }

    @Test public void enterAfterANumberedLineStartsTheNextNumber() {
        assertEquals("2. ",Numbering.enter("1. Out to lunch").start);
        assertEquals("10) ",Numbering.enter("9) Out for lunch").start);
        assertEquals("its indent kept","  4. ",Numbering.enter("  3. milk").start);
        assertEquals("a Windows line end is not words","2. ",Numbering.enter("1. eggs\r").start);
        assertEquals(0,Numbering.enter("1. Out to lunch").ends);
    }

    @Test public void enterAfterAMarkedLineStartsTheSameMark() {
        assertEquals("- ",Numbering.enter("- bread").start);
        assertEquals("• ",Numbering.enter("• bread").start);
        assertEquals("* ",Numbering.enter("* bread").start);
    }

    @Test public void enterOnAnEmptyItemEndsTheList() {
        Numbering.Next done=Numbering.enter("4. ");
        assertEquals("",done.start);assertEquals("its number goes",3,done.ends);
        assertEquals(2,Numbering.enter("- ").ends);
        assertEquals(4,Numbering.enter("  - ").ends);
    }

    @Test public void anythingElseIsAnOrdinaryLine() {
        for(String line:new String[]{"","plain words","2026. A year","1.5 litres","-5 degrees","1.no space","—  dash",null}) {
            Numbering.Next next=Numbering.enter(line);
            assertEquals(String.valueOf(line),"",next.start);assertEquals(String.valueOf(line),0,next.ends);
        }
    }

    @Test public void theDateAndTimeAsThePersonWroteIt() {
        assertEquals("2026-11-15 10:10",Numbering.stamp(java.time.ZonedDateTime.of(2026,11,15,10,10,59,0,java.time.ZoneId.of("UTC"))));
        assertEquals("2026-01-02 03:04",Numbering.stamp(java.time.ZonedDateTime.of(2026,1,2,3,4,0,0,java.time.ZoneId.of("UTC"))));
    }

    @Test public void aTabsNumbersAreItsOwnAndKeptThroughItsOtherLooks() {
        TabLooks none=TabLooks.none();
        assertFalse(none.numbers("List"));
        TabLooks on=none.withNumbers("List",true);
        assertTrue(on.numbers("List"));assertFalse("another tab has none",on.numbers("Other"));
        TabLooks sized=on.withRung("List",3).withLines("List",false);
        assertTrue("its size and lines changed, its numbers stay",sized.numbers("List"));
        assertTrue("the note's lines set for the whole note keep them",sized.noteLines().numbers("List"));
        assertTrue("and the note's size",sized.noteRung().numbers("List"));
        assertTrue("off again, nothing of its own is left",on.withNumbers("List",false).isEmpty());
    }
}
