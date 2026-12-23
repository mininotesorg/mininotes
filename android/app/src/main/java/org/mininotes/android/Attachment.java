// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

/**
 * What a file kept with a note is allowed to be. A file arrives from another app, so nothing about it can
 * be trusted: the name is whatever that app said, the type may be missing, and the size may be more than a
 * pad should swallow. Holds no Android types, so these rules are unit tested without a device.
 */
final class Attachment {
    /** One file, at most. Big enough for a photograph or a scan, small enough to copy without a wait. */
    static final long LIMIT=25L*1024*1024;
    /** What a pad will hold in files altogether before it says so. */
    static final long PLENTY=500L*1024*1024;
    /** What a file is called when the app it came from would not say. */
    static final String UNNAMED="file";
    /** What a file is when nothing says what it is: something to hand to whatever will take it. */
    static final String ANYTHING="application/octet-stream";

    /**
     * The name to keep. Another app's name for a file can carry a path, a newline, or three hundred
     * characters; none of that is a name, and a path is how a backup writes outside the folder it was
     * unpacked into. What is left is the last part of it, on one line, short enough to read.
     */
    static String named(String given) {
        if(given==null)return UNNAMED;
        String one=given.replace('\\','/');
        int last=one.lastIndexOf('/');
        if(last>=0)one=one.substring(last+1);
        StringBuilder kept=new StringBuilder();
        for(int at=0;at<one.length();at++) {
            char c=one.charAt(at);
            if(c=='\n'||c=='\r'||c=='\t'||c<' ')kept.append(' ');
            else kept.append(c);
        }
        String name=kept.toString().trim();
        while(name.startsWith("."))name=name.substring(1).trim();
        if(name.length()>120)name=name.substring(0,120).trim();
        return name.isEmpty()?UNNAMED:name;
    }

    /** What the file is, as a type something else can open, or the type that means "anything". */
    static String kind(String given) {
        if(given==null)return ANYTHING;
        String said=given.trim();
        if(said.isEmpty()||said.indexOf('/')<0)return ANYTHING;
        return said.length()>120?ANYTHING:said;
    }

    /**
     * The type a file is sent to another app as (decision 280). A text file said to be text, a .md or a .txt, went into
     * WhatsApp as its words in a message, not as the file (the owner, 2026-10-29): a chat app reads "text/" as words to
     * send. Said to be a file like any other, it goes as the file. Every other kind is said as it is.
     */
    static String sentAs(String given) {
        String said=kind(given);
        return said.regionMatches(true,0,"text/",0,5)?ANYTHING:said;
    }

    /** How big it is, said the way a person would say it. */
    static String size(long bytes) {
        // The unit in the language chosen ("Ko", "Mo", "КБ"), one template each; the number as it always was.
        if(bytes<0)return Say.t("{0} bytes","0");
        if(bytes<1024)return bytes==1?Say.t("1 byte"):Say.t("{0} bytes",String.valueOf(bytes));
        if(bytes<1024*1024)return Say.t("{0} KB",String.valueOf(Math.round(bytes/1024f)));
        double mb=bytes/(1024d*1024d);
        if(mb<10)return Say.t("{0} MB",String.valueOf(Math.round(mb*10)/10d));
        return Say.t("{0} MB",String.valueOf(Math.round(mb)));
    }

    /** Whether one file is more than a pad will take. */
    static boolean tooBig(long bytes){return bytes>LIMIT;}

    /** What a paste on a note does, by what is on the clipboard (see {@link #pasted}). */
    enum Pasted { FILES, WORDS, PICTURE, NOTHING }

    /**
     * What a paste on a note does, as a messaging app takes one (the owner's ask, 2026-10-01: "a Ctrl+V after a screenshot
     * from an app like Greenshot should attach the file directly, as WhatsApp does"): files copied in Explorer are kept
     * with the note; words are pasted as words, even where a picture of them comes too - a table copied from a spreadsheet
     * brings both, and a note is writing; and a picture with no words - a screenshot, a picture copied in a browser - is
     * kept with the note as a file.
     *
     * @param words whether there are words on it that are more than spaces
     */
    static Pasted pasted(boolean files,boolean words,boolean picture) {
        if(files)return Pasted.FILES;
        if(words)return Pasted.WORDS;
        return picture?Pasted.PICTURE:Pasted.NOTHING;
    }

    /** What From the clipboard attaches, by what is on the clipboard (see {@link #copied}). */
    enum Copied { FILES, PICTURE, WORDS, NOTHING }

    /**
     * What Attach a file's From the clipboard keeps (the owner, 2026-12-04: it "takes anything copied: a file, a picture, or
     * text (attached as a .txt)"; decision 363): files copied in Explorer or Files first, then a picture, then words, kept
     * as a text file. Not as a paste on the page, where words stay words ({@link #pasted}): asked for a file, a table copied
     * from a spreadsheet is its picture, and words alone are a file of them.
     *
     * @param words whether there are words on it that are more than spaces
     */
    static Copied copied(boolean files,boolean picture,boolean words) {
        if(files)return Copied.FILES;
        if(picture)return Copied.PICTURE;
        return words?Copied.WORDS:Copied.NOTHING;
    }

    /** The most of copied words' first line that names their file. */
    static final int WORDS_NAME=40;

    /**
     * The name copied words are kept under: their first line with words in it, as a note without a title is called by its
     * first line, cut at {@link #WORDS_NAME} and without what a file's name cannot hold, then ".txt"; "Text.txt" where no
     * line can name it.
     */
    static String wordsName(String words) {
        String first="";
        if(words!=null)for(String line:words.split("\\R")){String tidy=line.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").replaceAll("\\s+"," ").trim();if(!tidy.isEmpty()){first=tidy;break;}}
        if(first.length()>WORDS_NAME)first=first.substring(0,WORDS_NAME).trim();
        // A name Windows would refuse, or that hides its ending: dots and spaces at the end go.
        first=first.replaceAll("[. ]+$","");
        return (first.isEmpty()?"Text":first)+".txt";
    }

    private static final java.time.format.DateTimeFormatter NAMED=java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm",java.util.Locale.ENGLISH);

    /** "Picture 1 Oct, 12:05.png": a pasted picture named for when it came, as a recording is - nothing else says what it is. */
    static String picture(java.time.ZonedDateTime when){return "Picture "+NAMED.format(when)+".png";}
    static String picture(long when){return picture(java.time.ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(when),java.time.ZoneId.systemDefault()));}

    /**
     * Where a file sits inside a backup. The name is the row's own id, which the app made, so a backup
     * written by this app can never name a path; one written by anything else is refused on the way in.
     */
    static String entry(String id){return "files/"+id;}

    /**
     * The id a backup entry is for, or null if that entry is not a file of ours. A zip can name any path
     * it likes, including one climbing out of the folder it is unpacked into, so only a plain id is taken.
     */
    static String idOf(String entry) {
        if(entry==null||!entry.startsWith("files/"))return null;
        String id=entry.substring("files/".length());
        if(id.isEmpty()||id.length()>64)return null;
        for(int at=0;at<id.length();at++) {
            char c=id.charAt(at);
            boolean plain=(c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='-';
            if(!plain)return null;
        }
        return id;
    }

    private Attachment(){}
}
