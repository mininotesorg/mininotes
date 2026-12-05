// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Only what changed in a note, sent in place of the whole of it (decision 320; the owner, 2026-11-03).
 *
 * <p>A note went whole at every revision: a line typed into a note of 90,000 characters sent all 90,000 again, to every
 * device that has it, through relays and carriers. What changed is the stretches of lines {@link Merge} already reads a
 * side's writing as. Only against a text both devices are known to hold exactly: the revision the other device confirmed it
 * took ({@link NoteStore#agreedAt}), kept here word for word. The far end rebuilds the whole text from its own copy of that
 * text and then goes on exactly as with a whole note: weighed, merged, kept as a version, answered.
 *
 * <p>Nothing is guessed. The SHA-256 of the text it was made against travels, so the far end finds its copy of it by what
 * it says rather than by a number two devices may use for two texts; and that of the text rebuilt, which must match. Where
 * either does not, nothing is taken and the whole note is asked for (see {@link #onto}).
 *
 * <p>A changed line went whole, so a word typed into a paragraph of 5,000 characters sent 5,000 characters again. To a
 * device that has said it reads one ({@link Receipt#CHANGES_INSIDE}), a stretch may instead go as a {@link Piece}: how much of
 * the base's lines it keeps at the start and at the end, and the words between (decision 356; the owner, 2026-11-17). Only
 * where that is smaller; the two SHA-256 guard it exactly as they guard lines.
 *
 * <p>Holds no Android types, so what it makes and takes is unit tested without a device.
 */
final class Delta {

    /** What says a change follows, in a parcel's tail (see {@link Parcel#open}): "MND1". */
    static final int MARK=0x4d4e4431;
    /**
     * What says a change follows some of whose stretches are pieces of lines (decision 356): "MND2". Only ever sealed for a
     * device that has said it reads one ({@link Receipt#CHANGES_INSIDE}). A build that knows only {@link #MARK} stops at a mark
     * it does not know; the body being {@link #IN_TAIL}, it then refuses the change and asks for the whole note, and never
     * takes anything of it. A change with no piece in it still goes behind {@link #MARK}, byte for byte as before.
     */
    static final int INSIDE_MARK=0x4d4e4432;
    /**
     * Said in place of a stretch's count of lines: a {@link Piece} follows. Below 0, so a reader of {@link #MARK} that ever met
     * it would refuse the whole change rather than read it as lines.
     */
    static final int PIECE=-1;
    /**
     * The body of a parcel that carries a change instead (see {@link Parcel#asChange}): no note typed or pasted holds a NUL,
     * so a reader that finds this and no change it can read refuses it rather than taking these few characters as the note.
     */
    static final String IN_TAIL="\u0000MND1";
    /** Below this many bytes a note goes whole: a change saves too little to be worth a second way of reading it. */
    static final int WORTH_FROM=2048;
    /** The most stretches one change may say: a stranger cannot make a reader allocate more. */
    static final int STRETCHES_MOST=100_000;
    /**
     * The most cells the line by line comparison may fill ({@link Merge#changes} is lines times lines): past it, the lines
     * between the first and last that changed are said as one stretch, which is still exact, only larger.
     */
    static final long CELLS_MOST=4_000_000L;

    /** The revision it was made against, as the sender counts it: where the far end looks first for its copy. */
    final long base;
    /** The SHA-256 of the text it was made against, and of the text it makes. */
    final byte[] baseSha, sha;
    /**
     * The stretches of the base's lines replaced, in order and never overlapping. A stretch said as a {@link Piece} has no
     * lines here: its piece, at the same place in {@link #pieces}, says what it becomes.
     */
    final List<Merge.Change> stretches;
    /** Null where every stretch is said as lines; otherwise one per stretch, null for a stretch said as lines (decision 356). */
    final List<Piece> pieces;

    private Delta(long base,byte[] baseSha,byte[] sha,List<Merge.Change> stretches,List<Piece> pieces) {
        this.base=base;this.baseSha=baseSha;this.sha=sha;this.stretches=stretches;this.pieces=pieces;
    }

    /**
     * A stretch's lines said by what they keep of the base's (decision 356): its base lines joined by "\n", the first
     * {@code keep} and the last {@code keepEnd} characters of that kept, and {@code middle} put between. What that makes, split
     * at each "\n", is its lines. Only for a stretch that replaces at least one base line with at least one line, so a stretch
     * of no lines and one of one empty line are never confused.
     */
    static final class Piece {
        final int keep,keepEnd; final String middle;
        Piece(int keep,int keepEnd,String middle){this.keep=keep;this.keepEnd=keepEnd;this.middle=middle;}

        /**
         * The piece that makes {@code is} from {@code was}: the longest start and end both share, never overlapping, and never
         * cutting a character outside the 16 bit range in two (the middle travels as UTF-8, which cannot carry half of one).
         */
        static Piece of(String was,String is) {
            int most=Math.min(was.length(),is.length());
            int keep=0;
            while(keep<most&&was.charAt(keep)==is.charAt(keep))keep++;
            if(keep>0&&Character.isHighSurrogate(is.charAt(keep-1)))keep--;
            int keepEnd=0;
            while(keepEnd<most-keep&&was.charAt(was.length()-1-keepEnd)==is.charAt(is.length()-1-keepEnd))keepEnd++;
            if(keepEnd>0&&Character.isLowSurrogate(is.charAt(is.length()-keepEnd)))keepEnd--;
            return new Piece(keep,keepEnd,is.substring(keep,is.length()-keepEnd));
        }

        /** The lines it makes of these base lines, or null where it does not fit them. */
        List<String> onto(List<String> lines) {
            if(lines.isEmpty()||keep<0||keepEnd<0)return null;
            String was=String.join("\n",lines);
            if((long)keep+keepEnd>was.length())return null;
            String is=was.substring(0,keep)+middle+was.substring(was.length()-keepEnd);
            return Arrays.asList(is.split("\n",-1));
        }

        /** Its bytes in a parcel, its stretch's from and to and {@link #PIECE} included. */
        int size(){return 4+4+4+4+4+4+middle.getBytes(StandardCharsets.UTF_8).length;}
    }

    /**
     * What goes to one device instead of the whole note, or null where the whole note goes: the device has not said it reads
     * changes (a build from before is the one that has said nothing), the whole is asked for (Sync, or a device that could not
     * rebuild one), they have confirmed no revision yet (the first time), the text of that revision is not kept here exactly,
     * or the change would not be clearly smaller.
     *
     * @param agreed the revision the device last confirmed it took, 0 where none
     * @param base   this device's exact copy of that revision, or null where none is kept
     */
    static Delta going(boolean readsChanges,boolean whole,long agreed,String base,String now) {
        return going(readsChanges,false,whole,agreed,base,now);
    }

    /**
     * The same, and where {@code readsInside} (the device has said {@link Receipt#CHANGES_INSIDE}) its stretches may be pieces
     * of lines where that is smaller (decision 356). Never for a device that has not said it reads changes at all.
     */
    static Delta going(boolean readsChanges,boolean readsInside,boolean whole,long agreed,String base,String now) {
        if(!readsChanges||whole||agreed<=0||base==null||now==null)return null;
        return worth(base,agreed,now,readsInside);
    }

    /** A change from {@code base} to {@code now}, or null where it would not be clearly smaller than {@code now} whole. */
    static Delta worth(String base,long baseRevision,String now) {
        return worth(base,baseRevision,now,false);
    }

    /** The same, its stretches pieces of lines where that is smaller and {@code inside} (decision 356). */
    static Delta worth(String base,long baseRevision,String now,boolean inside) {
        int whole=now.getBytes(StandardCharsets.UTF_8).length;
        if(whole<WORTH_FROM)return null;
        Delta change=between(base,baseRevision,now,inside);
        // Clearly smaller: at most half. Near the whole, the whole is the simpler thing to send and to read.
        return change.size()*2<=whole?change:null;
    }

    /** The change from {@code base} to {@code now}, however big. */
    static Delta between(String base,long baseRevision,String now) {
        return between(base,baseRevision,now,false);
    }

    /**
     * The same, and where {@code inside}, each stretch said as a {@link Piece} where that takes fewer bytes than its lines
     * (decision 356): a word typed into a long paragraph is the word, not the paragraph.
     */
    static Delta between(String base,long baseRevision,String now,boolean inside) {
        List<String> old=Merge.lines(base), lines=Merge.lines(now);
        // The lines both start and end with are left out of the comparison: a line typed into a long note is one stretch,
        // found without comparing every line with every other.
        int head=0;
        while(head<old.size()&&head<lines.size()&&old.get(head).equals(lines.get(head)))head++;
        int tail=0;
        while(tail<old.size()-head&&tail<lines.size()-head
            &&old.get(old.size()-1-tail).equals(lines.get(lines.size()-1-tail)))tail++;
        List<String> was=old.subList(head,old.size()-tail), is=lines.subList(head,lines.size()-tail);
        List<Merge.Change> stretches=new ArrayList<>();
        if(!was.isEmpty()||!is.isEmpty()) {
            if((long)(was.size()+1)*(is.size()+1)>CELLS_MOST)
                stretches.add(new Merge.Change(head,head+was.size(),new ArrayList<>(is)));
            else for(Merge.Change one:Merge.changes(new ArrayList<>(was),new ArrayList<>(is)))
                stretches.add(new Merge.Change(head+one.from,head+one.to,one.said));
        }
        List<Piece> pieces=inside?pieced(old,stretches):null;
        if(pieces!=null)for(int at=0;at<stretches.size();at++)if(pieces.get(at)!=null) {
            Merge.Change one=stretches.get(at);
            stretches.set(at,new Merge.Change(one.from,one.to,Collections.<String>emptyList()));
        }
        return new Delta(baseRevision,sha(base),sha(now),stretches,pieces);
    }

    /** A piece for each stretch it makes smaller, null for the others; null where it makes none smaller. */
    private static List<Piece> pieced(List<String> old,List<Merge.Change> stretches) {
        List<Piece> pieces=new ArrayList<>(stretches.size());
        boolean any=false;
        for(Merge.Change one:stretches) {
            Piece piece=null;
            if(one.to>one.from&&!one.said.isEmpty()) {
                Piece maybe=Piece.of(String.join("\n",old.subList(one.from,one.to)),String.join("\n",one.said));
                if(maybe.size()<linesSize(one))piece=maybe;
            }
            any|=piece!=null;
            pieces.add(piece);
        }
        return any?pieces:null;
    }

    /** A stretch's bytes in a parcel said as lines. */
    private static int linesSize(Merge.Change one) {
        int bytes=12;
        for(String line:one.said)bytes+=4+line.getBytes(StandardCharsets.UTF_8).length;
        return bytes;
    }

    /** The mark it is written behind: {@link #INSIDE_MARK} only where it holds a piece, so a change of lines reads as before. */
    int mark(){return pieces==null?MARK:INSIDE_MARK;}

    /**
     * The whole text, rebuilt from this device's copy of the base, or null where it cannot be, and then nothing may be taken
     * and the whole note is to be asked for: the copy is not the text it was made against, a stretch does not fit it, or what
     * it makes is not, to the last byte, what the sender has.
     */
    String onto(String base) {
        if(base==null||!Arrays.equals(sha(base),baseSha))return null;
        List<String> old=Merge.lines(base), out=new ArrayList<>();
        int at=0;
        for(int which=0;which<stretches.size();which++) {
            Merge.Change one=stretches.get(which);
            Piece piece=pieces==null?null:pieces.get(which);
            if(one.from<at||one.to<one.from||one.to>old.size())return null;
            out.addAll(old.subList(at,one.from));
            if(piece==null)out.addAll(one.said);
            else {
                List<String> made=piece.onto(old.subList(one.from,one.to));
                if(made==null)return null;
                out.addAll(made);
            }
            at=one.to;
        }
        out.addAll(old.subList(at,old.size()));
        String text=String.join("\n",out);
        return Arrays.equals(sha(text),sha)?text:null;
    }

    /** How many bytes it takes in a parcel, its mark included. */
    int size() {
        int bytes=4+8+32+32+4;
        for(int which=0;which<stretches.size();which++) {
            Piece piece=pieces==null?null:pieces.get(which);
            bytes+=piece==null?linesSize(stretches.get(which)):piece.size();
        }
        return bytes;
    }

    /**
     * Written after its {@link #mark}: the base revision, the two SHA-256, then each stretch: its from and to, then either its
     * count of lines and their words, or {@link #PIECE}, what it keeps at the start and at the end, and the words between.
     */
    void write(DataOutputStream out) throws IOException {
        out.writeLong(base);out.write(baseSha);out.write(sha);
        out.writeInt(stretches.size());
        for(int which=0;which<stretches.size();which++) {
            Merge.Change one=stretches.get(which);
            Piece piece=pieces==null?null:pieces.get(which);
            out.writeInt(one.from);out.writeInt(one.to);
            if(piece!=null) {
                out.writeInt(PIECE);out.writeInt(piece.keep);out.writeInt(piece.keepEnd);
                Parcel.put(out,piece.middle,Parcel.TEXT_MOST);
                continue;
            }
            out.writeInt(one.said.size());
            for(String line:one.said)Parcel.put(out,line,Parcel.TEXT_MOST);
        }
    }

    /** One read behind {@link #MARK}, its mark read already: lines only, so a {@link #PIECE} is refused. */
    static Delta read(DataInputStream in) {
        return read(in,false);
    }

    /**
     * One read, its mark read already; null where it does not read whole: half a change is no change. A {@link #PIECE} is read
     * only where {@code inside} (behind {@link #INSIDE_MARK}); behind {@link #MARK} it is refused as any count below 0 is.
     */
    static Delta read(DataInputStream in,boolean inside) {
        try {
            long base=in.readLong();
            byte[] baseSha=new byte[32], sha=new byte[32];
            in.readFully(baseSha);in.readFully(sha);
            int many=in.readInt();
            if(many<0||many>STRETCHES_MOST)return null;
            List<Merge.Change> stretches=new ArrayList<>(Math.min(many,1024));
            List<Piece> pieces=inside?new ArrayList<Piece>(Math.min(many,1024)):null;
            boolean anyPiece=false;
            long words=0;
            for(int at=0;at<many;at++) {
                int from=in.readInt(), to=in.readInt(), lines=in.readInt();
                if(inside&&lines==PIECE) {
                    int keep=in.readInt(), keepEnd=in.readInt();
                    if(from<0||to<=from||keep<0||keepEnd<0)return null;
                    String middle=Parcel.get(in,Parcel.TEXT_MOST);
                    words+=middle.length();
                    if(words>Parcel.TEXT_MOST)return null;
                    stretches.add(new Merge.Change(from,to,Collections.<String>emptyList()));
                    pieces.add(new Piece(keep,keepEnd,middle));
                    anyPiece=true;
                    continue;
                }
                if(from<0||to<from||lines<0||lines>in.available()/4)return null;
                List<String> said=new ArrayList<>(Math.min(lines,1024));
                for(int line=0;line<lines;line++) {
                    String one=Parcel.get(in,Parcel.TEXT_MOST);
                    words+=one.length();
                    if(words>Parcel.TEXT_MOST)return null;
                    said.add(one);
                }
                stretches.add(new Merge.Change(from,to,said));
                if(pieces!=null)pieces.add(null);
            }
            return new Delta(base,baseSha,sha,stretches,anyPiece?pieces:null);
        } catch(IOException | IllegalArgumentException damaged){return null;}
    }

    /** The SHA-256 of a text, as UTF-8. */
    static byte[] sha(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest((text==null?"":text).getBytes(StandardCharsets.UTF_8));
        } catch(Exception noDigest) {
            // Cannot happen: SHA-256 is required of every Java. Named rather than swallowed, as in Parcel.localId.
            throw new IllegalStateException("SHA-256 is missing",noDigest);
        }
    }
}
