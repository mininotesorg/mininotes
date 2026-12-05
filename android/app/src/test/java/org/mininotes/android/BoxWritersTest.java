package org.mininotes.android;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Writers with boxes on the page (decision 352): parted with the tab's words, put back as long as the text, rows kept at the end. */
public class BoxWritersTest {
    private static Boxes.Box box(int row,int pct,String words){return new Boxes.Box(row,pct,words);}

    /** One writer per letter, by a letter each: "a" for 'a' runs, as written. */
    private static Writers by(String who) {
        Writers out=Writers.none();
        for(int i=0;i<who.length();i++)out=Writers.join(out,Writers.of(String.valueOf(who.charAt(i)),1));
        return out;
    }
    private static String spell(Writers w) {
        StringBuilder out=new StringBuilder();
        for(int r=0;r<w.count();r++)for(int i=0;i<w.lengthOf(r);i++)out.append(w.writerOf(r).isEmpty()?"?":w.writerOf(r).substring(0,1));
        return out.toString();
    }

    @Test public void anOrdinaryTabKeepsItsWritersAsTheyAre() {
        String text="hello\nworld";Writers w=by("aaaaaabbbbb");
        BoxWriters.Parted p=BoxWriters.of(text,w);
        assertEquals("aaaaaabbbbb",spell(p.page));
        assertTrue(p.words.isEmpty());
        assertEquals("aaaaaabbbbb",spell(BoxWriters.text(text,p.page,new ArrayList<>(),p.words,p.lines)));
    }

    @Test public void aTabWithBoxesIsPartedAndPutBackLetterForLetter() {
        String text="ab\n⌖ 1 50 xy\ncd\n⌖ 0 60 z";
        //           ab\n ⌖ 1 50 xy \n cd \n ⌖ 0 60 z
        String who=  "aab"+"cccccccdd"+"e"+"ff"+"g"+"hhhhhhhi";
        assertEquals(text.length(),who.length());
        Boxes.Tab t=Boxes.of(text);
        BoxWriters.Parted p=BoxWriters.of(text,by(who));
        assertEquals(t.page.length(),p.page.length());
        // The page "ab\ncd": the line end between them is the one that ended "ab".
        assertEquals("aabff",spell(p.page));
        assertEquals(Arrays.asList("dd","i"),Arrays.asList(spell(p.words.get(0)),spell(p.words.get(1))));
        assertEquals(Arrays.asList("c","h"),p.lines);
        String back=Boxes.text(t.page,t.boxes);
        Writers put=BoxWriters.text(t.page,p.page,t.boxes,p.words,p.lines);
        assertEquals(back.length(),put.length());
        assertEquals("aabff"+"c"+"cccccccdd"+"h"+"hhhhhhhi",spell(put));
    }

    @Test public void writersThatDoNotFitAreNobodysAndABoxMadeHereIsMine() {
        String text="ab\n⌖ 1 50 xy";
        BoxWriters.Parted p=BoxWriters.of(text,Writers.of("a",3));
        assertEquals(2,p.page.length());
        assertEquals("??",spell(p.page));
        List<Boxes.Box> boxes=new ArrayList<>(Boxes.of(text).boxes);boxes.add(box(4,10,"new"));
        // The first box's words changed here: their writers no longer fit, so they are mine.
        boxes.set(0,boxes.get(0).with("xyz"));
        Writers put=BoxWriters.text("ab",p.page,boxes,p.words,p.lines);
        String all=Boxes.text("ab",boxes);
        assertEquals(all.length(),put.length());
        assertTrue(spell(put).endsWith("mmm"));
    }

    @Test public void emptyBoxesAndNoPageStillFit() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,0,""),box(2,30,"hi"),box(3,0,"  "));
        Writers put=BoxWriters.text("",Writers.none(),boxes,null,null);
        assertEquals(Boxes.text("",boxes).length(),put.length());
        assertEquals("",spell(BoxWriters.text("",null,new ArrayList<>(),null,null)));
        assertEquals("??",spell(BoxWriters.text("ab",null,null,null,null)));
    }

    @Test public void writingAtTheEndOfThePageMovesNoBox() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,60,"a"),box(4,40,"b"));
        assertSame(boxes,BoxWriters.afterEdit(boxes,"one","one\n\n\nfour"));
        assertSame(boxes,BoxWriters.afterEdit(boxes,"one\ntwo","one"));
        assertSame(boxes,BoxWriters.afterEdit(boxes,"","x"));
        // A line put in above them moves them as the shared rule does.
        List<Boxes.Box> moved=BoxWriters.afterEdit(boxes,"one\ntwo","new\none\ntwo");
        assertEquals(Boxes.afterEdit(boxes,"one\ntwo","new\none\ntwo"),moved);
        assertEquals(5,moved.get(1).row);
        assertTrue(BoxWriters.afterEdit(null,"a","b").isEmpty());
    }
}
