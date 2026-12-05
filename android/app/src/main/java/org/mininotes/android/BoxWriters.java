// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.List;

/**
 * Who wrote what, with boxes on the page (decision 352, docs/SHEET.md; see {@link Boxes}). A box line is part of the tab's
 * text, so the writers' colours are kept for it as for any line: the phone's page holds only the tab's words without their box
 * lines, so the writers are parted the same way when a tab is opened and put back together when it is written down, always
 * as long as the text they are about (writers.length()==text.length()).
 *
 * <p>Holds no Android types: unit tested in BoxWritersTest.
 */
final class BoxWriters {
    private BoxWriters(){}

    /** A tab's writers parted as {@link Boxes#of} parts its words: the page's, and for each box its words' and its line's. */
    static final class Parted {
        /** As long as {@link Boxes.Tab#page}. */
        final Writers page;
        /** For each box, in order: who wrote its words (as long as them). */
        final List<Writers> words;
        /** For each box, in order: who wrote its line ({@code ⌖ row percent}, and the line end before it). */
        final List<String> lines;
        Parted(Writers page,List<Writers> words,List<String> lines){this.page=page;this.words=words;this.lines=lines;}
    }

    /**
     * A tab's writers parted along its box lines. The page's line ends keep their writers: each is the one that ended the line
     * before it in the tab's text. Writers that do not fit the words are nobody's, never put on the wrong letters.
     */
    static Parted of(String tabWords,Writers writers) {
        String text=tabWords==null?"":tabWords;
        Writers w=writers!=null&&writers.length()==text.length()?writers:Writers.unknown(text.length());
        if(!Boxes.any(text))return new Parted(w.copy(),new ArrayList<>(),new ArrayList<>());
        List<Writers> parts=new ArrayList<>();List<Writers> words=new ArrayList<>();List<String> lines=new ArrayList<>();
        int at=0,lastEnd=-1;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            String l=text.substring(at,end);
            if(l.startsWith(Boxes.MARK)&&Boxes.isLine(l)) {
                Boxes.Box b=Boxes.of(l).boxes.get(0);
                int wordsEnd=l.endsWith("\r")?end-1:end;
                words.add(w.slice(wordsEnd-b.words.length(),wordsEnd));
                lines.add(w.at(at));
            } else {
                // The line end that parts this line from the page's line before it: the one that ended that line here.
                if(lastEnd>=0)parts.add(Writers.of(w.at(lastEnd),1));
                parts.add(w.slice(at,end));
                lastEnd=end;
            }
            if(end>=text.length())break;
            at=end+1;
        }
        return new Parted(Writers.join(parts.toArray(new Writers[0])),words,lines);
    }

    /**
     * The writers of {@link Boxes#text(String, List)}: the page's, then for each box with words its line end and line by
     * whoever wrote its line, and its words by whoever wrote them. A box whose words' writers do not fit, or that has none
     * known, is {@link Writers#ME}'s: it was written here.
     */
    static Writers text(String page,Writers pageWriters,List<Boxes.Box> boxes,List<Writers> words,List<String> lines) {
        String p=page==null?"":page;
        Writers out=pageWriters!=null&&pageWriters.length()==p.length()?pageWriters.copy():Writers.unknown(p.length());
        if(boxes==null||boxes.isEmpty())return out;
        int length=p.length();
        List<Writers> parts=new ArrayList<>();parts.add(out);
        for(int i=0;i<boxes.size();i++) {
            Boxes.Box b=boxes.get(i);
            if(b==null||b.empty())continue;
            String line=lines==null||i>=lines.size()||lines.get(i)==null?Writers.ME:lines.get(i);
            if(length>0){parts.add(Writers.of(line,1));length++;}
            int mark=Boxes.line(b).length()-b.words.length();
            parts.add(Writers.of(line,mark));
            Writers own=words==null||i>=words.size()?null:words.get(i);
            parts.add(own!=null&&own.length()==b.words.length()?own:Writers.of(Writers.ME,b.words.length()));
            length+=mark+b.words.length();
        }
        return Writers.join(parts.toArray(new Writers[0]));
    }

    /** The boxes after the page is written in: {@link Boxes#afterEdit}, the one rule both apps keep (end-of-page growth moves none). */
    static List<Boxes.Box> afterEdit(List<Boxes.Box> boxes,String before,String after) {
        return Boxes.afterEdit(boxes,before,after);
    }
}
