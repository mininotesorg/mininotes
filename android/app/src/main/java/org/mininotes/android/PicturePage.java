// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The phone's page with pictures in it (decision 353, docs/PICTURES.md): how big a picture is drawn and how many writing lines
 * it takes, what changed between two texts so an edit reaches the page as typing would, and which pictures Backspace and
 * Delete may take out. No Android types, so every rule is unit tested; the drawing is {@link PictureSpans}'s, the lines'
 * rules {@link PictureLines}'s, the same on the PC.
 */
final class PicturePage {
    private PicturePage(){}

    /**
     * How a picture is drawn on the page: {width, height, lines}. As wide as its share of the paper (a third, half, whole), or
     * as the picture itself where that is smaller (PICTURES.md: "as wide as the page (or as wide as the picture, when it is
     * smaller)"); its height kept in proportion, a tall one (a phone's screenshot) held to one and a half page widths so it
     * never runs on for screens; and the writing lines it takes, whole lines, so the words after it sit on the rules again.
     *
     * @param paper the paper's width, in pixels
     * @param percent how wide the line says it is drawn: 33, 50 or 100
     * @param pictureWide the picture's own width, in pixels; 0 or less while it is not known yet
     * @param pictureHigh the picture's own height; 0 or less while it is not known (then drawn 4 by 3)
     * @param unit one writing line's height, with its spacing
     * @param spacing the spacing under each line, which the picture leaves free as words do
     */
    static int[] size(int paper,int percent,int pictureWide,int pictureHigh,int unit,int spacing) {
        int room=Math.max(1,paper);
        int wide=Math.max(1,(int)Math.floor(room*(double)PictureLines.fit(percent)/100));
        if(pictureWide>0)wide=Math.min(wide,pictureWide);
        int high=pictureWide>0&&pictureHigh>0?(int)Math.round(wide*(double)pictureHigh/pictureWide):(int)Math.round(wide*3/4.0);
        high=Math.max(1,high);
        int tallest=PictureLines.tallest(room);
        if(high>tallest){wide=Math.max(1,(int)Math.round(wide*(double)tallest/high));high=tallest;}
        int line=Math.max(1,unit);
        int lines=Math.max(1,(int)Math.ceil((high+Math.max(0,spacing))/(double)line));
        return new int[]{wide,high,lines};
    }

    /**
     * Where two texts differ: {from, end in the first, end in the second}. Replacing only that stretch makes the one the other,
     * so an edit by the rules reaches the page as typing would: who wrote the rest keeps their letters, and the boxes beside
     * lines that did not move stay where they were. Equal texts give an empty stretch at their end.
     */
    static int[] change(String was,String now) {
        String a=was==null?"":was,b=now==null?"":now;
        int most=Math.min(a.length(),b.length()),from=0;
        while(from<most&&a.charAt(from)==b.charAt(from))from++;
        int same=0;
        while(same<most-from&&a.charAt(a.length()-1-same)==b.charAt(b.length()-1-same))same++;
        return new int[]{from,a.length()-same,b.length()-same};
    }

    /**
     * What Backspace does at the cursor ({@link PictureLines#backspace}), only where the picture it would take out, or the
     * one whose line it is on, is drawn as a picture: a picture line whose file the note does not have is words, and those
     * keys do what they do in words.
     *
     * @param shown the ids of the pictures drawn on the page
     */
    static PictureLines.Edit backspace(String text,int caret,Set<String> shown) {
        if(text==null||shown==null||shown.isEmpty()||caret<=0||caret>text.length()||!PictureLines.any(text))return null;
        int k=PictureLines.lineOf(text,caret),start=text.lastIndexOf('\n',caret-1)+1;
        PictureLines.Picture here=PictureLines.at(text,k);
        String involved=null;
        if(here!=null&&caret>start)involved=here.id;
        else if(caret==start&&k>0) {
            PictureLines.Picture above=PictureLines.at(text,k-1);
            involved=above!=null?above.id:here!=null?here.id:null;
        }
        return involved!=null&&shown.contains(involved)?PictureLines.backspace(text,caret):null;
    }

    /** What Delete does at the cursor ({@link PictureLines#delete}), by the same rule as {@link #backspace}. */
    static PictureLines.Edit delete(String text,int caret,Set<String> shown) {
        if(text==null||shown==null||shown.isEmpty()||caret<0||caret>text.length()||!PictureLines.any(text))return null;
        int k=PictureLines.lineOf(text,caret);
        int end=text.indexOf('\n',caret);if(end<0)end=text.length();
        if(end>0&&text.charAt(end-1)=='\r'&&end-1>=caret)end--;
        PictureLines.Picture here=PictureLines.at(text,k);
        String involved=null;
        if(here!=null&&caret<end)involved=here.id;
        else if(caret>=end) {
            PictureLines.Picture under=PictureLines.at(text,k+1);
            involved=under!=null?under.id:here!=null?here.id:null;
        }
        return involved!=null&&shown.contains(involved)?PictureLines.delete(text,caret):null;
    }

    /**
     * The ids of the pictures in a note's text, every tab's (PICTURES.md: "The note's files list every picture, those in the
     * text marked 'in the text'"). Empty for words with none.
     */
    static Set<String> inText(String body) {
        Set<String> ids=new LinkedHashSet<>();
        for(PictureLines.Picture one:PictureLines.in(body))ids.add(one.id);
        // And those in boxes (decision 375): in the text as much as the others.
        if(body!=null&&body.contains(Boxes.MARK)&&PictureLines.any(body))
            for(String line:body.split("\n",-1)){Boxes.Box box=PictureLines.boxed(line);if(box!=null)ids.add(Boxes.pictureOf(box).id);}
        return ids;
    }
}
