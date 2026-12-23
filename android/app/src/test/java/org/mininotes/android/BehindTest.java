package org.mininotes.android;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** What is remembered of a sender's list of the texts its note held, and what is said onward (see {@link Behind}). */
public class BehindTest {

    @Test public void whatIsHereNowIsNotBehindItselfAndEachIsKeptOnce() {
        assertEquals(List.of("b","c"),Behind.toKeep(Arrays.asList("a","b","b","","c",null),"a",48));
    }

    @Test public void noMoreIsKeptThanASenderMaySayAndNothingWhereItSaidNothing() {
        assertEquals(List.of("a","b"),Behind.toKeep(List.of("a","b","c"),"x",2));
        assertTrue(Behind.toKeep(null,"x",48).isEmpty());
    }

    @Test public void whatIsSaidOnwardIsWhatItSaysNowThenKeptAndToldInTurn() {
        assertEquals(List.of("now","k1","t1","k2","t2","k3"),
            Behind.history("now",List.of("k1","k2","k3"),List.of("t1","t2"),48));
    }

    @Test public void neitherAHundredKeptNorALongListToldLeavesTheOtherOut() {
        List<String> kept=new ArrayList<>(), told=new ArrayList<>();
        for(int at=0;at<100;at++){kept.add("k"+at);told.add("t"+at);}
        List<String> said=Behind.history("now",kept,told,48);
        assertEquals(48,said.size());
        assertTrue(said.contains("k0")&&said.contains("t0")&&said.contains("k20")&&said.contains("t20"));
    }

    @Test public void aTextBothKeptAndToldIsSaidOnceAndTheRestStillFillsTheList() {
        assertEquals(List.of("now","a","b","c"),Behind.history("now",List.of("a","b"),List.of("a","now","c"),48));
        assertEquals(List.of("t1","t2"),Behind.history(null,List.of(),List.of("t1","t2"),48));
    }
}
