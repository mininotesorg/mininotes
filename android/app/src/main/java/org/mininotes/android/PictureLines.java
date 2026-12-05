// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pictures in the writing (decision 353, docs/PICTURES.md): a picture is a line of its tab's words in the form Markdown uses
 * for one, {@code ![Beach](mininotes:file/<id>?w=50)}, so sharing, merging, search, backups and history need nothing new, any
 * app reading Markdown shows it as a picture, and an older Mininotes shows the line as words.
 *
 * <p>Holds no Android types and no Swing: the phone and the PC read, write, put in, take out and move pictures by these same
 * rules, and every rule is unit tested. Nothing here ever changes an ordinary note: words with no picture line come back
 * letter for letter. The text these work on is a tab's page, what {@link Boxes#of(String)} leaves once the box lines are out (a
 * picture line is never a box: it does not begin with the box mark). Lines are counted from 0 at each '\n'; a '\r' ending a
 * line (a text from Windows) is that line's end, not part of the picture.
 *
 * <h2>For the apps</h2>
 * <ul>
 *   <li>{@link #any(String)}: whether there is a picture line at all; when there is none the apps do as before.</li>
 *   <li>{@link #in(String)}: every picture line with where it is; {@link #shown(String, Set)}: only those whose file the note
 *       has, the ones drawn as pictures (the others stay words, so nothing is ever hidden).</li>
 *   <li>{@link #insert}: a picture put in at the cursor, on a line of its own; {@link #remove}, {@link #move},
 *       {@link #put}: taken out, moved a line, or changed (wider, other words). {@link #backspace} and {@link #delete}: what
 *       those keys do next to a picture line, or null where they do as usual.</li>
 *   <li>{@link #plain(String, String)}, {@link #plainNote(String, String)}: picture lines as words, for Copy all, Send as
 *       text and Parlons!.</li>
 *   <li>{@link #wordsFor(String)}: what a new picture says, from its file's name.</li>
 * </ul>
 */
final class PictureLines {
    /** What begins a picture line. */
    static final String OPEN="![";
    /** What comes between a picture's words and its file's id: the words' end and the link to one of the note's own files. */
    static final String LINK="](mininotes:file/";
    /** What comes before how wide a picture is drawn. */
    static final String WIDE="?w=";
    /** How wide a picture is drawn, in percent of the page: a third, half, the whole page (PICTURES.md: "33, 50 or 100"). */
    static final int THIRD=33,HALF=50,WHOLE=100;
    /**
     * A picture line in a text sent as words (PICTURES.md, "Copy all, Send as text, Parlons!"), one template the apps translate
     * with Say.t and give to {@link #plain(String, String)}.
     */
    static final String SAID="[picture: {0}]";
    /** The longest file id read, as a backup's file entry is read (Attachment.idOf): a UUID is 36. */
    static final int ID_MOST=64;

    private PictureLines(){}

    /**
     * One picture: what is said for it, its file's id, and how wide it is drawn. Where it was read from a text, {@code line},
     * {@code from} and {@code to} say where: its line's number and where that line begins and ends (before any '\r'); -1 for a
     * picture made here. They are true only of the text it was read from. Two pictures are equal when words, id and width are.
     */
    static final class Picture {
        final String words,id; final int width;
        final int line,from,to;
        /** Whether the line says its width: a line without one is drawn whole, and is written back without one. */
        private final boolean widthSaid;

        /**
         * A picture made here: its words made fit for the line ({@link #clean}), its width the nearest of 33, 50 and 100, its
         * width written in the line, as PICTURES.md shows one.
         *
         * @throws IllegalArgumentException when the id is not a file id ({@link #isId})
         */
        Picture(String words,String id,int width){this(clean(words),checked(id),fit(width),true,-1,-1,-1);}
        private Picture(String words,String id,int width,boolean widthSaid,int line,int from,int to) {
            this.words=words;this.id=id;this.width=width;this.widthSaid=widthSaid;this.line=line;this.from=from;this.to=to;
        }
        /** The same picture drawn at another width, the nearest of 33, 50 and 100. */
        Picture wide(int width){return new Picture(words,id,fit(width),true,-1,-1,-1);}
        /** The same picture saying other words. */
        Picture saying(String words){return new Picture(clean(words),id,width,widthSaid,-1,-1,-1);}
        /** One step smaller: whole to half to a third. A third stays a third. */
        Picture smaller(){return wide(width>HALF?HALF:THIRD);}
        /** One step larger: a third to half to whole. Whole stays whole. */
        Picture larger(){return wide(width<HALF?HALF:WHOLE);}
        @Override public boolean equals(Object o) {
            return o instanceof Picture&&width==((Picture)o).width&&words.equals(((Picture)o).words)&&id.equals(((Picture)o).id);
        }
        @Override public int hashCode(){return java.util.Objects.hash(words,id,width);}
        @Override public String toString(){return "Picture("+words+","+id+","+width+")";}
    }

    /**
     * What an edit gives back: the new text, where the cursor goes in it, and the picture's line in it where there still is
     * one (-1 where it was taken out).
     */
    static final class Edit {
        final String text; final int caret,line;
        Edit(String text,int caret,int line){this.text=text;this.caret=caret;this.line=line;}
        @Override public String toString(){return "Edit("+text.replace("\n","\\n").replace("\r","\\r")+","+caret+","+line+")";}
    }

    /** Whether some text has a picture line at all. Quick for words with none: one search for the link. */
    static boolean any(String text) {
        if(text==null||!text.contains(LINK))return false;
        int at=0;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            if(text.startsWith(OPEN,at)&&read(text.substring(at,end),-1,-1)!=null)return true;
            // One in a box counts (decision 375): its words are said as a picture's are.
            if(text.startsWith(Boxes.MARK,at)&&boxed(text.substring(at,end))!=null)return true;
            if(end>=text.length())return false;
            at=end+1;
        }
    }

    /** Whether one line, without its '\n', is a picture line. */
    static boolean isLine(String line){return read(line,-1,-1)!=null;}

    /** One line, without its '\n', read as a picture, or null where it is words. */
    static Picture parse(String line){return read(line,-1,-1);}

    /**
     * A line read: exactly {@code ![}, words, {@code ](mininotes:file/}, a file id, optionally {@code ?w=33}, {@code ?w=50} or
     * {@code ?w=100}, then {@code )}, and nothing else, not even a space. Words may be empty but hold nothing {@link #clean}
     * would change (no bracket, no backslash, no line end), so a line read is written back letter for letter. Anything else,
     * {@code ![x](https://...)}, {@code ?w=40}, a missing parenthesis, is words: a person who wrote it keeps it as written.
     */
    private static Picture read(String raw,int line,int from) {
        if(raw==null||!raw.startsWith(OPEN))return null;
        String l=raw.endsWith("\r")?raw.substring(0,raw.length()-1):raw;
        int close=l.indexOf(']',OPEN.length());
        if(close<0||!l.startsWith(LINK,close)||!l.endsWith(")"))return null;
        String words=l.substring(OPEN.length(),close);
        if(!clean(words).equals(words))return null;
        int idFrom=close+LINK.length(),idEnd=l.length()-1;
        if(idEnd<idFrom)return null;
        String rest=l.substring(idFrom,idEnd);
        int q=rest.indexOf('?');
        String id=q<0?rest:rest.substring(0,q);
        if(!isId(id))return null;
        int width=WHOLE;
        if(q>=0) {
            String w=rest.substring(q);
            if(w.equals(WIDE+THIRD))width=THIRD;
            else if(w.equals(WIDE+HALF))width=HALF;
            else if(w.equals(WIDE+WHOLE))width=WHOLE;
            else return null;
        }
        return new Picture(words,id,width,q>=0,line,from,from<0?-1:from+l.length());
    }

    /** One picture as its line: the exact form read back by {@link #parse}. */
    static String line(Picture p) {
        return OPEN+p.words+LINK+p.id+(p.widthSaid||p.width!=WHOLE?WIDE+p.width:"")+")";
    }

    /**
     * Whether an id is a file id as the apps make them (a UUID) and as a backup's file entry is read (Attachment.idOf): 1 to
     * 64 ASCII letters, digits and hyphens. Nothing else can stand in a picture line, so a line can never name a path.
     */
    static boolean isId(String id) {
        if(id==null||id.isEmpty()||id.length()>ID_MOST)return false;
        for(int i=0;i<id.length();i++) {
            char c=id.charAt(i);
            if(!((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='-'))return false;
        }
        return true;
    }

    private static String checked(String id) {
        if(!isId(id))throw new IllegalArgumentException("Not a file id");
        return id;
    }

    /** The nearest width a picture is drawn at: 33, 50 or 100 percent of the page. */
    static int fit(int width){return width<=41?THIRD:width<=75?HALF:WHOLE;}

    /**
     * The tallest a picture is drawn on a page this wide, on both apps: one and a half page widths, so a phone's screenshot never
     * runs on for screens. The PC held it to 1000 pixels and the phone to this; one rule now (docs/PICTURES.md), which grows and
     * shrinks with the window as the picture's width does.
     */
    static int tallest(int pageWidth){return Math.max(1,pageWidth*3/2);}

    /**
     * Words as a picture line can hold them, with no escaping to learn: '[' and ']' become '(' and ')' (a ']' would end the
     * words), a backslash a slash (Markdown would read it as an escape), and each line end ("\r\n" being one) or other control
     * character a space. Spaces are kept as written.
     */
    static String clean(String words) {
        if(words==null)return "";
        String w=LineEnds.other(words)?LineEnds.plain(words):words;
        StringBuilder out=null;
        for(int i=0;i<w.length();i++) {
            char c=w.charAt(i),r=c;
            if(c=='[')r='(';
            else if(c==']')r=')';
            else if(c=='\\')r='/';
            else if(c<' '||c==0x7f)r=' ';
            if(r!=c&&out==null)out=new StringBuilder(w.substring(0,i));
            if(out!=null)out.append(r);
        }
        return out==null?w:out.toString();
    }

    /**
     * What a new picture says (PICTURES.md: "the file's name without its ending, until the person writes something else"):
     * the name without any folder or its last ending, made fit for the line, spaces at either end taken off. A name that is
     * only an ending (".png") is kept whole; nothing at all is empty words.
     */
    static String wordsFor(String fileName) {
        if(fileName==null)return "";
        String n=fileName.replace('\\','/');
        n=n.substring(n.lastIndexOf('/')+1);
        int dot=n.lastIndexOf('.');
        if(dot>0)n=n.substring(0,dot);
        return clean(n).strip();
    }

    /** Every picture line in a text, in order, each with its line and where it is. Empty for words with none. */
    static List<Picture> in(String text) {
        List<Picture> out=new ArrayList<>();
        if(!any(text))return out;
        int at=0,line=0;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            if(text.startsWith(OPEN,at)) {
                Picture p=read(text.substring(at,end),line,at);
                if(p!=null)out.add(p);
            }
            if(end>=text.length())return out;
            at=end+1;line++;
        }
    }

    /**
     * The picture lines drawn as pictures: those whose file the note has (PICTURES.md: "a picture line with a file the note
     * does not have, is shown as words, so nothing is ever hidden").
     *
     * @param fileIds the ids of the note's own files
     */
    static List<Picture> shown(String text,Set<String> fileIds) {
        List<Picture> out=new ArrayList<>();
        if(fileIds==null||fileIds.isEmpty())return out;
        for(Picture p:in(text))if(fileIds.contains(p.id))out.add(p);
        return out;
    }

    /** The picture on one line of a text, or null where that line is words or there is no such line. */
    static Picture at(String text,int line) {
        int[] b=bounds(text,line);
        return b==null?null:read(text.substring(b[0],b[1]),line,b[0]);
    }

    /** Which line a place in a text is on, counted from 0. */
    static int lineOf(String text,int offset) {
        if(text==null)return 0;
        int end=Math.max(0,Math.min(offset,text.length())),n=0;
        for(int i=0;i<end;i++)if(text.charAt(i)=='\n')n++;
        return n;
    }

    /**
     * A picture put in at the cursor (PICTURES.md: "the picture comes where the cursor is, on a line of its own ... The words
     * after the cursor go under it"). The words before the cursor stay on their line, the picture takes the next, and the words
     * after it go to the line under it, where the cursor goes, so writing goes on under the picture and never on its line. No
     * empty line is made: at the start of a line the picture comes before it; at the end of a line with another after it, the
     * cursor goes to the start of that one. Only at the end of the last line, or on an empty last line, is a line made under
     * the picture, for the cursor. A cursor on a picture line puts the new one after it. A line that ends "\r\n" keeps that end.
     */
    static Edit insert(String text,int caret,Picture picture) {
        String t=text==null?"":text,pl=line(picture);
        int c=Math.max(0,Math.min(caret,t.length()));
        int start=t.lastIndexOf('\n',c-1)+1,end=t.indexOf('\n',c);if(end<0)end=t.length();
        int wordsEnd=end>start&&t.charAt(end-1)=='\r'?end-1:end;
        if(c>start&&read(t.substring(start,end),-1,-1)!=null)c=wordsEnd;
        if(c>wordsEnd)c=wordsEnd;
        // The line's own end, or for a last line the one before it: a text from Windows stays "\r\n" throughout.
        boolean crlf=end<t.length()?wordsEnd<end:start>=2&&t.charAt(start-2)=='\r';
        String nl=crlf?"\r\n":"\n";
        int line=lineOf(t,start);
        if(c==start)return new Edit(t.substring(0,c)+pl+nl+t.substring(c),c+pl.length()+nl.length(),line);
        if(c==wordsEnd&&end<t.length())
            return new Edit(t.substring(0,c)+nl+pl+t.substring(c),c+nl.length()+pl.length()+(end-c)+1,line+1);
        return new Edit(t.substring(0,c)+nl+pl+nl+t.substring(c),c+2*nl.length()+pl.length(),line+1);
    }

    /**
     * The text with one picture line taken out (PICTURES.md: "Remove from the text", the file stays among the note's files):
     * the line and one line end go, every other letter stays, so the lines either side are as they were, one under the other.
     * The cursor goes where the line was. Null where that line is not a picture.
     */
    static Edit remove(String text,int line){return cut(text,line,-1);}

    /** {@link #remove(String, int)} with a cursor kept where it was, or moved to where the line was if it was on it. */
    private static Edit cut(String text,int line,int caret) {
        String t=text==null?"":text;
        int[] b=bounds(t,line);
        if(b==null||read(t.substring(b[0],b[1]),-1,-1)==null)return null;
        int from,to;
        if(b[1]<t.length()){from=b[0];to=b[1]+1;}
        else if(b[0]>0){from=b[0]-1;to=t.length();if(from>0&&t.charAt(from-1)=='\r')from--;}
        else{from=0;to=t.length();}
        return new Edit(t.substring(0,from)+t.substring(to),shift(caret<0?from:caret,from,to,0),-1);
    }

    /** A place after a stretch from..to is replaced by one of another length: kept before it, moved after it, at its start inside. */
    private static int shift(int caret,int from,int to,int length) {
        if(caret<=from)return caret;
        if(caret>=to)return caret-(to-from)+length;
        return from;
    }

    /**
     * What Backspace does at the cursor next to a picture line (PICTURES.md: "Backspace just after a picture ... takes it out
     * of the text"), or null where it does as usual:
     * <ul>
     *   <li>at the start of the line under a picture, or on a picture line after its start: the picture is taken out;</li>
     *   <li>at the start of a picture line: an empty line above it is taken out; above words, the cursor goes to their end and
     *       nothing changes, since joining the two lines would turn the picture into words.</li>
     * </ul>
     */
    static Edit backspace(String text,int caret) {
        if(text==null||caret<=0||caret>text.length())return null;
        int k=lineOf(text,caret);
        int[] b=bounds(text,k);
        boolean onPicture=read(text.substring(b[0],b[1]),-1,-1)!=null;
        if(onPicture&&caret>b[0])return cut(text,k,caret);
        if(caret!=b[0]||k==0)return null;
        if(at(text,k-1)!=null)return cut(text,k-1,caret);
        if(!onPicture)return null;
        int[] above=bounds(text,k-1);
        int aboveEnd=wordsEnd(text,above);
        if(aboveEnd>above[0])return new Edit(text,aboveEnd,k);
        return new Edit(text.substring(0,above[0])+text.substring(b[0]),above[0],k-1);
    }

    /**
     * What Delete does at the cursor next to a picture line (PICTURES.md: "Delete just before it, takes it out of the text the
     * same way"), or null where it does as usual:
     * <ul>
     *   <li>at the end of the line above a picture, or on a picture line before its end: the picture is taken out;</li>
     *   <li>at the end of a picture line: an empty line under it is taken out; before words, the cursor goes to their start
     *       and nothing changes, since joining the two lines would turn the picture into words.</li>
     * </ul>
     */
    static Edit delete(String text,int caret) {
        if(text==null||caret<0||caret>text.length())return null;
        int k=lineOf(text,caret);
        int[] b=bounds(text,k);
        int end=wordsEnd(text,b);
        boolean onPicture=read(text.substring(b[0],b[1]),-1,-1)!=null;
        if(onPicture&&caret<end)return cut(text,k,caret);
        if(caret<end)return null;
        int[] under=bounds(text,k+1);
        if(under==null)return null;
        if(at(text,k+1)!=null)return cut(text,k+1,caret);
        if(!onPicture)return null;
        int underEnd=wordsEnd(text,under);
        if(underEnd>under[0])return new Edit(text,under[0],k);
        return new Edit(text.substring(0,end)+text.substring(underEnd),caret,k);
    }

    /**
     * The text with a picture line moved up (-1) or down (+1) a line (PICTURES.md: "Move up / Move down a line"): it changes
     * place with the line beside it, each line keeping its own line end. The cursor stays on the letters it was at. Null where
     * the line is not a picture, or it is already first or last.
     */
    static Edit move(String text,int line,int by,int caret) {
        if(text==null||at(text,line)==null||(by!=-1&&by!=1))return null;
        int[] p=bounds(text,line),o=bounds(text,line+by);
        if(o==null)return null;
        int[] up=by<0?o:p,down=by<0?p:o;
        int ue=wordsEnd(text,up),de=wordsEnd(text,down);
        String upper=text.substring(up[0],ue),lower=text.substring(down[0],de);
        String now=text.substring(0,up[0])+lower+text.substring(ue,down[0])+upper+text.substring(de);
        int c=caret;
        if(caret>=up[0]&&caret<=ue)c=up[0]+lower.length()+(down[0]-ue)+(caret-up[0]);
        else if(caret>=down[0]&&caret<=de)c=up[0]+(caret-down[0]);
        else if(caret>ue&&caret<down[0])c=caret-upper.length()+lower.length();
        return new Edit(now,c,line+by);
    }

    /**
     * The text with the picture on one line changed: drawn wider or smaller ({@link Picture#wide}, {@link Picture#smaller},
     * {@link Picture#larger}), or saying other words ({@link Picture#saying}). Every other letter stays; a cursor after the
     * line moves with it. Null where that line is not a picture.
     */
    static Edit put(String text,int line,Picture picture,int caret) {
        if(text==null||picture==null)return null;
        int[] b=bounds(text,line);
        if(b==null||read(text.substring(b[0],b[1]),-1,-1)==null)return null;
        int end=wordsEnd(text,b);
        String pl=line(picture);
        int c=caret>b[0]&&caret<=end?b[0]+pl.length():shift(caret,b[0],end,pl.length());
        return new Edit(text.substring(0,b[0])+pl+text.substring(end),c,line);
    }

    /**
     * Some text with each picture line as words (PICTURES.md: "the picture line becomes [picture: Beach]"), for Copy all, Send
     * as text and Parlons!. Every other letter stays, line ends too.
     *
     * @param said the translated template, Say.t({@link #SAID}); its {0} becomes the picture's words
     */
    static String plain(String text,String said) {
        if(!any(text))return text==null?"":text;
        String template=said==null||!said.contains("{0}")?SAID:said;
        StringBuilder out=new StringBuilder(text.length());
        int at=0;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            String l=text.substring(at,end);
            Picture p=l.startsWith(OPEN)?read(l,-1,-1):null;
            // A picture in a box (decision 375) says the same, in its box: the box's words are then those.
            Boxes.Box box=p==null?boxed(l):null;
            if(box!=null)out.append(Boxes.line(box.with(template.replace("{0}",Boxes.pictureOf(box).words)))).append(l.endsWith("\r")?"\r":"");
            else if(p==null)out.append(l);
            else out.append(template.replace("{0}",p.words)).append(l.endsWith("\r")?"\r":"");
            if(end>=text.length())return out.toString();
            out.append('\n');
            at=end+1;
        }
    }

    /** The box a line is, where it is a box that holds a picture (decision 375); null for any other line. */
    static Boxes.Box boxed(String line) {
        if(line==null||!line.startsWith(Boxes.MARK)||!line.contains(LINK))return null;
        List<Boxes.Box> boxes=Boxes.of(line.endsWith("\r")?line.substring(0,line.length()-1):line).boxes;
        return boxes.size()==1&&Boxes.pictureOf(boxes.get(0))!=null?boxes.get(0):null;
    }

    /**
     * A whole note as plain text: picture lines as words ({@link #plain(String, String)}), then the boxes' words
     * ({@link Boxes#plainNote}), its tab lines kept. The order does not matter: a picture line is never a box or a tab line,
     * and its words are neither. A note with neither comes back letter for letter.
     */
    static String plainNote(String body,String said){return Boxes.plainNote(plain(body,said));}

    /** A whole note as Home's preview glimpses it: picture lines as words, then {@link Boxes#seenNote}. */
    static String seenNote(String body,String said){return Boxes.seenNote(plain(body,said));}

    /** Where a line begins and ends, its '\n' not included (a '\r' is); null where there is no such line. */
    private static int[] bounds(String text,int line) {
        if(text==null||line<0)return null;
        int at=0;
        for(int i=0;i<line;i++) {
            int nl=text.indexOf('\n',at);
            if(nl<0)return null;
            at=nl+1;
        }
        int end=text.indexOf('\n',at);
        return new int[]{at,end<0?text.length():end};
    }

    /** Where a line's words end: before its '\r' where it has one. */
    private static int wordsEnd(String text,int[] b){return b[1]>b[0]&&text.charAt(b[1]-1)=='\r'?b[1]-1:b[1];}
}
