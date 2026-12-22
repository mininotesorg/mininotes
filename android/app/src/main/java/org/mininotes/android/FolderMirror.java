// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Notes, folders and files kept outside Mininotes too, and kept in step both ways (decisions 162, 174, 178, 197): what is
 * new, changed, moved or renamed, changed on both sides, lost, and what is written out. Moved here from the PC's
 * DesktopOnDisk so the phone decides the same way (decision 379): one logic, no Android and no Swing in it. Each app gives
 * it only an {@link Access}, its way of listing, reading and writing a folder; the PC by path, the phone through Android's
 * folder picker.
 *
 * <p>A note is written as Markdown (NoteFile) in a folder anywhere; a change made to the file outside is taken in as the
 * owner's own edit. Changed on both sides since Mininotes last wrote it, the owner is asked, and nothing is written over
 * until then. A folder kept outside is a folder of such files, its folders as folders, and any other file in it (a .docx, a
 * picture) one of the folder's files in Mininotes, the same bytes on both sides.
 *
 * <p>Which file is which, and what it said when Mininotes last wrote or read it, is kept in the notebook (the table ondisk,
 * this device's own). Its place is the platform's own "where": a path on the PC. A file not where it was is looked for by
 * the id in its header, or by its bytes, and followed; one that cannot be found is lost, and says why.
 *
 * <p>Never written out: a private space and anything in it, and anything while the notebook is locked (decision 114's
 * guard, at this door). Blocking: run on the notebook's worker.
 */
class FolderMirror {
    /**
     * What a platform gives the mirror: its folders, listed, read and written. A place is an opaque string, "where": a
     * Windows path on the PC, a folder picker's address on the phone. Only the platform takes it apart.
     */
    interface Access {
        /** What is at a place now, or null where nothing is. */
        Entry stat(String where);
        /** What a folder holds, in the platform's own order. */
        List<Entry> list(String folder) throws IOException;
        byte[] read(String where) throws IOException;
        /** A file's bytes as they stream: a film is never held in memory to be compared. */
        InputStream open(String where) throws IOException;
        /** The whole file written, replacing what was there, never half written. */
        void write(String where,byte[] bytes) throws IOException;
        /** A folder made, with those above it that are missing. */
        void makeFolder(String where) throws IOException;
        /** Renamed or moved, never over something already there. */
        void move(String from,String to) throws IOException;
        /** The file's kind as a MIME type, or null where it cannot be said. */
        String kind(String where) throws IOException;
        /** The place a name in a folder has, whether anything is there yet or not. */
        String child(String folder,String name);
        /** The folder a place is in; null at the top. */
        String parent(String where);
        /** The place's own name; null for a drive itself. */
        String name(String where);
        /** Whether two places are one: on Windows, case does not count. */
        boolean same(String a,String b);
        /** Whether a place is a folder, or anywhere inside it. */
        boolean within(String where,String folder);
        /** A place inside a folder that moved, where it is now. */
        String moved(String where,String was,String now);
        /** The order names are taken in, so two runs take them the same way. */
        int order(String a,String b);
        /** Whether a place is on a drive, or a share, that is not there now: unplugged, not lost. */
        boolean away(String where);
        /**
         * A file deleted there: only one whose bytes were just moved into the app's bin and checked there (decision 380e), or
         * a note's file whose words the notebook holds, put in the bin in Mininotes (decision 380a); never anything else.
         */
        void delete(String where) throws IOException;
        /**
         * A folder taken away, only where it holds nothing but what Mininotes itself put there (the PC's Explorer mark): one
         * whose things were each just moved into the bin (decision 380a). False where something else is in it: left as it is.
         */
        boolean removeFolder(String where) throws IOException;
        /** The drive a place is on, as the platform names it (E:, an SD card), for "not connected"; "" where it has none. */
        default String drive(String where){return "";}
        /** A line for the platform's log, when something could not be looked at. */
        default void log(String line){}
        /** Where a folder is, said as its owner reads it on this device: the path on the PC, Documents › Mininotes › X on a phone. */
        default String line(String where){return where;}
    }
    /** One thing in a folder, as listed: its place, its name, and what is needed to see a change without reading it. */
    record Entry(String where,String name,boolean folder,long size,long modified) {}

    static final String NOTE="note",FOLDER="folder";
    /**
     * Any other file in a folder kept on disk, a .docx, a picture, a PDF: one of the folder's files in Mininotes, the same
     * bytes on both sides, so it is changed in Word or LibreOffice and goes to the owner's other devices (the owner,
     * 2026-10-14: "could Mininotes sync any type of file?"; docs/FILES.md, own devices first).
     */
    static final String FILE="file";
    /** Why a file is lost: not where it was; on a drive that is not connected; holding another note; too long to take in. */
    static final String GONE="gone",DRIVE="drive",OTHER="other",LONG="long";
    /**
     * Changed in Mininotes and in its file since Mininotes last wrote it, and waiting for the owner to say which words both
     * keep (the owner, 2026-10-14: "let's ask first"). Until then neither is written over.
     */
    static final String ASK="ask";
    /**
     * A file of a folder kept on disk no longer in Mininotes, deleted or moved out of the folder there: the file on disk stays
     * as it is, never deleted, and never taken in again as a new one. Not a lost thing: nothing is drawn for it.
     */
    static final String OUT="out";
    /**
     * A file shared through Mininotes whose syncing the owner switched off: still linked, so it can be switched on again,
     * nothing taken in or written out meanwhile (the owner, 2026-10-16: "after clicking stop syncing, we should have the
     * option, synchronise"). Not a lost thing: nothing is drawn for it but the switch.
     */
    static final String OFF="off";
    /**
     * A file whose one copy was outside, put in the bin in Mininotes: its bytes moved into the app, the file outside gone, so
     * Put back writes it there again (decision 380e). Not a lost thing: nothing is drawn for it.
     */
    static final String BINNED="bin";
    /** How long a file on disk is left unchanged before it is taken in: one still being copied or saved is not half taken. */
    static final long SETTLED=3000;
    /**
     * How long a thing must stay missing, over two looks at least, before it is taken as deleted outside. OneDrive, Dropbox
     * and Syncthing replace a file by deleting it and writing it again, and a move by copying then deleting leaves a moment
     * with neither; a minute covers a large file downloaded again, and a deletion then only travels a minute later.
     */
    static final long GONE_FOR=60_000;
    /** The time, for how long something has been missing; the tests move it on. */
    volatile java.util.function.LongSupplier clock=System::currentTimeMillis;
    /** How deep a folder kept on disk is looked through: deeper than anybody nests, short of a loop. */
    static final int DEEPEST=12;
    /**
     * The most a file is read at: well past what a note holds (24,000 characters, four bytes each at most), so a file
     * that big is too long without anybody reading a film into memory to find out.
     */
    static final long LARGEST=200_000;

    /** One note, folder or file kept outside, as the notebook keeps it; where is the platform's own place for it. */
    record Link(String id,String kind,String where,String hash,long at,long revision,String head,String under,String lost) {
        boolean note(){return NOTE.equals(kind);}
        boolean folder(){return FOLDER.equals(kind);}
        boolean file(){return FILE.equals(kind);}
        boolean isLost(){return !lost.isEmpty();}
        Link at(String place){return new Link(id,kind,place,hash,at,revision,head,under,lost);}
        Link lost(String why){return new Link(id,kind,where,hash,at,revision,head,under,why);}
        Link under(String folder){return new Link(id,kind,where,hash,at,revision,head,folder,lost);}
        Link named(String name){return new Link(id,kind,where,hash,at,revision,name,under,lost);}
        Link seen(String newHash,long newAt,long newRevision,String newHead){return new Link(id,kind,where,newHash,newAt,newRevision,newHead,under,"");}
    }

    /** What a look at one thing did, for what is said and drawn again. */
    /** MADE: a file written for something new in Mininotes; ADDED: a note made from a file put in a folder kept on disk. */
    /** FILE_ADDED, FILE_TAKEN: a folder's file put there, or changed there, taken in. */
    /** SET_ASIDE: a file read only here, changed outside, then a new version came: the changed one kept beside it, its name said. */
    /** DELETED: gone from the folder outside, so put in the bin in Mininotes (decision 380a). */
    /** NOT_BACK: put back from the bin, but no copy of its bytes here yet to write out; said once. */
    enum Did { NOTHING, WROTE, TOOK_IN, BOTH, READ_ONLY, LOST, FOUND, LEFT, MADE, ADDED, FILE_ADDED, FILE_TAKEN, SET_ASIDE, DELETED, NOT_BACK }
    record Change(String id,Did did,String name) {}

    final NoteStore store;
    final Access access;
    final Predicate<String> privately;
    final BooleanSupplier locked;
    /** Each thing kept outside, by id: "" while all is well, else why it is lost. What the icons' marks are drawn from. */
    volatile Map<String,String> states=Map.of();
    /** Where each is, and those written into a folder kept outside, which go with that folder: for the menus and the line. */
    private volatile Map<String,String> wheres=Map.of();
    private volatile Set<String> underFolders=Set.of();
    private volatile Set<String> offFiles=Set.of();
    /** Where the owner's other devices keep a folder outside, by its id here: {device, line}, for "Also on …" (decision 379). */
    private volatile Map<String,List<String[]>> elsewhere=Map.of();

    /**
     * @param privately whether an id is a private space's or in one: never written out (decision 111)
     * @param locked    whether the notebook is locked, or locking: nothing is written out then
     */
    FolderMirror(NoteStore store,Access access,Predicate<String> privately,BooleanSupplier locked) {
        this.store=store;this.access=access;
        this.privately=privately==null?id->false:privately;this.locked=locked==null?()->false:locked;
        // The store asks the mirror where a file's only copy is (decision 380e): every reader of a file's bytes goes through it.
        store.mirror=this;
    }

    // ---- the notebook's side ----------------------------------------------------------------------------------------
    // The cursor and the database are never named here, so the same lines compile against the phone's SQLite and the PC's.

    List<Link> kept() {
        List<Link> all=new ArrayList<>();
        try(var c=store.getReadableDatabase().rawQuery("SELECT id,kind,path,hash,at,revision,head,under,lost FROM ondisk ORDER BY rowid",null)) {
            while(c.moveToNext())all.add(new Link(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getString(7),c.getString(8)));
        }
        return all;
    }
    Link kept(String id) {
        if(id==null)return null;
        try(var c=store.getReadableDatabase().rawQuery("SELECT id,kind,path,hash,at,revision,head,under,lost FROM ondisk WHERE id=?",new String[]{id})) {
            return c.moveToFirst()?new Link(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getString(7),c.getString(8)):null;
        }
    }
    /** The column keeps its old name, path: the PC's rows are its paths as they always were, the phone's its own places. */
    private void put(Link l) {
        store.getWritableDatabase().execSQL("INSERT OR REPLACE INTO ondisk(id,kind,path,hash,at,revision,head,under,lost) VALUES(?,?,?,?,?,?,?,?,?)",
            new Object[]{l.id,l.kind,l.where,l.hash,l.at,l.revision,l.head,l.under,l.lost});
    }
    private void forget(String id){store.getWritableDatabase().execSQL("DELETE FROM ondisk WHERE id=? OR under=?",new Object[]{id,id});}

    /** Whether a thing is kept outside, and how: null for not, "" for kept and well, else why it is lost. */
    String state(String id){return id==null?null:states.get(id);}

    void refreshStates() {
        Map<String,String> now=new HashMap<>(),where=new HashMap<>();Set<String> under=new HashSet<>();
        Set<String> off=new HashSet<>();
        for(Link l:kept()) {
            if(OUT.equals(l.lost)||BINNED.equals(l.lost))continue;
            if(OFF.equals(l.lost)){off.add(l.id);where.put(l.id,l.where);continue;}
            now.put(l.id,l.lost);where.put(l.id,l.where);if(!l.under.isEmpty())under.add(l.id);
        }
        states=Collections.unmodifiableMap(now);wheres=Collections.unmodifiableMap(where);underFolders=Collections.unmodifiableSet(under);offFiles=Collections.unmodifiableSet(off);
        // What the owner's other devices are told this one keeps outside, for their line "Also on …" (decision 379).
        Map<String,String> lines=new HashMap<>();
        for(Link l:kept())if(l.folder()&&l.under.isEmpty())try{lines.put(l.id,access.line(l.where));}catch(RuntimeException unsaid){lines.put(l.id,"");}
        try{store.keptHere(lines);elsewhere=withFoldersInside(store.keptElsewhere());}catch(RuntimeException notNow){access.log("what is kept outside could not be noted for the other devices");}
    }

    /**
     * Where the owner's other devices keep a folder, for each folder inside one they keep too: that one's line and the names
     * below it, as each device writes its folders under their names. The cards say only the folders kept themselves.
     */
    private Map<String,List<String[]>> withFoldersInside(Map<String,List<String[]>> roots) {
        Map<String,List<String[]>> all=new HashMap<>(roots);
        for(Map.Entry<String,List<String[]>> root:roots.entrySet())linesInside(root.getKey(),root.getValue(),all,0);
        return Collections.unmodifiableMap(all);
    }
    private void linesInside(String folder,List<String[]> there,Map<String,List<String[]>> all,int depth) {
        if(depth>DEEPEST)return;
        for(String[] sub:foldersIn(folder)) {
            if(all.containsKey(sub[0]))continue;
            List<String[]> lines=new ArrayList<>();
            for(String[] one:there)lines.add(new String[]{one[0],below(one[1],NoteFile.fileName(sub[1]))});
            all.put(sub[0],lines);
            linesInside(sub[0],lines,all,depth+1);
        }
    }
    /** A device's line for a folder, and a name below it, joined as that line already joins its folders. */
    static String below(String line,String name) {
        String between=line.contains("\\")?"\\":line.contains(PhonePlaces.BETWEEN.strip())?PhonePlaces.BETWEEN:"/";
        return line.endsWith(between)?line+name:line+between+name;
    }

    /** Where the owner's other devices keep this folder outside, as their cards said: {device, line}; none where nobody does. */
    List<String[]> elsewhere(String id){List<String[]> got=id==null?null:elsewhere.get(id);return got==null?List.of():got;}
    /** Whether anything at all is kept outside on this device: a look is worth taking only then. */
    boolean keepsAnything(){return !states.isEmpty()||!offFiles.isEmpty();}
    /** Whether a file shared through Mininotes is linked to its file on this device with syncing switched off. */
    boolean syncOff(String id){return id!=null&&offFiles.contains(id);}
    /** Whether a file is linked to a file on this device on its own (Share a file through Mininotes), syncing or not. */
    boolean linkedFile(String id){Link l=id==null?null:kept(id);return l!=null&&l.file()&&l.under.isEmpty()&&!OUT.equals(l.lost);}

    /**
     * Syncing with the file on this device switched off or on again. Off: nothing is taken in or written out, and both stay
     * as they are. On: the next look makes them agree, asking which version to keep where both changed meanwhile.
     */
    void syncing(String id,boolean on) {
        Link l=kept(id);
        if(l==null||!l.file())throw new IllegalStateException("That file is not linked to a file on this PC.");
        if(on){if(OFF.equals(l.lost))put(new Link(l.id,l.kind,l.where,l.hash,0,l.revision,l.head,l.under,""));}
        else if(!OFF.equals(l.lost))put(l.lost(OFF));
        refreshStates();
    }

    /** Whether a folder of this device may be kept in step inside this folder of Mininotes: Home, or one not kept outside. */
    boolean maySyncInto(String in){return in==null||NoteStore.home(in)||kept(in)==null&&whereOf(in)==null;}
    /** Where a thing kept outside is, as last read; null for one not kept. */
    String whereOf(String id){return id==null?null:wheres.get(id);}
    /** Whether it was written into a folder kept outside, and so is kept, or kept inside only, with that folder. */
    boolean underFolder(String id){return id!=null&&underFolders.contains(id);}

    /** The refusal, said before anything is written: a private thing, or a locked notebook, is never written out. */
    private void mayWrite(String id) {
        if(locked.getAsBoolean())throw new IllegalStateException("Mininotes is locked, so nothing is written out.");
        if(id==null||privately.test(id))throw new IllegalStateException("What is private is never written out of Mininotes.");
    }

    // ---- keeping a note as a file -----------------------------------------------------------------------------------

    /** A note kept as a file in a folder chosen: written there as its name, .md, and kept up to date from now on. */
    Link keepNote(String id,String folder) throws IOException{return keepNote(id,folder,"",null);}

    /**
     * A note kept as the file named in a save box: its title, unless another name was typed there, which the note then
     * takes, as a file renamed outside gives the note its name. A file of that name already there is never written over:
     * the note is kept beside it, as Name (2).md.
     */
    Link keepNoteAs(String id,String file) throws IOException {
        mayWrite(id);
        NoteStore.Note n=store.get(id);
        if(n==null||n.deleted)throw new IllegalStateException("This note is not here.");
        if(kept(id)!=null)throw new IllegalStateException("This note is already kept as a file.");
        String stem=NoteFile.fileName(NoteFile.nameOf(access.name(file)));
        if(!stem.equals(NoteFile.fileName(name(n)))) {
            var db=store.getWritableDatabase();db.beginTransaction();
            try {
                store.keepVersion(id,"");
                NoteStore.Note renamed=store.get(id).copy();renamed.title=stem;renamed.revision=n.revision+1;
                renamed.updated=System.currentTimeMillis();renamed.by=Writers.ME;store.save(renamed);
                db.setTransactionSuccessful();
            } finally{db.endTransaction();}
        }
        return keepNote(id,access.parent(file),"",stem);
    }

    private Link keepNote(String id,String folder,String under,String named) throws IOException {
        mayWrite(id);
        NoteStore.Note n=store.get(id);
        if(n==null||n.deleted)throw new IllegalStateException("This note is not here.");
        Link was=kept(id);
        if(was!=null)throw new IllegalStateException("This note is already kept as a file.");
        String file=free(folder,named!=null?named:NoteFile.fileName(name(n)),NoteFile.EXTENSION);
        byte[] bytes=NoteFile.write(id,"",n.body).getBytes(StandardCharsets.UTF_8);
        access.write(file,bytes);
        Link l=new Link(id,NOTE,file,hash(bytes),stamp(file),n.revision,"",under,"");
        put(l);files(l,n);refreshStates();
        return l;
    }

    /** What a note is called on its file: its title, else its first line, else Untitled. */
    static String name(NoteStore.Note n) {
        if(n.title!=null&&!n.title.isBlank())return n.title.strip();
        String first=Given.firstLine(n.body);
        return first.isEmpty()?"Untitled":first;
    }

    /**
     * No longer kept outside: the note stays as it is, and so does the file, where it is. Neither is deleted. A file whose one
     * copy is outside is copied into the app first (decision 380e), or it would be a name with nothing behind it; one on a
     * drive not connected refuses, and the reason is said.
     *
     * @return the names of the files that could not be brought in, to be said; the rest is let go all the same
     */
    List<String> keepInsideOnly(String id) throws IOException {
        // One whose drive is not connected comes back: refused, in plain words, and nothing let go until it is. One that will
        // never be read here (gone outside, or in the bin with no bytes here) does not hold the rest back: its name is said.
        List<String> notIn=new ArrayList<>();
        for(Link l:kept())if(l.file()&&(l.id.equals(id)||l.under.equals(id)))
            try{bringIn(l);}catch(IOException|RuntimeException unreadable){if(access.away(l.where))throw unreadable;notIn.add(access.name(l.where));}
        forget(id);refreshStates();
        return notIn;
    }

    /**
     * The owner's answer for a note changed in both places, set up so the next look does the rest the usual way: the file's
     * words, by taking the note's change as seen (so only the file has changed, and it is taken in, Mininotes' words to
     * Versions); Mininotes' words, by keeping the file's in Versions and taking the file as seen (so only the note has
     * changed, and the file is written from it).
     */
    void settled(String id,boolean theFiles) throws IOException {
        Link l=kept(id);NoteStore.Note n=store.get(id);
        if(l==null||n==null)return;
        if(theFiles)put(l.seen(l.hash,l.at,n.revision,l.head));
        else {
            byte[] bytes=access.read(l.where);
            NoteFile.Read r=NoteFile.read(new String(bytes,StandardCharsets.UTF_8));
            store.keepVersion(id,n.revision,"",n.title,r.body());
            put(l.seen(hash(bytes),stamp(l.where),l.revision,l.head));
        }
        refreshStates();
    }

    /** Where a lost note's file is now, picked by its owner: followed only if its header says it is this note. */
    Change findIt(String id,String file) throws IOException {
        mayWrite(id);
        Link l=kept(id);
        if(l==null)throw new IllegalStateException("This note is not kept as a file.");
        if(tooBig(file))throw new IllegalStateException("That file is not this note's: it has no Mininotes id.");
        NoteFile.Read r=NoteFile.read(readText(file));
        if(!id.equals(r.id()))throw new IllegalStateException(r.id()==null?"That file is not this note's: it has no Mininotes id.":"That file is another note's.");
        for(Link other:kept())if(!other.id.equals(id)&&same(other.where,file))throw new IllegalStateException("That file is another note's.");
        l=l.at(file).lost("");put(l);
        Change c=check(l);refreshStates();
        return c.did()==Did.NOTHING?new Change(id,Did.FOUND,c.name()):c;
    }

    /**
     * A Markdown file opened, or dropped on Mininotes: a note kept as that file, where it is (docs/FILES.md, option B). A file
     * kept already is that note; one of a note no longer followed is followed again; any other becomes a new note, made in
     * {@code folder}, and the header that says which note it is is written into it.
     */
    NoteStore.Note open(String file,String folder) throws IOException {
        for(Link l:kept())if(l.note()&&same(l.where,file)){NoteStore.Note n=store.get(l.id);if(n!=null&&!n.deleted)return n;forget(l.id);}
        if(tooBig(file))throw new IllegalStateException("This file is too long for a note: 24,000 characters at most.");
        String text=readText(file);
        NoteFile.Read r=NoteFile.read(text);
        String stem=NoteFile.nameOf(access.name(file));
        String over=limits(stem.length()>160?stem.substring(0,160):stem,r.body());
        if(over!=null)throw new IllegalStateException("This file is too long for a note: 24,000 characters at most.");
        if(r.id()!=null) {
            NoteStore.Note n=store.get(r.id());Link l=kept(r.id());
            // A note that was kept as this file, or lost it: followed to it again, and whatever the file says now taken in.
            if(n!=null&&!n.deleted&&(l==null||l.isLost()||!exists(l.where))) {
                mayWrite(n.id);
                put(new Link(n.id,NOTE,file,"",0,n.revision,r.head(),l==null?"":l.under,""));
                check(kept(n.id));refreshStates();
                return store.get(n.id);
            }
        }
        NoteStore.Note n=new NoteStore.Note();
        n.book=NoteStore.home(folder)?Things.HOME:folder;n.title=stem.length()>160?stem.substring(0,160):stem;n.body=r.body();n.by=Writers.ME;
        mayWrite(n.id);
        store.save(n);
        // The file now says which note it is, so it is known wherever it is moved or renamed to.
        byte[] bytes=NoteFile.write(n.id,r.head(),n.body).getBytes(StandardCharsets.UTF_8);
        access.write(file,bytes);
        put(new Link(n.id,NOTE,file,hash(bytes),stamp(file),n.revision,r.head(),"",""));refreshStates();
        return n;
    }

    // ---- keeping a folder outside -----------------------------------------------------------------------------------

    /** A folder kept outside: a folder of its name in the one chosen, everything in it written there, both ways. */
    Link keepFolder(String id,String parent) throws IOException {
        mayWrite(id);
        String name=store.nameOf(id,true);
        if(name.isEmpty())throw new IllegalStateException("This folder is not here.");
        if(kept(id)!=null)throw new IllegalStateException("This folder is already kept on disk.");
        String dir=free(parent,NoteFile.fileName(name),"");
        access.makeFolder(dir);
        Link root=new Link(id,FOLDER,dir,"",stamp(dir),0,name,"","");
        put(root);
        mirror(root);refreshStates();
        return root;
    }

    /**
     * A folder kept outside as a folder that is there already, empty, of its name: the phone's picker can make the folder
     * itself, and a folder kept inside that one would be Projects in Projects. Anything else is refused: a folder with
     * something in it is Sync a folder's to take in.
     */
    Link keepFolderAt(String id,String dir) throws IOException {
        mayWrite(id);
        String name=store.nameOf(id,true);
        if(name.isEmpty())throw new IllegalStateException("This folder is not here.");
        if(kept(id)!=null)throw new IllegalStateException("This folder is already kept on disk.");
        for(Link l:kept())if(l.folder()&&(access.within(dir,l.where)||access.within(l.where,dir)))
            throw new IllegalStateException("That folder, or one in it, is already kept in step.");
        if(!isFolder(dir)||!access.list(dir).isEmpty())return keepFolder(id,dir);
        Link root=new Link(id,FOLDER,dir,"",stamp(dir),0,name,"","");
        put(root);
        mirror(root);refreshStates();
        return root;
    }

    /**
     * Share a file through Mininotes…: one file anywhere on this device, an .ods or a .docx, left where it is and opened by
     * its own program, kept in step with a file of the same bytes on Home, which goes to the owner's devices (the owner,
     * 2026-10-15: "we just reference the file, it stays outside the app, is opened by its associated app ... only the
     * synchronisation is done through Mininotes"). Whole versions travel, not edits merged inside: changed on two sides,
     * the owner is asked which version it keeps. A Markdown file is a note instead (Open a Markdown file…).
     */
    Link syncFile(String file) throws IOException {
        if(locked.getAsBoolean())throw new IllegalStateException("Mininotes is locked, so nothing is written out.");
        if(!isFile(file))throw new IllegalStateException("That file is not there.");
        String name=access.name(file);
        if(NoteFile.markdownFile(name))throw new IllegalStateException("A Markdown file becomes a note: Open a Markdown file… does that.");
        for(Link l:kept())if(same(l.where,file)||l.folder()&&access.within(file,l.where))throw new IllegalStateException("That file is already kept in step.");
        Entry at=access.stat(file);
        if(at==null)throw new IOException("That file is not there.");
        if(at.size()>Attachment.PLENTY)throw new IllegalStateException("That file is too big for Mininotes.");
        String fileHash=hashOf(file);
        NoteStore.Held made;
        try(InputStream in=access.open(file)){made=store.addFileExact(Things.HOME,name,access.kind(file),in);}
        Link l=new Link(made.id,FILE,file,fileHash,stamp(file),store.keptFileRevision(made.id),made.name,"","");
        put(l);refreshStates();
        return l;
    }

    /**
     * Keep a folder in sync…: a folder already on this device, everything in it, made a folder of Mininotes of its name on
     * Home, and kept in step both ways from now on, as a folder kept outside is (the owner, 2026-10-14: "could Mininotes
     * sync any type of file?"; docs/FILES.md). What Mininotes keeps goes to the owner's own devices, as everything does.
     * A drive itself, or a folder that is kept in step already or holds or is in one, is refused.
     */
    Link syncFolder(String dir) throws IOException {return syncFolder(dir,Things.HOME);}
    /**
     * The same, made in a folder of Mininotes ({@code in}: Home, or the folder whose + it was asked from; the owner, 2026-12-22:
     * "in + here, I should be able to add a folder, not importing it in the app but simply mirroring it"). Never in a folder
     * kept in step already: one folder outside is never inside another's.
     */
    Link syncFolder(String dir,String in) throws IOException {
        if(in==null||NoteStore.home(in))in=Things.HOME;
        if(!maySyncInto(in))throw new IllegalStateException("That folder, or one in it, is already kept in step.");
        if(locked.getAsBoolean())throw new IllegalStateException("Mininotes is locked, so nothing is written out.");
        if(!isFolder(dir))throw new IllegalStateException("That folder is not there.");
        if(access.parent(dir)==null||access.name(dir)==null)throw new IllegalStateException("A whole drive cannot be kept in step. Pick a folder on it.");
        for(Link l:kept())if(l.folder()&&(access.within(dir,l.where)||access.within(l.where,dir)))
            throw new IllegalStateException("That folder, or one in it, is already kept in step.");
        String name=access.name(dir);
        NoteStore.Shelf made=store.addCollectionIn(in,name);
        Link root=new Link(made.id,FOLDER,dir,"",stamp(dir),0,name,"","");
        put(root);
        mirror(root);refreshStates();
        return root;
    }

    /**
     * A folder kept outside made to agree both ways: what Mininotes has that the folder has not is written, and what the
     * folder has that Mininotes has not is taken in: a folder made there becomes a folder, a .md put there becomes a note,
     * and a note's file moved to another of its folders moves the note there. A file taken away is not taken as a note
     * deleted: the note is lost, and says so (docs/FILES.md).
     */
    List<Change> mirror(Link root) throws IOException {
        List<Change> changes=new ArrayList<>();
        if(!isFolder(root.where)) {
            String why=access.away(root.where)?DRIVE:GONE;
            if(!why.equals(root.lost)){put(root.lost(why));changes.add(new Change(root.id,Did.LOST,access.name(root.where)));}
            return changes;
        }
        if(root.isLost()){put(root.lost(""));changes.add(new Change(root.id,Did.FOUND,access.name(root.where)));}
        if(store.nameOf(root.id,true).isEmpty()) {
            // Its files still here, whose one copy is outside, copied in first: let go, they would point at nothing.
            for(Link l:kept())if(l.file()&&l.under.equals(root.id))
                try{bringIn(l);}catch(IOException|RuntimeException unreadable){access.log("a file of a folder let go could not be brought in");}
            forget(root.id);changes.add(new Change(root.id,Did.LEFT,access.name(root.where)));return changes;
        }
        Set<String> inside=new HashSet<>();
        fromMininotes(root,root.id,root.where,0,changes,inside);
        fromDisk(root,root.id,root.where,0,changes);
        // What the folder's side just took in is in the folder too, though Mininotes' side looked before it was.
        for(Change c:changes)if(c.did()==Did.FILE_ADDED||c.did()==Did.FOUND)inside.add(c.id());
        // A folder deleted outside goes to the bin first, so what was in it goes with it rather than each on its own.
        goneFolders(root,changes);
        for(Link l:kept())if(l.file()&&l.under.equals(root.id)) {
            if(!inside.contains(l.id)) {
                // Its bin emptied: the file outside was moved in and is gone with it, so its name there is free again.
                if(BINNED.equals(l.lost)&&store.keptFileRevision(l.id)<0){forget(l.id);continue;}
                // In a folder put in the bin here (decision 380a): its bytes moved into the bin with it, and the file outside goes.
                NoteStore.Held held=store.file(l.id);
                if(held!=null&&binnedWithin(root.id,held.note)) {
                    if(!BINNED.equals(l.lost)&&!locked.getAsBoolean()&&!privately.test(l.id))binFile(l);
                    continue;
                }
                // Out of the folder in Mininotes: the file outside is no longer its, so a file whose one copy it was is
                // copied in first; one that cannot be read now waits for the next look.
                if(!OUT.equals(l.lost))try{bringIn(l);put(l.lost(OUT));}catch(IOException|RuntimeException notNow){/* the next look */}
                continue;
            }
            Change c=checkFile(l);if(c.did()!=Did.NOTHING)changes.add(c);
            leaveOneCopy(l.id);
        }
        for(Link l:kept())if(l.note()&&l.under.equals(root.id)&&!inside.contains(l.id)) {
            NoteStore.Note n=store.get(l.id);
            if(n==null||BINNED.equals(l.lost))continue;
            // In the bin, itself or in a folder put there (decision 380a): its file outside goes, its words staying in the notebook.
            if(n.deleted||binnedWithin(root.id,n.book)){binNote(l,n);continue;}
            // A note moved out of the folder in Mininotes keeps its file where it is, as a note kept as a file on its own.
            if(!n.archived&&!inside(root.id,n.book))put(l.under(""));
        }
        binnedFolders(root);
        return changes;
    }

    // ---- deleting travels (the owner, 2026-12-22, answer a) ---------------------------------------------------------
    // Deleted on one side, deleted in the mirrors, each device keeping it in Mininotes' bin so Put back writes it again. What
    // goes in the bin in Mininotes inside a folder kept outside is deleted from that folder, its bytes in the bin first; what
    // is deleted from the folder outside is put in the bin in Mininotes, which goes to the owner's other devices (a file with
    // its folder's list, decision 206; a note or a folder on the mirrors card). Never a deletion: a drive or a card not
    // connected, a permission taken back, a folder that could not be listed, a rename or a move inside the folder (followed),
    // and anything this device may only read (it stays lost, and says so).

    /**
     * Things not where they were, with when a look first found them so: deleted only when a later look, GONE_FOR after,
     * still finds them gone, so a file moved by copying then deleting, or written again by a sync client, is not deleted.
     */
    private final Map<String,Long> goneSince=new java.util.concurrent.ConcurrentHashMap<>();

    /** What a thing not where it was is: still to be looked at again, deleted outside, lost as before, or there but unreadable. */
    private enum Gone { WAIT, DELETED, LOST, NOT_NOW }

    /**
     * Whether a thing of a folder kept outside, not where it was and not found anywhere else in the folder, was deleted there:
     * only where the folder is reachable and lists, the folder it was in is still there (a folder deleted is said for its
     * folder), and a look before this one found it gone too. Anything else waits, or is lost as before.
     */
    private Gone gone(Link l,boolean mayDelete) {
        if(l.under.isEmpty()||access.away(l.where))return Gone.LOST;
        Link root=kept(l.under);
        String up=access.parent(l.where);
        if(root==null||!isFolder(root.where)||up==null)return Gone.LOST;
        try {
            access.list(root.where);
            // Still listed in its folder: only unreadable one by one (refused, or held by another program), never gone.
            if(isFolder(up))for(Entry e:access.list(up))if(same(e.where(),l.where)){goneSince.remove(l.id);return Gone.NOT_NOW;}
        } catch(IOException|RuntimeException unlisted){return Gone.LOST;}
        long now=clock.getAsLong();
        Long since=goneSince.putIfAbsent(l.id,now);
        if(!isFolder(up))return since==null?Gone.WAIT:Gone.LOST;
        if(!mayDelete)return Gone.LOST;
        if(since==null||now-since<GONE_FOR)return Gone.WAIT;
        goneSince.remove(l.id);
        return Gone.DELETED;
    }

    /** Whether a folder in Mininotes is in the bin, itself or a folder above it, short of the folder kept outside. */
    boolean binnedWithin(String root,String folder) {
        String at=home(folder);
        for(int i=0;i<=DEEPEST*4&&!Things.HOME.equals(at)&&!at.isEmpty();i++) {
            if(root.equals(at))return false;
            if(store.thingBinned(at))return true;
            at=home(store.collectionOfBook(at));
        }
        return false;
    }

    /**
     * A folder of a folder kept outside deleted there: put in the bin in Mininotes, and what is in it with it; said on the
     * mirrors card. Only the outermost folder gone: one inside it goes with it. Found again, it is no longer looked for.
     */
    private void goneFolders(Link root,List<Change> changes) {
        // The outermost first, so one inside a folder deleted goes with it rather than being said lost on its own.
        List<Link> all=kept();all.sort((a,b)->Integer.compare(a.where.length(),b.where.length()));
        for(Link l:all) {
            if(!l.folder()||!l.under.equals(root.id)||BINNED.equals(l.lost))continue;
            if(isFolder(l.where)){goneSince.remove(l.id);if(GONE.equals(l.lost))put(l.lost(""));continue;}
            if(store.nameOf(l.id,true).isEmpty()||binnedWithin(root.id,l.id))continue;
            // Only a folder seen there and now missing is a deletion: one lost before (an older version, a drive away) stays lost.
            Gone was=l.lost.isEmpty()?gone(l,store.mayBinFolder(l.id)):Gone.LOST;
            // Something in it found elsewhere outside: it moved, so the folder moved, and nothing in it is put in the bin.
            if(was==Gone.DELETED&&followedElsewhere(l))was=Gone.LOST;
            switch(was) {
                case WAIT,NOT_NOW->{}
                case LOST->{if(!GONE.equals(l.lost)&&!access.away(l.where)){put(l.lost(GONE));changes.add(new Change(l.id,Did.LOST,access.name(l.where)));}}
                case DELETED->{
                    store.putAway(NoteStore.Branch.Kind.COLLECTION,l.id,true,true);
                    put(l.lost(BINNED));store.mirrorBin(MirrorCard.FOLDER,l.id,true);
                    changes.add(new Change(l.id,Did.DELETED,access.name(l.where)));
                }
            }
        }
    }

    /**
     * A note in the bin here, itself or with its folder: its file outside deleted, the words it holds kept in the notebook,
     * and any written there since Mininotes last read it kept in Versions first. Put back, it is written again.
     */
    private void binNote(Link l,NoteStore.Note n) {
        if(locked.getAsBoolean()||privately.test(l.id))return;
        if(isFile(l.where)) {
            try {
                byte[] bytes=access.read(l.where);
                if(!hash(bytes).equals(l.hash)) {
                    NoteFile.Read r=NoteFile.read(new String(bytes,StandardCharsets.UTF_8));
                    if(!r.body().equals(n.body))store.keepVersion(l.id,n.revision,"",n.title,r.body());
                }
                access.delete(l.where);
            } catch(IOException|RuntimeException busy){return;}
        } else if(access.away(l.where))return;
        put(l.lost(BINNED));
        // Said to the owner's other devices only for a note put in the bin itself, and only one this device may write in.
        if(n.deleted&&!Boolean.TRUE.equals(store.readOnlyHere(l.id)[0]))store.mirrorBin(MirrorCard.NOTE,l.id,true);
    }

    /**
     * A file in a folder put in the bin here: its bytes moved into the app's bin, as one put in the bin itself is, and the
     * file outside deleted only then. Already gone outside, there is nothing left here to move: it is in the bin all the same.
     */
    private void binFile(Link l) {
        if(isFile(l.where)) {
            if(oneCopy(l)){moveIn(l,access.name(l.where));return;}
            // An older copy kept in the app as well: the file outside goes only where it is the bytes the app keeps.
            try{if(hashOf(l.where).equals(l.hash))access.delete(l.where);else return;}catch(IOException|RuntimeException busy){return;}
        } else if(access.away(l.where))return;
        put(l.lost(BINNED));
    }

    /**
     * Folders of a folder kept outside put in the bin here, or in one in the bin: taken away outside once what was in them
     * went, the deepest first, and only where nothing else is left in them. Said on the mirrors card for the one binned itself.
     */
    private void binnedFolders(Link root) {
        if(locked.getAsBoolean())return;
        List<Link> going=new ArrayList<>();
        for(Link l:kept())if(l.folder()&&l.under.equals(root.id)&&!BINNED.equals(l.lost)&&!privately.test(l.id)
            &&!store.nameOf(l.id,true).isEmpty()&&binnedWithin(root.id,l.id))going.add(l);
        going.sort((a,b)->Integer.compare(b.where.length(),a.where.length()));
        for(Link l:going) {
            boolean removed=true;
            if(isFolder(l.where))try{removed=access.removeFolder(l.where);}catch(IOException|RuntimeException busy){continue;}
            else if(access.away(l.where))continue;
            // The owner put it in the bin: said to the other devices whether or not it could be taken away here.
            if(store.thingBinned(l.id)&&store.mayBinFolder(l.id))store.mirrorBin(MirrorCard.FOLDER,l.id,true);
            // Something else is in it: it stays a folder outside, still this one's, so nothing put in it later is taken into
            // the bin and deleted there; tried again at each look, and taken away once it holds nothing else.
            if(!removed){access.log("a folder put in the bin is left outside: something else is in it");continue;}
            put(l.lost(BINNED));
        }
    }

    /** A note put back, in a folder kept outside: its file written again, where it was or under a free name. */
    private Link noteBack(Link l,String dir) throws IOException {
        NoteStore.Note n=store.get(l.id);
        String to=free(dir,NoteFile.nameOf(access.name(l.where)),NoteFile.EXTENSION);
        byte[] bytes=NoteFile.write(l.id,l.head,n.body).getBytes(StandardCharsets.UTF_8);
        access.write(to,bytes);
        Link back=new Link(l.id,NOTE,to,hash(bytes),stamp(to),n.revision,l.head,l.under,"");
        put(back);files(back,n);
        goneSince.remove(l.id);store.mirrorBin(MirrorCard.NOTE,l.id,false);
        return back;
    }

    /**
     * A note in the bin, itself or with its folder, whose file is outside again with its id: out of the bin, into the folder
     * its file is in, and followed there; what the file says then is taken in as any change outside is. Null where it is not
     * this device's to put back (gone for good, or refused): then the file is taken as a new one, never deleted.
     */
    private Change noteCameBack(Link root,Link l,String folder,String file,NoteFile.Read r) {
        NoteStore.Note n=store.get(l.id);
        if(n==null){forget(l.id);return null;}
        try {
            if(!folder.equals(home(n.book)))store.moveInto(NoteStore.Branch.Kind.PAGE,l.id,folder);
            if(n.deleted)store.restore(NoteStore.Branch.Kind.PAGE,l.id);
        } catch(RuntimeException refused){return null;}
        put(new Link(l.id,NOTE,file,"",0,n.revision,r.head(),root.id,""));
        goneSince.remove(l.id);store.mirrorBin(MirrorCard.NOTE,l.id,false);
        return new Change(l.id,Did.FOUND,access.name(file));
    }

    /**
     * A file in the bin, itself or with its folder, whose bytes are outside again (the Recycle Bin, a sync, a copy): out of the
     * bin, into the folder it is in, and followed there; the copy the bin kept goes once the two are checked the same. Null
     * where that cannot be done now: then it is taken as a new file, never deleted.
     */
    private Change fileCameBack(Link l,String folder,String file) {
        String name=access.name(file);
        try {
            NoteStore.Held held=store.file(l.id);
            if(held==null)return null;
            if(!folder.equals(home(held.note)))store.moveInto(NoteStore.Branch.Kind.FILE,l.id,folder);
            if(store.fileInBin(l.id))store.restore(NoteStore.Branch.Kind.FILE,l.id);
            if(!name.equals(held.name))try{store.renameFile(l.id,name);}catch(RuntimeException readOnly){/* the name here stays */}
        } catch(RuntimeException refused){return null;}
        Link back=new Link(l.id,FILE,file,l.hash,stamp(file),store.keptFileRevision(l.id),name,l.under,"");
        put(back);dropInside(back);goneSince.remove(l.id);
        return new Change(l.id,Did.FOUND,name);
    }

    /**
     * A folder made outside where one in the bin was: the binned one's place moved aside to a name nothing has, so the two
     * never share a place, and Put back writes it there beside the new one.
     */
    private void makeWayFor(String d) {
        Link binned=null;
        for(Link l:kept())if(l.folder()&&BINNED.equals(l.lost)&&same(l.where,d))binned=l;
        if(binned==null)return;
        String up=access.parent(d),name=access.name(d),aside=d;
        for(int i=2;exists(aside)||placeKept(aside);i++)aside=access.child(up,name+" ("+i+")");
        moveUnder(d,aside);
    }
    private boolean placeKept(String where){for(Link l:kept())if(same(l.where,where))return true;return false;}

    /** Mininotes' side: every live note and folder in it given its file and its folder outside. */
    private void fromMininotes(Link root,String folder,String dir,int depth,List<Change> changes,Set<String> inside) throws IOException {
        if(depth>DEEPEST)return;
        for(String note:notesIn(folder)) {
            inside.add(note);
            Link l=kept(note);
            if(privately.test(note))continue;
            if(l==null){Link made=keepNote(note,dir,root.id,null);changes.add(new Change(note,Did.MADE,access.name(made.where)));continue;}
            // Put back from the bin (decision 380a): written again, where it was if that name is free.
            if(BINNED.equals(l.lost)&&l.under.equals(root.id)){Link back=noteBack(l,dir);changes.add(new Change(note,Did.WROTE,access.name(back.where)));continue;}
            // Moved to another of the folder's folders in Mininotes: its file goes to that folder outside, its files with it.
            if(l.under.equals(root.id)&&isFile(l.where)&&!same(dir,access.parent(l.where))) {
                String stem=NoteFile.nameOf(access.name(l.where));
                String to=free(dir,stem,NoteFile.EXTENSION),files=sibling(l.where,stem+NoteFile.FILES);
                access.move(l.where,to);
                String filesTo=sibling(to,NoteFile.nameOf(access.name(to))+NoteFile.FILES);
                if(isFolder(files)&&!exists(filesTo))access.move(files,filesTo);
                put(l.at(to).seen(l.hash,stamp(to),l.revision,l.head));
            }
        }
        for(NoteStore.Held f:store.filesOf(NoteStore.Branch.Kind.COLLECTION,folder)) {
            inside.add(f.id);
            if(privately.test(f.id))continue;
            Link l=kept(f.id);
            if(l==null){String made=writeOut(f,dir,root.id);if(made!=null)changes.add(new Change(f.id,Did.MADE,access.name(made)));continue;}
            if(!l.under.equals(root.id)||!isFile(l.where))continue;
            // Moved to another of the folder's folders in Mininotes, or renamed there: its file goes there, under that name.
            boolean moved=!same(dir,access.parent(l.where)),renamed=!f.name.equals(l.head);
            if(moved||renamed) {
                String[] parts=stemAndExtension(renamed?outsideName(f.name):access.name(l.where));
                String to=free(dir,parts[0],parts[1]);
                try{access.move(l.where,to);put(l.at(to).seen(l.hash,stamp(to),l.revision,f.name));}
                catch(IOException busy){/* open somewhere: moved at the next look */}
            }
        }
        for(String[] sub:foldersIn(folder)) {
            Link l=kept(sub[0]);
            if(l!=null&&BINNED.equals(l.lost)&&l.under.equals(root.id)) {
                // Put back from the bin (decision 380a): its folder made again outside, where it was if that name is free, and
                // what was in it follows, each written again as it is put back with it.
                String to=isFolder(l.where)&&folderAt(l.where)==null||!exists(l.where)&&same(dir,access.parent(l.where))?l.where:free(dir,NoteFile.fileName(sub[1]),"");
                access.makeFolder(to);
                if(!same(to,l.where)){moveUnder(l.where,to);l=kept(sub[0]);}
                l=l.lost("");put(l);goneSince.remove(l.id);
                store.mirrorBin(MirrorCard.FOLDER,sub[0],false);
            }
            // Live here: where a folder in the bin was put back without its folder outside ever going (something else was in
            // it), the owner's other devices are told it is back. Says nothing where nothing was said.
            else if(l!=null&&l.under.equals(root.id))store.mirrorBin(MirrorCard.FOLDER,sub[0],false);
            if(l==null) {
                if(privately.test(sub[0]))continue;
                String made=free(dir,NoteFile.fileName(sub[1]),"");access.makeFolder(made);
                l=new Link(sub[0],FOLDER,made,"",stamp(made),0,sub[1],root.id,"");put(l);
                changes.add(new Change(sub[0],Did.MADE,access.name(made)));
            } else if(l.under.equals(root.id)&&!sub[1].equals(l.head)&&isFolder(l.where)) {
                // Renamed in Mininotes: its folder outside takes the new name, where that name is free.
                String to=sibling(l.where,NoteFile.fileName(sub[1]));
                if(!same(to,l.where)&&!exists(to)){access.move(l.where,to);moveUnder(l.where,to);l=kept(sub[0]);}
                l=l.named(sub[1]);put(l);
            }
            // Moved into another of the folder's folders in Mininotes: its folder outside goes there too.
            if(l.under.equals(root.id)&&isFolder(l.where)&&!same(dir,access.parent(l.where))) {
                String to=free(dir,access.name(l.where),""),was=l.where;
                access.move(was,to);moveUnder(was,to);l=kept(sub[0]);
            }
            if(l.under.equals(root.id)&&isFolder(l.where))fromMininotes(root,sub[0],l.where,depth+1,changes,inside);
        }
    }

    /** The folder's side: folders made there made here, .md files put there made notes, a note's file moved followed. */
    private void fromDisk(Link root,String folder,String dir,int depth,List<Change> changes) throws IOException {
        if(depth>DEEPEST)return;
        List<Entry> dirs=new ArrayList<>(),files=new ArrayList<>(),others=new ArrayList<>();
        for(Entry p:access.list(dir)) {
            String name=p.name();
            if(name.startsWith("."))continue;
            if(p.folder()){if(!name.endsWith(NoteFile.FILES))dirs.add(p);}
            else if(NoteFile.markdownFile(name))files.add(p);
            else if(plainFile(name))others.add(p);
        }
        Comparator<Entry> byPlace=(a,b)->access.order(a.where(),b.where());
        dirs.sort(byPlace);files.sort(byPlace);others.sort(byPlace);
        for(Entry d:dirs) {
            Link l=folderAt(d.where());
            if(l==null)l=renamedFolder(root,folder,d.where());
            if(l==null) {
                makeWayFor(d.where());
                String name=d.name();
                NoteStore.Shelf made=store.addCollectionIn(folder,name);
                l=new Link(made.id,FOLDER,d.where(),"",stamp(d.where()),0,name,root.id,"");put(l);
                changes.add(new Change(made.id,Did.ADDED,name));
            }
            // A folder put in the bin here that could not be taken away outside (something else is in it): nothing in it is
            // taken into the bin, where it would be deleted outside; put back, what is in it then is taken in.
            if(l.under.equals(root.id)&&!binnedWithin(root.id,l.id))fromDisk(root,l.id,d.where(),depth+1,changes);
        }
        for(Entry f:files) {
            String file=f.where();
            if(noteAt(file)!=null||tooBig(file))continue;
            String text;
            try{text=readText(file);}catch(IOException|RuntimeException unreadable){continue;}
            NoteFile.Read r=NoteFile.read(text);
            Link l=r.id()==null?null:kept(r.id());
            if(l!=null&&l.note()&&BINNED.equals(l.lost)) {
                // A note in the bin whose file came back (the Recycle Bin, a sync, a copy): put back where it is, never deleted again.
                Change c=noteCameBack(root,l,folder,file,r);
                if(c!=null){changes.add(c);continue;}
                l=kept(r.id());
            }
            if(l!=null&&l.note()&&!exists(l.where)) {
                // Moved here outside: followed, and where it is kept under this folder, the note goes where its file went.
                l=l.at(file).lost("");put(l);
                if(l.under.equals(root.id)){NoteStore.Note n=store.get(l.id);if(n!=null&&!folder.equals(home(n.book)))store.moveInto(NoteStore.Branch.Kind.PAGE,l.id,folder);}
                changes.add(new Change(l.id,Did.FOUND,access.name(file)));
                continue;
            }
            NoteStore.Note known=r.id()==null?null:store.get(r.id());
            if(l==null&&known!=null&&!known.deleted&&folder.equals(home(known.book))) {
                // A note of this folder, no longer followed: followed again rather than made twice.
                put(new Link(known.id,NOTE,file,"",0,known.revision,r.head(),root.id,""));
                changes.add(new Change(known.id,Did.FOUND,access.name(file)));
                continue;
            }
            if(limits("",r.body())!=null)continue;
            // Put there outside, or a copy of another note's file: a new note, and the file says so from now on.
            NoteStore.Note n=new NoteStore.Note();
            String stem=NoteFile.nameOf(access.name(file));
            n.book=folder;n.title=stem.length()>160?stem.substring(0,160):stem;n.body=r.body();n.by=Writers.ME;
            store.save(n);
            byte[] bytes=NoteFile.write(n.id,r.head(),n.body).getBytes(StandardCharsets.UTF_8);
            access.write(file,bytes);
            put(new Link(n.id,NOTE,file,hash(bytes),stamp(file),n.revision,r.head(),root.id,""));
            changes.add(new Change(n.id,Did.ADDED,access.name(file)));
        }
        for(Entry f:others) {
            String file=f.where();
            if(fileAt(file)!=null||!settled(file))continue;
            Change c=takeIn(root,folder,file);
            if(c!=null)changes.add(c);
        }
    }

    // ---- any other file in a folder kept outside --------------------------------------------------------------------

    /**
     * Whether a name in a folder kept outside is a file kept both ways: anything but a note's .md, and but what programs
     * leave beside what they work on (Word's ~$ lock, LibreOffice's .~lock, a download not finished, Windows' own).
     */
    static boolean plainFile(String name) {
        String n=name.toLowerCase(Locale.ROOT);
        if(n.startsWith(".")||n.startsWith("~")||NoteFile.markdownFile(name))return false;
        for(String leftover:new String[]{".tmp",".part",".crdownload",".partial",".lnk",".bak"})if(n.endsWith(leftover))return false;
        return !n.equals("desktop.ini")&&!n.equals("thumbs.db");
    }

    /** Whether a file has been left alone long enough to be read whole. */
    private boolean settled(String where){long at=stamp(where);return at!=0&&System.currentTimeMillis()-at>=SETTLED;}

    /**
     * A file put in a folder kept outside taken into that folder in Mininotes, exactly; or, where its bytes are a file of
     * the folder no longer where it was, that file followed (renamed or moved outside) and given the name it has now.
     */
    private Change takeIn(Link root,String folder,String file) {
        String name=access.name(file);
        Entry at=access.stat(file);
        if(at==null)return null;
        if(at.size()>Attachment.PLENTY)return null;
        String fileHash;try{fileHash=hashOf(file);}catch(IOException busy){return null;}
        for(Link l:kept())if(l.file()&&l.under.equals(root.id)&&fileHash.equals(l.hash)&&store.keptFileRevision(l.id)>=0) {
            // In the bin, and its bytes outside again: put back, never deleted a second time (decision 380a).
            if(BINNED.equals(l.lost)){Change back=fileCameBack(l,folder,file);if(back!=null)return back;continue;}
            if(exists(l.where))continue;
            if(!name.equals(l.head))try{store.renameFile(l.id,name);}catch(RuntimeException readOnly){/* the name here stays */}
            // Moved to another of the folder's folders outside: moved there in Mininotes too, as a note is, so it is not moved
            // back, nor put in the bin with the folder it left.
            NoteStore.Held held=store.file(l.id);
            if(held!=null&&!folder.equals(home(held.note))&&store.mayChangeFile(l.id))
                try{store.moveInto(NoteStore.Branch.Kind.FILE,l.id,folder);}catch(RuntimeException stays){/* it stays where it was here */}
            put(l.at(file).seen(l.hash,stamp(file),store.keptFileRevision(l.id),name));
            return new Change(l.id,Did.FOUND,name);
        }
        // One copy only (decision 380e): a row that points at the file where it is, its bytes never copied in. The row and
        // its link are written together, so no row is ever left pointing at nothing.
        NoteStore.Held made;
        var db=store.getWritableDatabase();db.beginTransaction();
        try {
            made=store.addFileOutside(folder,name,access.kind(file),at.size());
            put(new Link(made.id,FILE,file,fileHash,stamp(file),store.keptFileRevision(made.id),made.name,root.id,""));
            db.setTransactionSuccessful();
        } catch(IOException|RuntimeException busy){return null;}
        finally{db.endTransaction();}
        return new Change(made.id,Did.FILE_ADDED,name);
    }

    /** One of a folder's files written into its folder outside, as it is, under a name nothing there has. Null for one not here yet. */
    private String writeOut(NoteStore.Held f,String dir,String under) throws IOException {
        byte[] bytes;
        try{bytes=store.bytesOf(f);}catch(IOException|RuntimeException notHere){return null;}
        String[] parts=stemAndExtension(outsideName(f.name));
        String to=free(dir,parts[0],parts[1]);
        access.write(to,bytes);
        Link l=new Link(f.id,FILE,to,hash(bytes),stamp(to),store.keptFileRevision(f.id),f.name,under,"");
        put(l);
        // Made or come in Mininotes: written out, then the app's copy goes, so the file outside is its one copy (decision 380e).
        dropInside(l);
        return to;
    }

    // ---- one copy only (decision 380e) ------------------------------------------------------------------------------
    // The owner, 2026-12-22: "in the app we just have a representation of the element in the folder". A file of a folder kept
    // outside is a row in files pointing at the file there, with its size, and here its time and SHA-256; its bytes are not in
    // the app's own folder. A copy that is there (one in the bin, a version waiting, one kept before this) is what is read.

    /** Where a file's one copy is outside, for the store's readers: its place, or null for a file whose bytes are in the app. */
    String outsidePlace(String id) {
        Link l=kept(id);
        return l!=null&&l.file()&&!l.under.isEmpty()?l.where:null;
    }

    /** "" where a file outside can be read now; else why not, in the words a lost thing uses: its drive away, or not there. */
    String reach(String where){Entry e=access.stat(where);return e!=null&&!e.folder()?"":access.away(where)?DRIVE:GONE;}

    /** A file outside, as it streams; refused in plain words, with its name, where it cannot be read now. */
    InputStream openOutside(String where) throws IOException {
        String why=reach(where);
        if(!why.isEmpty())throw unreadable(where,why);
        try{return access.open(where);}catch(java.nio.file.NoSuchFileException gone){throw unreadable(where,GONE);}
    }
    byte[] readOutside(String where) throws IOException {
        // Read by hand: readAllBytes is not on every phone this runs on.
        java.io.ByteArrayOutputStream all=new java.io.ByteArrayOutputStream();
        try(InputStream in=openOutside(where)){byte[] piece=new byte[65536];int n;while((n=in.read(piece))!=-1)all.write(piece,0,n);}
        return all.toByteArray();
    }

    /** Why a file's one copy cannot be read, said as a lost file is: never a failure in silence. */
    IOException unreadable(String where,String why) {
        String name=access.name(where),drive=access.drive(where),in=access.parent(where)==null?"":access.name(access.parent(where));
        if(DRIVE.equals(why))return new IOException(name+" is on "+drive+", not connected");
        return new IOException(name+" is no longer in "+in);
    }

    /** Whether a link is a file of a folder kept outside with no copy in the app: its bytes are only there. */
    private boolean oneCopy(Link l){return l.file()&&!l.under.isEmpty()&&!store.fileFor(l.id).isFile();}

    /**
     * The app's copy of a file let go, once the file outside is checked to hold the same bytes; kept where it does not, or
     * cannot be read. Nothing else is touched.
     */
    private boolean dropInside(Link l) {
        java.io.File mine=store.fileFor(l.id);
        if(!mine.isFile())return true;
        try {
            NoteStore.Held held=store.file(l.id);
            if(held==null||!hashOf(l.where).equals(l.hash)||!hash(store.bytesOf(held)).equals(l.hash))return false;
        } catch(IOException|RuntimeException unreadable){return false;}
        return mine.delete();
    }

    /**
     * A file whose one copy is outside copied into the app, the file outside left as it is: before it stops being kept there
     * (Keep it inside only, moved out of the folder in Mininotes). Refused, in plain words, where it cannot be read now.
     */
    private void bringIn(Link l) throws IOException {
        if(!oneCopy(l)||store.file(l.id)==null)return;
        String why=reach(l.where);
        if(!why.isEmpty())throw unreadable(l.where,why);
        String was=hashOf(l.where);
        try(InputStream in=openOutside(l.where)){store.keepInside(l.id,in);}
        if(!was.equals(hash(store.bytesOf(store.file(l.id))))){store.fileFor(l.id).delete();throw new IOException("That did not finish. Please try again.");}
    }

    /**
     * Files of folders kept outside from before one copy was the rule, each looked at once in a run of the app: the app's copy
     * removed only where it is the same bytes as the file outside, and said in the log; where it is not, or the file outside
     * cannot be read, it is kept as it is, and looked at again the next time the app runs.
     */
    private final Set<String> lookedOnce=java.util.concurrent.ConcurrentHashMap.newKeySet();
    void leaveOneCopy(String id) {
        Link l=kept(id);
        if(l==null||!l.file()||l.under.isEmpty()||!l.lost.isEmpty()||!store.fileFor(id).isFile()||!lookedOnce.add(id))return;
        if(store.fileAway(id)||store.holdingFor(id).isFile()||store.keptFileRevision(id)!=l.revision){access.log("one copy: an older copy in the app kept for now, its file not settled");return;}
        access.log(dropInside(l)?"one copy: an older copy in the app removed, the same bytes as the file outside"
            :"one copy: an older copy in the app kept, not the same bytes as the file outside or that file unreadable");
    }

    /**
     * A file whose one copy is outside put in the bin here: its bytes moved into the app's bin, never copied, so Put back can
     * write them out again. Read, kept, checked to be the same bytes, and only then deleted outside. Not reachable now: the
     * next look.
     */
    private Change moveIn(Link l,String called) {
        try {
            if(!isFile(l.where)) {
                // Gone outside meanwhile, not unplugged: nothing left here to move, and it stays in the bin all the same.
                if(!access.away(l.where)&&!BINNED.equals(l.lost))put(l.lost(BINNED));
                return new Change(l.id,Did.NOTHING,called);
            }
            String was=hashOf(l.where);
            try(InputStream in=access.open(l.where)){store.keepInside(l.id,in);}
            if(!was.equals(hash(store.bytesOf(store.file(l.id))))){store.fileFor(l.id).delete();return new Change(l.id,Did.NOTHING,called);}
            // Deleted outside first, and only then said to be in the bin: a file still there is never taken as one that left.
            try{access.delete(l.where);}
            catch(IOException|RuntimeException held) {
                // Still there: the copy just made goes, so the next look tries again as before.
                if(isFile(l.where))store.fileFor(l.id).delete();
                return new Change(l.id,Did.NOTHING,called);
            }
            put(new Link(l.id,l.kind,l.where,was,0,l.revision,l.head,l.under,BINNED));
        } catch(IOException|RuntimeException busy){return new Change(l.id,Did.NOTHING,called);}
        return new Change(l.id,Did.WROTE,called);
    }

    /** Files put back with no bytes here yet, said once in a run of the app. */
    private final Set<String> notBack=java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Put back from the bin: written out again where it was, under a free name where that is taken, then the app's copy goes. */
    private Change putBack(Link l,long revision,String called) {
        try {
            NoteStore.Held mine=store.file(l.id);
            // Its bytes went with the file outside on this device: those of a device whose bin kept them, once they came.
            boolean waiting=store.holdingFor(l.id).isFile();
            // Nothing here to write out yet: said once, then it waits for a device whose bin kept it to send it.
            if(!waiting&&!store.fileFor(l.id).isFile())return new Change(l.id,notBack.add(l.id)?Did.NOT_BACK:Did.NOTHING,called);
            byte[] bytes=waiting?store.waitingBytes(l.id):store.bytesOf(mine);
            String dir=access.parent(l.where);
            if(!isFolder(dir))access.makeFolder(dir);
            String to=l.where;
            if(exists(to)){String[] parts=stemAndExtension(access.name(to));to=free(dir,parts[0],parts[1]);}
            access.write(to,bytes);
            if(waiting)store.waitingWritten(l.id,bytes.length);
            Link back=new Link(l.id,l.kind,to,hash(bytes),stamp(to),waiting?store.keptFileRevision(l.id):revision,l.head,l.under,"");
            put(back);dropInside(back);goneSince.remove(l.id);notBack.remove(l.id);
            return new Change(l.id,Did.WROTE,access.name(to));
        } catch(IOException|RuntimeException notNow){return new Change(l.id,Did.NOTHING,called);}
    }

    /**
     * A file whose one copy is outside made to agree: changed there, a new version here, its bytes left where they are; a
     * version that came from another device waits in the holding folder, written out once the file is reachable and unchanged,
     * else the owner is asked which to keep. Taken away or unplugged, it is unreadable here until it is back.
     */
    private Change checkOneCopy(Link l,long revision,String called) {
        Entry at=access.stat(l.where);
        if(at==null||at.folder()) {
            // Deleted from the folder outside, not moved (a move was followed by its bytes before this): put in the bin here,
            // which the mirrors card says to the owner's other devices; one only read here stays lost.
            // Only something seen in its place and now missing: a file lost before (an older version, a drive away) stays lost.
            if(at==null&&l.lost.isEmpty())switch(gone(l,store.mayChangeFile(l.id))) {
                case WAIT,NOT_NOW->{return new Change(l.id,Did.NOTHING,called);}
                case DELETED->{
                    put(l.lost(BINNED));
                    store.putAway(NoteStore.Branch.Kind.FILE,l.id,true,true);
                    return new Change(l.id,Did.DELETED,called);
                }
                case LOST->{}
            }
            String why=access.away(l.where)?DRIVE:GONE;
            if(why.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(why));return new Change(l.id,Did.LOST,called);
        }
        goneSince.remove(l.id);
        boolean waiting=store.holdingFor(l.id).isFile(),wasLost=l.isLost();
        if(!waiting&&!wasLost&&at.modified()==l.at&&revision==l.revision)return new Change(l.id,Did.NOTHING,called);
        if(!settled(l.where))return new Change(l.id,Did.NOTHING,called);
        String fileHash;try{fileHash=hashOf(l.where);}catch(IOException busy){return new Change(l.id,Did.NOTHING,called);}
        boolean outside=!fileHash.equals(l.hash);
        if(waiting) {
            if(outside&&!store.mayChangeFile(l.id))return setAsideThen(l,()->writeWaiting(kept(l.id)),called);
            if(outside){put(l.lost(ASK));return new Change(l.id,Did.BOTH,called);}
            try{writeWaiting(l);}catch(IOException|RuntimeException busy){return new Change(l.id,Did.NOTHING,called);}
            return new Change(l.id,Did.WROTE,called);
        }
        if(!outside){put(l.seen(l.hash,at.modified(),revision,l.head));return new Change(l.id,wasLost?Did.FOUND:Did.NOTHING,called);}
        if(!store.mayChangeFile(l.id)) {
            // Read only here: the change outside is not sent. The hash stays Mininotes' own, so the next version that comes
            // still sees the change and sets it aside rather than write over it (never lose writing).
            put(l.seen(l.hash,at.modified(),revision,l.head));
            return new Change(l.id,Did.READ_ONLY,called);
        }
        store.changedOutside(l.id,at.size());
        put(l.seen(fileHash,at.modified(),store.keptFileRevision(l.id),l.head));
        return new Change(l.id,Did.FILE_TAKEN,called);
    }

    private interface Writing{void run() throws IOException;}

    /**
     * A file read only here, changed outside, and a new version come: the file outside first moved aside to "Name (changed
     * here).ext" beside it, so those changes are never written over, then the new version written where it was. The owner
     * cannot be asked which to keep, since this device may not send a version, and nothing may be lost. Where writing fails,
     * the changed file is moved back and the next look tries again.
     */
    private Change setAsideThen(Link l,Writing write,String called) {
        String[] parts=stemAndExtension(access.name(l.where));
        String aside;
        try{aside=free(access.parent(l.where),parts[0]+" (changed here)",parts[1]);access.move(l.where,aside);}
        catch(IOException|RuntimeException busy){return new Change(l.id,Did.NOTHING,called);}
        try{write.run();}
        catch(IOException|RuntimeException failed) {
            try{if(!exists(l.where))access.move(aside,l.where);}catch(IOException|RuntimeException stays){access.log("a file set aside could not be moved back: "+failed.getClass().getSimpleName());}
            return new Change(l.id,Did.NOTHING,called);
        }
        return new Change(l.id,Did.SET_ASIDE,access.name(aside));
    }

    /** The version that came written over the file outside, the one copy again, and the holding folder emptied of it. */
    private void writeWaiting(Link l) throws IOException {
        mayWrite(l.id);
        byte[] bytes=store.waitingBytes(l.id);
        access.write(l.where,bytes);
        store.waitingWritten(l.id,bytes.length);
        put(l.seen(hash(bytes),stamp(l.where),store.keptFileRevision(l.id),l.head));
    }

    /**
     * A file whose one copy is outside replaced in Mininotes (Replace with another file…, a working copy saved): written over
     * the file outside, which is its only copy; refused, in plain words, where it cannot be reached now.
     */
    void replaceOutside(String id,byte[] bytes) throws IOException {
        mayWrite(id);
        Link l=kept(id);
        if(l==null)throw new IllegalStateException("That file is not here any more.");
        String why=reach(l.where);
        if(!why.isEmpty())throw unreadable(l.where,why);
        access.write(l.where,bytes);
        put(l.seen(hash(bytes),stamp(l.where),l.revision,l.head));
    }
    /** After the store moved the file's revision on: the link says that revision is what is outside. */
    void replacedOutside(String id) {
        Link l=kept(id);
        if(l!=null)put(l.seen(l.hash,l.at,store.keptFileRevision(id),l.head));
    }

    /**
     * One file of a folder kept outside and its file in Mininotes made to agree: changed outside, taken in exactly; changed
     * in Mininotes, written out (later, while another program holds it); changed on both, the owner is asked, and nothing is
     * replaced until then. A file taken away outside is lost, never deleted in Mininotes; one taken out of Mininotes stays.
     */
    Change checkFile(Link l) throws IOException {
        String called=access.name(l.where);
        if(OUT.equals(l.lost)||ASK.equals(l.lost)||OFF.equals(l.lost)||locked.getAsBoolean()||privately.test(l.id))return new Change(l.id,Did.NOTHING,called);
        long revision=store.keptFileRevision(l.id);
        // Put away here, in the bin or the archive: nothing followed until it is put back (the owner, 2026-10-16: "in bin so
        // the user can relink it easily, but it has to be clear that it is not deleting").
        if(revision>=0&&store.fileAway(l.id)) {
            // In the bin already, its file outside gone: nothing more. A file at its place now is another one, or this one back,
            // which the folder's look puts back by its bytes; neither is ever deleted from here.
            if(BINNED.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            // In the bin, a file whose one copy is outside: its bytes moved into the app, so Put back has them (decision 380e).
            if(oneCopy(l)&&store.fileInBin(l.id))return moveIn(l,called);
            return new Change(l.id,Did.NOTHING,called);
        }
        if(revision<0){put(l.lost(OUT));return new Change(l.id,Did.NOTHING,called);}
        if(BINNED.equals(l.lost))return putBack(l,revision,called);
        if(oneCopy(l))return checkOneCopy(l,revision,called);
        if(!isFile(l.where)) {
            if(GONE.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(GONE));return new Change(l.id,Did.LOST,called);
        }
        long time=stamp(l.where);boolean wasLost=l.isLost();
        if(!wasLost&&time==l.at&&revision==l.revision)return new Change(l.id,Did.NOTHING,called);
        if(!settled(l.where))return new Change(l.id,Did.NOTHING,called);
        String fileHash;try{fileHash=hashOf(l.where);}catch(IOException busy){return new Change(l.id,Did.NOTHING,called);}
        boolean outside=!fileHash.equals(l.hash),here=revision!=l.revision;
        if(!outside&&!here){put(l.seen(l.hash,time,l.revision,l.head));return new Change(l.id,wasLost?Did.FOUND:Did.NOTHING,called);}
        NoteStore.Held mine=store.file(l.id);
        if(!outside) {
            byte[] bytes;
            try{bytes=store.bytesOf(mine);}catch(IOException|RuntimeException notHere){return new Change(l.id,Did.NOTHING,called);}
            // A revision moved on by something other than its bytes (who has it, where it is): nothing to write.
            if(hash(bytes).equals(l.hash)){put(l.seen(l.hash,time,revision,l.head));return new Change(l.id,Did.NOTHING,called);}
            try{access.write(l.where,bytes);}catch(IOException held){return new Change(l.id,Did.NOTHING,called);}
            put(l.seen(hash(bytes),stamp(l.where),revision,l.head));
            return new Change(l.id,Did.WROTE,called);
        }
        if(!store.mayChangeFile(l.id)) {
            // Read only here: the file outside is left as it was changed, and Mininotes' stays as it is. The hash stays
            // Mininotes' own, so a version that comes later sees the change and sets it aside rather than write over it.
            byte[] theirs=null;
            if(here)try{theirs=store.bytesOf(mine);}catch(IOException|RuntimeException notHere){return new Change(l.id,Did.NOTHING,called);}
            if(theirs==null||hash(theirs).equals(l.hash)){put(l.seen(l.hash,time,revision,l.head));return new Change(l.id,Did.READ_ONLY,called);}
            byte[] bytes=theirs;
            return setAsideThen(l,()->{access.write(l.where,bytes);put(l.seen(hash(bytes),stamp(l.where),revision,l.head));},called);
        }
        if(here) {
            byte[] theirs;
            try{theirs=store.bytesOf(mine);}catch(IOException|RuntimeException notHere){theirs=null;}
            // Both only where Mininotes' bytes are not what was last written out: a revision moved on by anything else is not
            // a change. Both: asked, as a note is (the owner, 2026-10-15: "let's start with asking which version to keep").
            if(theirs!=null&&!hash(theirs).equals(l.hash)){put(l.lost(ASK));return new Change(l.id,Did.BOTH,called);}
        }
        try(InputStream in=access.open(l.where)){store.replaceFile(l.id,mine.kind,in,true);}
        catch(IOException|RuntimeException busy){return new Change(l.id,Did.NOTHING,called);}
        put(l.seen(fileHash,time,store.keptFileRevision(l.id),l.head));
        return new Change(l.id,Did.FILE_TAKEN,called);
    }

    /**
     * The owner's answer for a file changed outside and in Mininotes: the one outside taken in, Mininotes' replaced; or
     * Mininotes' written over the one outside. Either way the two agree again, and the question is gone.
     */
    Change settleFile(String id,boolean theDisk) throws IOException {
        Link l=kept(id);NoteStore.Held mine=store.file(id);
        if(l==null||!l.file()||mine==null)throw new IllegalStateException("That file is not here any more.");
        String called=access.name(l.where);
        if(oneCopy(l)) {
            // One copy (decision 380e): the version that came waits in the holding folder. The file outside kept, it is let
            // go and the file is a new version from outside; the one that came kept, it is written over the file outside.
            if(theDisk) {
                String fileHash=hashOf(l.where);Entry at=access.stat(l.where);
                store.dropWaiting(id);
                store.changedOutside(id,at==null?0:at.size());
                put(l.seen(fileHash,stamp(l.where),store.keptFileRevision(id),l.head));refreshStates();
                return new Change(id,Did.FILE_TAKEN,called);
            }
            if(!store.holdingFor(id).isFile()){put(l.seen(l.hash,l.at,l.revision,l.head));refreshStates();return new Change(id,Did.NOTHING,called);}
            writeWaiting(l);refreshStates();
            return new Change(id,Did.WROTE,called);
        }
        if(theDisk) {
            String fileHash=hashOf(l.where);
            try(InputStream in=access.open(l.where)){store.replaceFile(id,mine.kind,in,true);}
            put(l.seen(fileHash,stamp(l.where),store.keptFileRevision(id),l.head));refreshStates();
            return new Change(id,Did.FILE_TAKEN,called);
        }
        byte[] bytes=store.bytesOf(mine);
        access.write(l.where,bytes);
        put(l.seen(hash(bytes),stamp(l.where),store.keptFileRevision(id),l.head));refreshStates();
        return new Change(id,Did.WROTE,called);
    }

    /** The files waiting for the owner to say which version they keep, by id, with their names. */
    Map<String,String> filesAsked() {
        Map<String,String> out=new LinkedHashMap<>();
        for(Link l:kept())if(l.file()&&ASK.equals(l.lost))out.put(l.id,access.name(l.where));
        return out;
    }

    /** A file's name parted where its kind begins: Report and .docx; a name with no kind, all of it and nothing. */
    static String[] stemAndExtension(String name) {
        int dot=name.lastIndexOf('.');
        return dot>0?new String[]{name.substring(0,dot),name.substring(dot)}:new String[]{name,""};
    }

    /** A file's name as a folder outside can hold it: what Windows refuses in a name made harmless (the PC's rule). */
    static String outsideName(String name){return Attachment.named(name).replace(':','.').replaceAll("[\\\\/*?\"<>|]","_");}

    /** Whether a note's title and words are past what a note holds: the reason, or null. */
    static String limits(String title,String body){return NoteLimit.over(title.length(),body);}

    /** A file's hash, read as it streams: a film is never held in memory to be compared. */
    String hashOf(String where) throws IOException {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=access.open(where)){byte[] piece=new byte[65536];int n;while((n=in.read(piece))!=-1)digest.update(piece,0,n);}
            return Update.hex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException none){throw new IllegalStateException(none);}
    }

    /**
     * A folder outside with no folder of ours, holding (however deep) what was in a folder of ours whose own is gone: that
     * folder, renamed or moved outside, followed there, given the name it has now, and moved in Mininotes into the folder it
     * is in now. Known by its notes' ids and its files' bytes at any depth, each counted as many folders up as it lies deep,
     * so a folder holding only folders is followed too, never taken for one deleted and a new one (decision 380a). Null for
     * a folder that is new.
     */
    private Link renamedFolder(Link root,String folder,String d) {
        List<Link> missing=new ArrayList<>(),files=new ArrayList<>();
        for(Link l:kept()) {
            if(l.under.equals(root.id)&&!BINNED.equals(l.lost)&&l.folder()&&!exists(l.where))missing.add(l);
            else if(l.file()&&l.under.equals(root.id)&&!l.hash.isEmpty()&&!exists(l.where))files.add(l);
        }
        if(missing.isEmpty())return null;
        // A file is hashed only where its size is one of those missing: a folder of films is not read to find a note.
        Map<Long,List<Link>> bySize=new HashMap<>();
        for(Link f:files){NoteStore.Held held=store.file(f.id);if(held!=null)bySize.computeIfAbsent(held.bytes,k->new ArrayList<>()).add(f);}
        List<Object[]> found=new ArrayList<>();
        lookThrough(d,0,bySize,found);
        for(Object[] one:found) {
            String at=(String)one[0];
            for(int up=(Integer)one[1];up>0&&!at.isEmpty()&&!Things.HOME.equals(at);up--)at=home(store.collectionOfBook(at));
            for(Link l:missing)if(l.id.equals(at)) {
                String name=access.name(d);
                moveUnder(l.where,d);store.renameCollection(l.id,name);
                // Moved outside into another of the folder's folders: there in Mininotes too, so it is not binned with the
                // folder it left, nor moved back.
                if(!folder.equals(home(store.collectionOfBook(l.id)))&&store.mayBinFolder(l.id))
                    try{store.moveInto(NoteStore.Branch.Kind.COLLECTION,l.id,folder);}catch(RuntimeException stays){/* it stays where it was here */}
                Link moved=kept(l.id).at(d).named(name).lost("");put(moved);return moved;
            }
        }
        return null;
    }

    /** What a folder outside holds, however deep: each note's folder, and each missing file's, with how deep it lies. */
    private void lookThrough(String dir,int depth,Map<Long,List<Link>> bySize,List<Object[]> found) {
        if(depth>DEEPEST)return;
        List<Entry> in;
        try{in=access.list(dir);}catch(IOException|RuntimeException unlisted){return;}
        for(Entry p:in) {
            String name=p.name();
            if(name.startsWith("."))continue;
            if(p.folder()){if(!name.endsWith(NoteFile.FILES))lookThrough(p.where(),depth+1,bySize,found);continue;}
            if(NoteFile.markdownFile(name)) {
                if(p.size()>LARGEST)continue;
                try {
                    String id=NoteFile.read(readText(p.where())).id();
                    NoteStore.Note n=id==null?null:store.get(id);
                    if(n!=null)found.add(new Object[]{home(n.book),depth});
                } catch(IOException|RuntimeException unreadable){/* not a note */}
            } else if(plainFile(name)&&bySize.containsKey(p.size())) {
                try {
                    String h=hashOf(p.where());
                    for(Link f:bySize.get(p.size()))if(h.equals(f.hash)){NoteStore.Held held=store.file(f.id);if(held!=null)found.add(new Object[]{home(held.note),depth});}
                } catch(IOException|RuntimeException unreadable){/* not followed by it */}
            }
        }
    }

    /**
     * Whether anything Mininotes keeps inside a folder, however deep, is outside somewhere other than in that folder: then the
     * folder was moved or emptied, not deleted, and is never put in the bin with what moved out of it.
     */
    private boolean followedElsewhere(Link folder) {
        for(Link x:kept()) {
            if(x.id.equals(folder.id)||BINNED.equals(x.lost)||!x.under.equals(folder.under)||access.within(x.where,folder.where))continue;
            String home;
            if(x.folder())home=x.id;
            else if(x.note()){NoteStore.Note n=store.get(x.id);home=n==null?null:n.book;}
            else{NoteStore.Held held=store.file(x.id);home=held==null?null:held.note;}
            if(home!=null&&below(home,folder.id,folder.under)&&exists(x.where))return true;
        }
        return false;
    }
    /** Whether a folder in Mininotes is that folder, or anywhere inside it, short of the folder kept outside. */
    private boolean below(String at,String folder,String root) {
        at=home(at);
        for(int i=0;i<=DEEPEST*4&&!Things.HOME.equals(at)&&!at.isEmpty()&&!root.equals(at);i++) {
            if(folder.equals(at))return true;
            at=home(store.collectionOfBook(at));
        }
        return false;
    }

    /** Every link whose place was in a folder that moved, moved with it. */
    private void moveUnder(String was,String now) {
        for(Link l:kept())if(access.within(l.where,was)&&!same(l.where,was))put(l.at(access.moved(l.where,was,now)));
        Link self=null;for(Link l:kept())if(same(l.where,was))self=l;
        if(self!=null)put(self.at(now));
    }

    /** Whether a folder is the one kept outside or anywhere inside it, in Mininotes. */
    private boolean inside(String root,String folder) {
        String at=home(folder);
        for(int i=0;i<=DEEPEST*4&&!Things.HOME.equals(at);i++) {
            if(root.equals(at))return true;
            String up=store.collectionOfBook(at);at=home(up);
        }
        return false;
    }

    // A thing in the bin no longer holds its place: what is there now is something else, taken in as itself (decision 380a).
    private Link folderAt(String d){for(Link l:kept())if(l.folder()&&!BINNED.equals(l.lost)&&same(l.where,d))return l;return null;}
    private Link noteAt(String f){for(Link l:kept())if(l.note()&&!BINNED.equals(l.lost)&&same(l.where,f))return l;return null;}
    private Link fileAt(String f){for(Link l:kept())if(l.file()&&!BINNED.equals(l.lost)&&same(l.where,f))return l;return null;}
    private static String home(String book){return NoteStore.home(book)?Things.HOME:book;}

    private List<String> notesIn(String folder) {
        List<String> out=new ArrayList<>();
        try(var c=store.getReadableDatabase().rawQuery("SELECT id FROM notes WHERE book=? AND deleted=0 AND archived=0 AND accepted=1 ORDER BY place",new String[]{folder})) {
            while(c.moveToNext())out.add(c.getString(0));
        }
        return out;
    }
    private List<String[]> foldersIn(String folder) {
        List<String[]> out=new ArrayList<>();
        try(var c=store.getReadableDatabase().rawQuery("SELECT id,name FROM things WHERE parent=? AND binned=0 AND archived=0 AND accepted=1 ORDER BY ordinal",new String[]{folder})) {
            while(c.moveToNext())out.add(new String[]{c.getString(0),c.getString(1)});
        }
        return out;
    }

    // ---- keeping them up to date ------------------------------------------------------------------------------------

    /**
     * Everything kept outside looked at, as cheaply as it can be: a note whose revision and whose file's time are what they
     * were is left alone; every folder kept outside is made to agree. At start, when the platform says a watched folder
     * changed, after a save, and when something arrives.
     */
    List<Change> pass() {
        List<Change> changes=new ArrayList<>();
        if(locked.getAsBoolean())return changes;
        for(Link l:kept()) {
            if(!l.folder()||!l.under.isEmpty())continue;
            try{changes.addAll(mirror(l));}catch(IOException|RuntimeException failed){access.log("a folder kept on disk was not looked at: "+failed.getClass().getSimpleName());}
        }
        // Each file shared on its own through Mininotes, where it is.
        for(Link l:kept()) {
            if(!l.file()||!l.under.isEmpty())continue;
            try{Change c=checkFile(l);if(c.did()!=Did.NOTHING)changes.add(c);}
            catch(IOException|RuntimeException failed){access.log("a file shared through Mininotes was not looked at: "+failed.getClass().getSimpleName());}
        }
        Map<String,Long> revisions=revisions();
        for(Link l:kept()) {
            if(!l.note())continue;
            Long revision=revisions.get(l.id);
            if(!l.isLost()&&revision!=null&&revision==l.revision&&stamp(l.where)==l.at&&l.at!=0)continue;
            try{Change c=check(l);if(c.did()!=Did.NOTHING)changes.add(c);}
            catch(IOException|RuntimeException failed){access.log("a note kept as a file was not looked at: "+failed.getClass().getSimpleName());}
        }
        refreshStates();
        return changes;
    }

    private Map<String,Long> revisions() {
        Map<String,Long> out=new HashMap<>();
        try(var c=store.getReadableDatabase().rawQuery("SELECT notes.id,notes.revision FROM notes JOIN ondisk ON ondisk.id=notes.id",null)) {
            while(c.moveToNext())out.put(c.getString(0),c.getLong(1));
        }
        return out;
    }

    /** One note and its file made to agree (see the class). */
    Change check(Link l) throws IOException {
        String called=access.name(l.where);
        if(locked.getAsBoolean()||privately.test(l.id))return new Change(l.id,Did.NOTHING,called);
        NoteStore.Note n=store.get(l.id);
        // Deleted for good: no longer kept, and the file stays where it is, as it was.
        if(n==null){forget(l.id);return new Change(l.id,Did.LEFT,called);}
        // In the bin or put away: the file waits as it was, and is written again if it comes back. In a folder kept outside,
        // the bin's own look deletes it there and writes it again when it is put back (decision 380a).
        if(n.deleted||n.archived||BINNED.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
        if(!l.under.isEmpty()&&binnedWithin(l.under,n.book))return new Change(l.id,Did.NOTHING,called);
        String retitle=null;
        if(!isFile(l.where)) {
            String found=lookFor(l);
            if(found==null) {
                // Deleted from a folder kept outside, not moved: put in the bin here, and said to the owner's other devices. Only
                // a note seen in its place and now missing: one lost before (an older version, a drive away) stays lost.
                if(l.lost.isEmpty())switch(gone(l,!Boolean.TRUE.equals(store.readOnlyHere(l.id)[0]))) {
                    case WAIT,NOT_NOW->{return new Change(l.id,Did.NOTHING,called);}
                    case DELETED->{
                        store.putAway(NoteStore.Branch.Kind.PAGE,l.id,true,true);
                        put(l.lost(BINNED));store.mirrorBin(MirrorCard.NOTE,l.id,true);
                        return new Change(l.id,Did.DELETED,called);
                    }
                    case LOST->{}
                }
                String why=access.away(l.where)?DRIVE:GONE;
                if(why.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
                put(l.lost(why));return new Change(l.id,Did.LOST,called);
            }
            // Renamed or moved beside where it was: followed, and a new name outside is the note's new name.
            String stem=NoteFile.nameOf(access.name(found));
            boolean beside=same(access.parent(found),access.parent(l.where));
            if(beside&&!stem.equals(NoteFile.fileName(name(n))))retitle=stem;
            if(beside){String files=sibling(l.where,NoteFile.nameOf(called)+NoteFile.FILES),to=sibling(found,stem+NoteFile.FILES);
                if(isFolder(files)&&!exists(to))try{access.move(files,to);}catch(IOException stays){/* its files stay where they were */}}
            l=l.at(found);put(l);called=access.name(found);
        }
        goneSince.remove(l.id);
        if(tooBig(l.where)) {
            // Too long for a note: the file is left as it is, and the note says why, until the file changes again.
            if(LONG.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(LONG));return new Change(l.id,Did.LOST,called);
        }
        byte[] bytes=access.read(l.where);
        String fileHash=hash(bytes);long time=stamp(l.where);
        boolean fileChanged=!fileHash.equals(l.hash),noteChanged=n.revision!=l.revision,outside=fileChanged||retitle!=null;
        boolean wasLost=l.isLost();
        if(!outside&&!noteChanged) {
            if(wasLost||time!=l.at){put(l.seen(l.hash,time,l.revision,l.head));return new Change(l.id,wasLost?Did.FOUND:Did.NOTHING,called);}
            return new Change(l.id,Did.NOTHING,called);
        }
        String text=new String(bytes,StandardCharsets.UTF_8);
        NoteFile.Read r=NoteFile.read(text);
        if(r.id()!=null&&!r.id().equals(l.id)) {
            // Another note's file stands where this one's was: never written over.
            if(OTHER.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(OTHER));return new Change(l.id,Did.LOST,called);
        }
        if(!outside) {
            // Only the note changed: the file written from it, under its new name where the note was renamed.
            String was=l.where;l=renamed(l,n);
            byte[] out=NoteFile.write(l.id,l.head,n.body).getBytes(StandardCharsets.UTF_8);
            if(!Arrays.equals(out,bytes)||!same(was,l.where))access.write(l.where,out);
            l=l.seen(hash(out),stamp(l.where),n.revision,l.head);put(l);files(l,n);
            return new Change(l.id,wasLost?Did.FOUND:Did.WROTE,access.name(l.where));
        }
        // The file changed outside.
        if(r.body().equals(n.body)&&retitle==null) {
            l=l.seen(fileHash,time,n.revision,r.head());
            if(r.id()==null||PrivateCode.holds(text))l=rewrite(l,n.body);
            put(l);return new Change(l.id,wasLost?Did.FOUND:Did.NOTHING,called);
        }
        // Only renamed outside, the file's words are what Mininotes last wrote: the note's own, newer ones, stay.
        String body=fileChanged?r.body():n.body,title=retitle!=null?retitle:n.title;
        String over=limits(title,body);
        if(over!=null) {
            // Too long for a note: the file is left as it is, and the note says why, until the file changes again.
            if(LONG.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(LONG));return new Change(l.id,Did.LOST,called);
        }
        if(Boolean.TRUE.equals(store.readOnlyHere(l.id)[0])) {
            // Read only here: what the file says is kept in Versions, and the file says what the note says again.
            if(fileChanged)store.keepVersion(l.id,n.revision,"",n.title,body);
            l=rewrite(l.seen(fileHash,time,n.revision,r.head()),n.body);put(l);
            return new Change(l.id,Did.READ_ONLY,called);
        }
        // Changed on both sides: asked, not decided here (the owner, 2026-10-14: "let's ask first"). Nothing is written over
        // until the owner says which words both keep; the other words go to Versions then.
        if(fileChanged&&noteChanged) {
            if(ASK.equals(l.lost))return new Change(l.id,Did.NOTHING,called);
            put(l.lost(ASK));return new Change(l.id,Did.BOTH,called);
        }
        // Taken in as the owner's own edit: what Mininotes said is kept in Versions, and it goes on as any edit goes.
        NoteStore.Note saved;
        var db=store.getWritableDatabase();db.beginTransaction();
        try {
            NoteStore.Note current=store.get(l.id);
            store.keepVersion(l.id,"");
            saved=current.copy();saved.body=body;saved.title=title;saved.revision=current.revision+1;saved.updated=System.currentTimeMillis();saved.by=Writers.ME;
            store.save(saved);
            db.setTransactionSuccessful();
        } finally{db.endTransaction();}
        l=l.seen(fileHash,time,saved.revision,r.head());
        // A header taken away by an editor is written back, a private code typed into the file taken out of it, and a file
        // only renamed given the note's newer words.
        if(r.id()==null||PrivateCode.holds(text)||!fileChanged)l=rewrite(l,saved.body);
        put(l);
        // Both changed is asked above; what reaches here changed only outside, or was only renamed there.
        return new Change(l.id,Did.TOOK_IN,called);
    }

    /** The file written again from the note's words, as Mininotes writes it. */
    private Link rewrite(Link l,String body) throws IOException {
        byte[] out=NoteFile.write(l.id,l.head,body).getBytes(StandardCharsets.UTF_8);
        access.write(l.where,out);
        return l.seen(hash(out),stamp(l.where),l.revision,l.head);
    }

    /** A note given a new title in Mininotes: its file, and its files' folder, take the new name where it is free. */
    private Link renamed(Link l,NoteStore.Note n) {
        if(n.title==null||n.title.isBlank())return l;
        String want=NoteFile.fileName(n.title),stem=NoteFile.nameOf(access.name(l.where));
        // Already that name, or that name with a number because the name itself was taken: nothing to rename.
        if(want.equals(stem)||stem.matches(java.util.regex.Pattern.quote(want)+" \\(\\d+\\)")||!isFile(l.where))return l;
        String to=free(access.parent(l.where),want,NoteFile.EXTENSION);
        try {
            access.move(l.where,to);
            String files=sibling(l.where,stem+NoteFile.FILES),filesTo=sibling(to,NoteFile.nameOf(access.name(to))+NoteFile.FILES);
            if(isFolder(files)&&!exists(filesTo))access.move(files,filesTo);
            return l.at(to);
        } catch(IOException busy){return l;}
    }

    /**
     * Where a file not where it was is now: beside where it was, renamed, or anywhere in the folder kept outside it was
     * written into, moved; known by the id in its header. Null where it is not to be seen.
     */
    private String lookFor(Link l) {
        List<String> taken=new ArrayList<>();for(Link other:kept())if(other.note())taken.add(other.where);
        String dir=access.parent(l.where);
        String found=dir==null?null:findIn(dir,l.id,taken,0);
        if(found!=null)return found;
        Link root=l.under.isEmpty()?null:kept(l.under);
        return root==null||!isFolder(root.where)?null:findIn(root.where,l.id,taken,-DEEPEST);
    }
    private String findIn(String dir,String id,List<String> taken,int depth) {
        if(!isFolder(dir))return null;
        List<String> deeper=new ArrayList<>();
        List<Entry> in;
        try{in=access.list(dir);}catch(IOException unreadable){return null;}
        for(Entry p:in) {
            String f=p.where();
            if(p.folder()){if(depth<0&&!p.name().endsWith(NoteFile.FILES))deeper.add(f);continue;}
            if(!NoteFile.markdownFile(p.name())||takenBy(taken,f)||tooBig(f))continue;
            try{if(id.equals(NoteFile.read(readText(f)).id()))return f;}catch(IOException|RuntimeException unreadable){/* not ours */}
        }
        for(String d:deeper){String f=findIn(d,id,taken,depth+1);if(f!=null)return f;}
        return null;
    }
    private boolean takenBy(List<String> taken,String f){for(String t:taken)if(same(t,f))return true;return false;}

    /** The files kept with a note, written into Title.files beside it: those not there yet. Never anything taken away. */
    private void files(Link l,NoteStore.Note n) {
        List<NoteStore.Held> held=store.filesOf(NoteStore.Branch.Kind.PAGE,n.id);
        if(held.isEmpty())return;
        String dir=sibling(l.where,NoteFile.nameOf(access.name(l.where))+NoteFile.FILES);
        Set<String> used=new HashSet<>();
        for(NoteStore.Held one:held) {
            String name=NoteFile.fileName(one.name);
            int dot=name.lastIndexOf('.');String stem=dot>0?name.substring(0,dot):name,ext=dot>0?name.substring(dot):"";
            for(int i=2;!used.add(name.toLowerCase(Locale.ROOT));i++)name=stem+" ("+i+")"+ext;
            String to=access.child(dir,name);
            if(exists(to))continue;
            try{access.write(to,store.bytesOf(one));}catch(IOException|RuntimeException notHere){/* still on its way here: written at the next look */}
        }
    }

    /** The folders the platform is asked to watch, where it can: each note's, and every folder in a folder kept outside. */
    Set<String> toWatch() {
        Set<String> dirs=new HashSet<>();
        for(Link l:kept()) {
            if(l.note()||l.file()&&l.under.isEmpty()){String d=access.parent(l.where);if(d!=null&&isFolder(d))dirs.add(d);}
            else if(l.folder()&&isFolder(l.where))dirs.add(l.where);
        }
        return dirs;
    }

    // ---- the folder, through the platform ---------------------------------------------------------------------------

    /** A name in a folder that nothing has yet: the name itself, else the name (2), (3)… */
    String free(String folder,String stem,String extension) {
        String at=access.child(folder,stem+extension);
        for(int i=2;exists(at);i++)at=access.child(folder,stem+" ("+i+")"+extension);
        return at;
    }
    private String sibling(String where,String name){return access.child(access.parent(where),name);}
    private boolean same(String a,String b){return a!=null&&b!=null&&access.same(a,b);}
    private boolean exists(String where){return access.stat(where)!=null;}
    private boolean isFile(String where){Entry e=access.stat(where);return e!=null&&!e.folder();}
    private boolean isFolder(String where){Entry e=access.stat(where);return e!=null&&e.folder();}
    private long stamp(String where){Entry e=access.stat(where);return e==null?0:e.modified();}
    private boolean tooBig(String where){Entry e=access.stat(where);return e!=null&&e.size()>LARGEST;}
    /** The file's words, refused where they are not UTF-8, as reading a text file always was: such a file is not a note. */
    private String readText(String where) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(access.read(where))).toString();
    }
    static String hash(byte[] bytes) {
        try{return Update.hex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException none){throw new IllegalStateException(none);}
    }
}
