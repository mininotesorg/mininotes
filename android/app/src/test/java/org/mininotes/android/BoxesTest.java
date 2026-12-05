package org.mininotes.android;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** The blank sheet (decision 352): box lines read and written, ordinary notes untouched, rows moved, boxes placed, plain text. */
public class BoxesTest {
    private static Boxes.Box box(int row,int pct,String words){return new Boxes.Box(row,pct,words);}

    @Test public void anOrdinaryTabComesBackLetterForLetter() {
        String[] shapes={"","\n","\n\n","hello","hello\n","hello\n\n","a\nb\nc","a\r\nb\r\n","a\rb","\r\n","  indented\n\ttab",
            "⌖","⌖ ","⌖ hello","⌖ 3","⌖ 3 ","⌖ 3 60","⌖ 3 60 ","⌖ 3 60   ","⌖  3 60 x","⌖ 3  60 x","⌖ a 60 x","⌖ 3 b x","⌖ 3 60x",
            "⌖ 1234567890 1 x","⌖ 3 60\tx","⌖3 60 x"," ⌖ 3 60 x","x ⌖ 3 60 y","⌖ - 3 x","⌖ 3.5 60 x","⌖⌖ 1 2 x",
            "=== A ===\nwords","text\n⌖ hello\nmore","émoji 😀\n⌖ x"};
        for(String s:shapes) {
            assertFalse(s,Boxes.any(s));
            Boxes.Tab t=Boxes.of(s);
            assertEquals(s,t.page);
            assertTrue(s,t.boxes.isEmpty());
            assertEquals(s,Boxes.text(t.page,t.boxes));
            assertEquals(s,t.text());
            assertEquals(s,Boxes.plain(s));
            assertEquals(s,Boxes.plainNote(s));
            assertEquals(s,Boxes.seen(s));
            assertEquals(s,Boxes.text(s,null));
            assertEquals(s,Boxes.text(s,new ArrayList<>()));
            assertEquals("only empty boxes leave the page as it is",s,Boxes.text(s,Arrays.asList(box(1,2,""),box(3,4,"  "))));
        }
        assertFalse(Boxes.any(null));
        assertEquals("",Boxes.of(null).page);
    }

    @Test public void aBoxLineIsReadWhereverItIs() {
        Boxes.Tab t=Boxes.of("Groceries\n⌖ 3 60 Budget: 40 €");
        assertEquals("Groceries",t.page);
        assertEquals(Arrays.asList(box(3,60,"Budget: 40 €")),t.boxes);
        // Moved by a merge into the middle, or first: still a box, and the page closes up around it.
        t=Boxes.of("a\n⌖ 1 10 x\nb");
        assertEquals("a\nb",t.page);assertEquals(Arrays.asList(box(1,10,"x")),t.boxes);
        t=Boxes.of("⌖ 0 0 x\n⌖ 2 5 y\nb");
        assertEquals("b",t.page);assertEquals(Arrays.asList(box(0,0,"x"),box(2,5,"y")),t.boxes);
        t=Boxes.of("⌖ 0 0 x");
        assertEquals("",t.page);assertEquals(1,t.boxes.size());
        assertTrue(Boxes.isLine("⌖ 3 60 Budget"));
        assertFalse(Boxes.isLine("⌖ 3 60 "));
        assertTrue(Boxes.any("=== A ===\nx\n=== B ===\n⌖ 1 2 y"));
    }

    @Test public void numbersAreKeptWithinBounds() {
        Boxes.Tab t=Boxes.of("⌖ -4 95 x\n⌖ 99999 -3 y\n⌖ 007 090 z");
        assertEquals(Arrays.asList(box(0,90,"x"),box(Boxes.ROW_MOST,0,"y"),box(7,90,"z")),t.boxes);
        assertEquals("⌖ 0 90 x\n⌖ 9999 0 y\n⌖ 7 90 z",t.text());
    }

    @Test public void aWindowsLineEndIsNotPartOfTheWords() {
        Boxes.Tab t=Boxes.of("a\r\n⌖ 1 50 hi\r\nb\r\n");
        assertEquals("a\r\nb\r\n",t.page);
        assertEquals("hi",t.boxes.get(0).words);
    }

    @Test public void writtenBackBoxesComeLastInOrderOnePerLine() {
        assertEquals("page\n⌖ 3 60 one\n⌖ 0 10 two",Boxes.text("page",Arrays.asList(box(3,60,"one"),box(0,10,"two"))));
        assertEquals("an empty page has no line before its boxes","⌖ 1 2 x",Boxes.text("",Arrays.asList(box(1,2,"x"))));
        assertEquals("empty boxes are left out","p\n⌖ 1 2 x",Boxes.text("p",Arrays.asList(box(5,5,""),box(1,2,"x"),box(6,6," "))));
        assertEquals("a box holds one line","p\n⌖ 1 2 a b c d",Boxes.text("p",Arrays.asList(box(1,2,"a\nb\r\nc\rd"))));
        // A box line written back elsewhere in the middle of a tab is read as the same box.
        String text="p\nq\n⌖ 1 2 x";
        Boxes.Tab t=Boxes.of(text);
        assertEquals(text,t.text());
    }

    @Test public void whatIsWrittenIsReadTheSame() {
        String[] pages={"","x","x\n","x\n\n","\n","a\r\n","a\r\nb","line one\nline two"};
        List<Boxes.Box> boxes=Arrays.asList(box(0,0,"first"),box(4,45,"second words"),box(12,90," spaced "));
        for(String p:pages) {
            String text=Boxes.text(p,boxes);
            assertTrue(Boxes.any(text));
            Boxes.Tab t=Boxes.of(text);
            assertEquals(p,t.page);
            assertEquals(boxes,t.boxes);
            assertEquals(text,t.text());
        }
    }

    @Test public void placesCarryBetweenTheTabAndThePage() {
        String text="ab\n⌖ 1 2 xyz\ncd";
        Boxes.Tab t=Boxes.of(text);
        assertEquals("ab\ncd",t.page);
        assertEquals(0,t.pageOffset(0));
        assertEquals(2,t.pageOffset(2));
        assertEquals(-1,t.pageOffset(5));
        int c=text.indexOf("cd");
        assertEquals(3,t.pageOffset(c));
        assertEquals(c,t.textOffset(3));
        assertEquals(1,t.textOffset(1));
        Boxes.Box b=t.boxes.get(0);
        assertEquals("xyz",text.substring(b.from,b.to));
        assertEquals(1,b.line);
        assertEquals(0,t.boxAt(text.indexOf("y")));
        assertEquals(-1,t.boxAt(0));
        // With no box the page is the tab's text.
        Boxes.Tab plain=Boxes.of("hello");
        assertEquals(3,plain.pageOffset(3));assertEquals(3,plain.textOffset(3));
    }

    @Test public void rowsMoveWithTheLinesAboveThem() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,50,"a"),box(1,50,"b"),box(2,50,"c"),box(10,50,"far"));
        // A line added above the second: those from it on go down one; the first stays.
        List<Boxes.Box> after=Boxes.afterEdit(boxes,"one\ntwo\nthree","one\nnew\ntwo\nthree");
        assertEquals(Arrays.asList(0,2,3,11),rows(after));
        // Enter in the middle of line two: the box beside it stays with the start of its words.
        after=Boxes.afterEdit(boxes,"one\ntwo\nthree","one\ntw\no\nthree");
        assertEquals(Arrays.asList(0,1,3,11),rows(after));
        // Backspace joins line three onto line two: its box goes up beside it.
        after=Boxes.afterEdit(boxes,"one\ntwo\nthree","one\ntwothree");
        assertEquals(Arrays.asList(0,1,1,9),rows(after));
        // Lines taken out whole: a box beside them goes to the line that follows.
        after=Boxes.afterEdit(boxes,"one\ntwo\nthree\nfour","one\nfour");
        assertEquals(Arrays.asList(0,1,1,8),rows(after));
        // Words changed within a line, or nothing changed: no box moves.
        assertSame(boxes,Boxes.afterEdit(boxes,"one\ntwo","one\ntwx"));
        assertSame(boxes,Boxes.afterEdit(boxes,"one","one"));
        // Lines added or taken at the page's end move no box: writing down to a box beside the empty paper keeps it there.
        assertSame(boxes,Boxes.afterEdit(boxes,"one\ntwo\nthree","one\ntwo\nthree\nx\ny"));
        assertSame(boxes,Boxes.afterEdit(boxes,"one\ntwo\nthree","one\ntwo"));
        assertSame(boxes,Boxes.afterEdit(boxes,"","x"));
        assertTrue(Boxes.afterEdit(null,"a","b").isEmpty());
    }

    @Test public void repeatedLinesNeverMoveABoxUpOrPastTheChange() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,50,"a"),box(3,50,"d"));
        // Three x then four: common start 3, so the added line is the fourth and the box beside it moves down.
        assertEquals(Arrays.asList(0,4),rows(Boxes.afterEdit(boxes,"x\nx\nx\ny","x\nx\nx\nx\ny")));
    }

    @Test public void shiftedMovesFromALineOn() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,1,"a"),box(3,1,"b"),box(5,1,"c"));
        assertEquals(Arrays.asList(0,5,7),rows(Boxes.shifted(boxes,2,2)));
        assertEquals("never above the line it starts at",Arrays.asList(0,2,3),rows(Boxes.shifted(boxes,2,-2)));
    }

    @Test public void aBoxIsDrawnAtItsPercentOrJustAfterTheWords() {
        float[] ends={100,500,0};
        List<Boxes.Spot> s=Boxes.place(ends,1000,10,80,Arrays.asList(box(0,60,"a"),box(1,30,"b"),box(2,20,"c")),new float[]{50,50,50});
        assertSpot(s.get(0),0,600);
        assertEquals("the line's words reach 30%: just after them",510,s.get(1).x,0.01);
        assertEquals(1,s.get(1).row);
        assertSpot(s.get(2),2,200);
        assertEquals(1000-600,s.get(0).room,0.01);
        assertEquals(650,s.get(0).end,0.01);
        // Words that end just short of the percent still keep the gap.
        s=Boxes.place(new float[]{595},1000,10,80,Arrays.asList(box(0,60,"a")),new float[]{50});
        assertEquals(605,s.get(0).x,0.01);
    }

    @Test public void noRoomOnALineSendsTheBoxToTheFirstRowBelowWithRoom() {
        float[] ends={950,960,100};
        List<Boxes.Spot> s=Boxes.place(ends,1000,10,80,Arrays.asList(box(0,50,"a")),new float[]{50});
        assertSpot(s.get(0),2,500);
        // Past the last line every row is empty.
        s=Boxes.place(new float[]{990,990},1000,10,80,Arrays.asList(box(0,50,"a")),new float[]{50});
        assertSpot(s.get(0),2,500);
        // Far below the page: drawn at its row.
        s=Boxes.place(new float[]{10},1000,10,80,Arrays.asList(box(20,90,"a")),new float[]{50});
        assertSpot(s.get(0),20,900);
    }

    @Test public void boxesOnOneRowDoNotCoverEachOther() {
        List<Boxes.Box> boxes=Arrays.asList(box(0,10,"a"),box(0,10,"b"),box(0,50,"c"),box(0,5,"d"));
        List<Boxes.Spot> s=Boxes.place(new float[]{0},1000,10,80,boxes,new float[]{200,200,400,60});
        assertSpot(s.get(0),0,100);
        assertSpot(s.get(1),0,310);
        assertSpot(s.get(2),0,520);
        assertEquals("no room before the first nor after the third: the next row",1,s.get(3).row);
        assertEquals(50,s.get(3).x,0.01);
        // A later box that fits before an earlier one on the row stays there.
        s=Boxes.place(new float[]{0},1000,10,80,Arrays.asList(box(0,60,"a"),box(0,10,"b")),new float[]{100,100});
        assertSpot(s.get(1),0,100);
    }

    @Test public void aWrappingBoxTakesTheRowsItNeeds() {
        // 900 wide at 50% of 1000: wraps in 500, two rows; rows 0 and 1 are both taken from 500 on.
        List<Boxes.Spot> s=Boxes.place(new float[]{100,100,100},1000,10,80,Arrays.asList(box(0,50,"long"),box(1,60,"b")),new float[]{900,50});
        assertEquals(2,s.get(0).rows);
        assertEquals(1000,s.get(0).right(),0.01);
        assertEquals("the second box's row is covered by the first's second line",2,s.get(1).row);
        // A line below with words in the way of the wrapped words: the box goes down until both rows are clear.
        s=Boxes.place(new float[]{100,950,100,100},1000,10,80,Arrays.asList(box(0,50,"long")),new float[]{900});
        assertSpot(s.get(0),2,500);
        // The app's own count of wrapped rows is used.
        s=Boxes.place(new float[]{0},1000,10,80,Arrays.asList(box(0,50,"x")),new Boxes.Measure() {
            @Override public float width(int box){return 600;}
            @Override public int rows(int box,float room){return 3;}
        });
        assertEquals(3,s.get(0).rows);
    }

    @Test public void aNarrowPaperStillPlacesEveryBox() {
        List<Boxes.Spot> s=Boxes.place(new float[]{50,50},100,10,80,Arrays.asList(box(0,90,"a"),box(0,90,"b")),new float[]{40,40});
        assertEquals(2,s.size());
        assertTrue(s.get(0).row>=2);
        assertTrue(s.get(1).row>s.get(0).row);
        assertTrue(Boxes.place(null,0,0,0,null,new float[0]).isEmpty());
        assertEquals(1,Boxes.place(null,0,0,0,Arrays.asList(box(0,0,"a")),(float[])null).size());
    }

    @Test public void aClickFindsTheBoxUnderIt() {
        List<Boxes.Spot> s=Boxes.place(new float[]{0,0,0},1000,10,80,Arrays.asList(box(0,10,"a"),box(1,50,"long")),new float[]{100,900});
        assertEquals(0,Boxes.under(s,0,150));
        assertEquals(-1,Boxes.under(s,0,250));
        assertEquals(1,Boxes.under(s,2,990));
        assertEquals(-1,Boxes.under(s,3,600));
        assertEquals(-1,Boxes.under(null,0,0));
    }

    @Test public void aClickOnEmptyPaperStartsABoxThere() {
        Boxes.Box b=Boxes.made(4,333,1000);
        assertEquals(4,b.row);assertEquals(33,b.percent);assertTrue(b.empty());
        assertEquals(90,Boxes.made(0,990,1000).percent);
        assertEquals(0,Boxes.made(-3,-5,1000).row);
        assertEquals(0,Boxes.percent(10,0));
        assertEquals(50,Boxes.percent(500,1000));
        assertEquals(Boxes.of("⌖ 4 33 hi").boxes.get(0),b.with("hi"));
        assertEquals(box(1,2,"x"),box(9,9,"x").at(1,2));
    }

    @Test public void plainTextHasTheBoxWordsAfterThePage() {
        assertEquals("Groceries\nBudget: 40 €",Boxes.plain("Groceries\n⌖ 3 60 Budget: 40 €"));
        assertEquals("a\nb\nx\ny",Boxes.plain("a\n⌖ 0 1 x\nb\n⌖ 0 2 y"));
        assertEquals("a page ending its line takes no second one","a\nx",Boxes.plain("a\n\n⌖ 0 1 x"));
        assertEquals("x",Boxes.plain("⌖ 0 1 x"));
        String note="before\n=== A ===\nfirst\n⌖ 1 50 box\n=== B ===\nsecond\n⌖ 0 1 other";
        assertEquals("before\n=== A ===\nfirst\nbox\n=== B ===\nsecond\nother",Boxes.plainNote(note));
    }

    @Test public void aGlimpseShowsBoxWordsOnlyWhereTheTabHasNone() {
        assertEquals("Groceries",Boxes.seen("Groceries\n⌖ 3 60 Budget"));
        assertEquals("Budget\nMore",Boxes.seen("⌖ 3 60 Budget\n⌖ 4 0 More"));
        assertEquals("Budget",Boxes.seen("\n\n⌖ 3 60 Budget"));
        assertEquals("=== A ===\nwords\n=== B ===\nonly",Boxes.seenNote("=== A ===\nwords\n⌖ 1 1 x\n=== B ===\n⌖ 1 1 only"));
    }

    @Test public void aTabPutBackIntoTheNoteKeepsTheOtherTabs() {
        String note="=== A ===\nfirst\n=== B ===\nsecond";
        String words=Sections.words(note,0);
        String withBox=Boxes.text(Boxes.of(words).page,Arrays.asList(box(0,50,"here")));
        String after=Sections.put(note,0,withBox);
        assertEquals("=== A ===\nfirst\n⌖ 0 50 here\n=== B ===\nsecond",after);
        assertEquals(2,Sections.of(after).size());
        assertEquals("first",Boxes.of(Sections.words(after,0)).page);
    }

    @Test public void aHoldOnEmptyPaperOffersThePagesOwnPasteWithTheBoxes() {
        assertEquals(Arrays.asList("Paste","Write in a box","Paste in a box"),Boxes.held(true,true,false));
        // A picture copied goes in a box too (decision 375).
        assertEquals(Arrays.asList("Paste","Write in a box","Paste in a box"),Boxes.held(true,false,true));
        // Something copied that is neither words nor a picture: on the page only.
        assertEquals(Arrays.asList("Paste","Write in a box"),Boxes.held(true,false,false));
        // Nothing copied: a box can still be written in.
        assertEquals(Arrays.asList("Write in a box"),Boxes.held(false,false,false));
    }

    private static final String FILE="9f1c2e00-aaaa-4bbb-8ccc-0123456789ab";

    @Test public void aBoxWhoseWordsAreAPicturesLineHoldsThatPicture() {
        Boxes.Box made=Boxes.pictured(3,new PictureLines.Picture("Beach",FILE,PictureLines.WHOLE));
        // At the paper's left, a third of the page wide: never the whole page, which would leave no room for words.
        assertEquals(3,made.row);assertEquals(0,made.percent);
        assertEquals("![Beach](mininotes:file/"+FILE+"?w=33)",made.words);
        assertEquals("⌖ 3 0 ![Beach](mininotes:file/"+FILE+"?w=33)",Boxes.line(made));
        // Kept in the tab's text as any box, and read back as the same picture.
        Boxes.Tab tab=Boxes.of("Soup\nBread\n"+Boxes.line(made));
        assertEquals("Soup\nBread",tab.page);assertEquals(1,tab.boxes.size());
        PictureLines.Picture read=Boxes.pictureOf(tab.boxes.get(0));
        assertEquals("Beach",read.words);assertEquals(FILE,read.id);assertEquals(PictureLines.THIRD,read.width);
        assertNull(Boxes.pictureOf(box(0,10,"Budget: 40")));assertNull(Boxes.pictureOf(null));
        // Larger is half the page, smaller a third again; a box of words is not resized.
        Boxes.Box half=Boxes.resized(made,true);
        assertEquals(PictureLines.HALF,Boxes.pictureOf(half).width);assertEquals(3,half.row);
        assertEquals(PictureLines.THIRD,Boxes.pictureOf(Boxes.resized(half,false)).width);
        assertNull(Boxes.resized(box(0,10,"words"),true));
        assertEquals(PictureLines.THIRD,Boxes.pictureWide(33));assertEquals(PictureLines.HALF,Boxes.pictureWide(50));assertEquals(PictureLines.HALF,Boxes.pictureWide(100));
    }

    @Test public void aPictureBoxIsPlacedAtTheLeftAndTheBoxesOfWordsKeepClearOfIt() {
        Boxes.Box picture=Boxes.pictured(1,new PictureLines.Picture("Beach",FILE,PictureLines.THIRD));
        List<Boxes.Box> boxes=Arrays.asList(box(2,10,"note"),picture,box(5,10,"far"));
        // The picture is 330 wide and covers three rows from row 1; the lines' words begin after it there (ends given by the app).
        List<Boxes.Spot> s=Boxes.place(new float[]{100,400,0,0,0,0},1000,10,80,boxes,new Boxes.Measure() {
            @Override public float width(int box){return 50;}
            @Override public int rows(int box,float room){return 1;}
            @Override public float pictureWide(int box){return box==1?330:0;}
            @Override public int pictureRows(int box,int row){return 3;}
        });
        assertTrue(s.get(1).picture);assertSpot(s.get(1),1,0);assertEquals(3,s.get(1).rows);assertEquals(330,s.get(1).room,0.01);
        // A box of words kept at 10 percent on a row the picture covers begins after the picture; under it, where it was put.
        assertFalse(s.get(0).picture);assertSpot(s.get(0),2,340);
        assertSpot(s.get(2),5,100);
    }

    @Test public void aPictureCarriedAwayFromTheEdgeLiesWhereItWasLetGoBesideTheWordsNeverOnThem() {
        Boxes.Box edge=Boxes.pictured(0,new PictureLines.Picture("Beach",FILE,PictureLines.THIRD));
        assertFalse(Boxes.freePicture(edge));
        Boxes.Box away=edge.at(1,60);
        assertTrue(Boxes.freePicture(away));
        Boxes.Measure three=new Boxes.Measure() {
            @Override public float width(int box){return 50;}
            @Override public int rows(int box,float room){return 1;}
            @Override public float pictureWide(int box){return box==0?300:0;}
            @Override public int pictureRows(int box,int row){return 3;}
            @Override public boolean wraps(int row){return row==7;}
        };
        // Rows 1 to 3 have short words: it lies at 60 percent on row 1. A box of words kept on a row it covers goes after it or under.
        List<Boxes.Spot> s=Boxes.place(new float[]{900,200,300,0,0,0,0,0,0},1000,10,80,Arrays.asList(away,box(2,65,"note")),three);
        assertTrue(s.get(0).picture);assertSpot(s.get(0),1,600);assertEquals(3,s.get(0).rows);
        assertSpot(s.get(1),2,910);
        // Words on one of its rows reach it: the first rows under where none do.
        s=Boxes.place(new float[]{900,200,700,0,0,0,0,0,0},1000,10,80,Arrays.asList(away),three);
        assertSpot(s.get(0),3,600);
        // A row whose words take several lines is never lain over, but may be the row it begins on (its last line).
        s=Boxes.place(new float[]{0,0,0,0,0,900,0,100,0,0,0},1000,10,80,Arrays.asList(away.at(4,60)),three);
        assertSpot(s.get(0),7,600);
        // Never past where it still fits; near the edge it is at the edge again, and the words run beside it.
        s=Boxes.place(new float[]{0},1000,10,80,Arrays.asList(away.at(0,90)),three);
        assertSpot(s.get(0),0,700);
        assertEquals(0,Boxes.picturePercent(30,1000,300));assertEquals(50,Boxes.picturePercent(500,1000,300));assertEquals(70,Boxes.picturePercent(950,1000,300));
        assertEquals(0,Boxes.picturePercent(-40,1000,300));
    }

    @Test public void twoPicturesOnTheSameRowsGoOneUnderTheOtherInRowOrder() {
        Boxes.Box low=Boxes.pictured(2,new PictureLines.Picture("Low",FILE,PictureLines.THIRD)),high=Boxes.pictured(0,new PictureLines.Picture("High",FILE,PictureLines.THIRD));
        // Kept low first: placed by row all the same, so the one on row 0 keeps its row and the other goes under it.
        List<Boxes.Spot> s=Boxes.place(new float[]{0},1000,10,80,Arrays.asList(low,high),new Boxes.Measure() {
            @Override public float width(int box){return 0;}
            @Override public int rows(int box,float room){return 1;}
            @Override public float pictureWide(int box){return 300;}
            @Override public int pictureRows(int box,int row){return 4;}
        });
        assertSpot(s.get(1),0,0);assertSpot(s.get(0),4,0);
        assertEquals(Arrays.asList(1,0),Boxes.picturesInOrder(Arrays.asList(low,high),i->true));
    }

    @Test public void theLinesOfAParagraphBesideAPictureAreThoseAboveItsFoot() {
        // A picture from 100 to 300 down the page, lines 40 high: a paragraph at 100 has five lines beside it, one at 260 one.
        assertEquals(5,Boxes.beside(100,300,40));
        assertEquals(1,Boxes.beside(260,300,40));
        assertEquals(1,Boxes.beside(299,300,40));
        // At or under the foot, none.
        assertEquals(0,Boxes.beside(300,300,40));assertEquals(0,Boxes.beside(500,300,40));
    }

    @Test public void aPictureInABoxIsSaidAsWordsWhereTheNoteIsReadAsText() {
        String note="Soup\n⌖ 0 0 ![Beach](mininotes:file/"+FILE+"?w=33)\n⌖ 1 40 Budget";
        assertEquals("Soup\n[picture: Beach]\nBudget",PictureLines.plainNote(note,"[picture: {0}]"));
        // In the language in use, as a picture in the writing is.
        assertEquals("Soup\n[image : Beach]\nBudget",PictureLines.plainNote(note,"[image : {0}]"));
        assertTrue(PictureLines.any(note));
        assertTrue(PicturePage.inText(note).contains(FILE));
        assertNull(PictureLines.boxed("⌖ 1 40 Budget"));assertNull(PictureLines.boxed("![Beach](mininotes:file/"+FILE+")"));
    }

    private static List<Integer> rows(List<Boxes.Box> boxes){List<Integer> out=new ArrayList<>();for(Boxes.Box b:boxes)out.add(b.row);return out;}

    private static void assertSpot(Boxes.Spot s,int row,float x){assertEquals(s.toString(),row,s.row);assertEquals(s.toString(),x,s.x,0.01);}
}
