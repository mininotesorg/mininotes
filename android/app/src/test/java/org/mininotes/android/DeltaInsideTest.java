package org.mininotes.android;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/**
 * A change inside a line (decision 356; the owner, 2026-11-17): a word typed into a long paragraph goes as the word and where
 * it goes, not the paragraph. Rebuilt to the very text over many shapes, never larger than the same change in whole lines,
 * refused on a wrong base, refused cleanly by a reader that knows only whole lines, and only ever made for a device that said
 * it reads it. Synthetic text only.
 */
public class DeltaInsideTest {

    /** One paragraph, no line break, about {@code characters} long. */
    private static String paragraph(int characters) {
        StringBuilder out=new StringBuilder();
        for(int sentence=1;out.length()<characters;sentence++)
            out.append("Sentence ").append(sentence).append(" is about the garden, the letters and the shopping. ");
        return out.toString();
    }

    private static Parcel.Sent whole(String body) {
        List<Parcel.Step> path=Collections.singletonList(new Parcel.Step("c1","Home things","",Tint.NONE,0L));
        return new Parcel.Sent("c1","Home things","","","A note",body,true,Collections.<Parcel.Member>emptyList(),"","",
            true,5L,true,new ArrayList<Enclosure.Listed>(),1L,Collections.<String>emptyList(),path,"",null);
    }

    /** The change made into a parcel, sealed as bytes, opened again and rebuilt onto the base. */
    private static String throughAParcel(Delta change,String base) throws Exception {
        Parcel.Sent read=Parcel.open(Parcel.wrap(Parcel.asChange(whole("unused"),change),Envelope.MAX_TEXT));
        assertNotNull(read);
        assertTrue(read.changeSaid);
        assertNotNull("the change reads whole",read.change);
        assertEquals(change.mark(),read.change.mark());
        return read.change.onto(base);
    }

    private static byte[] written(Delta change) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(change.mark());change.write(out);out.flush();
        return bytes.toByteArray();
    }

    private static int indexOf(byte[] in,byte[] what) {
        outer: for(int at=0;at+what.length<=in.length;at++) {
            for(int one=0;one<what.length;one++)if(in[at+one]!=what[one])continue outer;
            return at;
        }
        return -1;
    }

    private static final String LONG=paragraph(5000), MID=LONG.substring(0,2500), END=LONG.substring(2500);

    private static final String[][] SHAPES={
        // A word typed, taken out, replaced inside one long line.
        {LONG,MID+"and the bread "+END},
        {LONG,MID+END.substring(40)},
        {LONG,MID+"XYZ"+END.substring(10)},
        // At its very start and very end.
        {LONG,"Today: "+LONG},
        {LONG,LONG+" The end."},
        {LONG,LONG.substring(9)},
        {LONG,LONG.substring(0,LONG.length()-9)},
        // A line break typed into it, and one taken out.
        {LONG,MID+"\n"+END},
        {MID+"\n"+END,LONG},
        // Several long lines, changes far apart, lines added and removed around them.
        {LONG+"\n"+LONG+"\n"+LONG,MID+"one "+END+"\n"+LONG+"\n"+MID+"three "+END},
        {LONG+"\nshort\n"+LONG,MID+"one "+END+"\n"+LONG},
        {"top\n"+LONG+"\nbottom","top\nnew line\n"+MID+"x"+END+"\nbottom\nmore"},
        {LONG,"first\n"+LONG.replace("garden","Garden")},
        // Accents, other scripts and characters beyond 16 bits, next to and inside what changed.
        {"é東🌱"+LONG+"🌱","é東🌱🌿"+LONG+"🌱"},
        {LONG+"a🌱b"+LONG,LONG+"a🌿b"+LONG},
        {LONG+"🌱🌱"+LONG,LONG+"🌱"+LONG},
        {LONG+"🌱"+LONG,LONG+"🌱🌱"+LONG},
        {"東京"+LONG,"東都"+LONG},
        // Returns kept before each line's end.
        {LONG+"\r\n"+LONG+"\r\n",MID+"typed"+END+"\r\n"+LONG+"\r\n"},
        {LONG+"\r\n"+LONG,LONG+"\r\r\n"+LONG},
        {LONG+"\r\n"+LONG,LONG+"\n"+LONG},
        {LONG+"\r\n"+LONG,LONG+LONG},
        // Repeats, where the shared start and end could overlap.
        {"aaaaaaaaaa"+LONG,"aaaaaaaaaaa"+LONG},
        {LONG+"aaaa",LONG+"aaaaaaaa"},
        {LONG+LONG,LONG},
        // Empty lines, nothing at all, and nothing changed.
        {LONG+"\n\n"+LONG,LONG+"\n\n\n"+LONG},
        {"",LONG},
        {LONG,""},
        {LONG,LONG},
    };

    @Test public void everyShapeIsRebuiltToTheVeryTextHereAndThroughAParcel() throws Exception {
        for(String[] one:SHAPES) {
            Delta change=Delta.between(one[0],4L,one[1],true);
            assertEquals(one[1],change.onto(one[0]));
            assertEquals(one[1],throughAParcel(change,one[0]));
        }
    }

    @Test public void neverLargerThanTheSameChangeInWholeLines() throws Exception {
        for(String[] one:SHAPES) {
            Delta inside=Delta.between(one[0],4L,one[1],true), lines=Delta.between(one[0],4L,one[1],false);
            assertTrue(inside.size()<=lines.size());
            if(inside.pieces!=null)assertTrue("a piece only where smaller",inside.size()<lines.size());
            else assertArrayEquals("no piece: byte for byte the change of lines",written(lines),written(inside));
            assertEquals("its size is what it writes",written(inside).length,inside.size());
        }
    }

    @Test public void aWordTypedIntoALongParagraphIsAFewBytes() throws Exception {
        String base=paragraph(5000)+"\n"+paragraph(5000), now=base.replaceFirst("Sentence 40 is","Sentence 40, at last, is");
        Delta change=Delta.going(true,true,false,6L,base,now);
        assertNotNull(change);
        assertEquals(Delta.INSIDE_MARK,change.mark());
        assertTrue("a change of "+change.size()+" bytes",change.size()<150);
        assertEquals(now,throughAParcel(change,base));
        // In whole lines the paragraph goes again, which is not clearly smaller: the whole note goes.
        assertNull(Delta.going(true,false,false,6L,base,now));
    }

    @Test public void onlyForADeviceThatSaidItReadsChangesInsideALine() {
        String base=paragraph(3000)+"\n"+paragraph(3000)+"\n"+paragraph(3000), now=base.replaceFirst("Sentence 7 ","Sentence seven ");
        assertNull("not said it reads changes at all",Delta.going(false,true,false,3L,base,now));
        assertNull("the whole asked for",Delta.going(true,true,true,3L,base,now));
        assertNull("nothing agreed",Delta.going(true,true,false,0L,base,now));
        Delta lines=Delta.going(true,false,false,3L,base,now);
        assertNotNull(lines);
        assertNull("not said it reads inside a line: lines only",lines.pieces);
        assertEquals(Delta.MARK,lines.mark());
        Delta older=Delta.going(true,false,3L,base,now);
        assertNull("the call from before makes lines only",older.pieces);
        Delta inside=Delta.going(true,true,false,3L,base,now);
        assertNotNull(inside.pieces);
        assertEquals(Delta.INSIDE_MARK,inside.mark());
        assertTrue(inside.size()<lines.size());
    }

    @Test public void aWrongBaseIsRefusedSoTheWholeIsAskedFor() throws Exception {
        String base=LONG+"\n"+LONG, now=MID+"typed "+END+"\n"+LONG;
        Delta change=Delta.between(base,9L,now,true);
        assertNotNull(change.pieces);
        assertNull("no copy here",change.onto(null));
        assertNull("one letter differs",change.onto(base.replace("Sentence 3 ","Sentence 3x")));
        assertNull("written here since",change.onto(base+"more"));
        assertNull("an empty note",change.onto(""));
        assertNull("the same lines, one shorter",change.onto(LONG.substring(1)+"\n"+LONG));
        assertEquals(now,change.onto(base));
    }

    @Test public void aPieceThatDoesNotFitItsLinesIsRefusedNotThrown() throws Exception {
        String base=LONG;
        byte[] baseSha=Delta.sha(base);
        // Kept start and end longer than the line, though the base is the right one.
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeLong(1L);out.write(baseSha);out.write(Delta.sha(base+"x"));
        out.writeInt(1);out.writeInt(0);out.writeInt(1);out.writeInt(Delta.PIECE);out.writeInt(LONG.length());out.writeInt(5);
        Parcel.put(out,"x",Parcel.TEXT_MOST);out.flush();
        Delta read=Delta.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),true);
        assertNotNull(read);
        assertNull(read.onto(base));
        // A piece of no lines, and a negative keep, do not read at all.
        for(int[] bad:new int[][]{{0,0,0,0},{0,1,-1,0},{0,1,0,-1},{1,0,0,0}}) {
            bytes.reset();
            out.writeLong(1L);out.write(baseSha);out.write(baseSha);
            out.writeInt(1);out.writeInt(bad[0]);out.writeInt(bad[1]);out.writeInt(Delta.PIECE);out.writeInt(bad[2]);out.writeInt(bad[3]);
            Parcel.put(out,"x",Parcel.TEXT_MOST);out.flush();
            assertNull(Arrays.toString(bad),Delta.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),true));
        }
    }

    @Test public void aReaderOfWholeLinesOnlyRefusesItCleanly() throws Exception {
        String base=LONG+"\n"+LONG, now=MID+"typed "+END+"\n"+LONG;
        Delta change=Delta.between(base,9L,now,true);
        assertEquals(Delta.INSIDE_MARK,change.mark());
        // Its words read as lines: refused, never taken as lines.
        byte[] payload=Arrays.copyOfRange(written(change),4,written(change).length);
        assertNull(Delta.read(new DataInputStream(new ByteArrayInputStream(payload))));
        assertNull(Delta.read(new DataInputStream(new ByteArrayInputStream(payload)),false));
        assertNotNull(Delta.read(new DataInputStream(new ByteArrayInputStream(payload)),true));

        byte[] parcel=Parcel.wrap(Parcel.asChange(whole(now),change),Envelope.MAX_TEXT);
        int mark=indexOf(parcel,"MND2".getBytes(StandardCharsets.US_ASCII));
        assertTrue(mark>0);
        // A build that knows only MND1 stops at a mark it does not know (as any unknown mark): the body says a change, so it is
        // refused and the whole asked for; and were its words ever read behind MND1, refused too.
        for(String instead:new String[]{"MNZ9","MND1"}) {
            byte[] old=parcel.clone();
            System.arraycopy(instead.getBytes(StandardCharsets.US_ASCII),0,old,mark,4);
            Parcel.Sent read=Parcel.open(old);
            assertNotNull(instead,read);
            assertTrue(instead,read.changeSaid);
            assertNull(instead,read.change);
            assertEquals(instead+": the body is no note's words",Delta.IN_TAIL,read.body);
        }
    }

    @Test public void cutShortItIsRefused() throws Exception {
        String base=LONG, now=MID+"typed "+END;
        byte[] parcel=Parcel.wrap(Parcel.asChange(whole(now),Delta.between(base,9L,now,true)),Envelope.MAX_TEXT);
        Parcel.Sent cut=Parcel.open(Arrays.copyOf(parcel,parcel.length-2));
        assertNotNull(cut);
        assertTrue(cut.changeSaid);
        assertNull(cut.change);
    }

    @Test public void manyRandomEditsAreRebuiltExactlyAndNeverLarger() throws Exception {
        Random random=new Random(356);
        String[] pieces={"a","b"," ","the ","é","東京","🌱","🌿","\n","\r\n","\r","x"};
        for(int round=0;round<400;round++) {
            StringBuilder base=new StringBuilder();
            int length=random.nextInt(4000);
            // Mostly long lines, some short ones.
            while(base.length()<length)base.append(random.nextInt(40)==0?"\n":pieces[random.nextInt(pieces.length)]);
            String was=base.toString(), now=was;
            for(int edits=1+random.nextInt(4);edits>0;edits--) {
                int at=boundary(now,random.nextInt(now.length()+1)), to=boundary(now,Math.min(now.length(),at+random.nextInt(30)));
                StringBuilder typed=new StringBuilder();
                for(int many=random.nextInt(6);many>0;many--)typed.append(pieces[random.nextInt(pieces.length)]);
                now=now.substring(0,at)+(random.nextBoolean()?typed.toString():"")+now.substring(Math.max(at,to));
            }
            Delta inside=Delta.between(was,2L,now,true), lines=Delta.between(was,2L,now,false);
            assertEquals("round "+round,now,inside.onto(was));
            assertEquals("round "+round,now,throughAParcel(inside,was));
            assertTrue("round "+round,inside.size()<=lines.size());
            assertEquals("round "+round,written(inside).length,inside.size());
        }
    }

    /** A place in the text that does not cut a character beyond 16 bits in two. */
    private static int boundary(String text,int at) {
        return at>0&&at<text.length()&&Character.isLowSurrogate(text.charAt(at))?at-1:at;
    }
}
