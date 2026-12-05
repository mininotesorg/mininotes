// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Looking for a setting (the owner, 2026-12-01: "a search bar in Settings (e.g. "Partagé"), and the main search finding
 * settings"; decision 367). Settings is one long page of sections; the bar at its top keeps the sections that answer what is
 * typed and puts the others away, and the main search lists the sections that answer, each opening Settings on it.
 *
 * <p>A section answers when every word typed is in its heading or in one of its lines, as the screen says them in the
 * language in use, letters compared without capitals or accents: "partage" finds "Partagé". In Settings the lines are read
 * from the screen itself, so nothing shown can be missed; the main search, which has no screen to read, goes by the lists
 * here ({@link #PC}, {@link #PHONE}): every section's heading, and the names of its switches and choices.
 *
 * <p>Holds no Android types and no Swing: both apps ask it, and its rule is unit tested.
 */
final class SettingsFind {
    private SettingsFind(){}

    /** Letters as they are compared: no capitals, no accents, one space between words. */
    static String plain(String said) {
        if(said==null)return "";
        String apart=Normalizer.normalize(said,Normalizer.Form.NFD).replaceAll("\\p{M}+","");
        return apart.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").trim();
    }

    /** Whether a section answers what is typed: every word of it in the heading or in one of the lines. Nothing typed answers nothing. */
    static boolean answers(String typed,String heading,Collection<String> lines) {
        String wanted=plain(typed);
        if(wanted.isEmpty())return false;
        StringBuilder all=new StringBuilder(plain(heading));
        if(lines!=null)for(String one:lines)all.append('\n').append(plain(one));
        for(String word:wanted.split(" "))if(all.indexOf(word)<0)return false;
        return true;
    }

    /** One section, for the main search: its heading and its lines, in English, as the screens are given them. */
    static final class Section {
        final String heading;final List<String> lines;
        Section(String heading,String... lines){this.heading=heading;this.lines=Arrays.asList(lines);}
    }

    /** The PC's Settings, in its order. */
    static final List<Section> PC=Arrays.asList(
        new Section("Language"),
        new Section("Translation"),
        new Section("Security"),
        new Section("Backup","Backups…"),
        new Section("Sync","Sync automatically","Send changes"),
        new Section("Sharing","What is shared with you arrives in"),
        new Section("What the marks mean"),
        new Section("How notes travel","Relays"),
        new Section("Direct connections","Let devices reach this PC directly"),
        new Section("Updates","Update automatically","Check now"),
        new Section("While the window is closed","Keep listening"),
        new Section("Window","Show the tree","Dock","Search","Recent","Recent keeps","Text size of notes","Temp: things stay","Temp: a notepad that stays",
            "Temp: send what is in it","Temp: also show on Home"),
        new Section("Pictures and files",Shrink.SWITCH,Shrink.ALREADY),
        new Section("Writing colours","Show who wrote what","My writing colour"));

    /** The phone's Settings, in its order. Language has no heading there: its line is its own. */
    static final List<Section> PHONE=Arrays.asList(
        new Section("Language"),
        new Section("Security"),
        new Section("Backup","Backups…"),
        new Section("Sync","Sync automatically","Send changes"),
        new Section("Sharing","What is shared with you arrives in"),
        new Section("What the marks mean"),
        new Section("View","Keyboard learns from my notes","Text size of notes"),
        new Section("Show on Home","Dock","Search","Favourites","Recent","Temp","Shared with me","Archive","Bin","Recent keeps","Temp: a notepad that stays",
            "Temp: send what is in it","Temp: also show on Home"),
        new Section("Pictures and files",Shrink.SWITCH,Shrink.ALREADY),
        new Section("Writing colours","Show who wrote what","My colour"),
        new Section("While the pad is closed"),
        new Section("How notes travel"),
        new Section("Updates"));

    /**
     * The sections the main search lists for what is typed, by their English headings, in Settings' order: each said in the
     * language in use ({@link Say#t}) before it is compared. First, {@link #WHOLE} where the word Settings itself answers:
     * the page, opened as it is. None until enough is typed to look for (SearchTerm).
     */
    static List<String> found(String typed,List<Section> sections) {
        List<String> out=new ArrayList<>();
        if(!SearchTerm.enough(typed))return out;
        if(answers(typed,Say.t("Settings"),null))out.add(WHOLE);
        for(Section one:sections) {
            List<String> said=new ArrayList<>();
            for(String line:one.lines)said.add(Say.t(line));
            if(answers(typed,Say.t(one.heading),said))out.add(one.heading);
        }
        return out;
    }
    /** Settings as a whole, among what {@link #found} gives. */
    static final String WHOLE="";

    /** A section as the main search names it: "Settings › Sharing"; the whole page, "Settings". */
    static String line(String heading){return WHOLE.equals(heading)?Say.t("Settings"):Say.t("Settings")+" › "+Say.t(heading);}
}
