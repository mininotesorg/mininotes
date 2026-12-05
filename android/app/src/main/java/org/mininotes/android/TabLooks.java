// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * How each tab of a note is read on this device: its writing lines and its text size (the owner, 2026-11-16: "lignes
 * d'écriture must be defined at the note level and even everything that we present being defined at the note level when
 * possible should in fact be at the tab level in the note"; decision 349). Only these two, which are how a page is read;
 * a note's name, colour, icon and the rest stay the note's.
 *
 * <p>A tab is known by its name as {@link TabFiles#key} keeps it, as its files are: a name, not a place, so a tab carried
 * about keeps its look. Two tabs with the same name share one look, the first one's, as they share their files. A tab with
 * nothing of its own follows the note's own lines and size ({@code notes.lines}, {@code notes.rung}), which is what Home
 * shows and what a note with one tab is set by. Like the note's, a tab's look is this device's and never travels.
 *
 * <p>Holds no Android types and no Swing, and never changes: each change gives a new one, which the apps keep for the open
 * note and the notebook writes down whole. Every rule is unit tested.
 */
final class TabLooks {
    /**
     * One tab's own look: null for each part that follows the note. A rung of {@link Reading#NONE} is the device's size. Its
     * line numbers in the margin (the owner, 2026-12-01; {@link Numbering}) are the tab's alone: null, none.
     */
    static final class Look {
        final Boolean lines; final Integer rung; final Boolean numbers;
        Look(Boolean lines,Integer rung){this(lines,rung,null);}
        Look(Boolean lines,Integer rung,Boolean numbers){this.lines=lines;this.rung=rung==null?null:Reading.stored(rung);this.numbers=Boolean.TRUE.equals(numbers)?Boolean.TRUE:null;}
        /** Nothing of its own: the tab follows the note in its lines and size, and has no numbers. */
        boolean empty(){return lines==null&&rung==null&&numbers==null;}
        @Override public boolean equals(Object o){return o instanceof Look&&java.util.Objects.equals(lines,((Look)o).lines)&&java.util.Objects.equals(rung,((Look)o).rung)&&java.util.Objects.equals(numbers,((Look)o).numbers);}
        @Override public int hashCode(){return java.util.Objects.hash(lines,rung,numbers);}
        @Override public String toString(){return "Look("+lines+","+rung+","+numbers+")";}
    }

    private static final TabLooks NONE=new TabLooks(new LinkedHashMap<>());
    private final Map<String,Look> own;
    private TabLooks(Map<String,Look> own){this.own=own;}

    /** No tab with a look of its own: every tab follows the note. */
    static TabLooks none(){return NONE;}

    /** From what the notebook keeps: by tab, a look; empty ones are left out. */
    static TabLooks from(Map<String,Look> rows) {
        Map<String,Look> kept=new LinkedHashMap<>();
        if(rows!=null)for(Map.Entry<String,Look> one:rows.entrySet())if(one.getValue()!=null&&!one.getValue().empty())kept.put(TabFiles.key(one.getKey()),one.getValue());
        return kept.isEmpty()?NONE:new TabLooks(kept);
    }

    /** Every tab with a look of its own, by its key, for the notebook to write down. */
    Map<String,Look> rows(){return Collections.unmodifiableMap(own);}

    boolean isEmpty(){return own.isEmpty();}

    /** One tab's own look, or null where it follows the note in both. */
    Look of(String tab){return own.get(TabFiles.key(tab));}

    /** Whether a tab shows its writing lines: its own say, else the note's. */
    boolean lines(String tab,boolean note){Look l=of(tab);return l==null||l.lines==null?note:l.lines;}

    /** The rung a tab is read at: its own (which may be the device's), else the note's; {@link Reading#NONE} for the device's. */
    int rung(String tab,int note){Look l=of(tab);return l==null||l.rung==null?Reading.stored(note):l.rung;}

    /** A tab given its writing lines on or off; null to follow the note again. */
    TabLooks withLines(String tab,Boolean on){Look l=of(tab);return with(tab,new Look(on,l==null?null:l.rung,l==null?null:l.numbers));}

    /** Whether a tab shows its line numbers in the margin: only where it was asked to. */
    boolean numbers(String tab){Look l=of(tab);return l!=null&&Boolean.TRUE.equals(l.numbers);}

    /** A tab given its line numbers in the margin, or not. */
    TabLooks withNumbers(String tab,boolean on){Look l=of(tab);return with(tab,new Look(l==null?null:l.lines,l==null?null:l.rung,on));}

    /** A tab given a rung ({@link Reading#NONE} for the device's size); null to follow the note again. */
    TabLooks withRung(String tab,Integer rung){Look l=of(tab);return with(tab,new Look(l==null?null:l.lines,rung,l==null?null:l.numbers));}

    private TabLooks with(String tab,Look look) {
        Map<String,Look> next=new LinkedHashMap<>(own);
        if(look.empty())next.remove(TabFiles.key(tab));else next.put(TabFiles.key(tab),look);
        return next.isEmpty()?NONE:new TabLooks(next);
    }

    /**
     * Whether a change made from the open note goes to the note itself rather than to its tab: where the note has one tab
     * (whatever its name), the tab is the note, and Home, which draws the note, says the same as the page.
     */
    static boolean wholeNote(String body){return Sections.of(body).size()<=1;}

    /**
     * A tab added from the one that was open (the owner chose this, 2026-11-16): the new tab starts with the lines and size the
     * person was looking at, as its own where that tab had its own and following the note where that tab did.
     *
     * @param from the tab that was open, as it is called now (after {@link #carried}, where adding a tab named it)
     * @param added the new tab
     */
    TabLooks added(String from,String added) {
        Look l=of(from);
        return with(added,l==null?new Look(null,null):l);
    }

    /**
     * The note's tabs renamed here, as {@link TabFiles#carried} says (a rename, a first tab given a name): each look goes with
     * its tab, all at once, so one renamed onto another's old name is not taken twice. A tab whose name nothing took keeps its
     * look; one whose name was taken by a renamed tab gives way to it.
     */
    TabLooks carried(Map<String,String> carried) {
        if(carried==null||carried.isEmpty()||own.isEmpty())return this;
        Map<String,Look> next=new LinkedHashMap<>();
        for(Map.Entry<String,Look> one:own.entrySet()) {
            String to=carried.get(one.getKey());
            if(to!=null)next.put(TabFiles.key(to),one.getValue());
        }
        for(Map.Entry<String,Look> one:own.entrySet())
            if(!carried.containsKey(one.getKey())&&!next.containsKey(one.getKey()))next.put(one.getKey(),one.getValue());
        return next.isEmpty()?NONE:new TabLooks(next);
    }

    /** Only the tabs the note has: a removed tab's look goes with it, so a tab given its name later starts as the note. */
    TabLooks kept(String body) {
        if(own.isEmpty())return this;
        Set<String> there=new HashSet<>();
        for(Sections.Section one:Sections.of(body))there.add(TabFiles.key(one.name));
        Map<String,Look> next=new LinkedHashMap<>();
        for(Map.Entry<String,Look> one:own.entrySet())if(there.contains(one.getKey()))next.put(one.getKey(),one.getValue());
        return next.size()==own.size()?this:next.isEmpty()?NONE:new TabLooks(next);
    }

    /**
     * The note's lines set for the whole note (from Home's menu, where no tab is open): every tab follows it again. Their sizes
     * stay their own.
     */
    TabLooks noteLines() {
        Map<String,Look> next=new LinkedHashMap<>();
        for(Map.Entry<String,Look> one:own.entrySet())if(one.getValue().rung!=null||one.getValue().numbers!=null)next.put(one.getKey(),new Look(null,one.getValue().rung,one.getValue().numbers));
        return next.isEmpty()?NONE:new TabLooks(next);
    }

    /** The note's size set for the whole note: every tab follows it again; their lines stay their own. */
    TabLooks noteRung() {
        Map<String,Look> next=new LinkedHashMap<>();
        for(Map.Entry<String,Look> one:own.entrySet())if(one.getValue().lines!=null||one.getValue().numbers!=null)next.put(one.getKey(),new Look(one.getValue().lines,null,one.getValue().numbers));
        return next.isEmpty()?NONE:new TabLooks(next);
    }

    @Override public boolean equals(Object o){return o instanceof TabLooks&&own.equals(((TabLooks)o).own);}
    @Override public int hashCode(){return own.hashCode();}
    @Override public String toString(){return own.toString();}
}
