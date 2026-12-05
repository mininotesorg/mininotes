// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Numbers for a list, three ways (a person using Mininotes, on Parlons!, 2026-11-15, of a page whose lines they had numbered
 * by hand: "is it possible to get sequence number automatically?"; the owner, 2026-12-01: "ok" to all three).
 *
 * <ul>
 *   <li><b>In the margin</b>: a tab can show a number beside each line that has words (its look, {@link TabLooks}). Drawn,
 *       never written: copying, sending, syncing and search see the words as they are. Empty lines and pictures are not
 *       counted; the count goes on through them, so a list split by an empty line keeps counting.</li>
 *   <li><b>In the words</b>: Enter after a line that starts "1. " (or "1) ") starts the next with "2. "; after "- ", "• " or
 *       "* ", with the same mark. Enter on a line that is only its number or mark ends the list: the number goes.</li>
 *   <li><b>The date and time</b>, put where the cursor is, as {@link #stamp} writes it.</li>
 * </ul>
 *
 * <p>Holds no Android types and no Swing; every rule is unit tested (NumberingTest).
 */
final class Numbering {

    /**
     * The number drawn beside each line of a page, by line ('\n'); 0 where none is drawn: an empty line, or a picture's.
     */
    static int[] margin(String page) {
        String[] lines=(page==null?"":page).split("\n",-1);
        int[] out=new int[lines.length];
        int count=0;
        for(int at=0;at<lines.length;at++) {
            String line=lines[at];
            if(line.isBlank()||PictureLines.isLine(line.strip()))continue;
            out[at]=++count;
        }
        return out;
    }

    /** What Enter does after a line, for {@link #enter}. */
    static final class Next {
        /** What starts the new line after the line end: "2. ", "- ", or "" where nothing does. */
        final String start;
        /** Where the line was only its number or mark: how many characters of it to take away, and no new line is made. */
        final int ends;
        Next(String start,int ends){this.start=start;this.ends=ends;}
    }
    private static final Next NOTHING=new Next("",0);

    /** A number, its "." or ")", and a space; or a mark and a space. Up to 3 digits: "2026. " is a year more often than a list. */
    private static final Pattern NUMBERED=Pattern.compile("^([ \\t]*)(\\d{1,3})([.)])[ \\t]+(.*)$");
    private static final Pattern MARKED=Pattern.compile("^([ \\t]*)([-•*])[ \\t]+(.*)$");

    /**
     * What Enter at the end of this line starts the next line with. "3. milk" gives "4. "; "- milk" gives "- "; a line of only
     * "4. " or "- " ends the list: those characters go and no line is added, as a list ends in other note apps. Anything else,
     * nothing: Enter makes a line as it always did.
     */
    static Next enter(String line) {
        if(line==null)return NOTHING;
        String l=line.endsWith("\r")?line.substring(0,line.length()-1):line;
        Matcher n=NUMBERED.matcher(l);
        if(n.matches()) {
            if(n.group(4).isBlank())return new Next("",l.length());
            int next=Integer.parseInt(n.group(2))+1;
            return new Next(n.group(1)+next+n.group(3)+" ",0);
        }
        Matcher m=MARKED.matcher(l);
        if(m.matches()) {
            if(m.group(3).isBlank())return new Next("",l.length());
            return new Next(m.group(1)+m.group(2)+" ",0);
        }
        return NOTHING;
    }

    /** The date and time as put in the words: "2026-12-01 14:05", the way the person on Parlons! wrote it. */
    static String stamp(java.time.ZonedDateTime at) {
        return String.format(java.util.Locale.ROOT,"%04d-%02d-%02d %02d:%02d",at.getYear(),at.getMonthValue(),at.getDayOfMonth(),at.getHour(),at.getMinute());
    }

    private Numbering(){}
}
