package org.mininotes.android;

import static org.junit.Assert.*;

import java.util.Collections;
import java.util.Set;
import org.junit.Test;

/** The phone's page with pictures in it (decision 353): sizes, lines taken, edits as typing, and which keys take a picture out. */
public class PicturePageTest {
    private static final String ID="9f1c2e4a-1b2c-4d3e-8f90-123456789abc";
    private static final String ID2="0a1b2c3d-0000-4000-8000-000000000002";
    private static final String P="![Beach](mininotes:file/"+ID+"?w=100)";
    private static final String P2="![Dog](mininotes:file/"+ID2+"?w=50)";
    private static final Set<String> SHOWN=Collections.singleton(ID);

    @Test public void aWholePictureIsAsWideAsThePaper() {
        int[] s=PicturePage.size(1000,100,4000,3000,60,10);
        assertEquals(1000,s[0]);assertEquals(750,s[1]);
        // 750 high and the spacing under it: 13 lines of 60.
        assertEquals(13,s[2]);
    }

    @Test public void aThirdAndAHalf() {
        assertEquals(330,PicturePage.size(1000,33,4000,3000,60,10)[0]);
        assertEquals(500,PicturePage.size(1000,50,4000,3000,60,10)[0]);
        // A width no line says is drawn at the nearest one.
        assertEquals(500,PicturePage.size(1000,60,4000,3000,60,10)[0]);
    }

    @Test public void aSmallPictureIsAsWideAsItself() {
        int[] s=PicturePage.size(1000,100,200,100,60,10);
        assertEquals(200,s[0]);assertEquals(100,s[1]);assertEquals(2,s[2]);
    }

    @Test public void aTallPictureIsHeldToOneAndAHalfPageWidths() {
        int[] s=PicturePage.size(1000,100,1080,2400,60,10);
        assertEquals(1500,s[1]);
        assertEquals(675,s[0]);
    }

    @Test public void aPictureNotReadYetIsFourByThreeAndTakesAtLeastALine() {
        int[] s=PicturePage.size(400,100,0,0,60,10);
        assertEquals(400,s[0]);assertEquals(300,s[1]);
        assertEquals(1,PicturePage.size(400,100,10,1,60,10)[2]);
        // Nothing measured yet: still drawn, never zero.
        int[] none=PicturePage.size(0,33,0,0,0,0);
        assertTrue(none[0]>=1&&none[1]>=1&&none[2]>=1);
    }

    @Test public void theChangeIsOnlyWhatDiffers() {
        assertArrayEquals(new int[]{2,2,2},PicturePage.change("ab","ab"));
        assertArrayEquals(new int[]{1,1,2},PicturePage.change("ab","axb"));
        assertArrayEquals(new int[]{1,2,1},PicturePage.change("axb","ab"));
        assertArrayEquals(new int[]{0,0,3},PicturePage.change("","abc"));
        assertArrayEquals(new int[]{0,3,0},PicturePage.change("abc",null));
        // Repeated letters: the stretch is never negative.
        assertArrayEquals(new int[]{2,2,3},PicturePage.change("aa","aaa"));
        // Replacing the stretch makes the one the other.
        String was="a\nb\n"+P+"\nc",now=PictureLines.remove(was,2).text;
        int[] d=PicturePage.change(was,now);
        assertEquals(now,was.substring(0,d[0])+now.substring(d[0],d[2])+was.substring(d[1]));
    }

    @Test public void backspaceAfterAShownPictureTakesItOut() {
        String text="a\n"+P+"\nb";
        int startOfB=text.indexOf("\nb")+1;
        PictureLines.Edit e=PicturePage.backspace(text,startOfB,SHOWN);
        assertNotNull(e);
        assertEquals("a\nb",e.text);
        // The same line naming a file the note does not have is words: Backspace does as usual.
        assertNull(PicturePage.backspace(text,startOfB,Collections.singleton(ID2)));
        assertNull(PicturePage.backspace(text,startOfB,Collections.emptySet()));
    }

    @Test public void backspaceInWordsDoesAsUsual() {
        String text="a\n"+P+"\nbc";
        assertNull(PicturePage.backspace(text,text.length(),SHOWN));
        assertNull(PicturePage.backspace("hello","hello".length(),SHOWN));
        assertNull(PicturePage.backspace(text,0,SHOWN));
    }

    @Test public void backspaceAtTheStartOfAPictureUnderWordsGoesToTheirEnd() {
        String text="a\n"+P;
        PictureLines.Edit e=PicturePage.backspace(text,2,SHOWN);
        assertNotNull(e);assertEquals(text,e.text);assertEquals(1,e.caret);
    }

    @Test public void backspaceUnderAPictureOfAnotherNoteOnAShownOneIsWords() {
        // The line above is a picture line the note has no file for: words, so Backspace joins as usual.
        String text=P2+"\n"+P;
        assertNull(PicturePage.backspace(text,P2.length()+1,SHOWN));
    }

    @Test public void deleteBeforeAShownPictureTakesItOut() {
        String text="a\n"+P+"\nb";
        PictureLines.Edit e=PicturePage.delete(text,1,SHOWN);
        assertNotNull(e);assertEquals("a\nb",e.text);assertEquals(1,e.caret);
        assertNull(PicturePage.delete(text,1,Collections.singleton(ID2)));
        assertNull(PicturePage.delete(text,0,SHOWN));
    }

    @Test public void deleteWorksWithWindowsLineEnds() {
        String text="a\r\n"+P+"\r\nb";
        PictureLines.Edit e=PicturePage.delete(text,1,SHOWN);
        assertNotNull(e);assertEquals("a\r\nb",e.text);
    }

    @Test public void inTextIsEveryTabsPictures() {
        String body=P+"\n=== Two ===\nwords\n"+P2+"\n"+P;
        assertEquals(new java.util.LinkedHashSet<>(java.util.List.of(ID,ID2)),PicturePage.inText(body));
        assertTrue(PicturePage.inText("no pictures").isEmpty());
        assertTrue(PicturePage.inText(null).isEmpty());
    }
}
