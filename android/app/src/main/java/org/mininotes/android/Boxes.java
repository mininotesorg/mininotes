// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The blank sheet (decision 352, docs/SHEET.md): words written anywhere on the paper, in boxes (the owner, 2026-11-15: "we
 * should be able to click in the middle of a line and write there directly", not with spaces, and "we have to keep the note
 * light"). A box is kept in its tab's own text as one line, {@code ⌖ <row> <percent> <words>}, after the tab's words, the way
 * a tab is a line: sharing, merging, search, backups, history and the writers' colours need nothing new, and an older
 * Mininotes shows the line as it is.
 *
 * <p>Holds no Android types and no Swing: the phone and the PC read, write, shift and place boxes by these same rules, and
 * every rule is unit tested. Nothing here ever changes an ordinary note: a tab with no box line comes back letter for letter.
 *
 * <h2>For the apps</h2>
 * <ul>
 *   <li>{@link #any(String)}: whether a note or a tab has a box at all; when it has none the apps do as before.</li>
 *   <li>{@link #of(String)}: a tab's words ({@code tabWords}) parted into the page (what the writing field holds) and its
 *       boxes. {@link Tab#pageOffset}/{@link Tab#textOffset} carry a place between the tab's text and the page;
 *       {@link Tab#boxAt} says which box a place in the tab's text (a find match) is in.</li>
 *   <li>{@link #text(String, List)}: the page and the boxes put back together as the tab's words, for {@code Sections.put}.
 *       With no box it is the page itself.</li>
 *   <li>{@link #afterEdit(List, String, String)}: after the page is written in, the boxes' rows moved with the lines above
 *       them, so each stays beside its words. Call it with the page before and after each change.</li>
 *   <li>{@link #place}: where each box is drawn, from what the app measured (where each line's words end, the paper's
 *       width, each box's width). Rows are page lines; rows past the last line are empty ruled lines.</li>
 *   <li>{@link #under}: which drawn box a click or tap is on; {@link #made}: the box a click on empty paper starts (not
 *       written until it has words); {@link #percent}: how far across a dragged box lands.</li>
 *   <li>{@link #plain(String)}, {@link #plainNote(String)}: the words without the {@code ⌖ row %}, for Copy all, Send as
 *       text, Send with Parlons! and export. {@link #seen(String)}, {@link #seenNote(String)}: what Home's preview and Recent
 *       show.</li>
 * </ul>
 */
final class Boxes {
    /** What begins a box line, before its row. */
    static final String MARK="⌖ ";
    /** How far across a box may begin, in percent of the paper's width: past this there is no room to write. */
    static final int PERCENT_MOST=90;
    /** The lowest row a box is kept at: a mistyped line must not make the app draw a page thousands of lines long. */
    static final int ROW_MOST=9999;
    /** Digits a row or a percent may have in a box line; longer is not a box, so no number overflows. */
    private static final int DIGITS_MOST=9;

    private Boxes(){}

    /**
     * One box: its row (0 is the tab's first line), how far across in percent of the paper's width, and its words, one
     * paragraph. Where a box was read from a tab's text, {@code line}, {@code from} and {@code to} say where: its line's
     * number and where its words begin and end in that text; -1 for a box made here. They are true only of the text it was
     * read from. Two boxes are equal when row, percent and words are.
     */
    static final class Box {
        final int row,percent; final String words;
        final int line,from,to;
        /** A box with its row and percent kept within bounds and its words on one line. */
        Box(int row,int percent,String words){this(row,percent,words,-1,-1,-1);}
        private Box(int row,int percent,String words,int line,int from,int to) {
            this.row=clampRow(row);this.percent=clampPercent(percent);this.words=oneLine(words);
            this.line=line;this.from=from;this.to=to;
        }
        /** The same box on another row, at another percent (moved by its dots). */
        Box at(int row,int percent){return new Box(row,percent,words);}
        /** The same box with other words (written in). */
        Box with(String words){return new Box(row,percent,words);}
        /** Nothing written in it: it is not kept, and goes when the cursor leaves it. */
        boolean empty(){return words.isBlank();}
        @Override public boolean equals(Object o){return o instanceof Box&&row==((Box)o).row&&percent==((Box)o).percent&&words.equals(((Box)o).words);}
        @Override public int hashCode(){return java.util.Objects.hash(row,percent,words);}
        @Override public String toString(){return "Box("+row+","+percent+","+words+")";}
    }

    /** A tab's words parted: the page (the tab's text without its box lines) and its boxes in the order they are kept. */
    static final class Tab {
        final String page; final List<Box> boxes;
        /** Where each page line begins, in the tab's text and in the page. */
        private final int[] textStarts,pageStarts,lengths;
        private Tab(String page,List<Box> boxes,int[] textStarts,int[] pageStarts,int[] lengths) {
            this.page=page;this.boxes=Collections.unmodifiableList(boxes);
            this.textStarts=textStarts;this.pageStarts=pageStarts;this.lengths=lengths;
        }

        /** The tab's words again: the page, then the boxes. */
        String text(){return Boxes.text(page,boxes);}

        /** Which box a place in the tab's text is in (its words, from start to end), or -1 where it is in the page. */
        int boxAt(int offset) {
            for(int i=0;i<boxes.size();i++){Box b=boxes.get(i);if(offset>=b.from&&offset<=b.to)return i;}
            return -1;
        }

        /** A place in the tab's text as a place in the page, or -1 where it is on a box line. */
        int pageOffset(int offset) {
            if(textStarts==null)return offset>=0&&offset<=page.length()?offset:-1;
            for(int i=0;i<textStarts.length;i++)
                if(offset>=textStarts[i]&&offset<=textStarts[i]+lengths[i])return pageStarts[i]+offset-textStarts[i];
            return -1;
        }

        /** A place in the page as a place in the tab's text. */
        int textOffset(int offset) {
            if(textStarts==null)return offset;
            for(int i=0;i<pageStarts.length;i++)
                if(offset>=pageStarts[i]&&offset<=pageStarts[i]+lengths[i])return textStarts[i]+offset-pageStarts[i];
            return offset<0?0:textStarts.length==0?0:textStarts[textStarts.length-1]+lengths[lengths.length-1];
        }
    }

    /** Whether any line of these words (a note's body or a tab's words) is a box line. Quick for a note with none. */
    static boolean any(String body) {
        if(body==null||body.indexOf('⌖')<0)return false;
        int at=0;
        while(at<=body.length()) {
            int end=body.indexOf('\n',at);if(end<0)end=body.length();
            if(body.startsWith(MARK,at)&&read(body.substring(at,end))!=null)return true;
            if(end>=body.length())break;
            at=end+1;
        }
        return false;
    }

    /** Whether one line, without its line end, is a box line. */
    static boolean isLine(String line){return read(line)!=null;}

    /**
     * A box line read: {@code ⌖ }, a whole number, a space, a whole number, a space, then words that are not only spaces.
     * Anything else, "⌖ hello" or "⌖ 3 60" with nothing after, is the page's words: a person who wrote it keeps it as written.
     * A '\r' ending the line (a text from Windows) is not part of the words. Null when the line is not a box.
     */
    private static Box read(String line) {
        if(line==null||!line.startsWith(MARK))return null;
        String l=line.endsWith("\r")?line.substring(0,line.length()-1):line;
        int[] at={MARK.length()};
        Integer row=number(l,at);if(row==null||at[0]>=l.length()||l.charAt(at[0])!=' ')return null;
        at[0]++;
        Integer percent=number(l,at);if(percent==null||at[0]>=l.length()||l.charAt(at[0])!=' ')return null;
        String words=l.substring(at[0]+1);
        if(words.isBlank())return null;
        return new Box(row,percent,words);
    }

    /** A whole number at a place in a line, an optional minus then 1 to 9 digits, moving the place past it; null if none. */
    private static Integer number(String l,int[] at) {
        int i=at[0];boolean minus=i<l.length()&&l.charAt(i)=='-';
        if(minus)i++;
        int first=i;
        while(i<l.length()&&l.charAt(i)>='0'&&l.charAt(i)<='9')i++;
        if(i==first||i-first>DIGITS_MOST)return null;
        int n=Integer.parseInt(l.substring(first,i));
        at[0]=i;
        return minus?-n:n;
    }

    /**
     * A tab's words parted into its page and its boxes. A line is a box wherever it stands (docs/SHEET.md: "a merge that moves
     * one does not lose it"); the page is every other line, joined as they were. Words with no box line are the page as
     * they are, letter for letter.
     */
    static Tab of(String tabWords) {
        String text=tabWords==null?"":tabWords;
        if(!any(text))return new Tab(text,new ArrayList<>(),null,null,null);
        List<Box> boxes=new ArrayList<>();StringBuilder page=new StringBuilder();
        List<int[]> kept=new ArrayList<>();
        int at=0,line=0;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            String l=text.substring(at,end);
            Box b=l.startsWith(MARK)?read(l):null;
            if(b!=null) {
                int wordsEnd=l.endsWith("\r")?end-1:end;
                boxes.add(new Box(b.row,b.percent,b.words,line,wordsEnd-b.words.length(),wordsEnd));
            } else {
                if(!kept.isEmpty())page.append('\n');
                kept.add(new int[]{at,page.length(),l.length()});
                page.append(l);
            }
            if(end>=text.length())break;
            at=end+1;line++;
        }
        int[] ts=new int[kept.size()],ps=new int[kept.size()],ls=new int[kept.size()];
        for(int i=0;i<kept.size();i++){ts[i]=kept.get(i)[0];ps[i]=kept.get(i)[1];ls[i]=kept.get(i)[2];}
        return new Tab(page.toString(),boxes,ts,ps,ls);
    }

    /** One box as its line in the tab's text. */
    static String line(Box box){return MARK+box.row+" "+box.percent+" "+box.words;}

    /**
     * The tab's words: the page, then each box with words as its own line, in order. An empty box is left out. With no box
     * to keep, the page itself, unchanged, so an ordinary note is never touched.
     */
    static String text(String page,List<Box> boxes) {
        String p=page==null?"":page;
        if(boxes==null||boxes.isEmpty())return p;
        StringBuilder out=new StringBuilder(p);
        for(Box b:boxes) {
            if(b==null||b.empty())continue;
            if(out.length()>0)out.append('\n');
            out.append(line(b));
        }
        return out.toString();
    }

    /**
     * After the page is written in, the boxes with their rows moved by the lines added or taken out above them (docs/SHEET.md:
     * "it stays beside its words"). The change is found as the lines from where the two pages first differ to where they
     * last do. A box above the change stays; one below it moves with the lines; one beside a changed line stays on it, or
     * goes to the last line the change left, or, where all of its lines went, to the line that follows them.
     * <p>Where the page only grew or shrank at its end, no line above any box came or went, so none moves: writing on the
     * empty paper beside a box, under the last line, takes the page's words down to it, and those new lines must not push
     * the box away from the words written beside it. Both apps keep this one rule.
     */
    static List<Box> afterEdit(List<Box> boxes,String before,String after) {
        if(boxes==null||boxes.isEmpty())return boxes==null?new ArrayList<>():boxes;
        String was=before==null?"":before,is=after==null?"":after;
        if(is.startsWith(was)||was.startsWith(is))return boxes;
        String[] old=lines(before),now=lines(after);
        int top=0,most=Math.min(old.length,now.length);
        while(top<most&&old[top].equals(now[top]))top++;
        int bottom=0;
        while(bottom<most-top&&old[old.length-1-bottom].equals(now[now.length-1-bottom]))bottom++;
        int oldEnd=old.length-bottom,newEnd=now.length-bottom,by=now.length-old.length;
        if(by==0)return boxes;
        List<Box> out=new ArrayList<>(boxes.size());
        for(Box b:boxes) {
            int r=b.row;
            if(r<top)out.add(b);
            else if(r>=oldEnd)out.add(b.at(r+by,b.percent));
            else out.add(b.at(newEnd>top?Math.min(r,newEnd-1):top,b.percent));
        }
        return out;
    }

    /** The boxes with every row from a line on moved by some lines (negative: taken out), none above the line it starts at. */
    static List<Box> shifted(List<Box> boxes,int fromLine,int by) {
        List<Box> out=new ArrayList<>();
        if(boxes==null)return out;
        for(Box b:boxes)out.add(b.row<fromLine?b:b.at(Math.max(fromLine,b.row+by),b.percent));
        return out;
    }

    private static String[] lines(String page){return (page==null?"":page).split("\n",-1);}

    // ---- a picture in a box (decision 375) ---------------------------------------------------------------------------------

    /**
     * The picture a box holds, or null where it holds words (the owner, 2026-12-04: "We should also be able to past in box,
     * images included", and "When a picture is in a text box, we have to make sure that the text written in the note is moved
     * around the picture"; decision 375): a box whose words are exactly a picture's line (PictureLines), so it is kept, sent
     * and merged as any box is, and an older Mininotes shows that line. The apps draw it as a picture only where the note has
     * that file. It sits at the left of the paper on its row, a third or half the page wide, and the page's words on the
     * lines it covers begin after it ({@link #beside}).
     */
    static PictureLines.Picture pictureOf(Box box){return box==null?null:PictureLines.parse(box.words);}
    /** How wide a picture in a box is drawn, in percent of the paper: a third or half, never the whole page, which leaves no room for words. */
    static int pictureWide(int percent){return percent<=41?PictureLines.THIRD:PictureLines.HALF;}
    /** The box that holds a picture on a row: at the paper's left, a third of the page wide unless the picture says half. */
    static Box pictured(int row,PictureLines.Picture picture){return new Box(row,0,PictureLines.line(picture.wide(picture.width==PictureLines.HALF?PictureLines.HALF:PictureLines.THIRD)));}
    /** The same picture box drawn at the other width: a third to half (larger) or half to a third. Null for a box of words. */
    static Box resized(Box box,boolean larger) {
        PictureLines.Picture p=pictureOf(box);
        return p==null?null:new Box(box.row,box.percent,PictureLines.line(p.wide(larger?PictureLines.HALF:PictureLines.THIRD)));
    }
    /**
     * How many of a paragraph's drawn lines begin after a picture beside it: those whose top is above the picture's foot.
     * None for a paragraph that begins at or under the foot.
     *
     * @param top where the paragraph's first line begins, down the page
     * @param foot where the picture ends
     * @param line one drawn line's height
     */
    static int beside(float top,float foot,float line){return foot<=top?0:(int)Math.ceil((foot-top)/Math.max(1f,line));}
    /**
     * The boxes that are pictures, by their place in the list, in the order they are placed: by row, then as kept. The apps
     * measure them in this order, each under the one before where their rows meet, as {@link #place} puts them.
     */
    /**
     * Whether a box that is a picture was carried away from the paper's edge: then it lies where it was let go, beside the
     * words, and they do not begin after it. At the edge ({@link #EDGE} percent or less) the words run beside it.
     */
    static boolean freePicture(Box box){return box!=null&&box.percent>EDGE;}
    /** How far across, in percent, a picture still counts as at the paper's edge. */
    static final int EDGE=4;
    /** Where a picture let go this far across is kept: at the edge when near it, else there, never past where it still fits. */
    static int picturePercent(float x,float width,float wide) {
        float most=Math.max(0,width-wide);
        int at=percent(Math.max(0,Math.min(x,most)),width);
        return at<=EDGE?0:at;
    }
    static List<Integer> picturesInOrder(List<Box> boxes,java.util.function.IntPredicate picture) {
        List<Integer> out=new ArrayList<>();
        if(boxes==null)return out;
        for(int i=0;i<boxes.size();i++)if(picture.test(i))out.add(i);
        out.sort((a,b)->boxes.get(a).row!=boxes.get(b).row?Integer.compare(boxes.get(a).row,boxes.get(b).row):Integer.compare(a,b));
        return out;
    }

    /** Where a box is drawn: its row, where it begins across, how wide it may write, where its first row ends, and its rows. */
    static final class Spot {
        final int row,rows; final float x,room,end;
        /** Whether it is a picture: at the paper's left, {@code room} wide, covering {@code rows} rows. */
        final boolean picture;
        Spot(int row,float x,float room,float end,int rows){this(row,x,room,end,rows,false);}
        Spot(int row,float x,float room,float end,int rows,boolean picture){this.row=row;this.x=x;this.room=room;this.end=end;this.rows=rows;this.picture=picture;}
        /** The right edge of what the box covers on one of its rows: its words on a one row box, the paper's edge where it wraps. */
        float right(){return rows<=1?end:x+room;}
        @Override public String toString(){return "Spot("+row+","+x+","+room+","+end+","+rows+")";}
    }

    /** What the app measures of a box's words, in its own pixels. */
    interface Measure {
        /** The width of a box's words on one line. */
        float width(int box);
        /** How many rows a box's words take when they wrap at a width. */
        int rows(int box,float room);
        /** For a box drawn as a picture, how wide it is drawn; 0 or less for a box of words. */
        default float pictureWide(int box){return 0;}
        /** How many rows a picture box covers when it begins on a row. */
        default int pictureRows(int box,int row){return 1;}
        /** Whether a row's words take more than one line of the paper: a picture away from the edge never lies over such a row but on its last line. */
        default boolean wraps(int row){return false;}
        /** Whether the app parts the page's words either side of a picture away from the edge: then it keeps its row over words too. */
        default boolean around(){return false;}
    }

    /**
     * Where each box is drawn (docs/SHEET.md, "Where a box is drawn"): at its row, at its percent of the paper's width; where
     * that line's words reach it, just after them; where no room is left, on the first row below with room. Boxes are placed
     * in their order, each after those placed before it on a row, so none covers another; a box that wraps takes the rows its
     * words need, all of them free from its x to the paper's edge.
     *
     * @param ends where each page line's words end across, 0 for an empty line; rows past the last are empty
     * @param width the paper's width
     * @param gap the space kept between words and a box, and between two boxes
     * @param least the narrowest a box may be to begin on a row
     * @param measure the boxes' widths and wrapped rows, by their index in {@code boxes}
     * @return a spot for each box, in the same order
     */
    static List<Spot> place(float[] ends,float width,float gap,float least,List<Box> boxes,Measure measure) {
        List<Spot> out=new ArrayList<>();
        if(boxes==null)return out;
        float[] wordsEnd=ends==null?new float[0]:ends;
        float paper=Math.max(width,1);
        // What the boxes placed so far cover, row by row: pairs of from and to across.
        List<List<float[]>> taken=new ArrayList<>();
        // The pictures first, whatever their order among the boxes (decision 375): each at the paper's left on its row, under
        // a picture already there; the boxes of words then keep clear of them as of each other.
        Spot[] pictures=new Spot[boxes.size()];
        for(int i:picturesInOrder(boxes,at->measure.pictureWide(at)>0&&!freePicture(boxes.get(at)))) {
            float wide=Math.min(measure.pictureWide(i),paper);
            int r=boxes.get(i).row;
            while(r<taken.size()&&!taken.get(r).isEmpty())r++;
            int rows=Math.max(1,measure.pictureRows(i,r));
            for(int j=r;j<r+rows;j++){while(taken.size()<=j)taken.add(new ArrayList<>());taken.get(j).add(new float[]{0,wide});}
            pictures[i]=new Spot(r,0,wide,wide,rows,true);
        }
        // Then the pictures carried away from the edge (the owner, 2026-12-04: "move the box freely anywhere in the note"):
        // each as far across as it was let go, on its row where every row it covers is empty from the words' end to it, else
        // on the first rows under with that room. It lies beside words, never on them.
        for(int i:picturesInOrder(boxes,at->measure.pictureWide(at)>0&&freePicture(boxes.get(at)))) {
            float wide=Math.min(measure.pictureWide(i),paper);
            float x=Math.max(0,Math.min(boxes.get(i).percent*paper/100f,paper-wide));
            int r=boxes.get(i).row;
            while(true) {
                int rows=Math.max(1,measure.pictureRows(i,r));
                boolean fits=true,around=measure.around();
                for(int j=r;j<r+rows&&fits;j++) {
                    float w=j<wordsEnd.length?wordsEnd[j]:0;
                    // Where the app parts the words either side of it (the phone), it stays on its row whatever is written there.
                    if(!around&&w>0&&w+gap>x)fits=false;
                    else if(!around&&j>r&&measure.wraps(j))fits=false;
                    else if(j<taken.size())for(float[] one:taken.get(j))if(one[1]+gap>x&&one[0]<x+wide+gap)fits=false;
                }
                if(!fits){r++;continue;}
                for(int j=r;j<r+rows;j++){while(taken.size()<=j)taken.add(new ArrayList<>());taken.get(j).add(new float[]{x,x+wide});}
                pictures[i]=new Spot(r,x,wide,x+wide,rows,true);
                break;
            }
        }
        for(int i=0;i<boxes.size();i++) {
            if(pictures[i]!=null){out.add(pictures[i]);continue;}
            Box b=boxes.get(i);
            float want=Math.max(0,measure.width(i)),x0=b.percent*paper/100f;
            int r=b.row;
            while(true) {
                // Past the page's lines and every box placed, the paper is empty: the box goes there whatever room it has.
                boolean open=r>=wordsEnd.length&&r>=taken.size();
                float x=x0;
                float words=r<wordsEnd.length?wordsEnd[r]:0;
                if(words>0&&words+gap>x)x=words+gap;
                x=clear(r<taken.size()?taken.get(r):null,x,want,paper,gap);
                float room=paper-x;
                if(room<least&&!open){r++;continue;}
                if(room<=0){x=Math.min(x0,paper-1);room=paper-x;}
                int rows=want<=room?1:Math.max(1,measure.rows(i,room));
                boolean fits=true;
                for(int j=r+1;j<r+rows&&fits&&!open;j++) {
                    float w=j<wordsEnd.length?wordsEnd[j]:0;
                    if(w>0&&w+gap>x)fits=false;
                    else if(j<taken.size()&&!free(taken.get(j),x,paper,gap))fits=false;
                }
                if(!fits){r++;continue;}
                float end=x+Math.min(want,room);
                for(int j=r;j<r+rows;j++) {
                    while(taken.size()<=j)taken.add(new ArrayList<>());
                    taken.get(j).add(new float[]{x,j==r&&rows==1?end:paper});
                }
                out.add(new Spot(r,x,room,end,rows));
                break;
            }
        }
        return out;
    }

    /**
     * {@link #place(float[], float, float, float, List, Measure)} with each box's one line width given, its wrapped rows
     * reckoned from it (the width over the room, rounded up). For an app that does not measure wrapping itself.
     */
    static List<Spot> place(float[] ends,float width,float gap,float least,List<Box> boxes,float[] widths) {
        return place(ends,width,gap,least,boxes,new Measure() {
            @Override public float width(int box){return widths==null||box>=widths.length?0:widths[box];}
            @Override public int rows(int box,float room){return room<=0?1:(int)Math.ceil(width(box)/room);}
        });
    }

    /** The first x at or after one that a box of some width can begin at on a row without meeting a box placed there. */
    private static float clear(List<float[]> row,float x,float want,float paper,float gap) {
        if(row==null||row.isEmpty())return x;
        List<float[]> sorted=new ArrayList<>(row);
        sorted.sort((a,b)->Float.compare(a[0],b[0]));
        for(float[] one:sorted) {
            float right=x+Math.min(want,Math.max(0,paper-x));
            if(x<one[1]+gap&&right+gap>one[0])x=one[1]+gap;
        }
        return x;
    }

    /** Whether a row is free of boxes from x to the paper's edge. */
    private static boolean free(List<float[]> row,float x,float paper,float gap) {
        for(float[] one:row)if(one[1]+gap>x&&one[0]<paper)return false;
        return true;
    }

    /** Which drawn box a click or tap at a row and across is on, or -1 for the paper. */
    static int under(List<Spot> spots,int row,float x) {
        if(spots==null)return -1;
        for(int i=0;i<spots.size();i++) {
            Spot s=spots.get(i);
            if(row>=s.row&&row<s.row+s.rows&&x>=s.x&&x<=s.right())return i;
        }
        return -1;
    }

    /** How far across a place is, in percent of the paper's width, rounded and kept from 0 to {@link #PERCENT_MOST}. */
    static int percent(float x,float width) {
        if(width<=0)return 0;
        return clampPercent(Math.round(x*100f/width));
    }

    /** The box a click or tap on empty paper starts: at that row and across, with no words yet, so not kept until written in. */
    static Box made(int row,float x,float width){return new Box(row,percent(x,width),"");}

    /**
     * What a hold on empty paper offers on the phone, in the order of the PC's right-click (the owner, 2026-12-04: "a long
     * press on mobile brings all options like pasting what is in the clipboard as well as our option to create a text box";
     * decision 368): the page's own Paste, which the box menu had taken the place of, with the two ways a box is made. Paste
     * only with something copied, Paste in a box with words or a picture copied (the owner, 2026-12-04: "We should also be
     * able to past in box, images included after a long press in a note"; decision 375).
     */
    static List<String> held(boolean copied,boolean copiedWords,boolean copiedPicture) {
        List<String> out=new ArrayList<>();
        if(copied)out.add("Paste");
        out.add("Write in a box");
        if(copiedWords||copiedPicture)out.add("Paste in a box");
        return out;
    }

    /**
     * A tab's words as plain text (docs/SHEET.md: "the box lines come after the tab's words without the ⌖ row %, each on its
     * own line"): the page, then each box's words on a line. Words with no box line come back as they are.
     */
    static String plain(String tabWords) {
        String text=tabWords==null?"":tabWords;
        if(!any(text))return text;
        Tab tab=of(text);
        StringBuilder out=new StringBuilder(tab.page);
        for(Box b:tab.boxes) {
            if(out.length()>0&&out.charAt(out.length()-1)!='\n')out.append('\n');
            // A picture in a box says what a picture in the writing says: "[picture: Beach]" (PictureLines.SAID).
            PictureLines.Picture p=pictureOf(b);
            out.append(p==null?b.words:PictureLines.SAID.replace("{0}",p.words));
        }
        return out.toString();
    }

    /** A whole note as plain text, every tab by {@link #plain(String)}, its tab lines kept: for Copy all and Send as text. */
    static String plainNote(String body){return eachTab(body,false);}

    /**
     * What a tab shows where only a glimpse of it is seen, Home's preview and Recent (docs/SHEET.md: "the tab's words; a box's
     * words only where the tab has none"): the page, or, where the page is only blank, its boxes' words, one per line.
     */
    static String seen(String tabWords) {
        String text=tabWords==null?"":tabWords;
        if(!any(text))return text;
        Tab tab=of(text);
        if(!tab.page.isBlank())return tab.page;
        StringBuilder out=new StringBuilder();
        for(Box b:tab.boxes){if(out.length()>0)out.append('\n');out.append(b.words);}
        return out.toString();
    }

    /** A whole note as {@link #seen(String)} shows each of its tabs, its tab lines kept. */
    static String seenNote(String body){return eachTab(body,true);}

    private static String eachTab(String body,boolean seen) {
        String text=body==null?"":body;
        if(!any(text))return text;
        StringBuilder out=new StringBuilder();int at=0;
        for(Sections.Section s:Sections.of(text)) {
            out.append(text,at,s.start);
            String words=text.substring(s.start,s.end);
            out.append(seen?seen(words):plain(words));
            at=s.end;
        }
        return out.append(text.substring(at)).toString();
    }

    /** Words as one line: each line end, "\r\n" being one, a space. A box holds one paragraph. */
    static String oneLine(String words) {
        if(words==null)return "";
        if(words.indexOf('\n')<0&&words.indexOf('\r')<0&&words.indexOf(' ')<0&&words.indexOf(' ')<0&&words.indexOf('\u0085')<0)return words;
        return LineEnds.plain(words).replace('\n',' ');
    }

    private static int clampRow(int row){return Math.max(0,Math.min(ROW_MOST,row));}
    private static int clampPercent(int percent){return Math.max(0,Math.min(PERCENT_MOST,percent));}
}
