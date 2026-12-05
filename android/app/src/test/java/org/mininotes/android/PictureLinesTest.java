package org.mininotes.android;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Pictures in the writing (decision 353): picture lines read and written, put in, taken out, moved, sent as words. */
public class PictureLinesTest {
    private static final String ID="9f1c2e4a-1b2c-4d3e-8f90-123456789abc";
    private static final String ID2="0a1b2c3d-0000-4000-8000-000000000002";
    private static final String P="![Beach](mininotes:file/"+ID+"?w=100)";
    private static final String P2="![Dog](mininotes:file/"+ID2+"?w=50)";
    private static final String SAID=PictureLines.SAID;

    private static PictureLines.Picture pic(String words,String id,int width){return new PictureLines.Picture(words,id,width);}
    private static PictureLines.Picture beach(){return pic("Beach",ID,100);}

    /** Shapes that are words, not pictures: every helper must give them back letter for letter. */
    private static final String[] ORDINARY={"","\n","\n\n","hello","hello\n","hello\n\n","a\nb\nc","a\r\nb\r\n","a\rb","\r\n",
        "  indented\n\ttab","émoji 😀\nmore","=== A ===\nwords\n=== B ===","⌖ 3 60 a box",
        "![x](https://example.org/a.png)","![x](mininotes:file/)","![x](mininotes:file/"+ID+"?w=40)",
        "![x](mininotes:file/"+ID+"?w=)","![x](mininotes:file/"+ID+"?w=050)","![x](mininotes:file/"+ID+"?w=50&h=2)",
        "![x](mininotes:file/"+ID,"![x]mininotes:file/"+ID+")","![x] (mininotes:file/"+ID+")","!x](mininotes:file/"+ID+")",
        "[x](mininotes:file/"+ID+")"," ![x](mininotes:file/"+ID+")","![x](mininotes:file/"+ID+") ","![x](mininotes:file/"+ID+")x",
        "text ![x](mininotes:file/"+ID+")","![x](Mininotes:file/"+ID+")","![x](mininotes:files/"+ID+")",
        "![x](mininotes:file/../etc/passwd)","![x](mininotes:file/a b)","![x](mininotes:file/a_b)","![x](mininotes:file/a.png)",
        "![x](mininotes:file/"+"a".repeat(65)+")","![a[b]c](mininotes:file/"+ID+")","![a\\b](mininotes:file/"+ID+")",
        "![a\tb](mininotes:file/"+ID+")","![x](mininotes:file/"+ID+"?w=50?w=50)","![x](mininotes:file/"+ID+")\r\r",
        "![x](mininotes:file/"+ID+"))","before\n![x](https://a)\nafter","](mininotes:file/"+ID+")"};

    @Test public void aPictureInABoxIsNotAPictureLineButIsSaidAsOne() {
        // The box's line is a box, not a picture line of the writing (decision 375): nothing is drawn in the page for it.
        String boxed="⌖ 3 60 "+P;
        assertTrue(PictureLines.in(boxed).isEmpty());
        assertTrue(PictureLines.shown(boxed,Collections.singleton(ID)).isEmpty());
        assertNotNull(PictureLines.boxed(boxed));
        assertTrue(PictureLines.any(boxed));
    }

    @Test public void ordinaryWordsComeBackLetterForLetter() {
        for(String s:ORDINARY) {
            assertFalse(s,PictureLines.any(s));
            assertTrue(s,PictureLines.in(s).isEmpty());
            assertTrue(s,PictureLines.shown(s,Collections.singleton(ID)).isEmpty());
            assertEquals(s,PictureLines.plain(s,SAID));
            assertEquals(s,PictureLines.plain(s,"[image : {0}]"));
            assertEquals(s,Boxes.plainNote(s),PictureLines.plainNote(s,SAID));
            for(int line=0;line<5;line++) {
                assertNull(s,PictureLines.at(s,line));
                assertNull(s,PictureLines.remove(s,line));
                assertNull(s,PictureLines.move(s,line,1,0));
                assertNull(s,PictureLines.move(s,line,-1,0));
                assertNull(s,PictureLines.put(s,line,beach(),0));
            }
            for(int c=0;c<=s.length();c++) {
                assertNull(s+" at "+c,PictureLines.backspace(s,c));
                assertNull(s+" at "+c,PictureLines.delete(s,c));
            }
        }
        assertFalse(PictureLines.any(null));
        assertEquals("",PictureLines.plain(null,SAID));
        assertTrue(PictureLines.in(null).isEmpty());
    }

    @Test public void noteWithoutBoxesOrPicturesIsUnchangedAsPlainNote() {
        String[] notes={"","plain","a\r\nb","=== A ===\nx\n=== B ===\ny","![x](https://a)\n=== T ==="};
        for(String s:notes)assertEquals(s,PictureLines.plainNote(s,SAID));
    }

    @Test public void aPictureLineIsReadExactly() {
        PictureLines.Picture p=PictureLines.parse(P);
        assertNotNull(p);
        assertEquals("Beach",p.words);assertEquals(ID,p.id);assertEquals(100,p.width);
        assertEquals(33,PictureLines.parse("![a](mininotes:file/"+ID+"?w=33)").width);
        assertEquals(50,PictureLines.parse("![a](mininotes:file/"+ID+"?w=50)").width);
        assertEquals("missing width is the whole page",100,PictureLines.parse("![a](mininotes:file/"+ID+")").width);
        assertEquals("empty words are allowed","",PictureLines.parse("![](mininotes:file/"+ID+")").words);
        assertEquals("spaces kept","  two  words ",PictureLines.parse("![  two  words ](mininotes:file/"+ID+")").words);
        assertEquals("other ids than UUIDs, as a backup entry is read","abc-DEF-123",PictureLines.parse("![a](mininotes:file/abc-DEF-123)").id);
        assertEquals("parentheses and punctuation in the words","Plage (été) ! 😀",PictureLines.parse("![Plage (été) ! 😀](mininotes:file/"+ID+")").words);
        assertTrue(PictureLines.isLine(P));
        assertTrue("a Windows line end is not part of it",PictureLines.isLine(P+"\r"));
        assertFalse(PictureLines.isLine(null));
        assertFalse(PictureLines.isLine(P+"\n"));
        assertTrue(PictureLines.isLine("![x](mininotes:file/"+"a".repeat(64)+")"));
    }

    @Test public void writtenAndReadBackLetterForLetter() {
        String[] lines={P,P2,"![a](mininotes:file/"+ID+"?w=33)","![a](mininotes:file/"+ID+")","![](mininotes:file/"+ID+")",
            "![  spaced  ](mininotes:file/"+ID+"?w=100)","![été (1)](mininotes:file/X-1)"};
        for(String l:lines) {
            PictureLines.Picture p=PictureLines.parse(l);
            assertEquals(l,PictureLines.line(p));
            assertEquals(p,PictureLines.parse(PictureLines.line(p)));
        }
        assertEquals(P,PictureLines.line(beach()));
        assertEquals("a picture made here says its width","![a](mininotes:file/"+ID+"?w=100)",PictureLines.line(pic("a",ID,100)));
        // Any words a person gives are made fit and come back as made.
        for(String w:new String[]{"a]b","[x]","back\\slash","two\nlines","cr\r\nlf","tab\there","","  ","sep\u2028x"}) {
            PictureLines.Picture p=pic(w,ID,50);
            assertEquals(w,p,PictureLines.parse(PictureLines.line(p)));
            assertEquals(w,PictureLines.line(p),PictureLines.line(PictureLines.parse(PictureLines.line(p))));
        }
        assertEquals("a)b",pic("a]b",ID,50).words);
        assertEquals("(x)",pic("[x]",ID,50).words);
        assertEquals("back/slash",pic("back\\slash",ID,50).words);
        assertEquals("two lines",pic("two\nlines",ID,50).words);
        assertEquals("cr lf",pic("cr\r\nlf",ID,50).words);
        assertEquals("",pic(null,ID,50).words);
    }

    @Test public void widthsAreTheThreeAndStepBetweenThem() {
        assertEquals(33,pic("a",ID,1).width);assertEquals(33,pic("a",ID,40).width);assertEquals(50,pic("a",ID,42).width);
        assertEquals(50,pic("a",ID,75).width);assertEquals(100,pic("a",ID,76).width);assertEquals(100,pic("a",ID,500).width);
        assertEquals(50,beach().smaller().width);assertEquals(33,beach().smaller().smaller().width);
        assertEquals(33,beach().smaller().smaller().smaller().width);
        assertEquals(50,pic("a",ID,33).larger().width);assertEquals(100,pic("a",ID,33).larger().larger().width);
        assertEquals(100,beach().larger().width);
        assertEquals("Sea",beach().saying("Sea").words);assertEquals(ID,beach().saying("Sea").id);
        // A line without its width keeps none when only its words change, and says one once its width is chosen.
        PictureLines.Picture bare=PictureLines.parse("![a](mininotes:file/"+ID+")");
        assertEquals("![b](mininotes:file/"+ID+")",PictureLines.line(bare.saying("b")));
        assertEquals("![a](mininotes:file/"+ID+"?w=50)",PictureLines.line(bare.smaller()));
    }

    @Test(expected=IllegalArgumentException.class) public void aPathIsNeverAFileId(){pic("a","../x",100);}

    @Test public void fileIds() {
        assertTrue(PictureLines.isId(ID));assertTrue(PictureLines.isId("A"));assertTrue(PictureLines.isId("a".repeat(64)));
        for(String bad:new String[]{null,"","a".repeat(65),"a b","a/b","a.b","a_b","é","a?w","a)"})assertFalse(String.valueOf(bad),PictureLines.isId(bad));
    }

    @Test public void picturesInATextWithWhereTheyAre() {
        String text="Trip\n"+P+"\nwords\r\n"+P2+"\r\n![x](https://a)\n"+P;
        List<PictureLines.Picture> all=PictureLines.in(text);
        assertTrue(PictureLines.any(text));
        assertEquals(3,all.size());
        assertEquals(1,all.get(0).line);assertEquals(5,all.get(0).from);assertEquals(5+P.length(),all.get(0).to);
        assertEquals(P,text.substring(all.get(0).from,all.get(0).to));
        assertEquals(3,all.get(1).line);assertEquals(P2,text.substring(all.get(1).from,all.get(1).to));
        assertEquals(5,all.get(2).line);assertEquals(P,text.substring(all.get(2).from,all.get(2).to));
        assertEquals(beach(),PictureLines.at(text,1));assertNull(PictureLines.at(text,0));assertNull(PictureLines.at(text,4));
        assertNull(PictureLines.at(text,6));assertNull(PictureLines.at(text,-1));
        assertEquals(0,PictureLines.lineOf(text,0));assertEquals(1,PictureLines.lineOf(text,5));assertEquals(5,PictureLines.lineOf(text,text.length()));
        assertTrue(PictureLines.any(P));assertTrue(PictureLines.any("\n"+P));assertTrue(PictureLines.any(P+"\r\n"));
    }

    @Test public void aPictureWhoseFileTheNoteHasNotStaysWords() {
        String text=P+"\n"+P2;
        Set<String> both=new HashSet<>(Arrays.asList(ID,ID2));
        assertEquals(2,PictureLines.shown(text,both).size());
        List<PictureLines.Picture> one=PictureLines.shown(text,Collections.singleton(ID2));
        assertEquals(1,one.size());assertEquals(ID2,one.get(0).id);assertEquals(1,one.get(0).line);
        assertTrue(PictureLines.shown(text,Collections.emptySet()).isEmpty());
        assertTrue(PictureLines.shown(text,null).isEmpty());
        assertTrue(PictureLines.shown(text,Collections.singleton("other")).isEmpty());
    }

    @Test public void aPictureLineIsNeverABoxNorATab() {
        assertFalse(Boxes.any(P));assertFalse(Sections.isLine(P));
        Boxes.Tab tab=Boxes.of("Groceries\n"+P+"\n⌖ 3 60 Budget");
        assertEquals("Groceries\n"+P,tab.page);
        assertEquals(1,PictureLines.in(tab.page).size());
    }

    // Putting in at the cursor.

    private static void inserts(String text,int caret,String want,int wantCaret,int wantLine) {
        PictureLines.Edit e=PictureLines.insert(text,caret,beach());
        assertEquals(text+" at "+caret,want,e.text);
        assertEquals(text+" at "+caret+" caret",wantCaret,e.caret);
        assertEquals(text+" at "+caret+" line",wantLine,e.line);
        assertEquals(beach(),PictureLines.at(e.text,e.line));
        // Never inside a picture's line: at most just before one (put in above a picture at its line's start).
        int on=PictureLines.lineOf(e.text,e.caret);
        if(PictureLines.at(e.text,on)!=null)assertTrue("the cursor is never inside a picture's line",e.caret==0||e.text.charAt(e.caret-1)=='\n');
    }

    @Test public void putInOnAnEmptyPage() {
        inserts("",0,P+"\n",P.length()+1,0);
        inserts(null,0,P+"\n",P.length()+1,0);
    }

    @Test public void putInAtTheStartOfALine() {
        inserts("abc",0,P+"\nabc",P.length()+1,0);
        inserts("one\ntwo",4,"one\n"+P+"\ntwo",4+P.length()+1,1);
        inserts("one\r\ntwo",5,"one\r\n"+P+"\r\ntwo",5+P.length()+2,1);
        inserts("a\n\nb",2,"a\n"+P+"\n\nb",2+P.length()+1,1);
        inserts("abc\n",4,"abc\n"+P+"\n",4+P.length()+1,1);
    }

    @Test public void putInInTheMiddleOfALine() {
        inserts("abcdef",3,"abc\n"+P+"\ndef",3+1+P.length()+1,1);
        inserts("x\nabcdef\ny",5,"x\nabc\n"+P+"\ndef\ny",5+1+P.length()+1,2);
        inserts("abc\r\ndef",1,"a\r\n"+P+"\r\nbc\r\ndef",1+2+P.length()+2,1);
    }

    @Test public void putInAtTheEndOfALine() {
        inserts("abc",3,"abc\n"+P+"\n",3+1+P.length()+1,1);
        inserts("abc\ndef",3,"abc\n"+P+"\ndef",3+1+P.length()+1,1);
        inserts("abc\r\ndef",3,"abc\r\n"+P+"\r\ndef",3+2+P.length()+2,1);
        inserts("abc\n\ndef",3,"abc\n"+P+"\n\ndef",3+1+P.length()+1,1);
    }

    @Test public void putInWithTheCursorOnAPictureGoesAfterIt() {
        String text=P2+"\nnext";
        inserts(text,3,P2+"\n"+P+"\nnext",P2.length()+1+P.length()+1,1);
        inserts(text,P2.length(),P2+"\n"+P+"\nnext",P2.length()+1+P.length()+1,1);
        inserts(P2,2,P2+"\n"+P+"\n",P2.length()+1+P.length()+1,1);
        inserts(text,0,P+"\n"+P2+"\nnext",P.length()+1,0);
    }

    @Test public void putInOutOfRangeCursorIsKeptWithin() {
        inserts("ab",-5,P+"\nab",P.length()+1,0);
        inserts("ab",99,"ab\n"+P+"\n","ab\n".length()+P.length()+1,1);
        inserts("ab\r\n",3,"ab\r\n"+P+"\r\n","ab\r\n".length()+P.length()+2,1);
    }

    // Taking out.

    @Test public void takenOutEveryOtherLetterStays() {
        assertEquals("abc\ndef",PictureLines.remove("abc\n"+P+"\ndef",1).text);
        assertEquals(4,PictureLines.remove("abc\n"+P+"\ndef",1).caret);
        assertEquals(-1,PictureLines.remove("abc\n"+P+"\ndef",1).line);
        assertEquals("def",PictureLines.remove(P+"\ndef",0).text);
        assertEquals(0,PictureLines.remove(P+"\ndef",0).caret);
        assertEquals("abc",PictureLines.remove("abc\n"+P,1).text);
        assertEquals(3,PictureLines.remove("abc\n"+P,1).caret);
        assertEquals("",PictureLines.remove(P,0).text);
        assertEquals("",PictureLines.remove(P+"\n",0).text);
        assertEquals("abc\r\ndef",PictureLines.remove("abc\r\n"+P+"\r\ndef",1).text);
        assertEquals("abc",PictureLines.remove("abc\r\n"+P,1).text);
        assertEquals("a\n\nb",PictureLines.remove("a\n\n"+P+"\nb",2).text);
        assertEquals("a\n",PictureLines.remove("a\n\n"+P,2).text);
        assertEquals("only that one",P+"\n"+P2,PictureLines.remove(P+"\n"+P+"\n"+P2,1).text);
        assertNull("words are not taken out",PictureLines.remove("abc\n"+P,0));
        assertNull(PictureLines.remove("abc\n"+P,2));
    }

    @Test public void putInThenTakenOutLeavesTheLinesAsTheyWere() {
        for(String s:new String[]{"","abc","abc\ndef","a\n\nb","abc\r\ndef","abc\n"}) {
            for(int c=0;c<=s.length();c++) {
                PictureLines.Edit in=PictureLines.insert(s,c,beach());
                String out=PictureLines.remove(in.text,in.line).text;
                // The picture's own line goes; a line it split stays split, and nothing else differs.
                assertEquals(s+" at "+c,LineEnds.plain(s).replace("\n",""),LineEnds.plain(out).replace("\n",""));
                assertFalse(PictureLines.any(out));
            }
        }
        assertEquals("abc",PictureLines.remove(PictureLines.insert("abc",0,beach()).text,0).text);
        assertEquals("abc\n",PictureLines.remove(PictureLines.insert("abc",3,beach()).text,1).text);
        assertEquals("abc\ndef",PictureLines.remove(PictureLines.insert("abc\ndef",3,beach()).text,1).text);
        assertEquals("abc\ndef",PictureLines.remove(PictureLines.insert("abc\ndef",4,beach()).text,1).text);
    }

    // The keys beside a picture.

    @Test public void backspaceJustAfterAPictureTakesItOut() {
        String text="abc\n"+P+"\ndef";
        int after=text.indexOf("def");
        PictureLines.Edit e=PictureLines.backspace(text,after);
        assertEquals("abc\ndef",e.text);assertEquals(4,e.caret);
        assertEquals(PictureLines.remove(text,1).text,e.text);
        // On the picture line past its start (a cursor the app let land at its end): that picture.
        assertEquals("abc\ndef",PictureLines.backspace(text,4+P.length()).text);
        assertEquals("abc\ndef",PictureLines.backspace(text,6).text);
        assertEquals("abc",PictureLines.backspace("abc\n"+P,("abc\n"+P).length()).text);
        assertEquals(3,PictureLines.backspace("abc\n"+P,("abc\n"+P).length()).caret);
        assertEquals("def",PictureLines.backspace(P+"\ndef",P.length()+1).text);
        assertEquals(0,PictureLines.backspace(P+"\ndef",P.length()+1).caret);
        assertEquals("abc\r\ndef",PictureLines.backspace("abc\r\n"+P+"\r\ndef",5+P.length()+2).text);
        assertNull("words beside words do as usual",PictureLines.backspace(text,2));
        assertNull(PictureLines.backspace(text,after+1));
        assertNull(PictureLines.backspace(text,0));
    }

    @Test public void backspaceAtThePictureStartNeverJoinsItToWords() {
        String text="abc\n"+P+"\ndef";
        PictureLines.Edit e=PictureLines.backspace(text,4);
        assertEquals("unchanged",text,e.text);assertEquals("to the end of the words above",3,e.caret);
        PictureLines.Edit empty=PictureLines.backspace("abc\n\n"+P,5);
        assertEquals("an empty line above goes","abc\n"+P,empty.text);assertEquals(4,empty.caret);assertEquals(1,empty.line);
        assertEquals(P,PictureLines.backspace("\n"+P,1).text);
        assertEquals("abc\r\n"+P,PictureLines.backspace("abc\r\n\r\n"+P,7).text);
        assertNull("first line, nothing above",PictureLines.backspace(P,0));
        assertEquals("a picture just after a picture",P2+"\nx",PictureLines.backspace(P+"\n"+P2+"\nx",P.length()+1).text);
    }

    @Test public void deleteJustBeforeAPictureTakesItOut() {
        String text="abc\n"+P+"\ndef";
        PictureLines.Edit e=PictureLines.delete(text,3);
        assertEquals("abc\ndef",e.text);assertEquals(3,e.caret);
        assertEquals(PictureLines.remove(text,1).text,e.text);
        assertEquals("on the picture line before its end","abc\ndef",PictureLines.delete(text,4).text);
        assertEquals(4,PictureLines.delete(text,4).caret);
        assertEquals("abc",PictureLines.delete("abc\n"+P,3).text);assertEquals(3,PictureLines.delete("abc\n"+P,3).caret);
        assertEquals("abc",PictureLines.delete("abc\r\n"+P,3).text);
        assertEquals("abc\r\ndef",PictureLines.delete("abc\r\n"+P+"\r\ndef",3).text);
        assertEquals("def",PictureLines.delete(P+"\ndef",0).text);
        assertEquals("",PictureLines.delete(P,0).text);
        assertNull(PictureLines.delete(text,1));
        assertNull(PictureLines.delete(text,text.length()));
        assertNull(PictureLines.delete("abc",3));
    }

    @Test public void deleteAtThePictureEndNeverJoinsWordsToIt() {
        String text="abc\n"+P+"\ndef";
        PictureLines.Edit e=PictureLines.delete(text,4+P.length());
        assertEquals("unchanged",text,e.text);assertEquals("to the start of the words under",text.indexOf("def"),e.caret);
        PictureLines.Edit empty=PictureLines.delete(P+"\n\ndef",P.length());
        assertEquals("an empty line under goes",P+"\ndef",empty.text);assertEquals(P.length(),empty.caret);
        assertEquals(P,PictureLines.delete(P+"\n",P.length()).text);
        assertEquals(P+"\r\ndef",PictureLines.delete(P+"\r\n\r\ndef",P.length()).text);
        assertNull("last line, nothing under",PictureLines.delete(P,P.length()));
        assertEquals("a picture just before a picture",P+"\nx",PictureLines.delete(P+"\n"+P2+"\nx",P.length()).text);
    }

    // Moving and changing.

    @Test public void movedUpAndDownALine() {
        String text="one\n"+P+"\ntwo";
        PictureLines.Edit up=PictureLines.move(text,1,-1,0);
        assertEquals(P+"\none\ntwo",up.text);assertEquals(0,up.line);
        PictureLines.Edit down=PictureLines.move(text,1,1,0);
        assertEquals("one\ntwo\n"+P,down.text);assertEquals(2,down.line);
        assertEquals(text,PictureLines.move(up.text,0,1,0).text);
        assertNull("already first",PictureLines.move(up.text,0,-1,0));
        assertNull("already last",PictureLines.move(down.text,2,1,0));
        assertNull("one line only",PictureLines.move(text,1,2,0));
        assertEquals("each line keeps its own end","one\r\ntwo\n"+P+"\r\nx",PictureLines.move("one\r\n"+P+"\ntwo\r\nx",1,1,0).text);
        assertEquals("past an empty line","\n"+P+"\nx",PictureLines.move(P+"\n\nx",0,1,0).text);
        // The cursor stays on its letters.
        int onTwo=text.indexOf("two")+1;
        PictureLines.Edit kept=PictureLines.move(text,1,1,onTwo);
        assertEquals("w",String.valueOf(kept.text.charAt(kept.caret)));
        assertEquals(1,PictureLines.move(text,1,-1,1).caret-P.length()-1);
        assertEquals("before both, as it was",0,PictureLines.move("x\none\n"+P,2,-1,0).caret);
        String last="one\n"+P+"\ntwo\nend";
        assertEquals("after both, as it was",last.length(),PictureLines.move(last,1,1,last.length()).caret);
    }

    @Test public void changedWiderOrSaying() {
        String text="a\n"+P+"\nb";
        PictureLines.Edit e=PictureLines.put(text,1,beach().smaller(),text.length());
        assertEquals("a\n![Beach](mininotes:file/"+ID+"?w=50)\nb",e.text);
        assertEquals("a cursor after it moves with it",e.text.length(),e.caret);
        assertEquals(1,e.line);
        assertEquals(0,PictureLines.put(text,1,beach().smaller(),0).caret);
        assertEquals("a\n![Sea](mininotes:file/"+ID+"?w=100)\nb",PictureLines.put(text,1,PictureLines.at(text,1).saying("Sea"),0).text);
        assertEquals("a\r\n![Beach](mininotes:file/"+ID+"?w=33)\r\nb",PictureLines.put("a\r\n"+P+"\r\nb",1,beach().wide(33),0).text);
        assertNull(PictureLines.put(text,0,beach(),0));
        assertNull(PictureLines.put(text,1,null,0));
    }

    // As words.

    @Test public void sentAsWords() {
        String text="Trip\n"+P+"\r\nmore\n"+P2;
        assertEquals("Trip\n[picture: Beach]\r\nmore\n[picture: Dog]",PictureLines.plain(text,SAID));
        assertEquals("Trip\n[image : Beach]\r\nmore\n[image : Dog]",PictureLines.plain(text,"[image : {0}]"));
        assertEquals("a template without {0} falls back to the English","[picture: Beach]",PictureLines.plain(P,"broken"));
        assertEquals("[picture: Beach]",PictureLines.plain(P,null));
        assertEquals("words that say {0} are not filled twice","[picture: {0}]",PictureLines.plain("![{0}](mininotes:file/"+ID+")",SAID));
        assertEquals("a picture whose file is not here is words all the same","[picture: Beach]",PictureLines.plain(P,SAID));
    }

    @Test public void aWholeNoteAsWordsKeepsTabsAndBoxes() {
        String note="Intro\n"+P+"\n=== Trip ===\nDay one\n"+P2+"\n⌖ 2 60 Budget\n=== Last ===\nend";
        assertEquals("Intro\n[picture: Beach]\n=== Trip ===\nDay one\n[picture: Dog]\nBudget\n=== Last ===\nend",PictureLines.plainNote(note,SAID));
        assertEquals(Boxes.plainNote(PictureLines.plain(note,SAID)),PictureLines.plain(Boxes.plainNote(note),SAID));
        // Home's preview: the page's words with the picture as its words, a box's words only where the page has none.
        assertEquals("Intro\n[picture: Beach]\n=== Trip ===\nDay one\n[picture: Dog]\n=== Last ===\nend",PictureLines.seenNote(note,SAID));
        assertEquals("=== A ===\nonly",PictureLines.seenNote("=== A ===\n⌖ 1 1 only",SAID));
    }

    @Test public void wordsFromAFileName() {
        assertEquals("Beach",PictureLines.wordsFor("Beach.jpg"));
        assertEquals("IMG_2041",PictureLines.wordsFor("IMG_2041.HEIC"));
        assertEquals("photo.tar",PictureLines.wordsFor("photo.tar.gz"));
        assertEquals("no ending",PictureLines.wordsFor("no ending"));
        assertEquals(".png",PictureLines.wordsFor(".png"));
        assertEquals("Holiday",PictureLines.wordsFor("C:\\Users\\x\\Pictures\\Holiday.png"));
        assertEquals("Holiday",PictureLines.wordsFor("/sdcard/DCIM/Holiday.png"));
        assertEquals("Plage (1)",PictureLines.wordsFor("Plage [1].png"));
        assertEquals("trimmed",PictureLines.wordsFor("  trimmed  .png"));
        assertEquals("",PictureLines.wordsFor(null));
        assertEquals("",PictureLines.wordsFor(""));
        String w=PictureLines.wordsFor("we[ird]\\na\nme.jpg");
        assertTrue(PictureLines.isLine(PictureLines.line(pic(w,ID,100))));
    }
}
