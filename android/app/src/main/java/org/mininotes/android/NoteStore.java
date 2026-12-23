// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.io.File;

/** Local storage for the pad. Every method blocks on disk and belongs on {@link Background}, not the interface thread. */
final class NoteStore extends SQLiteOpenHelper implements Home.Shelf {
    /** Characters of a page read for a list row. The row shows three lines; the rest stays on disk. */
    static final int PREVIEW=280;

    /** A collection or a book: both are a named thing holding other things. */
    static final class Shelf {
        final String id,name; final int count,colour;
        /** True when this shelf was built because somebody shared into it, and which address that was. */
        final boolean theirs; final String origin;
        Shelf(String id,String name,int count,int colour){this(id,name,count,colour,false,"");}
        Shelf(String id,String name,int count,int colour,boolean theirs,String origin) {
            this.id=id;this.name=name;this.count=count;this.colour=colour;
            this.theirs=theirs;this.origin=origin==null?"":origin;
        }
    }

    /** One line of the tree, with how deep it sits and what holds it. */
    static final class Branch {
        /**
         * INBOX is what others share with you; ARCHIVE is what you put away and BIN what you deleted;
         * NOTICE is a line that only explains something. FAVOURITES is the place that lists what is kept to
         * hand - a place like the archive and the bin, not a collection: nothing lives in it, nothing is
         * moved into it, and so nothing about who can read a thing changes by its being there. DROPS is the drop
         * box, a place of the same sort: the files sent straight to this device and from it, in no note (see Drop).
         * FILE is a file kept with a collection or with Home, shown among what it is kept with (see {@link NoteStore#contents}):
         * its id is the file's, its parent what keeps it, its detail its type and size, its origin the device it came from.
         * SHARED is the place Shared with me (decision 94): where a file shared with you on its own shows, unless Settings
         * says otherwise; like Temp, it has no row of its own, and what shows in it is kept on Home.
         */
        enum Kind { LIBRARY, COLLECTION, BOOK, PAGE, INBOX, ARCHIVE, BIN, NOTICE, FAVOURITES, DROPS, FILE, TOOLS, TEMP, RECENT, WAITING, OPEN, SHARED, MESSAGES }
        final Kind kind; final String id,parent,name,detail; final int depth,shared,colour,waiting; final boolean holds;
        final Sharing.State state;
        /** This phone has stopped taking this thing in, or something that holds it. Set as it is listed. */
        boolean paused;
        /** A favourite, so the thing can say so where it lives and not only where favourites are gathered. */
        boolean kept;
        /** A file that came from another device and has not been opened here yet: it wears a new badge. FILE lines only. */
        boolean fresh;
        /** Changed on another of the owner's own devices, or a folder with such a note in it, not opened here since: ✓ (decision 220). */
        boolean updated;
        /** Temporary, deleted for good when its time comes: it wears a timer on its corner, as a favourite wears a star (decision 93). */
        boolean temporary;
        /**
         * A file shared on its own whose bytes are still going up from here: its sleeve waits for them (decision 94), and its
         * icon and its box say it is uploading. FILE lines only.
         */
        boolean uploading;
        /**
         * Stamped on Minima, worn on its icon (the owner, 2026-10-25: "the file should carry the stamped marked on its icon";
         * decision 249): {@link #STAMP_NONE}, {@link #STAMP_SENT} while Minima has not shown it yet, {@link #STAMP_ON_MINIMA}.
         * FILE lines only.
         */
        int stamped;
        static final int STAMP_NONE=0,STAMP_SENT=1,STAMP_ON_MINIMA=2;
        /** The cell it was put in on its grid, on this device, or {@link Layout#NONE}: see {@link Layout}. */
        int cell=Layout.NONE;
        /**
         * How strongly its colour lands, its own (the owner, 2026-10-06; decision 107): which of {@link Tint#TONES}, or
         * {@link Tint#USUAL} where it was never given one. On this device only. Set as it is listed, with what it wears
         * (see {@link NoteStore#dress}), so whatever draws it has it beside its colour without asking.
         */
        int tone=Tint.USUAL;
        /** The page of Home its cell is on, on this device, or {@link Layout#NO_PAGE}: see {@link Layout#pages}. */
        int page=Layout.NO_PAGE;
        /**
         * The icon a note or a collection wears, by its name in Lucide's set (see {@link Icons}), or empty for its default:
         * a note's glyph ({@link Icons#NOTE}), a collection's mini-grid of what is inside. A name this build's set does not
         * have - from a later set - is drawn as the default too ({@link Icons#draw} says false). Set as it is listed
         * (see {@link NoteStore#dress}); empty on every other kind of line.
         */
        String icon="";
        /**
         * Its picture - a square thumbnail, WebP, PNG or JPEG, at most {@link Thumb#MOST} bytes - or null for none. Where
         * there is one it fills the round square in place of the icon. Set as it is listed, with the icon.
         */
        byte[] image;
        /**
         * The worst of where everything under it stands with each device it reaches (see {@link #standing}), set
         * as it is listed; null where nobody is owed it or has it, or for a line made by hand.
         */
        SyncMark standing;
        /** The mark it wears on its tile, card or line: the same rule as the line under a note's title. */
        SyncMark mark() {
            return SyncMark.of(paused,state!=null&&state!=Sharing.State.HERE,false,
                standing!=null?standing:waiting>0?SyncMark.WAITING:null);
        }
        /** Who shared this with you, when somebody did. Empty for everything you made yourself. */
        final String origin;
        /**
         * Waiting for an answer in Shared with me (decision 127). Set only on the lines {@link NoteStore#waitingForYou}
         * builds. A click offers Accept, Refuse and See sender. A file still coming is not one of these.
         */
        boolean asking;
        Branch(Kind kind,String id,String parent,String name,String detail,int depth,int shared,boolean holds) {
            this(kind,id,parent,name,detail,depth,shared,holds,Tint.NONE);
        }
        Branch(Kind kind,String id,String parent,String name,String detail,int depth,int shared,boolean holds,int colour) {
            this(kind,id,parent,name,detail,depth,shared,holds,colour,0);
        }
        /** {@code waiting} is how many notes inside this one an address has not been given yet. */
        Branch(Kind kind,String id,String parent,String name,String detail,int depth,int shared,boolean holds,
               int colour,int waiting) {
            this(kind,id,parent,name,detail,depth,shared,holds,colour,waiting,Sharing.State.HERE);
        }
        /** {@code state} is where this thing stands: here, on your devices, with somebody else, or from them. */
        Branch(Kind kind,String id,String parent,String name,String detail,int depth,int shared,boolean holds,
               int colour,int waiting,Sharing.State state) {
            this(kind,id,parent,name,detail,depth,shared,holds,colour,waiting,state,"");
        }
        Branch(Kind kind,String id,String parent,String name,String detail,int depth,int shared,boolean holds,
               int colour,int waiting,Sharing.State state,String origin) {
            this.kind=kind;this.id=id;this.parent=parent;this.name=name;this.detail=detail;
            this.depth=depth;this.shared=shared;this.holds=holds;this.colour=colour;this.waiting=waiting;
            this.state=state;this.origin=origin==null?"":origin;
        }
        /** The sharing level this line is, or null for lines that are not yours to share. */
        Sharing.Scope scope() {
            switch(kind) {
                case LIBRARY: return Sharing.Scope.LIBRARY;
                case COLLECTION: return Sharing.Scope.COLLECTION;
                case BOOK: return Sharing.Scope.BOOK;
                case PAGE: return Sharing.Scope.PAGE;
                // A file kept loose on Home or in a collection, shared on its own like a note (decision 92).
                case FILE: return Sharing.Scope.FILE;
                default: return null;
            }
        }
    }

    static final class Note {
        String id=UUID.randomUUID().toString(), title="", body="", notebook="Personal", preview="",
            book=SchemaMigrations.FIRST_BOOK;
        boolean pinned, deleted, archived;
        /** Which colour the reader gave this page, or {@link Tint#NONE}. */
        int colour=Tint.NONE;
        /** How strongly that colour lands on this device, this page's own, or {@link Tint#USUAL} (decision 107). Read, never written by a save. */
        int tone=Tint.USUAL;
        /**
         * When its colour and its strength were last decided, wherever that was, 0 for never (decision 108): what decides
         * which look stands when one arrives. Read, never written by a save, as the strength is.
         */
        long colourDecided,toneDecided;
        /** The rung this page is read at on this device, or {@link Reading#NONE} for the device's own. */
        int rung=Reading.NONE;
        /** Whether this page shows its writing lines on this device: on until the reader switches them off. */
        boolean lines=true;
        /**
         * How each of its tabs is read here where a tab has its own lines or size (decision 349); a tab with none follows
         * {@link #lines} and {@link #rung}. This device's only, as they are: never in {@link #json}, never sent, never written
         * by a save. Read with the note by {@link #get} and {@link #latest}.
         */
        TabLooks looks=TabLooks.none();
        /** False for a list row, which carries a truncated preview in place of the body. */
        boolean complete=true;
        long updated=System.currentTimeMillis();
        /** Where the reader put this page in its book, smallest first. A new one starts above everything. */
        long place=-System.currentTimeMillis();
        /**
         * How many times this note has been written, counted rather than timed. It is what decides whether
         * a version that arrives descends from this one or diverged from it — a clock cannot say that, and
         * two phones whose clocks disagree would otherwise lose somebody's writing.
         */
        long revision;
        /** True when this note came from somebody else rather than being written here. */
        boolean theirs;
        /** Which address it came from, empty when it is ours. */
        String origin="";
        /** What the sender said this end may do with it: false is read it, true is read and write it. */
        boolean writes;
        /**
         * Who wrote each letter of the body, where the page that wrote it knows (see {@link Writers}); null where it
         * does not, and then the letters that are new since the notebook last held this note are {@link #by}'s. Kept on
         * this device only: never in {@link #json}, never sent, and not carried by {@link #copy}, whose body can change.
         */
        Writers writers;
        /** Whose the letters new to this note are, where {@link #writers} does not say: nobody known, unless told. */
        String by=Writers.UNKNOWN;
        Note copy() {
            Note c=new Note();c.id=id;c.title=title;c.body=body;c.notebook=notebook;c.preview=preview;c.book=book;
            c.pinned=pinned;c.deleted=deleted;c.archived=archived;c.complete=complete;c.updated=updated;
            c.place=place;c.colour=colour;c.tone=tone;c.colourDecided=colourDecided;c.toneDecided=toneDecided;c.rung=rung;c.lines=lines;c.looks=looks;c.revision=revision;c.theirs=theirs;c.origin=origin;c.writes=writes;
            return c;
        }
        JSONObject json() throws JSONException {
            return new JSONObject().put("id",id).put("title",title).put("body",body).put("tag",notebook)
                .put("book",book).put("pinned",pinned).put("deleted",deleted).put("archived",archived)
                .put("updated",updated).put("place",place).put("colour",colour).put("rung",rung).put("lines",lines).put("revision",revision);
        }
        /**
         * What a note is called on a shelf: its title, or - for one that has none - its first line, so
         * that a note written before titles existed is not a row of "Untitled".
         */
        /**
         * The preview with each picture in the writing said in words, "[picture: beach]", as Home's preview says it: Recent and
         * search named a note whose first line is a picture by the line itself, "![beach](mn-file:…)" (decision 353).
         */
        private String seen(){return PictureLines.any(preview)?PictureLines.plain(preview,Say.t(PictureLines.SAID)):preview;}
        String heading() {
            String head=title.trim();
            if(head.isEmpty()){String seen=seen();int line=seen.indexOf('\n');head=(line<0?seen:seen.substring(0,line)).trim();}
            return head.isEmpty()?"Untitled":head;
        }
        String rest() {
            String seen=seen();
            if(!title.trim().isEmpty())return seen.replace('\n',' ').trim();
            int line=seen.indexOf('\n');
            return line<0?"":seen.substring(line+1).replace('\n',' ').trim();
        }
    }

    private final Context where;
    /**
     * The notebook's key while it is unlocked; null when it has no lock. SQLCipher takes an empty key as no
     * encryption at all, so a notebook without a lock is the same plain file it always was.
     */
    private static volatile byte[] key;
    static void unlock(byte[] given){key=given==null?null:given.clone();only=null;}
    static byte[] key(){byte[] k=key;return k==null?null:k.clone();}
    /** Locked again: the open notebook closed, and its key let go. */
    static synchronized void lockAgain(){if(only!=null){try{only.close();}catch(RuntimeException busy){/* closed as it can be */}}only=null;key=null;}
    static {
        // SQLCipher's own SQLite. Only on the phone: the PC's build of this class has a SQLite of its own.
        try{System.loadLibrary("sqlcipher");}catch(Throwable notHere){/* not Android */}
        // Why Integritas did not answer, in this app's log (decision 246): a code or a kind of failure, never a key.
        Integritas.said=why->android.util.Log.i("Mininotes/Integritas",why);
    }

    NoteStore(Context c){this(c,key);}
    NoteStore(Context c,byte[] with){this(c,with,"mininotes.db");}
    /** Another file of the same kind: the copy being checked while the lock goes on or comes off. */
    NoteStore(Context c,byte[] with,String file) {
        // The key handed over in SQLCipher's raw-key form, x'…', so it is used as it is and not derived again.
        super(c,file,with==null?new byte[0]:Vault.pragma(with).getBytes(java.nio.charset.StandardCharsets.US_ASCII),null,SchemaMigrations.VERSION,0,null,null,false);
        where=c.getApplicationContext();
    }

    /**
     * The one notebook this process has.
     *
     * <p>There used to be one per screen, made when the screen was and closed when it went. That was enough
     * while the screen was the only thing that ever wrote — but a note can now arrive with no screen there
     * at all, and whatever takes it in has to be writing in the same notebook the screen will open, not in a
     * second copy of it that the first one closes underneath it. Never closed: it goes when the process does.
     */
    private static NoteStore only;
    static synchronized NoteStore of(Context c) {
        if(only==null){
            if(key==null&&new java.io.File(c.getApplicationContext().getFilesDir(),"vault.key").isFile())throw new IllegalStateException("The notebook is locked.");
            only=new NoteStore(c.getApplicationContext());
        }
        return only;
    }

    // ---- the tree: notes and collections, nested as deep as anybody likes (see Things) ---------------------------

    /**
     * Whether an id names Home: {@link Things#HOME} as the notebook writes it, empty where nothing is said, and
     * {@link Sharing#EVERYTHING}, which is what a line on Home names as what holds it.
     */
    static boolean home(String id){return id==null||id.isEmpty()||Things.HOME.equals(id)||Sharing.EVERYTHING.equals(id);}

    /** Whether a kind is a collection. There is one kind now: a book is a collection inside a collection. */
    private static boolean shelf(Branch.Kind kind){return kind==Branch.Kind.COLLECTION||kind==Branch.Kind.BOOK;}

    /** A collection as the tree holds it. */
    private static final class Row {
        final String id,parent,name,origin; final int tint; final boolean theirs,away;
        Row(String id,String parent,String name,int tint,boolean theirs,String origin,boolean away) {
            this.id=id;this.parent=home(parent)?Things.HOME:parent;this.name=name==null?"":name;this.tint=tint;
            this.theirs=theirs;this.origin=origin==null?"":origin;this.away=away;
        }
    }

    /**
     * Every collection as it stands, read once: what holds each, what it is called, and which are put away. A call that
     * needs to know where things are asks this rather than the notebook level by level - walking up from a note three
     * collections down would otherwise be a question per level, per note.
     */
    private static final class Tree {
        /** Each collection's parent, as {@link Things} reads a path from. */
        final Map<String,String> parents=new HashMap<>();
        /** Every collection, in the owner's order: by where each was put, and the newest first where none was. */
        final Map<String,Row> rows=new java.util.LinkedHashMap<>();
        /** What each collection holds of other collections, and what Home does, in that order. */
        final Map<String,List<String>> children=new HashMap<>();
        /** The collections above a collection, from Home down. */
        List<String> above(String id){return Things.above(parents,id);}
        /** The collections above a note in {@code parent}, from Home down: that one, and everything above it. */
        List<String> aboveIn(String parent){return home(parent)?new ArrayList<>():Things.path(parents,parent);}
        /** Whether none of these is in the bin or the archive. What is inside one that is has gone away with it. */
        boolean live(List<String> above){for(String one:above){Row row=rows.get(one);if(row!=null&&row.away)return false;}return true;}
        String name(String id){Row row=rows.get(id);return row==null?"":row.name;}
        /** The names along a path, as a place is said: "Kitchen › Recipes". */
        String names(List<String> above) {
            StringBuilder said=new StringBuilder();
            for(String one:above){String called=name(one);said.append(said.length()==0?"":" › ").append(called.isEmpty()?"a folder that is gone":called);}
            return said.toString();
        }
        /** What one collection holds of other collections that are on the shelves, in the owner's order. */
        List<String> live(String parent) {
            List<String> out=new ArrayList<>();
            for(String one:children.getOrDefault(home(parent)?Things.HOME:parent,java.util.Collections.<String>emptyList()))
                if(!rows.get(one).away)out.add(one);
            return out;
        }
        /** A collection and every collection inside it however deep, the outer first. Never round a loop. */
        List<String> within(String id) {
            List<String> all=new ArrayList<>();Set<String> seen=new HashSet<>();
            java.util.Deque<String> next=new java.util.ArrayDeque<>();next.add(id);
            while(!next.isEmpty()) {
                String one=next.poll();
                if(!seen.add(one))continue;
                all.add(one);
                next.addAll(children.getOrDefault(one,java.util.Collections.<String>emptyList()));
            }
            return all;
        }
    }

    private Tree tree(){return tree(getReadableDatabase());}

    private static Tree tree(SQLiteDatabase db) {
        Tree tree=new Tree();
        // A folder waiting to be accepted is away as one put away is (decision 109): nothing in it is shown, or owed anybody.
        try(Cursor c=db.rawQuery("SELECT id,parent,name,tint,theirs,origin,binned,archived,accepted FROM things ORDER BY ordinal ASC, updated DESC",null)) {
            while(c.moveToNext()) {
                Row row=new Row(c.getString(0),c.getString(1),c.getString(2),c.getInt(3),c.getInt(4)==1,c.getString(5),
                    c.getInt(6)==1||c.getInt(7)==1||c.getInt(8)!=1);
                tree.rows.put(row.id,row);tree.parents.put(row.id,row.parent);
                tree.children.computeIfAbsent(row.parent,any->new ArrayList<>()).add(row.id);
            }
        }
        return tree;
    }

    /** Every collection's parent, and each of these notes' too: what {@link Things} works a path out from. */
    Map<String,String> parents(String... notes) {
        Map<String,String> all=new HashMap<>(tree().parents);
        for(String note:notes){String in=parentOf("notes","book",note);if(in!=null)all.put(note,home(in)?Things.HOME:in);}
        return all;
    }

    /** The collections above a note or a collection, from Home down; empty for one on Home. */
    List<String> above(String id){return above(tree(),id);}

    private List<String> above(Tree tree,String id) {
        if(id==null||home(id))return new ArrayList<>();
        if(tree.parents.containsKey(id))return tree.above(id);
        String in=parentOf("notes","book",id);
        return in==null?new ArrayList<>():tree.aboveIn(in);
    }

    /** The same, and then the thing itself: what a sharing rule is looked for along (see {@link Sharing#covers}). */
    List<String> pathOf(String id){List<String> all=above(id);all.add(id);return all;}

    /**
     * The collections above a note as they travel in its parcel, from Home down: each with its name, its icon, its
     * colour and where it is kept among what is beside it (see {@link Parcel.Step}).
     */
    List<Parcel.Step> steps(List<String> above) {
        List<Parcel.Step> out=new ArrayList<>();
        for(String one:above)
            try(Cursor c=getReadableDatabase().query("things",new String[]{"name","icon","tint","ordinal"},"id=?",new String[]{one},null,null,null,"1")) {
                out.add(c.moveToFirst()?new Parcel.Step(one,c.getString(0),c.getString(1),c.getInt(2),c.getLong(3))
                    :new Parcel.Step(one,"","",Tint.NONE,0));
            }
        return out;
    }

    /**
     * The level a device from before trees calls a thing by: a note PAGE, a collection by how deep it sits (see
     * {@link Things#oldScope}); null for a collection deeper than its three levels, which it has no word for.
     */
    Sharing.Scope oldScopeOf(Sharing.Scope scope,String target) {
        if(scope==null||scope==Sharing.Scope.PAGE||scope==Sharing.Scope.LIBRARY||scope==Sharing.Scope.FILE)return scope;
        return Things.oldScope(above(target),false);
    }

    /** Whether a level is a collection's: COLLECTION and BOOK, as a 0.1 device wrote them, and THING. */
    static boolean onShelf(Sharing.Scope scope) {
        return scope==Sharing.Scope.COLLECTION||scope==Sharing.Scope.BOOK||scope==Sharing.Scope.THING;
    }

    /** Whether two levels are about the same kind of thing: a collection's rows may say any of three. */
    private static boolean alike(Sharing.Scope one,Sharing.Scope other){return one==other||onShelf(one)&&onShelf(other);}

    /** The rows about one thing, whatever level they were written at: see {@link #onShelf}. */
    private static String scopeIs(Sharing.Scope scope) {
        if(onShelf(scope))return "scope IN ('COLLECTION','BOOK','THING')";
        if(scope==Sharing.Scope.FILE)return "scope='FILE'";
        return scope==Sharing.Scope.PAGE?"scope='PAGE'":"scope='LIBRARY'";
    }

    /**
     * The level the rows about a thing are written at here: whatever its rows already say, so that nobody is ever on one
     * thing twice; else PAGE for a note and THING for a collection (docs/HOME.md, decision 12). A 0.1 device wrote a
     * collection's rows as COLLECTION and a book's as BOOK, and those keep what they say.
     */
    private Sharing.Scope scopeHere(Sharing.Scope scope,String target) {
        if(!onShelf(scope))return scope;
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"scope"},scopeIs(scope)+" AND target=?",new String[]{target},
                null,null,"added ASC","1")) {
            if(c.moveToFirst())try{return Sharing.Scope.valueOf(c.getString(0));}catch(IllegalArgumentException unknown){/* a new one, then */}
        }
        return Sharing.Scope.THING;
    }

    /**
     * Whether this phone may write in something that came from another device: a note says so itself, and
     * a collection is whatever every note of theirs in it says, however deep. Null where they do not agree, or
     * where there is nothing in it yet to say.
     */
    Boolean mayWriteIn(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.PAGE)
            try(Cursor c=getReadableDatabase().rawQuery(
                    "SELECT MIN(writes),MAX(writes),COUNT(*) FROM notes WHERE theirs=1 AND deleted=0 AND id=?",new String[]{id})) {
                if(!c.moveToFirst()||c.getInt(2)==0||c.getInt(0)!=c.getInt(1))return null;
                return c.getInt(0)==1;
            }
        Tree tree=tree();
        int least=1,most=0,count=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT book,writes FROM notes WHERE theirs=1 AND deleted=0",null)) {
            while(c.moveToNext()) {
                if(!tree.aboveIn(c.getString(0)).contains(id))continue;
                least=Math.min(least,c.getInt(1));most=Math.max(most,c.getInt(1));count++;
            }
        }
        if(count==0||least!=most)return null;
        return most==1;
    }

    /**
     * Everything this phone has stopped taking in for now, by id. What it has left is not among them: a
     * thing that was left is this phone's own, and wears the mark of something that is only here.
     */
    Set<String> paused() {
        Set<String> all=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("refused",new String[]{"target"},"gone=0",null,null,null,null)) {
            while(c.moveToNext())all.add(c.getString(0));
        }
        return all;
    }

    /** Whether this phone has stopped taking one thing in — itself, or whatever holds it, however far up. */
    boolean pausedHere(Branch.Kind kind,String id) {
        Set<String> all=paused();
        if(all.isEmpty())return false;
        if(all.contains(id))return true;
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return false;
        for(String one:above(id))if(all.contains(one))return true;
        return false;
    }

    /** Taken in again: whatever was stopped, on the thing itself or on anything that holds it. */
    void resume(Branch.Kind kind,String id) {
        List<String> all=new ArrayList<>();all.add(id);
        if(kind==Branch.Kind.PAGE||shelf(kind))all.addAll(above(id));
        for(String one:all)if(one!=null&&!one.isEmpty())
            getWritableDatabase().delete("refused","target=? AND gone=0",new String[]{one});
    }

    /** Every address that has anything in this thing: whoever a Sync has to talk to. */
    Set<String> everybodyIn(Branch.Kind kind,String id) {
        Set<String> all=new java.util.LinkedHashSet<>();
        // A file shared on its own: whoever it is shared with, and whoever it came from (see Sleeve).
        if(kind==Branch.Kind.FILE){all.addAll(looseAudience(id).keySet());String from=cameFrom(kind,id);if(!from.isEmpty())all.add(from);return all;}
        List<Outbox.Page> pages=pagesUnder(kind,id);
        // And this owner's own devices that have had a note, wherever it is here (decision 211): see withOwnHolders.
        List<Sharing.Rule> rules=withOwnHolders(shares(),pages,sent());
        for(Outbox.Page page:pages)
            all.addAll(Sharing.audience(rules,page.path()).keySet());
        // And whoever a collection reaches by itself: one with no note in it yet goes to them on its own (see Carton).
        if(shelf(kind)&&!home(id))all.addAll(Sharing.audience(rules,pathOf(id)).keySet());
        return all;
    }

    /**
     * {@link #everybodyIn} of each of these notes, the tree, the rules and what reached whom read once for all of them, not
     * once a note (decision 261). A note not on the shelves has nobody.
     */
    Map<String,Set<String>> everybodyInNotes(java.util.Collection<String> notes) {
        Map<String,Set<String>> out=new HashMap<>();
        if(notes.isEmpty())return out;
        Set<String> wanted=new HashSet<>(notes);
        List<Outbox.Page> pages=new ArrayList<>();
        for(Outbox.Page page:pagesUnder(Branch.Kind.LIBRARY,Sharing.EVERYTHING))if(wanted.contains(page.id))pages.add(page);
        // A rule withOwnHolders adds is of one note, and reaches no other: read for all of them, each note has what it had alone.
        List<Sharing.Rule> rules=withOwnHolders(shares(),pages,sent());
        for(Outbox.Page page:pages)out.computeIfAbsent(page.id,any->new java.util.LinkedHashSet<>()).addAll(Sharing.audience(rules,page.path()).keySet());
        return out;
    }

    /**
     * Whether a thing is shared at all — itself, or anything on it.
     *
     * <p>A shelf says what is true of what is on it: a book holding one shared note wears the shared mark
     * on its tile. The mark in that book's own bar asked a narrower question, whether the book itself was
     * shared, and so the same book said one thing from outside and another from inside.
     */
    boolean sharedAtAll(Branch.Kind kind,String id) {
        List<Sharing.Rule> rules=shares();
        if(kind==Branch.Kind.LIBRARY)return !rules.isEmpty();
        if(kind==Branch.Kind.FILE)return !cameFrom(kind,id).isEmpty()||!looseAudience(id).isEmpty();
        if(kind!=Branch.Kind.COLLECTION&&kind!=Branch.Kind.BOOK&&kind!=Branch.Kind.PAGE)return false;
        if(!cameFrom(kind,id).isEmpty())return true;
        for(Outbox.Page page:pagesUnder(kind,id))
            if(!Sharing.audience(rules,page.path()).isEmpty())return true;
        // And a collection with nothing in it yet can still have been shared by itself, or by what holds it.
        return !Sharing.audience(rules,pathOf(id)).isEmpty();
    }

    /**
     * The address a thing came from, or empty for one that was made here. Asked by the one mark a thing
     * wears, which opens a different box for something of yours than for something of somebody else's.
     */
    String cameFrom(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.COLLECTION&&kind!=Branch.Kind.BOOK&&kind!=Branch.Kind.PAGE&&kind!=Branch.Kind.FILE)return "";
        try(Cursor c=getReadableDatabase().query(kind==Branch.Kind.FILE?"files":table(kind),new String[]{"theirs","origin"},"id=?",
                new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst()||c.getInt(0)!=1)return "";
            String origin=c.getString(1);
            return origin==null?"":origin;
        }
    }

    /** Whether there is any device at all that something could arrive from. */
    boolean anybodyPaired() {
        for(Contact one:addresses())if(one.paired())return true;
        return false;
    }

    // ---- files kept with a collection or a note ------------------------------------------------------------

    /**
     * One file kept with something: the row says what it is, the folder holds what it was.
     *
     * <p>{@code note} is whatever it is kept with, and {@code held} says which kind of thing that is. The
     * column kept its old name because renaming one would mean rewriting a table that is already right.
     */
    static final class Held {
        final String id,note,name,kind; final long bytes,added; final Branch.Kind held;
        /**
         * Which device it came from, by the address it is filed under here, empty for one added here; and, for one that
         * came, whether it has not been opened here yet. Set where the row is read, not where a file is about to be kept.
         */
        String origin=""; boolean fresh;
        Held(String id,String note,String name,String kind,long bytes,long added) {
            this(id,note,name,kind,bytes,added,Branch.Kind.PAGE);
        }
        Held(String id,String note,String name,String kind,long bytes,long added,Branch.Kind held) {
            this.id=id;this.note=note;this.name=name;this.kind=kind;this.bytes=bytes;this.added=added;
            this.held=held==null?Branch.Kind.PAGE:held;
        }
    }

    /**
     * What the row says, and what it says back. A file kept with a note is written 'note', as it always was, and one
     * kept with a collection at any depth 'collection'. A row that says 'book' - which the move to things rewrote, and
     * nothing writes now - is read as kept with the collection that book is now.
     */
    private static String heldAs(Branch.Kind kind){return shelf(kind)?"collection":"note";}
    private static Branch.Kind heldFrom(String said) {
        return "collection".equals(said)||"book".equals(said)?Branch.Kind.COLLECTION:Branch.Kind.PAGE;
    }
    /** The rows of what is kept with one kind of thing. */
    private static String heldIs(Branch.Kind kind){return shelf(kind)?"held IN ('collection','book')":"held='note'";}

    /**
     * A collection changed in something that travels with it on its own - its name, its colour, its files - so its
     * revision moves on, and whoever has it is owed it again (see {@link Carton}).
     */
    private static void touched(SQLiteDatabase db,String collection) {
        db.execSQL("UPDATE things SET revision=revision+1 WHERE id=?",new Object[]{collection});
    }
    /** The columns a Held is read from, in the order {@link #held} reads them. */
    private static final String[] FILE_ROW={"id","note","name","kind","bytes","added","held","origin","fresh"};
    private static Held held(Cursor c) {
        Held one=new Held(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),
            heldFrom(said(c,"held","note")));
        one.origin=said(c,"origin","");one.fresh=whole(c,"fresh",0)==1;
        return one;
    }

    /** Where the bytes live: the app's own folder, one file to a row, named by the row's id and nothing else. */
    File shed() { File shed=new File(where.getFilesDir(),"files"); if(!shed.isDirectory())shed.mkdirs(); return shed; }
    File fileFor(String id) { return new File(shed(),id); }

    // ---- where a file's bytes are: one copy only (decision 380e) ---------------------------------------------------------

    /**
     * The mirror of folders kept outside, set by the app that keeps them when it makes it (the PC's DesktopOnDisk): how a file
     * whose one copy is outside is reached. Null where nothing is kept outside.
     */
    volatile FolderMirror mirror;

    /**
     * Where a file's bytes are: {@code inside}, the app's own folder; or, for a file of a folder kept outside whose one copy is
     * there, {@code outside}, its place, with {@code why} it cannot be read now ("" while it can; else FolderMirror's DRIVE
     * or GONE).
     */
    record Where(File inside,String outside,String why) {
        boolean isOutside(){return outside!=null;}
    }

    /**
     * The one answer to "where are this file's bytes" (the owner, 2026-12-22: "in the app we just have a representation of the
     * element in the folder"). Everything that reads a file's bytes asks it: open, send, share, Copy, Save, pictures, stamps,
     * the backup. A copy in the app is read where there is one (a file of the app's own, one in the bin, one kept outside
     * before one copy was the rule); else the file outside, where a folder kept there holds it.
     */
    Where bytesAt(String id) {
        File in=fileFor(id);
        FolderMirror m=mirror;
        if(in.isFile()||m==null)return new Where(in,null,"");
        String out=m.outsidePlace(id);
        return out==null?new Where(in,null,""):new Where(in,out,m.reach(out));
    }

    /** A file's own bytes where its one copy is outside, as they stream; refused in plain words where they cannot be read. */
    java.io.InputStream openOutside(Where at) throws java.io.IOException {
        FolderMirror m=mirror;
        if(m==null||!at.isOutside())throw new java.io.FileNotFoundException(at.inside().getName());
        return m.openOutside(at.outside());
    }
    /** The same, written out whole. */
    void copyOutside(Where at,java.io.OutputStream out) throws java.io.IOException {
        try(java.io.InputStream in=openOutside(at)){byte[] piece=new byte[65536];int n;while((n=in.read(piece))!=-1)out.write(piece,0,n);}
    }

    /**
     * A file put into a folder kept outside, taken in as a row only (decision 380e): its name, kind and size; its bytes stay
     * where they are, its one copy, and the mirror keeps its time and SHA-256. Never a picture made smaller: there is nothing
     * here to make smaller, and the two must stay the same file.
     */
    Held addFileOutside(String collection,String name,String kind,long size) {
        Held opened=opening(Branch.Kind.COLLECTION,collection,name,kind,size);
        Held kept=new Held(opened.id,collection,opened.name,opened.kind,Math.max(0,size),opened.added,Branch.Kind.COLLECTION);
        keep(kept);
        return kept;
    }

    /**
     * A file's bytes laid in the app's own folder, exact, sealed while the notebook has a lock: a file whose one copy was
     * outside, moved into the bin or kept inside only. In place of nothing, in one step.
     */
    void keepInside(String id,java.io.InputStream in) throws java.io.IOException {
        File part=new File(shed(),id+".in");
        copyIn(in,part);
        try{java.nio.file.Files.move(part.toPath(),fileFor(id).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
        finally{part.delete();}
    }

    /**
     * A file whose one copy is outside changed there: a new version, as replaceFile makes one, its bytes left where they are.
     * Its size and revision move on, and it goes up again from the file outside.
     */
    void changedOutside(String id,long size) {
        Held file=file(id);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.execSQL("UPDATE files SET bytes=?,replaced=MAX(?,replaced+1),revision=revision+1,changed=revision+1 WHERE id=?",
                new Object[]{Math.max(0,size),System.currentTimeMillis(),id});
            db.delete("published","id=?",new String[]{id});
            db.delete("reached","id=?",new String[]{id});
            if(file!=null&&shelf(file.held)&&!home(file.note))touched(db,file.note);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Whether a file is in the bin here, not only archived. */
    boolean fileInBin(String id) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"away"},"id=? AND gone=0",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getInt(0)==2;
        }
    }

    // ---- a folder kept outside on several of the owner's devices (decisions 379, 380) -------------------------------------

    /** Told when what the mirrors card says changes here, so it goes to the owner's other devices now. Set by the app. */
    volatile Runnable mirrorsOut;
    private void mirrorsOut(){Runnable told=mirrorsOut;if(told!=null)told.run();}

    /**
     * A note or a folder inside a folder kept outside put in the bin here, or put back (the owner, 2026-12-22, answer a:
     * "deleted on one side, deleted in the mirrors"): kept with when it was decided, for the card. The same word said again
     * keeps the time it was first decided, so a card coming back never makes it newer; a put back of something never binned
     * through a mirror says nothing.
     */
    void mirrorBin(String kind,String id,boolean binned) {
        if(id==null)return;
        long had=-1;boolean wasBinned=false;
        try(Cursor c=getReadableDatabase().query("mirrorbin",new String[]{"binned","at"},"id=?",new String[]{id},null,null,null,"1")) {
            if(c.moveToFirst()){wasBinned=c.getInt(0)==1;had=c.getLong(1);}
        }
        if(had>=0&&wasBinned==binned||had<0&&!binned)return;
        // Later than the word before it, whatever this device's clock says.
        long at=Math.max(System.currentTimeMillis(),had+1);
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO mirrorbin(id,kind,binned,at) VALUES(?,?,?,?)",new Object[]{id,kind,binned?1:0,at});
        mirrorsOut();
    }

    /** How long a bin's word is said on the card: long past any device's absence, short of a card that only grows. */
    static final long MIRROR_BIN_KEPT=60L*24*3600_000L;

    /** The card as it is here now: the folders this device keeps outside, and the bin's words of the last two months. */
    MirrorCard.Card mirrorCard() {
        List<MirrorCard.Kept> kept=new ArrayList<>();List<MirrorCard.Bin> bins=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,line FROM mirrorelse WHERE address='' AND id<>'' ORDER BY id",null)) {
            while(c.moveToNext())kept.add(new MirrorCard.Kept(c.getString(0),c.getString(1)));
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT kind,id,binned,at FROM mirrorbin WHERE at>? ORDER BY at DESC LIMIT "+MirrorCard.BINS_MOST,
                new String[]{String.valueOf(System.currentTimeMillis()-MIRROR_BIN_KEPT)})) {
            while(c.moveToNext())bins.add(new MirrorCard.Bin(c.getString(0),c.getString(1),c.getInt(2)==1,c.getLong(3)));
        }
        return new MirrorCard.Card(kept,bins);
    }

    /** Whether this device ever kept a folder outside: then a card saying it keeps none any more is still worth sending. */
    boolean keptOutsideOnce() {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM mirrorelse WHERE address='' LIMIT 1",null)){return c.moveToFirst();}
    }

    /**
     * The folders this device keeps outside, by id, with where each is said for its owner: kept for the card, which goes again
     * only where this changed. A line with no id marks that this device has kept one once.
     */
    void keptHere(Map<String,String> lines) {
        Map<String,String> had=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,line FROM mirrorelse WHERE address='' AND id<>''",null)) {
            while(c.moveToNext())had.put(c.getString(0),c.getString(1));
        }
        if(had.equals(lines)&&(!lines.isEmpty()||keptOutsideOnce()))return;
        if(lines.isEmpty()&&!keptOutsideOnce())return;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.execSQL("DELETE FROM mirrorelse WHERE address=''",new Object[]{});
            db.execSQL("INSERT OR REPLACE INTO mirrorelse(id,address,line) VALUES('','','')",new Object[]{});
            for(Map.Entry<String,String> one:lines.entrySet())
                db.execSQL("INSERT OR REPLACE INTO mirrorelse(id,address,line) VALUES(?,'',?)",new Object[]{one.getKey(),one.getValue()});
            db.setTransactionSuccessful();
        } finally{db.endTransaction();}
        mirrorsOut();
    }

    /**
     * Where the owner's other devices keep folders outside, by the folder's id here: {device's name, the line it said}. Only
     * devices still marked as the owner's.
     */
    Map<String,List<String[]>> keptElsewhere() {
        Map<String,List<String[]>> out=new HashMap<>();
        List<String[]> rows=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,address,line FROM mirrorelse WHERE address<>'' AND id<>'' ORDER BY address",null)) {
            while(c.moveToNext())rows.add(new String[]{c.getString(0),c.getString(1),c.getString(2)});
        }
        for(String[] row:rows) {
            Contact who=address(row[1]);
            if(who!=null&&who.mine)out.computeIfAbsent(row[0],k->new ArrayList<>()).add(new String[]{who.name,row[2]});
        }
        return out;
    }

    /**
     * A mirrors card from another device of the owner's (see {@link MirrorCard}): where it keeps folders outside now, all of
     * it, in place of what it said before; and each bin's word newer than the one known here done here too, a note or a
     * folder put in the bin or put back, so the folders kept outside here follow at the next look. How many were done.
     */
    int mirrorCardArrived(String from,MirrorCard.Card card) {
        if(from==null||card==null)return 0;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.execSQL("DELETE FROM mirrorelse WHERE address=?",new Object[]{from});
            for(MirrorCard.Kept k:card.kept()) {
                String here=thingHere(from,k.id());
                if(here!=null)db.execSQL("INSERT OR REPLACE INTO mirrorelse(id,address,line) VALUES(?,?,?)",new Object[]{here,from,k.line()});
            }
            db.setTransactionSuccessful();
        } finally{db.endTransaction();}
        int done=0;
        for(MirrorCard.Bin b:card.bins()) {
            boolean note=MirrorCard.NOTE.equals(b.kind()),file=MirrorCard.FILE.equals(b.kind());
            // A note and a file have one id everywhere; a folder is named by the id it has there.
            String here=note?(ids(getReadableDatabase(),"SELECT id FROM notes WHERE id=?",b.id()).isEmpty()?null:b.id())
                :file?(ids(getReadableDatabase(),"SELECT id FROM files WHERE id=? AND gone=0",b.id()).isEmpty()?null:b.id()):thingHere(from,b.id());
            if(here==null)continue;
            long had=-1;
            try(Cursor c=getReadableDatabase().query("mirrorbin",new String[]{"at"},"id=?",new String[]{here},null,null,null,"1")){if(c.moveToFirst())had=c.getLong(0);}
            if(had>=b.at())continue;
            Branch.Kind kind=note?Branch.Kind.PAGE:file?Branch.Kind.FILE:Branch.Kind.COLLECTION;
            boolean now=!ids(getReadableDatabase(),note?"SELECT id FROM notes WHERE id=? AND deleted=1":file?"SELECT id FROM files WHERE id=? AND away=2"
                :"SELECT id FROM things WHERE id=? AND binned=1",here).isEmpty();
            getWritableDatabase().execSQL("INSERT OR REPLACE INTO mirrorbin(id,kind,binned,at) VALUES(?,?,?,?)",new Object[]{here,b.kind(),b.binned()?1:0,b.at()});
            if(b.binned()&&!now){putAway(kind,here,true,true);done++;}
            else if(!b.binned()&&now) {
                restore(kind,here);done++;
                // Its bytes in this device's bin: a new version of it from here, so a device whose bytes went with the file
                // deleted in its folder has them again (decision 380e: "Put back fetches them from a device whose bin still
                // holds them").
                Held back=file?file(here):null;
                if(back!=null&&fileFor(here).isFile())changedOutside(here,back.bytes);
            }
        }
        return done;
    }

    /** A folder another device of the owner's names by its own id, as it is here: from its id there, or one of this device's. */
    private String thingHere(String from,String theirs) {
        String made=shelfId(from,theirs);
        if(!made.isEmpty()&&!ids(getReadableDatabase(),"SELECT id FROM things WHERE id=?",made).isEmpty())return made;
        return ids(getReadableDatabase(),"SELECT id FROM things WHERE id=?",theirs).isEmpty()?null:theirs;
    }

    /** Whether a folder is in the bin here, itself, not what holds it. */
    boolean thingBinned(String id) {
        try(Cursor c=getReadableDatabase().query("things",new String[]{"binned"},"id=?",new String[]{id},null,null,null,"1")){return c.moveToFirst()&&c.getInt(0)==1;}
    }

    /** Whether a folder's deletion here may go to the others: one this device may only read never deletes theirs. */
    boolean mayBinFolder(String id) {
        try(Cursor c=getReadableDatabase().query("things",new String[]{"theirs"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return false;
            if(c.getInt(0)==0)return true;
        }
        Sharing.Level mine=myLevel(Sharing.Scope.THING,id);
        return mine==null||mine.writes();
    }

    /**
     * Where a version that came from another device waits, for a file whose one copy is outside (decision 380e): until the
     * file outside can be written, or, changed there too, until the owner says which to keep. Sealed as kept files are, and
     * beside it what it came with, so taking it is what taking it at once would have been.
     */
    File holding(){File room=new File(where.getFilesDir(),"holding");if(!room.isDirectory())room.mkdirs();return room;}
    File holdingFor(String id){return new File(holding(),id);}
    private File holdingWhat(String id){return new File(holding(),id+".json");}

    /** The waiting version's own bytes, opened and unpacked. */
    byte[] waitingBytes(String id) throws java.io.IOException {
        File waits=holdingFor(id);
        return Shrink.plain(opened(waits,waits.length()));
    }

    /** The waiting version written over the file outside: now taken as it would have been on arriving, and let go here. */
    void waitingWritten(String id,long bytes) {
        File what=holdingWhat(id);
        try {
            JSONObject came=new JSONObject(new String(java.nio.file.Files.readAllBytes(what.toPath()),java.nio.charset.StandardCharsets.UTF_8));
            SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
            try {
                versionTaken(db,id,bytes,came.optString("kind"),came.optLong("replaces"),came.optString("manifest"),came.optString("origin"));
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
        } catch(Exception unread) {
            // What it came with is not to be read: still a new version, which goes up again from here.
            changedOutside(id,bytes);
        }
        dropWaiting(id);
    }

    /** The waiting version let go: the owner kept the file outside, or it is written. */
    void dropWaiting(String id){holdingFor(id).delete();holdingWhat(id).delete();}

    /**
     * Where a backup is unpacked, which is never the shed itself. A backup carries the ids it was written
     * with, and importing one into the pad it came from would otherwise land on the files already here —
     * which, since an import makes copies, would then be carried off under the copy's new name.
     */
    File landing() { File room=new File(where.getFilesDir(),"incoming"); if(!room.isDirectory())room.mkdirs(); return room; }
    File landingFor(String id) { return new File(landing(),id); }

    /** A row for a file about to be copied in. The bytes are written to {@link #fileFor} under this id. */
    Held opening(Branch.Kind held,String what,String name,String kind,long bytes) {
        return new Held(UUID.randomUUID().toString(),what,Attachment.named(name),Attachment.kind(kind),
            Math.max(0,bytes),System.currentTimeMillis(),held);
    }

    /** The row, once the bytes are there. Written last, so a half-copied file is never a file of the note. */
    void keep(Held file){keep(getWritableDatabase(),file);}

    /** The same, inside a transaction somebody else opened. */
    void keep(SQLiteDatabase db,Held file){keep(db,file,true);}

    /**
     * @param changed whether a collection it is kept with has changed by it, and is owed to whoever has it: not for a file
     *                fetched because another device's list named it, which that device and everybody it told have already
     */
    private void keep(SQLiteDatabase db,Held file,boolean changed) {
        ContentValues values=new ContentValues();
        values.put("id",file.id);values.put("note",file.note);values.put("name",file.name);
        values.put("kind",file.kind);values.put("bytes",file.bytes);values.put("added",file.added);
        values.put("held",heldAs(file.held));
        values.put("place",-file.added);
        // The row is replaced whole: when it came to where it is stays, unless this moves it (decision 336).
        try(Cursor c=db.query("files",new String[]{"arrived","note"},"id=?",new String[]{file.id},null,null,null,"1")) {
            if(c.moveToFirst()&&file.note.equals(c.getString(1)))values.put("arrived",c.getLong(0));
        }
        db.insertWithOnConflict("files",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        if(changed&&shelf(file.held))touched(db,file.note);
        // Added here to a note: under the tab open on its page, however it came (the paperclip, a drop, a paste, the camera, a
        // recording, Explorer), every one of which comes through here (decision 299). Never one fetched, whose tab its list says;
        // and a file kept again keeps the tab it had.
        String[] open=tabOpen;
        if(changed&&file.held==Branch.Kind.PAGE&&open!=null&&open[0].equals(file.note)&&!open[1].isEmpty())
            db.execSQL("INSERT OR IGNORE INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{file.id,open[1],Math.max(1L,file.added)});
    }

    // ---- the tab of its note each file is under (TabFiles; the owner, 2026-10-30; decision 299) ----------------------------

    /**
     * The note open on this device's page, and the tab open on it as {@link TabFiles#key} keeps it, set by the app whenever
     * either changes: what a file added to that note is put under. Left as it was when the note is closed, so a file dropped on
     * its icon later goes under the tab it was last open on.
     */
    private volatile String[] tabOpen;
    void tabOpen(String note,String tab){tabOpen=note==null?null:new String[]{note,tab==null?"":tab};}

    /** The tab each of a note's files is under, by the file's id; a file with none is under the first tab. */
    Map<String,String> tabsOf(String note) {
        Map<String,String> found=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t.id,t.tab FROM filetab t JOIN files f ON f.id=t.id WHERE f.note=?",new String[]{note})) {
            while(c.moveToNext())found.put(c.getString(0),c.getString(1));
        }
        return found;
    }

    /**
     * A note copied into a folder, or onto Home (the owner, 2026-12-04: "Copy, then paste into another folder or note in
     * Mininotes"; decision 366): a new note of its own with the same title, words and colour, and a copy of each file kept
     * with it, under the tab it was under, so a picture in its words is still there. Nothing else of it goes with the copy:
     * who it is shared with, its versions and its stamps are the first note's. A file of it not yet fetched here is left out.
     *
     * @return the new note's id, or null where the note is no longer here
     */
    String copyNote(String id,String book) throws java.io.IOException {
        Note from=get(id);
        if(from==null||from.deleted)return null;
        Note copy=new Note();
        copy.title=from.title;copy.body=from.body;copy.colour=from.colour;copy.book=home(book)?Things.HOME:book;
        save(copy);
        Map<String,String> tabs=tabsOf(id);
        for(Held one:notAway(filesOf(Branch.Kind.PAGE,id))) {
            File bytes=fileFor(one.id);
            if(!bytes.isFile())continue;
            // The bytes as they lie, sealed or packed as they are: the copy is read exactly as the first is.
            Held twin=new Held(UUID.randomUUID().toString(),copy.id,one.name,one.kind,one.bytes,System.currentTimeMillis());
            java.nio.file.Files.copy(bytes.toPath(),fileFor(twin.id).toPath());
            keep(twin);
            String tab=tabs.get(one.id);
            if(tab!=null&&!tab.isEmpty())tabFile(twin.id,tab);
        }
        return copy.id;
    }

    /**
     * Copy to…: a file copied into a folder, or onto Home (decision 379: "Copy to… takes a note or file out to anywhere else
     * in Mininotes, where it is an ordinary copy"): a new file of its own with the same name and bytes, read wherever its one
     * copy is (outside included). Into a folder kept outside, the next look writes it out there as anything new is.
     *
     * @return the new file's id, or null where the file is no longer here
     */
    String copyFile(String id,String folder) throws java.io.IOException {
        Held from=file(id);
        if(from==null)return null;
        byte[] bytes=bytesOf(from);
        Held made=addFileExact(home(folder)?Things.HOME:folder,from.name,from.kind,new java.io.ByteArrayInputStream(bytes));
        return made==null?null:made.id;
    }

    /**
     * Copy to…: a folder copied into another, or onto Home, with everything in it, however deep: its notes as copyNote copies
     * one, its files as copyFile does, its folders the same way. What is in the bin or the archive stays behind. Never into
     * itself or anything inside it.
     *
     * @return the new folder's id, or null where the folder is no longer here
     */
    String copyFolder(String id,String into) throws java.io.IOException {
        String name=nameOf(id,true);
        if(name.isEmpty())return null;
        String target=home(into)?Things.HOME:into;
        for(String at=target;!home(at)&&!at.isEmpty();at=collectionOfBook(at))
            if(at.equals(id))throw new IllegalArgumentException("A folder cannot go inside itself, or inside anything it holds.");
        return copyFolderIn(id,name,target,0);
    }
    private String copyFolderIn(String id,String name,String into,int depth) throws java.io.IOException {
        Shelf made=addCollectionIn(into,name);
        if(depth>Things.DEEPEST)return made.id;
        List<String> notes=new ArrayList<>(),folders=new ArrayList<>();List<String> names=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM notes WHERE book=? AND deleted=0 AND archived=0 AND accepted=1 ORDER BY place",new String[]{id})) {
            while(c.moveToNext())notes.add(c.getString(0));
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name FROM things WHERE parent=? AND binned=0 AND archived=0 AND accepted=1 ORDER BY ordinal",new String[]{id})) {
            while(c.moveToNext()){folders.add(c.getString(0));names.add(c.getString(1));}
        }
        for(String note:notes)copyNote(note,made.id);
        for(Held one:notAway(filesOf(Branch.Kind.COLLECTION,id)))
            // A file not fetched here yet, or whose folder outside is not connected, is left out rather than stop the rest.
            try{copyFile(one.id,made.id);}catch(java.io.IOException notHere){android.util.Log.i("Mininotes/Store","a file left out of a copy: "+notHere.getMessage());}
        for(int at=0;at<folders.size();at++)copyFolderIn(folders.get(at),names.get(at),made.id,depth+1);
        return made.id;
    }

    /** One file's tab, empty for the first tab. */
    String tabOf(String id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT tab FROM filetab WHERE id=?",new String[]{id})){return c.moveToFirst()?c.getString(0):"";}
    }

    /** A file put under another tab here (Move to tab…): decided now, so it is what its note's list says from now on. */
    void tabFile(String id,String tab) {
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{id,tab==null?"":tab,System.currentTimeMillis()});
    }

    /**
     * A note's tabs changed here: each of its files, kept or still waited for, under a tab that is now called something else is
     * put under that name (see {@link TabFiles#carried}), all at once, so one renamed onto another's old name is not taken twice.
     *
     * @return how many files moved, so the note's list goes again only where one did
     */
    int retab(String note,Map<String,String> carried) {
        if(note==null||carried==null||carried.isEmpty())return 0;
        long now=System.currentTimeMillis();int moved=0;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            List<String[]> going=new ArrayList<>();
            try(Cursor c=db.rawQuery("SELECT k.id,COALESCE(t.tab,'') FROM (SELECT id FROM files WHERE note=? AND held='note' UNION "
                    +"SELECT id FROM incoming WHERE note=? AND declined=0) k LEFT JOIN filetab t ON t.id=k.id",new String[]{note,note})) {
                while(c.moveToNext()){String to=carried.get(c.getString(1));if(to!=null)going.add(new String[]{c.getString(0),to});}
            }
            for(String[] one:going){db.execSQL("INSERT OR REPLACE INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{one[0],one[1],now});moved++;}
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return moved;
    }

    /**
     * What kind of thing an id names, as files are kept with it: a collection - any collection, at any depth - or else a
     * note. Home is neither: the files kept on Home are this device's own and go nowhere.
     */
    Branch.Kind keptWith(String id) {
        return id!=null&&!home(id)&&there("things",id)?Branch.Kind.COLLECTION:Branch.Kind.PAGE;
    }

    /** What is kept with this thing, in the order it was added, newest first. */
    List<Held> filesOf(Branch.Kind kind,String id) {
        List<Held> found=new ArrayList<>();
        // Not one its owner deleted for everybody, kept only until everybody has heard (see Sleeve).
        try(Cursor c=getReadableDatabase().query("files",FILE_ROW,"note=? AND gone=0 AND "+heldIs(kind),
                new String[]{id},null,null,"place ASC, added DESC")) {
            while(c.moveToNext())found.add(held(c));
        }
        return found;
    }

    /**
     * Everything one thing can reach: what is kept with it, and then what each collection it sits inside keeps,
     * however far up. A map put on a collection is meant for every note in it, so it is offered in all of them
     * rather than only where it was left. Nearest first, so what was put here is the first thing on the strip.
     */
    /**
     * Of these files, those not put away on this device: what a note's strip shows, and counts. A note's file put in the bin
     * is still the note's, and travels as it did, until the bin is emptied (the owner, 2026-10-18: "when deleted they should
     * go in the bin"; decision 193).
     */
    /**
     * The place a file kept with a folder or on Home is shown in, for browsing its pictures (decisions 365 and 373): its
     * folder's id; {@link #TEMP} for one on Home that is temporary, since Temp is where it is seen; Home otherwise.
     */
    String shownWhere(Held held) {
        if(!home(held.note))return held.note;
        return untilOf(Branch.Kind.FILE,held.id)>0?TEMP:Things.HOME;
    }
    /** What such a place lists, in the order it shows it: a folder's own things, Temp's, or Home's. */
    List<Branch> shownIn(String place,long now) {
        if(TEMP.equals(place))return inOrder(TEMP,asDrawn(temporaryShown(now)));
        if(home(place))return contents(Things.HOME);
        return inOrder(place,contents(place));
    }
    /** The pictures among a place's lines, in its order: what one of them opened is browsed among. */
    List<Held> picturesShownIn(String place,long now) {
        List<Held> out=new ArrayList<>();
        for(Branch one:shownIn(place,now)) {
            if(one.kind!=Branch.Kind.FILE)continue;
            Held held=file(one.id);
            if(held!=null&&Album.picture(held.name,held.kind))out.add(held);
        }
        return out;
    }

    List<Held> notAway(List<Held> files) {
        Set<String> away=new HashSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM files WHERE away>0",null)){while(c.moveToNext())away.add(c.getString(0));}
        if(away.isEmpty())return files;
        List<Held> out=new ArrayList<>();for(Held one:files)if(!away.contains(one.id))out.add(one);
        return out;
    }

    List<Held> filesReaching(Branch.Kind kind,String id) {
        // The library is not a thing anything is kept with, so it reaches only what is kept with it.
        List<Held> found=new ArrayList<>();
        gather(found,Branch.Kind.PAGE==kind?Branch.Kind.PAGE:kind,id);
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return found;
        List<String> up=above(id);
        for(int at=up.size()-1;at>=0;at--)gather(found,Branch.Kind.COLLECTION,up.get(at));
        return found;
    }

    private void gather(List<Held> into,Branch.Kind kind,String id) {
        if(id==null||id.isEmpty())return;
        into.addAll(filesOf(kind,id));
    }

    /** One file, by its id, or null. The provider that lends a file to another app asks this. */
    Held file(String id) {
        try(Cursor c=getReadableDatabase().query("files",FILE_ROW,"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?held(c):null;
        }
    }

    /** Everything the pad is holding in files, so it can say so before it fills the phone. */
    long weight() {
        // A received file on Home is counted once: as a file there, not again as the sending it came in.
        // Nor a file whose one copy is outside, in a folder kept there (decision 380e): it takes no room here.
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COALESCE(SUM(bytes),0)+(SELECT COALESCE(SUM(bytes),0) FROM transferred WHERE here=1 AND moved=0) FROM files"
                +" WHERE id NOT IN (SELECT id FROM ondisk WHERE kind='file' AND under<>'' AND lost NOT IN ('out','off','bin'))",null)) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    /**
     * The row goes, then the bytes. A file nobody has a row for is swept up next time.
     *
     * <p>A file that has been anywhere - that came from another device, or went to one - leaves a line saying
     * it was taken out here. Otherwise the next list that still names it, from a device that has not heard or
     * from one whose list set off before this, would fetch it straight back.
     */
    void drop(String id) {
        Held file=file(id);
        // Shared on its own (decision 92): its owner deleting it for good deletes it for everybody, so it is kept, hidden,
        // until everybody has heard; anybody else deleting it leaves it, and everybody is told so (see leavings).
        boolean alone=false;
        if(file!=null&&!looseAudience(id).isEmpty()) {
            // Its owner on any of the owner's devices, which have it as the owner's own (decision 93).
            if(owns(Sharing.Scope.FILE,id)){goneForEverybody(id);return;}
            letGoFile(id,everybodyIn(Branch.Kind.FILE,id),System.currentTimeMillis());
            alone=true;
        }
        String origin=file==null?"":originOf(id);
        boolean went=false;
        try(Cursor c=getReadableDatabase().query("published",new String[]{"id"},"id=?",new String[]{id},null,null,null,"1")){went=c.moveToFirst();}
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.delete("files","id=?",new String[]{id});
            db.delete("reached","id=?",new String[]{id});
            db.delete("filetab","id=?",new String[]{id});
            if(file!=null&&shelf(file.held))touched(db,file.note);
            // Kept with a note, or with a collection (whose files travel as a note's do), but not on Home, whose go nowhere; or
            // one that came on its own, so a sleeve that set off before they heard does not bring it back.
            if(file!=null&&(!home(file.note)||alone)&&(went||!origin.isEmpty())) {
                ContentValues v=new ContentValues();
                v.put("id",id);v.put("note",file.note);v.put("origin",origin);v.put("name",file.name);v.put("kind",file.kind);
                v.put("bytes",file.bytes);v.put("manifest","");v.put("declined",1);v.put("alone",alone?1:0);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        sweep();
    }

    // ---- the files kept with a shared note, going with it: see Enclosure ------------------------------------

    /**
     * The key a kept file is sealed with, while the notebook has a lock. The phone's is the notebook's own; the
     * PC keeps its key in its window's context and says so here when it opens.
     */
    static volatile java.util.function.Supplier<byte[]> fileKey=NoteStore::key;

    /** Which device a file came from, by the address it is filed under here; empty for one added here. */
    String originOf(String id) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"origin"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";
        }
    }

    /** Where a file has gone up, or empty where it has not. */
    String manifestOf(String id) {
        try(Cursor c=getReadableDatabase().query("published",new String[]{"manifest"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    /**
     * Where a file is, as one device is told it (decision 96): where it went up, or, while it is offered only at this
     * device's door and not up yet, that door to a device heard on this network and nothing to anybody else, as before it
     * went anywhere. Null for the device: everybody, as a list said to no one in particular.
     */
    String manifestFor(String id,String address) {
        String manifest="";long at=-1;
        try(Cursor c=getReadableDatabase().query("published",new String[]{"manifest","at"},"id=?",new String[]{id},null,null,null,"1")) {
            if(c.moveToFirst()){manifest=c.getString(0);at=c.getLong(1);}
        }
        if(!Routes.doorOnly(manifest,at))return manifest;
        return Routes.manifestFor(manifest,at,address!=null&&Routes.near(address(address)));
    }

    /** Whether a file is offered only at this device's door, to devices on this network, and not up anywhere yet (decision 96). */
    boolean atDoorOnly(String id) {
        try(Cursor c=getReadableDatabase().query("published",new String[]{"manifest","at"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&Routes.doorOnly(c.getString(0),c.getLong(1));
        }
    }

    /**
     * The files a note keeps, as its list goes out: each named, and each that has gone up saying where. Only
     * what is kept with the note itself - a file on a collection around it goes with that collection, in its carton.
     * The same for a collection, by its id: what is kept with it, as its carton lists it. Nothing for Home.
     */
    List<Enclosure.Listed> enclosed(String note){return enclosed(note,null);}

    /** The same, as it goes to one device: a file offered only at this device's door says so only to one on this network. */
    List<Enclosure.Listed> enclosed(String note,String address) {
        List<Enclosure.Listed> all=new ArrayList<>();
        if(home(note))return all;
        // One in the bin here is listed as taken out, so it is taken out of the note everywhere (the owner, 2026-10-18:
        // "I deleted them all from desktop and added 2 new, on the Pro all of them stayed"; decision 206). A size of nothing
        // and no place to fetch it from: a build before this one names it and does nothing with it.
        Set<String> binned=ids(getReadableDatabase(),"SELECT id FROM files WHERE note=? AND away=2",note);
        // And the tab each is under, where one was decided (decision 299): said behind its own mark (see Parcel.tabs).
        Map<String,Object[]> tabs=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t.id,t.tab,t.at FROM filetab t JOIN files f ON f.id=t.id WHERE f.note=?",new String[]{note})) {
            while(c.moveToNext())tabs.put(c.getString(0),new Object[]{c.getString(1),c.getLong(2)});
        }
        for(Held file:filesOf(keptWith(note),note)) {
            Enclosure.Listed one=binned.contains(file.id)?new Enclosure.Listed(file.id,file.name,file.kind,0,Enclosure.TAKEN_OUT)
                :new Enclosure.Listed(file.id,file.name,file.kind,file.bytes,Enclosure.travels(file.bytes)?manifestFor(file.id,address):"");
            Object[] tab=tabs.get(file.id);
            all.add(tab==null?one:one.under((String)tab[0],(Long)tab[1]));
        }
        return all;
    }

    /**
     * Told when a note's file goes into the bin here or comes back out, with the note or collection it is kept with, so its
     * list goes to whoever has it now (decision 206). Set by the app; on the disk thread.
     */
    volatile java.util.function.Consumer<String> filesOut;

    /**
     * A list of a note's files from one device, taken in. Only the newest list from each device counts; an
     * older one arriving late is left as it came.
     *
     * <p>The same for a collection's files, by the collection's id here, from the list its carton carries: "exactly as a
     * note's are, with the collection id where the note id goes" (docs/HOME.md). What is fetched is kept with the
     * collection. Never for Home, whose files are this device's own.
     *
     * @return whether anything is now waiting to be fetched
     */
    boolean listed(String note,String from,long asOf,List<Enclosure.Listed> files) {
        if(files==null||note==null||from==null||home(note))return false;
        boolean fetch;List<String> drop=new ArrayList<>();
        String keptAs=heldIs(keptWith(note));
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            try(Cursor c=db.query("listed",new String[]{"at"},"note=? AND origin=?",new String[]{note,from},null,null,null,"1")) {
                if(c.moveToFirst()&&c.getLong(0)>asOf){db.setTransactionSuccessful();return false;}
            }
            ContentValues seen=new ContentValues();seen.put("note",note);seen.put("origin",from);seen.put("at",asOf);
            db.insertWithOnConflict("listed",null,seen,SQLiteDatabase.CONFLICT_REPLACE);
            // Put back by the device that took it out: no longer let go here, so it is fetched again (decision 206).
            for(Enclosure.Listed one:files)if(!one.takenOut())db.delete("incoming","id=? AND origin=? AND declined=1 AND taken=1",new String[]{one.id,from});
            Set<String> fromThem=ids(db,"SELECT id FROM files WHERE note=? AND "+keptAs+" AND origin=?",note,from);
            Set<String> waiting=ids(db,"SELECT id FROM incoming WHERE note=? AND origin=? AND declined=0",note,from);
            Set<String> here=new HashSet<>(), declined=new HashSet<>();
            for(Enclosure.Listed one:files) {
                here.addAll(ids(db,"SELECT id FROM files WHERE id=?",one.id));
                declined.addAll(ids(db,"SELECT id FROM incoming WHERE id=? AND (declined=1 OR origin<>?)",one.id,from));
            }
            // The tab each is under at their end, where they said one and decided it later than this device last did (decision
            // 299): kept by the file's id, so one still to be fetched has it when it comes. A list from a build before tabs had
            // files says none, and changes none.
            for(Enclosure.Listed one:files) {
                if(one.tab==null||one.tabAt<=0||!Enclosure.plainId(one.id)||one.takenOut())continue;
                long had=0;
                try(Cursor c=db.rawQuery("SELECT at FROM filetab WHERE id=?",new String[]{one.id})){if(c.moveToFirst())had=c.getLong(0);}
                if(one.tabAt>had)db.execSQL("INSERT OR REPLACE INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{one.id,one.tab,one.tabAt});
            }
            Enclosure.Plan plan=Enclosure.plan(files,fromThem,here,waiting,declined);
            for(Enclosure.Listed one:plan.fetch) {
                ContentValues v=new ContentValues();
                v.put("id",one.id);v.put("note",note);v.put("origin",from);v.put("name",Attachment.named(one.name));
                v.put("kind",Attachment.kind(one.kind));v.put("bytes",one.bytes);v.put("manifest",one.manifest);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_IGNORE);
            }
            for(Enclosure.Listed one:plan.refresh)
                db.execSQL("UPDATE incoming SET manifest=?,tried=0,tries=0 WHERE id=? AND manifest<>?",new Object[]{one.manifest,one.id,one.manifest});
            for(String id:plan.drop) {
                // Shared with this device on its own as well (decision 92): it stays, on Home, as that sharing has it.
                if(!ids(db,"SELECT target FROM standing WHERE scope='FILE' AND target=? AND level>0",id).isEmpty()) {
                    db.execSQL("UPDATE files SET note=?,held='collection',theirs=1,cell=? WHERE id=?",new Object[]{Things.HOME,Layout.NONE,id});
                    continue;
                }
                db.delete("files","id=?",new String[]{id});db.delete("reached","id=?",new String[]{id});
            }
            for(String id:plan.forget)db.delete("incoming","id=? AND declined=0",new String[]{id});
            // Taken out of the note at their end: taken out here too, wherever it came from, and let go, so another device
            // still listing it does not bring it back; only theirs putting it back does (decision 206). One in this device's
            // own bin stays there, and one shared with this device on its own as well stays, as a dropped one does.
            for(String id:plan.takeOut) {
                if(!ids(db,"SELECT target FROM standing WHERE scope='FILE' AND target=? AND level>0",id).isEmpty())continue;
                Held was=null;
                try(Cursor c=db.query("files",FILE_ROW,"id=? AND note=?",new String[]{id,note},null,null,null,"1")){if(c.moveToFirst())was=held(c);}
                if(!ids(db,"SELECT id FROM files WHERE id=? AND away=2",id).isEmpty())continue;
                // One copy in a folder kept outside here, taken out by another device of the owner's: its bin and Put back go on
                // the mirrors card instead, newest word winning, so its bytes go into this device's bin before the file outside
                // goes, and a put back anywhere writes it again everywhere (the owner, 2026-12-22, answer a). Never let go here.
                if(mirroredFile(db,id)&&mineDevice(from,""))continue;
                db.delete("files","id=?",new String[]{id});db.delete("reached","id=?",new String[]{id});
                ContentValues v=new ContentValues();
                v.put("id",id);v.put("note",note);v.put("origin",from);v.put("name",was==null?"":was.name);v.put("kind",was==null?"":was.kind);
                v.put("bytes",was==null?0:was.bytes);v.put("manifest","");v.put("declined",1);v.put("alone",0);v.put("taken",1);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                drop.add(id);
            }
            // A list names only what the note keeps at the sender's end, so whoever sent it has every file on it. Taken
            // from the list as well as from their word: a device never says it has a file it added itself, and between
            // three devices the other two can have it from the one in the middle - the Pro showed the phone's own file
            // as still going to the phone for ever. And a file waited for here can then be had from their door, where
            // the device it is waited from is out of reach or locked: see Post.fromTheirDoor.
            long now=System.currentTimeMillis();boolean newDoor=false;
            for(Enclosure.Listed one:files) {
                if(!Enclosure.plainId(one.id)||one.takenOut())continue;
                boolean kept=!ids(db,"SELECT id FROM files WHERE id=? AND note=?",one.id,note).isEmpty();
                boolean waited=!kept&&!ids(db,"SELECT id FROM incoming WHERE id=? AND note=? AND declined=0",one.id,note).isEmpty();
                if(!kept&&!waited)continue;
                // Somewhere new to fetch it from is tried at once, not after the hour a door out of reach has come to.
                if(waited&&ids(db,"SELECT id FROM reached WHERE id=? AND address=? AND has=1",one.id,from).isEmpty()) {
                    db.execSQL("UPDATE incoming SET tried=0,tries=0 WHERE id=?",new Object[]{one.id});
                    newDoor=true;
                }
                db.execSQL("INSERT OR REPLACE INTO reached(id,address,has,at,tells) VALUES(?,?,1,?,0)",new Object[]{one.id,from,now});
            }
            fetch=!plan.fetch.isEmpty()||!plan.refresh.isEmpty()||newDoor;drop.addAll(plan.drop);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        if(!drop.isEmpty())sweep();
        return fetch;
    }

    /** Whether a file's one copy is in a folder kept outside on this device: its row points at the file there. */
    private static boolean mirroredFile(SQLiteDatabase db,String id) {
        return !ids(db,"SELECT id FROM ondisk WHERE id=? AND kind='file' AND under<>''",id).isEmpty();
    }

    private static Set<String> ids(SQLiteDatabase db,String sql,String... args) {
        Set<String> found=new HashSet<>();
        try(Cursor c=db.rawQuery(sql,args)){while(c.moveToNext())found.add(c.getString(0));}
        return found;
    }

    /** A file kept with a note, as it goes up: the row, and what was said about it going up before. */
    static final class Going {
        final Held file; final String manifest; final boolean again;
        Going(Held file,String manifest,boolean again){this.file=file;this.manifest=manifest;this.again=again;}
    }

    /**
     * The files kept with shared notes that are to go up now: never gone up, or asked for again by somebody
     * who could not get them. Only a note this device may write, since what a reader sends is refused. And the
     * files kept with a shared collection, the same way: see {@link #goesWith}.
     */
    List<Going> toPublish(long now) {
        List<Going> due=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT f.id,f.note,f.name,f.kind,f.bytes,f.added,"
                +"COALESCE(p.manifest,''),COALESCE(p.at,-1),COALESCE(p.tried,0),COALESCE(p.tries,0),f.held FROM files f "
                +"LEFT JOIN published p ON p.id=f.id WHERE (f.held='note' OR (f."+heldIs(Branch.Kind.COLLECTION)+" AND (f.note<>? "
                +"OR f.id IN (SELECT target FROM shares WHERE scope='FILE' AND level>0)))) "
                +"AND f.gone=0 AND f.bytes>0 AND f.bytes<=? AND (p.id IS NULL OR p.manifest='' OR p.at=0)",
                new String[]{Things.HOME,String.valueOf(Enclosure.MOST)})) {
            while(c.moveToNext()) {
                if(!Enclosure.due(c.getLong(8),c.getInt(9),now))continue;
                due.add(new Going(new Held(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),
                    heldFrom(c.getString(10))),c.getString(6),c.getLong(7)==0));
            }
        }
        List<Going> shared=new ArrayList<>();
        for(Going one:due) {
            // Shared on its own, from the device it is whose (decision 92), or a new version from one that may write in it
            // (decision 93): its sleeve says where it went up.
            if(one.file.held!=Branch.Kind.PAGE&&!looseAudience(one.file.id).isEmpty()&&mayChangeFile(one.file.id)){shared.add(one);continue;}
            if(one.file.held!=Branch.Kind.PAGE){if(!goesWith(one.file.note).isEmpty())shared.add(one);continue;}
            if(!everybodyIn(Branch.Kind.PAGE,one.file.note).isEmpty()&&!onlyReads(one.file.note))shared.add(one);
        }
        return shared;
    }

    /**
     * Whoever a collection's own files go to: everybody it reaches, by a rule on it or on anything above it, while it is
     * on the shelves - the same devices its carton goes to (see {@link #cartonsOwed}). Nobody from a device that may only
     * read it, whose list everybody refuses; nobody for Home, whose files are this device's own.
     */
    Set<String> goesWith(String collection) {
        Set<String> none=new HashSet<>();
        if(collection==null||home(collection))return none;
        Tree tree=tree();
        Row row=tree.rows.get(collection);
        if(row==null||row.away)return none;
        List<String> path=tree.above(collection);
        if(!tree.live(path))return none;
        path.add(collection);
        Map<String,Boolean> audience=Sharing.audience(shares(),path);
        if(audience.isEmpty()||row.theirs&&myLevel(Sharing.Scope.THING,collection)==Sharing.Level.READ)return none;
        return new java.util.LinkedHashSet<>(audience.keySet());
    }

    /** Gone up: where, from now. Whoever was told of it before is told again, since it is somewhere new. */
    void published(String id,String manifest){published(id,manifest,System.currentTimeMillis());}

    /**
     * Offered at this device's door before it goes up (decision 96): a device heard on this network can fetch it from here
     * now, and its list or sleeve says so to that device alone (see {@link #manifestFor}). Kept as not gone up yet, {@code
     * at} 0, as {@link #upAgain} keeps one asked for again, so the round of file work still sends it up for everybody else
     * and nothing else counts it as up. The manifest names no source: the door is found as any device's is.
     */
    void offeredAtDoor(String id,String manifest) {
        if(!Routes.doorOnly(manifest,0))throw new IllegalArgumentException("Not a manifest for this device's door alone.");
        published(id,manifest,0);
    }

    private void published(String id,String manifest,long at) {
        long now=System.currentTimeMillis();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();v.put("id",id);v.put("manifest",manifest);v.put("at",at);v.put("tried",now);v.put("tries",0);
            db.insertWithOnConflict("published",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            db.execSQL("UPDATE reached SET tells=0,at=0 WHERE id=? AND has=0",new Object[]{id});
            // Somewhere new, which a file shared on its own says in its sleeve: owed again to whoever has it (see Sleeve). And
            // where this device changed it itself, part of that change, which a writer owes everybody (decision 93).
            db.execSQL("UPDATE files SET revision=revision+1,changed=CASE WHEN changed>0 THEN revision+1 ELSE 0 END WHERE id=?",new Object[]{id});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Could not go up this time. What it was said to be before, if anything, stands until it can. */
    void publishFailed(String id) {
        long now=System.currentTimeMillis();
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO published(id,manifest,at,tried,tries) VALUES(?,'',?,?,0)",new Object[]{id,now,now});
        getWritableDatabase().execSQL("UPDATE published SET tried=?,tries=tries+1 WHERE id=?",new Object[]{now,id});
    }

    /**
     * Somebody cannot get a file from where this device said it was: it goes up again - unless it went up
     * so lately that the relays can hardly have let it go, when the fault is more likely theirs.
     *
     * @return whether it is to go up again
     */
    boolean upAgain(String id) {
        try(Cursor c=getReadableDatabase().query("published",new String[]{"at","manifest"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst()||c.getString(1).isEmpty()||c.getLong(0)==0)return false;
            if(System.currentTimeMillis()-c.getLong(0)<Enclosure.FRESH&&System.currentTimeMillis()>=c.getLong(0))return false;
        }
        getWritableDatabase().execSQL("UPDATE published SET at=0,tried=0,tries=0 WHERE id=?",new Object[]{id});
        return true;
    }

    /** What went up for files no longer kept here, by id: its pieces can go too. */
    Map<String,String> publishedOrphans() {
        Map<String,String> gone=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,manifest FROM published WHERE id NOT IN (SELECT id FROM files)",null)) {
            while(c.moveToNext())gone.put(c.getString(0),c.getString(1));
        }
        return gone;
    }
    void forgetPublished(String id){getWritableDatabase().delete("published","id=?",new String[]{id});}

    /** One file somebody listed, waiting to be fetched. */
    static final class Incoming {
        final String id,note,origin,name,kind,manifest; final long bytes,tried; final int tries;
        Incoming(String id,String note,String origin,String name,String kind,long bytes,String manifest,long tried,int tries) {
            this.id=id;this.note=note;this.origin=origin;this.name=name;this.kind=kind;this.bytes=bytes;
            this.manifest=manifest;this.tried=tried;this.tries=tries;
        }
    }

    /** Whether what a file is kept with, or waited for, is here: a note, or a collection. */
    private boolean keeps(String thing){return thing!=null&&!home(thing)&&(there("notes",thing)||there("things",thing));}

    /**
     * What is waiting to be fetched and whose turn it is. Anything for a note or a collection no longer here is let go; a
     * file that comes on its own is kept on Home (decision 92), which is always here.
     */
    List<Incoming> toFetch(long now) {
        List<Incoming> due=new ArrayList<>();List<String> orphaned=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("incoming",new String[]{"id","note","origin","name","kind","bytes","manifest","tried","tries","alone"},
                "declined=0",null,null,null,"tried ASC")) {
            while(c.moveToNext()) {
                Incoming one=new Incoming(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),
                    c.getLong(5),c.getString(6),c.getLong(7),c.getInt(8));
                if(c.getInt(9)!=1&&!keeps(one.note)){orphaned.add(one.id);continue;}
                if(Enclosure.fetchDue(one.tried,one.tries,now))due.add(one);
            }
        }
        for(String id:orphaned)getWritableDatabase().delete("incoming","id=? AND declined=0",new String[]{id});
        return due;
    }

    /** Not fetched this time. @return how many times it has not been */
    int fetchFailed(String id) {
        getWritableDatabase().execSQL("UPDATE incoming SET tried=?,tries=tries+1 WHERE id=?",new Object[]{System.currentTimeMillis(),id});
        try(Cursor c=getReadableDatabase().query("incoming",new String[]{"tries"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /**
     * A fetched file, kept with its note the way any file is: sealed on the way in while the notebook has a
     * lock, the row written last, and marked as having come from the device that listed it - so only that
     * device's list can take it out again. Where it is from, it can be passed on from: what it went up as is
     * kept with it. One a collection's list named is kept with that collection, and the collection is not owed
     * anybody for it: whoever listed it has it, and so has everybody that list went to.
     *
     * @return false where it is no longer wanted - taken out here, or the note gone - and nothing is kept
     */
    boolean fileArrived(Incoming one,byte[] plain) throws java.io.IOException {
        if(!Enclosure.plainId(one.id))return false;
        if(weight()+plain.length>Attachment.PLENTY)throw new java.io.IOException("Remove some big files to make room: this pad has no room for more.");
        File kept=fileFor(one.id), part=new File(shed(),one.id+".part");
        byte[] key=fileKey.get();
        // Packed where that saves room (decision 112), as everything kept here is; never shrunk, since it is the same file
        // as every other device's, and its row says its own size.
        byte[] stored=Shrink.packed(plain);if(stored==null)stored=plain;
        try(java.io.OutputStream out=new java.io.BufferedOutputStream(new java.io.FileOutputStream(part))) {
            if(key!=null)Sealed.seal(key,new java.io.ByteArrayInputStream(stored),out);else out.write(stored);
        } catch(java.io.IOException e){part.delete();throw e;}
        boolean wanted=false,alone=false,placed=false,done=false;
        // One that came on its own is shown where Settings says (decision 92): found, or made, before the writing. Unless it
        // is a new version of one here (decision 93), which takes its place.
        String shown=null;long replaces=0;
        // Never one that is this owner's own, nor one in Temp, which shows in Temp (decision 300): every Temp picture from the
        // owner's phone was shown in Shared with me as well, a duplicate there. Whose it is, not which device brought it: one of
        // somebody else's, passed on by a device of mine, is still shared with me.
        try(Cursor c=getReadableDatabase().query("incoming",new String[]{"alone","replaces","origin","until","owner"},"id=? AND declined=0",new String[]{one.id},null,null,null,"1")){if(c.moveToFirst()&&c.getInt(0)==1){replaces=c.getLong(1);
            String whose=!c.isNull(4)&&!c.getString(4).isEmpty()?c.getString(4):c.isNull(2)?"":c.getString(2);
            if(replaces==0&&!mineDevice(whose,"")&&c.getLong(3)<=0)shown=sharedWithMe();}}
        if(replaces>0)return versionArrived(one,part,replaces,plain.length);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            String owner="";long until=0;int accepted=1;
            try(Cursor c=db.query("incoming",new String[]{"alone","owner","until","accepted"},"id=? AND declined=0",new String[]{one.id},null,null,null,"1")){wanted=c.moveToFirst();alone=wanted&&c.getInt(0)==1;if(wanted){owner=c.getString(1);until=c.getLong(2);accepted=c.getInt(3);}}
            if(wanted&&(file(one.id)!=null||!alone&&!keeps(one.note)))wanted=false;
            if(wanted) {
                // Bytes with no row are what an earlier try left when its writing failed: never this file kept, so they go, or
                // every later try would stop here and the file never come (the owner, 2026-10-11).
                if(kept.exists()&&file(one.id)==null&&!kept.delete())throw new java.io.IOException("An earlier try could not be cleared.");
                if(kept.exists()||!part.renameTo(kept))throw new java.io.IOException("The file could not be put in place.");
                placed=true;
                keep(db,new Held(one.id,alone?Things.HOME:one.note,Attachment.named(one.name),Attachment.kind(one.kind),plain.length,System.currentTimeMillis(),
                    alone?Branch.Kind.COLLECTION:keptWith(one.note)),false);
                // From whose it is, where its sleeve named somebody other than the device it came from (decision 93).
                ContentValues from=new ContentValues();from.put("origin",alone&&owner!=null&&!owner.isEmpty()?owner:one.origin);
                // Theirs, at the revision this device and theirs last both had, new until it is opened, and shown where it goes.
                if(alone){from.put("theirs",1);from.put("revision",lastSeen(one.id,one.origin));from.put("fresh",1);from.put("shown",shown==null?"":shown);
                    // Still waiting to be accepted, as it was while it came (decision 109).
                    from.put("accepted",accepted);}
                // Let go on Temp on another of my devices (decision 95): on Temp here too, for the same time, not in Shared with
                // me, since nobody shared it with me; and only in Temp, not on Home, unless Settings says Home too (decision 98).
                if(alone&&until>0){from.put("until",until);from.put("shown",tempOnHome()?"":TEMP);}
                db.update("files",from,"id=?",new String[]{one.id});
                ContentValues up=new ContentValues();up.put("id",one.id);up.put("manifest",one.manifest);up.put("at",System.currentTimeMillis());
                db.insertWithOnConflict("published",null,up,SQLiteDatabase.CONFLICT_REPLACE);
                ContentValues has=new ContentValues();has.put("id",one.id);has.put("address",one.origin);has.put("has",1);has.put("at",System.currentTimeMillis());
                db.insertWithOnConflict("reached",null,has,SQLiteDatabase.CONFLICT_REPLACE);
                db.delete("incoming","id=?",new String[]{one.id});
            }
            db.setTransactionSuccessful();done=true;
        } finally {
            db.endTransaction();
            if(!wanted)part.delete();
            // Put in place and then not written down: taken out again, so the next try starts clean.
            if(placed&&!done)kept.delete();
        }
        return wanted;
    }

    /**
     * A new version of a file here, fetched (decision 93): put in place of the bytes here, sealed as they were, in one step,
     * with when it was made, so the file is never half one version and half another. Not where a newer one came or was made
     * here meanwhile, or the file is no longer here. Where it is kept, what it is called and who has it stay as they were;
     * it is then somewhere new, so it goes on to whoever has it from here.
     *
     * @param part the bytes, sealed as kept, beside where they go
     * @return whether it took the old one's place
     */
    private boolean versionArrived(Incoming one,File part,long replaces,long bytes) throws java.io.IOException {
        boolean wanted=false,held=false;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            try(Cursor c=db.query("files",new String[]{"replaced"},"id=? AND gone=0",new String[]{one.id},null,null,null,"1")){wanted=c.moveToFirst()&&c.getLong(0)<replaces;}
            if(wanted&&bytesAt(one.id).isOutside()) {
                // Its one copy is outside (decision 380e): the version waits in the holding folder, and the mirror writes it
                // over the file outside at its next look, or asks which to keep where that file changed too. Nothing is
                // taken until then, so nothing here says a version whose bytes are not where they are read from.
                waitFor(one,part,replaces);
                wanted=false;held=true;
            } else if(wanted) {
                java.nio.file.Files.move(part.toPath(),fileFor(one.id).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                versionTaken(db,one.id,bytes,one.kind,replaces,one.manifest,one.origin);
            }
            db.delete("incoming","id=? AND declined=0",new String[]{one.id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            if(!wanted)part.delete();
        }
        return wanted||held;
    }

    /** A version taken: what it is now, from where, and that nobody but whoever it came from is known to have it. */
    private void versionTaken(SQLiteDatabase db,String id,long bytes,String kind,long replaces,String manifest,String origin) {
        db.execSQL("UPDATE files SET bytes=?,kind=?,replaced=MAX(?,replaced),revision=revision+1,fresh=1 WHERE id=?",
            new Object[]{bytes,Attachment.kind(kind),replaces,id});
        ContentValues up=new ContentValues();up.put("id",id);up.put("manifest",manifest);up.put("at",System.currentTimeMillis());
        db.insertWithOnConflict("published",null,up,SQLiteDatabase.CONFLICT_REPLACE);
        // Nobody is known to have this version but whoever it came from.
        db.delete("reached","id=?",new String[]{id});
        ContentValues has=new ContentValues();has.put("id",id);has.put("address",origin);has.put("has",1);has.put("at",System.currentTimeMillis());
        db.insertWithOnConflict("reached",null,has,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * A version put in the holding folder, with what it came with; a newer one waiting already is kept, an older one replaced.
     */
    private void waitFor(Incoming one,File part,long replaces) throws java.io.IOException {
        File what=holdingWhat(one.id);
        if(what.isFile())try {
            long waiting=new JSONObject(new String(java.nio.file.Files.readAllBytes(what.toPath()),java.nio.charset.StandardCharsets.UTF_8)).optLong("replaces");
            if(waiting>=replaces){part.delete();return;}
        } catch(JSONException unread){/* replaced by this one */}
        java.nio.file.Files.move(part.toPath(),holdingFor(one.id).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try {
            String came=new JSONObject().put("kind",one.kind==null?"":one.kind).put("replaces",replaces)
                .put("manifest",one.manifest==null?"":one.manifest).put("origin",one.origin==null?"":one.origin).toString();
            java.nio.file.Files.write(what.toPath(),came.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch(JSONException none){throw new java.io.IOException(none);}
    }

    /** What is said where a file may only be read here and somebody tries to change it. */
    static final String FILE_READ_ONLY="That file is read only here. Nothing was changed.";

    /**
     * Whether this device may rename a file or replace it with a new version (decision 93): one of this owner's own, or one
     * kept with a collection here, or one shared with this device on its own at Can write or Admin. Never one somebody
     * shared to be read, as nobody may write in a note shared to be read.
     */
    boolean mayChangeFile(String id) {
        if(file(id)==null)return false;
        if(owns(Sharing.Scope.FILE,id))return true;
        Sharing.Level mine=myLevel(Sharing.Scope.FILE,id);
        return mine!=null&&mine.writes();
    }

    /**
     * A file given a new name by somebody who may (decision 93): when, so the later name stands everywhere, and its revision
     * moved on, so its sleeve goes to whoever has it. Refused for one this device may only read.
     */
    void renameFile(String id,String name) {
        String now=name==null?"":name.trim();
        if(now.isEmpty())throw new IllegalArgumentException("A file needs a name. Nothing was changed.");
        if(!mayChangeFile(id))throw new IllegalStateException(FILE_READ_ONLY);
        Held file=file(id);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            // Always later than the name it replaces, so two renames in one moment are still one after the other.
            db.execSQL("UPDATE files SET name=?,named=MAX(?,named+1),revision=revision+1,changed=revision+1 WHERE id=? AND gone=0",
                new Object[]{Attachment.named(now),System.currentTimeMillis(),id});
            // Kept with a collection, whose list names it: owed again, as anything else changed in it.
            if(file!=null&&shelf(file.held)&&!home(file.note))touched(db,file.note);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * A file replaced with a new version by somebody who may (decision 93): the same file, by the same id, wherever it is
     * kept and whoever has it, with other bytes. Copied in beside the old ones, sealed as every kept file is while the
     * notebook has a lock, and put in their place in one step; then it goes up again, and its sleeve says where, with when
     * it was made, so the later version stands everywhere. Refused for one this device may only read, and for one shared on
     * its own that is too big to travel.
     *
     * @return how big it is now
     */
    long replaceFile(String id,String kind,java.io.InputStream in) throws java.io.IOException{return replaceFile(id,kind,in,false);}

    /**
     * @param exact the bytes kept as they are, never a picture made smaller: a file in a folder kept on disk is the same file
     *              there and here, or the two would never agree again (docs/FILES.md)
     */
    long replaceFile(String id,String kind,java.io.InputStream in,boolean exact) throws java.io.IOException {
        if(!mayChangeFile(id))throw new IllegalStateException(FILE_READ_ONLY);
        Held file=file(id);
        if(file!=null&&bytesAt(id).isOutside())return replaceOutside(file,kind,in);
        File part=new File(shed(),id+".new");
        long size=copyIn(in,part);
        // A new version is added as any file is (decision 112): a picture made smaller, anything else packed. A picture whose
        // kind changed is named for what it is now, as a rename names it, so the later name stands everywhere.
        String renamed=null;
        if(file!=null&&!exact) {
            Held made=settle(new Held(id,file.note,file.name,Attachment.kind(kind),size,file.added,file.held),part);
            size=made.bytes;kind=made.kind;if(!made.name.equals(file.name))renamed=made.name;
        }
        if(!looseAudience(id).isEmpty()&&!Enclosure.travels(size)){part.delete();throw new IllegalArgumentException("Send it straight to a device instead: that file is too big to share. Nothing was changed.");}
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            if(file(id)==null)throw new IllegalStateException("That file is not here any more.");
            java.nio.file.Files.move(part.toPath(),fileFor(id).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            db.execSQL("UPDATE files SET bytes=?,kind=?,replaced=MAX(?,replaced+1),revision=revision+1,changed=revision+1 WHERE id=?",
                new Object[]{size,Attachment.kind(kind),System.currentTimeMillis(),id});
            if(renamed!=null)db.execSQL("UPDATE files SET name=?,named=MAX(?,named+1) WHERE id=?",new Object[]{renamed,System.currentTimeMillis(),id});
            // To go up again: where the old one went is not where this one is, and nobody has this one yet.
            db.delete("published","id=?",new String[]{id});
            db.delete("reached","id=?",new String[]{id});
            if(file!=null&&shelf(file.held)&&!home(file.note))touched(db,file.note);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();part.delete();}
        return size;
    }

    /**
     * A new version of a file whose one copy is outside (decision 380e): written over that file, exact, never kept here too,
     * then the row moves on as replaceFile moves it. Refused, in plain words, where the file outside cannot be reached.
     */
    private long replaceOutside(Held file,String kind,java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream all=new java.io.ByteArrayOutputStream();
        byte[] piece=new byte[65536];int n;
        while((n=in.read(piece))!=-1){all.write(piece,0,n);if(all.size()>Attachment.PLENTY)throw new java.io.IOException("That file is too big for this pad.");}
        byte[] bytes=all.toByteArray();
        if(!looseAudience(file.id).isEmpty()&&!Enclosure.travels(bytes.length))throw new IllegalArgumentException("Send it straight to a device instead: that file is too big to share. Nothing was changed.");
        mirror.replaceOutside(file.id,bytes);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.execSQL("UPDATE files SET bytes=?,kind=?,replaced=MAX(?,replaced+1),revision=revision+1,changed=revision+1 WHERE id=?",
                new Object[]{bytes.length,Attachment.kind(kind),System.currentTimeMillis(),file.id});
            db.delete("published","id=?",new String[]{file.id});
            db.delete("reached","id=?",new String[]{file.id});
            if(shelf(file.held)&&!home(file.note))touched(db,file.note);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        mirror.replacedOutside(file.id);
        return bytes.length;
    }

    /**
     * The bytes copied to where a kept file lies, sealed on the way while the notebook has a lock, counted as they come (the
     * bytes as they are, not as they are sealed) and stopped where the pad has no room. Nothing is left of a copy that failed.
     *
     * @return how many bytes came
     */
    private long copyIn(java.io.InputStream in,File part) throws java.io.IOException {
        long[] seen={0};
        byte[] key=fileKey.get();
        try(java.io.OutputStream out=new java.io.BufferedOutputStream(new java.io.FileOutputStream(part))) {
            java.io.InputStream counted=new java.io.FilterInputStream(in){
                @Override public int read() throws java.io.IOException {int b=super.read();if(b>=0)more(1);return b;}
                @Override public int read(byte[] b,int off,int len) throws java.io.IOException {int n=super.read(b,off,len);if(n>0)more(n);return n;}
                private void more(int n) throws java.io.IOException {if((seen[0]+=n)>Attachment.PLENTY)throw new java.io.IOException("That file is too big for this pad.");}
            };
            if(key!=null)Sealed.seal(key,counted,out);else{byte[] piece=new byte[16384];int n;while((n=counted.read(piece))!=-1)out.write(piece,0,n);}
        } catch(java.io.IOException|RuntimeException e){part.delete();throw e;}
        return seen[0];
    }

    /**
     * A file put into a folder kept on disk, taken into its collection as it is (docs/FILES.md): never a picture made smaller
     * nor anything packed, so the file there and the file here stay the same bytes. The row is written once they are here.
     */
    Held addFileExact(String collection,String name,String kind,java.io.InputStream in) throws java.io.IOException {
        Held opened=opening(Branch.Kind.COLLECTION,collection,name,kind,0);
        File at=fileFor(opened.id);
        long size=copyIn(in,at);
        Held kept=new Held(opened.id,collection,opened.name,opened.kind,size,opened.added,Branch.Kind.COLLECTION);
        keep(kept);
        return kept;
    }

    /**
     * Somebody says they have a file. Believed of a file kept here
, or of one this device is waiting to fetch: two
     * devices fetching the same file from a third race, and the one that has it first says so to the other while
     * the other is still fetching. Thrown away, that was said once and never again, and the other device showed the
     * file as still going to it for ever.
     */
    boolean fileReached(String id,String address) {
        if(noteOfFile(id)==null)return false;
        ContentValues v=new ContentValues();v.put("id",id);v.put("address",address);v.put("has",1);v.put("at",System.currentTimeMillis());v.put("tells",0);
        getWritableDatabase().insertWithOnConflict("reached",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    /** The note a file is kept with here, or is waiting to be fetched for; null for a file this device knows nothing of. */
    String noteOfFile(String id) {
        Held kept=file(id);
        if(kept!=null)return kept.note;
        try(Cursor c=getReadableDatabase().query("incoming",new String[]{"note"},"id=? AND declined=0",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):null;
        }
    }

    /**
     * Of the files a list from another device names, the ones this device has and did not add itself, which is
     * what "I have this file" is said about. Said once after the fetch, that could be lost - the other device out
     * of reach just then - and nothing said it again: a list arriving that names a file already here plans
     * nothing. So each list that arrives is answered with these, and the device that sent it stops showing them
     * as going. One this device added itself is left out: its owner here is where the other device got it from,
     * which is never waited for.
     */
    List<String> haveHere(String note,List<Enclosure.Listed> listed) {
        List<String> out=new ArrayList<>();
        if(note==null||listed==null)return out;
        for(Enclosure.Listed one:listed) {
            if(!Enclosure.plainId(one.id)||out.contains(one.id))continue;
            Held kept=file(one.id);
            if(kept!=null&&note.equals(kept.note)&&!originOf(one.id).isEmpty())out.add(one.id);
        }
        return out;
    }

    /** The devices that have said they have a file, which may hand its pieces on from their own door. */
    List<String> holders(String id) {
        List<String> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("reached",new String[]{"address"},"id=? AND has=1",new String[]{id},null,null,"at DESC")) {
            while(c.moveToNext())out.add(c.getString(0));
        }
        return out;
    }

    /** The list, with these files saying where they are, has gone to somebody who has not said they have them. */
    void told(java.util.Collection<String> ids,String address) {
        long now=System.currentTimeMillis();
        for(String id:ids) {
            getWritableDatabase().execSQL("INSERT OR IGNORE INTO reached(id,address,has,at,tells) VALUES(?,?,0,0,0)",new Object[]{id,address});
            getWritableDatabase().execSQL("UPDATE reached SET at=?,tells=tells+1 WHERE id=? AND address=? AND has=0",new Object[]{now,id,address});
            // The first time it is told to them is when the file starts waiting for them, for History (decision 355): reached.at
            // moves on with every telling. Not where they have said they have it already.
            try{getWritableDatabase().execSQL("INSERT OR IGNORE INTO waiting(address,thing,revision,since) SELECT ?,?,0,? "
                +"WHERE NOT EXISTS(SELECT 1 FROM reached WHERE id=? AND address=? AND has=1)",new Object[]{address,id,now,id,address});}
            catch(RuntimeException notKept){/* the history is a courtesy, never in the way */}
        }
    }

    /** Who has said they have which of a note's files, by file id. */
    private Map<String,Set<String>> reachedOn(String note) {
        Map<String,Set<String>> has=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT r.id,r.address FROM reached r JOIN files f ON f.id=r.id WHERE f.note=? AND r.has=1",new String[]{note})) {
            while(c.moveToNext())has.computeIfAbsent(c.getString(0),k->new HashSet<>()).add(c.getString(1));
        }
        return has;
    }

    /**
     * Notes whose files have gone up and whose list is to go again to somebody who has not said they have
     * them, by note: the addresses to send to. And collections, by the collection's id, the same way: their
     * list goes again in their carton (see {@link #keptWith}, which tells the two apart).
     */
    Map<String,Set<String>> toTell(long now) {
        Map<String,Set<String>> due=new HashMap<>();
        Map<String,long[]> told=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("reached",new String[]{"id","address","at","tells"},"has=0",null,null,null,null)) {
            while(c.moveToNext())told.put(c.getString(0)+"\n"+c.getString(1),new long[]{c.getLong(2),c.getLong(3)});
        }
        Map<String,List<String>> byNote=new HashMap<>();Set<String> collections=new HashSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT f.id,f.note,f.held FROM files f JOIN published p ON p.id=f.id "
                +"WHERE (f.held='note' OR (f."+heldIs(Branch.Kind.COLLECTION)+" AND f.note<>?)) AND p.manifest<>'' AND p.at<>0",
                new String[]{Things.HOME})) {
            while(c.moveToNext()) {
                byNote.computeIfAbsent(c.getString(1),k->new ArrayList<>()).add(c.getString(0));
                if(heldFrom(c.getString(2))!=Branch.Kind.PAGE)collections.add(c.getString(1));
            }
        }
        for(Map.Entry<String,List<String>> note:byNote.entrySet()) {
            boolean collection=collections.contains(note.getKey());
            Set<String> audience=collection?goesWith(note.getKey()):everybodyIn(Branch.Kind.PAGE,note.getKey());
            if(audience.isEmpty()||!collection&&onlyReads(note.getKey()))continue;
            Map<String,Set<String>> has=reachedOn(note.getKey());
            for(String id:note.getValue()) {
                String origin=originOf(id);
                for(String address:audience) {
                    if(address.equals(origin)||has.getOrDefault(id,java.util.Collections.<String>emptySet()).contains(address))continue;
                    long[] was=told.get(id+"\n"+address);
                    if(Enclosure.tellAgain(was==null?0:was[0],was==null?0:(int)was[1],now))
                        due.computeIfAbsent(note.getKey(),k->new java.util.LinkedHashSet<>()).add(address);
                }
            }
        }
        return due;
    }

    /** What each of a note's own files says about where it is, by file id: see {@link Enclosure#state}. */
    Map<String,String> fileStates(String note){return fileStates(note,false);}

    /** The same, said as it is while notes travel only between the owner's devices, where {@code onlyMine}. */
    Map<String,String> fileStates(String note,boolean onlyMine) {
        Map<String,String> said=new HashMap<>();
        Set<String> audience=everybodyIn(Branch.Kind.PAGE,note);
        Map<String,Set<String>> has=reachedOn(note);
        Set<String> away=ids(getReadableDatabase(),"SELECT id FROM files WHERE note=? AND away<>0",note);
        for(Held file:filesOf(Branch.Kind.PAGE,note)) {
            if(away.contains(file.id))continue;
            String origin=originOf(file.id);int lacking=0;
            for(String address:audience)
                if(!address.equals(origin)&&!has.getOrDefault(file.id,java.util.Collections.<String>emptySet()).contains(address))lacking++;
            said.put(file.id,Enclosure.state(file.bytes,!audience.isEmpty(),!manifestOf(file.id).isEmpty(),lacking,onlyMine));
        }
        return said;
    }

    /**
     * A note's files, counted the way the line under its title says them: what stays here because it cannot
     * go, what is still on its way to somebody, and what somebody has listed that is still on its way here.
     */
    int[] fileCounts(String note) {
        int stay=0,going=0,coming=0;
        for(String state:fileStates(note).values()) {
            if(state.equals(Enclosure.TOO_BIG)||state.equals(Enclosure.EMPTY))stay++;
            else if(!state.isEmpty())going++;
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM incoming WHERE note=? AND declined=0",new String[]{note})) {
            if(c.moveToFirst())coming=c.getInt(0);
        }
        return new int[]{stay,going,coming};
    }

    /**
     * Where each of these notes stands with each device it reaches, as the sync marks say it ({@link SyncMark#person}):
     * by note, then by address in the order the rules name them. The same rules as {@link #owed} and
     * {@link SyncStatus#read}, read once for the lot, so a shelf of many notes costs what one does. A file too big to
     * go, or empty, never holds a note back: it will never go, and its own card says it stays here.
     */
    Map<String,Map<String,SyncMark>> standing(List<Outbox.Page> pages) {
        Map<String,Map<String,SyncMark>> out=new HashMap<>();
        for(Map.Entry<String,Map<String,Waits.Where>> page:whereEach(pages).entrySet()) {
            Map<String,SyncMark> each=new java.util.LinkedHashMap<>();
            for(Map.Entry<String,Waits.Where> one:page.getValue().entrySet())each.put(one.getKey(),one.getValue().mark());
            out.put(page.getKey(),each);
        }
        return out;
    }

    /**
     * The files of these notes that some device they reach has not said it has, as whereEach counts them: what the box a
     * press on an amber mark opens lists, each to be opened (the owner, 2026-10-18: "make sure we can browse all files
     * needed to be synced"; decision 206).
     */
    List<Held> filesLacking(List<Outbox.Page> pages) {
        List<Held> out=new ArrayList<>();
        if(pages.isEmpty())return out;
        List<Sharing.Rule> rules=withOwnHolders(shares(),pages,sent());
        for(Outbox.Page page:pages) {
            Map<String,Boolean> audience=Sharing.audience(rules,page.path());
            if(audience.isEmpty()||(!ids(getReadableDatabase(),"SELECT id FROM notes WHERE id=? AND theirs=1",page.id).isEmpty()&&onlyReads(page.id)))continue;
            Map<String,Set<String>> has=reachedOn(page.id);
            Set<String> away=ids(getReadableDatabase(),"SELECT id FROM files WHERE note=? AND away<>0",page.id);
            for(Held file:filesOf(Branch.Kind.PAGE,page.id)) {
                if(away.contains(file.id)||file.bytes<=0||file.bytes>Enclosure.MOST)continue;
                String origin=originOf(file.id);boolean up=!manifestOf(file.id).isEmpty();
                for(String address:audience.keySet())
                    if(!address.equals(origin)&&(!up||!has.getOrDefault(file.id,java.util.Collections.<String>emptySet()).contains(address))){out.add(file);break;}
            }
        }
        return out;
    }

    /**
     * The same, in the detail the words need: whether the text is owed, and how many of the files that can go
     * each device has not said it has. See {@link Waits}.
     */
    Map<String,Map<String,Waits.Where>> whereEach(List<Outbox.Page> pages) {
        Map<String,Map<String,Waits.Where>> out=new HashMap<>();
        if(pages.isEmpty())return out;
        long now=System.currentTimeMillis();
        // The same audience as what is owed (decision 211): see withOwnHolders.
        List<Sharing.Rule> rules=withOwnHolders(shares(),pages,sent());
        SQLiteDatabase db=getReadableDatabase();
        Map<String,long[]> sent=new HashMap<>();Map<String,Long> heard=new HashMap<>();
        try(Cursor c=db.query("sent",new String[]{"address","page","revision","agreed","at"},null,null,null,null,null)) {
            while(c.moveToNext()) {
                sent.put(Outbox.mark(c.getString(0),c.getString(1)),new long[]{c.getLong(2),c.getLong(3)});
                heard.merge(c.getString(0),c.getLong(4),Math::max);
            }
        }
        Map<String,Long> updated=new HashMap<>();Set<String> theirs=new HashSet<>();
        try(Cursor c=db.rawQuery("SELECT id,updated,theirs FROM notes WHERE deleted=0",null)) {
            while(c.moveToNext()){updated.put(c.getString(0),c.getLong(1));if(c.getInt(2)==1)theirs.add(c.getString(0));}
        }
        java.util.Set<String> locked=lockedThere();
        // What arrived on a device and waits there to be accepted: not "everybody has it" yet. See Asking.
        Set<String> asking=askedWaiting();
        // Devices from before trees: a note that does not fit three levels is not owed them but waits for them to be
        // updated, and is counted so (Waits.Where#update) - sending it again would change nothing. See Post.waitsForTrees.
        Set<String> old=beforeTrees();
        // Who still lacks one of a note's files that can go, as "note address": the rule of Enclosure.state.
        Set<String> has=new HashSet<>();
        try(Cursor c=db.query("reached",new String[]{"id","address"},"has=1",null,null,null,null)) {
            while(c.moveToNext())has.add(c.getString(0)+"\n"+c.getString(1));
        }
        Map<String,List<String[]>> files=new HashMap<>();
        // Only those the note shows: not one in the bin or the archive here, nor one its owner deleted for everybody (the
        // owner, 2026-10-18: "on the Pro now it says 4 files to sync but only 3 are listed"; decision 206).
        try(Cursor c=db.rawQuery("SELECT f.id,f.note,f.origin,COALESCE(p.manifest,'') FROM files f LEFT JOIN published p ON p.id=f.id"
                +" WHERE f.held='note' AND f.away=0 AND f.gone=0 AND f.bytes>0 AND f.bytes<=?",new String[]{String.valueOf(Enclosure.MOST)})) {
            while(c.moveToNext())files.computeIfAbsent(c.getString(1),k->new ArrayList<>())
                .add(new String[]{c.getString(0),c.isNull(2)?"":c.getString(2),c.getString(3)});
        }
        for(Outbox.Page page:pages) {
            Map<String,Boolean> audience=Sharing.audience(rules,page.path());
            if(audience.isEmpty())continue;
            // A copy this device may only read is never owed: nothing it sends would be taken (see owed).
            boolean reads=theirs.contains(page.id)&&onlyReads(page.id);
            Map<String,Waits.Where> each=new java.util.LinkedHashMap<>();
            for(String address:audience.keySet()) {
                long[] got=sent.get(Outbox.mark(address,page.id));
                boolean behind=!reads&&(got==null||got[0]<page.revision);
                // Its files wait with it: they are fetched from the list the note carries.
                boolean update=behind&&old.contains(address)&&page.above!=null&&!Things.fitsThreeLevels(page.above,true);
                boolean owed=behind&&!update;
                int lacking=0,going=0;
                if(!reads&&!update)for(String[] file:files.getOrDefault(page.id,java.util.Collections.emptyList())) {
                    if(address.equals(file[1]))continue;
                    going++;
                    if(file[2].isEmpty()||!has.contains(file[0]+"\n"+address))lacking++;
                }
                boolean confirmed=got!=null&&got[0]==page.revision&&got[1]==page.revision;
                each.put(address,new Waits.Where(owed?1:0,lacking,going,confirmed,
                    owed&&SyncMark.stuck(updated.getOrDefault(page.id,0L),heard.getOrDefault(address,0L),now),
                    locked.contains(address),update?1:0,asking.contains(Asking.key(address,page.id))?1:0));
            }
            out.put(page.id,each);
        }
        return out;
    }

    /**
     * A device says its notebook is locked, or open again (see {@link Receipt#LOCKED}), at {@code moment} by its clock.
     * Kept by address with when it was said - locked as a positive time, open again as a negative one - so a word older
     * than the one kept changes nothing. Open is written only over a lock: every message from a device says it is open,
     * and most devices were never locked. Kept beside the notebook, not in it: it is about the other device, and must
     * outlive this one being restarted while that one stays locked.
     *
     * @return whether that changed what is kept
     */
    boolean lockedThere(String address,boolean locked,long moment) {
        if(address==null||address.isEmpty()||moment<=0)return false;
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        java.util.Set<String> all=new java.util.HashSet<>(kept.getStringSet("lockedThere",new java.util.HashSet<String>()));
        long was=0;String old=null;
        for(String one:all){int tab=one.lastIndexOf('\t');if(tab>0&&one.substring(0,tab).equals(address)){old=one;try{was=Long.parseLong(one.substring(tab+1));}catch(NumberFormatException bad){was=0;}}}
        if(Math.abs(was)>=moment||(!locked&&was<=0))return false;
        if(old!=null)all.remove(old);
        all.add(address+"\t"+(locked?moment:-moment));
        kept.edit().putStringSet("lockedThere",all).apply();
        return true;
    }

    /**
     * A device says a note or file of this device's waits there to be accepted, or that it was accepted (see {@link Asking}).
     *
     * @return whether that changed what is kept
     */
    boolean asked(String address,String id,boolean accepted) {
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=Asking.heard(kept.getStringSet("askedThere",new HashSet<String>()),address,id,accepted);
            if(next==null)return false;
            kept.edit().putStringSet("askedThere",next).apply();
            return true;
        }
    }

    /** Forgotten, what one device said about one thing: it refused it. */
    void unasked(String address,String id) {
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=Asking.forget(kept.getStringSet("askedThere",new HashSet<String>()),address,id);
            if(next!=null)kept.edit().putStringSet("askedThere",next).apply();
        }
    }

    /** What waits to be accepted on another device, as {@link Asking#key}s. */
    Set<String> askedWaiting() {
        return Asking.waiting(where.getSharedPreferences("post",Context.MODE_PRIVATE).getStringSet("askedThere",new HashSet<String>()));
    }

    /** One device told that something here waits to be accepted: told again, that it was accepted, once it is. */
    void toldWaits(String address,Branch.Kind kind,String id) {
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=new HashSet<>(kept.getStringSet("toldWaits",new HashSet<String>()));
            if(next.add(Asking.told(address,kind.name(),id)))kept.edit().putStringSet("toldWaits",next).apply();
        }
    }

    /** The devices told that something here waits, each {address, kind, id}. */
    List<String[]> toldWaits() {
        List<String[]> out=new ArrayList<>();
        for(String one:where.getSharedPreferences("post",Context.MODE_PRIVATE).getStringSet("toldWaits",new HashSet<String>())) {
            String[] said=Asking.told(one);
            if(said!=null)out.add(said);
        }
        return out;
    }

    /** One device no longer to be told about one thing: told it was accepted, or the thing is gone. */
    void doneTelling(String address,String kind,String id) {
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=new HashSet<>(kept.getStringSet("toldWaits",new HashSet<String>()));
            if(next.remove(Asking.told(address,kind,id)))kept.edit().putStringSet("toldWaits",next).apply();
        }
    }

    /** Whether a note or a file is here, accepted, and so can be said to be accepted. */
    boolean acceptedHere(String kind,String id) {
        Branch.Kind k;
        try{k=Branch.Kind.valueOf(kind);}catch(IllegalArgumentException unknown){return false;}
        if(k==Branch.Kind.FILE)return !waits(k,id)&&!ids(getReadableDatabase(),"SELECT id FROM files WHERE id=? AND gone=0",id).isEmpty();
        if(k!=Branch.Kind.PAGE)return false;
        return waitsUnder(k,id)==null&&!ids(getReadableDatabase(),"SELECT id FROM notes WHERE id=? AND deleted=0",id).isEmpty();
    }

    /** How many times a file has been written here or come anew, or -1 for one not here: a folder kept on disk follows it. */
    long keptFileRevision(String id) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"revision"},"id=? AND gone=0",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):-1;
        }
    }

    /** Whether a file is put away here: archived or in the bin (see putAway), which only this device says. */
    boolean fileAway(String id) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"away"},"id=? AND gone=0",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getInt(0)!=0;
        }
    }

    /** Whether a note or a file is still here at all, accepted or waiting. */
    boolean stillHere(String kind,String id) {
        if(Branch.Kind.FILE.name().equals(kind))return !ids(getReadableDatabase(),"SELECT id FROM files WHERE id=? AND gone=0",id).isEmpty()
            ||!ids(getReadableDatabase(),"SELECT id FROM incoming WHERE id=? AND declined=0",id).isEmpty();
        return Branch.Kind.PAGE.name().equals(kind)&&!ids(getReadableDatabase(),"SELECT id FROM notes WHERE id=? AND deleted=0",id).isEmpty();
    }

    /** Whether anything in this thing waits on somebody's device to be accepted: what its Share box says. See {@link Asking}. */
    boolean waitsAcceptance(Branch.Kind kind,String id) {
        Set<String> asking=askedWaiting();
        if(asking.isEmpty())return false;
        Set<String> ids=new HashSet<>();
        if(kind==Branch.Kind.FILE)ids.add(id);
        else for(Outbox.Page page:pagesUnder(kind,id))ids.add(page.id);
        for(String one:asking){int tab=one.lastIndexOf('	');if(tab>0&&ids.contains(one.substring(tab+1)))return true;}
        return false;
    }

    /** The two lists of {@link Asking} are each read, changed and written back whole: one at a time. */
    private static final Object ASKING=new Object();

    /** The devices whose notebook is locked, as they last said: by address. */
    java.util.Set<String> lockedThere() {
        java.util.Set<String> out=new java.util.HashSet<>();
        for(String one:where.getSharedPreferences("post",Context.MODE_PRIVATE).getStringSet("lockedThere",new java.util.HashSet<String>())) {
            int tab=one.lastIndexOf('\t');
            try{if(tab>0&&Long.parseLong(one.substring(tab+1))>0)out.add(one.substring(0,tab));}catch(NumberFormatException bad){/* not one */}
        }
        return out;
    }

    /** The mark one thing wears, worked out from everything under it: see {@link SyncMark#of}. */
    SyncMark markOf(Branch.Kind kind,String id) {
        // Temp: the worst of what is in it that reaches anybody, so its card can say whether something waits to go.
        if(kind==Branch.Kind.TEMP) {
            List<SyncMark> all=new ArrayList<>();
            for(Branch one:temporary(System.currentTimeMillis())) {
                if(one.kind!=Branch.Kind.PAGE&&!shelf(one.kind)&&one.kind!=Branch.Kind.FILE)continue;
                SyncMark mark=markOf(one.kind,one.id);
                if(mark!=SyncMark.HERE)all.add(mark);
            }
            return all.isEmpty()?SyncMark.HERE:SyncMark.worst(all);
        }
        boolean shared=kind==Branch.Kind.LIBRARY?!shares().isEmpty():sharedAtAll(kind,id);
        return SyncMark.of(pausedHere(kind,id),shared,false,SyncMark.worst(marksUnder(kind,id)));
    }

    /**
     * Where everything under one thing stands with each device it reaches, as marks: every note under it, as
     * {@link #standing} reads them, and - where a collection under it is waiting to go on its own to a device that has to
     * be updated first - that wait, which is as amber as a note waiting. What the mark on a thing's bar is worked out from.
     */
    List<SyncMark> marksUnder(Branch.Kind kind,String id) {
        List<SyncMark> all=new ArrayList<>();
        for(Map<String,SyncMark> each:standing(pagesUnder(kind,id)).values())all.addAll(each.values());
        if(!cartonsForUpdate(kind,id).isEmpty())all.add(SyncMark.WAITING);
        // A file shared on its own: amber while its sleeve is owed to anybody, as a note waiting is.
        if(kind==Branch.Kind.FILE&&fileOwed(id,looseAudience(shares(),id),!originOf(id).isEmpty())>0)all.add(SyncMark.WAITING);
        // And sent, not "everybody has it", while it waits on somebody's device to be accepted (see Asking).
        if(kind==Branch.Kind.FILE) {
            Set<String> asking=askedWaiting();
            for(String address:looseAudience(shares(),id).keySet())if(asking.contains(Asking.key(address,id))){all.add(SyncMark.SENT);break;}
        }
        return all;
    }

    /**
     * How many a file shared on its own is still on its way to: those its sleeve is owed to, and, once it went, those who
     * have not said they have its bytes (the owner, 2026-10-11: "the screenshot shared in Temp from the laptop says it is
     * synced but it is not on the Graphene"). Only for this device's own: what came from elsewhere is its sender's to wait for.
     */
    /**
     * Those {@link #fileOwed} counts once its sleeve owes nobody: the devices a file of this device's own went to and that have
     * not said they have it. By address, for the box a press on its amber mark opens, which said only "Your latest words go as
     * soon as they are written down" for a file (the owner, 2026-10-21: a picture on Temp "seems waiting for a note").
     */
    Set<String> toConfirm(String id) {
        Set<String> out=new java.util.LinkedHashSet<>();
        if(!originOf(id).isEmpty()||!sleevesOwed(id,false).isEmpty())return out;
        Map<String,Boolean> loose=looseAudience(shares(),id);
        if(loose==null)return out;
        Set<String> have=new HashSet<>(holders(id));
        for(String address:loose.keySet())if(!have.contains(address))out.add(address);
        return out;
    }

    int fileOwed(String id,Map<String,Boolean> loose,boolean theirs) {
        if(loose==null||loose.isEmpty())return 0;
        int owed=sleevesOwed(id,false).size();
        if(owed>0||theirs)return owed;
        Set<String> have=new HashSet<>(holders(id));
        for(String address:loose.keySet())if(!have.contains(address))owed++;
        return owed;
    }

    /**
     * The devices paired here whose build has not said it knows about trees (see {@link Receipt#TREE}), by address: 0.1
     * devices, which are sent only what fits three levels and no collection on its own. See {@link Post#knowsTrees}.
     */
    Set<String> beforeTrees() {
        Set<String> old=new HashSet<>();
        for(Contact one:addresses())if(one.paired()&&!Post.knowsTrees(where,one))old.add(one.address);
        return old;
    }

    /**
     * The collections in one thing that wait to go on their own - with their look and their files - to a device only
     * because its build is from before trees, which is never sent one (see {@link Carton}): by collection, the addresses
     * each waits for. They go the moment that device says it knows about trees. None for a note.
     */
    Map<String,Set<String>> cartonsForUpdate(Branch.Kind kind,String id) {
        Map<String,Set<String>> waiting=new java.util.LinkedHashMap<>();
        if(kind==Branch.Kind.PAGE||kind==Branch.Kind.FILE)return waiting;
        Set<String> old=beforeTrees();
        if(old.isEmpty())return waiting;
        for(Outbox.Wait one:cartonsOwed(kind,id))
            if(old.contains(one.address))waiting.computeIfAbsent(one.page,any->new java.util.LinkedHashSet<>()).add(one.address);
        return waiting;
    }

    /**
     * A kept file's own bytes, opened on the way if it is sealed: what goes up is always what the note keeps,
     * never the sealed form, which only this device's key opens, nor the packed one, which is this device's own way of
     * keeping it (decision 112): so what travels is the same bytes as before files were packed.
     */
    byte[] bytesOf(Held file) throws java.io.IOException {
        // Wherever they are (decision 380e): the file outside, for one whose one copy is there.
        Where at=bytesAt(file.id);
        if(at.isOutside())return mirror.readOutside(at.outside());
        return Shrink.plain(opened(at.inside(),file.bytes));
    }

    /** The bytes as they lie, opened if they are sealed, still packed if they are. */
    private byte[] opened(File kept,long expected) throws java.io.IOException {
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream((int)Math.max(0,Math.min(expected,Enclosure.MOST)));
        try(java.io.InputStream in=new java.io.BufferedInputStream(new java.io.FileInputStream(kept))) {
            in.mark(Sealed.MAGIC.length);
            byte[] head=new byte[Sealed.MAGIC.length];int got=0,n;
            while(got<head.length&&(n=in.read(head,got,head.length-got))>0)got+=n;
            in.reset();
            if(got<head.length||!Sealed.is(head)){byte[] part=new byte[16384];while((n=in.read(part))!=-1)out.write(part,0,n);return out.toByteArray();}
            byte[] key=fileKey.get();
            if(key==null)throw new java.io.IOException("This file is locked, and the notebook is not open.");
            try{Sealed.open(key,in,out);}catch(Vault.Refused refused){throw new java.io.IOException("This file could not be opened: "+refused.getMessage());}
        }
        return out.toByteArray();
    }

    /** Bytes laid where a kept file is, sealed while the notebook has a lock, in place of what was there in one step. */
    private void lay(File at,byte[] bytes) throws java.io.IOException {
        File next=new File(at.getPath()+".settling");
        byte[] key=fileKey.get();
        try(java.io.OutputStream out=new java.io.BufferedOutputStream(new java.io.FileOutputStream(next))) {
            if(key!=null)Sealed.seal(key,new java.io.ByteArrayInputStream(bytes),out);else out.write(bytes);
        } catch(java.io.IOException|RuntimeException e){next.delete();throw e;}
        try{java.nio.file.Files.move(next.toPath(),at.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
        catch(java.io.IOException e){next.delete();throw e;}
    }

    // ---- pictures shrunk and files packed on their way in (decision 112) ---------------------------------------------

    /**
     * Whether a picture added here is made smaller (the owner, 2026-10-06: "can we add the compression rule to all notes
     * and folders?"): on unless switched off in Settings. Kept as a string, as the PC keeps every setting, so both apps
     * read it here. Packing other files has no switch: it changes nothing anybody can see.
     */
    boolean shrinkPictures(){return !"false".equals(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString(Shrink.SETTING,"true"));}
    void setShrinkPictures(boolean on){where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString(Shrink.SETTING,String.valueOf(on)).apply();}

    /**
     * A file just copied in, made what it is to be kept as before its row is written, so no list ever names it half made
     * (decision 112): a picture made smaller while Settings says so (see {@link Shrink}), anything else packed where that
     * saves a tenth or more. What comes back is the row to write: a picture's name, type and size can have changed; a
     * packed file's size is still its own, as every list and every other device knows it. Whatever fails, the file stays
     * as it came: making it smaller is never a reason to lose it.
     */
    Held settle(Held held){return settle(held,fileFor(held.id));}

    /** The same, for bytes lying somewhere other than their file's place: a new version, before it takes the old one's. */
    Held settle(Held held,File at) {
        try {
            if(!at.isFile()||at.length()>Shrink.PACK_MOST+(1<<20))return held;
            byte[] plain=opened(at,held.bytes);
            Held now=held;byte[] kept=null;
            // A picture is never packed: its own kind is packed already, and it stays a picture anything can read.
            boolean picture=Shrink.format(plain)!=null;
            if(picture&&shrinkPictures()) {
                Shrink.Made made=Shrink.smaller(plain);
                if(made!=null) {
                    kept=made.bytes;
                    now=new Held(held.id,held.note,made.name(held.name),made.kind,made.bytes.length,held.added,held.held);
                    now.origin=held.origin;now.fresh=held.fresh;
                }
            }
            if(kept==null&&!picture)kept=Shrink.packed(plain);
            if(kept==null)return held;
            lay(at,kept);
            return now;
        } catch(Throwable left){return held;}
    }

    /**
     * Shrink the pictures already here (decision 112), looked at before anything is replaced: each made smaller beside
     * the notebook, sealed as kept files are, so the box can say how much it frees, and nothing is replaced until it is
     * said yes to. Only a picture that is this device's alone: added here, never gone up, never reached anybody and not
     * sent on its own. One that went to somebody or came from somebody is left as it is, since every list names a file
     * with its size and every other device has it as it was; they are counted, to say so.
     */
    static final class Shrinking {
        final List<Held> pictures=new ArrayList<>(),made=new ArrayList<>();
        long before,after;int left;
        int count(){return made.size();}
    }

    private File smaller(){File room=new File(where.getFilesDir(),"smaller");if(!room.isDirectory())room.mkdirs();return room;}
    private void emptySmaller(){File[] there=smaller().listFiles();if(there!=null)for(File one:there)one.delete();}

    /** What is this device's alone, by id: the only files Shrink the pictures already here replaces. */
    private static final String ALONE="gone=0 AND origin='' AND id NOT IN (SELECT id FROM published) AND id NOT IN (SELECT id FROM reached)"
        +" AND id NOT IN (SELECT id FROM transferred)";

    /** @param seen told how many have been looked at, of how many, as it goes */
    Shrinking shrinkLook(java.util.function.BiConsumer<Integer,Integer> seen) {
        Shrinking look=new Shrinking();
        emptySmaller();
        List<Held> all=new ArrayList<>();Set<String> alone=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("files",FILE_ROW,"gone=0",null,null,null,"added ASC")) {
            while(c.moveToNext()){Held one=held(c);if(Shrink.mayBePicture(one.kind,one.name))all.add(one);}
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM files WHERE "+ALONE,null)) {
            while(c.moveToNext())alone.add(c.getString(0));
        }
        int at=0;
        for(Held one:all) {
            if(seen!=null)seen.accept(at++,all.size());
            if(!alone.contains(one.id)){look.left++;continue;}
            try {
                File kept=fileFor(one.id);if(!kept.isFile())continue;
                byte[] plain=Shrink.plain(opened(kept,one.bytes));
                Shrink.Made made=Shrink.format(plain)==null?null:Shrink.smaller(plain);
                if(made==null||made.bytes.length>=plain.length)continue;
                lay(new File(smaller(),one.id),made.bytes);
                look.pictures.add(one);look.made.add(new Held(one.id,one.note,made.name(one.name),made.kind,made.bytes.length,one.added,one.held));
                look.before+=plain.length;look.after+=made.bytes.length;
            } catch(Throwable unread){/* that one is left as it is */}
        }
        if(seen!=null)seen.accept(all.size(),all.size());
        return look;
    }

    /**
     * Said yes to: each made picture in its original's place, and its row saying what it is now. Not one that changed
     * meanwhile, or went somewhere, or is no longer here. No revision moves: nobody else ever had it. How much was freed.
     */
    long shrinkDone(Shrinking look) {
        long freed=0;
        try {
            for(int i=0;i<look.made.size();i++) {
                Held was=look.pictures.get(i),now=look.made.get(i);
                File small=new File(smaller(),now.id);if(!small.isFile())continue;
                SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
                try {
                    boolean still;
                    try(Cursor c=db.rawQuery("SELECT 1 FROM files WHERE id=? AND bytes=? AND "+ALONE,new String[]{now.id,""+was.bytes})){still=c.moveToFirst();}
                    if(still) {
                        java.nio.file.Files.move(small.toPath(),fileFor(now.id).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        ContentValues v=new ContentValues();v.put("name",now.name);v.put("kind",now.kind);v.put("bytes",now.bytes);
                        db.update("files",v,"id=?",new String[]{now.id});
                        freed+=was.bytes-now.bytes;
                    }
                    db.setTransactionSuccessful();
                } catch(java.io.IOException|RuntimeException one){/* that one is left as it is */}
                finally {db.endTransaction();}
            }
        } finally {emptySmaller();}
        return freed;
    }

    /** Said no to, or the box went: nothing was replaced, and what was made beside goes. */
    void shrinkForget(){emptySmaller();}

    /**
     * Bytes with no row are deleted. Rows are written after the copy and deleted before it, so the only
     * thing that can be left behind is a file nobody claims — never a row pointing at nothing.
     */
    void sweep() {
        Set<String> kept=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("files",new String[]{"id"},null,null,null,null,null)) {
            while(c.moveToNext())kept.add(c.getString(0));
        }
        // And the files sent or received on their own, which are nobody's attachment and are kept all the same. Not one
        // that has moved to Home: its file there keeps its bytes while it is kept, and once it is deleted nothing does.
        try(Cursor c=getReadableDatabase().query("transferred",new String[]{"id"},"here=1 AND moved=0",null,null,null,null)) {
            while(c.moveToNext())kept.add(c.getString(0));
        }
        File[] there=shed().listFiles();
        if(there!=null)for(File file:there)if(!kept.contains(file.getName()))
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        // A version waiting for a file no longer here waits for nothing (decision 380e).
        File[] waiting=holding().listFiles();
        if(waiting!=null)for(File file:waiting){String id=file.getName().endsWith(".json")?file.getName().substring(0,file.getName().length()-5):file.getName();
            //noinspection ResultOfMethodCallIgnored
            if(!kept.contains(id))file.delete();}
        // Nothing in the landing room belongs to anybody: what an import wanted has already been moved out.
        File[] left=landing().listFiles();
        if(left!=null)for(File file:left)
            //noinspection ResultOfMethodCallIgnored
            file.delete();
    }
    // ---- files sent straight to a device, belonging to no note: see Drop ------------------------------------

    /** One file of a sending, either way. Its bytes, while {@code here}, are at {@link #fileFor} under its id. */
    static final class Loose {
        final String id,batch,theirs,name,kind,manifest; final long bytes,tried; final int tries; final boolean here,relay;
        /** Here, and kept on Home now (see {@link NoteStore#looseArrived}): its sending still counts it, and no list shows it. */
        boolean moved;
        Loose(String id,String batch,String theirs,String name,String kind,long bytes,String manifest,boolean here,boolean relay,long tried,int tries) {
            this.id=id;this.batch=batch;this.theirs=theirs==null?"":theirs;this.name=name;this.kind=kind;this.bytes=bytes;
            this.manifest=manifest==null?"":manifest;this.here=here;this.relay=relay;this.tried=tried;this.tries=tries;
        }
        /** The same file as any kept file is handled: opened, lent, sealed when the lock goes on. */
        Held held(){return new Held(id,batch,name,kind,bytes,0);}
    }

    /** One sending, to a device or from one, with its files. */
    static final class Transfer {
        final String id,wire,address,name; final boolean out; final int state,tries; final long at,revision,tried; final boolean seen;
        final List<Loose> files=new ArrayList<>();
        Transfer(String id,String wire,boolean out,String address,String name,int state,long at,long revision,long tried,int tries,boolean seen) {
            this.id=id;this.wire=wire;this.out=out;this.address=address;this.name=name;this.state=state;this.at=at;
            this.revision=revision;this.tried=tried;this.tries=tries;this.seen=seen;
        }
        long bytes(){long all=0;for(Loose one:files)all+=one.bytes;return all;}
        boolean allHere(){for(Loose one:files)if(!one.here)return false;return !files.isEmpty();}
    }

    private static final String[] TRANSFER_ROW={"id","wire","way","address","name","state","at","revision","tried","tries","seen"};
    private static final String[] LOOSE_ROW={"id","batch","theirs","name","kind","bytes","manifest","here","relay","tried","tries","moved"};

    private Transfer transferFrom(Cursor c){return transferFrom(c,true);}

    /** @param moved whether the files that have moved to Home are among its files: for what is said to the sender, not for a list */
    private Transfer transferFrom(Cursor c,boolean moved) {
        Transfer one=new Transfer(c.getString(0),c.getString(1),"out".equals(c.getString(2)),c.getString(3),c.getString(4),
            c.getInt(5),c.getLong(6),c.getLong(7),c.getLong(8),c.getInt(9),c.getInt(10)==1);
        try(Cursor f=getReadableDatabase().query("transferred",LOOSE_ROW,moved?"batch=?":"batch=? AND moved=0",new String[]{one.id},null,null,"rowid ASC")) {
            while(f.moveToNext())one.files.add(looseFrom(f));
        }
        return one;
    }
    private static Loose looseFrom(Cursor c) {
        Loose one=new Loose(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getLong(5),c.getString(6),
            c.getInt(7)==1,c.getInt(8)==1,c.getLong(9),c.getInt(10));
        one.moved=whole(c,"moved",0)==1;
        return one;
    }

    /**
     * A sending made here, of files already copied in under their ids ({@link #opening}, then the bytes at
     * {@link #fileFor}). Nothing goes yet: it is made ready and offered in the next round of file work.
     *
     * @return its id
     */
    String sendFiles(String address,String name,List<Held> files) {
        String id=UUID.randomUUID().toString();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues t=new ContentValues();
            t.put("id",id);t.put("wire",UUID.randomUUID().toString());t.put("way","out");t.put("address",address);t.put("name",name);
            t.put("state",Drop.SENDING);t.put("at",System.currentTimeMillis());t.put("revision",1);t.put("seen",1);
            db.insert("transfers",null,t);
            for(Held file:files) {
                ContentValues f=new ContentValues();
                f.put("id",file.id);f.put("batch",id);f.put("theirs",file.id);f.put("name",file.name);f.put("kind",file.kind);
                f.put("bytes",file.bytes);f.put("here",1);
                db.insert("transferred",null,f);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return id;
    }

    /**
     * Every sending to show, newest first. A received one that was refused, or whose files have all been deleted or
     * put in notes, is kept only to answer the sender if it offers again, and is not shown. Nor is a received file that
     * has come: it is kept on Home (see {@link #looseArrived}), so a received sending lists only what is still to come,
     * and one that has all come is not listed at all.
     */
    List<Transfer> transfers() {
        List<Transfer> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("transfers",TRANSFER_ROW,null,null,null,null,"at DESC")) {
            while(c.moveToNext()) {
                Transfer one=transferFrom(c,false);
                if(!one.out&&(one.state==Drop.REFUSED||one.files.isEmpty()))continue;
                all.add(one);
            }
        }
        return all;
    }

    /**
     * What this device sent to others, newest first, each with where it stands: what ⋮ → Sent files lists now that the
     * drop box has gone (docs/HOME.md, decision 20). Every sending made here, delivered, refused or still going.
     */
    List<Transfer> sentFiles() {
        List<Transfer> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("transfers",TRANSFER_ROW,"way='out'",null,null,null,"at DESC")) {
            while(c.moveToNext())all.add(transferFrom(c));
        }
        return all;
    }

    /** One sending by its id here, or null. */
    Transfer transfer(String id) {
        try(Cursor c=getReadableDatabase().query("transfers",TRANSFER_ROW,"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?transferFrom(c):null;
        }
    }

    /** One sending by the id it travels under, the device at the other end, and which way it goes; or null. */
    Transfer transferOnTheWire(String wire,String address,boolean out) {
        try(Cursor c=getReadableDatabase().query("transfers",TRANSFER_ROW,"wire=? AND address=? AND way=?",
                new String[]{wire,address,out?"out":"in"},null,null,null,"1")) {
            return c.moveToFirst()?transferFrom(c):null;
        }
    }

    /** What is to be offered now, and what is to be fetched: the sendings whose turn it is. */
    List<Transfer> transfersDue(long now) {
        List<Transfer> due=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("transfers",TRANSFER_ROW,"(way='out' AND state IN (?,?)) OR (way='in' AND state=?)",
                new String[]{""+Drop.SENDING,""+Drop.WAITING,""+Drop.FETCHING},null,null,"at ASC")) {
            while(c.moveToNext()) {
                Transfer one=transferFrom(c);
                if(one.out){if(Drop.due(one.tried,one.tries,now))due.add(one);continue;}
                for(Loose file:one.files)if(!file.here&&Drop.due(file.tried,file.tries,now)){due.add(one);break;}
            }
        }
        return due;
    }

    /**
     * The sendings made here for one device, tried again at once: it has just said it takes files.
     *
     * @return whether there were any
     */
    boolean wakeSendings(String address) {
        getWritableDatabase().execSQL("UPDATE transfers SET tried=0,tries=0 WHERE way='out' AND address=? AND state IN (?,?)",
            new Object[]{address,Drop.SENDING,Drop.WAITING});
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transfers WHERE way='out' AND address=? AND state IN (?,?)",
                new String[]{address,""+Drop.SENDING,""+Drop.WAITING})) {
            return c.moveToFirst()&&c.getInt(0)>0;
        }
    }

    /** A file of a sending made here, ready: where its pieces are, from now. */
    void loosePublished(String file,String manifest) {
        getWritableDatabase().execSQL("UPDATE transferred SET manifest=?,relay=0,tried=?,tries=0 WHERE id=?",new Object[]{manifest,System.currentTimeMillis(),file});
    }

    /** Offered, or tried and not reachable: waiting for their answer either way, and tried again on the clock. */
    void offered(String id) {
        getWritableDatabase().execSQL("UPDATE transfers SET state=?,tried=?,tries=tries+1 WHERE id=? AND way='out' AND state IN (?,?)",
            new Object[]{Drop.WAITING,System.currentTimeMillis(),id,Drop.SENDING,Drop.WAITING});
    }

    /**
     * They cannot get the files from where the offer said: the pieces go up to a relay, and the sending is offered
     * again, as a later offer. Not while it went up to a relay a moment ago, when the fault is more likely theirs.
     *
     * @return whether it is to go again
     */
    boolean offerAgain(String id,long revision) {
        Transfer one=transfer(id);
        if(one==null||!one.out||!Drop.goingOn(one.state)||revision!=one.revision)return false;
        boolean fresh=false;
        for(Loose file:one.files)if(file.here&&!file.manifest.isEmpty()&&upToRelayLately(file))fresh=true;
        if(fresh)return false;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.execSQL("UPDATE transferred SET relay=1,tried=0,tries=0 WHERE batch=? AND here=1",new Object[]{id});
            db.execSQL("UPDATE transfers SET revision=revision+1,tried=0,tries=0 WHERE id=?",new Object[]{id});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return true;
    }

    /** Relays were asked to hold a file's pieces within the last few minutes. Kept for this run only. */
    private static final Map<String,Long> RELAYED=new java.util.concurrent.ConcurrentHashMap<>();
    void wentToRelays(String file){RELAYED.put(file,System.currentTimeMillis());}
    private static boolean upToRelayLately(Loose file) {
        Long at=RELAYED.get(file.id);long now=System.currentTimeMillis();
        return at!=null&&now>=at&&now-at<Enclosure.FRESH;
    }

    /**
     * An offer that arrived, written down: a new sending, from a device paired here and in the state {@link
     * Drop#arriving} decided; or a later offer of one already here, whose files it says are somewhere new. Every
     * file gets an id made here, never the sender's: an id is a file's name in the pad's own folder, and a sender
     * choosing it could land on a file that is already there.
     *
     * @return the sending as it now is, or null where an offer older than one already taken changed nothing
     */
    Transfer offerArrived(String from,String name,String wire,long revision,List<Enclosure.Listed> files,int state) {
        Transfer was=transferOnTheWire(wire,from,false);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            if(was==null) {
                String id=UUID.randomUUID().toString();
                ContentValues t=new ContentValues();
                t.put("id",id);t.put("wire",wire);t.put("way","in");t.put("address",from);t.put("name",name);t.put("state",state);
                t.put("at",System.currentTimeMillis());t.put("revision",revision);t.put("seen",0);
                db.insert("transfers",null,t);
                for(Enclosure.Listed one:files) {
                    ContentValues f=new ContentValues();
                    f.put("id",UUID.randomUUID().toString());f.put("batch",id);f.put("theirs",one.id);f.put("name",Attachment.named(one.name));
                    f.put("kind",Attachment.kind(one.kind));f.put("bytes",one.bytes);f.put("manifest",one.manifest);
                    db.insert("transferred",null,f);
                }
            } else if(revision>was.revision) {
                for(Enclosure.Listed one:files)
                    db.execSQL("UPDATE transferred SET manifest=?,tried=0,tries=0 WHERE batch=? AND theirs=? AND here=0",new Object[]{one.manifest,was.id,one.id});
                db.execSQL("UPDATE transfers SET revision=? WHERE id=?",new Object[]{revision,was.id});
            } else {db.setTransactionSuccessful();return null;}
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return transferOnTheWire(wire,from,false);
    }

    /**
     * A received file's bytes, kept the way any file is: sealed on the way in while the notebook has a lock, and
     * marked here only once they are in place.
     *
     * <p>And kept on Home, new until it is opened (docs/HOME.md, decision 6): a file on Home under the same id, saying
     * which device it came from, written in the same transaction as the sending hears it is here. The sending goes on
     * counting it - it is how the device that sent it is told every file has come - but no list shows it there again.
     *
     * @return false where it is no longer wanted - the sending refused, or the file deleted - and nothing is kept
     */
    boolean looseArrived(Loose one,byte[] plain) throws java.io.IOException {
        if(!Enclosure.plainId(one.id))return false;
        if(weight()+plain.length>Attachment.PLENTY)throw new java.io.IOException("Remove some big files to make room: this pad has no room for more.");
        File kept=fileFor(one.id), part=new File(shed(),one.id+".part");
        byte[] key=fileKey.get();
        // Packed, never shrunk, as a file fetched for a note is (decision 112).
        byte[] stored=Shrink.packed(plain);if(stored==null)stored=plain;
        try(java.io.OutputStream out=new java.io.BufferedOutputStream(new java.io.FileOutputStream(part))) {
            if(key!=null)Sealed.seal(key,new java.io.ByteArrayInputStream(stored),out);else out.write(stored);
        } catch(java.io.IOException e){part.delete();throw e;}
        boolean wanted=false;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            String from="",name=one.name,kind=one.kind;
            try(Cursor c=db.rawQuery("SELECT f.id,t.address,f.name,f.kind FROM transferred f JOIN transfers t ON t.id=f.batch"
                    +" WHERE f.id=? AND f.here=0 AND t.state=? AND t.way='in'",new String[]{one.id,""+Drop.FETCHING})) {
                wanted=c.moveToFirst();
                if(wanted){from=c.getString(1);name=c.getString(2);kind=c.getString(3);}
            }
            if(wanted&&file(one.id)!=null)wanted=false;
            if(wanted) {
                if(kept.exists()||!part.renameTo(kept))throw new java.io.IOException("The file could not be put in place.");
                db.execSQL("UPDATE transferred SET here=1,moved=1,bytes=? WHERE id=?",new Object[]{plain.length,one.id});
                long now=System.currentTimeMillis();
                ContentValues v=new ContentValues();
                v.put("id",one.id);v.put("note",Things.HOME);v.put("held",heldAs(Branch.Kind.COLLECTION));v.put("name",Attachment.named(name));
                v.put("kind",Attachment.kind(kind));v.put("bytes",plain.length);v.put("added",now);v.put("place",-now);
                v.put("origin",from==null?"":from);v.put("fresh",1);
                // Sent here on purpose, it is shown in Shared with me, not loose on Home (decision 122), from this owner's own
                // devices too (the owner, 2026-12-01: "even from my devices when something is shared it should go in the shared
                // with me folder", of a file sent to a device). Settings that send Shared with me to Home leave it there.
                boolean mine=mineDevice(from==null?"":from,"");
                String place="";
                {String to=sharedWithMe();if(to!=null&&!to.isEmpty())place=to;}
                v.put("theirs",mine?0:1);v.put("shown",place);
                if(db.insert("files",null,v)<0)throw new java.io.IOException("The file could not be kept on Home.");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            if(!wanted)part.delete();
        }
        return wanted;
    }

    /** A received file not fetched this time. @return how many times it has not been */
    int looseFailed(String file) {
        getWritableDatabase().execSQL("UPDATE transferred SET tried=?,tries=tries+1 WHERE id=?",new Object[]{System.currentTimeMillis(),file});
        try(Cursor c=getReadableDatabase().query("transferred",new String[]{"tries"},"id=?",new String[]{file},null,null,null,"1")) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /** Where a sending now stands. */
    void settle(String id,int state){getWritableDatabase().execSQL("UPDATE transfers SET state=? WHERE id=?",new Object[]{state,id});}

    /**
     * A sending made here, finished with - delivered, or refused: the copies kept to send it are let go. The rows
     * stay, so the list can go on saying what went and to whom.
     *
     * @return where its pieces were, so they can be let go too
     */
    List<String> sentAndDone(String id) {
        List<String> pieces=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("transferred",new String[]{"manifest"},"batch=? AND manifest<>''",new String[]{id},null,null,null)) {
            while(c.moveToNext())pieces.add(c.getString(0));
        }
        getWritableDatabase().execSQL("UPDATE transferred SET here=0,manifest='' WHERE batch=?",new Object[]{id});
        sweep();
        return pieces;
    }

    /**
     * A sending taken off the list: one made here stops being offered, and its copies and pieces go; a received one
     * goes with every file still in it. What was received is remembered as refused if it had not come, so an offer
     * that comes again is answered rather than asked about again.
     *
     * @return where the pieces of what was being sent were, to be let go
     */
    List<String> forgetTransfer(String id) {
        Transfer one=transfer(id);
        if(one==null)return new ArrayList<>();
        List<String> pieces=new ArrayList<>();
        for(Loose file:one.files)if(one.out&&!file.manifest.isEmpty())pieces.add(file.manifest);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            // Not what has come already: that is kept on Home now, and is taken away from there, not from here.
            db.delete("transferred",one.out?"batch=?":"batch=? AND moved=0",new String[]{id});
            if(one.out)db.delete("transfers","id=?",new String[]{id});
            else if(one.state!=Drop.HERE)db.execSQL("UPDATE transfers SET state=? WHERE id=?",new Object[]{Drop.REFUSED,id});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        sweep();
        return pieces;
    }

    /**
     * One received file, deleted: its row, then its bytes. The sending stays behind it, to answer an offer again. One
     * kept on Home now is deleted there, as any file is (see {@link #drop}).
     */
    void deleteLoose(String file) {
        Held kept=file(file);
        if(kept!=null&&kept.held!=Branch.Kind.PAGE&&home(kept.note)){drop(file);return;}
        getWritableDatabase().delete("transferred","id=? AND moved=0",new String[]{file});
        sweep();
    }

    /**
     * A received file put in a note: it becomes that note's attachment, the same bytes under the same id, and is no
     * longer among the received files. From here it is a file of the note, and goes wherever the note goes. One kept on
     * Home is moved from there (see {@link #moveInto}).
     */
    void intoNote(String file,String note) {
        if(get(note)==null)throw new IllegalStateException("That note is not here any more.");
        if(file(file)!=null){moveFile(file,note);return;}
        Loose one=loose(file);
        if(one==null||!one.here)throw new IllegalStateException("That file is not here any more.");
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            keep(db,new Held(one.id,note,one.name,one.kind,one.bytes,System.currentTimeMillis()));
            db.delete("transferred","id=?",new String[]{file});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * The sending a received file came in, by the file's id - wherever the file is kept now - or null for one that did not
     * come on its own: who sent it, under the name they had then, and when it came.
     */
    Transfer sendingOf(String file) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t.id FROM transferred f JOIN transfers t ON t.id=f.batch WHERE f.id=? AND t.way='in'",
                new String[]{file})) {
            return c.moveToFirst()?transfer(c.getString(0)):null;
        }
    }

    /** One file of a sending that is still among the received, by its id here, or null. One kept on Home is not. */
    Loose loose(String file) {
        try(Cursor c=getReadableDatabase().query("transferred",LOOSE_ROW,"id=? AND moved=0",new String[]{file},null,null,null,"1")) {
            return c.moveToFirst()?looseFrom(c):null;
        }
    }

    /**
     * What is new among the received: sendings waiting for an answer, and ones that came and have not been looked at
     * with a file still among them. A file that came is new on Home instead, until it is opened (see {@link #freshOnHome}).
     */
    int freshTransfers() {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transfers t WHERE t.way='in' AND (t.state=? OR (t.state=? AND t.seen=0)) "
                +"AND EXISTS (SELECT 1 FROM transferred f WHERE f.batch=t.id AND f.moved=0)",new String[]{""+Drop.ASKING,""+Drop.HERE})) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /** How many received files are here, each of them in no note and not yet on Home. */
    int looseHere() {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transferred f JOIN transfers t ON t.id=f.batch "
                +"WHERE t.way='in' AND t.state=? AND f.here=1 AND f.moved=0",new String[]{""+Drop.HERE})) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /**
     * Whether the drop box is shown: once a device is paired here, which is what files can come from, or once
     * anything has been sent either way.
     */
    boolean dropBoxShown() {
        for(Contact one:addresses())if(one.paired())return true;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM transfers LIMIT 1",null)){return c.moveToFirst();}
    }

    /** The received files have been looked at. */
    void transfersSeen(){getWritableDatabase().execSQL("UPDATE transfers SET seen=1 WHERE way='in' AND state=?",new Object[]{Drop.HERE});}

    /** A kept file by its id, whether a note's or one received on its own. What lends and opens files asks this. */
    Held keptFile(String id) {
        Held held=file(id);
        if(held!=null)return held;
        Loose one=loose(id);
        return one!=null&&one.here?one.held():null;
    }

    /**
     * Every file whose bytes are kept here, received ones included: what is sealed when the lock goes on and opened
     * when it comes off. A backup carries only {@link #everyFile} - received files once they are kept on Home, and not
     * the few of a sending still coming, which belong to nothing yet.
     */
    List<Held> everyFileKept() {
        List<Held> all=everyFile();
        // Not one kept on Home as well: it is among every file already, and sealing it twice would lock it for good.
        try(Cursor c=getReadableDatabase().query("transferred",LOOSE_ROW,"here=1 AND moved=0",null,null,null,null)) {
            while(c.moveToNext())all.add(looseFrom(c).held());
        }
        return all;
    }

    @Override public void onCreate(SQLiteDatabase db) { for(String statement:SchemaMigrations.create())db.execSQL(statement); }
    // SQLiteOpenHelper runs this inside a transaction: a step that fails leaves the old schema and notes intact.
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next) {
        // A step that moves something checks itself (docs/HOME.md, decision 11): the move to notes and collections, and
        // received files moving to Home. What it must leave as it found it is counted before and after, inside this same
        // transaction, and any difference throws: the whole upgrade is rolled back and the notebook stays where it was,
        // which the build before opens as it was. Counted on the database being upgraded, never through the helper, which
        // is still opening it.
        int at=old;
        for(SchemaMigrations.Checked step:SchemaMigrations.CHECKED) {
            if(at>step.from||next<=step.from)continue;
            steps(db,at,step.from);
            long[] before=counts(db,step.before);
            steps(db,step.from,step.from+1);
            long[] after=counts(db,step.after);
            String differs=SchemaMigrations.differs(step.counted,before,after);
            // One sentence per step, said whole in the language in use; only the counts and the build's name go in it.
            if(differs!=null)throw new IllegalStateException(Say.t(step.refused,differs,Say.t(SchemaMigrations.stillOpens(old))));
            // Numbers only: never a name or a word of a note.
            android.util.Log.i("Mininotes/Store",step.done+": "+SchemaMigrations.counted(step.counted,after));
            at=step.from+1;
        }
        steps(db,at,next);
    }
    private static void steps(SQLiteDatabase db,int old,int next){for(String statement:SchemaMigrations.upgrade(old,next))db.execSQL(statement);}
    private static long[] counts(SQLiteDatabase db,String[] asks) {
        long[] counted=new long[asks.length];
        for(int at=0;at<asks.length;at++)try(Cursor c=db.rawQuery(asks[at],null)){counted[at]=c.moveToFirst()?c.getLong(0):-1;}
        return counted;
    }
    @Override public void onDowngrade(SQLiteDatabase db,int old,int next) { throw new IllegalStateException("This notebook was written by a newer version of Mininotes"); }

    // ---- pages -------------------------------------------------------------------------------------------

    void save(Note n){save(getWritableDatabase(),n);}

    /**
     * The open page written down — unless the note has moved on since the page last looked.
     *
     * <p>A page is a copy of a note, and a note can be given something newer while the page is open: it
     * arrives on the node's thread, not on the page's. Written regardless, the page's older copy goes back
     * over what arrived, a revision higher, and is then sent on as the newer of the two. So the writing
     * checks first, in the same transaction, and where the notebook is ahead it writes nothing and says so:
     * the page puts the two together and tries again.
     *
     * @param seen the revision the page was holding before this writing
     * @return false where the notebook holds something the page has not seen, and nothing was written
     */
    boolean saveFrom(Note n,long seen) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            try(Cursor c=db.query("notes",new String[]{"revision","colour"},"id=?",new String[]{n.id},null,null,null,"1")) {
                if(c.moveToFirst()&&c.getLong(0)>seen)return false;
                // The colour is the notebook's, not the page's: only choosing one decides it, and one that arrived from
                // another device (decision 108) moves no count, so a page opened before it must not write the old one back.
                if(c.moveToFirst())n.colour=c.getInt(1);
            }
            save(db,n);
            db.setTransactionSuccessful();
            return true;
        } finally {db.endTransaction();}
    }

    /** The same, inside a transaction somebody else opened: a restore is one piece of work or none. */
    void save(SQLiteDatabase db,Note n) {
        // A list row holds a truncated body; writing one back would silently cut the page down to its preview.
        if(!n.complete)throw new IllegalStateException("Refusing to save a note that was only partially read");
        // The guard at the door (the owner, 2026-10-06; decision 114): a private code and the rest of its line are never
        // written down in an ordinary note, whoever wrote it and however it came. Taken out of the note handed in too, so
        // whoever saved it holds what was kept.
        n.title=PrivateCode.scrub(n.title);n.body=PrivateCode.scrub(n.body);
        // Who wrote what, worked out before the row is replaced, from what it said until now: see Writers.
        String body=n.body==null?"":n.body;
        Writers runs=n.writers!=null&&n.writers.length()==body.length()?n.writers:null;
        if(runs==null) {
            String was=null;
            try(Cursor c=db.query("notes",new String[]{"body"},"id=?",new String[]{n.id},null,null,null,"1")) {
                if(c.moveToFirst())was=c.getString(0);
            }
            if(was==null||!was.equals(body))runs=Writers.arrived(was,was==null?null:writersOf(db,n.id,was),body,n.by);
        }
        ContentValues v=new ContentValues();v.put("id",n.id);v.put("title",n.title);v.put("body",n.body);v.put("notebook",n.notebook);
        // A note on Home is written the one way Home is written, whichever way it was named, so every list of Home finds it.
        v.put("book",home(n.book)?Things.HOME:n.book);v.put("pinned",n.pinned?1:0);v.put("deleted",n.deleted?1:0);v.put("updated",n.updated);
        // Saving replaces the whole row, so the place has to be written back or every edit would reshuffle the book.
        v.put("place",n.place);v.put("archived",n.archived?1:0);v.put("colour",n.colour);v.put("rung",n.rung);v.put("lines",n.lines?1:0);
        v.put("revision",n.revision);v.put("theirs",n.theirs?1:0);v.put("origin",n.origin);
        v.put("writes",n.writes?1:0);
        // What Home shows of a note - its icon, its picture, its place in the dock - is not the page's to say, and the row
        // is replaced whole: what it had is carried over. The dock only while it is a favourite.
        // And how strongly its colour lands here (decision 107), which is this device's and no page's to say either; and when
        // its colour and its strength were last decided (decision 108), which only deciding them moves.
        // And whether it waits to be accepted here (decision 109): written in again, by them or by a save, it still waits.
        try(Cursor c=db.query("notes",new String[]{"icon","image","dock","tone","colourDecided","toneDecided","accepted","helpOnOpen","helpTo","helpWords","shown",
                "until","pause","cell","page","myicon","myimage","touched","docked","arrived","book"},"id=?",new String[]{n.id},null,null,null,"1")) {
            if(c.moveToFirst()){v.put("icon",c.getString(0));v.put("image",c.getString(1));v.put("dock",n.pinned?c.getInt(2):0);v.put("tone",c.getInt(3));
                v.put("colourDecided",c.getLong(4));v.put("toneDecided",c.getLong(5));v.put("accepted",c.getInt(6));
                // And whether it sends a help request when opened, to whom, and with what words (decision 113): this
                // device's, kept when the page is written in again.
                v.put("helpOnOpen",c.getInt(7));v.put("helpTo",c.getString(8));v.put("helpWords",c.getString(9));
                // Where it is shown here, Shared with me included (decision 122): the page is replaced whole, and that
                // place is this device's, so a later writing must not put it back on Home.
                if(!c.isNull(10))v.put("shown",c.getString(10));
                // And when it is to be gone (Temp), how long it waits before it is sent, where it stands on Home, the icon
                // and picture this device gave it, and when it was last opened: none of them the page's to say, each set
                // by its own doing. Written in again, a note made from Temp's + was no longer temporary, and went to the
                // owner's phones as an ordinary note, onto Home rather than into Temp (the owner, 2026-10-11).
                v.put("until",c.getLong(11));v.put("pause",c.getInt(12));v.put("cell",c.getInt(13));v.put("page",c.getInt(14));
                v.put("myicon",c.getString(15));v.put("myimage",c.getString(16));v.put("touched",c.getLong(17));
                // And its place in this device's dock, which is not the page's either (decision 190).
                v.put("docked",c.getInt(18));
                // And when it came to where it is: a save keeps that date, a save that moves it leaves it to the trigger (decision 336).
                String wasIn=c.getString(20);
                if(home(wasIn)?home(n.book):wasIn.equals(n.book))v.put("arrived",c.getLong(19));}
            // New here, in a temporary folder: temporary with it, as what was in it when it was made temporary is (the owner,
            // 2026-10-11: "the setting at a level like the folder should apply at everything in it"; decision 152).
            else{long folder=untilIn(db,n.book);if(folder>0)v.put("until",folder);
                // And its folder's colour, strength and icon, until it is given its own (the owner, 2026-10-11; decision 153).
                // Never decided here, so a look decided anywhere is taken over it, and a change to the folder's follows.
                Object[] look=folderLook(db,n.book);
                if(look!=null){if(n.colour==Tint.NONE)v.put("colour",(Integer)look[0]);v.put("tone",(Integer)look[1]);v.put("icon",(String)look[2]);}}
        }
        if(db.insertWithOnConflict("notes",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)throw new IllegalStateException("Could not save the note");
        if(runs!=null)keepWriters(db,n.id,body,runs);
    }

    // ---- who wrote what, on this device only ---------------------------------------------------------------------

    /**
     * Who wrote each letter of a note, for the text it says now. Runs kept for another text - the note written by
     * something that did not keep them, or a notebook put back from a backup - are nobody's rather than drawn over
     * words they are not about.
     */
    Writers writersOf(String note,String body){return writersOf(getReadableDatabase(),note,body==null?"":body);}

    private Writers writersOf(SQLiteDatabase db,String note,String body) {
        try(Cursor c=db.query("writers",new String[]{"runs","trace"},"note=?",new String[]{note},null,null,null,"1")) {
            if(c.moveToFirst()&&Arriving.trace(body).equals(c.getString(1)))return Writers.read(c.getString(0),body.length());
        }
        return Writers.unknown(body.length());
    }

    /** Kept with the trace of the text they are about; a note nobody known wrote in keeps no row at all. */
    private void keepWriters(SQLiteDatabase db,String note,String body,Writers runs) {
        String kept=runs.write();
        if(kept==null){db.delete("writers","note=?",new String[]{note});return;}
        ContentValues v=new ContentValues();v.put("note",note);v.put("runs",kept);v.put("trace",Arriving.trace(body));
        if(db.insertWithOnConflict("writers",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)throw new IllegalStateException("Could not save the note");
    }

    /**
     * Who a device's writing is: you, for any device of yours; anybody else by the key they sign with, which is the
     * same on every device that knows them; by their address only where no key is known.
     */
    String writerOf(String address) {
        if(address==null||address.isEmpty())return Writers.UNKNOWN;
        Contact known=address(address);
        if(known!=null&&known.mine)return Writers.ME;
        String key=keyOf(address);
        if(key.isEmpty())return Writers.byAddress(address);
        Contact same=byKey(key);
        return same!=null&&same.mine?Writers.ME:Writers.byKey(key);
    }

    /** The colours writers are drawn in here: yours, those you gave others, and which writers are devices of yours. */
    Writers.Palette palette() {
        Map<String,Integer> chosen=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("inks",new String[]{"writer","colour"},null,null,null,null,null)) {
            while(c.moveToNext())chosen.put(c.getString(0),c.getInt(1));
        }
        Integer mine=chosen.remove(Writers.ME);
        java.util.Set<String> own=new java.util.HashSet<>();
        for(Contact one:addresses()) {
            if(!one.mine)continue;
            own.add(Writers.byAddress(one.address));
            if(one.signing.length>0)own.add(Writers.byKey(canonical(one.signing)));
        }
        Map<String,Integer> said=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("said_inks",new String[]{"writer","colour"},"writer<>?",new String[]{Writers.ME},null,null,null)) {
            while(c.moveToNext())said.put(c.getString(0),c.getInt(1));
        }
        return new Writers.Palette(mine==null?Tint.NONE:mine,chosen,own,said);
    }

    /** The colour this device's owner chose for themselves, and when: {colour, at}; at is 0 where they never chose. */
    long[] myInk() {
        try(Cursor c=getReadableDatabase().query("said_inks",new String[]{"colour","at"},"writer=?",new String[]{Writers.ME},null,null,null,"1")) {
            return c.moveToFirst()?new long[]{c.getInt(0),c.getLong(1)}:new long[]{Tint.NONE,0L};
        }
    }

    /**
     * The colour somebody chose for themselves, as a note of theirs said it: kept where it is newer than what is kept. From
     * another of the owner's own devices it is the owner's own colour, taken here too where it was chosen later.
     *
     * @return whether anything changed
     */
    boolean inkSaid(Contact from,int colour,long at) {
        if(from==null||at<=0||colour<0||colour>=Tint.count())return false;
        String writer=from.mine?Writers.ME:writerOf(from.address);
        if(writer==null||writer.isEmpty())return false;
        SQLiteDatabase db=getWritableDatabase();
        try(Cursor c=db.query("said_inks",new String[]{"colour","at"},"writer=?",new String[]{writer},null,null,null,"1")) {
            if(c.moveToFirst()&&(c.getLong(1)>=at))return false;
        }
        ContentValues v=new ContentValues();v.put("writer",writer);v.put("colour",colour);v.put("at",at);
        db.insertWithOnConflict("said_inks",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        if(Writers.ME.equals(writer)) {
            ContentValues mine=new ContentValues();mine.put("writer",Writers.ME);mine.put("colour",colour);
            db.insertWithOnConflict("inks",null,mine,SQLiteDatabase.CONFLICT_REPLACE);
        }
        return true;
    }

    /**
     * A writer's colour chosen on this device. Yours can be {@link Tint#NONE}, the ordinary ink; for anybody else it
     * takes back the colour you gave them, and they are in their own again.
     */
    void chooseInk(String writer,int colour) {
        if(writer==null||writer.isEmpty())return;
        SQLiteDatabase db=getWritableDatabase();
        if(!Tint.known(colour)&&!writer.equals(Writers.ME)){db.delete("inks","writer=?",new String[]{writer});return;}
        ContentValues v=new ContentValues();v.put("writer",writer);v.put("colour",Tint.known(colour)?colour:Tint.NONE);
        if(db.insertWithOnConflict("inks",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)throw new IllegalStateException("Could not keep that colour");
        // Your own goes with your notes from now on, saying when it was chosen, so everybody draws you in it.
        if(writer.equals(Writers.ME)) {
            ContentValues said=new ContentValues();said.put("writer",Writers.ME);said.put("colour",Tint.known(colour)?colour:Tint.NONE);
            said.put("at",System.currentTimeMillis());
            db.insertWithOnConflict("said_inks",null,said,SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    // ---- every version a note has had ---------------------------------------------------------------------

    /** One version of a note: what it said, when it was kept, and where it came from. */
    static final class Version {
        final String id,note,title,body,source; final long revision,at;
        Version(String id,String note,long revision,long at,String source,String title,String body) {
            this.id=id;this.note=note;this.revision=revision;this.at=at;this.source=source;
            this.title=title;this.body=body;
        }
        /** Empty for this phone; otherwise the address it arrived from. */
        boolean ours(){return source.isEmpty();}
    }

    /** How many versions of one note are worth keeping. Text is small; a hundred of them is still small. */
    static final int VERSIONS_KEPT=100;

    /**
     * Keeps what a note says now, if it is not already the last thing kept. Called when an editing session
     * ends and when something arrives from somebody else, so the list reads as the note's history rather
     * than as a keystroke log.
     *
     * @param source empty for this phone, or the address this text came from
     */
    void keepVersion(String note,String source) {
        Note now=get(note);
        if(now==null)return;
        // Never a private code in a version either (decision 114), whatever an older build left in the note.
        now.title=PrivateCode.scrub(now.title);now.body=PrivateCode.scrub(now.body);
        Version last=lastVersion(note);
        if(last!=null&&last.title.equals(now.title)&&last.body.equals(now.body))return;
        ContentValues v=new ContentValues();
        v.put("id",UUID.randomUUID().toString());v.put("note",note);
        v.put("revision",now.revision);v.put("at",System.currentTimeMillis());
        v.put("source",source==null?"":source);v.put("title",now.title);v.put("body",now.body);
        if(getWritableDatabase().insert("versions",null,v)<0)throw new IllegalStateException("Could not keep that version");
        prune(note);
    }

    /** One version written straight down, for text that arrived rather than text that is here. */
    void keepVersion(String note,long revision,String source,String title,String body) {
        title=PrivateCode.scrub(title);body=PrivateCode.scrub(body);
        // The same revision from the same device saying the same words is already the newest version: a note
        // sent again whole - by Sync, or to carry where its files are - adds nothing to its history, and a
        // hundred of those would push out everything that did.
        Version last=lastVersion(note);
        if(last!=null&&last.revision==revision&&(source==null?"":source).equals(last.source)
            &&last.title.equals(title==null?"":title)&&last.body.equals(body==null?"":body))return;
        ContentValues v=new ContentValues();
        v.put("id",UUID.randomUUID().toString());v.put("note",note);
        v.put("revision",revision);v.put("at",System.currentTimeMillis());
        v.put("source",source==null?"":source);v.put("title",title);v.put("body",body);
        if(getWritableDatabase().insert("versions",null,v)<0)throw new IllegalStateException("Could not keep that version");
        prune(note);
    }

    /**
     * The texts this note has said here, newest first, by {@link Arriving#trace}: what it says now, then every
     * version kept. Said with the note when it goes, so a device holding one of them knows that what arrives
     * was written on top of what it has - see {@link Parcel.Sent#history}.
     */
    List<String> history(String note) {
        Note now=get(note);
        List<String> kept=new ArrayList<>(), told=new ArrayList<>();
        // Only as many as could be said: tracing a text reads all of it, and a note may keep a hundred long ones.
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=?",new String[]{note},
                null,null,"at DESC",String.valueOf(Parcel.HISTORY_MOST))) {
            while(c.moveToNext())kept.add(Arriving.trace(c.getString(0)));
        }
        try(Cursor c=getReadableDatabase().query("behind",new String[]{"trace"},"note=?",new String[]{note},
                null,null,"at DESC",String.valueOf(Parcel.HISTORY_MOST))) {
            while(c.moveToNext())told.add(c.getString(0));
        }
        return Behind.history(now==null?null:Arriving.trace(now.body),kept,told,Parcel.HISTORY_MOST);
    }

    /**
     * What a sender said its note held before the text just taken from it, remembered as behind what is here (see
     * {@link Behind}). The newest {@link #BEHIND_KEPT} of a note stay.
     */
    private void behind(SQLiteDatabase db,String note,List<String> history,String nowSays) {
        long at=System.currentTimeMillis();
        // One a sender names again keeps the time it was first heard: where it stands among the others does not move.
        for(String trace:Behind.toKeep(history,Arriving.trace(nowSays),Parcel.HISTORY_MOST))
            db.execSQL("INSERT OR IGNORE INTO behind(note,trace,at) VALUES(?,?,?)",new Object[]{note,trace,at});
        db.execSQL("DELETE FROM behind WHERE note=? AND trace NOT IN (SELECT trace FROM behind WHERE note=? ORDER BY at DESC LIMIT ?)",
            new Object[]{note,note,BEHIND_KEPT});
    }
    static final int BEHIND_KEPT=200;

    /**
     * Every text this note has said or been sent here, by {@link Arriving#trace}, leaving out what it says now.
     * Each was weighed when it came, and is in the note or kept under Versions: the same words arriving again from
     * somebody else are behind what is here. And every text a sender said its note held before one taken from it
     * (see {@link Behind}): this device never held those, and they are behind what is here all the same.
     */
    private java.util.Set<String> heldHere(String note) {
        java.util.Set<String> out=new java.util.HashSet<>();
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=?",new String[]{note},
                null,null,null)) {
            while(c.moveToNext())out.add(Arriving.trace(c.getString(0)));
        }
        try(Cursor c=getReadableDatabase().query("behind",new String[]{"trace"},"note=?",new String[]{note},
                null,null,null)) {
            while(c.moveToNext())out.add(c.getString(0));
        }
        return out;
    }

    /** The versions of a note, newest first. */
    List<Version> versions(String note) {
        List<Version> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("versions",null,"note=?",new String[]{note},null,null,"at DESC")) {
            while(c.moveToNext())all.add(readVersion(c));
        }
        return all;
    }

    Version version(String id) {
        try(Cursor c=getReadableDatabase().query("versions",null,"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?readVersion(c):null;
        }
    }

    private Version lastVersion(String note) {
        try(Cursor c=getReadableDatabase().query("versions",null,"note=?",new String[]{note},null,null,"at DESC","1")) {
            return c.moveToFirst()?readVersion(c):null;
        }
    }

    private static Version readVersion(Cursor c) {
        return new Version(c.getString(c.getColumnIndexOrThrow("id")),c.getString(c.getColumnIndexOrThrow("note")),
            c.getLong(c.getColumnIndexOrThrow("revision")),c.getLong(c.getColumnIndexOrThrow("at")),
            c.getString(c.getColumnIndexOrThrow("source")),c.getString(c.getColumnIndexOrThrow("title")),
            c.getString(c.getColumnIndexOrThrow("body")));
    }

    /**
     * The newest written on this device itself, kept whatever arrives after them: copies from elsewhere, however many,
     * never push out what was written here (the Pro, 2026-11-04, was handed hundreds in one morning).
     */
    static final int OWN_VERSIONS_KEPT=30;

    /** The oldest beyond what is kept are dropped: a note's history is long, not endless. */
    private void prune(String note) {
        getWritableDatabase().execSQL(
            "DELETE FROM versions WHERE note=? AND id NOT IN (SELECT id FROM versions WHERE note=? ORDER BY at DESC LIMIT ?)"
                +" AND id NOT IN (SELECT id FROM versions WHERE note=? AND source='' ORDER BY at DESC LIMIT ?)",
            new Object[]{note,note,VERSIONS_KEPT,note,OWN_VERSIONS_KEPT});
    }

    /**
     * What this note said at the revision this phone and that address last both had: the text a merge is
     * made against.
     *
     * <p>Exactly that revision where it was kept, and it is kept: what is sent is written down as a
     * version when it goes, and what arrives is written down as it arrives. Two phones count their own
     * revisions, so the same number can name two different texts — which is why this asks for the one
     * that was this phone's own or came from that address, and not for anybody's. Only where neither was
     * kept does it fall back to the nearest thing before.
     */
    String textAt(String note,long revision,String address) {
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},
                "note=? AND revision=? AND (source='' OR source=?)",
                new String[]{note,String.valueOf(revision),address==null?"":address},null,null,"at DESC","1")) {
            if(c.moveToFirst())return c.getString(0);
        }
        return textAt(note,revision);
    }

    /** Whether a version is kept at exactly this revision, from here or from that address. */
    private boolean exactAt(String note,long revision,String address) {
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"id"},"note=? AND revision=? AND (source='' OR source=?)",
                new String[]{note,String.valueOf(revision),address==null?"":address},null,null,null,"1")){return c.moveToFirst();}
    }
    private static int lines(String text){return text==null?-1:text.isEmpty()?0:text.split("\n",-1).length;}

    /**
     * What this note said at exactly this revision, kept here as this device's own or as it came from that address; null where
     * no version is kept at that revision. What a change for that address is made against (decision 320): never the nearest
     * text before, which {@link #textAt(String,long,String)} falls back to.
     */
    String keptAt(String note,long revision,String address) {
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=? AND revision=? AND (source='' OR source=?)",
                new String[]{note,String.valueOf(revision),address==null?"":address},null,null,"at DESC","1")) {
            return c.moveToFirst()?PrivateCode.scrub(c.getString(0)):null;
        }
    }

    /**
     * This device's copy of the text a change was made against, found by its SHA-256 (decision 320): the versions at that
     * revision from here or from that address first, then what the note says now, then every version kept. Null where none
     * says it exactly, and then nothing is taken and the whole note is asked for. Found by what it says, not by its number:
     * two devices count their own revisions, and the same number can name two texts.
     */
    String keptAs(String note,long revision,String address,byte[] sha) {
        java.util.Set<String> tried=new java.util.HashSet<>();
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=? AND revision=? AND (source='' OR source=?)",
                new String[]{note,String.valueOf(revision),address==null?"":address},null,null,"at DESC")) {
            while(c.moveToNext()){String one=PrivateCode.scrub(c.getString(0));if(tried.add(one)&&java.util.Arrays.equals(Delta.sha(one),sha))return one;}
        }
        Note now=get(note);
        if(now!=null){String one=PrivateCode.scrub(now.body==null?"":now.body);if(tried.add(one)&&java.util.Arrays.equals(Delta.sha(one),sha))return one;}
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=?",new String[]{note},null,null,"at DESC")) {
            while(c.moveToNext()){String one=PrivateCode.scrub(c.getString(0));if(tried.add(one)&&java.util.Arrays.equals(Delta.sha(one),sha))return one;}
        }
        return null;
    }

    /** Whatever a note said when an address was last given it: the text a merge is weighed against. */
    String textAt(String note,long revision) {
        try(Cursor c=getReadableDatabase().query("versions",new String[]{"body"},"note=? AND revision<=?",
                new String[]{note,String.valueOf(revision)},null,null,"revision DESC, at DESC","1")) {
            return c.moveToFirst()?c.getString(0):null;
        }
    }

    /**
     * A note that arrived from an address, weighed against what is here and written down accordingly. What
     * arrived is always kept as a version whatever happens to the page, so nothing anybody wrote is ever
     * only somewhere else.
     *
     * @param book where a note nobody here has seen before should land
     * @return what was decided, for the app to say out loud
     */
    Arriving.Decision landed(String id,String from,long revision,String title,String body,String book) {
        return landed(id,from,revision,title,body,book,-1L);
    }

    /**
     * @param basedOn the revision the sender believes both phones last had, or -1 where it did not say
     */
    Arriving.Decision landed(String id,String from,long revision,String title,String body,String book,
                             long basedOn) {
        return landed(id,from,revision,title,body,book,basedOn,null);
    }

    /**
     * @param history the texts the sender's note held before, by {@link Arriving#trace}, or null where it did not say
     */
    Arriving.Decision landed(String id,String from,long revision,String title,String body,String book,
                             long basedOn,List<String> history) {
        // What arrives is looked at by the guard first (decision 114): a code from a build before it never sits here, in
        // the note or in a version, and so is never sent on from here either.
        title=PrivateCode.scrub(title);body=PrivateCode.scrub(body);
        // Read and decided inside the transaction that writes it. This runs on the node's thread while
        // the page writes on its own, and a decision made from a note that was written a moment later is
        // a decision about a note that no longer exists.
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            Note here=get(id);
            // The very revision and words already here, sent again (Graphene, 2026-10-17: the same note arriving fifteen times
            // while its answer waited): nothing to weigh, keep or write, only that they have it, so they stop sending it.
            if(here!=null&&here.revision==revision&&here.body!=null&&here.body.equals(body==null?"":body)
                &&(here.title==null?"":here.title).equals(title==null?"":title)) {
                agreedOn(from,id,revision);
                db.setTransactionSuccessful();
                return new Arriving.Decision(Arriving.What.NEWER,here.body,revision,false);
            }
            // What this phone believes they have, and what they say they had: the older of the two.
            long agreedWithThem=here==null?0:lastSeen(id,from);
            long baseRevision=Arriving.agreed(agreedWithThem,basedOn);
            String base=here==null?null:textAt(id,baseRevision,from);
            // What this device believes they last both had, where the sender's list of what it held says so too: merged
            // against, so the sender's saves made before it heard back are nobody's change (Arriving.laterBase). The counts
            // still go by the older agreement.
            String later=here==null||agreedWithThem<=baseRevision||!exactAt(id,agreedWithThem,from)?null
                :Arriving.laterBase(textAt(id,agreedWithThem,from),history);
            if(later!=null)base=later;
            // Where the texts came from, asked before what arrived is kept: see Arriving.weigh.
            boolean theyHadMine=here!=null&&history!=null&&history.contains(Arriving.trace(here.body));
            java.util.Set<String> held=here==null?java.util.Collections.emptySet():heldHere(id);
            boolean iHadTheirs=here!=null&&held.contains(Arriving.trace(body));
            Arriving.Decision said=Arriving.weigh(here==null?null:here.body,here==null?0:here.revision,
                base,baseRevision,body,revision,theyHadMine,iHadTheirs,agreedWithThem);
            boolean stale=here!=null&&Arriving.stale(revision,agreedWithThem);
            // How it was weighed, in counts and never in words: what a text that comes back after it was deleted is traced by
            // (the owner's Live note, 2026-10-14). Whether the text agreed on was found at its own revision, or an older one.
            if(here!=null&&said.what!=Arriving.What.NEW)android.util.Log.i("Mininotes/Weigh",said.what+": here "+here.revision
                +", theirs "+revision+", agreed "+baseRevision+(base==null?" (no text)":later!=null?" (a later text both held)":exactAt(id,baseRevision,from)?"":" (an older text)")
                +(theyHadMine?", they held mine":"")+(iHadTheirs?", I held theirs":"")+(stale?", older than what we agreed on":"")
                +", lines here/base/theirs/result "+lines(here.body)+"/"+lines(base)+"/"+lines(body)+"/"+lines(said.text));
            // What this device says now, kept before anything replaces it, where it is not kept already: a text typed
            // here and replaced by one that arrived was in no version at all (the owner, 2026-11-04).
            if(here!=null&&said.what!=Arriving.What.OLDER&&!here.body.equals(said.text==null?"":said.text)
                &&!held.contains(Arriving.trace(here.body)))
                keepVersion(id,here.revision,"",here.title==null?"":here.title,here.body);
            // What arrived is kept as it arrived, whether or not it is what the page ends up showing. Not a copy older
            // than what both already had: the Pro was handed five hundred of those in one morning, and they pushed
            // the note's own history out of the hundred kept.
            if(!stale)keepVersion(id,revision,from,title==null?"":title,body==null?"":body);
            if(said.what!=Arriving.What.OLDER) {
                Note now=here==null?new Note():here;
                if(here==null){now.id=id;now.book=book;now.theirs=true;now.origin=from;}
                // The title is one word and cannot be put together line by line. Where only they have
                // written, theirs is taken; where both have, this phone keeps what it calls the note and
                // sends that back with everything else, so the two end up agreeing on it.
                String theirs=title==null?"":title;
                if(here==null||said.what!=Arriving.What.MERGED||now.title==null||now.title.trim().isEmpty())
                    now.title=theirs;
                now.body=said.text==null?"":said.text;
                now.revision=said.revision;now.updated=System.currentTimeMillis();
                // What is new here is theirs; what was here keeps whoever wrote it (see Writers).
                now.by=writerOf(from);
                save(db,now);
                // What they say their note held before it is behind what is here now, taken or put together.
                if(history!=null)behind(db,id,history,now.body);
                // New on Home from another person: kept, shown in Shared with me, and shown nowhere until it is accepted
                // (decisions 109 and 122). One from this owner's own device stays on Home and is not asked about.
                if(here==null)shownAsShared(db,"notes",id,from,book);
            }
            // Whoever sent it has it. Where what is kept is exactly what arrived, that is all there is
            // to say, and saying it is what stops this phone "owing" a note straight back to the phone
            // it came from — a message each way for every note, and a line on a page nobody had touched
            // saying it had not been sent. Where the two were put together, what is here now is something
            // they have not seen, and they are owed it.
            if(said.what==Arriving.What.NEW||said.what==Arriving.What.NEWER)agreedOn(from,id,revision);
            db.setTransactionSuccessful();
            return said;
        } finally {db.endTransaction();}
    }

    /**
     * A note that arrived with the collections it stood in.
     *
     * <p>They are built here if this is the first note out of them, named as the sender names them and
     * marked as theirs: from the top of its path down, where the parcel says the path (see {@link Things}),
     * or else its collection and its book, as a 0.1 device says them. Their ids are not reused as they stand
     * - see {@link Parcel#localId} for why a shared note filed under the id it arrived with would land inside
     * your own first collection.
     *
     * <p>A note already here is not moved. Somebody else deciding where your copy of a note lives, every
     * time they touch it, would undo any tidying you had done.
     */
    Arriving.Decision landed(String id,String from,long revision,Parcel.Sent parcel,String fallbackBook) {
        String book=fallbackBook;
        // A note of our own, come back to us. Somebody we shared it with has shared it on, or back, and
        // what arrives describes the shelf it sits on at their end. Ours is where it already is: building
        // their shelf here would leave a second, empty collection of the same name beside our own, which
        // is what happened the first time this was tried.
        Note already=get(id);
        boolean ours=already!=null&&!already.theirs;
        if(!ours&&parcel!=null&&parcel.path!=null) {
            book=pathFrom(from,parcel.path);
        } else if(!ours&&parcel!=null&&!parcel.book.trim().isEmpty()) {
            String collection=shelfFrom(from,parcel.collection,parcel.collectionName,null);
            book=shelfFrom(from,parcel.book,parcel.bookName,
                collection.isEmpty()?collectionOfBook(fallbackBook):collection);
            if(book.isEmpty())book=fallbackBook;
        }
        // A copy this phone may only read is not weighed against anything: see copied.
        boolean copy=already!=null&&already.theirs&&parcel!=null&&!parcel.writes;
        Arriving.Decision said=copy
            ?copied(id,from,revision,parcel.title,parcel.body,book)
            :landed(id,from,revision,parcel==null?"":parcel.title,
                parcel==null?"":parcel.body,book,parcel==null?-1L:parcel.basedOn,parcel==null?null:parcel.history);
        // And its icon and picture, where its path says them: see lookArrived.
        lookArrived(id,already,revision,parcel,copy,said);
        untilArrived(id,already,revision,parcel,copy,said);
        // And its own colour and strength, by when each was decided rather than by its count (decision 108).
        if(parcel!=null&&parcel.looks()&&there("notes",id))
            decidedArrived(Branch.Kind.PAGE,id,parcel.colour,parcel.colourDecided,parcel.tone,parcel.toneDecided);
        if(parcel!=null) {
            // What they say this end may do with it. Said every time, because they can change their mind.
            ContentValues v=new ContentValues();v.put("writes",parcel.writes?1:0);
            getWritableDatabase().update("notes",v,"id=? AND theirs=1",new String[]{id});
            // And where they are now, where the address it first came from is nobody's any more.
            ContentValues now=new ContentValues();now.put("origin",from);
            getWritableDatabase().update("notes",now,
                "id=? AND theirs=1 AND origin NOT IN (SELECT address FROM addresses)",new String[]{id});
        }
        // From one of my devices, or what a code taken up here brings: accepted where it waits (decision 109).
        if(parcel!=null)acceptedThrough(from,Branch.Kind.PAGE,id,topTwo(parcel));
        return said;
    }

    /**
     * A note that arrived for a copy this phone may only read: what they sent is what it says.
     *
     * <p>Nothing here is put together with it. A reader's copy is a copy, and where it says something
     * else - written in on a build that let a reader write, or before they were made one - that is kept
     * as a version, so nothing anybody wrote is only somewhere else, and the page then says what its
     * owner says. See {@link Arriving#copy}.
     */
    private Arriving.Decision copied(String id,String from,long revision,String title,String body,String book) {
        title=PrivateCode.scrub(title);body=PrivateCode.scrub(body);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            Note here=get(id);
            String came=body==null?"":body, called=title==null?"":title;
            Arriving.Decision said=Arriving.copy(here==null?null:here.body,here==null?0:here.revision,
                lastSeen(id,from),came,revision);
            // What this phone's copy said, before it stops saying it.
            if(here!=null&&said.what!=Arriving.What.OLDER
                &&(!here.body.equals(came)||!(here.title==null?"":here.title).equals(called)))keepVersion(id,"");
            keepVersion(id,revision,from,called,came);
            if(said.what!=Arriving.What.OLDER) {
                Note now=here==null?new Note():here;
                if(here==null){now.id=id;now.book=book;now.theirs=true;now.origin=from;}
                now.title=called;now.body=said.text==null?"":said.text;
                now.revision=said.revision;now.updated=System.currentTimeMillis();
                now.by=writerOf(from);
                save(db,now);
                if(here==null)shownAsShared(db,"notes",id,from,book);
                agreedOn(from,id,revision);
            }
            db.setTransactionSuccessful();
            return said;
        } finally {db.endTransaction();}
    }

    /**
     * Somebody else's collection or book on this phone, made if it is not here yet: a 0.1 device's two levels.
     *
     * @param inside the collection a book goes in, or null when the shelf being named is a collection on Home
     * @return the local id of that shelf, or empty when there was nothing to name
     */
    private String shelfFrom(String address,String theirs,String name,String inside) {
        // A 0.1 device says no icon: null, so one already here is not taken off by what never said it.
        return collectionFrom(address,theirs,name,null,Tint.NONE,-System.currentTimeMillis(),inside==null?Things.HOME:inside);
    }

    /**
     * Somebody else's collections, from the top of a path down, made here where they are not yet: the first on
     * Home, each of the others inside the one before (see {@link Things}).
     *
     * @return the local id of the last, which is where a note of theirs goes; {@link Things#HOME} for a path
     *         with nothing on it, which is a note on their Home
     */
    private String pathFrom(String address,List<Parcel.Step> path) {
        String parent=Things.HOME;
        for(Parcel.Step step:path) {
            String here=collectionFrom(address,step.id,step.name,step.icon,step.tint,step.ordinal,parent);
            // A step that names nothing is not a collection: what came below it goes in the last one that was.
            if(here.isEmpty())break;
            parent=here;
        }
        return parent;
    }

    /**
     * One collection of somebody else's on this phone, made if it is not here yet.
     *
     * <p>Named as they name it, and marked as theirs. Its colour and where it goes among what is beside it are used
     * only as it is made (docs/HOME.md, decision 17): after that they are yours to change. One already here is renamed
     * where it is theirs, and given the icon they say, as its name is (step 4); never moved - where you put it is yours.
     *
     * @param icon   its icon by name, empty for its default, or null where what arrived does not say - a 0.1 device's
     *               two old fields - and one already here keeps what it has
     * @param parent where it goes if it is made: {@link Things#HOME}, or a collection's id here
     * @return the local id of that collection, or empty when there was nothing to name
     */
    private String collectionFrom(String address,String theirs,String name,String icon,int tint,long ordinal,String parent) {
        if(theirs==null||theirs.trim().isEmpty())return "";
        // Named after the device, not the address it was at.
        //
        // An address moves - a node that restarts is at a new one - and a shelf filed under the old one
        // arrived again under a new name and became a second, empty copy of itself beside the first. The
        // key a device signs with does not move, so the same shelf is the same shelf.
        String id=shelfId(address,theirs);
        // A shelf filed the old way is adopted rather than left behind with the notes already on it. Not
        // where the id arrived already made up: that names a shelf that is somewhere already.
        String was=Parcel.localId(address,theirs);
        if(!theirs.startsWith(Parcel.FROM)&&!was.equals(id))adopt(was,id);
        String called=name==null||name.trim().isEmpty()?"Shared":name.trim();
        if(there("things",id)) {
            // Here already. Only what they call it, and the icon they give it, are followed; where you put it is yours.
            ContentValues rename=new ContentValues();rename.put("name",called);
            if(icon!=null)rename.put("icon",iconFrom(icon));
            String wasIcon=folderIcon(id);
            if(getWritableDatabase().update("things",rename,"id=? AND theirs=1",new String[]{id})>0&&icon!=null)followIcon(getWritableDatabase(),id,wasIcon,iconFrom(icon));
            return id;
        }
        long now=System.currentTimeMillis();
        ContentValues v=new ContentValues();
        v.put("id",id);v.put("parent",home(parent)?Things.HOME:parent);v.put("kind","collection");v.put("name",called);
        v.put("icon",iconFrom(icon));v.put("tint",Tint.known(tint)?tint:Tint.NONE);
        v.put("ordinal",ordinal);v.put("made",now);v.put("updated",now);
        v.put("theirs",1);v.put("origin",address);
        // New on Home from another person, it waits in Shared with me; inside something here, it is as that is
        // (decisions 109 and 122). One from this owner's own device stays on Home.
        boolean waits=waitsOnArrival(address,parent);
        // Shown where it would wait, but accepted at once from somebody accepted without asking (decision 269).
        v.put("accepted",waits&&!acceptsWithoutAsking(address)?0:1);
        if(waits){String to=sharedWithMe();if(to!=null&&!to.isEmpty())v.put("shown",to);}
        return getWritableDatabase().insert("things",null,v)<0?"":id;
    }

    /**
     * What a shelf named in something that arrived is called on this phone. See {@link Parcel#shelfHere}:
     * one of this phone's own, come home; or the name it was given when it first left its owner.
     */
    private String shelfId(String address,String theirs) {
        if(theirs==null||theirs.trim().isEmpty())return "";
        Contact who=address(address);
        // Photos, made under one id on every device of the owner (decision 217): from one of the owner's own devices, the same
        // folder here as there, not a copy of it beside this device's own.
        if(who!=null&&who.mine&&theirs.equals(photosShared()))return theirs;
        String by=who==null||who.signing.length==0?address:canonical(who.signing);
        List<String> own=new ArrayList<>();
        if(theirs.startsWith(Parcel.FROM))
            try(Cursor c=getReadableDatabase().query("things",new String[]{"id"},"theirs=0",null,null,null,null)) {
                while(c.moveToNext())own.add(c.getString(0));
            }
        return Parcel.shelfHere(mySigningKey,own,by,theirs);
    }

    /** The sender's ids for the top two collections above a note, from its path, or else its two old fields. */
    private static String[] topTwo(Parcel.Sent parcel) {
        if(parcel.path!=null)return new String[]{parcel.path.size()>0?parcel.path.get(0).id:"",parcel.path.size()>1?parcel.path.get(1).id:""};
        return new String[]{parcel.collection,parcel.book};
    }

    /**
     * Where a note or a collection that arrived says it is, as this device's own ids: the collections its path names,
     * from the top down, and whatever holds the first of them here. Empty where it said nothing.
     */
    private List<String> sentPath(String from,Parcel.Sent parcel) {
        List<String> sent=new ArrayList<>();
        if(parcel.path!=null)for(Parcel.Step step:parcel.path){String one=shelfId(from,step.id);if(!one.isEmpty())sent.add(one);}
        else {
            String book=shelfId(from,parcel.book), collection=shelfId(from,parcel.collection);
            if(collection.isEmpty()&&!book.isEmpty())collection=collectionOfBook(book);
            if(!collection.isEmpty())sent.add(collection);
            if(!book.isEmpty())sent.add(book);
        }
        if(!sent.isEmpty())sent.addAll(0,above(sent.get(0)));
        return sent;
    }

    // ---- an offer taken up, until they answer -------------------------------------------------------------

    /** One acceptance still waiting to be heard. */
    static final class Accepting {
        final String address,name,scope,target; final boolean writes; final int tries;
        /** What was accepted, as the hello says it again. */
        final Sharing.Level level;
        Accepting(String address,String name,String scope,String target,boolean writes,int tries) {
            this(address,name,scope,target,writes?Sharing.Level.WRITE:Sharing.Level.READ,tries);
        }
        Accepting(String address,String name,String scope,String target,Sharing.Level level,int tries) {
            this.address=address;this.name=name;this.scope=scope;this.target=target;
            this.level=Pairing.offered(level);this.writes=this.level.writes();this.tries=tries;
        }
    }

    /** Kept the moment it is sent, because the sending may be to nobody. */
    void accepting(String address,String name,String scope,String target,boolean writes) {
        accepting(address,name,scope,target,writes?Sharing.Level.WRITE:Sharing.Level.READ);
    }

    /** @param level kept in the column that said whether it writes, as the byte the hello says it in (see Hello.said) */
    void accepting(String address,String name,String scope,String target,Sharing.Level level) {
        ContentValues v=new ContentValues();
        v.put("address",address);v.put("name",name==null?"":name);
        v.put("scope",scope);v.put("target",target);v.put("writes",Hello.said(level));
        v.put("at",System.currentTimeMillis());v.put("tries",0);
        getWritableDatabase().insertWithOnConflict("accepting",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * What was accepted, out of the bin or the archive where this device had put an earlier copy of it: accepting it again is
     * wanting it, and it arrived into the bin unseen (the owner, 2026-10-02). Its own id here is the one it arrives under.
     *
     * @return whether a copy was brought back
     */
    boolean acceptedBack(String address,String target) {
        if(target==null||target.isEmpty())return false;
        // A collection is kept here under an id of its own made from theirs; a note under theirs.
        List<String> ids=new ArrayList<>();String made=shelfId(address,target);
        if(!made.isEmpty())ids.add(made);
        ids.add(target);
        for(Branch.Kind kind:new Branch.Kind[]{Branch.Kind.COLLECTION,Branch.Kind.PAGE})for(String here:ids) {
            String away=kind==Branch.Kind.PAGE?"deleted":"binned";
            try(Cursor c=getReadableDatabase().query(table(kind),new String[]{away,"archived"},"id=?",new String[]{here},null,null,null,"1")) {
                if(!c.moveToFirst())continue;
                if(c.getInt(0)==0&&c.getInt(1)==0)return false;
            }
            restore(kind,here);
            return true;
        }
        return false;
    }

    /** Everything still unanswered, oldest first, and not tried past all reason. */
    List<Accepting> waitingToAccept() {
        List<Accepting> waiting=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("accepting",null,"tries<?",new String[]{"60"},
                null,null,"at ASC")) {
            while(c.moveToNext())waiting.add(new Accepting(
                c.getString(c.getColumnIndexOrThrow("address")),c.getString(c.getColumnIndexOrThrow("name")),
                c.getString(c.getColumnIndexOrThrow("scope")),c.getString(c.getColumnIndexOrThrow("target")),
                Hello.level(c.getInt(c.getColumnIndexOrThrow("writes"))),c.getInt(c.getColumnIndexOrThrow("tries"))));
        }
        return waiting;
    }

    void triedAgain(String address) {
        getWritableDatabase().execSQL("UPDATE accepting SET tries=tries+1 WHERE address=?",
            new String[]{address});
    }

    /**
     * They answered: something of theirs is here, so there is nothing left to ask for.
     *
     * <p>By device rather than by address. A note arrives from whichever address of theirs this phone
     * happened to file them under, which need not be the one their code was read at.
     */
    void answered(String address) {
        // What was taken up is remembered for this run: it arrives accepted, never asked about (decision 109).
        offersTaken.addAll(ids(getReadableDatabase(),"SELECT target FROM accepting WHERE address=? OR address IN ("
            +"SELECT a.address FROM addresses a WHERE a.signing<>'' AND a.signing=(SELECT b.signing FROM addresses b WHERE b.address=?))",address,address));
        getWritableDatabase().execSQL(
            "DELETE FROM accepting WHERE address=? OR address IN ("
            +"SELECT a.address FROM addresses a WHERE a.signing<>'' AND a.signing="
            +"(SELECT b.signing FROM addresses b WHERE b.address=?))",
            new String[]{address,address});
    }

    // ---- what this phone will no longer take in ----------------------------------------------------------

    /**
     * Stop taking in what somebody sends of one thing.
     *
     * <p>It cannot stop them sending: only they can decide that, and this end has no say over another
     * phone. What it stops is the arriving being put on the shelves, which is the part this phone owns -
     * so nothing new turns up, and what is already here stays here until it is deleted like anything else.
     */
    void refuse(String address,String target,Branch.Kind kind) {
        ContentValues v=new ContentValues();
        v.put("address",address);v.put("target",target);
        v.put("kind",kind==null?"note":kind.name().toLowerCase(java.util.Locale.ROOT));
        v.put("at",System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("refused",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Take it again. */
    void accept(String address,String target) {
        getWritableDatabase().delete("refused","address=? AND target=?",new String[]{address,target});
    }

    /** Whether this phone is refusing that one thing from that one address. */
    boolean refusing(String address,String target) {
        if(target==null||target.trim().isEmpty())return false;
        try(Cursor c=getReadableDatabase().query("refused",new String[]{"target"},"address=? AND target=?",
                new String[]{address,target},null,null,null,"1")) {
            return c.moveToFirst();
        }
    }

    /** One thing this phone does not take in: stopped for now, or left. */
    static final class Refusal {
        final String target,kind; final long at; final boolean gone;
        /** Refused quietly, when it first came (decision 109): nobody is told, and what still arrives is answered as had. */
        boolean quiet;
        /** What a 0.1 device calls it, worked out from where it stands here; see {@link #scope}. */
        private final Sharing.Scope said;
        Refusal(String target,String kind,long at,boolean gone) {
            this(target,kind,at,gone,"book".equals(kind)?Sharing.Scope.BOOK:"collection".equals(kind)?Sharing.Scope.COLLECTION
                :"file".equals(kind)?Sharing.Scope.FILE:Sharing.Scope.PAGE);
        }
        Refusal(String target,String kind,long at,boolean gone,Sharing.Scope said) {
            this.target=target;this.kind=kind;this.at=at;this.gone=gone;this.said=said;
        }
        /**
         * The level it was left at, which is what the others are told: a note, or a collection by how deep it sits
         * (see {@link Things#oldScope}). Null for a collection deeper than a 0.1 device's three levels, which has no
         * word to be told in.
         */
        Sharing.Scope scope(){return said;}
    }

    /** One row of what is refused, with the level it is told at worked out from where the thing stands here. */
    private Refusal refused(String target,String kind,long at,boolean gone) {
        boolean collection="book".equals(kind)||"collection".equals(kind);
        if(!collection||!there("things",target))return new Refusal(target,kind,at,gone);
        return new Refusal(target,kind,at,gone,Things.oldScope(above(target),false));
    }

    /**
     * Whatever refuses a note arriving from somebody - the note itself, or any collection it arrived in, or is
     * in here - or null where nothing does. Refusing a collection has to refuse the notes in it, however deep,
     * or stopping would stop nothing.
     *
     * <p>A collection is looked for under the name it has here. It was looked for under a name made from the
     * sender's address, where shelves have been filed by the sender's key since addresses were found to
     * move - so a book that had been stopped went on taking in every note sent out of it.
     */
    Refusal refusal(String address,String note,Parcel.Sent parcel) {
        Refusal found=refusalOf(address,note);
        if(found!=null)return found;
        for(String one:above(note)){found=refusalOf(address,one);if(found!=null)return found;}
        if(parcel==null)return null;
        List<String> sent=sentPath(address,parcel);
        for(int at=sent.size()-1;at>=0;at--){found=refusalOf(address,sent.get(at));if(found!=null)return found;}
        return null;
    }

    /** The same for a collection arriving on its own (see {@link Carton}): itself, or anything above it. */
    Refusal refusal(String address,Carton.Sent carton) {
        String here=shelfId(address,carton.id);
        Refusal found=refusalOf(address,here);
        if(found!=null)return found;
        List<String> up=there("things",here)?above(here):new ArrayList<>();
        for(Parcel.Step step:carton.path){String one=shelfId(address,step.id);if(!one.isEmpty()&&!up.contains(one))up.add(one);}
        for(int at=up.size()-1;at>=0;at--){found=refusalOf(address,up.get(at));if(found!=null)return found;}
        return null;
    }

    boolean refusingParcel(String address,String note,Parcel.Sent parcel) {
        return refusal(address,note,parcel)!=null;
    }

    // ---- shared with me for the first time: waiting for an answer (decision 109) ----------------------------------

    /**
     * A refusal kept quiet: `refused.gone` at this, neither stopped for now (0, which Resume undoes) nor left (1, which is said
     * to everybody for a week and undone by being given the thing again). Nobody is told, nothing of it is taken in again, and
     * what still arrives is answered as had, so its sender does not try for ever (the owner, 2026-10-06; decision 109).
     */
    static final int QUIETLY=2;

    /** Offers taken up here by a code, as their senders answered this run: what they bring arrives accepted, never asked about. */
    private final Set<String> offersTaken=java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Whether something arriving new from a device waits for an answer (the owner, 2026-10-06: "When someone shares something
     * with me, I need an alert ... and there I should have an accept or refuse"; decision 109): only what lands on Home, and
     * only from a device that is not one of mine. What lands inside something already here is as what holds it: shown where
     * that was accepted, hidden with it where that waits.
     */
    private boolean waitsOnArrival(String from,String parent){return home(parent)&&!mineDevice(from,"");}

    /**
     * A new note from somebody else, landing on Home, is shown in Shared with me and waits there (decision 122). Nothing
     * where it does not wait: one from this owner's own device, or one that arrived inside a folder already here. Settings
     * that send Shared with me to Home leave the shown place empty, which is Home.
     */
    private void shownAsShared(SQLiteDatabase db,String table,String id,String from,String parent) {
        if(!waitsOnArrival(from,parent))return;
        // One in Temp is shown in Temp, waiting there to be accepted, not in Shared with me as well (decision 300).
        try(Cursor c=db.rawQuery("SELECT until FROM "+table+" WHERE id=?",new String[]{id})){if(c.moveToFirst()&&c.getLong(0)>0)return;}
        String to=sharedWithMe();
        // From somebody whose things are accepted without asking (decision 269): put where Accept would put it, accepted.
        int accepted=acceptsWithoutAsking(from)?1:0;
        if(to!=null&&!to.isEmpty())db.execSQL("UPDATE "+table+" SET accepted=?, shown=? WHERE id=?",new Object[]{accepted,to,id});
        else db.execSQL("UPDATE "+table+" SET accepted=? WHERE id=?",new Object[]{accepted,id});
    }

    /** Whether a code taken up here offered this thing, by its sender's id or its id here. */
    private boolean takenUp(String... ids) {
        for(String one:ids) {
            if(one==null||one.isEmpty())continue;
            if(offersTaken.contains(one))return true;
            try(Cursor c=getReadableDatabase().query("accepting",new String[]{"target"},"target=?",new String[]{one},null,null,null,"1")){if(c.moveToFirst())return true;}
        }
        return false;
    }

    /**
     * The thing on Home a note, a folder or a file waits under, as {kind, id}: itself or the outermost folder holding it, where
     * that waits; null where nothing it is in waits. Nothing waits but what is on Home (see {@link #waitsOnArrival}).
     */
    Object[] waitsUnder(Branch.Kind kind,String id) {
        if(id==null||id.isEmpty())return null;
        if(kind==Branch.Kind.FILE)return waits(kind,id)?new Object[]{kind,id}:null;
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return null;
        List<String> up=above(id);
        Branch.Kind topKind=up.isEmpty()?kind:Branch.Kind.COLLECTION;String top=up.isEmpty()?id:up.get(0);
        return waits(topKind,top)?new Object[]{topKind,top}:null;
    }

    /** Whether this one thing waits to be accepted: a note, a folder, a file, or a file still coming. */
    boolean waits(Branch.Kind kind,String id) {
        if(id==null||id.isEmpty())return false;
        if(kind==Branch.Kind.WAITING&&id.startsWith(COMING))return !ids(getReadableDatabase(),"SELECT id FROM incoming WHERE id=? AND accepted=0 AND declined=0",id.substring(COMING.length())).isEmpty();
        String table=kind==Branch.Kind.FILE?"files":kind==Branch.Kind.PAGE?"notes":shelf(kind)?"things":null;
        if(table==null)return false;
        if(!ids(getReadableDatabase(),"SELECT id FROM "+table+" WHERE id=? AND accepted=0",id).isEmpty())return true;
        return kind==Branch.Kind.FILE&&!ids(getReadableDatabase(),"SELECT id FROM incoming WHERE id=? AND accepted=0 AND declined=0",id).isEmpty();
    }

    /**
     * Arrived from one of my own devices, or brought by a code taken up here: whatever it waits under is accepted, as one of
     * mine or I already said yes to it (decision 109: "Nothing from my own devices asks").
     *
     * @param theirs the sender's ids for it and for what holds it, as a code may have named them
     */
    private void acceptedThrough(String from,Branch.Kind kind,String id,String... theirs) {
        Object[] under=waitsUnder(kind,id);
        if(under==null)return;
        List<String> named=new ArrayList<>(java.util.Arrays.asList(theirs));named.add(id);
        if(kind!=Branch.Kind.FILE)named.addAll(above(id));
        if(mineDevice(from,"")||takenUp(named.toArray(new String[0])))acceptShared((Branch.Kind)under[0],(String)under[1]);
    }

    /**
     * Where Accept says the thing is now (decision 122): Shared with me where it was shown there as it arrived, Home where
     * that is where it was kept. A file still coming uses the Shared with me setting, which is where its bytes will show.
     */
    String acceptedWhere(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.FILE||kind==Branch.Kind.WAITING) {
            String to=sharedWithMe();
            // "Home" as it is: FirstShare.accepted reads it back for its own sentence. The other places by their names on screen.
            return to==null||to.isEmpty()?"Home":SHARED.equals(to)?Say.t(SHARED_WITH_ME):collectionName(to);
        }
        Branch.Kind real=kind==Branch.Kind.PAGE?Branch.Kind.PAGE:Branch.Kind.COLLECTION;
        String place=shownPlace(shownIn(real,id));
        return place==null?"Home":place;
    }

    /**
     * Accepted (decision 109): shown from now on, in Shared with me where it was put as it arrived (decision 122), or on
     * Home where that is where it was kept. Everything inside a folder goes with it: nothing in it waited by itself.
     */
    void acceptShared(Branch.Kind kind,String id) {
        ContentValues v=new ContentValues();v.put("accepted",1);
        if(kind==Branch.Kind.WAITING&&id.startsWith(COMING)){getWritableDatabase().update("incoming",v,"id=?",new String[]{id.substring(COMING.length())});return;}
        if(kind==Branch.Kind.FILE){getWritableDatabase().update("files",v,"id=?",new String[]{id});getWritableDatabase().update("incoming",v,"id=?",new String[]{id});return;}
        if(kind==Branch.Kind.PAGE||shelf(kind))getWritableDatabase().update(table(kind),v,"id=?",new String[]{id});
    }

    /** What the pop-up has said already, kept in this device's settings by id, so each thing is said once, not each revision. */
    private static final String WAITING_SAID="waitingSaid";

    /**
     * What waits for an answer, the newest first, each as the line Shared with me's Waiting for you draws (decision 109): its
     * icon, its name, and under it who it is from and the rights they gave, "from Ana · Can write". A note, a folder, a file,
     * or a file still on its way, which waits as the file will.
     */
    List<Branch> waitingForYou() {
        List<Object[]> found=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,tint,origin,made FROM things WHERE accepted=0 AND binned=0 AND archived=0",null)) {
            while(c.moveToNext())found.add(new Object[]{c.getLong(4),Branch.Kind.COLLECTION,c.getString(0),c.getString(1),c.getInt(2),c.getString(3)});
        }
        try(Cursor c=getReadableDatabase().query("notes",ROW,"accepted=0 AND deleted=0 AND archived=0",null,null,null,null)) {
            while(c.moveToNext()){Note page=read(c,false);found.add(new Object[]{page.updated,Branch.Kind.PAGE,page.id,page.heading(),page.colour,page.origin});}
        }
        try(Cursor c=getReadableDatabase().query("files",new String[]{"id","name","origin","added"},"accepted=0 AND gone=0",null,null,null,null)) {
            while(c.moveToNext())found.add(new Object[]{c.getLong(3),Branch.Kind.FILE,c.getString(0),c.getString(1),Tint.NONE,c.getString(2)});
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT i.id,i.name,i.origin,i.rowid FROM incoming i WHERE i.alone=1 AND i.declined=0 AND i.replaces=0 AND i.accepted=0"
                +" AND NOT EXISTS (SELECT 1 FROM files f WHERE f.id=i.id)",null)) {
            // Still on its way: it waits as the file will, and is in the list as soon as it is announced.
            while(c.moveToNext())found.add(new Object[]{System.currentTimeMillis()-c.getLong(3),Branch.Kind.WAITING,c.getString(0),c.getString(1),Tint.NONE,c.getString(2)});
        }
        found.sort((one,other)->Long.compare((Long)other[0],(Long)one[0]));
        List<Branch> lines=new ArrayList<>();
        for(Object[] one:found) {
            Branch.Kind kind=(Branch.Kind)one[1];String id=(String)one[2],origin=one[5]==null?"":(String)one[5];
            Sharing.Level level=levelOf(kind,id);
            String who=origin.isEmpty()?"":nameFor(origin);
            Branch line=new Branch(kind,kind==Branch.Kind.WAITING?COMING+id:id,Sharing.EVERYTHING,(String)one[3],FirstShare.from(who,level),0,0,
                kind==Branch.Kind.COLLECTION,(Integer)one[4],0,Sharing.State.THEIRS,origin);
            line.asking=true;
            lines.add(line);
        }
        dress(lines);
        return lines;
    }

    /** What this device may do with a thing that waits, as its line says: from the list that came with it, or its note's word. */
    private Sharing.Level levelOf(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.WAITING||kind==Branch.Kind.FILE)return myLevel(Sharing.Scope.FILE,id);
        return myLevel(kind==Branch.Kind.PAGE?Sharing.Scope.PAGE:Sharing.Scope.THING,id);
    }

    /** How many things wait for an answer: the count Shared with me wears on Home. */
    int waitingCount(){return waitingForYou().size();}

    /** What waits and has not been said yet by the pop-up, in the order Waiting for you lists it. */
    List<Branch> waitingUnsaid() {
        Set<String> said=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(WAITING_SAID,new HashSet<String>());
        List<Branch> out=new ArrayList<>();
        for(Branch one:waitingForYou())if(!said.contains(one.id))out.add(one);
        return out;
    }

    /** Said by the pop-up: never again for these. What is no longer waiting is let go of, so the list stays as long as what waits. */
    void waitingSaid(java.util.Collection<String> ids) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        Set<String> said=new HashSet<>(kept.getStringSet(WAITING_SAID,new HashSet<String>()));
        said.addAll(ids);
        Set<String> still=new HashSet<>();for(Branch one:waitingForYou())still.add(one.id);
        said.retainAll(still);
        kept.edit().putStringSet(WAITING_SAID,said).apply();
    }

    /**
     * Senders blocked on this device only (decision 127): one line each in settings, the address, a tab, and the name
     * shown, newest last. Not a row in the notebook, so it does not travel and a migration is not the place for it.
     * Deleting one removes this record. Notes already kept stay. A later message from that address is dropped.
     */
    static final String BLOCKED="blockedSenders";

    /** Whether a later message from this address is dropped. */
    boolean senderBlocked(String address) {
        if(address==null||address.isEmpty())return false;
        for(String[] one:blockedSenders())if(address.equals(one[0]))return true;
        return false;
    }

    /** Blocked senders, each {address, name}, in the order they were blocked. */
    List<String[]> blockedSenders() {
        List<String[]> out=new ArrayList<>();
        String raw=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString(BLOCKED,"");
        if(raw==null||raw.isEmpty())return out;
        for(String line:raw.split("\n",-1)) {
            int tab=line.indexOf('\t');
            if(tab<=0)continue;
            String address=line.substring(0,tab).trim();
            if(address.isEmpty())continue;
            out.add(new String[]{address,line.substring(tab+1).trim()});
        }
        return out;
    }

    /** Block this sender. A second block of the same address changes nothing. The name is one line. */
    void blockSender(String address,String name) {
        if(address==null||address.isEmpty()||senderBlocked(address))return;
        String safe=name==null?"":name.replace('\n',' ').replace('\t',' ').trim();
        String line=address+"\t"+safe;
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String raw=kept.getString(BLOCKED,"");
        kept.edit().putString(BLOCKED,raw==null||raw.isEmpty()?line:raw+"\n"+line).apply();
    }

    /** The blocked-sender record gone, so they can share again. Nothing already kept is touched. */
    void forgetBlocked(String address) {
        if(address==null||address.isEmpty())return;
        StringBuilder next=new StringBuilder();
        for(String[] one:blockedSenders()) {
            if(address.equals(one[0]))continue;
            if(next.length()>0)next.append('\n');
            next.append(one[0]).append('\t').append(one[1]==null?"":one[1]);
        }
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString(BLOCKED,next.toString()).apply();
    }

    /**
     * Whether what this address sends is accepted without asking (decision 269): its switch on, on this device, and not blocked.
     * One of my own devices never asks anyway (decision 109), and is not asked about here.
     */
    boolean acceptsWithoutAsking(String address) {
        if(address==null||address.isEmpty())return false;
        Set<String> kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(WithoutAsking.KEY,new HashSet<String>());
        return WithoutAsking.takes(kept,address,senderBlocked(address));
    }

    /** The switch on a person's page, turned on or off here; kept in this device's settings, never sent (decision 269). */
    void acceptWithoutAsking(String address,boolean on) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(WITHOUT_ASKING) {
            Set<String> next=WithoutAsking.set(kept.getStringSet(WithoutAsking.KEY,new HashSet<String>()),address,on);
            if(next!=null)kept.edit().putStringSet(WithoutAsking.KEY,next).apply();
        }
    }

    /**
     * Whether to offer the switch right after Accept was pressed by hand for something from this address: somebody paired here,
     * not mine, not blocked, not on already, and not told Keep asking before (see {@link WithoutAsking#offer}).
     */
    boolean offerWithoutAsking(String address) {
        if(address==null||address.isEmpty())return false;
        Contact them=address(address);
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        return WithoutAsking.offer(kept.getStringSet(WithoutAsking.KEY,new HashSet<String>()),kept.getStringSet(WithoutAsking.KEEP_ASKING,new HashSet<String>()),
            address,them!=null&&them.paired(),them!=null&&them.mine,senderBlocked(address));
    }

    /** Keep asking, said to the offer: not offered again for them. Their page still has the switch. */
    void keepAsking(String address) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(WITHOUT_ASKING) {
            Set<String> next=WithoutAsking.set(kept.getStringSet(WithoutAsking.KEEP_ASKING,new HashSet<String>()),address,true);
            if(next!=null)kept.edit().putStringSet(WithoutAsking.KEEP_ASKING,next).apply();
        }
    }

    /** Off both lists: somebody forgotten here, who if paired again is asked again. */
    private void forgetWithoutAsking(String address) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(WITHOUT_ASKING) {
            Set<String> on=WithoutAsking.set(kept.getStringSet(WithoutAsking.KEY,new HashSet<String>()),address,false),
                keep=WithoutAsking.set(kept.getStringSet(WithoutAsking.KEEP_ASKING,new HashSet<String>()),address,false);
            if(on==null&&keep==null)return;
            android.content.SharedPreferences.Editor edit=kept.edit();
            if(on!=null)edit.putStringSet(WithoutAsking.KEY,on);
            if(keep!=null)edit.putStringSet(WithoutAsking.KEEP_ASKING,keep);
            edit.apply();
        }
    }
    private static final Object WITHOUT_ASKING=new Object();

    /**
     * Everybody who has a thing that waits here, whoever it is from first: who a refusal is said to, and who nothing more of it
     * is taken from. A waiting thing is owed nobody, so this is asked of its lists and not of what is owed.
     */
    Set<String> whoHasWaiting(Branch.Kind kind,String id) {
        Set<String> all=new java.util.LinkedHashSet<>();
        if(kind==Branch.Kind.WAITING&&id.startsWith(COMING)) {
            String file=id.substring(COMING.length());
            for(String one:ids(getReadableDatabase(),"SELECT origin FROM incoming WHERE id=?",file))if(!one.isEmpty())all.add(one);
            all.addAll(looseAudience(file).keySet());
            return all;
        }
        String from=cameFrom(kind,id);if(!from.isEmpty())all.add(from);
        if(kind==Branch.Kind.FILE){all.addAll(looseAudience(id).keySet());return all;}
        List<Sharing.Rule> rules=shares();
        all.addAll(Sharing.audience(rules,pathOf(id)).keySet());
        if(shelf(kind)) {
            Tree tree=tree();
            for(String one:tree.within(id))all.addAll(Sharing.audience(rules,pathOf(one)).keySet());
            for(String note:notesWithin(tree,id))all.addAll(Sharing.audience(rules,pathOf(note)).keySet());
        }
        return all;
    }

    /** Whoever a thing that waits came from, by the address it is filed under here; empty where nothing says. */
    String waitingFrom(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.WAITING&&id.startsWith(COMING)) {
            for(String one:ids(getReadableDatabase(),"SELECT origin FROM incoming WHERE id=?",id.substring(COMING.length())))return one;
            return "";
        }
        return cameFrom(kind,id);
    }

    /**
     * What a refusal of a thing that waits is said about, as a leaving names it: the note itself, any note out of a folder (the
     * sender finds the folder from its own), the file itself. Null for a folder with no note in it yet, which nothing can name.
     */
    String namingNote(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.WAITING&&id.startsWith(COMING))return id.substring(COMING.length());
        if(kind==Branch.Kind.PAGE||kind==Branch.Kind.FILE)return id;
        List<String> inside=notesWithin(tree(),id);
        return inside.isEmpty()?null:inside.get(0);
    }

    /**
     * Refused (the owner, 2026-10-06: "refuse could be silent or inform the sender"; decision 109): what this device holds of
     * it is deleted, and nothing more of it is taken in from anybody who has it. Told, it is left as Unfollow leaves (`gone`
     * 1: said again for a week, undone only by being given it again later); quietly, `gone` at {@link #QUIETLY}, said to
     * nobody and never undone. Telling them is the post's, done first (see {@link Post#refuse}); this is the half that
     * happens whether or not anybody could be told.
     *
     * @param everybody whoever has it, as {@link #whoHasWaiting} said before anything was deleted
     */
    void refuseShared(Branch.Kind kind,String id,java.util.Collection<String> everybody,boolean told,long now) {
        boolean coming=kind==Branch.Kind.WAITING&&id.startsWith(COMING),file=coming||kind==Branch.Kind.FILE,note=kind==Branch.Kind.PAGE;
        String target=coming?id.substring(COMING.length()):id;
        if(!file&&!note&&!shelf(kind))return;
        Held held=file?file(target):null;
        String origin=file?(held!=null?originOf(target):String.join("",ids(getReadableDatabase(),"SELECT origin FROM incoming WHERE id=? LIMIT 1",target))):cameFrom(kind,target);
        Set<String> who=new java.util.LinkedHashSet<>(everybody);if(!origin.isEmpty())who.add(origin);
        // Every note it holds, whose words and their versions go with it: nothing of what was refused stays here.
        List<String> notes=note?new ArrayList<>(List.of(target)):file?new ArrayList<>():notesWithin(tree(),target);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(String address:who) {
                ContentValues v=new ContentValues();
                v.put("address",address);v.put("target",target);v.put("kind",file?"file":note?"page":"collection");
                v.put("at",now);v.put("gone",told?1:QUIETLY);
                db.insertWithOnConflict("refused",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.delete("handed","page=?",new String[]{target});
            if(file) {
                String scope=scopeIs(Sharing.Scope.FILE);
                db.delete("shares",scope+" AND target=?",new String[]{target});
                db.delete("standing",scope+" AND target=?",new String[]{target});
                db.delete("files","id=?",new String[]{target});
                db.delete("reached","id=?",new String[]{target});
                // A line saying it was let go here, as one taken out is (see drop): a sleeve that set off before it was
                // refused does not bring it back, and nothing of it is fetched.
                ContentValues gone=new ContentValues();
                gone.put("id",target);gone.put("note",Things.HOME);gone.put("origin",origin);gone.put("name",held!=null?held.name:"");
                gone.put("kind",held!=null?held.kind:"");gone.put("bytes",held!=null?held.bytes:0);gone.put("manifest","");gone.put("declined",1);gone.put("alone",1);
                db.insertWithOnConflict("incoming",null,gone,SQLiteDatabase.CONFLICT_REPLACE);
            } else {
                burn(db,kind,target);
                for(String one:notes){db.delete("versions","note=?",new String[]{one});db.delete("writers","note=?",new String[]{one});db.delete("behind","note=?",new String[]{one});}
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        sweep();
    }

    /** One refusal of something this device shared, for the notice and the Share box (decision 109). */
    static final class RefusedBy {
        final String address,who,thing,words; final long at;
        RefusedBy(String address,String who,String thing,String words,long at){this.address=address;this.who=who;this.thing=thing;this.words=words;this.at=at;}
    }

    /**
     * Somebody refused something shared with them, and said so (decision 109): kept with the words they sent, for the Share
     * box to say Refused on their line. They are taken off it by {@link #left}, which the post asks first, as for a leaving.
     *
     * @param note any note out of what they refused, or the file itself, as the envelope names it
     * @return what was refused, by its name here, or null where it names nothing here
     */
    String refusedBy(String address,String note,Sharing.Scope scope,String words,long when) {
        if(scope==null)return null;
        String target=heardAbout(note,scope);
        if(target==null||target.isEmpty())return null;
        Branch.Kind kind=kindFor(scope);
        String name=thingName(kind,target);
        ContentValues v=new ContentValues();
        v.put("address",address);v.put("target",target);v.put("kind",kind==Branch.Kind.FILE?"file":kind==Branch.Kind.PAGE?"page":"collection");
        v.put("name",name);v.put("words",words==null?"":words);v.put("at",when<=0?System.currentTimeMillis():when);
        getWritableDatabase().insertWithOnConflict("refusals",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        return name;
    }

    /** Who refused a thing, or anything holding it, with their words: the lines its Share box says Refused on. Latest first. */
    List<RefusedBy> refusalsOn(Branch.Kind kind,String id) {
        List<RefusedBy> out=new ArrayList<>();
        if(id==null||id.isEmpty()||home(id))return out;
        Set<String> path=new HashSet<>(kind==Branch.Kind.FILE?filePath(id):pathOf(id));
        try(Cursor c=getReadableDatabase().query("refusals",new String[]{"address","target","name","words","at"},null,null,null,null,"at DESC")) {
            while(c.moveToNext())if(path.contains(c.getString(1)))out.add(new RefusedBy(c.getString(0),nameFor(c.getString(0)),c.getString(2),c.getString(3),c.getLong(4)));
        }
        return out;
    }

    /** By device rather than by address: somebody's address moves, and what was refused of them stays so. */
    private Refusal refusalOf(String address,String target) {
        if(target==null||target.trim().isEmpty())return null;
        Contact from=address(address);
        String key=from==null?"":canonical(from.signing);
        try(Cursor c=getReadableDatabase().query("refused",new String[]{"address","kind","at","gone"},
                "target=?",new String[]{target},null,null,null)) {
            while(c.moveToNext()) {
                String theirs=c.getString(0);
                boolean same=theirs.equals(address);
                if(!same&&!key.isEmpty()) {
                    Contact kept=address(theirs);
                    same=kept!=null&&key.equals(canonical(kept.signing));
                }
                if(same){Refusal found=refused(target,c.getString(1),c.getLong(2),c.getInt(3)==1);found.quiet=c.getInt(3)==QUIETLY;return found;}
            }
        }
        return null;
    }

    // ---- leaving, and being left ---------------------------------------------------------------------------

    /**
     * The kind of thing a level is about: a note, a collection - which is what a book, and anything a rule was made on
     * since collections nested, is now - and everything for the library.
     */
    static Branch.Kind kindFor(Sharing.Scope scope) {
        if(scope==Sharing.Scope.FILE)return Branch.Kind.FILE;
        return scope==Sharing.Scope.PAGE?Branch.Kind.PAGE:onShelf(scope)?Branch.Kind.COLLECTION:Branch.Kind.LIBRARY;
    }

    /**
     * Left. What is here stays, and is this phone's own from now on; nothing more of it is taken in from
     * anybody who had it, and nothing of it is owed to them.
     *
     * <p>Telling them is the post's business and is done first - see {@link Post#leave}. This is the half
     * that has to happen whether or not anybody could be told.
     *
     * @param everybody every address that had it, each of whom may still send it before they hear
     * @param now       when it was left, which is what they are told and what a later invitation is later than
     */
    void letGo(Branch.Kind kind,String id,java.util.Collection<String> everybody,long now) {
        if(kind==Branch.Kind.FILE){letGoFile(id,everybody,now);return;}
        boolean note=kind==Branch.Kind.PAGE;
        if(!note&&!shelf(kind)||id==null||id.isEmpty()||home(id))return;
        Sharing.Scope scope=note?Sharing.Scope.PAGE:Sharing.Scope.THING;
        List<Outbox.Page> pages=pagesUnder(kind,id);
        Tree tree=tree();
        List<String> up=above(tree,id), inside=note?new ArrayList<>():tree.within(id);
        List<String> notes=note?new ArrayList<>():notesWithin(tree,id);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(String address:everybody) {
                ContentValues v=new ContentValues();
                v.put("address",address);v.put("target",id);
                v.put("kind",note?"page":"collection");
                v.put("at",now);v.put("gone",1);
                db.insertWithOnConflict("refused",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            for(Outbox.Page page:pages)db.delete("handed","page=?",new String[]{page.id});
            db.delete("handed","page=?",new String[]{id});
            db.delete("shares",scopeIs(scope)+" AND target=?",new String[]{id});
            db.delete("standing",scopeIs(scope)+" AND target=?",new String[]{id});
            // Where it came from is kept, for the day it is given again. Whose it is, is not - of it, and of
            // everything inside it however deep.
            ContentValues mine=new ContentValues();mine.put("theirs",0);
            if(note)db.update("notes",mine,"id=?",new String[]{id});
            for(String one:inside)db.update("things",mine,"id=?",new String[]{one});
            for(String one:notes)db.update("notes",mine,"id=?",new String[]{one});
            // And whatever held it, nearest first, that was built here only to hold what they sent.
            for(int at=up.size()-1;at>=0;at--)emptied(db,up.get(at));
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * A file shared on its own, left, or taken off: as a note is (see {@link #letGo}). Nothing more of it is taken in from
     * anybody who had it, nobody is owed it, and the copy here, if there is one, is this device's own, where it came from
     * kept.
     */
    private void letGoFile(String id,java.util.Collection<String> everybody,long now) {
        if(id==null||id.isEmpty())return;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(String address:everybody) {
                ContentValues v=new ContentValues();
                v.put("address",address);v.put("target",id);v.put("kind","file");v.put("at",now);v.put("gone",1);
                db.insertWithOnConflict("refused",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.delete("handed","page=?",new String[]{id});
            String scope=scopeIs(Sharing.Scope.FILE);
            db.delete("shares",scope+" AND target=?",new String[]{id});
            db.delete("standing",scope+" AND target=?",new String[]{id});
            ContentValues mine=new ContentValues();mine.put("theirs",0);
            db.update("files",mine,"id=?",new String[]{id});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Every note inside a collection however deep, wherever it is: on the shelves, put away, or in the bin. */
    private List<String> notesWithin(Tree tree,String collection) {
        List<String> found=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,book FROM notes",null)) {
            while(c.moveToNext())if(tree.aboveIn(c.getString(1)).contains(collection))found.add(c.getString(0));
        }
        return found;
    }

    /**
     * A shelf that was built here to hold what somebody sent, with nothing of theirs left on it.
     *
     * <p>It is an ordinary shelf now. And the line saying whoever sent its notes has the shelf - which
     * nobody ever decided: it was worked out from notes arriving - has nothing left to be worked out from,
     * so it goes. Left standing, it kept the note that had just been let go going to them by way of the
     * shelf, and a note somebody has unfollowed went on wearing the mark of a shared one.
     */
    private void emptied(SQLiteDatabase db,String shelf) {
        if(shelf==null||home(shelf))return;
        Tree tree=tree(db);
        try(Cursor c=db.rawQuery("SELECT book FROM notes WHERE theirs=1",null)) {
            while(c.moveToNext())if(tree.aboveIn(c.getString(0)).contains(shelf))return;
        }
        ContentValues mine=new ContentValues();mine.put("theirs",0);
        db.update("things",mine,"id=?",new String[]{shelf});
        String scope=scopeIs(Sharing.Scope.THING);
        db.delete("shares",scope+" AND target=? AND changed<=1",new String[]{shelf});
        db.delete("standing",scope+" AND target=?",new String[]{shelf});
    }

    /**
     * One leaving that may not have been heard yet: who was told, what was left, and a note that names it. The level is
     * what a 0.1 device calls the thing (see {@link Things#oldScope}), and null for a collection deeper than that.
     */
    static final class Leaving {
        final String address,note; final Sharing.Scope scope; final long at;
        Leaving(String address,String note,Sharing.Scope scope,long at) {
            this.address=address;this.note=note;this.scope=scope;this.at=at;
        }
    }

    /**
     * What this phone has left lately, to be said again. Saying it is one message to a phone that may be
     * asleep, and a message to a phone that is asleep is gone - the first one sent from a real phone went
     * exactly that way. Nobody answers it, so there is no knowing; it is said again for a week, which costs
     * a few bytes, and a phone that has heard already does nothing about hearing it twice.
     */
    List<Leaving> leavings() {
        List<Leaving> all=new ArrayList<>();
        long since=System.currentTimeMillis()-7L*24*60*60*1000;
        try(Cursor c=getReadableDatabase().query("refused",new String[]{"address","target","kind","at"},
                "gone=1 AND at>?",new String[]{String.valueOf(since)},null,null,null)) {
            while(c.moveToNext()) {
                Refusal one=refused(c.getString(1),c.getString(2),c.getLong(3),true);
                // A file names itself, whether or not a copy is still here (decision 92).
                if("file".equals(one.kind)){all.add(new Leaving(c.getString(0),one.target,Sharing.Scope.FILE,one.at));continue;}
                Branch.Kind kind="book".equals(one.kind)||"collection".equals(one.kind)?Branch.Kind.COLLECTION:Branch.Kind.PAGE;
                // Any note still here out of it names it. Where none is left, there is nothing to name it by.
                for(Outbox.Page page:pagesUnder(kind,one.target)) {
                    all.add(new Leaving(c.getString(0),page.id,one.scope(),one.at));
                    break;
                }
            }
        }
        return all;
    }

    /**
     * Whoever this phone has taken off something lately, to be told again - for the reason
     * {@link #leavings} is: the telling is one message to a phone that may be asleep, nobody answers it,
     * and hearing it twice does nothing. Only for a thing this phone has a say in, which is what the phone
     * hearing it checks; a row that says somebody left by themselves is among these too, and their phone,
     * where the thing is already its own, does nothing about it.
     */
    List<Leaving> removals() {
        List<Leaving> all=new ArrayList<>();
        long since=System.currentTimeMillis()-7L*24*60*60*1000;
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"scope","target","address","changed"},
                "level=0 AND changed>?",new String[]{String.valueOf(since)},null,null,null)) {
            while(c.moveToNext()) {
                Sharing.Scope scope;
                try{scope=Sharing.Scope.valueOf(c.getString(0));}catch(IllegalArgumentException unknown){continue;}
                if(scope==Sharing.Scope.LIBRARY)continue;
                String target=c.getString(1);
                if(!saysWhoHas(scope,target))continue;
                // A file shared on its own names itself.
                if(scope==Sharing.Scope.FILE){all.add(new Leaving(c.getString(2),target,scope,c.getLong(3)));continue;}
                // Told at the level a 0.1 device calls it, by how deep it sits - which every build hears the same way.
                Sharing.Scope said=oldScopeOf(scope,target);
                for(Outbox.Page page:pagesUnder(kindFor(scope),target)) {
                    all.add(new Leaving(c.getString(2),page.id,said,c.getLong(3)));
                    break;
                }
            }
        }
        return all;
    }

    /** Whether this device is whoever a thing is from: nothing says it came from anybody else. */
    boolean owns(Sharing.Scope scope,String target) {
        return scope!=null&&ownersOwn(cameFrom(kindFor(scope),target));
    }

    /** What this device may give others in a thing, most first: see Sharing.grantable. */
    List<Sharing.Level> mayGive(Sharing.Scope scope,String target) {
        if(scope==null||target==null||target.isEmpty())return List.of();
        boolean owner=owns(scope,target);
        // A file on its own as a note (decision 93): Can write renames it and replaces it with a new version.
        return Sharing.grantable(owner,owner?null:myLevel(scope,target));
    }

    /**
     * Whether this device may change what one member may do, or take them off: see Sharing.mayChange. The owner of a
     * thing that came from somebody is whoever it came from, found by address or by the key it signs with.
     */
    boolean mayChange(Sharing.Rule rule) {
        if(rule==null||rule.target.isEmpty())return false;
        boolean owner=owns(rule.scope,rule.target);
        return Sharing.mayChange(owner,owner?null:myLevel(rule.scope,rule.target),rule.level,ownerOf(rule));
    }

    /** Whether one member of a thing is whoever it came from. */
    boolean ownerOf(Sharing.Rule rule) {
        if(rule==null)return false;
        return ownerMember(rule.address,rule.key,cameFrom(kindFor(rule.scope),rule.target));
    }

    /**
     * Whether a thing that came from here is the owner's own: made on this device, or on another device of the owner's
     * - one marked My device here. The owner is a person, and their devices are all of them the owner.
     */
    private boolean ownersOwn(String origin) {
        return origin==null||origin.isEmpty()||mineDevice(origin,keyOf(origin));
    }

    /** Whether a device, by address or else by key, is one of the owner's own here. */
    private boolean mineDevice(String address,String key) {
        Contact who=address==null?null:address(address);
        if(who==null&&key!=null&&!key.isEmpty())who=byKey(key);
        return who!=null&&who.mine;
    }

    /** Whether a member of a thing, by address or key, is its owner: whoever it came from, or one of the owner's own devices. */
    private boolean ownerMember(String address,String key,String origin) {
        if(isOwner(address,origin))return true;
        if(origin!=null&&!origin.isEmpty()&&key!=null&&!key.isEmpty()&&key.equals(keyOf(origin)))return true;
        return ownersOwn(origin)&&mineDevice(address,key);
    }

    /**
     * A member given a role here, or taken off ({@code GONE}) - refused where this device has no say in that: an admin
     * gives Can write or Can read, and changes nobody who is the owner or an admin. The one way both apps change a role.
     */
    void decide(Sharing.Rule rule,Sharing.Level to,long when) {
        if(to==Sharing.Level.GONE) {
            if(!mayChange(rule))throw new IllegalStateException(ownerOf(rule)?"Nobody can take the owner off."
                :"Only its owner can take an admin off, and only its owner or an admin can take anybody off.");
            removeShare(rule,when);
            return;
        }
        if(!mayChange(rule)||!mayGive(rule.scope,rule.target).contains(to))
            throw new IllegalStateException(ownerOf(rule)?"Nobody can change the owner's role."
                :"Only its owner can make somebody an admin or change an admin's role.");
        setLevel(rule.scope,rule.target,rule.address,to,null,when);
        if(rule.scope==Sharing.Scope.FILE)reportFollows(rule.target,rule.address,to,null);
    }

    /** Somebody not on a thing yet given a role in it, refused where this device may not give that. */
    void give(Sharing.Scope scope,String target,String address,Sharing.Level level,String name) {
        if(!mayGive(scope,target).contains(level))
            throw new IllegalStateException(level==Sharing.Level.ADMIN?"Only its owner can make somebody an admin."
                :"Only its owner or an admin can share this.");
        setLevel(scope,target,address,level,name);
        if(scope==Sharing.Scope.FILE)reportFollows(target,address,level,name);
    }

    /**
     * A stamped file's Integritas report, kept beside it (decision 253), going with it to whoever it is shared with, where
     * the person chose so in its share (the owner, 2026-10-25: "PDF report go as an option"; decision 251): the report found
     * by its name in the file's folder, given the same role; nothing where there is none, or where this device may not give it.
     */
    private void reportFollows(String file,String address,Sharing.Level level,String name) {
        if(!reportGoesWith(file))return;
        String report=reportBeside(file);
        if(report==null||!mayGive(Sharing.Scope.FILE,report).contains(level))return;
        setLevel(Sharing.Scope.FILE,report,address,level,name);
    }
    /** The report kept beside a file shared on its own: its id, or null. A file attached to a note has its report on the note. */
    String reportBeside(String file) {
        Held f=file(file);
        if(f==null||f.held==Branch.Kind.PAGE)return null;
        String named=Integritas.reportName(f.name);
        for(Held one:filesOf(Branch.Kind.COLLECTION,f.note))if(!one.id.equals(file)&&named.equals(one.name))return one.id;
        return null;
    }
    /** Whether a file's report goes with it when it is shared: chosen in its share, on this device, off until chosen. */
    boolean reportGoesWith(String file) {
        return "true".equals(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString("reportWith."+file,"false"));
    }
    /** Chosen: from now its report goes with it, and at once to everybody who has the file already. How many were given it. */
    int reportGoesWith(String file,boolean on) {
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("reportWith."+file,String.valueOf(on)).apply();
        if(!on)return 0;
        int given=0;
        for(Sharing.Rule rule:shares())
            if(rule.scope==Sharing.Scope.FILE&&rule.target.equals(file)&&rule.level!=Sharing.Level.GONE){reportFollows(file,rule.address,rule.level,null);given++;}
        return given;
    }

    /**
     * Temp as a note to self (the owner, 2026-10-03: "I see Temp as the tool to transfer elements across my own devices, like
     * the notes to self in Signal"; decision 84): a thing let go on Temp given to each of this owner's other paired devices
     * that does not have it yet, to read and write, so it goes to them with its time and is gone from them with it. Where
     * this device may not share the thing, nobody is added. How many were.
     */
    /** The devices of mine Temp goes to, chosen on this device: null for all of them, as it always went (decision 150). */
    Set<String> tempDevices() {
        android.content.SharedPreferences settings=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        if(!"true".equals(settings.getString("tempDevicesChosen","false")))return null;
        String kept=settings.getString("tempDevices","");
        Set<String> out=new HashSet<>();for(String one:kept.split("\n"))if(!one.isEmpty())out.add(one);
        return out;
    }
    /** Chosen: null for every device of mine, as before; a set (empty too) for those alone. */
    void setTempDevices(Set<String> chosen) {
        android.content.SharedPreferences.Editor e=where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit();
        e.putString("tempDevicesChosen",String.valueOf(chosen!=null)).putString("tempDevices",chosen==null?"":String.join("\n",chosen));
        e.apply();
    }

    /**
     * The people, not devices of mine, Temp goes to as well (the owner, 2026-10-11: "make sure we can share Temp not only with
     * my devices but also with other people"; decision 151): none unless chosen, to read, with Temp's time. Kept on this device.
     */
    Set<String> tempPeople() {
        String kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString("tempPeople","");
        Set<String> out=new HashSet<>();for(String one:kept.split("\n"))if(!one.isEmpty())out.add(one);
        return out;
    }
    void setTempPeople(Set<String> chosen) {
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("tempPeople",String.join("\n",chosen)).apply();
    }

    /**
     * Whether a device said it only keeps backups (decision 330; see {@link Receipt#KEEPS_BACKUPS}): a backup server, sent
     * nothing but the backups pushed to it. Kept among this device's settings, by address.
     */
    boolean keepsBackups(String address) {
        return address!=null&&where.getSharedPreferences("post",Context.MODE_PRIVATE).getStringSet("keepers",new HashSet<String>()).contains(address);
    }
    /** Heard from it: see {@link #keepsBackups}. Whether it is the first time. */
    boolean keepsBackups(String address,boolean keeps) {
        android.content.SharedPreferences kept=where.getSharedPreferences("post",Context.MODE_PRIVATE);
        Set<String> all=new HashSet<>(kept.getStringSet("keepers",new HashSet<String>()));
        boolean changed=keeps?all.add(address):all.remove(address);
        if(changed)kept.edit().putStringSet("keepers",all).apply();
        return changed;
    }

    int toMyDevices(Sharing.Scope scope,String target) {
        if(!mayGive(scope,target).contains(Sharing.Level.WRITE))return 0;
        Set<String> has=new HashSet<>();
        for(Sharing.Rule rule:sharesOn(scope,target))if(rule.level!=Sharing.Level.GONE)has.add(rule.address);
        int added=0;
        // Only the devices chosen for Temp, where some are (the owner, 2026-10-11: "shared directly with the selected devices").
        Set<String> chosen=tempDevices();
        for(Contact one:addresses()) {
            if(!one.mine||!one.paired()||has.contains(one.address))continue;
            if(chosen!=null&&!chosen.contains(one.address))continue;
            // A backup server keeps sealed backups and nothing else: never Temp (decision 330).
            if(keepsBackups(one.address))continue;
            setLevel(scope,target,one.address,Sharing.Level.WRITE,one.name);has.add(one.address);added++;
        }
        // And the people chosen for Temp, to read (decision 151).
        Set<String> people=tempPeople();
        if(!people.isEmpty())for(Contact one:addresses()) {
            if(one.mine||!one.paired()||has.contains(one.address)||!people.contains(one.address))continue;
            setLevel(scope,target,one.address,Sharing.Level.READ,one.name);has.add(one.address);added++;
        }
        return added;
    }

    /** Whether a device is whoever a thing came from: by the address it came from, or the key it signs with. */
    private boolean isOwner(String from,String origin) {
        if(from==null)return false;
        // Another of the owner's devices, for a thing that is the owner's own: the same person.
        if(ownersOwn(origin)&&mineDevice(from,""))return true;
        if(origin==null||origin.isEmpty())return false;
        if(origin.equals(from))return true;
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        Contact owner=address(origin);
        return owner!=null&&!key.isEmpty()&&key.equals(canonical(owner.signing));
    }

    /**
     * Whose a thing is here: empty for this device's own, the device it came from, or null where it is not here at
     * all - in which case it will be whoever sends it first.
     */
    private String whoseHere(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind)&&kind!=Branch.Kind.FILE)return "";
        try(Cursor c=getReadableDatabase().query(kind==Branch.Kind.FILE?"files":table(kind),new String[]{"theirs","origin"},"id=?",
                new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return null;
            return c.getInt(0)!=1||c.getString(1)==null?"":c.getString(1);
        }
    }

    /** Whether this phone has a say in who has a thing: it is this phone's own, or this phone is an admin of it. */
    boolean saysWhoHas(Sharing.Scope scope,String target) {
        if(scope==null||target==null||target.isEmpty())return false;
        if(cameFrom(kindFor(scope),target).isEmpty())return true;
        Sharing.Level mine=myLevel(scope,target);
        return mine!=null&&mine.shares();
    }

    /**
     * Somebody says this phone is off something of theirs. Taken at their word only where they have a say
     * in it - it came from them, or they are an admin of it here - and only for a thing that is theirs.
     * What is here then becomes this phone's own exactly as it does on leaving, see {@link #letGo}, as of
     * when they decided it, so that being given the thing again afterwards is later than the taking off.
     *
     * @param note any note out of what this phone is off; which shelf that means is worked out from this phone's own
     * @param when when they decided it, by their clock
     * @return whether that changed anything here
     */
    boolean takenOff(String from,String note,Sharing.Scope scope,long when) {
        if(scope==null)return false;
        if(when<=0)when=System.currentTimeMillis();
        String target=heardAbout(note,scope);
        if(target==null||target.isEmpty())return false;
        Branch.Kind kind=kindFor(scope);
        String origin=cameFrom(kind,target);
        if(origin.isEmpty()||!hasASay(from,scope,target,origin))return false;
        // An admin is taken off by the owner, and by no other admin.
        if(!isOwner(from,origin)&&myLevel(scope,target)==Sharing.Level.ADMIN)return false;
        letGo(kind,target,everybodyIn(kind,target),when);
        return true;
    }

    /**
     * Which thing here a word about a note names, at the level a 0.1 device says it in (see {@link Receipt#left}): the
     * note itself; for a collection, the note's top collection here; for a book, its second. That is where a device
     * that knows three levels keeps its collection and its book, and where every note moved from 0.1 still is.
     */
    private String heardAbout(String note,Sharing.Scope scope) {
        if(scope==Sharing.Scope.PAGE)return get(note)==null?"":note;
        // A file shared on its own is named by itself: the envelope's sixteen bytes are its id.
        if(scope==Sharing.Scope.FILE)return file(note)==null?"":note;
        List<String> up=get(note)==null?new ArrayList<>():above(note);
        if(scope==Sharing.Scope.COLLECTION)return up.isEmpty()?"":up.get(0);
        if(scope==Sharing.Scope.BOOK)return up.size()<2?"":up.get(1);
        return "";
    }

    /** Whether a device may say who has a thing of somebody's: it is whose the thing is, or an admin of it here. */
    private boolean hasASay(String from,Sharing.Scope scope,String target,String origin) {
        if(isOwner(from,origin))return true;
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        for(Sharing.Rule rule:membership(scope,target))
            if((rule.address.equals(from)||(!key.isEmpty()&&key.equals(rule.key)))&&rule.level.shares())return true;
        return false;
    }

    /**
     * Somebody says they have left something. They are taken off it, as a decision like any other, so
     * that an older copy of the list cannot put them back; and what was still waiting for their answer
     * stops waiting.
     *
     * <p>As of when they left, and only where nothing has been decided about them since. It is said more
     * than once, because the first time may not arrive; somebody who has been given the thing again in
     * the meantime is not taken off it by an old goodbye turning up late.
     *
     * @param note any note out of what they left; which shelf that means is worked out from this phone's own
     * @param when when they left, by their clock
     * @return whether that changed anything here
     */
    boolean left(String address,String note,Sharing.Scope scope,long when) {
        if(scope==null)return false;
        if(when<=0)when=System.currentTimeMillis();
        String target=heardAbout(note,scope);
        if(target==null||target.isEmpty())return false;
        Contact who=address(address);
        String key=who==null?"":canonical(who.signing);
        boolean any=false;
        for(Sharing.Rule rule:membership(scope,target)) {
            if(rule.level==Sharing.Level.GONE)continue;
            if(!rule.address.equals(address)&&(key.isEmpty()||!key.equals(rule.key)))continue;
            if(rule.changed>=when)continue;
            setLevel(scope,target,rule.address,Sharing.Level.GONE,null,when);
            any=true;
        }
        for(Outbox.Page page:pagesUnder(kindFor(scope),target))
            getWritableDatabase().delete("handed","address=? AND page=?",new String[]{address,page.id});
        getWritableDatabase().delete("handed","address=? AND page=?",new String[]{address,target});
        return any;
    }

    /**
     * Given again, after leaving. The leaving is forgotten and what is here is theirs once more, so what
     * arrives next is taken in like anything else of theirs.
     */
    void followAgain(String address,String note,Refusal left) {
        Tree tree=tree();
        boolean collection=tree.rows.containsKey(left.target);
        List<String> inside=collection?tree.within(left.target):new ArrayList<>();
        List<String> notes=collection?notesWithin(tree,left.target):new ArrayList<>();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.delete("refused","target=? AND gone=1",new String[]{left.target});
            ContentValues theirs=new ContentValues();theirs.put("theirs",1);
            ContentValues from=new ContentValues();from.put("theirs",1);from.put("origin",address);
            db.update("notes",from,"id=?",new String[]{note});
            // A collection, and whatever inside it, however deep, came from somebody too.
            if(collection)db.update("things",theirs,"id=?",new String[]{left.target});
            for(String one:inside)if(!one.equals(left.target))db.update("things",theirs,"id=? AND origin<>''",new String[]{one});
            for(String one:notes)db.update("notes",theirs,"id=? AND origin<>''",new String[]{one});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** The nearest thing a rule was given on - this, or any collection holding it, nearest first - or null. */
    Object[] givenOn(Sharing.Scope scope,String target,String name) {
        if(scope==null||target==null)return null;
        if(!membership(scope,target).isEmpty())return new Object[]{scope,target,name};
        if(scope==Sharing.Scope.LIBRARY)return null;
        List<String> up=above(target);
        for(int at=up.size()-1;at>=0;at--) {
            List<Sharing.Rule> rows=membership(Sharing.Scope.THING,up.get(at));
            if(!rows.isEmpty())return new Object[]{rows.get(0).scope,up.get(at),nameOf(up.get(at),true)};
        }
        return null;
    }

    /** What a collection at any depth is called, so the name can travel with a note out of it. */
    String nameOf(String id,boolean collection) {
        if(id==null||id.trim().isEmpty())return "";
        try(Cursor c=getReadableDatabase().query("things",new String[]{"name"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    /** What a file is called, in a sentence about it; empty for one not here. */
    String fileName(String id) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"name"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    /** What a thing is called in a sentence: a collection's name, a note's title; empty for everything. */
    String thingName(Branch.Kind kind,String id) {
        if(shelf(kind))return nameOf(id,true);
        if(kind==Branch.Kind.FILE)return fileName(id);
        if(kind!=Branch.Kind.PAGE)return "";
        Note note=get(id);
        return note==null?"":note.title==null||note.title.trim().isEmpty()?"Untitled":note.title.trim();
    }

    /**
     * What a device named in a list of people is called there, for a device never paired here: the list travels with
     * its names, so it can be said who it is. Empty where no list names it.
     */
    String memberName(String address) {
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"name"},"address=? AND TRIM(name)<>''",
                new String[]{address},null,null,"level>0 DESC, added ASC","1")) {
            if(c.moveToFirst())return c.getString(0);
        }
        // Or the name another list gave the same device under an address it had before: a key does not move.
        String key=keyOf(address);
        if(key.isEmpty())return "";
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"name"},"who=? AND TRIM(name)<>''",
                new String[]{key},null,null,"added ASC","1")) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    /** The key a device signs with, as kept: from its pairing, or from a list that named it; empty where neither says. */
    private String keyOf(String address) {
        Contact known=address(address);
        if(known!=null&&known.signing.length>0)return canonical(known.signing);
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"who"},"address=? AND who<>''",
                new String[]{address},null,null,"added ASC","1")) {
            return c.moveToFirst()?c.getString(0):"";
        }
    }

    /**
     * What a device is called on this device's screens, whether it was paired here or only named in a list: see
     * {@link SyncStatus#named}. Empty only for an empty address.
     */
    String nameFor(String address) {
        Contact known=address(address);
        // A list naming a device paired here, at an address it had before: what it is called here still wins over the
        // name the list gave it, which for one of your devices is the one it had when the list was made.
        String key=keyOf(address);
        if(known==null&&!key.isEmpty())known=byKey(key);
        return SyncStatus.named(known==null?"":known.name,memberName(address),key,address);
    }

    /** The first rule whose list of people names this address, for a thing that is still here; null where none does. */
    Sharing.Rule listing(String address) {
        for(Sharing.Rule rule:shares())
            if(rule.address.equals(address)&&rule.level!=Sharing.Level.GONE&&!thingName(kindFor(rule.scope),rule.target).isEmpty())return rule;
        return null;
    }

    /** The first thing whose list of people names this address, by its name; empty where none does. */
    String listedIn(String address) {
        Sharing.Rule rule=listing(address);
        return rule==null?"":thingName(kindFor(rule.scope),rule.target);
    }

    /**
     * Whether this address may write back into this note, by whichever rule reaches it.
     *
     * <p>The sending end is the only end that knows: the rule lives here. So it is said in the parcel,
     * every time, and the receiving end can show what it is allowed rather than having to guess.
     */
    boolean mayWrite(String address,String collection,String book,String page) {
        return Boolean.TRUE.equals(Sharing.audience(shares(),collection,book,page).get(address));
    }

    /** The same along a thing's whole path: every collection above it from Home down, and then itself. */
    boolean mayWrite(String address,List<String> path) {
        return Boolean.TRUE.equals(Sharing.audience(shares(),path).get(address));
    }

    /**
     * What the device a note arrived from may do with it here: the rule that says the most among every
     * one that reaches the note - on the shelf it is on, or on the shelf it was sent out of, since a note
     * of theirs may have been tidied elsewhere here - or null where nothing names them.
     *
     * <p>This is what decides whether their words are written down. Asked after the list that came with
     * the note has been folded in, so that the first thing ever to arrive from somebody is reached by the
     * line saying they have it. Rows saying somebody is off a thing are read too: what arrives from
     * them is not taken in either, and they have something to be told.
     */
    Sharing.Rule standingOf(String from,String id,Parcel.Sent parcel) {
        List<Sharing.Rule> rules=everyRule();
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        Set<String> theirs=new HashSet<>();theirs.add(from);
        if(!key.isEmpty())for(Contact one:addresses())if(key.equals(canonical(one.signing)))theirs.add(one.address);
        Sharing.Rule most=null;
        Note here=get(id);
        // One of my own devices that has had this note writes in it wherever either of us has put it (decision 211): the
        // same rule as what is owed to it, so a note moved out of a shared folder on one device only is still taken in.
        if(here!=null)rules=withOwnHolders(rules,java.util.Collections.singletonList(new Outbox.Page(id,above(id),here.revision)),sent());
        if(here!=null)most=Sharing.standing(rules,pathOf(id),theirs,key);
        if(parcel!=null) {
            List<String> sent=sentPath(from,parcel);sent.add(id);
            Sharing.Rule by=Sharing.standing(rules,sent,theirs,key);
            if(by!=null&&(most==null||by.level.ordinal()>most.level.ordinal()))most=by;
        }
        return most;
    }

    /** The same for a collection arriving on its own (see {@link Carton}), by its id here. */
    private Sharing.Rule standingOf(String from,String here,List<Parcel.Step> path) {
        List<Sharing.Rule> rules=everyRule();
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        Set<String> theirs=new HashSet<>();theirs.add(from);
        if(!key.isEmpty())for(Contact one:addresses())if(key.equals(canonical(one.signing)))theirs.add(one.address);
        Sharing.Rule most=there("things",here)?Sharing.standing(rules,pathOf(here),theirs,key):null;
        List<String> sent=new ArrayList<>();
        for(Parcel.Step step:path){String one=shelfId(from,step.id);if(!one.isEmpty())sent.add(one);}
        if(!sent.isEmpty())sent.addAll(0,above(sent.get(0)));
        sent.add(here);
        Sharing.Rule by=Sharing.standing(rules,sent,theirs,key);
        if(by!=null&&(most==null||by.level.ordinal()>most.level.ordinal()))most=by;
        return most;
    }

    /** Every row of the membership tables, the people taken off included. */
    private List<Sharing.Rule> everyRule() {
        List<Sharing.Rule> rules=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("shares",null,null,null,null,null,"added ASC")) {
            while(c.moveToNext()){Sharing.Rule one=rule(c);if(one!=null)rules.add(one);}
        }
        return rules;
    }

    /**
     * Whether this phone may only read a note: it came from somebody, and nothing says this phone may
     * write in it. Asked by the page, which then takes no writing. A note this phone has left is its own
     * and is written in like any other.
     *
     * @return whether it is read-only, and the name of whoever it came from
     */
    Object[] readOnlyHere(String id) {
        Note note=get(id);
        if(note==null||!note.theirs)return new Object[]{false,""};
        Contact who=address(note.origin);
        return new Object[]{onlyReads(id),who==null?"":who.name};
    }

    /**
     * Whether a thing is still on the shelves: here, and neither binned nor archived.
     *
     * <p>Asked of the place you are standing in, because the place you were standing in yesterday can have
     * been put away since. A level that is gone lists nothing and says nothing, so without this the app
     * shows you the inside of a binned collection with its name at the top - and the library, one tap
     * above, saying there are no collections at all.
     */
    boolean stillThere(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return true;
        if(shelf(kind)&&home(id))return true;
        boolean note=kind==Branch.Kind.PAGE;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"id"},"id=? AND "+(note?HERE:LIVE),
                new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return false;
        }
        // And everything that holds it: a collection put in the bin takes what is inside it along, however deep.
        Tree tree=tree();
        return tree.live(above(tree,id));
    }

    /**
     * Which collection a note is in, and which collection a collection is in: what an undo needs to put one back.
     * Empty for one on Home, which is where moving it to empty puts it back.
     */
    String bookOf(String note){String said=parentOf("notes","book",note);return said==null||home(said)?"":said;}
    String collectionOfBook(String book){String said=parentOf("things","parent",book);return said==null||home(said)?"":said;}

    /**
     * What holds a thing, for saying where it is once it is put back (decision 370): the folder a note or a folder is in;
     * the folder or the note a file is kept with. Null on Home.
     */
    Branch holder(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.FILE) {
            Held held=file(id);
            if(held==null||held.note==null||home(held.note))return null;
            Branch.Kind with=held.held==Branch.Kind.PAGE?Branch.Kind.PAGE:Branch.Kind.COLLECTION;
            return new Branch(with,held.note,"",thingName(with,held.note),"",0,0,false);
        }
        String in=kind==Branch.Kind.PAGE?bookOf(id):collectionOfBook(id);
        return in==null||in.isEmpty()?null:new Branch(Branch.Kind.COLLECTION,in,"",nameOf(in,true),"",0,0,false);
    }

    /** The revision of this note that an address was last known to have. */
    /** The revision this phone takes itself and that address to have last both had. */
    long agreedAt(String note,String address){return lastSeen(note,address);}

    private long lastSeen(String note,String address) {
        // What the two last agreed on, which is not what was last delivered - see SchemaMigrations.AGREED.
        try(Cursor c=getReadableDatabase().query("sent",new String[]{"agreed"},"page=? AND address=?",
                new String[]{note,address},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    /** Deletes a page outright. The app has no trash to hide it in, so nothing pretends it is recoverable. */
    void remove(String id) { getWritableDatabase().delete("notes","id=?",new String[]{id}); getWritableDatabase().delete("writers","note=?",new String[]{id}); getWritableDatabase().delete("tab_looks","note=?",new String[]{id}); }

    /** The page written to most recently, anywhere on the shelves, or null on a first run. */
    Note latest() {
        // Not one inside a folder put away, or waiting to be accepted (decision 109): that is not to be opened yet.
        Tree tree=tree();
        try(Cursor c=getReadableDatabase().query("notes",null,HERE,null,null,null,"updated DESC")) {
            while(c.moveToNext())if(tree.live(tree.aboveIn(c.getString(c.getColumnIndexOrThrow("book"))))){Note n=read(c,true);n.looks=tabLooksOf(n.id);return n;}
            return null;
        }
    }

    /** Whether a page is stored, as {@link #get} would find it, without reading it. */
    boolean noteKept(String id) {
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst();
        }
    }

    /** The full page, or null if it is no longer stored. */
    Note get(String id) {
        Note n;
        try(Cursor c=getReadableDatabase().query("notes",null,"id=?",new String[]{id},null,null,null,"1")) {
            n=c.moveToFirst()?read(c,true):null;
        }
        if(n!=null)n.looks=tabLooksOf(id);
        return n;
    }

    /** Rows for one collection, or for Home, in the reader's own order, carrying previews rather than whole pages. */
    List<Note> pages(String book) {
        List<Note> notes=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("notes",ROW,HERE+" AND book=?",new String[]{home(book)?Things.HOME:book},null,null,ORDER)) {
            while(c.moveToNext())notes.add(read(c,false));
        }
        return notes;
    }

    /** One order for every level: where the reader put it, and for anything never dragged, newest first. */
    private static final String ORDER="place ASC, updated DESC";
    /**
     * On the shelves means neither put away nor in the bin, and not waiting to be accepted either: something another person
     * shared with me for the first time is shown nowhere but its line in Shared with me until I accept it (decision 109).
     * Every live list says so the same way.
     */
    private static final String HERE="deleted=0 AND archived=0 AND accepted=1";
    /** The same for a collection, whose row says it in the words the tree was made with. */
    private static final String LIVE="binned=0 AND archived=0 AND accepted=1";
    /** And the order collections are kept in, which is the same order in other words. */
    private static final String ORDINAL="ordinal ASC, updated DESC";
    private static final String[] ROW={"id","title","notebook","book","pinned","deleted","archived","updated","place",
        "colour","revision","theirs","origin","writes","substr(body,1,"+PREVIEW+") AS preview"};

    private static long whole(Cursor c,String column,long fallback) {
        int at=c.getColumnIndex(column);
        return at<0||c.isNull(at)?fallback:c.getLong(at);
    }
    private static String said(Cursor c,String column,String fallback) {
        int at=c.getColumnIndex(column);
        return at<0||c.isNull(at)?fallback:c.getString(at);
    }

    private static Note read(Cursor c,boolean complete) {
        Note n=new Note();
        n.id=c.getString(c.getColumnIndexOrThrow("id"));n.title=c.getString(c.getColumnIndexOrThrow("title"));
        n.notebook=c.getString(c.getColumnIndexOrThrow("notebook"));n.book=c.getString(c.getColumnIndexOrThrow("book"));
        n.pinned=c.getInt(c.getColumnIndexOrThrow("pinned"))==1;
        n.deleted=c.getInt(c.getColumnIndexOrThrow("deleted"))==1;n.updated=c.getLong(c.getColumnIndexOrThrow("updated"));
        n.place=c.getLong(c.getColumnIndexOrThrow("place"));
        n.archived=c.getInt(c.getColumnIndexOrThrow("archived"))==1;
        n.colour=c.getInt(c.getColumnIndexOrThrow("colour"));
        n.rung=Reading.stored(whole(c,"rung",Reading.NONE));
        n.tone=(int)whole(c,"tone",Tint.USUAL);
        n.colourDecided=whole(c,"colourDecided",0L);n.toneDecided=whole(c,"toneDecided",0L);
        n.lines=whole(c,"lines",1)!=0;
        // Read for what is there rather than for what ought to be: a row fetched with fewer columns — a list
        // row, or one from an older read — must not take the app down, it must simply say less.
        n.revision=whole(c,"revision",0);
        n.theirs=whole(c,"theirs",0)==1;
        n.writes=whole(c,"writes",0)==1;
        n.origin=said(c,"origin","");
        n.complete=complete;
        if(complete){n.body=c.getString(c.getColumnIndexOrThrow("body"));n.preview=n.body.length()>PREVIEW?n.body.substring(0,PREVIEW):n.body;}
        else n.preview=c.getString(c.getColumnIndexOrThrow("preview"));
        return n;
    }

    // ---- looking for something, and seeing the whole of it -----------------------------------------------

    /**
     * Everywhere a word turns up, across the whole pad.
     *
     * <p>Notes first and then the shelves that hold them, because a word is usually something somebody
     * wrote rather than something they named. Only what is on the shelves: the archive and the bin are
     * places you go on purpose, and a search that quietly returned what you had thrown away would be
     * offering you back a decision you had already made.
     */
    List<Branch> looking(String term) {
        List<Branch> found=new ArrayList<>();
        String tidy=Find.tidy(term);
        if(tidy.isEmpty())return found;
        String like=Find.like(tidy);
        Tree tree=tree();
        String sql="SELECT n.id,n.title,n.body,n.colour,n.book FROM notes n"
            +" WHERE n.deleted=0 AND n.archived=0 AND n.accepted=1 AND (n.title LIKE ? ESCAPE '\\' OR n.body LIKE ? ESCAPE '\\')"
            +" ORDER BY n.updated DESC LIMIT 200";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{like,like})) {
            while(c.moveToNext()) {
                List<String> up=tree.aboveIn(c.getString(4));
                if(!tree.live(up))continue;
                Note page=new Note();
                page.id=c.getString(0);page.title=c.getString(1)==null?"":c.getString(1);
                page.body=c.getString(2)==null?"":c.getString(2);page.preview=page.body;
                String where=tree.names(up);
                String said=Find.around(Find.holds(page.title,tidy)?page.title:PictureLines.any(page.body)?PictureLines.plain(page.body,Say.t(PictureLines.SAID)):page.body,tidy);
                found.add(new Branch(Branch.Kind.PAGE,page.id,"",page.heading(),
                    where.trim().isEmpty()?said:where+" \u00b7 "+said,0,0,false,c.getInt(3)));
            }
        }
        // Collections at every depth, each saying where it is.
        String shelves="SELECT id,name,parent,tint FROM things WHERE "+LIVE
            +" AND name LIKE ? ESCAPE '\\' ORDER BY "+ORDINAL+" LIMIT 120";
        try(Cursor c=getReadableDatabase().rawQuery(shelves,new String[]{like})) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                if(!tree.live(up))continue;
                found.add(new Branch(Branch.Kind.COLLECTION,c.getString(0),home(c.getString(2))?Sharing.EVERYTHING:c.getString(2),
                    c.getString(1),up.isEmpty()?Say.t("folder"):Say.t("folder in {0}",tree.names(up)),0,0,true,c.getInt(3)));
            }
        }
        dress(found);
        return found;
    }

    /**
     * What was kept to hand, whatever level it sits at.
     *
     * <p>A favourite is a thing you come back to, so the list is in the order they were made favourites
     * rather than the order they were last touched - that is what {@link #lately} is for, and a list that
     * reshuffled itself every time you opened something would not be somewhere to keep anything.
     */
    List<Branch> favourites() {
        List<Branch> kept=new ArrayList<>();
        Tree tree=tree();
        // Collections at every depth, those on Home first and then each level in, as the dock was first filled.
        List<Object[]> shelves=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,tint,parent FROM things WHERE favourite=1 AND "+LIVE
                +" ORDER BY "+ORDINAL,null)) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                if(!tree.live(up))continue;
                shelves.add(new Object[]{up.size(),new Branch(Branch.Kind.COLLECTION,c.getString(0),
                    home(c.getString(3))?Sharing.EVERYTHING:c.getString(3),c.getString(1),
                    up.isEmpty()?Say.t("folder"):Say.t("folder in {0}",tree.names(up)),0,0,true,c.getInt(2))});
            }
        }
        shelves.sort((one,other)->Integer.compare((Integer)one[0],(Integer)other[0]));
        for(Object[] one:shelves)kept.add((Branch)one[1]);
        try(Cursor c=getReadableDatabase().query("notes",ROW,"pinned=1 AND "+HERE,null,null,null,ORDER)) {
            while(c.moveToNext()) {
                Note page=read(c,false);
                List<String> up=tree.aboveIn(page.book);
                if(!tree.live(up))continue;
                kept.add(new Branch(Branch.Kind.PAGE,page.id,home(page.book)?Sharing.EVERYTHING:page.book,page.heading(),
                    noteIn(page.book),0,0,false,page.colour));
            }
        }
        return kept;
    }

    /**
     * What the dock holds, in its order: notes and folders, favourites or not, each left out while it is put away and back
     * when it returns (decision 190).
     */
    private List<Branch> docked() {
        Tree tree=tree();
        List<Object[]> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,tint,parent,docked FROM things WHERE docked>0 AND "+LIVE,null)) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                if(!tree.live(up))continue;
                all.add(new Object[]{c.getInt(4),new Branch(Branch.Kind.COLLECTION,c.getString(0),
                    home(c.getString(3))?Sharing.EVERYTHING:c.getString(3),c.getString(1),
                    up.isEmpty()?Say.t("folder"):Say.t("folder in {0}",tree.names(up)),0,0,true,c.getInt(2))});
            }
        }
        Map<String,Integer> at=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,docked FROM notes WHERE docked>0",null)){while(c.moveToNext())at.put(c.getString(0),c.getInt(1));}
        try(Cursor c=getReadableDatabase().query("notes",ROW,"docked>0 AND "+HERE,null,null,null,ORDER)) {
            while(c.moveToNext()) {
                Note page=read(c,false);
                List<String> up=tree.aboveIn(page.book);
                if(!tree.live(up))continue;
                all.add(new Object[]{at.getOrDefault(page.id,0),new Branch(Branch.Kind.PAGE,page.id,home(page.book)?Sharing.EVERYTHING:page.book,page.heading(),
                    noteIn(page.book),0,0,false,page.colour)});
            }
        }
        all.sort((one,other)->Integer.compare((Integer)one[0],(Integer)other[0]));
        List<Branch> out=new ArrayList<>();
        for(Object[] one:all)out.add((Branch)one[1]);
        return out;
    }

    /** What was written in most recently, newest first. Notes: a shelf is not a thing you write on. */
    List<Branch> lately(int most) {
        List<Branch> recent=new ArrayList<>();
        Tree tree=tree();
        String sql="SELECT n.id,n.title,substr(n.body,1,"+PREVIEW+"),n.colour,n.book FROM notes n"
            +" WHERE n.deleted=0 AND n.archived=0 AND n.accepted=1 ORDER BY n.updated DESC LIMIT "+Math.max(1,most);
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            while(c.moveToNext()) {
                // Not one inside something put away, or waiting to be accepted (decision 109).
                if(!tree.live(tree.aboveIn(c.getString(4))))continue;
                Note page=new Note();
                page.title=c.getString(1)==null?"":c.getString(1);
                page.preview=c.getString(2)==null?"":c.getString(2);
                recent.add(new Branch(Branch.Kind.PAGE,c.getString(0),"",page.heading(),
                    tree.names(tree.aboveIn(c.getString(4))),0,0,false,c.getInt(3)));
            }
        }
        dress(recent);
        return recent;
    }

    /**
     * How long this thing waits after the writing stops before it goes, in seconds.
     *
     * <p>Its own setting, or that of the collection it is in, or the one above that, and so on up to Home, where
     * it is the one everything starts with. The same way a colour is inherited, and for the same reason: setting
     * a thing once at the top is what makes a setting worth having.
     *
     * @return seconds to wait, or {@link #WHEN_ASKED} for a thing that goes only when somebody says so
     */
    int pauseFor(Branch.Kind kind,String id) {
        int own=pauseOn(kind,id);
        if(own!=0)return own;
        if(kind==Branch.Kind.PAGE||shelf(kind)) {
            List<String> up=above(id);
            for(int at=up.size()-1;at>=0;at--){int set=pauseOn(Branch.Kind.COLLECTION,up.get(at));if(set!=0)return set;}
        }
        return usually;
    }

    /** What a thing waits when nobody has said otherwise, and what "only when asked" is written as. */
    static final int USUALLY=10, WHEN_ASKED=-1;
    /**
     * "Right away": a second after the writing pauses. Not every keystroke - the page is written down when the typing
     * stops, and only then counted from - so a word does not go in pieces. Kept as a wait like any other, above 0,
     * which is "takes after what holds it", and so never taken for only when asked.
     */
    static final int RIGHT_AWAY=1;
    /** What Right away costs, said once under every list that offers it. */
    static final String RIGHT_AWAY_COSTS="Right away sends after each pause in your writing: more messages, and the other screens change while you write.";
    /**
     * What a thing waits when nothing on it or above it says otherwise: the app's own setting (Settings, Sync),
     * or {@link #USUALLY} until it has one. {@link #WHEN_ASKED} means only when Sync now is pressed.
     */
    volatile int usually=USUALLY;

    /** What is set on this thing itself, where 0 means it takes after whatever holds it. */
    int pauseOn(Branch.Kind kind,String id) {
        try(Cursor c=getReadableDatabase().query(shelf(kind)?"things":"notes",new String[]{"pause"},"id=?",new String[]{id},
                null,null,null,"1")) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    void setPause(Branch.Kind kind,String id,int seconds) {
        ContentValues v=new ContentValues();v.put("pause",seconds);
        getWritableDatabase().update(shelf(kind)?"things":"notes",v,"id=?",new String[]{id});
    }

    /** What the place that gathers favourites is known by, where a collection would have an id. */
    static final String FAVOURITES="favourites";
    /** And the drop box, where the files sent straight to a device are (see {@link Drop}). */
    static final String DROPS="drops";

    /** Everything that is a favourite, by id, whatever kind of thing it is. */
    Set<String> keptIds() {
        Set<String> all=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("things",new String[]{"id"},"favourite=1",null,null,null,null)) {
            while(c.moveToNext())all.add(c.getString(0));
        }
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id"},"pinned=1",null,null,null,null)) {
            while(c.moveToNext())all.add(c.getString(0));
        }
        return all;
    }

    /**
     * How many favourites there are to show: on the shelves, and inside nothing that has been put away.
     * The same things the place lists when it is opened, so its tile never promises more than is in it.
     */
    int keptCount(){return favourites().size();}

    /** Whether one thing is kept to hand. */
    boolean favourite(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.FILE)try(Cursor c=getReadableDatabase().query("files",new String[]{"starred"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getLong(0)>0;
        }
        try(Cursor c=getReadableDatabase().query(shelf(kind)?"things":"notes",new String[]{shelf(kind)?"favourite":"pinned"},
                "id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getInt(0)==1;
        }
    }

    /**
     * Kept to hand, or not. A new favourite goes into the dock too, at its end, and to the end of the favourites' order; one
     * that stops being a favourite leaves that order and stays in the dock (the owner, 2026-10-18: "removing a favourite
     * dont take it off the dock"; decision 190).
     */
    void keepToHand(Branch.Kind kind,String id,boolean kept) {
        // A file is starred on this device and listed among the favourites, after them; it has no place in the dock.
        if(kind==Branch.Kind.FILE){ContentValues v=new ContentValues();v.put("starred",kept?System.currentTimeMillis():0L);getWritableDatabase().update("files",v,"id=?",new String[]{id});return;}
        String table=shelf(kind)?"things":"notes";
        ContentValues v=new ContentValues();v.put(shelf(kind)?"favourite":"pinned",kept?1:0);
        if(!kept)v.put("dock",0);
        else try(Cursor c=getReadableDatabase().query(table,new String[]{"dock","docked"},"id=?",new String[]{id},null,null,null,"1")) {
            if(c.moveToFirst()&&c.getInt(0)==0)v.put("dock",lastOf("dock")+1);
            if(c.moveToFirst()&&c.getInt(1)==0)v.put("docked",lastOf("docked")+1);
        }
        getWritableDatabase().update(table,v,"id=?",new String[]{id});
    }

    /** The highest place given in this order, dock (the favourites') or docked (the dock's), 0 where none is. */
    private int lastOf(String column) {
        int most=0;
        for(String table:new String[]{"things","notes"})
            try(Cursor c=getReadableDatabase().rawQuery("SELECT MAX("+column+") FROM "+table,null)) {
                if(c.moveToFirst())most=Math.max(most,c.getInt(0));
            }
        return most;
    }

    /**
     * The whole pad at once: every collection however deep, and in each the collections it holds and then its
     * notes, each line as deep as it sits; and then whatever is on Home by itself.
     *
     * <p>Walking in and out of things shows you one room at a time, which is the right way to work and the
     * wrong way to remember where you put something. This is the plan of the building.
     */
    List<Branch> wholeTree() {
        List<Branch> tree=new ArrayList<>();
        Tree shelves=tree();
        Map<String,List<Note>> notes=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("notes",ROW,HERE,null,null,null,ORDER)) {
            while(c.moveToNext()){Note page=read(c,false);notes.computeIfAbsent(home(page.book)?Things.HOME:page.book,any->new ArrayList<>()).add(page);}
        }
        walk(tree,shelves,notes,Things.HOME,0,new HashSet<>());
        for(Note page:notes.getOrDefault(Things.HOME,java.util.Collections.<Note>emptyList()))
            tree.add(new Branch(Branch.Kind.PAGE,page.id,Sharing.EVERYTHING,page.heading(),page.rest(),0,0,false,page.colour,0,
                Sharing.state(new java.util.LinkedHashMap<>(),page.theirs),page.origin));
        Set<String> kept=keptIds();
        if(!kept.isEmpty())for(Branch one:tree)one.kept=kept.contains(one.id);
        dress(tree);
        return tree;
    }

    /** One collection's inside, depth first: each collection it holds, what that holds, and then its own notes. */
    private static void walk(List<Branch> into,Tree tree,Map<String,List<Note>> notes,String parent,int depth,Set<String> seen) {
        for(String id:tree.live(parent)) {
            if(!seen.add(id))continue;
            Row row=tree.rows.get(id);
            List<Note> pages=notes.getOrDefault(id,java.util.Collections.<Note>emptyList());
            into.add(new Branch(Branch.Kind.COLLECTION,id,home(parent)?Sharing.EVERYTHING:parent,row.name,
                Things.holds(tree.live(id).size(),pages.size()),depth,0,true,row.tint,0,
                Sharing.state(new java.util.LinkedHashMap<>(),row.theirs),row.origin));
            walk(into,tree,notes,id,depth+1,seen);
            for(Note page:pages)
                into.add(new Branch(Branch.Kind.PAGE,page.id,id,page.heading(),page.rest(),depth+1,0,false,page.colour,0,
                    Sharing.state(new java.util.LinkedHashMap<>(),page.theirs),page.origin));
        }
    }

    // ---- collections ---------------------------------------------------------------------------------------

    /** The collections on Home. */
    List<Shelf> collections(){return shelvesIn(Things.HOME);}

    /** The collections inside one collection: what were its books, and any collection at all now. */
    List<Shelf> books(String collection){return shelvesIn(home(collection)?Things.HOME:collection);}

    /** What one collection holds of collections on the shelves, each with how many things it holds in turn. */
    private List<Shelf> shelvesIn(String parent) {
        List<Shelf> shelves=new ArrayList<>();
        String sql="SELECT t.id,t.name,(SELECT COUNT(*) FROM things i WHERE i.parent=t.id AND i.binned=0 AND i.archived=0)"
            +"+(SELECT COUNT(*) FROM notes n WHERE n.book=t.id AND n.deleted=0 AND n.archived=0) AS held,"
            +"t.tint,t.theirs,t.origin FROM things t WHERE t.parent=? AND t.binned=0 AND t.archived=0 ORDER BY t.ordinal ASC, t.updated DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{parent})) {
            while(c.moveToNext())shelves.add(new Shelf(c.getString(0),c.getString(1),c.getInt(2),c.getInt(3),
                c.getInt(4)==1,c.getString(5)));
        }
        return shelves;
    }

    /** A collection on Home. */
    Shelf addCollection(String name){return made(Things.HOME,name);}

    /** A collection inside a collection - or on Home, where that is what is named. */
    Shelf addBook(String collection,String name){return made(collection,name);}

    private Shelf made(String parent,String name) {
        String id=UUID.randomUUID().toString();
        long now=System.currentTimeMillis();
        ContentValues v=new ContentValues();v.put("id",id);v.put("parent",home(parent)?Things.HOME:parent);v.put("kind","collection");
        v.put("name",name);v.put("made",now);v.put("updated",now);v.put("ordinal",-now);
        if(getWritableDatabase().insert("things",null,v)<0)throw new IllegalStateException("Could not add the folder");
        return new Shelf(id,name,0,Tint.NONE);
    }

    /**
     * A collection to write a fresh page in: the first on the shelves that holds notes, or sits inside another
     * collection as a book did. A pad whose last one was deleted still has to have somewhere to write, so one
     * is made rather than the page landing nowhere.
     */
    String someBook() {
        Tree tree=tree();
        Set<String> holding=new HashSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT DISTINCT book FROM notes WHERE "+HERE,null)) {
            while(c.moveToNext())holding.add(c.getString(0));
        }
        for(Row row:tree.rows.values()) {
            if(row.away||!tree.live(tree.above(row.id)))continue;
            if(!Things.HOME.equals(row.parent)||holding.contains(row.id))return row.id;
        }
        List<String> top=tree.live(Things.HOME);
        String collection=top.isEmpty()?addCollection("My notes").id:top.get(0);
        return addBook(collection,"Notes").id;
    }

    void renameCollection(String id,String name){rename(id,name);}
    void renameBook(String id,String name){rename(id,name);}

    /** Any collection, renamed: its revision moves on, so one that travels on its own goes again (see {@link Carton}). */
    private void rename(String id,String name) {
        getWritableDatabase().execSQL("UPDATE things SET name=?,updated=?,revision=revision+1 WHERE id=?",
            new Object[]{name,System.currentTimeMillis(),id});
    }

    /**
     * The collection a collection sits in, so browsing can walk back up from a page: empty for one on Home, and
     * the first collection for one that is not here at all, as it always was.
     */
    String collectionOf(String book) {
        try(Cursor c=getReadableDatabase().query("things",new String[]{"parent"},"id=?",new String[]{book},null,null,null,"1")) {
            if(!c.moveToFirst())return SchemaMigrations.FIRST_COLLECTION;
            return home(c.getString(0))?"":c.getString(0);
        }
    }

    /** What a collection is called: any collection, at any depth, and Home by that name. */
    String collectionName(String collection) {
        if(home(collection))return "Home";
        try(Cursor c=getReadableDatabase().query("things",new String[]{"name"},"id=?",new String[]{collection},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):"My notes";
        }
    }

    /** A note's line where it is said where the note is: on Home, or in its folder; in the language in use. */
    private String noteIn(String book){return home(book)?Say.t("note on Home"):Say.t("note in {0}",bookName(book));}

    /** The same, where what was asked about was a book. */
    String bookName(String book) {
        if(home(book))return "Home";
        try(Cursor c=getReadableDatabase().query("things",new String[]{"name"},"id=?",new String[]{book},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):"Notes";
        }
    }

    // ---- who a level is shared with ----------------------------------------------------------------------

    /**
     * The library as one indented list: All collections, then each collection, then the books of the ones
     * opened, then their pages. Built in a single call so the tree is read and drawn as one piece, and so
     * every line already knows how many addresses it is shared with.
     */
    /** A level and what it holds, with how many addresses the level itself is shared with. */
    /** Two audiences as one. Somebody reached both ways is reached both ways. */
    private static Map<String,Boolean> with(Map<String,Boolean> one,Map<String,Boolean> two) {
        if(two==null||two.isEmpty())return one;
        Map<String,Boolean> all=new java.util.LinkedHashMap<>(one);
        for(Map.Entry<String,Boolean> who:two.entrySet())
            all.merge(who.getKey(),who.getValue(),(a,b)->a||b);
        return all;
    }

    static final class Level {
        final List<Branch> holds; final int shared;
        Level(List<Branch> holds,int shared){this.holds=holds;this.shared=shared;}
    }

    /**
     * What sits inside one level: on Home, its collections and then its notes; in a collection at any depth, the
     * collections it holds and then its notes, each in the owner's order.
     */
    Level inside(Branch.Kind level,String id){return inside(level,id,false);}

    /** @param dock with {@link Branch.Kind#FAVOURITES}, what the dock holds instead of the favourites (see {@link #dock}) */
    private Level inside(Branch.Kind level,String id,boolean dock) {
        // A collection level that names Home is Home: what a screen drawn before collections nested can ask for.
        if(shelf(level)&&home(id)){level=Branch.Kind.LIBRARY;id=Sharing.EVERYTHING;}
        List<Sharing.Rule> rules=shares();
        Tree tree=tree();
        // One read of what got through, then the same answer for every line of this level. A page counts
        // once however many addresses are owed it: the mark says a page is behind, not how many deliveries.
        List<Outbox.Page> under=pagesUnder(level,id);
        Map<String,Outbox.Page> byId=new HashMap<>();
        for(Outbox.Page page:under)byId.put(page.id,page);
        Map<String,Set<String>> owedIn=new HashMap<>();
        for(Outbox.Wait wait:Outbox.waiting(rules,under,sent())) {
            Outbox.Page where=byId.get(wait.page);
            if(where==null)continue;
            for(String key:where.path())owedIn.computeIfAbsent(key,any->new HashSet<>()).add(wait.page);
        }
        // Everybody anything underneath reaches, gathered per shelf, however far up.
        //
        // A note shared on its own used to leave the book and the collection holding it saying nothing at
        // all, so the only way to find out that something in a collection was going somewhere was to open
        // every note in it. A shelf says what is true of the things on it.
        Map<String,Map<String,Boolean>> reachedUnder=new HashMap<>();
        Set<String> theirsUnder=new HashSet<>();
        for(Outbox.Page page:under) {
            Map<String,Boolean> mine=Sharing.audience(rules,page.path());
            for(String key:page.above) {
                Map<String,Boolean> all=reachedUnder.computeIfAbsent(key,any->new java.util.LinkedHashMap<>());
                for(Map.Entry<String,Boolean> who:mine.entrySet())
                    all.merge(who.getKey(),who.getValue(),(a,b)->a||b);
            }
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT book FROM notes WHERE theirs=1 AND deleted=0 AND archived=0",null)) {
            while(c.moveToNext())theirsUnder.addAll(tree.aboveIn(c.getString(0)));
        }
        // How much each collection holds, for the line that says so.
        Map<String,Integer> notesIn=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT book,COUNT(*) FROM notes WHERE "+HERE+" GROUP BY book",null)) {
            while(c.moveToNext())notesIn.put(home(c.getString(0))?Things.HOME:c.getString(0),c.getInt(1));
        }
        Sharing.Scope scope=level==Branch.Kind.LIBRARY?Sharing.Scope.LIBRARY:shelf(level)?Sharing.Scope.THING:null;
        List<Branch> lines=new ArrayList<>();
        final Set<String> kept=keptIds();
        if(level==Branch.Kind.LIBRARY||shelf(level)) {
            boolean top=level==Branch.Kind.LIBRARY;
            String here=top?Things.HOME:id;
            // First, and only once something is a favourite: an empty place on somebody's first screen is
            // a thing to wonder about. Counted from what it will actually show, so it never opens on nothing.
            int held=top?keptCount():0;
            if(held>0)lines.add(new Branch(Branch.Kind.FAVOURITES,FAVOURITES,Sharing.EVERYTHING,"Favourites",
                held+(held==1?" favourite":" favourites"),0,0,true));
            // The collections in it, then its notes: a collection's inside is both now (docs/HOME.md, decision 13).
            for(String one:tree.live(here))
                lines.add(shelfLine(tree,one,rules,reachedUnder,owedIn,theirsUnder,notesIn));
            for(Note page:pages(here)) {
                List<String> path=tree.aboveIn(page.book);path.add(page.id);
                Map<String,Boolean> reaches=Sharing.audience(rules,path);
                lines.add(new Branch(Branch.Kind.PAGE,page.id,top?Sharing.EVERYTHING:id,page.heading(),page.rest(),0,
                    reaches.size(),false,page.colour,held(owedIn,page.id),
                    Sharing.state(reaches,page.theirs),page.origin));
            }
            // Then the drop box, after the collections, as the PC has it under All collections: a place of its own, not
            // one of them. Only once files can come or have: before anything is paired it could only ever be empty.
            if(top&&dropBoxShown())lines.add(new Branch(Branch.Kind.DROPS,DROPS,Sharing.EVERYTHING,"Drop box",
                Drop.boxDetail(freshTransfers(),looseHere()),0,0,true));
        } else if(level==Branch.Kind.ARCHIVE||level==Branch.Kind.BIN) {
            lines.addAll(heldIn(level==Branch.Kind.BIN));
        } else if(level==Branch.Kind.FAVOURITES) {
            // Every favourite, as the same line it is where it lives - the same mark, the same colour, the same
            // count - collections first, those on Home and then each level in, and then notes. Walked the way the
            // shelves are, so what is in the archive or the bin, or inside something that is, is not here.
            for(Branch one:dock?docked():favourites()) {
                if(one.kind==Branch.Kind.COLLECTION){lines.add(shelfLine(tree,one.id,rules,reachedUnder,owedIn,theirsUnder,notesIn));continue;}
                Outbox.Page page=byId.get(one.id);
                Note note=page==null?null:get(one.id);
                if(note==null)continue;
                Map<String,Boolean> reaches=Sharing.audience(rules,page.path());
                lines.add(new Branch(Branch.Kind.PAGE,note.id,one.parent,note.heading(),note.rest(),0,
                    reaches.size(),false,note.colour,held(owedIn,note.id),
                    Sharing.state(reaches,note.theirs),note.origin));
            }
        }
        // The archive and the bin are not things on the shelves: they are places to walk into, named in the
        // menu at every level rather than standing among the collections and notes they hold.
        // And which of them this phone has stopped taking in, so the mark on each can say so.
        Set<String> stopped=paused();
        List<String> levelPath=shelf(level)?Things.path(tree.parents,id):new ArrayList<>();
        boolean levelStopped=false;
        for(String one:levelPath)if(stopped.contains(one))levelStopped=true;
        if(!stopped.isEmpty())for(Branch one:lines)
            // Among the favourites a thing is not inside the place it is listed in, so it is asked itself.
            one.paused=level==Branch.Kind.FAVOURITES?pausedHere(one.kind,one.id)
                :stopped.contains(one.id)||levelStopped;
        if(!kept.isEmpty())for(Branch one:lines)one.kept=kept.contains(one.id);
        // And where each stands with the others, gathered per shelf as the owed pages are, for its mark.
        Map<String,List<SyncMark>> standingUnder=new HashMap<>();
        for(Map.Entry<String,Map<String,SyncMark>> page:standing(under).entrySet()) {
            Outbox.Page where=byId.get(page.getKey());
            for(String key:where.path())standingUnder.computeIfAbsent(key,any->new ArrayList<>()).addAll(page.getValue().values());
        }
        // And a collection waiting to go on its own to a device that has to be updated first: amber, on it and on whatever
        // holds it, as a note waiting is - so its box can say who needs to update (see SyncStatus.waits).
        for(String waits:cartonsForUpdate(shelf(level)?level:Branch.Kind.LIBRARY,shelf(level)?id:Sharing.EVERYTHING).keySet())
            for(String key:Things.path(tree.parents,waits))standingUnder.computeIfAbsent(key,any->new ArrayList<>()).add(SyncMark.WAITING);
        for(Branch one:lines){List<SyncMark> all=standingUnder.get(one.id);if(all!=null)one.standing=SyncMark.worst(all);}
        // And the icon and the picture each wears, so no screen asks for them one by one.
        dress(lines);
        return new Level(lines,scope==null?0:shared(rules,scope,id));
    }

    /** One collection's line: what it holds, who it and everything in it reaches, and how much of that is owed. */
    private static Branch shelfLine(Tree tree,String id,List<Sharing.Rule> rules,Map<String,Map<String,Boolean>> reachedUnder,
                                    Map<String,Set<String>> owedIn,Set<String> theirsUnder,Map<String,Integer> notesIn) {
        Row row=tree.rows.get(id);
        Map<String,Boolean> reaches=with(Sharing.audience(rules,Things.path(tree.parents,id)),reachedUnder.get(id));
        return new Branch(Branch.Kind.COLLECTION,id,Things.HOME.equals(row.parent)?Sharing.EVERYTHING:row.parent,row.name,
            Things.holds(tree.live(id).size(),notesIn.getOrDefault(id,0)),0,reaches.size(),true,row.tint,held(owedIn,id),
            Sharing.state(reaches,row.theirs||theirsUnder.contains(id)),row.origin);
    }

    // ---- Home, and what each collection holds, as the grid draws it (docs/HOME.md, step 2) ------------------------

    /** What a collection is called until somebody names it: one just made, or two notes just put together. */
    static final String UNTITLED="Untitled";

    /**
     * What Home or one collection holds, as its grid shows it: its collections and its notes in the owner's order - one
     * order for both, by where each was put, and the newest first where two were put nowhere different - then the files
     * kept with it, the newest first. Each collection and note is the line {@link #inside} makes, with its mark, its
     * colour and where it stands; each file a {@link Branch.Kind#FILE} line, new until it is opened. The Favourites
     * collection is not among them: the grid shows it first on Home whenever {@link #favouritesBeyondDock} holds anything.
     * Every line's parent is what {@link #inside} names: {@link Sharing#EVERYTHING} on Home, else the collection.
     *
     * @param collection a collection's id, or Home: {@link Things#HOME}, {@link Sharing#EVERYTHING} or empty
     */
    /**
     * Whether a row is drawn in a grid: shown there, or there and shown nowhere else that is still to be seen. A thing shown
     * in a collection that has since been put away comes back to where it really is, rather than being nowhere.
     */
    private boolean showsHere(String here,String real,String shown) {
        String place=shown==null||shown.isEmpty()?"":home(shown)?Things.HOME:shown;
        if(place.isEmpty()||place.equals(real))return here.equals(real);
        // Shared with me is a place, always there to be seen, as Home is (decision 94); so is Temp, whose card lists what is
        // shown there from {@link #temporary} (decision 98), so a file shown in Temp is drawn on no grid.
        boolean seen=place.equals(Things.HOME)||place.equals(SHARED)||place.equals(TEMP)||shelfLive(place);
        return seen?here.equals(place):here.equals(real);
    }
    /** Where a search line says a thing shown somewhere other than where it is kept (decision 122). */
    private String shownWords(String shown,String whereItIs) {
        String place=shownPlace(shown);
        return place==null?whereItIs:Say.t("in {0}",place);
    }
    /**
     * The place a thing is shown in other than where it is kept, by its name in the language in use; null where it is shown
     * where it is kept. Its own, so no caller takes the sentence apart for the name (Accept's words, decision 122).
     */
    private String shownPlace(String shown) {
        if(shown==null||shown.isEmpty()||home(shown))return null;
        if(SHARED.equals(shown))return Say.t(SHARED_WITH_ME);
        if(TEMP.equals(shown))return Say.t("Temp");
        String name=collectionName(shown);
        return name==null||name.isEmpty()?null:name;
    }

    private boolean shelfLive(String id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM things WHERE id=? AND "+LIVE,new String[]{id})){return c.moveToFirst();}
    }

    /** Where a note or a collection is shown on this device: its own place there, or empty where it is shown where it is. */
    String shownIn(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return "";
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"shown"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";
        }
    }

    /**
     * A note or a collection shown in another collection, or on Home, on this device only, and left where it really is: who
     * has it, and everything that goes with it, is as it was (the owner, 2026-10-03). Shown where it really is, it is
     * simply there again. Never inside itself, as shown or as it is.
     *
     * @return where it was shown before, for an undo: empty where that was where it is
     */
    String showIn(Branch.Kind kind,String id,String where) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))throw new IllegalArgumentException("Only a note or a folder can be put there.");
        String place=where==null||where.isEmpty()?"":home(where)?Things.HOME:where;
        String real=kind==Branch.Kind.PAGE?bookOf(id):collectionOfBook(id);
        if(real==null||real.isEmpty())real=Things.HOME;
        if(place.equals(real))place="";
        if(shelf(kind)&&!place.isEmpty()&&!place.equals(Things.HOME)&&shownUnder(place,id))
            throw new IllegalArgumentException("A folder cannot go inside itself.");
        String was=shownIn(kind,id);
        ContentValues v=new ContentValues();v.put("shown",place);
        getWritableDatabase().update(table(kind),v,"id=?",new String[]{id});
        return was;
    }

    /** Whether a collection is, as this device shows things, the given one or inside it: going up from it, shown or real. */
    private boolean shownUnder(String collection,String outer) {
        Set<String> seen=new HashSet<>();String at=collection;
        while(at!=null&&!at.isEmpty()&&!home(at)&&seen.add(at)) {
            if(at.equals(outer))return true;
            String shown=shownIn(Branch.Kind.COLLECTION,at);
            at=!shown.isEmpty()&&(home(shown)||shelfLive(shown))?shown:collectionOfBook(at);
        }
        return false;
    }

    /** Whether a note or a collection came from somebody else: placed anywhere here, it stays where their sharing has it. */
    boolean theirs(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return false;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"theirs"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getInt(0)==1;
        }
    }

    /**
     * Whether a note or a folder came from another person: what a move only shows somewhere else on this device. One from the
     * owner's own devices is the owner's to put anywhere, and is moved for real (the owner, 2026-10-18; decision 195).
     */
    boolean someoneElses(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return false;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"theirs","origin"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst()||c.getInt(0)!=1)return false;
            return !mineDevice(c.isNull(1)?"":c.getString(1),"");
        }
    }

    /**
     * Everything in a shared folder shared (the owner, 2026-10-18: "when I share a folder, everything in it is shared even if
     * this would create a duplicate"; decision 195). A note only shown in a folder that reaches somebody is put in it for
     * real: the owner's own moved there; another person's copied there as the owner's own, its files with it, and itself
     * back where it really is. Cheap where nothing is shown elsewhere, so it is asked whenever Home is read.
     *
     * @return the notes now really in a shared folder, to be sent
     */
    List<String> intoSharedFolders() {
        List<String[]> shown=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,shown FROM notes WHERE shown IS NOT NULL AND shown<>'' AND "+HERE,null)) {
            while(c.moveToNext())shown.add(new String[]{c.getString(0),c.getString(1)});
        }
        List<String> done=new ArrayList<>();
        for(String[] one:shown) {
            String id=one[0],folder=one[1];
            if(home(folder)||SHARED.equals(folder)||TEMP.equals(folder)||!shelfLive(folder))continue;
            if(everybodyIn(Branch.Kind.COLLECTION,folder).isEmpty())continue;
            if(!someoneElses(Branch.Kind.PAGE,id)){movePage(id,folder);shownWhereItIs(Branch.Kind.PAGE,id);done.add(id);continue;}
            Note was=get(id);if(was==null)continue;
            Note copy=new Note();copy.book=folder;copy.title=was.title;copy.body=was.body;copy.colour=was.colour;copy.lines=was.lines;copy.by=Writers.ME;
            save(copy);
            for(Held file:notAway(filesOf(Branch.Kind.PAGE,id)))
                try {
                    Held made=opening(Branch.Kind.PAGE,copy.id,file.name,file.kind,file.bytes);
                    java.nio.file.Files.copy(fileFor(file.id).toPath(),fileFor(made.id).toPath());
                    keep(made);
                    // Under the same tab in the copy as in the note (decision 299).
                    String under=tabOf(file.id);if(!under.isEmpty())tabFile(made.id,under);
                } catch(Exception notCopied){/* the note goes without that file; the original keeps it */}
            shownWhereItIs(Branch.Kind.PAGE,id);
            done.add(copy.id);
        }
        return done;
    }

    List<Branch> contents(String collection) {
        boolean top=home(collection);
        String here=top?Things.HOME:collection;
        Level level=top?inside(Branch.Kind.LIBRARY,Sharing.EVERYTHING):inside(Branch.Kind.COLLECTION,collection);
        // Where each was put, and when it was last written, for the one order both kinds are drawn in.
        // And the cell each was put in, where it has one (see Layout).
        Map<String,long[]> at=new HashMap<>();
        // And what is shown here from elsewhere, by where it really is; what is here and shown elsewhere is not drawn here.
        Map<String,String> visiting=new HashMap<>();
        // What is temporary is in Temp, and on Home as well only where Temp's "Also show on Home" says so (the owner,
        // 2026-10-11: "show also on home is off but it still shows there"; decision 98 widened to notes and folders).
        boolean tempOff=top&&!tempOnHome();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,ordinal,updated,cell,page,shown,parent,until FROM things WHERE (parent=? OR shown=?) AND "+LIVE,new String[]{here,here})) {
            while(c.moveToNext()) {
                String id=c.getString(0),shown=c.getString(5),parent=c.getString(6);
                if(!showsHere(here,parent,shown))continue;
                if(tempOff&&c.getLong(7)>0)continue;
                if(!here.equals(parent))visiting.put(id,parent);
                at.put(id,new long[]{c.getLong(1),c.getLong(2),c.getLong(3),c.getLong(4)});
            }
        }
        // Read me on Home only while Show on Home says so (the owner, 2026-10-19: "we have to add the Read me in the list of
        // items to show or not on the home page"; decision 214). It stays in Recent and search either way.
        Set<String> readMe=top&&!readMeOnHome()?ids(getReadableDatabase(),"SELECT id FROM notes WHERE title IN (?,?)",READ_ME_TITLES):Set.of();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,place,updated,cell,page,shown,book,until FROM notes WHERE (book=? OR shown=?) AND "+HERE,new String[]{here,here})) {
            while(c.moveToNext()) {
                String id=c.getString(0),shown=c.getString(5),book=home(c.getString(6))?Things.HOME:c.getString(6);
                if(!showsHere(here,book,shown))continue;
                if(readMe.contains(id))continue;
                if(tempOff&&c.getLong(7)>0)continue;
                if(!here.equals(book))visiting.put(id,book);
                at.put(id,new long[]{c.getLong(1),c.getLong(2),c.getLong(3),c.getLong(4)});
            }
        }
        List<Branch> lines=new ArrayList<>();
        for(Branch one:level.holds)if((one.kind==Branch.Kind.COLLECTION||one.kind==Branch.Kind.PAGE)&&at.containsKey(one.id))lines.add(one);
        // Each thing shown here from elsewhere, as the level it really is in draws it: its marks are where it really is.
        for(String from:new HashSet<>(visiting.values())) {
            Level there=home(from)?inside(Branch.Kind.LIBRARY,Sharing.EVERYTHING):inside(Branch.Kind.COLLECTION,from);
            for(Branch one:there.holds)if((one.kind==Branch.Kind.COLLECTION||one.kind==Branch.Kind.PAGE)&&from.equals(visiting.get(one.id)))lines.add(one);
        }
        // One sort, which keeps the order inside gave where two were put in the same place: collections before notes.
        lines.sort((one,other)->{
            long[] a=at.get(one.id),b=at.get(other.id);
            return a[0]!=b[0]?Long.compare(a[0],b[0]):Long.compare(b[1],a[1]);
        });
        for(Branch one:lines){one.cell=(int)at.get(one.id)[2];one.page=(int)at.get(one.id)[3];}
        String parent=top?Sharing.EVERYTHING:collection;
        Map<String,int[]> fileCells=new HashMap<>();
        // A file in the archive or the bin is not drawn where it is (decision 87); it still travels as it did.
        Set<String> putAway=new HashSet<>();
        // And one that came on its own is drawn where it was shown when it came (Shared with me, unless Settings said
        // otherwise) and not where it is kept, which is Home (decision 92); where that collection is gone, on Home again.
        Set<String> elsewhere=new HashSet<>(),theirs=new HashSet<>();List<String> visitingFiles=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,cell,page,away,note,shown,theirs,accepted,until FROM files WHERE (note=? OR shown=?) AND gone=0",new String[]{here,here})) {
            while(c.moveToNext()) {
                String id=c.getString(0),real=home(c.getString(4))?Things.HOME:c.getString(4);
                if(tempOff&&c.getLong(8)>0){elsewhere.add(id);continue;}
                // Waiting to be accepted (decision 109): drawn nowhere, though it is kept on Home.
                if(c.getInt(7)!=1){elsewhere.add(id);continue;}
                if(!showsHere(here,real,c.getString(5))){elsewhere.add(id);continue;}
                fileCells.put(id,new int[]{c.getInt(1),c.getInt(2)});if(c.getInt(3)!=0)putAway.add(id);
                if(c.getInt(6)==1)theirs.add(id);
                if(!here.equals(real))visitingFiles.add(id);
            }
        }
        List<Held> files=new ArrayList<>();
        for(Held file:filesOf(Branch.Kind.COLLECTION,here))if(!elsewhere.contains(file.id))files.add(file);
        for(String id:visitingFiles){Held file=file(id);if(file!=null)files.add(file);}
        List<Sharing.Rule> rules=shares();
        for(Held file:files) {
            if(putAway.contains(file.id))continue;
            // The mark a note wears, from the people it reaches, amber while one of them has not said it has it. Shared on its
            // own or by the folder keeping it, as a note in that folder is: a picture in a shared folder wore no mark at all
            // beside its notes' green checks (the owner, 2026-11-15, with a screenshot: "the image should have the green check too").
            Map<String,Boolean> reaches=here.equals(Things.HOME)?looseAudience(rules,file.id):Sharing.audience(rules,filePath(file.id));
            Sharing.State state=Sharing.state(reaches,theirs.contains(file.id));
            int waiting=fileOwed(file.id,reaches,theirs.contains(file.id));
            Branch line=fileLine(file,parent,null,state,waiting);int[] cell=fileCells.get(file.id);
            // Owed to somebody and not up yet: it says it is uploading, since its sleeve waits for that (decision 94).
            line.uploading=waiting>0&&!sleeveReady(file.id);
            line.stamped=stampMark(file.id);
            line.cell=cell==null?Layout.NONE:cell[0];line.page=cell==null?Layout.NO_PAGE:cell[1];lines.add(line);
        }
        // The files' timers too, which inside did not see.
        timed(lines);
        return lines;
    }

    /**
     * Where the icons of one grid stand, written as the owner left them: each line's cell from {@code cells}, one
     * transaction, so a grid is never half moved (see {@link Layout#moveTo}). Kept on this device and never sent: where
     * you put a thing is yours. `updated` is untouched - putting a thing somewhere is not writing in it.
     */
    /**
     * Where Home's icons stand, written as the owner left them: each line's page and its cell on it, one write for the lot,
     * as {@link #place} writes a card's (docs/HOME.md, decision 50). Lines that are not a note, a collection or a file -
     * the places - are kept by each app in its own settings.
     */
    void placeOnPages(List<Branch> lines,Map<String,Layout.Spot> spots) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(Branch one:lines) {
                Layout.Spot at=spots.get(one.id);
                if(at==null)continue;
                String table=one.kind==Branch.Kind.PAGE?"notes":shelf(one.kind)?"things":one.kind==Branch.Kind.FILE?"files":null;
                if(table==null)continue;
                ContentValues v=new ContentValues();v.put("cell",at.cell());v.put("page",at.page());
                db.update(table,v,"id=?",new String[]{one.id});
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Home's icons put back exactly as they were - a cell and a page each, none at all included: what Undo writes. */
    void placeOnPages(List<Branch> lines,Map<String,Integer> cells,Map<String,Integer> pages) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(Branch one:lines) {
                Integer cell=cells.get(one.id),page=pages.get(one.id);
                if(cell==null||page==null)continue;
                String table=one.kind==Branch.Kind.PAGE?"notes":shelf(one.kind)?"things":one.kind==Branch.Kind.FILE?"files":null;
                if(table==null)continue;
                ContentValues v=new ContentValues();v.put("cell",cell);v.put("page",page);
                db.update(table,v,"id=?",new String[]{one.id});
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    void place(List<Branch> lines,Map<String,Integer> cells) {
        // An icon put somewhere by hand: the folder stands as it was put from now on, not in a chosen order (decision 336).
        for(Branch one:lines)if(one.parent!=null&&!folderOrder(one.parent).isEmpty())folderOrder(one.parent,"");
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(Branch one:lines) {
                Integer cell=cells.get(one.id);
                if(cell==null)continue;
                String table=one.kind==Branch.Kind.PAGE?"notes":shelf(one.kind)?"things":one.kind==Branch.Kind.FILE?"files":null;
                if(table==null)continue;
                ContentValues v=new ContentValues();v.put("cell",cell);
                db.update(table,v,"id=?",new String[]{one.id});
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** One file as a line: its name, and under it where it is, or its type and size; new until it is opened. */
    // ---- the order of a folder (decision 336, see FolderOrder) -------------------------------------------------------------

    private static final String FOLDER_ORDER="order.";

    /** How a folder's things are ordered, on this device: one of {@link FolderOrder#CHOICES}, or empty for as they were put. */
    String folderOrder(String folder){return where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString(FOLDER_ORDER+folder,"");}

    void folderOrder(String folder,String how) {
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString(FOLDER_ORDER+folder,how==null?"":how).apply();
    }

    /**
     * A folder's lines in the order they are drawn in. With a chosen order the cells they were put in do not count, and are
     * not written over, so nothing is lost by choosing; as they were put, they keep their cells and the rest follow, the
     * latest last.
     */
    List<Branch> inOrder(String folder,List<Branch> lines) {
        String how=folderOrder(folder);
        Map<String,FolderOrder.Facts> facts=factsOf(lines);
        List<Branch> out=FolderOrder.sorted(lines,how,one->one.name,one->facts.get(one.id));
        if(!how.isEmpty())for(Branch one:out)one.cell=Layout.NONE;
        return out;
    }

    private Map<String,FolderOrder.Facts> factsOf(List<Branch> lines) {
        List<String> notes=new ArrayList<>(),folders=new ArrayList<>(),files=new ArrayList<>();
        for(Branch one:lines) {
            if(one.kind==Branch.Kind.PAGE)notes.add(one.id);
            else if(shelf(one.kind))folders.add(one.id);
            else if(one.kind==Branch.Kind.FILE)files.add(one.id);
        }
        Map<String,FolderOrder.Facts> out=new HashMap<>();
        factsIn("SELECT id,arrived,updated,length(body),'' FROM notes",notes,FolderOrder.NOTE,out);
        // A folder weighs what it directly holds: what is in the folders inside it would be read for every folder on every drawing.
        factsIn("SELECT id,arrived,updated,(SELECT COALESCE(SUM(length(n.body)),0) FROM notes n WHERE n.book=t.id AND n.deleted=0)"
            +"+(SELECT COALESCE(SUM(f.bytes),0) FROM files f WHERE f.note=t.id AND f.gone=0),'' FROM things t",folders,FolderOrder.FOLDER,out);
        factsIn("SELECT id,arrived,added,bytes,name FROM files",files,FolderOrder.FILE,out);
        return out;
    }

    private void factsIn(String select,List<String> ids,String type,Map<String,FolderOrder.Facts> out) {
        for(int from=0;from<ids.size();from+=400) {
            List<String> part=ids.subList(from,Math.min(ids.size(),from+400));
            String marks=String.join(",",java.util.Collections.nCopies(part.size(),"?"));
            try(Cursor c=getReadableDatabase().rawQuery(select+" WHERE id IN ("+marks+")",part.toArray(new String[0]))) {
                while(c.moveToNext())out.put(c.getString(0),new FolderOrder.Facts(c.getLong(1),c.getLong(2),c.getLong(3),FolderOrder.type(type,c.getString(4))));
            }
        }
    }

    private static Branch fileLine(Held file,String parent,String detail){return fileLine(file,parent,detail,Sharing.State.HERE,0);}

    /** {@code state} is where a file shared on its own stands, and {@code waiting} how many devices it is owed to. */
    private static Branch fileLine(Held file,String parent,String detail,Sharing.State state,int waiting) {
        Branch line=new Branch(Branch.Kind.FILE,file.id,parent,file.name,
            detail!=null?detail:DropList.type(file.name)+" · "+Attachment.size(file.bytes),0,0,false,Tint.NONE,waiting,state,file.origin);
        line.fresh=file.fresh;
        return line;
    }

    /** A file has been opened here: it is not new any more. */
    void opened(String file) {
        ContentValues v=new ContentValues();v.put("fresh",0);
        getWritableDatabase().update("files",v,"id=? AND fresh=1",new String[]{file});
    }

    /** How many files on Home are new: come from another device, and not opened here yet. */
    int freshOnHome() {
        // Shown in Shared with me, or in a folder, is not new on Home (decision 122).
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM files WHERE note=? AND "+heldIs(Branch.Kind.COLLECTION)+" AND fresh=1 AND accepted=1 AND (shown IS NULL OR shown='' OR shown=?)",
                new String[]{Things.HOME,Things.HOME})) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /**
     * A collection made where the owner is: on Home, or inside any collection, called {@link #UNTITLED} until it is named.
     * It arrives first there, as anything made or moved does.
     *
     * @throws IllegalArgumentException where {@code parent} is not Home or a collection
     */
    Shelf addCollectionIn(String parent,String name) {
        if(!home(parent)&&!there("things",parent))throw new IllegalArgumentException("Only a folder can hold a folder.");
        Shelf made=made(parent,name==null||name.trim().isEmpty()?UNTITLED:name.trim());
        // Made in a temporary folder: temporary with it (decision 152).
        long until=untilIn(getReadableDatabase(),parent);
        if(until>0)getWritableDatabase().execSQL("UPDATE things SET until=? WHERE id=?",new Object[]{until,made.id});
        // And with its folder's colour, strength and icon, until it is given its own (decision 153).
        Object[] look=folderLook(getReadableDatabase(),parent);
        if(look!=null){getWritableDatabase().execSQL("UPDATE things SET tint=?,tone=?,icon=? WHERE id=?",new Object[]{look[0],look[1],look[2],made.id});
            return new Shelf(made.id,made.name,0,(Integer)look[0]);}
        return made;
    }
    // ---- Photos, and the folders shown as albums (decision 217; see Album) -------------------------------------------------

    /**
     * Photos on Home, made once on this device, at a start, a new install's or an update's (the owner, 2026-10-19: "It should
     * come by default on the Home page for new installs and updates"; decision 217): the same id on every device of the owner,
     * from the person's id (Album.photosId), so the devices that sync everything have one Photos between them. Not while this
     * device knows no person yet: it is made at a later start, never with an id of its own. Never again once made here, even
     * deleted or renamed; and where one with that id came from another device, that one is it. Shown as an album here.
     *
     * @return its id where it was made now, else null
     */
    String photosOnce() {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        if(!kept.getString(PHOTOS_MADE,"").isEmpty())return null;
        String person=kept.getString("person","");
        if(!Persons.isId(person))return null;
        String id=Album.photosId(person);boolean make=!there("things",id);
        if(make) {
            long now=System.currentTimeMillis();
            ContentValues v=new ContentValues();v.put("id",id);v.put("parent",Things.HOME);v.put("kind","collection");v.put("name",Album.PHOTOS);
            v.put("icon",Album.ICON);v.put("made",now);v.put("updated",now);v.put("ordinal",-now);
            if(getWritableDatabase().insert("things",null,v)<0)return null;
        }
        showAsAlbum(id,true);
        kept.edit().putString(PHOTOS_MADE,id).putString(PHOTOS_OWN,make?id:"").apply();
        return make?id:null;
    }
    /** Photos' id for the person this device belongs to, or empty while it knows none (see Album.photosId). */
    String photosShared() {
        String person=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString("person","");
        return Persons.isId(person)?Album.photosId(person):"";
    }
    /** The setting that says Photos was made on this device, or found here from another (decision 217): its id. */
    static final String PHOTOS_MADE="photosMade";
    /** And the one this device made itself, where it did: only that one is ever let go (see {@link #photosFollow}). */
    static final String PHOTOS_OWN="photosOwn";

    /**
     * The person this device belongs to, now one with another device of theirs (see Post.keepMe): Photos made here before, under
     * the id this device had alone, is let go while it is still as it was made, empty and called Photos, since the other
     * device's comes under the id they now share; that one is an album here too. Nothing anybody put in it is ever let go.
     */
    void photosFollow(String was,String now) {
        if(was==null||now==null||was.equals(now)||!Persons.isId(now))return;
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String made=kept.getString(PHOTOS_OWN,"");
        String shared=Album.photosId(now);
        // None made here yet (a new device, one person with another before its first Photos): theirs is it, as it is there,
        // and none is made here at a later start. Made here then, it came back on every device where the owner had deleted it.
        if(made.isEmpty()&&kept.getString(PHOTOS_MADE,"").isEmpty()){showAsAlbum(shared,true);kept.edit().putString(PHOTOS_MADE,shared).apply();return;}
        if(made.isEmpty()||!made.equals(Album.photosId(was)))return;
        SQLiteDatabase db=getWritableDatabase();
        boolean untouched;
        try(Cursor c=db.rawQuery("SELECT (SELECT COUNT(*) FROM things WHERE parent=?)+(SELECT COUNT(*) FROM notes WHERE book=?)+(SELECT COUNT(*) FROM files WHERE note=?),"
                +"(SELECT COUNT(*) FROM things WHERE id=? AND name=? AND parent=? AND binned=0 AND archived=0)",new String[]{made,made,made,made,Album.PHOTOS,Things.HOME})) {
            untouched=c.moveToFirst()&&c.getLong(0)==0&&c.getLong(1)==1;
        }
        if(untouched)db.execSQL("DELETE FROM things WHERE id=?",new Object[]{made});
        showAsAlbum(shared,true);
        kept.edit().putString(PHOTOS_MADE,shared).putString(PHOTOS_OWN,"").apply();
    }

    /** The folders this device shows as albums: its own view, kept in its settings, never sent (decision 217). */
    Set<String> albums() {
        Set<String> kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(ALBUMS,new HashSet<String>());
        return kept==null?new HashSet<>():new HashSet<>(kept);
    }
    boolean album(String id){return id!=null&&albums().contains(id);}
    /** Show as an album, from a folder's menu, on or off, here only. */
    void showAsAlbum(String id,boolean on) {
        if(id==null||id.isEmpty())return;
        Set<String> all=albums();
        if(on?all.add(id):all.remove(id))where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putStringSet(ALBUMS,all).apply();
    }
    static final String ALBUMS="albums";

    /** A folder's colour, strength and icon, for what is made in it; null for Home and for a folder not here. */
    private Object[] folderLook(SQLiteDatabase db,String folder) {
        if(folder==null||home(folder))return null;
        try(Cursor c=db.query("things",new String[]{"tint","tone","icon"},"id=?",new String[]{folder},null,null,null,"1")) {
            return c.moveToFirst()?new Object[]{c.getInt(0),c.getInt(1),c.isNull(2)?"":c.getString(2)}:null;
        }
    }

    /**
     * A folder's colour or strength, changed here or arriving, followed by what is in it that never had one decided of its
     * own, at any depth, as a setting on a folder is (the owner, 2026-10-11: "the setting at a level like the folder should
     * apply at everything in it, notes and subfolders, as long as it is not overwritten in the elements"; decision 153).
     * Nothing is owed for it: every device that has the folder does the same when its look comes.
     */
    private void followLook(SQLiteDatabase db,String folder,boolean colour,int value) {
        String decided=colour?"colourDecided":"toneDecided";
        db.execSQL("UPDATE notes SET "+(colour?"colour":"tone")+"=? WHERE book=? AND "+decided+"=0",new Object[]{value,folder});
        List<String> inner=new ArrayList<>();
        try(Cursor c=db.query("things",new String[]{"id"},"parent=? AND "+decided+"=0",new String[]{folder},null,null,null)){while(c.moveToNext())inner.add(c.getString(0));}
        for(String one:inner){db.execSQL("UPDATE things SET "+(colour?"tint":"tone")+"=? WHERE id=?",new Object[]{value,one});followLook(db,one,colour,value);}
    }
    /** A folder's icon, changed: followed by what in it still wore the one it had, with no picture of its own (decision 153). */
    private void followIcon(SQLiteDatabase db,String folder,String was,String now) {
        if(folder==null||was==null||now==null||was.equals(now))return;
        db.execSQL("UPDATE notes SET icon=? WHERE book=? AND IFNULL(icon,'')=? AND IFNULL(image,'')=''",new Object[]{now,folder,was});
        List<String> inner=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT id FROM things WHERE parent=? AND IFNULL(icon,'')=? AND IFNULL(image,'')=''",new String[]{folder,was})){while(c.moveToNext())inner.add(c.getString(0));}
        for(String one:inner){db.execSQL("UPDATE things SET icon=? WHERE id=?",new Object[]{now,one});followIcon(db,one,was,now);}
    }
    private String folderIcon(String folder) {
        try(Cursor c=getReadableDatabase().query("things",new String[]{"icon"},"id=?",new String[]{folder},null,null,null,"1")){return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";}
    }
    /** When the folder a thing is made in is to be gone; 0 for never, and for Home. */
    private long untilIn(SQLiteDatabase db,String folder) {
        if(folder==null||home(folder))return 0L;
        try(Cursor c=db.query("things",new String[]{"until"},"id=?",new String[]{folder},null,null,null,"1")){return c.moveToFirst()?c.getLong(0):0L;}
    }

    /**
     * One thing moved, as a drag on the grid moves it: a note into any collection or onto Home; a collection onto Home or
     * into any collection that is not itself or inside it, refused as {@link #moveBook} refuses; a file onto Home, into a
     * collection, or into a note, whose attachment it then is. What moves arrives first where it lands.
     *
     * @throws IllegalArgumentException where it cannot go there, said in words the person can be shown
     */
    void moveInto(Branch.Kind kind,String id,String into) {
        if(kind==Branch.Kind.FILE){moveFile(id,into);return;}
        if(shelf(kind)){moveBook(id,into);shownWhereItIs(kind,id);return;}
        if(kind!=Branch.Kind.PAGE)throw new IllegalArgumentException("Only a note, a folder or a file can be moved.");
        if(!home(into)&&!there("things",into))throw new IllegalArgumentException("Only a folder can hold a note.");
        movePage(id,into);
        shownWhereItIs(kind,id);
    }

    /** Moved for real: shown where it now is, and nowhere else (see {@link #showIn}). */
    private void shownWhereItIs(Branch.Kind kind,String id) {
        ContentValues v=new ContentValues();v.put("shown","");
        getWritableDatabase().update(table(kind),v,"id=? AND shown<>''",new String[]{id});
    }

    /**
     * A file kept somewhere else from now: on Home, with a collection, or with a note - the same bytes under the same id.
     * Where it lands it is this device's own, which no list from another device can take out again, and it is not new
     * any more. A collection it leaves or goes into has changed in what travels with it, and is owed again (see Carton).
     */
    private void moveFile(String file,String into) {
        Held one=file(file);
        if(one==null)throw new IllegalStateException("That file is not here any more.");
        boolean onHome=home(into),collection=!onHome&&there("things",into),note=!onHome&&!collection&&there("notes",into);
        if(!onHome&&!collection&&!note)throw new IllegalArgumentException("A file can go onto Home, into a folder or into a note.");
        if(note&&onlyReads(into))throw new IllegalArgumentException("That note is read only here.");
        long now=System.currentTimeMillis();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();
            v.put("note",onHome?Things.HOME:into);v.put("held",heldAs(note?Branch.Kind.PAGE:Branch.Kind.COLLECTION));
            // A new grid, so no cell of its own there yet: it takes the first free one (see Layout).
            v.put("place",-now);v.put("origin","");v.put("fresh",0);v.put("cell",Layout.NONE);
            // Moved for real: shown where it now is, and nowhere else, as a note is (decision 92).
            v.put("shown","");
            db.update("files",v,"id=?",new String[]{file});
            // Another note's tabs are not this one's: it goes under the first tab there, or the one open on that note's page.
            db.delete("filetab","id=?",new String[]{file});
            String[] open=tabOpen;
            if(note&&open!=null&&open[0].equals(into)&&!open[1].isEmpty())
                db.execSQL("INSERT INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{file,open[1],now});
            if(one.held!=Branch.Kind.PAGE&&!home(one.note))touched(db,one.note);
            if(collection)touched(db,into);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * The order of one grid - Home's or a collection's - written as the owner left it: collections, notes and files among
     * one another, each numbered by where it now stands, in one transaction so a grid is never half reordered. `updated`
     * is untouched: putting a thing somewhere is not writing on it. Collections and notes are drawn in this one order, and
     * files after them in theirs (see {@link #contents}); any other line is passed over.
     */
    void order(List<Branch> lines) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(int at=0;at<lines.size();at++) {
                Branch one=lines.get(at);
                String table=one.kind==Branch.Kind.PAGE?"notes":shelf(one.kind)?"things":one.kind==Branch.Kind.FILE?"files":null;
                if(table==null)continue;
                ContentValues v=new ContentValues();v.put("things".equals(table)?"ordinal":"place",at);
                db.update(table,v,"id=?",new String[]{one.id});
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * Two notes put together, as letting one go on another does: a new collection, {@link #UNTITLED}, where the one let go
     * on was - in what held it, and at its place - holding both, that one first. Returned so it can be named at once.
     * One transaction: never a collection with only one of them in it. Who each then reaches is the new collection's
     * business, as with any move; the screen says so before it asks for this (see Sharing.Change).
     *
     * @param dropped the note that was carried
     * @param onto the note it was let go on
     */
    Shelf merge(String dropped,String onto) {
        if(dropped==null||dropped.equals(onto))throw new IllegalArgumentException("A note cannot be put together with itself.");
        Note one=get(dropped),two=get(onto);
        if(one==null||two==null)throw new IllegalStateException("That note is not here any more.");
        String in=home(two.book)?Things.HOME:two.book, id=UUID.randomUUID().toString();
        long now=System.currentTimeMillis();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();v.put("id",id);v.put("parent",in);v.put("kind","collection");v.put("name",UNTITLED);
            // In the cell the note let go on stood in, so the two turn into one icon where that one was.
            v.put("made",now);v.put("updated",now);v.put("ordinal",two.place);v.put("cell",cellOf("notes",onto));v.put("page",pageOf("notes",onto));
            if(db.insert("things",null,v)<0)throw new IllegalStateException("Could not put them together.");
            String[] both={onto,dropped};
            for(int at=0;at<both.length;at++) {
                ContentValues moved=new ContentValues();moved.put("book",id);moved.put("place",at);moved.put("updated",now);moved.put("cell",Layout.NONE);
                db.update("notes",moved,"id=?",new String[]{both[at]});
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return new Shelf(id,UNTITLED,2,Tint.NONE);
    }

    // ---- the dock: favourites at hand, on this device only (docs/HOME.md, decisions 3 and 19) -----------------------

    /** A thing's key in the dock. A note's row and a collection's are in two tables, and the dock spans both. */
    private static String dockKey(Branch.Kind kind,String id){return (kind==Branch.Kind.PAGE?"n:":"c:")+id;}

    /** Every thing with a place in the dock, by its key: where it is, 1 the first. What is put away keeps its place. */
    private Map<String,Integer> dockSlots() {
        Map<String,Integer> slots=new HashMap<>();
        for(String table:new String[]{"things","notes"})
            try(Cursor c=getReadableDatabase().rawQuery("SELECT id,dock FROM "+table+" WHERE dock>0",null)) {
                while(c.moveToNext())slots.put(("notes".equals(table)?"n:":"c:")+c.getString(0),c.getInt(1));
            }
        return slots;
    }

    /**
     * The dock, in its order, each the line the Favourites collection shows for a thing: as many as were put there, favourites
     * or not (decision 190). Kept on this device and never sent. One put away - binned, archived, or inside something that
     * is - keeps its place and is not shown until it comes back.
     */
    List<Branch> dock(){return inside(Branch.Kind.FAVOURITES,FAVOURITES,true).holds;}

    // ---- stamps on Minima, through Integritas (decision 199) ----------------------------------------------------------

    /** One of this device's secrets, an Integritas key: empty where there is none. In the notebook, so locked with it. */
    String secret(String name) {
        try(Cursor c=getReadableDatabase().query("secrets",new String[]{"value"},"name=?",new String[]{name},null,null,null,"1")){return c.moveToFirst()?c.getString(0):"";}
    }
    /** Kept, or forgotten with an empty value. */
    void setSecret(String name,String value) {
        if(value==null||value.isEmpty()){getWritableDatabase().delete("secrets","name=?",new String[]{name});return;}
        ContentValues v=new ContentValues();v.put("name",name);v.put("value",value);
        getWritableDatabase().insertWithOnConflict("secrets",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** What a thing was stamped as, here: its fingerprint then and when. */
    record Stamp(String hash,long at) {}
    /**
     * One stamp made here, all that is kept of it (decisions 203 and 218): its row, what, its name then, its fingerprint, when,
     * the request, what Integritas said and the Minima address it sent to, how far it is ({@link #STAMP_WAITING}, {@link #STAMP_CONFIRMED}
     * or {@link #STAMP_UNSEEN}), how often and when it was last looked for, and where on Minima it landed: the block, the date
     * recorded there, the transaction (txpow) and its transaction id. {@code kept}: a note's stamped text is here to read.
     * {@code nft} and {@code nftTx}: the NFT Integritas minted for a verification with its report, its coin id and the
     * transaction that made it, empty until one was asked for (decision 224).
     */
    record StampRow(long n,String id,String kind,String name,String hash,long at,String request,String said,String address,String state,
                    int tries,long checked,long block,String txpow,String tx,String recorded,boolean kept,String nft,String nftTx) {
        boolean confirmed(){return block>0||STAMP_CONFIRMED.equals(state);}
        boolean waiting(){return !confirmed()&&STAMP_WAITING.equals(state);}
        /** A note: its text alone (stamped before 0.4.018) or its title and text (decision 230). */
        boolean note(){return Integritas.NOTE.equals(kind)||Integritas.TITLED.equals(kind);}
        boolean titled(){return Integritas.TITLED.equals(kind);}
        /** A file from this device's drive, never in Mininotes: verified by picking it again. */
        boolean outside(){return Integritas.OUTSIDE.equals(kind);}
    }
    /** Sent, and looked for on Minima until found. */
    static final String STAMP_WAITING="waiting";
    /** Found on Minima. */
    static final String STAMP_CONFIRMED="confirmed";
    /** Not found on Minima in the time it was looked for: Verify again looks once more. */
    static final String STAMP_UNSEEN="unseen";
    private static final String[] STAMP_COLUMNS={"n","id","kind","name","hash","at","request","said","address","state","tries","checked","block","txpow","tx","recorded","words IS NOT NULL","nft","nfttx"};
    private static StampRow stampRow(Cursor c) {
        return new StampRow(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getLong(5),c.getString(6),c.getString(7),c.getString(8),
            c.getString(9),c.getInt(10),c.getLong(11),c.getLong(12),c.getString(13),c.getString(14),c.getString(15),c.getInt(16)!=0,c.getString(17),c.getString(18));
    }
    private List<StampRow> stampRows(String where,String[] args) {
        List<StampRow> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("stamped",STAMP_COLUMNS,where,args,null,null,"at DESC, n DESC")){while(c.moveToNext())out.add(stampRow(c));}
        return out;
    }
    /**
     * Every stamp made here, the newest first (the Integritas window, decision 203); those of a fingerprint found on Minima
     * first made to say so (see {@link #stampsAgree}).
     */
    List<StampRow> stamps(){stampsAgree();return stampRows(null,null);}
    /** Every stamp of one note or file, the newest first: each version stamped (decision 218). */
    List<StampRow> stampsOf(String id){return stampRows("id=?",new String[]{id});}
    /** How far a note or file is stamped, for its icon: one look at its rows (see {@link Branch#stamped}). */
    int stampMark(String id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*),MAX(block) FROM stamped WHERE id=?",new String[]{id})) {
            if(!c.moveToFirst()||c.getInt(0)==0)return Branch.STAMP_NONE;
            return c.getLong(1)>0?Branch.STAMP_ON_MINIMA:Branch.STAMP_SENT;
        }
    }
    /** Those still being looked for on Minima, for a start of the app to go on looking. */
    List<StampRow> stampsWaiting(){return stampRows("state=? AND block=0",new String[]{STAMP_WAITING});}
    /** One stamp, by its row, or null. */
    StampRow stampRow(long n){List<StampRow> one=stampRows("n=?",new String[]{String.valueOf(n)});return one.isEmpty()?null:one.get(0);}
    /** A note's stamped version, exactly as its fingerprint was made: {title, text}, or null where none was kept (before 0.4.010). */
    String[] stampedWords(long n) {
        try(Cursor c=getReadableDatabase().query("stamped",new String[]{"title","words"},"n=? AND words IS NOT NULL",new String[]{String.valueOf(n)},null,null,null,"1")) {
            return c.moveToFirst()?new String[]{c.getString(0)==null?"":c.getString(0),c.getString(1)}:null;
        }
    }
    /**
     * A file or a note stamped from this device, under the name it had, waiting for Minima, or already found there; for a note
     * its title and the exact text fingerprinted, kept in the notebook, locked with it (decision 218). Its row.
     */
    long stamped(String id,String kind,String name,String hash,long at,String request,String said,String address,String title,String words) {
        ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("name",name==null?"":name);v.put("hash",hash);v.put("at",at);
        v.put("request",request==null?"":request);v.put("said",said==null?"":said);v.put("address",address==null?"":address);v.put("state",STAMP_WAITING);
        if(words!=null){v.put("title",title==null?"":title);v.put("words",words);}
        long n=getWritableDatabase().insert("stamped",null,v);
        if(n<0)throw new IllegalStateException("Could not keep that stamp");
        return n;
    }
    /** Looked for on Minima once more and not found yet: how many times, when, and whether it is still looked for. */
    void stampChecked(long n,int tries,long checked,String state) {
        ContentValues v=new ContentValues();v.put("tries",tries);v.put("checked",checked);v.put("state",state);
        getWritableDatabase().update("stamped",v,"n=? AND block=0",new String[]{String.valueOf(n)});
    }
    /** Found on Minima: the block, the transaction and its id, and the date it was recorded there. */
    void stampLanded(long n,long block,String txpow,String tx,String recorded,int tries,long checked) {
        ContentValues v=new ContentValues();v.put("state",STAMP_CONFIRMED);v.put("block",block);v.put("txpow",txpow==null?"":txpow);v.put("tx",tx==null?"":tx);
        v.put("recorded",recorded==null?"":recorded);v.put("tries",tries);v.put("checked",checked);
        getWritableDatabase().update("stamped",v,"n=?",new String[]{String.valueOf(n)});
        stampsAgree();
    }
    /** Where on Minima a stamp was found by Verify on Minima, kept with those of the same fingerprint not yet found. */
    void stampFound(String hash,long block,String txpow,String recorded) {
        ContentValues v=new ContentValues();v.put("state",STAMP_CONFIRMED);v.put("block",block);v.put("txpow",txpow==null?"":txpow);v.put("recorded",recorded==null?"":recorded);v.put("checked",System.currentTimeMillis());
        getWritableDatabase().update("stamped",v,"hash=? AND block=0",new String[]{hash});
    }
    /**
     * A stamp not found on Minima while the same fingerprint is, by another stamp of it: found too, at the oldest record kept
     * (the owner, 2026-10-19, of a line "not found yet" in Stamped on Minima… beside a stamp of the same note in block 2374505;
     * decision 224). An older stamp, given up on or copied in from before 0.4.010 as not seen, stood apart from the one the
     * watch found, since the watch keeps only the row it looks for. Nothing found is changed; nothing is said found that is not.
     */
    void stampsAgree() {
        getWritableDatabase().execSQL("UPDATE stamped SET state='"+STAMP_CONFIRMED+"', "
            +"block=(SELECT f.block FROM stamped f WHERE f.hash=stamped.hash AND f.block>0 ORDER BY f.block LIMIT 1), "
            +"txpow=(SELECT f.txpow FROM stamped f WHERE f.hash=stamped.hash AND f.block>0 ORDER BY f.block LIMIT 1), "
            +"tx=(SELECT f.tx FROM stamped f WHERE f.hash=stamped.hash AND f.block>0 ORDER BY f.block LIMIT 1), "
            +"recorded=(SELECT f.recorded FROM stamped f WHERE f.hash=stamped.hash AND f.block>0 ORDER BY f.block LIMIT 1) "
            +"WHERE block=0 AND EXISTS(SELECT 1 FROM stamped f WHERE f.hash=stamped.hash AND f.block>0)");
    }
    /** The NFT a verification with its report minted, kept with every stamp of that fingerprint (decision 224). */
    void stampNft(String hash,String coin,String tx) {
        if((coin==null||coin.isEmpty())&&(tx==null||tx.isEmpty()))return;
        ContentValues v=new ContentValues();if(coin!=null&&!coin.isEmpty())v.put("nft",coin);if(tx!=null&&!tx.isEmpty())v.put("nfttx",tx);
        getWritableDatabase().update("stamped",v,"hash=?",new String[]{hash});
    }
    /**
     * Every stamp kept here, the newest first, as the card to the owner's other devices carries them (decision 252): all a
     * row needs to be listed and verified again there, a note's stamped title and text with it; how often and when it was
     * looked for stay here.
     */
    List<StampCard.Row> stampsCard(){return cardRows(null,null,null);}

    private List<StampCard.Row> cardRows(String where,String[] args,String most) {
        List<StampCard.Row> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("stamped",new String[]{"id","kind","name","hash","at","request","said","address","state","block",
                "txpow","tx","recorded","title","words","nft","nfttx"},where,args,null,null,"at DESC, n DESC",most)) {
            while(c.moveToNext())out.add(new StampCard.Row(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getString(5),
                c.getString(6),c.getString(7),c.getString(8),c.getLong(9),c.getString(10),c.getString(11),c.getString(12),
                c.isNull(13)?"":c.getString(13),c.isNull(14)?null:c.getString(14),c.getString(15),c.getString(16)));
        }
        return out;
    }

    // ---- stamps travelling with what is shared with somebody else (decision 251) -----------------------------------------

    /** The kinds of stamp that are of a thing and travel with it: a note's, either way it was fingerprinted, and a file's. */
    private static boolean travels(String kind){return Integritas.NOTE.equals(kind)||Integritas.TITLED.equals(kind)||Integritas.FILE.equals(kind);}

    /**
     * The stamps of these things, as they go with them to whoever they are shared with (the owner, 2026-10-25: "yes carry
     * its stamp automatically when shared"; decision 251): the newest {@link StampCard#WITH_MOST}, in the rows a stamps card
     * carries, a note's stamped words with it.
     */
    List<StampCard.Row> stampsTravelling(java.util.Collection<String> ids) {
        List<String> them=new ArrayList<>();
        for(String id:ids)if(id!=null&&!id.isEmpty()&&!them.contains(id))them.add(id);
        if(them.isEmpty())return new ArrayList<>();
        StringBuilder where=new StringBuilder("kind IN (?,?,?) AND id IN (");
        List<String> args=new ArrayList<>(List.of(Integritas.NOTE,Integritas.TITLED,Integritas.FILE));
        for(int at=0;at<them.size();at++){where.append(at==0?"?":",?");args.add(them.get(at));}
        return cardRows(where.append(')').toString(),args.toArray(new String[0]),String.valueOf(StampCard.WITH_MOST));
    }

    /**
     * The stamps that came with a note shared with this device (decision 251), taken in as a stamps card's are: only those
     * of the note itself and of the files its list names that are this note's here or not here yet, a file's as a file's
     * and the note's as a note's. A stamp of anything else, which no sender of this note has any say about, is left.
     */
    StampsTaken stampsCameWith(String note,List<Enclosure.Listed> files,List<StampCard.Row> rows) {
        if(note==null||note.isEmpty()||rows==null)return new StampsTaken(0,0,new java.util.LinkedHashSet<>());
        Set<String> theirs=new HashSet<>();
        if(files!=null)for(Enclosure.Listed one:files) {
            if(one.id==null||one.id.isEmpty()||one.id.equals(note))continue;
            Held here=file(one.id);
            if(here==null||here.held==Branch.Kind.PAGE&&note.equals(here.note))theirs.add(one.id);
        }
        List<StampCard.Row> taken=new ArrayList<>();
        for(StampCard.Row one:rows) {
            boolean ofNote=one.id.equals(note)&&(Integritas.NOTE.equals(one.kind)||Integritas.TITLED.equals(one.kind));
            if(ofNote||theirs.contains(one.id)&&Integritas.FILE.equals(one.kind))taken.add(one);
        }
        return stampsArrived(taken);
    }

    /**
     * The stamps that came with a file on its own (decision 251): only that file's, and, for a file of this device's own, only
     * from one of the owner's devices or somebody who may write in it, as its sleeve is; nobody takes a reader's word.
     */
    StampsTaken stampsCameWithFile(String from,String file,List<StampCard.Row> rows) {
        List<StampCard.Row> taken=new ArrayList<>();
        String whose=file==null?null:whoseHere(Branch.Kind.FILE,file);
        boolean says=whose==null||!whose.isEmpty()||mineDevice(from,"")||writesIn(from,file);
        if(says&&rows!=null)for(StampCard.Row one:rows)if(one.id.equals(file)&&Integritas.FILE.equals(one.kind))taken.add(one);
        return stampsArrived(taken);
    }

    /**
     * What carries the stamps of each thing stamped here that is shared with anybody (decision 251): a note itself, a note's
     * file its note, and a file shared on its own its sleeve; true in the first place for a sleeve. A file kept in a
     * collection travels in the collection's carton, which says no stamps. Each carrier once.
     */
    Map<String,Boolean> stampCarriers() {
        Map<String,Boolean> out=new java.util.LinkedHashMap<>();
        List<String> ids=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT DISTINCT id FROM stamped WHERE kind IN (?,?,?) AND id<>''",
                new String[]{Integritas.NOTE,Integritas.TITLED,Integritas.FILE})) {
            while(c.moveToNext())ids.add(c.getString(0));
        }
        for(String id:ids) {
            if(noteKept(id)){out.putIfAbsent(id,false);continue;}
            Held file=file(id);
            if(file==null)continue;
            if(file.held==Branch.Kind.PAGE&&file.note!=null&&!home(file.note)&&noteKept(file.note))out.putIfAbsent(file.note,false);
            else if(!sharesOn(Sharing.Scope.FILE,id).isEmpty())out.putIfAbsent(id,true);
        }
        return out;
    }

    /**
     * What a stamps card from another device of the owner's brought (decision 252): how many stamps are new here, how many
     * known ones learned more, and the fingerprints of both, so every box and list showing them is drawn again.
     */
    record StampsTaken(int added,int updated,Set<String> hashes) {
        boolean changed(){return added>0||updated>0;}
    }

    /**
     * A stamps card from another device of the owner's, taken in (decision 252). A stamp is known by its request, or, for
     * one copied from before 0.4.010 without one, by what was stamped, its fingerprint and when. One not known here is kept
     * as it is there, looked for nowhere yet. One known learns only what it lacks: where on Minima it landed when it is found
     * there and not here, the NFT of a verification where none is kept here, and a note's stamped text where none was. Nothing
     * is ever taken away, and nothing found is said to be waiting again.
     */
    StampsTaken stampsArrived(List<StampCard.Row> rows) {
        int added=0,updated=0;Set<String> hashes=new java.util.LinkedHashSet<>();
        if(rows==null||rows.isEmpty())return new StampsTaken(0,0,hashes);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(StampCard.Row one:rows) {
                String where=one.request.isEmpty()?"request='' AND id=? AND hash=? AND at=?":"request=?";
                String[] args=one.request.isEmpty()?new String[]{one.id,one.hash,String.valueOf(one.at)}:new String[]{one.request};
                long n=-1;boolean confirmed=false,hasNft=false,hasNftTx=false,hasWords=false;
                try(Cursor c=db.query("stamped",new String[]{"n","state","block","nft","nfttx","words IS NOT NULL"},where,args,null,null,"n","1")) {
                    if(c.moveToFirst()) {
                        n=c.getLong(0);confirmed=c.getLong(2)>0||STAMP_CONFIRMED.equals(c.getString(1));
                        hasNft=!c.getString(3).isEmpty();hasNftTx=!c.getString(4).isEmpty();hasWords=c.getInt(5)!=0;
                    }
                }
                if(n<0) {
                    ContentValues v=new ContentValues();
                    v.put("id",one.id);v.put("kind",one.kind);v.put("name",one.name);v.put("hash",one.hash);v.put("at",one.at);
                    v.put("request",one.request);v.put("said",one.said);v.put("address",one.address);v.put("state",one.state);
                    v.put("block",one.block);v.put("txpow",one.txpow);v.put("tx",one.tx);v.put("recorded",one.recorded);
                    v.put("nft",one.nft);v.put("nfttx",one.nftTx);
                    if(one.words!=null){v.put("title",one.title);v.put("words",one.words);}
                    if(db.insert("stamped",null,v)<0)throw new IllegalStateException("Could not keep that stamp");
                    added++;hashes.add(one.hash);
                    continue;
                }
                ContentValues v=new ContentValues();
                if(one.confirmed()&&!confirmed) {
                    v.put("state",STAMP_CONFIRMED);v.put("block",one.block);v.put("txpow",one.txpow);v.put("tx",one.tx);v.put("recorded",one.recorded);
                }
                if(!hasNft&&!one.nft.isEmpty())v.put("nft",one.nft);
                if(!hasNftTx&&!one.nftTx.isEmpty())v.put("nfttx",one.nftTx);
                if(!hasWords&&one.words!=null){v.put("title",one.title);v.put("words",one.words);}
                if(v.size()==0)continue;
                db.update("stamped",v,"n=?",new String[]{String.valueOf(n)});
                updated++;hashes.add(one.hash);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        // A fingerprint now found on Minima by one stamp is found for every stamp of it here too.
        if(added>0||updated>0)stampsAgree();
        return new StampsTaken(added,updated,hashes);
    }

    /** When a thing was last stamped from here, or null. */
    Stamp stampOf(String id) {
        try(Cursor c=getReadableDatabase().query("stamped",new String[]{"hash","at"},"id=?",new String[]{id},null,null,"at DESC, n DESC","1")){return c.moveToFirst()?new Stamp(c.getString(0),c.getLong(1)):null;}
    }
    /**
     * A note's stamped version put back as its text (decision 218), as Versions puts one back: what it says now kept as a
     * version first, then the stamped title and text written as a new revision. False on a note this device only reads.
     */
    boolean putStampedBack(long n) {
        StampRow row=stampRow(n);String[] words=stampedWords(n);
        if(row==null||words==null||!row.note())return false;
        if(Boolean.TRUE.equals(readOnlyHere(row.id())[0]))return false;
        keepVersion(row.id(),"");
        Note now=get(row.id());
        if(now==null)return false;
        now.title=words[0];now.body=words[1];now.updated=System.currentTimeMillis();now.revision++;
        save(now);
        return true;
    }

    /** Whether a note or a folder is in this device's dock: what its menu offers, Add to the dock or Remove from the dock. */
    boolean inDock(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return false;
        try(Cursor c=getReadableDatabase().query(shelf(kind)?"things":"notes",new String[]{"docked"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&c.getInt(0)>0;
        }
    }

    /** The favourites, in their own order: those put in one first, then the rest as they come (decision 74). */
    private List<Branch> favouritesOrdered() {
        Map<String,Integer> slots=dockSlots();
        List<Branch> ordered=new ArrayList<>(),rest=new ArrayList<>();
        for(Branch one:inside(Branch.Kind.FAVOURITES,FAVOURITES).holds)(slots.containsKey(dockKey(one.kind,one.id))?ordered:rest).add(one);
        ordered.sort((one,other)->Integer.compare(slots.get(dockKey(one.kind,one.id)),slots.get(dockKey(other.kind,other.id))));
        ordered.addAll(rest);
        return ordered;
    }

    /** The favourites not in the dock, in their order: what the Favourites icon on Home is there for, with the rest. */
    List<Branch> favouritesBeyondDock() {
        Set<String> docked=new HashSet<>();for(Branch one:dock())docked.add(one.id);
        List<Branch> out=new ArrayList<>();
        for(Branch one:favouritesOrdered())if(!docked.contains(one.id))out.add(one);
        return out;
    }

    /**
     * Every favourite, however many (the owner, 2026-10-03: "the user can put as many favourites as he wants and these all
     * show in the favourites section"), in their order. What the Favourites card lists.
     */
    List<Branch> favouritesAll() {
        List<Branch> all=new ArrayList<>(favouritesOrdered());
        // And the files starred here, the newest starred first (decision 87).
        all.addAll(filesWhere("starred>0 AND away=0","starred DESC",null));
        return all;
    }

    /**
     * Files as lines for a place's card - Temp, the archive, the bin, Favourites - each saying where it is kept, or what
     * {@code says} makes of its time.
     *
     * @param says from a file's {@code until} to its words, or null for where it is
     */
    private List<Branch> filesWhere(String where,String order,java.util.function.Function<long[],String> says) {
        List<Branch> out=new ArrayList<>();
        String[] columns=java.util.Arrays.copyOf(FILE_ROW,FILE_ROW.length+2);columns[FILE_ROW.length]="until";columns[FILE_ROW.length+1]="theirs";
        List<Sharing.Rule> rules=shares();
        try(Cursor c=getReadableDatabase().query("files",columns,where+" AND gone=0 AND accepted=1 AND "+heldIs(Branch.Kind.COLLECTION),null,null,null,order)) {
            while(c.moveToNext()) {
                Held file=held(c);long until=c.getLong(FILE_ROW.length);
                String in=home(file.note)?Say.t("file on Home"):Say.t("file in {0}",bookName(file.note));
                // Shared on its own: its mark here as on Home (decision 93), amber while it is owed.
                Map<String,Boolean> loose=looseAudience(rules,file.id);
                Branch line=fileLine(file,home(file.note)?Sharing.EVERYTHING:file.note,says==null?in:says.apply(new long[]{until}),
                    Sharing.state(loose,c.getInt(FILE_ROW.length+1)==1),fileOwed(file.id,loose,c.getInt(FILE_ROW.length+1)==1));
                line.temporary=until>0;line.stamped=stampMark(file.id);
                out.add(line);
            }
        }
        return out;

    }

    /**
     * The favourites put in this order, as the Favourites card is dragged into it; the dock keeps its own (decision 190).
     * Lines that are not a note or a collection are passed over. One transaction.
     */
    void orderFavourites(List<Branch> order) {
        List<String> keys=new ArrayList<>();
        for(Branch one:order)if(one.kind==Branch.Kind.PAGE||shelf(one.kind))keys.add(dockKey(one.kind,one.id));
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{writeDock(db,keys);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }

    /** How many favourites there are on the shelves, in the dock or beyond it. */
    int favouriteCount(){return keptCount();}

    /** The favourites' order written as this one, numbered from 1; whatever had a place and is not in it loses it. */
    private static void writeDock(SQLiteDatabase db,List<String> order){writeOrder(db,"dock",order);}
    private static void writeOrder(SQLiteDatabase db,String column,List<String> order) {
        db.execSQL("UPDATE things SET "+column+"=0 WHERE "+column+">0");
        db.execSQL("UPDATE notes SET "+column+"=0 WHERE "+column+">0");
        for(int at=0;at<order.size();at++) {
            String key=order.get(at);
            db.execSQL("UPDATE "+(key.startsWith("n:")?"notes":"things")+" SET "+column+"=? WHERE id=?",new Object[]{at+1,key.substring(2)});
        }
    }

    /**
     * The dock's keys in its order: what it shows, then what is put away and keeps its place, so a place counted on the
     * screen is a place here.
     */
    private List<String> dockedOrder() {
        List<String> order=new ArrayList<>();
        for(Branch one:dock())order.add(dockKey(one.kind,one.id));
        Map<String,Integer> slots=new HashMap<>();
        for(String table:new String[]{"things","notes"})
            try(Cursor c=getReadableDatabase().rawQuery("SELECT id,docked FROM "+table+" WHERE docked>0",null)) {
                while(c.moveToNext())slots.put(("notes".equals(table)?"n:":"c:")+c.getString(0),c.getInt(1));
            }
        List<String> away=new ArrayList<>(slots.keySet());away.removeAll(order);
        away.sort((one,other)->slots.get(one).equals(slots.get(other))?one.compareTo(other):Integer.compare(slots.get(one),slots.get(other)));
        order.addAll(away);
        return order;
    }

    /**
     * A note or a folder put in the dock at a place, 1 the first, counted as the dock shows: taken from wherever it was in
     * it, the rest moved along. Whether it is a favourite does not change (decision 190). One transaction.
     */
    void toDock(Branch.Kind kind,String id,int slot) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind))return;
        String key=dockKey(kind,id);
        List<String> order=dockedOrder();
        int shown=dock().size();
        boolean was=order.remove(key);
        order.add(Math.max(0,Math.min(slot-1,Math.min(order.size(),was?shown-1:shown))),key);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{writeOrder(db,"docked",order);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }

    /** At the dock's end: Add to the dock in a menu. */
    void toDockEnd(Branch.Kind kind,String id){toDock(kind,id,Integer.MAX_VALUE);}

    /** A thing taken out of the dock: whether it is a favourite does not change, and the rest close up. */
    void outOfDock(Branch.Kind kind,String id) {
        List<String> order=dockedOrder();
        order.remove(dockKey(kind,id));
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{writeOrder(db,"docked",order);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }

    // ---- looking for anything, from the foot of Home -------------------------------------------------------------

    /**
     * Everything a word turns up in, for the search bar at the foot of Home: notes by their title and their words,
     * collections at any depth by name, and files by name - those that came and are kept on Home, and those kept with
     * any collection or note. Each line's detail begins with where it is - "on Home", or "in Kitchen › Recipes" - and a
     * note's goes on with the words around what was found. A file's parent is what keeps it, so it opens where it lives.
     * Only what is on the shelves, as {@link #looking} has it.
     */
    List<Branch> lookingEverywhere(String term) {
        List<Branch> found=new ArrayList<>();
        String tidy=Find.tidy(term);
        if(tidy.isEmpty())return found;
        String like=Find.like(tidy);
        Tree tree=tree();
        Set<String> kept=keptIds();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,title,body,colour,book,shown FROM notes WHERE "+HERE
                +" AND (title LIKE ? ESCAPE '\\' OR body LIKE ? ESCAPE '\\') ORDER BY updated DESC LIMIT 200",new String[]{like,like})) {
            while(c.moveToNext()) {
                List<String> up=tree.aboveIn(c.getString(4));
                if(!tree.live(up))continue;
                Note page=new Note();
                page.id=c.getString(0);page.title=c.getString(1)==null?"":c.getString(1);
                page.body=c.getString(2)==null?"":c.getString(2);page.preview=page.body;
                String said=Find.around(Find.holds(page.title,tidy)?page.title:PictureLines.any(page.body)?PictureLines.plain(page.body,Say.t(PictureLines.SAID)):page.body,tidy);
                String where=whereIs(tree,up);
                String shown=c.getString(5);
                if(home(c.getString(4)))where=shownWords(shown,where);
                Branch line=new Branch(Branch.Kind.PAGE,page.id,home(c.getString(4))?Sharing.EVERYTHING:c.getString(4),page.heading(),
                    where+(said.isEmpty()?"":" · "+said),0,0,false,c.getInt(3));
                line.kept=kept.contains(page.id);found.add(line);
            }
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,parent,tint,shown FROM things WHERE "+LIVE
                +" AND name LIKE ? ESCAPE '\\' ORDER BY "+ORDINAL+" LIMIT 120",new String[]{like})) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                if(!tree.live(up))continue;
                String where=whereIs(tree,up);
                String shown=c.isNull(4)?"":c.getString(4);
                // Kept on Home and shown in Shared with me says that, as a note and a file do (decision 122).
                if(home(c.getString(2)))where=shownWords(shown,where);
                Branch line=new Branch(Branch.Kind.COLLECTION,c.getString(0),home(c.getString(2))?Sharing.EVERYTHING:c.getString(2),
                    c.getString(1),where,0,0,true,c.getInt(3));
                line.kept=kept.contains(line.id);found.add(line);
            }
        }
        String[] fileColumns=java.util.Arrays.copyOf(FILE_ROW,FILE_ROW.length+1);fileColumns[FILE_ROW.length]="shown";
        try(Cursor c=getReadableDatabase().query("files",fileColumns,"name LIKE ? ESCAPE '\\' AND gone=0 AND accepted=1",new String[]{like},null,null,"added DESC","120")) {
            while(c.moveToNext()) {
                Held file=held(c);
                String shown=c.isNull(FILE_ROW.length)?"":c.getString(FILE_ROW.length);
                String where,parent;
                if(file.held==Branch.Kind.PAGE) {
                    // Kept with a note: where the note is, and the note by its name.
                    Note note=null;
                    try(Cursor n=getReadableDatabase().query("notes",ROW,"id=? AND "+HERE,new String[]{file.note},null,null,null,"1")) {
                        if(n.moveToFirst())note=read(n,false);
                    }
                    if(note==null)continue;
                    List<String> up=tree.aboveIn(note.book);
                    if(!tree.live(up))continue;
                    where=Say.t("in {0}",(up.isEmpty()?"":tree.names(up)+" › ")+note.heading());parent=note.id;
                } else if(home(file.note)) {
                    where=shownWords(shown,Say.t("on Home"));parent=SHARED.equals(shown)?SHARED:Sharing.EVERYTHING;
                } else {
                    Row row=tree.rows.get(file.note);
                    if(row==null||row.away)continue;
                    List<String> up=tree.above(file.note);
                    if(!tree.live(up))continue;
                    up.add(file.note);
                    where=Say.t("in {0}",tree.names(up));parent=file.note;
                }
                found.add(fileLine(file,parent,where));
            }
        }
        dress(found);
        return found;
    }

    /** Where a thing is, said under it: on Home, or in the collections above it from Home down; in the language in use. */
    private static String whereIs(Tree tree,List<String> up){return up.isEmpty()?Say.t("on Home"):Say.t("in {0}",tree.names(up));}

    /**
     * Everywhere a carried thing could go: every collection at any depth when moving a note, and Home and every
     * collection when moving a collection. A thing and where it would move to are seldom on the same screen, so
     * the destinations become the screen while something is being carried.
     */
    List<Branch> places(boolean forPage){return places(forPage,null);}

    /**
     * The same for one thing: a collection is never offered itself, or anything inside it, since it cannot go inside
     * itself (docs/HOME.md, decision 14).
     */
    List<Branch> places(Branch moved){return places(moved==null||moved.kind==Branch.Kind.PAGE,moved);}

    private List<Branch> places(boolean forPage,Branch moved) {
        List<Sharing.Rule> rules=shares();
        Tree tree=tree();
        Map<String,Integer> notesIn=new HashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT book,COUNT(*) FROM notes WHERE "+HERE+" GROUP BY book",null)) {
            while(c.moveToNext())notesIn.put(home(c.getString(0))?Things.HOME:c.getString(0),c.getInt(1));
        }
        List<Branch> where=new ArrayList<>();
        if(!forPage)where.add(new Branch(Branch.Kind.LIBRARY,Sharing.EVERYTHING,"","Home",
            Things.holds(tree.live(Things.HOME).size(),notesIn.getOrDefault(Things.HOME,0)),0,0,true));
        java.util.Deque<Object[]> next=new java.util.ArrayDeque<>();
        List<String> top=tree.live(Things.HOME);
        for(int at=top.size()-1;at>=0;at--)next.push(new Object[]{top.get(at),0});
        Set<String> seen=new HashSet<>();
        while(!next.isEmpty()) {
            Object[] one=next.pop();String id=(String)one[0];int depth=(Integer)one[1];
            if(!seen.add(id))continue;
            // Not the moved collection, nor anything inside it: nothing below it is offered either.
            if(!forPage&&moved!=null&&id.equals(moved.id))continue;
            Row row=tree.rows.get(id);
            List<String> up=tree.above(id);
            where.add(new Branch(Branch.Kind.COLLECTION,id,up.isEmpty()?Sharing.EVERYTHING:row.parent,row.name,
                whereIs(tree,up),depth,shared(rules,Sharing.Scope.THING,id),true,row.tint));
            List<String> inner=tree.live(id);
            for(int at=inner.size()-1;at>=0;at--)next.push(new Object[]{inner.get(at),depth+1});
        }
        dress(where);
        return where;
    }

    /**
     * Everything written inside one thing, as one piece of text: a page is itself, a collection is the pages
     * inside it however deep, the library is all of them, and the archive and the bin are what is waiting in
     * them. Pages are separated by a blank line and come in the order the reader put them in.
     */
    String gather(Branch.Kind kind,String id) {
        String where;String[] values;
        switch(kind) {
            case PAGE: where="id=?";values=new String[]{id};break;
            case COLLECTION: case BOOK: where=HERE;values=null;break;
            case ARCHIVE: where="archived=1";values=null;break;
            case BIN: where="deleted=1";values=null;break;
            default: where=HERE;values=null;break;
        }
        // Inside a collection: every note under it, but none under anything inside it that was put away.
        Tree tree=shelf(kind)?tree():null;
        StringBuilder all=new StringBuilder();
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"body","title","book"},where,values,null,null,ORDER)) {
            while(c.moveToNext()) {
                if(tree!=null) {
                    List<String> up=tree.aboveIn(c.getString(2));
                    int at=up.indexOf(id);
                    if(at<0||!tree.live(up.subList(at+1,up.size())))continue;
                }
                String body=c.getString(0).trim();
                String title=c.isNull(1)?"":c.getString(1).trim();
                if(body.isEmpty()&&title.isEmpty())continue;
                if(all.length()>0)all.append("\n\n");
                // A note goes out under its title, where it has one: it is part of what the note says.
                if(!title.isEmpty())all.append(title).append(body.isEmpty()?"":"\n\n");
                all.append(body);
            }
        }
        return all.toString();
    }

    // ---- what the addresses have not been given ------------------------------------------------------------

    /** Which revision of which page reached which address, as {@link Outbox} keys. */
    Map<String,Long> sent() {
        Map<String,Long> got=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("sent",new String[]{"address","page","revision"},null,null,null,null,null)) {
            while(c.moveToNext())got.put(Outbox.mark(c.getString(0),c.getString(1)),c.getLong(2));
        }
        return got;
    }

    /**
     * An address has a page, at this revision — because it said so, or because the page came from it.
     *
     * <p>Nothing else writes this, which is the whole of why the mark is worth looking at. It used to be
     * written when the network took a message, and the network will take a message for a phone that is
     * asleep, or gone, or has stopped taking this note; see {@link Receipt}. Never backwards: an answer
     * about an older revision that turns up late says nothing about a newer one.
     */
    void reached(String address,String page,long revision){record(address,page,revision,-1);}

    /**
     * That address and this phone both say the same thing about a page, at this revision: it took what
     * this phone sent as it stood, or this phone took what it sent. Delivered as well, necessarily.
     */
    void agreedOn(String address,String page,long revision){record(address,page,revision,revision);}

    private void record(String address,String page,long revision,long agreed) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            long had=-1, both=0;
            try(Cursor c=db.query("sent",new String[]{"revision","agreed"},"address=? AND page=?",
                    new String[]{address,page},null,null,null,"1")) {
                if(c.moveToFirst()){had=c.getLong(0);both=c.getLong(1);}
            }
            if(revision>had||agreed>both) {
                ContentValues v=new ContentValues();
                v.put("address",address);v.put("page",page);v.put("revision",Math.max(revision,had));
                v.put("agreed",Math.max(agreed,both));
                v.put("at",System.currentTimeMillis());
                db.insertWithOnConflict("sent",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            // Whatever was waiting on an answer about this much, or less, has had it.
            db.delete("handed","address=? AND page=? AND revision<=?",
                new String[]{address,page,String.valueOf(Math.max(revision,had))});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * The network took a page for an address. Not the same as the address having it: that is
     * {@link #reached}, and only the address itself can say so.
     */
    void handedOver(String address,String page,long revision) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            int tries=0;
            try(Cursor c=db.query("handed",new String[]{"revision","tries"},"address=? AND page=?",
                    new String[]{address,page},null,null,null,"1")) {
                // Counted per revision: a newer one starts again from the short waits.
                if(c.moveToFirst()&&c.getLong(0)==revision)tries=c.getInt(1);
            }
            ContentValues v=new ContentValues();
            v.put("address",address);v.put("page",page);v.put("revision",revision);
            v.put("at",System.currentTimeMillis());v.put("tries",tries+1);
            db.insertWithOnConflict("handed",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Everything handed over and not yet answered. */
    List<Outbox.Handed> handed() {
        List<Outbox.Handed> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("handed",new String[]{"address","page","revision","at","tries"},
                null,null,null,null,"at ASC")) {
            while(c.moveToNext())all.add(new Outbox.Handed(c.getString(0),c.getString(1),c.getLong(2),
                c.getLong(3),c.getInt(4)));
        }
        return all;
    }

    // ---- what this device carries for others: see Courier ----------------------------------------------------

    /** One thing held for somebody: who left it and who it is for by the fingerprints of their keys. */
    static final class Carried {
        final String sender,recipient,page; final int sort; final long revision,kept,tried; final int tries;
        final byte[] bytes;
        Carried(String sender,String recipient,String page,int sort,long revision,byte[] bytes,long kept,long tried,int tries) {
            this.sender=sender;this.recipient=recipient;this.page=page;this.sort=sort;this.revision=revision;
            this.bytes=bytes;this.kept=kept;this.tried=tried;this.tries=tries;
        }
    }

    /**
     * Something left here for somebody else, kept - unless the same or a newer one is already here, or there is no room.
     * A note is held once for whoever it is for, whoever left it: the newest revision, which replaces any older one. An
     * answer is held once for each device that left it, since each says a different device has the note. The same
     * revision left again is already held, and left as it is, its turn to be brought included: a writer that left it at
     * every try made the carrier bring it again at once each time, and the device it was for seal and mine a receipt for
     * each copy (Graphene, 2026-10-25, decision 257).
     *
     * @return {@link Courier#CARRYING} where it is kept now, {@link Courier#ALREADY} where it or a newer one is held,
     *         {@link Courier#NO_ROOM} where there is no room
     */
    int carry(String sender,String recipient,String page,int sort,long revision,byte[] bytes) {
        long now=System.currentTimeMillis();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.delete("carried","kept<?",new String[]{String.valueOf(now-Courier.KEPT_FOR)});
            String same=sort==Courier.NOTE?"recipient=? AND page=? AND sort=?":"sender=? AND recipient=? AND page=? AND sort=?";
            String[] which=sort==Courier.NOTE?new String[]{recipient,page,String.valueOf(sort)}
                :new String[]{sender,recipient,page,String.valueOf(sort)};
            long had=-1;int count=0;long size=0;
            try(Cursor c=db.rawQuery("SELECT MAX(revision) FROM carried WHERE "+same,which)) {
                if(c.moveToFirst()&&!c.isNull(0))had=c.getLong(0);
            }
            if(had>=revision){db.setTransactionSuccessful();return Courier.ALREADY;}
            try(Cursor c=db.rawQuery("SELECT COUNT(*),COALESCE(SUM(size),0) FROM carried",null)) {
                if(c.moveToFirst()){count=c.getInt(0);size=c.getLong(1);}
            }
            // Room for a new one; one replacing another takes no more room than it did.
            if(had<0&&(count>=Courier.MOST_KEPT||size+bytes.length>Courier.MOST_BYTES)){db.setTransactionSuccessful();return Courier.NO_ROOM;}
            db.delete("carried",same,which);
            ContentValues v=new ContentValues();
            v.put("sender",sender);v.put("recipient",recipient);v.put("page",page);v.put("sort",sort);
            v.put("revision",revision);v.put("bytes",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP));v.put("size",bytes.length);
            v.put("kept",now);v.put("tried",0);v.put("tries",0);
            db.insertWithOnConflict("carried",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
            return Courier.CARRYING;
        } finally {db.endTransaction();}
    }

    /** Everything held for one device, or for everybody when {@code recipient} is null; what is too old is let go first. */
    List<Carried> carried(String recipient) {
        getWritableDatabase().delete("carried","kept<?",new String[]{String.valueOf(System.currentTimeMillis()-Courier.KEPT_FOR)});
        List<Carried> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("carried",new String[]{"sender","recipient","page","sort","revision","bytes","kept","tried","tries"},
                recipient==null?null:"recipient=?",recipient==null?null:new String[]{recipient},null,null,"kept ASC")) {
            while(c.moveToNext())all.add(new Carried(c.getString(0),c.getString(1),c.getString(2),c.getInt(3),c.getLong(4),
                android.util.Base64.decode(c.getString(5),android.util.Base64.NO_WRAP),c.getLong(6),c.getLong(7),c.getInt(8)));
        }
        return all;
    }

    /** Brought once more: when, and how many times, so the next try waits longer. */
    void broughtAgain(Carried one) {
        getWritableDatabase().execSQL("UPDATE carried SET tried=?,tries=tries+1 WHERE sender=? AND recipient=? AND page=? AND sort=? AND revision=?",
            new Object[]{System.currentTimeMillis(),one.sender,one.recipient,one.page,one.sort,one.revision});
    }

    /** They have it: whatever was held for them about that note, up to that revision, is let go. */
    int collected(String recipient,String page,int sort,long revision) {
        return getWritableDatabase().delete("carried","recipient=? AND page=? AND sort=? AND revision<=?",
            new String[]{recipient,page,String.valueOf(sort),String.valueOf(revision)});
    }

    // ---- what the PC holds for its owner's phones to collect: see Home -----------------------------------------

    /**
     * Something for one of the owner's devices, kept until it collects it - unless there is no room. The same
     * bytes twice are kept once, and the same note at the same revision from the same device, sealed again with
     * as much inside, replaces what was held: a note sent again while nobody had collected it does not pile up.
     */
    @Override public boolean holdFor(Home.Held one) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            db.delete("held","kept<?",new String[]{String.valueOf(one.kept-Home.KEPT_FOR)});
            boolean already;
            try(Cursor c=db.query("held",new String[]{"id"},"id=?",new String[]{one.id},null,null,null,"1")){already=c.moveToFirst();}
            if(already){db.setTransactionSuccessful();return true;}
            db.delete("held","sender=? AND recipient=? AND page=? AND revision=? AND sealed=?",
                new String[]{one.sender,one.recipient,one.page,String.valueOf(one.revision),String.valueOf(one.sealed)});
            int forThem=0,all=0;long forThemBytes=0,allBytes=0;
            try(Cursor c=db.rawQuery("SELECT COUNT(*),COALESCE(SUM(size),0),COALESCE(SUM(recipient=?),0),COALESCE(SUM(CASE WHEN recipient=? THEN size ELSE 0 END),0) FROM held",
                    new String[]{one.recipient,one.recipient})) {
                if(c.moveToFirst()){all=c.getInt(0);allBytes=c.getLong(1);forThem=c.getInt(2);forThemBytes=c.getLong(3);}
            }
            if(!Home.room(forThem,forThemBytes,all,allBytes,one.bytes.length)){db.setTransactionSuccessful();return false;}
            ContentValues v=new ContentValues();
            v.put("id",one.id);v.put("sender",one.sender);v.put("recipient",one.recipient);v.put("page",one.page);
            v.put("revision",one.revision);v.put("sealed",one.sealed);v.put("bytes",android.util.Base64.encodeToString(one.bytes,android.util.Base64.NO_WRAP));
            v.put("size",one.bytes.length);v.put("kept",one.kept);
            db.insertWithOnConflict("held",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
            return true;
        } finally {db.endTransaction();}
    }

    /** What is held for one device, oldest first, as much as one answer takes; what is too old is let go first. */
    @Override public List<Home.Held> heldFor(String recipient,int most,long bytes) {
        getWritableDatabase().delete("held","kept<?",new String[]{String.valueOf(System.currentTimeMillis()-Home.KEPT_FOR)});
        List<Home.Held> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("held",new String[]{"id","sender","recipient","page","revision","sealed","kept","bytes"},
                "recipient=?",new String[]{recipient},null,null,"kept ASC",String.valueOf(Math.max(1,most)))) {
            while(c.moveToNext())all.add(new Home.Held(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getInt(5),
                c.getLong(6),android.util.Base64.decode(c.getString(7),android.util.Base64.NO_WRAP)));
        }
        return Home.within(all,most,bytes);
    }

    /** How many things are held for one device, or for everybody. */
    @Override public int countHeldFor(String recipient) {
        try(Cursor c=recipient==null?getReadableDatabase().rawQuery("SELECT COUNT(*) FROM held",null)
                :getReadableDatabase().rawQuery("SELECT COUNT(*) FROM held WHERE recipient=?",new String[]{recipient})) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /** Collected: let go, and only what was held for the device that says it has it. */
    @Override public int letGoFor(String recipient,java.util.Collection<String> ids) {
        int gone=0;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(String id:ids)gone+=db.delete("held","recipient=? AND id=?",new String[]{recipient,id});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return gone;
    }

    /** The revision every note on the shelves is at now, by id. */
    Map<String,Long> revisions() {
        String at=changes();Kept<Map<String,Long>> kept=keptRevisions;
        if(kept!=null&&kept.changes.equals(at))return new HashMap<>(kept.value);
        Map<String,Long> now=new HashMap<>();
        for(Outbox.Page page:pagesUnder(Branch.Kind.LIBRARY,Sharing.EVERYTHING))now.put(page.id,page.revision);
        keptRevisions=new Kept<>(at,now);
        return new HashMap<>(now);
    }

    /**
     * What the upkeep round reads from the whole notebook every half minute, kept while nothing is written (decision 278):
     * every note's revision, and the collections and files on their own owed to anybody. On the Graphene on 0.4.034 the
     * round's thread used 28 min of a core in 10 h, and on the PC these three were most of a round's 105 ms; each reads only
     * the notebook, so while {@link #changes} stands they are what they were. {@code changes} is read before the work, so a
     * write made during it is worked out again next time. Copies go out: nobody changes what is kept.
     */
    private record Kept<T>(String changes,T value) {}
    private volatile Kept<Map<String,Long>> keptRevisions;
    private volatile Kept<List<Outbox.Wait>> keptCartons,keptSleeves;

    /**
     * An answer arrived: that address says it has that page at that revision.
     *
     * <p>Believed only as far as it could be true. A revision this phone has never reached is not
     * something anybody can have been sent, whoever signs for it.
     */
    boolean acknowledged(String address,String page,long revision,boolean took) {
        Note here=get(page);
        if(here==null||revision>here.revision)return false;
        if(took)agreedOn(address,page,revision);else reached(address,page,revision);
        return true;
    }

    /** Every page inside one thing, as the outbox needs to see it: where it sits, and how new it is. */
    List<Outbox.Page> pagesUnder(Branch.Kind kind,String id) {
        boolean one=kind==Branch.Kind.PAGE, under=shelf(kind)&&!home(id);
        List<Outbox.Page> pages=new ArrayList<>();
        // A file holds no note: read as Home it was every note there is, and taking somebody off a file shared on its own
        // would have let go of what waited for them in every note.
        if(kind==Branch.Kind.FILE)return pages;
        // Temp: the notes in it, and in the folders in it.
        if(kind==Branch.Kind.TEMP) {
            Set<String> seen=new HashSet<>();
            for(Branch inTemp:temporary(System.currentTimeMillis()))
                if(inTemp.kind==Branch.Kind.PAGE||shelf(inTemp.kind))for(Outbox.Page page:pagesUnder(inTemp.kind,inTemp.id))if(seen.add(page.id))pages.add(page);
            return pages;
        }
        Tree tree=tree();
        // Only what is on the shelves is owed: a page inside an archived or binned collection, at any depth, has
        // gone away with it, and nothing that is put away should be pushed at anybody.
        // The revision, which is what a delivery is recorded as. This read `n.updated` for as long as notes
        // have been sent: a clock, in milliseconds, set beside a count of a few dozen. No count is ever as
        // big as a clock, so nothing was ever up to date — every shared note was owed for ever, the line
        // under the bar said "Not sent yet" whatever had happened, and the whole pad was sent again to
        // everybody each time it was opened. That last part hid a good deal: notes the network had lost
        // turned up anyway, a day later, and looked like they had only been slow.
        // Nor one waiting to be accepted here (decision 109): it is not this device's to pass on until it is.
        String sql="SELECT n.id,n.book,COALESCE(n.revision,0) FROM notes n WHERE n.deleted=0 AND n.archived=0 AND n.accepted=1"+(one?" AND n.id=?":"");
        try(Cursor c=getReadableDatabase().rawQuery(sql,one?new String[]{id}:null)) {
            while(c.moveToNext()) {
                List<String> up=tree.aboveIn(c.getString(1));
                if(!tree.live(up)||under&&!up.contains(id))continue;
                pages.add(new Outbox.Page(c.getString(0),up,c.getLong(2)));
            }
        }
        return pages;
    }

    // ---- collections that travel on their own: see Carton -------------------------------------------------

    /**
     * The collections owed to somebody on their own, as waits: each on the shelves, reached by a rule on it or above it,
     * and at a revision that address has not had. One with no note on the shelves anywhere inside it goes whenever that
     * is so, since nothing else carries it. One that holds notes - whose paths carry its name, colour and icon - goes once
     * it has anything of its own to say (decision 31): it has changed since it was made, in its name, colour, icon,
     * picture or files, or it keeps files or wears a picture. Not one this device may only read: whoever has it refuses
     * what a reader sends.
     */
    List<Outbox.Wait> cartonsOwed(Branch.Kind kind,String id){return cartonsOwed(kind,id,false);}

    /** @param every to everybody each reaches, whatever they are thought to have: what Sync means */
    List<Outbox.Wait> cartonsOwed(Branch.Kind kind,String id,boolean every) {
        // The round's question, every collection to whoever has not had it, is kept while nothing is written (decision 278).
        boolean round=kind==Branch.Kind.LIBRARY&&Sharing.EVERYTHING.equals(id)&&!every;
        String at=round?changes():null;Kept<List<Outbox.Wait>> kept=keptCartons;
        if(round&&kept!=null&&kept.changes.equals(at))return new ArrayList<>(kept.value);
        List<Outbox.Wait> owed=cartonsWorkedOut(kind,id,every);
        if(round)keptCartons=new Kept<>(at,new ArrayList<>(owed));
        return owed;
    }

    private List<Outbox.Wait> cartonsWorkedOut(Branch.Kind kind,String id,boolean every) {
        List<Outbox.Wait> owed=new ArrayList<>();
        if(kind==Branch.Kind.PAGE||kind==Branch.Kind.FILE)return owed;
        List<Sharing.Rule> rules=shares();
        if(rules.isEmpty())return owed;
        Tree tree=tree();
        Set<String> holding=new HashSet<>();
        for(Outbox.Page page:pagesUnder(Branch.Kind.LIBRARY,Sharing.EVERYTHING))holding.addAll(page.above);
        // What only a carton carries: files kept with it, and a picture.
        Set<String> ownLook=new HashSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT DISTINCT note FROM files WHERE "+heldIs(Branch.Kind.COLLECTION)
                +" UNION SELECT id FROM things WHERE image<>''",null)) {
            while(c.moveToNext())ownLook.add(c.getString(0));
        }
        Map<String,Long> sent=sent();
        List<String> within=shelf(kind)&&!home(id)?tree.within(id):new ArrayList<>(tree.rows.keySet());
        for(String one:within) {
            Row row=tree.rows.get(one);
            if(row==null||row.away)continue;
            long revision=revisionOf(one);
            if(holding.contains(one)&&revision<=0&&!ownLook.contains(one))continue;
            List<String> path=tree.above(one);
            if(!tree.live(path))continue;
            path.add(one);
            Map<String,Boolean> audience=Sharing.audience(rules,path);
            if(audience.isEmpty())continue;
            if(row.theirs&&myLevel(Sharing.Scope.THING,one)==Sharing.Level.READ)continue;
            for(Map.Entry<String,Boolean> reached:audience.entrySet()) {
                Long got=sent.get(Outbox.mark(reached.getKey(),one));
                if(!every&&got!=null&&got>=revision)continue;
                owed.add(new Outbox.Wait(one,reached.getKey(),revision,Boolean.TRUE.equals(reached.getValue())));
            }
        }
        return owed;
    }

    /** Where a collection's revision is: how many times it has changed in something that travels with it. */
    long revisionOf(String collection) {
        try(Cursor c=getReadableDatabase().query("things",new String[]{"revision"},"id=?",new String[]{collection},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    /** Every collection's id here, whatever state it is in: what an envelope naming one is looked for among. */
    Set<String> collectionIds(){return new HashSet<>(tree().parents.keySet());}

    /**
     * A collection on its own, as it goes to one device (see {@link Carton}): what it is, where it is, its icon and its
     * picture, what that device may do in it, who else has it - the list of whatever it is shared by, as a note's is -
     * and the files kept with it, each saying where it is once it has gone up, as a note's list does (see Enclosure).
     *
     * @param trees whether that device knows about trees: to one that does not, a level is said as it would be at
     *              three levels, though nothing sends one of these to such a device
     */
    Carton.Sent carton(String collection,String address,boolean trees) {
        List<String> up=above(collection);
        List<String> path=new ArrayList<>(up);path.add(collection);
        Sharing.Rule held=sharedAt(path);
        Sharing.Scope said=held==null?null:trees?held.scope:oldScopeOf(held.scope,held.target);
        String name="",icon="",image="";int tint=Tint.NONE;long ordinal=0;
        try(Cursor c=getReadableDatabase().query("things",new String[]{"name","icon","tint","ordinal","image"},"id=?",new String[]{collection},null,null,null,"1")) {
            if(c.moveToFirst()){name=c.getString(0);icon=c.getString(1);tint=c.getInt(2);ordinal=c.getLong(3);image=c.getString(4);}
        }
        Carton.Sent going=new Carton.Sent(collection,name,icon,picture(image),tint,ordinal,steps(up),mayWrite(address,path),
            said==null?"":said.name(),said==null?"":held.target,said==null?new ArrayList<>():travelling(held.scope,held.target,address),
            true,enclosed(collection,address),System.currentTimeMillis());
        // And its strength, and when its colour and its strength were decided (decision 108).
        long[] look=lookOf(Branch.Kind.COLLECTION,collection);
        going.tone=(int)look[1];going.colourDecided=look[2];going.toneDecided=look[3];
        return going;
    }

    /**
     * A collection that arrived on its own (see {@link Carton}) from a device paired here, taken in. Its list is folded
     * in first, as a note's is, so that the first one ever to arrive from somebody is reached by the line saying they
     * have it. Then, only where they may write in it or it is theirs, it and the collections above it are made where
     * they are not - as a note's path is - and its look followed; nothing already here is moved. Its look is its name,
     * its icon and its picture: followed where the collection is somebody else's here, as its name always was, and - where
     * it is the owner's own - from another of the owner's devices, which is the owner too. Not from a carton older than
     * one already taken from the same device, which would put back what has changed since. What this device has of it is
     * then what they have, so it is not owed straight back to them. Its files are the caller's to take in, by
     * {@link #listed}, as a note's are.
     *
     * @return its id here, or null where nothing was written: they may only read it, or were never given it
     */
    String cartonArrived(String from,long revision,Carton.Sent carton) {
        String here=shelfId(from,carton.id);
        if(here.isEmpty())return null;
        tookMembership(from,here,carton);
        Sharing.Rule may=standingOf(from,here,carton.path);
        String whose=whoseHere(Branch.Kind.COLLECTION,here);
        boolean owner=whose==null||!whose.isEmpty()&&isOwner(from,whose);
        if(!owner&&(may==null||!may.level.writes()))return null;
        // Behind what this device and they last both had: made where it is not, and nothing of its look taken.
        boolean fresh=whose==null||revision>=lastSeen(here,from);
        String made=collectionFrom(from,carton.id,carton.name,fresh?carton.icon:null,carton.tint,carton.ordinal,pathFrom(from,carton.path));
        if(made.isEmpty())return null;
        if(fresh) {
            // Somebody else's, whose name and icon collectionFrom has followed: its picture as well. Or the owner's own, from
            // another of the owner's devices: all three.
            boolean theirs;
            try(Cursor c=getReadableDatabase().query("things",new String[]{"theirs"},"id=?",new String[]{made},null,null,null,"1")) {
                theirs=c.moveToFirst()&&c.getInt(0)==1;
            }
            boolean mine=!theirs&&isOwner(from,"");
            if(theirs||mine) {
                ContentValues look=new ContentValues();
                look.put("image",Thumb.takes(carton.image)?kept(carton.image):"");
                if(mine) {
                    if(!carton.name.trim().isEmpty())look.put("name",carton.name.trim());
                    look.put("icon",iconFrom(carton.icon));
                }
                String wasIcon=folderIcon(made);
                getWritableDatabase().update("things",look,"id=?",new String[]{made});
                if(mine)followIcon(getWritableDatabase(),made,wasIcon,iconFrom(carton.icon));
            }
        }
        // Its colour and its strength, from whoever its name and icon are followed from: by when each was decided, not by
        // the carton's count, so a look set here afterwards stays (decision 108). One made just now has the colour it came
        // with, never decided here, so a decided one is taken over it.
        if(carton.looks()) {
            boolean theirs;
            try(Cursor c=getReadableDatabase().query("things",new String[]{"theirs"},"id=?",new String[]{made},null,null,null,"1")) {
                theirs=c.moveToFirst()&&c.getInt(0)==1;
            }
            if(theirs||isOwner(from,""))decidedArrived(Branch.Kind.COLLECTION,made,carton.tint,carton.colourDecided,carton.tone,carton.toneDecided);
        }
        getWritableDatabase().execSQL("UPDATE things SET revision=MAX(revision,?) WHERE id=?",new Object[]{revision,made});
        agreedOn(from,made,revision);
        // From one of my devices, or what a code taken up here offered: accepted where it waits (decision 109).
        List<String> theirs=new ArrayList<>();theirs.add(carton.id);for(Parcel.Step step:carton.path)theirs.add(step.id);
        acceptedThrough(from,Branch.Kind.COLLECTION,made,theirs.toArray(new String[0]));
        return made;
    }

    /**
     * An answer about a collection that went on its own: the envelope names it by the sixteen bytes {@link Things} gives
     * it. Believed only as far as it could be true, as a note's is.
     *
     * @return whether it named a collection here, at a revision it has been at
     */
    boolean collectionAcknowledged(String address,byte[] envelope,long revision,boolean took) {
        String id=Things.named(envelope,collectionIds());
        if(id==null||revision>revisionOf(id))return false;
        if(took)agreedOn(address,id,revision);else reached(address,id,revision);
        return true;
    }

    // ---- a file on its own, shared like a note: see Sleeve (docs/HOME.md, decision 92) ----------------------------

    /**
     * Whoever a file is shared with on its own: the rules on the file itself, and not whoever a collection keeping it
     * reaches, who has it in that collection's carton already. The people taken off are not among them.
     */
    Map<String,Boolean> looseAudience(String file) {
        if(file==null||file.isEmpty())return new java.util.LinkedHashMap<>();
        return looseAudience(shares(),file);
    }

    private static Map<String,Boolean> looseAudience(List<Sharing.Rule> rules,String file) {
        List<Sharing.Rule> on=new ArrayList<>();
        for(Sharing.Rule rule:rules)if(rule.scope==Sharing.Scope.FILE&&rule.target.equals(file))on.add(rule);
        List<String> self=new ArrayList<>();self.add(file);
        return Sharing.audience(on,self);
    }

    /**
     * A file's path, as a rule is looked for along it (see {@link Sharing#covers}): whatever keeps it and everything above
     * that, from Home down, and then the file. Only the file, for one on Home or not here.
     */
    List<String> filePath(String file) {
        List<String> path=new ArrayList<>();
        String holder=parentOf("files","note",file);
        if(holder!=null&&!home(holder))path.addAll(pathOf(holder));
        path.add(file);
        return path;
    }

    /**
     * Where Show where it is takes a thing (decision 281): the note a file is kept in, the folder it is in, Shared with me,
     * Temp, or Home, as {@link Branch.Kind#PAGE} or {@link Branch.Kind#COLLECTION} with its id, {@link Branch.Kind#SHARED},
     * {@link Branch.Kind#TEMP} or {@link Branch.Kind#LIBRARY}. Shared with me and Temp are places, not folders: what was only
     * in one of them was taken to Home, where it is not drawn, and nothing was seen to happen (the owner, 2026-10-29: "when
     * clicking Show where it is, nothing displayed"). The nearest wins: a note in a folder in Temp is shown in its folder.
     */
    record Shown(Branch.Kind kind,String id) {}

    Shown shownAt(Branch.Kind kind,String id) {
        String in=kind==Branch.Kind.FILE?parentOf("files","note",id):kind==Branch.Kind.PAGE?parentOf("notes","book",id)
            :parentOf("things","parent",id);
        if(in!=null&&!home(in)) {
            if(SHARED.equals(in))return new Shown(Branch.Kind.SHARED,SHARED);
            if(kind==Branch.Kind.FILE&&get(in)!=null)return new Shown(Branch.Kind.PAGE,in);
            String name=collectionName(in);
            if(name!=null&&!name.isEmpty())return new Shown(Branch.Kind.COLLECTION,in);
        }
        if(untilOf(kind==Branch.Kind.BOOK?Branch.Kind.COLLECTION:kind,id)>0)return new Shown(Branch.Kind.TEMP,TEMP);
        return new Shown(Branch.Kind.LIBRARY,Things.HOME);
    }

    /**
     * The devices paired here whose build has not said it knows files on their own (see {@link Receipt#LOOSE}), by
     * address: a sleeve is never sealed for one of them. See {@link Post#knowsLoose}.
     */
    Set<String> beforeLoose() {
        Set<String> old=new HashSet<>();
        for(Contact one:addresses())if(one.paired()&&!Post.knowsLoose(where,one))old.add(one.address);
        return old;
    }

    /** What {@link #sleeveArrived} did: nothing; the list folded in; the file waited for; the copy here let go. */
    static final int SLEEVE_NOT=0, SLEEVE_TOOK=1, SLEEVE_FETCH=2, SLEEVE_GONE=3;
    /** How soon a file that failed to come is tried again when its sender says it again (see sleeveArrived). */
    static final long SLEEVE_RETRY=15_000L;

    /**
     * The files owed to somebody on their own (see {@link Sleeve}), as waits: each shared by a rule on it, at a revision
     * that address has not had, or, where {@code every}, to everybody it is shared with: what Sync means, and what a
     * change in who has it means. From the device it is whose, or an admin of it, whose list the others are to hear. From
     * one that may write in it (decision 93), only what this device changed in it itself, until each has had that; from
     * one that may only read it, nothing, since nobody takes its word. And to this owner's other devices, whatever this
     * device has of it, as a note shared with you goes to them (see {@link #sleeveAudience}). One its owner deleted for
     * everybody goes, saying so, however it was put away; anything else put away waits, as a collection put away does.
     *
     * @param only one file, or null for every file
     */
    List<Outbox.Wait> sleevesOwed(String only,boolean every) {
        // The round's question, every file on its own to whoever has not had it, kept as cartons are (decision 278).
        boolean round=only==null&&!every;
        String at=round?changes():null;Kept<List<Outbox.Wait>> kept=keptSleeves;
        if(round&&kept!=null&&kept.changes.equals(at))return new ArrayList<>(kept.value);
        List<Outbox.Wait> owed=sleevesWorkedOut(only,every);
        if(round)keptSleeves=new Kept<>(at,new ArrayList<>(owed));
        return owed;
    }

    private List<Outbox.Wait> sleevesWorkedOut(String only,boolean every) {
        List<Outbox.Wait> owed=new ArrayList<>();
        Map<String,List<Sharing.Rule>> byFile=new java.util.LinkedHashMap<>();
        for(Sharing.Rule rule:shares())
            if(rule.scope==Sharing.Scope.FILE&&(only==null||only.equals(rule.target)))byFile.computeIfAbsent(rule.target,any->new ArrayList<>()).add(rule);
        if(byFile.isEmpty())return owed;
        Map<String,Long> sent=sent();
        Set<String> own=myOtherDevices(),allMine=new HashSet<>();
        for(Contact one:addresses())if(one.mine&&one.paired())allMine.add(one.address);
        for(Map.Entry<String,List<Sharing.Rule>> one:byFile.entrySet()) {
            String id=one.getKey();
            long revision,changed;boolean gone,away,theirs;String origin;
            try(Cursor c=getReadableDatabase().query("files",new String[]{"revision","gone","away","theirs","changed","origin","accepted"},"id=?",new String[]{id},null,null,null,"1")) {
                if(!c.moveToFirst())continue;
                revision=c.getLong(0);gone=c.getInt(1)==1;away=c.getInt(2)!=0;theirs=c.getInt(3)==1;changed=c.getLong(4);origin=c.isNull(5)?"":c.getString(5);
                // Waiting to be accepted here (decision 109): not this device's to pass on, to anybody, until it is.
                if(c.getInt(6)!=1)continue;
            }
            if(away&&!gone)continue;
            // Somebody else's: an admin says its list, a writer what it changed, and this owner's own devices hear everything.
            boolean owner=!theirs||ownersOwn(origin);
            Sharing.Level mine=owner?null:myLevel(Sharing.Scope.FILE,id);
            boolean says=owner||mine==Sharing.Level.ADMIN, wrote=!says&&mine!=null&&mine.writes()&&changed>0;
            // Come from another device of mine and not changed here: that device sends it to the rest of mine itself, so
            // nothing of it is owed from here, and it does not wait here for them (the owner's report of 2026-10-05).
            // Any device paired as mine counts here, bonded or not: the owner's are paired as his own and not bonded, and a
            // screenshot let go on Temp on his phone stood amber on his laptop, owed to his Pro (the owner, 2026-10-11).
            boolean relayed=theirs&&changed==0&&(own.contains(origin)||allMine.contains(origin));
            for(Map.Entry<String,Boolean> reached:sleeveAudience(one.getValue(),id,!owner,gone,own).entrySet()) {
                boolean ours=own.contains(reached.getKey());
                // Passed on all the same where the device it came from does not count them as its owner's (decision 290): its own
                // card here is the word for it. The Pro kept five files on Temp from the spare laptop, which did not count the
                // Graphene or the laptop as its owner's and so never sent them there; the Pro, sure it would, did not either.
                if((ours||allMine.contains(reached.getKey()))&&relayed&&originCounts(origin,reached.getKey()))continue;
                if(!ours&&!says&&!wrote)continue;
                // What they have to have: all of it, or, from a writer to anybody else, what it changed.
                long floor=ours||says?revision:changed;
                Long got=sent.get(Outbox.mark(reached.getKey(),id));
                if(!every&&got!=null&&got>=floor)continue;
                owed.add(new Outbox.Wait(id,reached.getKey(),revision,Boolean.TRUE.equals(reached.getValue())));
            }
        }
        return owed;
    }

    /**
     * Whether the device a thing came from sends it to this other one itself (decision 290): unless its own card here leaves the
     * other out of its owner's devices, as it is believed to, as before. Only a card that says so makes a device pass it on.
     */
    private boolean originCounts(String origin,String to) {
        Contact from=address(origin),them=address(to);
        if(from==null||them==null||them.signing==null)return true;
        Persons.Card card=Post.cardKept(where,Post.fingerprint(from));
        return card==null||Introducing.lists(card,them.signing);
    }

    /** Where a file on its own stands: the device it came from and when, empty for one added here; and each device's state. */
    static final class Standing {
        final String from;final long at;
        /** What this device calls the one it came from; and each device's name, by address. */
        String fromName="";final Map<String,String> names=new HashMap<>();
        /** By address, in the order they are listed: what each has of it, in a word or three. */
        final Map<String,String> said=new java.util.LinkedHashMap<>();
        Standing(String from,long at){this.from=from;this.at=at;}
    }

    /**
     * Who sent a file and where every device that is to have it stands (the owner's ask of 2026-10-05: "who send it and
     * what is the status of every devices receiving it"). Only what this device knows: one of mine that has it from the
     * device it came from, not from here, is said to, since nothing of it passes through here.
     */
    Standing standing(String id) {
        Held held=file(id);
        if(held==null)return new Standing("",0);
        long revision,changed;boolean gone,theirs;String origin;
        try(Cursor c=getReadableDatabase().query("files",new String[]{"revision","gone","theirs","changed","origin"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return new Standing("",0);
            revision=c.getLong(0);gone=c.getInt(1)==1;theirs=c.getInt(2)==1;changed=c.getLong(3);origin=c.isNull(4)?"":c.getString(4);
        }
        Standing out=new Standing(origin,held.added);
        Set<String> own=myOtherDevices();
        List<Sharing.Rule> on=new ArrayList<>();
        for(Sharing.Rule rule:shares())if(rule.scope==Sharing.Scope.FILE&&id.equals(rule.target)&&rule.level!=Sharing.Level.GONE)on.add(rule);
        Set<String> owed=new HashSet<>();for(Outbox.Wait one:sleevesOwed(id,false))owed.add(one.address);
        Set<String> has=new HashSet<>(holders(id));
        Map<String,long[]> sent=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("sent",new String[]{"address","revision","agreed"},"page=?",new String[]{id},null,null,null)) {
            while(c.moveToNext())sent.put(c.getString(0),new long[]{c.getLong(1),c.getLong(2)});
        }
        boolean relayed=theirs&&changed==0&&own.contains(origin);
        Map<String,String> names=new HashMap<>();for(Contact one:addresses())names.put(one.address,one.name);
        // Words for a screen, in the language in use: nothing here is read back (decision 256).
        String fromName=names.containsKey(origin)?names.get(origin):Say.t("the device it came from");
        out.fromName=fromName;out.names.putAll(names);
        java.util.LinkedHashSet<String> who=new java.util.LinkedHashSet<>();
        if(!origin.isEmpty())who.add(origin);
        who.addAll(sleeveAudience(on,id,theirs&&!ownersOwn(origin),gone,own).keySet());
        who.addAll(has);
        for(String address:who) {
            if(address.equals(myAddress))continue;
            long[] got=sent.get(address);
            String state;
            if(address.equals(origin))state=Say.t("Sent it");
            else if(owed.contains(address))state=Say.t(sleeveReady(id,address)?"Waiting":"Uploading");
            else if(has.contains(address)||got!=null&&got[1]>=revision)state=Say.t("Has it");
            else if(got!=null&&got[0]>=revision)state=Say.t("Sent, not confirmed");
            else if(relayed&&own.contains(address)&&originCounts(origin,address))state=Say.t("Gets it from {0}",fromName);
            else state=Say.t("Waiting");
            out.said.put(address,state);
        }
        return out;
    }

    /**
     * This owner's other devices bonded with this one (Add my device, which shares everything with them), paired
     * and marked My device, by address: who has a note through the bond, as {@link #ownDevicesFor} lists them.
     */
    Set<String> myOtherDevices() {
        Set<String> bonded=new HashSet<>();
        for(Sharing.Rule rule:shares())if(rule.scope==Sharing.Scope.LIBRARY&&rule.level!=Sharing.Level.GONE)bonded.add(rule.address);
        Set<String> mine=new java.util.LinkedHashSet<>();
        for(Contact one:addresses())if(one.mine&&one.paired()&&bonded.contains(one.address))mine.add(one.address);
        return mine;
    }

    /**
     * Whoever a file on its own goes to from here, and whether each is one of this owner's devices (decision 93): whoever it
     * is shared with on its own, and this owner's other devices, which have everything through the bond, a file shared with
     * you as a note shared with you. Somebody else's that its owner deleted for everybody goes only to this owner's other
     * devices, which may have had it from here and heard nothing from its owner.
     *
     * @param on     the rules on the file itself
     * @param theirs somebody else's, not this owner's own
     */
    private static Map<String,Boolean> sleeveAudience(List<Sharing.Rule> on,String id,boolean theirs,boolean gone,Set<String> own) {
        Map<String,Boolean> all=theirs&&gone?new java.util.LinkedHashMap<>():Sharing.audience(on,java.util.Collections.singletonList(id));
        for(String one:own)all.put(one,true);
        return all;
    }

    /** Where a file's own revision is: how many times what its sleeve says has changed. */
    long fileRevision(String file) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"revision"},"id=?",new String[]{file},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    /**
     * A file on its own, as it goes to one device (see {@link Sleeve}): what it is, where its pieces are once it has gone
     * up, who has it (the list of the file itself, as a note's is) and whether it is gone for everybody; whether that
     * device may write in it, whose it is, and when its name and its bytes last changed (decision 93). The time its bytes
     * were replaced goes only with the place its pieces are: a new version not up yet says no time, so nobody takes the old
     * pieces for it.
     */
    Sleeve.Sent sleeve(String file,String address) {
        String name="",kind="";long bytes=0,named=0,replaced=0;boolean gone=false;
        try(Cursor c=getReadableDatabase().query("files",new String[]{"name","kind","bytes","gone","named","replaced"},"id=?",new String[]{file},null,null,null,"1")) {
            if(c.moveToFirst()){name=c.getString(0);kind=c.getString(1);bytes=c.getLong(2);gone=c.getInt(3)==1;named=c.getLong(4);replaced=c.getLong(5);}
        }
        String manifest=gone||!Enclosure.travels(bytes)?"":manifestFor(file,address);
        // Whose it is: this device's own, or where it came from, which since this build is its owner wherever it was had.
        String origin=cameFrom(Branch.Kind.FILE,file);
        String owner=origin.isEmpty()?myAddress:origin, ownerKey=origin.isEmpty()?mySigningKey:keyOf(origin);
        // A device of mine writes in it as it writes in everything: only where its bond says Can write (decision 163, a
        // device of mine may only read).
        boolean writes=false;
        if(myOtherDevices().contains(address))for(Sharing.Rule rule:shares())
            if(rule.scope==Sharing.Scope.LIBRARY&&rule.address.equals(address)&&rule.level.writes())writes=true;
        for(Sharing.Rule rule:sharesOn(Sharing.Scope.FILE,file))if(rule.address.equals(address)&&rule.level.writes())writes=true;
        // Its time on Temp, to this owner's other devices only (decision 95): Temp is a note to oneself, nobody else's. Any
        // device of this owner's, bonded or only paired as one of theirs, as Temp's own giving reaches (toMyDevices).
        boolean mine=mineDevice(address,"");
        long until=mine&&!gone?untilOf(Branch.Kind.FILE,file):0;
        // Linked to a file on this device's disk, to this owner's other devices only: said there (see linkedOn).
        String linked=mine&&!gone?clipped(linkedHere.apply(file)):"";
        Sleeve.Sent going=new Sleeve.Sent(file,clipped(name),clipped(kind),bytes,manifest,writes,Sharing.Scope.FILE.name(),file,
            travelling(Sharing.Scope.FILE,file),true,gone,owner,ownerKey,named,manifest.isEmpty()?0:replaced,until,linked);
        // And its stamps on Minima, which travel with it (decision 251); none for one gone.
        if(!gone)going.stamps=stampsTravelling(List.of(file));
        return going;
    }

    /**
     * The name of this device where a file is linked to a file on its disk, else empty: set by the PC (Share a file through
     * Mininotes), which a phone has nothing of.
     */
    static volatile java.util.function.Function<String,String> linkedHere=id->"";

    /** The device of the owner's where a file is linked to a file on its disk, as its sleeve last said; empty for none. */
    String linkedOn(String id){return id==null?"":where.getSharedPreferences("linked",0).getString(id,"");}

    /** A name cut to what a field of a parcel holds, at a letter: a long file name never stops a file going. */
    private static String clipped(String said) {
        String all=said==null?"":said;
        while(all.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>Parcel.NAME_MOST)all=all.substring(0,all.offsetByCodePoints(0,all.codePointCount(0,all.length())-1));
        return all;
    }

    /**
     * Deleted for good by the device it is whose while it is shared on its own (decision 92): deleted for everybody. Its
     * bytes go now; its row stays, hidden everywhere, at a revision past every copy, so its sleeve goes saying it is gone
     * until everybody it is shared with has answered (see {@link #fileAcknowledged}), and is then let go.
     */
    private void goneForEverybody(String id) {
        getWritableDatabase().execSQL("UPDATE files SET gone=1,revision=revision+1,away=0,until=0,starred=0,fresh=0,shown='' WHERE id=?",new Object[]{id});
        fileFor(id).delete();
    }

    /**
     * A file gone for everybody that everybody has heard about, let go here too: its row, its list, and its pieces; and a
     * line kept saying so, so a sleeve that set off before, from a writer or an admin, does not bring it back.
     */
    private void purgeGone(String id) {
        Held was=file(id);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            if(was!=null&&db.delete("files","id=? AND gone=1",new String[]{id})>0) {
                db.delete("reached","id=?",new String[]{id});
                db.delete("handed","page=?",new String[]{id});
                String scope=scopeIs(Sharing.Scope.FILE);
                db.delete("shares",scope+" AND target=?",new String[]{id});
                db.delete("standing",scope+" AND target=?",new String[]{id});
                ContentValues v=new ContentValues();
                v.put("id",id);v.put("note",Things.HOME);v.put("origin",was.origin==null?"":was.origin);v.put("name",was.name);v.put("kind",was.kind);
                v.put("bytes",was.bytes);v.put("manifest","");v.put("declined",1);v.put("alone",1);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        sweep();
    }

    /**
     * An answer about a file that went on its own, which the envelope names by its own sixteen bytes. Believed only as far
     * as it could be true, as a note's is. One gone for everybody is let go once everybody it went to has said so.
     *
     * @return whether it named a file here, at a revision it has been at
     */
    boolean fileAcknowledged(String address,String file,long revision,boolean took) {
        long here;boolean gone,theirs;String origin;
        try(Cursor c=getReadableDatabase().query("files",new String[]{"revision","gone","theirs","origin"},"id=?",new String[]{file},null,null,null,"1")) {
            if(!c.moveToFirst())return false;
            here=c.getLong(0);gone=c.getInt(1)==1;theirs=c.getInt(2)==1;origin=c.isNull(3)?"":c.getString(3);
        }
        if(revision>here)return false;
        if(took)agreedOn(address,file,revision);else reached(address,file,revision);
        if(gone) {
            Map<String,Long> sent=sent();boolean all=true;
            List<Sharing.Rule> on=new ArrayList<>();
            for(Sharing.Rule rule:shares())if(rule.scope==Sharing.Scope.FILE&&rule.target.equals(file))on.add(rule);
            for(String one:sleeveAudience(on,file,theirs&&!ownersOwn(origin),true,myOtherDevices()).keySet()){Long got=sent.get(Outbox.mark(one,file));if(got==null||got<here)all=false;}
            if(all)purgeGone(file);
        }
        return true;
    }

    /**
     * A file that arrived on its own (see {@link Sleeve}) from a device paired here, taken in. Its list is folded in first,
     * as a note's is. Then, only from whoever it is from, an admin of it, one that may write in it, or another of this
     * owner's devices passing on what it has: a file not here is waited for, to be kept on Home and shown where Settings
     * says (decision 92), with whose it is as the sleeve names it, so a device that first has it from an admin still knows
     * its owner (decision 93); one here already, inside a collection both have, say, is left where it is, and is theirs. A
     * new name or a new version from somebody who may write in it is taken where it is later than what is here, the new
     * version once it is fetched (see {@link #fileArrived}); the same for this device's own, which takes nothing else.
     * Its owner saying it is gone for everybody lets the copy here go, and a line is kept that says so, so that a sleeve
     * that set off before does not bring it back. Nothing is taken from one that may only read it, from a sleeve older than
     * what this device and they last both had, or for a file deleted here already.
     *
     * @return {@link #SLEEVE_NOT} where nothing was written; else what was done
     */
    int sleeveArrived(String from,long revision,Sleeve.Sent sleeve) {
        // Where it is linked to a file on disk, from the owner's own devices: kept to be said in its menu.
        if(mineDevice(from,"")&&!sleeve.linked.equals(linkedOn(sleeve.id)))where.getSharedPreferences("linked",0).edit().putString(sleeve.id,sleeve.linked).apply();
        String id=sleeve.id;
        if(!Enclosure.plainId(id))return SLEEVE_NOT;
        // Let go here already, by its owner's word or this device's own: never brought back by a sleeve (see drop).
        boolean declined=!ids(getReadableDatabase(),"SELECT id FROM incoming WHERE id=? AND declined=1",id).isEmpty();
        Held here=file(id);
        if(here==null&&declined)return sleeve.gone?SLEEVE_GONE:SLEEVE_NOT;
        // Gone for everybody here, and kept only until everybody has heard: nothing a sleeve says changes that.
        if(here!=null&&!ids(getReadableDatabase(),"SELECT id FROM files WHERE id=? AND gone=1",id).isEmpty())return sleeve.gone?SLEEVE_GONE:SLEEVE_TOOK;
        // Here already from them, inside something both have: theirs, so their list says what this device may do with it.
        String origin=here==null?"":originOf(id);
        if(here!=null&&!origin.isEmpty()&&cameFrom(Branch.Kind.FILE,id).isEmpty()&&isOwner(from,origin)&&!refusing(origin,id))
            getWritableDatabase().execSQL("UPDATE files SET theirs=1 WHERE id=? AND gone=0",new Object[]{id});
        String whose=whoseHere(Branch.Kind.FILE,id);
        tookList(from,Sharing.Scope.FILE,id,sleeve.members,whose==null||!whose.isEmpty());
        boolean own=whose!=null&&whose.isEmpty();
        // Another of this owner's devices, passing on what it has of somebody else's: this owner, so taken as its owner's word.
        boolean relay=!own&&whose!=null&&mineDevice(from,"");
        boolean owner=whose==null||!own&&isOwner(from,whose)||relay;
        boolean writes=owner||own&&isOwner(from,"")||writesIn(from,id);
        if(whose!=null&&revision<lastSeen(id,from))return SLEEVE_NOT;
        // This device's own: an admin's list, folded in, and a new name or version from whoever may write in it; nothing else.
        if(own) {
            if(!writes||sleeve.gone||here==null)return SLEEVE_TOOK;
            if(newerFrom(here,from,sleeve))getWritableDatabase().execSQL("UPDATE files SET revision=revision+1 WHERE id=?",new Object[]{id});
            agreedOn(from,id,revision);
            return SLEEVE_TOOK;
        }
        if(!owner&&!writes&&!hasASay(from,Sharing.Scope.FILE,id,whose))return SLEEVE_NOT;
        if(sleeve.gone) {
            // Only its owner deletes it for everybody; an admin hands it on, no more.
            if(!owner)return SLEEVE_NOT;
            // Had from here by this owner's other devices, which have no word from its owner: kept, hidden, until they have
            // heard it from here too (see sleevesOwed).
            if(here!=null&&!myOtherDevices().isEmpty()) {
                getWritableDatabase().execSQL("UPDATE files SET gone=1,revision=MAX(revision+1,?),away=0,until=0,starred=0,fresh=0,shown='' WHERE id=?",new Object[]{revision,id});
                fileFor(id).delete();
                agreedOn(from,id,revision);
                return SLEEVE_GONE;
            }
            SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
            try {
                db.delete("files","id=?",new String[]{id});
                db.delete("reached","id=?",new String[]{id});
                String scope=scopeIs(Sharing.Scope.FILE);
                db.delete("shares",scope+" AND target=?",new String[]{id});
                db.delete("standing",scope+" AND target=?",new String[]{id});
                ContentValues v=new ContentValues();
                v.put("id",id);v.put("note",Things.HOME);v.put("origin",from);v.put("name",Attachment.named(sleeve.name));
                v.put("kind",Attachment.kind(sleeve.kind));v.put("bytes",Math.max(0,sleeve.bytes));v.put("manifest","");
                v.put("declined",1);v.put("alone",1);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            sweep();
            agreedOn(from,id,revision);
            return SLEEVE_GONE;
        }
        // Temporary, as one of this owner's own devices says (decision 95): for the same time here.
        long until=mineDevice(from,"")?sleeve.until:0;
        // Passed on by one of my own devices, which accepted it there: accepted here too, where it waited (decision 109).
        if(mineDevice(from,"")&&waits(Branch.Kind.FILE,id))acceptShared(Branch.Kind.FILE,id);
        if(here!=null) {
            if(until>0)getWritableDatabase().execSQL("UPDATE files SET until=? WHERE id=? AND gone=0",new Object[]{until,id});
            // A new name or version, from somebody who may write in it: moved on past them, so it goes on to the others.
            boolean moved=writes&&newerFrom(here,from,sleeve);
            getWritableDatabase().execSQL("UPDATE files SET revision=MAX(revision"+(moved?"+1":"")+",?) WHERE id=?",new Object[]{revision,id});
            agreedOn(from,id,revision);
            return SLEEVE_TOOK;
        }
        // Not here yet: waited for, once it says where its pieces are. Until then only its list is kept.
        Enclosure.Listed listed=new Enclosure.Listed(id,sleeve.name,sleeve.kind,sleeve.bytes,sleeve.manifest);
        if(!listed.fetchable())return SLEEVE_NOT;
        String ownerHere=ownerNamed(from,sleeve);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            boolean waiting=!ids(db,"SELECT id FROM incoming WHERE id=? AND declined=0",id).isEmpty();
            if(waiting){db.execSQL("UPDATE incoming SET manifest=?,tried=0,tries=0,alone=1 WHERE id=? AND manifest<>?",new Object[]{sleeve.manifest,id,sleeve.manifest});
                // Said again by its sender while a try here had failed: news (most often "its pieces are up now", a moment
                // after a first try found them not yet there), so tried again now, not after the minute a failure waits; at
                // most once in a quarter minute. Seen 2026-10-20: a picture on the Pro's Temp reached the PC in 2 min 20 s.
                db.execSQL("UPDATE incoming SET tried=0,tries=0 WHERE id=? AND tries>0 AND tried<?",new Object[]{id,System.currentTimeMillis()-SLEEVE_RETRY});
                if(until>0)db.execSQL("UPDATE incoming SET until=? WHERE id=?",new Object[]{until,id});}
            else {
                ContentValues v=new ContentValues();
                v.put("id",id);v.put("note",Things.HOME);v.put("origin",from);v.put("name",Attachment.named(sleeve.name));
                v.put("kind",Attachment.kind(sleeve.kind));v.put("bytes",sleeve.bytes);v.put("manifest",sleeve.manifest);v.put("alone",1);
                v.put("owner",ownerHere);v.put("replaces",0);v.put("until",until);
                // Shared on its own by another person, it waits to be accepted, coming and once here (decision 109); from one
                // of my own devices it comes as it always did, and from somebody accepted without asking as if Accept had been
                // pressed as it was announced (decision 269).
                v.put("accepted",mineDevice(from,"")||acceptsWithoutAsking(from)?1:0);
                db.insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        agreedOn(from,id,revision);
        return SLEEVE_FETCH;
    }

    /**
     * Whose a file is, as a sleeve names it, by the address it is filed under here (decision 93): the device its key is,
     * where that is known here, or else the address it was named by; the sender where it names nobody, as a sleeve from
     * 0.2.026 does, or names this device, which no longer has it.
     */
    private String ownerNamed(String from,Sleeve.Sent sleeve) {
        String key=sleeve.ownerKey.isEmpty()?"":canonical(sleeve.ownerKey);
        if(!key.isEmpty()&&key.equals(canonical(mySigningKey)))return from;
        Contact known=byKey(key);
        if(known!=null)return known.address;
        return sleeve.owner.trim().isEmpty()||sleeve.owner.equals(myAddress)?from:sleeve.owner;
    }

    /** Whether a device may write in a file shared on its own here: on it at Can write or Admin, by address or key (decision 93). */
    private boolean writesIn(String from,String id) {
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        for(Sharing.Rule rule:membership(Sharing.Scope.FILE,id))
            if((rule.address.equals(from)||(!key.isEmpty()&&key.equals(rule.key)))&&rule.level.writes())return true;
        return false;
    }

    /**
     * A new name or a new version from somebody who may write in a file, taken where it is later than what is here
     * (decision 93): the name at once; the version waited for, as a file not here is, and put in place of the bytes here only
     * once it is fetched (see {@link #fileArrived}), so the file is never half one version and half another. A version not
     * up anywhere yet says no time (see {@link #sleeve}), and is not waited for.
     *
     * @return whether anything was taken
     */
    private boolean newerFrom(Held here,String from,Sleeve.Sent sleeve) {
        long named,replaced;
        try(Cursor c=getReadableDatabase().query("files",new String[]{"named","replaced"},"id=?",new String[]{here.id},null,null,null,"1")) {
            if(!c.moveToFirst())return false;
            named=c.getLong(0);replaced=c.getLong(1);
        }
        boolean took=false;
        if(sleeve.named>named&&!sleeve.name.trim().isEmpty()) {
            String name=Attachment.named(sleeve.name);
            getWritableDatabase().execSQL("UPDATE files SET name=?,named=? WHERE id=? AND gone=0",new Object[]{name,sleeve.named,here.id});
            // The name it has already, as the first sleeve to reach a device brings it: only when it was chosen is new.
            took=!name.equals(here.name);
        }
        Enclosure.Listed listed=new Enclosure.Listed(here.id,sleeve.name,sleeve.kind,sleeve.bytes,sleeve.manifest);
        // The version it has already, by the very pieces it was fetched from: only when it was made is new, not fetched again.
        if(sleeve.replaced>replaced&&!sleeve.manifest.isEmpty()&&sleeve.manifest.equals(manifestOf(here.id)))
            getWritableDatabase().execSQL("UPDATE files SET replaced=? WHERE id=? AND gone=0",new Object[]{sleeve.replaced,here.id});
        else if(sleeve.replaced>replaced&&listed.fetchable()) {

            // A version already waited for, as new as this or newer, is left to come.
            long waited=0;
            try(Cursor c=getReadableDatabase().query("incoming",new String[]{"replaces"},"id=? AND declined=0",new String[]{here.id},null,null,null,"1")){if(c.moveToFirst())waited=c.getLong(0);}
            if(sleeve.replaced>waited) {
                ContentValues v=new ContentValues();
                v.put("id",here.id);v.put("note",here.note);v.put("origin",from);v.put("name",here.name);
                v.put("kind",Attachment.kind(sleeve.kind));v.put("bytes",sleeve.bytes);v.put("manifest",sleeve.manifest);v.put("alone",1);
                v.put("owner","");v.put("replaces",sleeve.replaced);v.put("declined",0);v.put("tried",0);v.put("tries",0);
                getWritableDatabase().insertWithOnConflict("incoming",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                took=true;
            }
        }
        return took;
    }

    /** Given again after leaving it: the leaving, and the line saying it was let go here, forgotten. */
    void followFileAgain(String file) {
        getWritableDatabase().delete("refused","target=? AND gone=1",new String[]{file});
        getWritableDatabase().delete("incoming","id=? AND declined=1",new String[]{file});
    }

    /** Where Settings sends a file that arrives on its own (decision 92), as it is kept there. */
    static final String SHARED_TO="sharedWithMe", SHARED_MADE="sharedWithMeId", SHARED_WITH_ME="Shared with me";

    /**
     * Where a file that arrives on its own is shown (the owner, 2026-10-04: "We could define where shared files with me
     * fall. By default let's have a folder, Shared with me, but this setting could be changed by the user"): empty for Home;
     * the place Shared with me ({@link #SHARED}, decision 94) unless Settings names a folder still on the shelves. Kept on
     * Home all the same (see {@link #contents}), so it never travels on with a folder.
     */
    String sharedWithMe() {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String chosen=kept.getString(SHARED_TO,"");
        if(Things.HOME.equals(chosen))return "";
        if(chosen!=null&&!chosen.isEmpty()&&!SHARED.equals(chosen)&&shelfLive(chosen))return chosen;
        return SHARED;
    }

    /**
     * Shared with me holds what somebody else shared with this device on its own, and what waits to be accepted, nothing else
     * (the owner, 2026-10-30: "make sure that thing in Temp and other already shared folder dont fall in there"; decision 300):
     * what came from one of this owner's own devices, and what is in Temp, which Temp shows, is taken out of it at each start,
     * as builds before this put it there. Where it lives does not change, only where it is shown. Blocking.
     */
    void sharedWithMeTidied() {
        SQLiteDatabase db=getWritableDatabase();
        for(String table:new String[]{"files","notes","things"})
            db.execSQL("UPDATE "+table+" SET shown='' WHERE shown=? AND until>0",new Object[]{SHARED});
        // Not a file sent to this device on purpose (Send to a device): shown there from this owner's own devices too (the
        // owner, 2026-12-01).
        for(Contact one:addresses())
            if(one.mine)for(String table:new String[]{"files","notes","things"})
                db.execSQL("UPDATE "+table+" SET shown='' WHERE shown=? AND origin=?"+("files".equals(table)?" AND id NOT IN (SELECT id FROM transferred)":""),
                    new Object[]{SHARED,one.address});
    }

    /**
     * The collection Shared with me that 0.2.026 and 0.2.027 made, become the place (decision 94: "let's have an icon for
     * this folder like for the other Home folders"): what showed in it shows in the place, Settings naming it names the
     * place, and the collection goes where nothing was ever put in it, so there are never two. One somebody put things in
     * is left as a folder of theirs, under its name. Once; nothing where none was made.
     */
    void sharedWithMeBecomesAPlace() {
        sharedWithMeTidied();
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String made=kept.getString(SHARED_MADE,"");
        if(made==null||made.isEmpty())return;
        ContentValues v=new ContentValues();v.put("shown",SHARED);
        getWritableDatabase().update("files",v,"shown=?",new String[]{made});
        if(made.equals(kept.getString(SHARED_TO,"")))kept.edit().putString(SHARED_TO,"").apply();
        boolean empty=true;
        for(String[] in:new String[][]{{"things","parent=? OR shown=?"},{"notes","book=? OR shown=?"},{"files","note=? OR shown=?"}})
            try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM "+in[0]+" WHERE "+in[1]+" LIMIT 1",new String[]{made,made})){if(c.moveToFirst())empty=false;}
        // Not one shared by somebody on its own, which is theirs to keep or let go: never made so, but it could have been.
        if(empty&&!theirs(Branch.Kind.COLLECTION,made)&&sharesOn(Sharing.Scope.THING,made).isEmpty()&&stillThere(Branch.Kind.COLLECTION,made))erase(Branch.Kind.COLLECTION,made);
        kept.edit().putString(SHARED_MADE,"").apply();
    }

    /**
     * What is on its way to Shared with me (decision 94): each file announced on its own and being fetched, as an icon that
     * says it is coming, until its bytes are kept here and it is the file itself. Only where such a file shows ({@code
     * where}, as {@link #sharedWithMe} says); never a new version of a file already here, which is the file meanwhile.
     */
    List<Branch> coming(String where) {
        List<Branch> out=new ArrayList<>();
        if(!sharedWithMe().equals(where==null||home(where)?"":where))return out;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT i.id,i.name,i.origin,i.bytes FROM incoming i WHERE i.alone=1 AND i.declined=0 AND i.replaces=0 AND i.accepted=1 "
                +"AND NOT EXISTS (SELECT 1 FROM files f WHERE f.id=i.id) ORDER BY i.rowid",null)) {
            while(c.moveToNext()) {
                String who=nameFor(c.getString(2));
                out.add(new Branch(Branch.Kind.WAITING,COMING+c.getString(0),Sharing.EVERYTHING,c.getString(1),
                    (who==null||who.isEmpty()?Say.t("Coming from them"):Say.t("Coming from {0}",who))+" · "+Attachment.size(c.getLong(3)),0,0,false));
            }
        }
        return out;
    }
    /** The id of an icon for a file still coming (see {@link #coming}): this, then the file's id. */
    static final String COMING="coming:";

    /**
     * Whether a file's sleeve can say where its pieces are, and so go (decision 94): gone, too big or empty to travel, or up.
     * Sealed before, it was refused by whoever had it, as a file that cannot be fetched, and the sender learnt nothing.
     */
    boolean sleeveReady(String file){return sleeveReady(file,null);}

    /**
     * The same for one device (decision 96): a file offered only at this device's door is ready for a device heard on this
     * network, which fetches it from here at once, and for anybody else only once it is up. Null for the device asks for
     * everybody: what the file's icon and box say, <i>uploading</i>, until it is up.
     */
    boolean sleeveReady(String file,String address) {
        try(Cursor c=getReadableDatabase().query("files",new String[]{"gone","bytes"},"id=?",new String[]{file},null,null,null,"1")) {
            if(!c.moveToFirst()||c.getInt(0)==1||!Enclosure.travels(c.getLong(1)))return true;
        }
        return !manifestFor(file,address).isEmpty();
    }

    /**
     * Two notes on Home for everybody, once a device (decision 94, the owner: "The newly installed app should come with a
     * note that says My first note and also one that is Read me with all the tips in it. Have all this for people updating
     * their version from an older one"): a fresh notebook and one opened by a build from before both have them, the first
     * time this build opens it, and never again, so one deleted stays deleted. Kept in this device's settings ({@link
     * #WELCOMED}, the version that wrote them), not in the notebook, so a backup put back brings none. Each only where the
     * notebook has no note of that name yet: one come from the owner's other device is not made twice.
     *
     * @param version this build's, said where the flag is kept
     * @return whether they were written now
     */
    boolean welcome(String version) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        String said=kept.getString(WELCOMED,"");
        if(said!=null&&!said.isEmpty())return false;
        long now=System.currentTimeMillis();
        nameFirstFolders();
        // Read me first, so My first note, a moment later, is first on Home and the note opened last.
        // README in the language chosen, at the first start or since (decision 232); My first note's words, as the app's.
        String[][] notes={{READ_ME,readMeSays()},{Say.t(FIRST_NOTE),Say.t(FIRST_NOTE_SAYS)}};
        for(int at=0;at<notes.length;at++) {
            // A README come as Read me from a device not yet on 0.4.010 is one too (decision 221).
            String[] named=at==0?READ_ME_TITLES:new String[]{notes[at][0],notes[at][0]};
            try(Cursor c=getReadableDatabase().query("notes",new String[]{"id"},"title IN (?,?) AND "+HERE,named,null,null,null,"1")){if(c.moveToFirst())continue;}
            Note note=new Note();note.title=notes[at][0];note.body=notes[at][1];note.book=Things.HOME;
            note.updated=now+at;note.place=-(now+at);note.revision=1;
            save(note);
        }
        kept.edit().putString(WELCOMED,version==null||version.isEmpty()?"yes":version).apply();
        return true;
    }
    /**
     * A new notebook's first folders in the language chosen (the owner, 2026-10-25: "yes a new notebook's first folder
     * should take the chosen language"): My notes and the Notes inside it are written in English by the first migration,
     * before any language is known. Only in a notebook with no note yet and only where the name is still the English one,
     * so a folder renamed, put back from a backup or come from another device is never touched.
     */
    void nameFirstFolders() {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM notes LIMIT 1",null)){if(c.moveToFirst())return;}
        for(String[] first:new String[][]{{SchemaMigrations.FIRST_COLLECTION,FIRST_FOLDER},{SchemaMigrations.FIRST_BOOK,FIRST_FOLDER_INSIDE}}) {
            String said=Say.t(first[1]);
            if(said.equals(first[1]))continue;
            try(Cursor c=getReadableDatabase().query("things",new String[]{"name"},"id=?",new String[]{first[0]},null,null,null,"1")) {
                if(!c.moveToFirst()||!first[1].equals(c.getString(0)))continue;
            }
            rename(first[0],said);
        }
    }
    static final String FIRST_FOLDER="My notes",FIRST_FOLDER_INSIDE="Notes";
    /** The setting that says the two notes were written on this device, and by which version (see {@link #welcome}). */
    static final String WELCOMED="welcomed";
    static final String FIRST_NOTE="My first note", FIRST_NOTE_SAYS="Write anything here. It is saved as you type.";
    /**
     * README since 0.4.010 (the owner, 2026-10-19: "name it this way too, README, as people are used to see it everywhere
     * including on GitHub"; decision 221); Read me before, the name an untouched one is renamed from (see {@link
     * #readMeAgain}) and one somebody wrote in keeps. Both are the README for Show on Home and its icon.
     */
    static final String READ_ME="README", READ_ME_WAS="Read me";
    static final String[] READ_ME_TITLES={READ_ME,READ_ME_WAS};
    static final String READ_ME_0_2=String.join("\n",
        "Mininotes keeps your notes on your devices. No account, nothing to sign up for. What you share is sealed from your device to theirs.",
        "",
        "**Home**",
        "- Tap + to make a note, a folder, or to add files from this device or another one.",
        "- Hold an icon to open its menu. On a laptop, right-click.",
        "- Hold and drag an icon to move it: into a folder, out of one, or to another page. While you drag, the strip at the top lets you make it a favourite, put it on Temp, archive it, bin it or share it.",
        "- Swipe between pages. Pinch, or choose All pages in the menu, to see them all.",
        "",
        "**Places**",
        "- Favourites: everything you star. The first ones sit in the dock at the bottom.",
        "- Recent: what you opened lately. Swipe up from the dock to flip through it.",
        "- Temp: a note to yourself. What you drop there goes to your other devices and is gone after the time you set.",
        "- Shared with me: files people share with you.",
        "- Archive and Bin: out of the way, or on the way out. Things can be put back from both.",
        "- Show or hide each place in the menu, On Home.",
        "",
        "**Sharing**",
        "- Share\u2026 on a note, a folder or a file. First choose what they may do: read, write or admin. Then pick the person, or show them your code.",
        "- From another device\u2026 on any + takes what someone shows you.",
        "- The small mark on an icon says whether it is shared and whether everyone has the latest.",
        "",
        "**Writing**",
        "- **Bold**, *italic* and __underline__: type the marks, or press Ctrl+B, Ctrl+I, Ctrl+U on a keyboard.",
        "- Everyone writing in a shared note has their own colour. Tap a round under the title to change one.",
        "",
        "**Keeping it safe**",
        "- Settings, Security: lock Mininotes with your fingerprint or a password. You get 12 recovery words: write them down.",
        "- Menu, Backup: export a backup. Without the lock, it asks for a password for that backup.");
    /**
     * Read me in 0.3.008 to 0.3.010: what came before, and private notes (the owner, 2026-10-06: "So that people are aware of
     * this functionality, we should include that with other elements in the Read me note"; decision 111), with his tip in his
     * words. It spelled the codes whole, which the guard at the door (decision 114) now takes out of any note it is in.
     */
    static final String READ_ME_0_3_008=READ_ME_0_2+"\n\n"+String.join("\n",
        "**Private notes**",
        "- Type privatenote//:yourpassword in any note and press Enter, then the same password again: a private note opens, on a screen of its own. privatefolder//:yourpassword makes a private folder.",
        "- To open them again, type private//:yourpassword and press Enter. It only opens, it never makes anything.",
        "- A private space holds about 31 MB: about 60 photos, and text. Make your first one with privatenote//:. A second one, made from inside the first with New private space in its menu, holds the other half. There can be two at most.",
        "- Once you have one, never make a space by typing a new code from outside: it would take the first half again and write over the one you have.",
        "- Use a long phrase of several words as the password. Nobody can recover a forgotten one, not even with the 12 recovery words.",
        "- They show nowhere else, stay on this device only for now, cannot be shared or sent, and close when you leave Mininotes or after five minutes without use.",
        "- Tip: make a first space with something believable but less sensitive in it, then make the real one inside it, with its own password, so that if an attacker detects that it was used, they can be led to the less sensitive one. Keep using the first now and then, so it looks lived in.");
    /**
     * Read me since 0.3.011 (decision 114): the codes taught without ever spelling one as one unbroken run, the word and
     * //: apart, so the guard at the door (see {@link PrivateCode#scrub}), which takes a code out of every note, leaves it
     * whole; and how the private screen looks and closes, and that a code is never kept or sent in an ordinary note.
     */
    static final String READ_ME_0_3_011=READ_ME_0_2+"\n\n"+String.join("\n",
        "**Private notes**",
        "- In any note, type the word privatenote, then //: and your password, all together with nothing between them, and press Enter. Then type the same password again: a private note opens, on a screen of its own. With the word privatefolder instead, it makes a private folder.",
        "- To open them again, type the word private, then //: and your password, all together, and press Enter. It only opens, it never makes anything.",
        "- The private screen has its own colour and a lock beside Private, so you always know where you are. Make things with the + at the bottom. Back closes it.",
        "- A private space holds about 31 MB: about 60 photos, and text. Make your first one with the word privatenote. A second one, made from inside the first with New private space in its menu, holds the other half. There can be two at most.",
        "- Once you have one, never make a space by typing a new code from outside: it would take the first half again and write over the one you have.",
        "- Use a long phrase of several words as the password. Nobody can recover a forgotten one, not even with the 12 recovery words.",
        "- They show nowhere else, stay on this device only for now, cannot be shared or sent, and close when you leave Mininotes or after five minutes without use.",
        "- A code is never kept in an ordinary note: if one is left in a note, Mininotes takes it out, with the rest of its line, before the note is saved, sent or shared.",
        "- Tip: make a first space with something believable but less sensitive in it, then make the real one inside it, with its own password, so that if an attacker detects that it was used, they can be led to the less sensitive one. Keep using the first now and then, so it looks lived in.");
    /**
     * Read me in 0.3.012 (the owner, 2026-10-06, decision 115): the 0.3.011 one, and one line that a file added into the
     * private space from its + is kept there encrypted, and the original stays where it was unless the owner deletes it. The
     * phone's picker keeps its own recent list. One bullet more, nothing taken out, and never a code spelled as one run.
     */
    static final String READ_ME_0_3_012=READ_ME_0_3_011+"\n"
        +"- From this device\u2026 on the + adds a file into the private space, where it is kept encrypted. The original stays where it was unless you choose to delete it, and the phone's file picker keeps its own list of files you opened recently.";
    /**
     * Read me since 0.3.013 (the owner, 2026-10-06: "Could we rename it privatespace ... every time I type privatespace//:
     * with a new password it will create a new independent space"; decision 116): one word now, privatespace, where there
     * were two; any number of spaces, each by its own password; a brand-new one opens as an empty folder; and the plain
     * warning that, because nothing records how many spaces exist, a mistyped or new password makes another space that can
     * sit on an earlier one. The codes are taught without ever spelling one as one unbroken run, so the guard leaves it whole.
     */
    static final String READ_ME_0_3_013=READ_ME_0_2+"\n\n"+String.join("\n",
        "**Private notes**",
        "- In any note, type the word privatespace, then //: and your password, all together with nothing between them, and press Enter. Then type the same password again: a new private space opens, on a screen of its own, as an empty folder.",
        "- To open a space again, type the word private, then //: and your password, all together, and press Enter. It only opens, it never makes anything.",
        "- Every different password is its own separate space. There is no limit to how many you make, and nothing anywhere records how many you have.",
        "- Because nothing records them, typing the word privatespace and //: with a password you have never used, or mistyping an old one, makes another space, which can sit over an earlier one and lose part of it. So write each password down, and open a space you already have with the word private and //:, never privatespace.",
        "- The private screen has its own colour and a lock beside Private, so you always know where you are. Make notes, folders and files with the + at the bottom. The eye by the password shows it while you hold it. Back closes the space.",
        "- Use a long phrase of several words as the password. Nobody can recover a forgotten one, not even with the 12 recovery words.",
        "- A space holds about 64 MB in all, enough for notes and about fifty photos. They show nowhere else, stay on this device only for now, cannot be shared or sent, and close when you leave Mininotes or after five minutes without use.",
        "- A code is never kept in an ordinary note: if one is left in a note, Mininotes takes it out, with the rest of its line, before the note is saved, sent or shared.",
        "- From this device\u2026 on the + adds a file into the space, where it is kept encrypted. The original stays where it was unless you choose to delete it, and the phone's file picker keeps its own list of files you opened recently.",
        "- Tip: you can keep a believable space under one password and the real one under another, and use the believable one now and then so it looks lived in.");
    /**
     * Read me since 0.3.015 (the owner, 2026-10-07): the whole app as it stands, not the 0.2 one. The help request is left
     * out of it on purpose (his choice), so the welcome note does not point at the quiet safety feature. The private codes
     * are still taught with the word and //: apart, so the guard at the door leaves this note whole.
     */
    static final String READ_ME_0_3_015=String.join("\n",
        "Mininotes keeps your notes on your devices. No account, nothing to sign up for. What you share is sealed from your device to theirs.",
        "",
        "**Home**",
        "- Tap + to make a note or a folder, or to add files from this device or another one.",
        "- Hold an icon for its menu. On a laptop, right-click, and the logo takes you Home.",
        "- Hold and drag an icon to move it: into a folder, out of one, or to another page. While you drag, the strip at the top lets you make it a favourite, put it on Temp, archive it, bin it or share it.",
        "- Swipe between pages. Pinch, or choose All pages in the menu, to see them all.",
        "- A note or a folder can wear a colour and an icon, from its menu. The colour's strength is its own, set by the slider under the colours.",
        "",
        "**Places**",
        "- Favourites: everything you star. The first ones sit in the dock at the bottom.",
        "- Recent: what you opened lately. Temp: a note to yourself, sent to your other devices and gone after the time you set.",
        "- Shared with me: what people share with you waits here. Archive and Bin: out of the way, or on the way out. Show or hide each place in the menu, On Home.",
        "",
        "**People and devices**",
        "- People and devices, in the menu or in Profile, holds the people you know and your own devices, each on its own page.",
        "- The + by People connects with someone: scan their code, paste their link, or Share my link to send yours in a message or a chat. The + by My devices adds another device of your own.",
        "- Put people in groups, like Friends or Colleagues, and share a thing with a whole group at once.",
        "",
        "**Sharing**",
        "- Share… on a note, a folder or a file. First choose what they may do: read, write or admin. Then pick a person or a group, or show them your code.",
        "- When someone shares with you, a note tells you and it waits in Shared with me. Accept to keep it, or Refuse, quietly or with a word back to them.",
        "- A colour you give a shared note travels with it, and each device can set its own strength.",
        "- From another device… on any + takes what someone shows you. The small mark on an icon says whether it is shared and whether everyone has the latest.",
        "",
        "**Pictures and files**",
        "- Photos are made smaller when you add them, so a note of fifty photos still travels light. Turn that off in Settings, Pictures and files. Other files are packed to save room.",
        "",
        "**Writing**",
        "- **Bold**, *italic* and __underline__: type the marks, or press Ctrl+B, Ctrl+I, Ctrl+U on a keyboard.",
        "- Everyone writing in a shared note has their own colour. Tap a round under the title to change one.",
        "",
        "**Private notes**",
        "- In any note, type the word privatespace, then //: and your password, all together with nothing between them, and press Enter. Then type the same password again: a new private space opens, on a screen of its own, as an empty folder.",
        "- To open a space again, type the word private, then //: and your password, all together, and press Enter. It only opens, it never makes anything.",
        "- Every different password is its own separate space. There is no limit to how many you make, and nothing anywhere records how many you have.",
        "- Because nothing records them, typing the word privatespace and //: with a password you have never used, or mistyping an old one, makes another space, which can sit over an earlier one and lose part of it. So write each password down, and open a space you already have with the word private and //:, never privatespace.",
        "- The private screen has its own colour and a lock beside Private, so you always know where you are. Make notes, folders and files with the + at the bottom. The eye by the password shows it while you hold it. Back closes the space.",
        "- To delete a space, open it and choose Delete this private space in its menu. It is gone for good, and its password opens nothing after.",
        "- Use a long phrase of several words as the password. Nobody can recover a forgotten one, not even with the 12 recovery words.",
        "- A space holds about 64 MB in all, enough for notes and about fifty photos. They show nowhere else, stay on this device only for now, cannot be shared or sent, and close when you leave Mininotes or after five minutes without use.",
        "- A code is never kept in an ordinary note: if one is left in a note, Mininotes takes it out, with the rest of its line, before the note is saved, sent or shared.",
        "- From this device… on the + adds a file into the space, where it is kept encrypted. The original stays where it was unless you choose to delete it, and the phone's file picker keeps its own list of files you opened recently.",
        "- Tip: you can keep a believable space under one password and the real one under another, and use the believable one now and then so it looks lived in.",
        "",
        "**Keeping it safe**",
        "- Settings, Security: lock Mininotes with your fingerprint or a password. You get 12 recovery words: write them down.",
        "- Menu, Backup: export a backup. Without the lock, it asks for a password for that backup.");
    static final String READ_ME_0_3_016=String.join("\n",
        "Mininotes keeps your notes on your devices. No account, nothing to sign up for. What you share is sealed from your device to theirs.",
        "",
        "**Home**",
        "- Tap + to make a note or a folder, or to add files from this device or another one.",
        "- Hold an icon for its menu. On a laptop, right-click, and the logo takes you Home.",
        "- Hold and drag an icon to move it: into a folder, out of one, or to another page. While you drag, the strip at the top lets you make it a favourite, put it on Temp, archive it, bin it or share it.",
        "- Swipe between pages. Pinch, or choose All pages in the menu, to see them all.",
        "- A note or a folder can wear a colour and an icon, from its menu. The colour's strength is its own, set by the slider under the colours.",
        "",
        "**Places**",
        "- Favourites: everything you star. The first ones sit in the dock at the bottom.",
        "- Recent: what you opened lately. Temp: a note to yourself, sent to your other devices and gone after the time you set.",
        "- Shared with me: what people share with you waits here. Archive and Bin: out of the way, or on the way out. Show or hide each place in the menu, On Home.",
        "",
        "**People and devices**",
        "- People and devices, in the menu or in Profile, holds the people you know and your own devices, each on its own page.",
        "- The + by People connects with someone: scan their code, paste their link, or Share my link to send yours in a message or a chat. The + by My devices adds another device of your own.",
        "- Put people in groups, like Friends or Colleagues, and share a thing with a whole group at once.",
        "",
        "**Sharing**",
        "- Share… on a note, a folder or a file. First choose what they may do: read, write or admin. Then pick a person or a group, or show them your code.",
        "- When someone shares with you, a note tells you and it waits in Shared with me. Accept to keep it, or Refuse, quietly or with a word back to them.",
        "- A colour you give a shared note travels with it, and each device can set its own strength.",
        "- From another device… on any + takes what someone shows you. The small mark on an icon says whether it is shared and whether everyone has the latest.",
        "",
        "**Pictures and files**",
        "- Photos are made smaller when you add them, so a note of fifty photos still travels light. Turn that off in Settings, Pictures and files. Other files are packed to save room.",
        "",
        "**Writing**",
        "- **Bold**, *italic* and __underline__: type the marks, or press Ctrl+B, Ctrl+I, Ctrl+U on a keyboard.",
        "- Everyone writing in a shared note has their own colour. Tap a round under the title to change one.",
        "",
        "**Private notes**",
        "- In any note, type the word privatespace, then //: and your password, all together with nothing between them, and press Enter. Then type the same password again: a new private space opens, on a screen of its own, as an empty folder.",
        "- To open a space again, type the word private, then //: and your password, all together, and press Enter. It only opens, it never makes anything.",
        "- Every different password is its own separate space. There is no limit to how many you make, and nothing anywhere records how many you have.",
        "- Because nothing records them, typing the word privatespace and //: with a password you have never used, or mistyping an old one, makes another space, which can sit over an earlier one and lose part of it. So write each password down, and open a space you already have with the word private and //:, never privatespace.",
        "- The private screen has its own colour and a lock beside Private, so you always know where you are. Make notes, folders and files with the + at the bottom. The eye by the password shows it while you hold it. Back closes the space.",
        "- To delete a space, open it and choose Delete this private space in its menu. It is gone for good, and its password opens nothing after.",
        "- Use a long phrase of several words as the password. Nobody can recover a forgotten one, not even with the 12 recovery words.",
        "- A space holds about 64 MB in all, enough for notes and about fifty photos. They show nowhere else, stay on this device only for now, cannot be shared or sent, and close when you leave Mininotes or after five minutes without use.",
        "- A code is never kept in an ordinary note: if one is left in a note, Mininotes takes it out, with the rest of its line, before the note is saved, sent or shared.",
        "- From this device… on the + adds a file into the space, where it is kept encrypted. The original stays where it was unless you choose to delete it, and the phone's file picker keeps its own list of files you opened recently.",
        "- Tip: you can keep a believable space under one password and the real one under another, and use the believable one now and then so it looks lived in.",
        "",
        "",
        "**Tips**",
        "- Recent, as cards: swipe up from the dock, or tap the handle just above it, to flip through what you opened lately. Tap a card to open it, swipe it away or press Back to close.",
        "- While you drag an icon, the strip at the top lets you drop it straight onto a favourite, Temp, the archive, the bin or share, with no menu.",
        "- Pinch Home, or choose All pages in the menu, to see every page at once.",
        "- Star a note or a folder and its first few go into the dock at the bottom.",
        "- A long press on an icon, or a right-click on the laptop, opens its menu: colour, icon, move, share and the rest. On the laptop the logo takes you Home, and you can drag the divider to resize or fold the side list.",
        "**Keeping it safe**",
        "- Settings, Security: lock Mininotes with your fingerprint or a password. You get 12 recovery words: write them down.",
        "- Menu, Backup: export a backup. Without the lock, it asks for a password for that backup.");
    /** 0.3.050: private and privatespace do the same, open the space that answers or make one (the owner, 2026-10-12). */
    static final String READ_ME_0_3_050=READ_ME_0_3_016
        .replace("- In any note, type the word privatespace, then //: and your password, all together with nothing between them, and press Enter. Then type the same password again: a new private space opens, on a screen of its own, as an empty folder.",
            "- In any note, type the word private (or privatespace), then //: and your password, all together with nothing between them, and press Enter. The space that password opens comes up on a screen of its own. With a password never used before, type it again and a new, empty space is made.")
        .replace("- To open a space again, type the word private, then //: and your password, all together, and press Enter. It only opens, it never makes anything.\n","")
        .replace("- Because nothing records them, typing the word privatespace and //: with a password you have never used, or mistyping an old one, makes another space, which can sit over an earlier one and lose part of it. So write each password down, and open a space you already have with the word private and //:, never privatespace.",
            "- Because nothing records them, a mistyped password asks to be typed again as a new space: if that happens when you meant an existing one, close the box and try again. A new space can sit over an earlier one and lose part of it, so write each password down.");
    /**
     * 0.4.008 (the owner, 2026-10-19: "Read me needs the emergency contact description; let's remove privatespace and only
     * mention private as a way to activate"; "the app is built to make the private notes invisible from a code observer but
     * we can't confirm it is 100% safe, keep inside non-critical elements"; decision 214): private alone, its limits said
     * plainly, the help request described, and what came since 0.3.050 in a few lines.
     */
    static final String READ_ME_0_4_008=READ_ME_0_3_050
        .replace("- In any note, type the word private (or privatespace), then //: and your password, all together with nothing between them, and press Enter.",
            "- In any note, type the word private, then //: and your password, all together with nothing between them, and press Enter.")
        .replace("- Tip: you can keep a believable space under one password and the real one under another, and use the believable one now and then so it looks lived in.",
            "- Tip: you can keep a believable space under one password and the real one under another, and use the believable one now and then so it looks lived in.\n"
            +"- Private spaces are built so that nobody reading the app's files or its code can see them, or tell how many there are. That cannot be confirmed to be 100% safe, so keep only things there that would not harm you if they were found.\n"
            +"\n"
            +"**Emergency contact**\n"
            +"- A help request sends your location, and the words you chose, to the people you chose, the moment a private note is opened. It is for when you may be in danger and someone might make you open Mininotes.\n"
            +"- To set one, open a private space, open one of its notes, type the word help, then //:, all together, and press Enter. The code disappears at once and a box asks who to tell and what to say. The note you typed it in is the one that sends it.\n"
            +"- Once set it is never shown again, anywhere: no menu says it, and the box always opens empty.\n"
            +"- To take away every help request of a space, type the word erase, then //:, in one of its notes. That code disappears at once too.\n"
            +"- Mininotes asks for the phone's location permission for this, and the system shows when it is used.")
        .replace("**Keeping it safe**",
            "**Files in a note**\n"
            +"- A PDF shows its first page on its card, a document its first lines. Copy, Send with another app, Save on my phone or Save on my computer are in a file's menu. On the phone, Choose several… ticks several at once.\n"
            +"- A file put in the bin leaves the note on all your devices. Put back brings it back everywhere.\n"
            +"\n"
            +"**The Agent**\n"
            +"- Ask it a question, or ask for something to be done: what is new, add milk to Grocery, share a note with someone. It runs on your device, sends nothing, and offers to take you to the right place.\n"
            +"\n"
            +"**Stamp on Minima**\n"
            +"- With an Integritas account, Stamp on Minima… in a file's or a note's menu records its fingerprint on the Minima blockchain with the date: proof it existed, unchanged, from that moment. Verify on Minima… checks it later. Your API key goes in My profile.\n"
            +"\n"
            +"**Keeping it safe**");
    /** 0.4.009: Photos, an album on Home (the owner, 2026-10-19: "would be nice to have a type of folder specific for photos"; decision 217). */
    static final String READ_ME_0_4_009=READ_ME_0_4_008
        .replace("**Files in a note**",
            "**Photos**\n"
            +"- Photos on Home is an album: every picture in it in a grid, opened large with the next and the previous a swipe or an arrow away. Add photos with its +, or take one. Any folder can be shown as an album from its menu.\n"
            +"\n"
            +"**Files in a note**");
    /**
     * The README the repository shows, as the note writes it (decision 221): help/README.md, the root README.md's copy,
     * through {@link ReadMe#text}. 0.4.009's, the last written by hand, only where that copy could not be read.
     */
    static final String READ_ME_SAYS=ReadMe.text()!=null?ReadMe.text():READ_ME_0_4_009;
    /** README as it is now in the language in use (decision 232): READ_ME_SAYS in English. */
    static String readMeSays(){String said=ReadMe.text(Say.language());return said!=null?said:READ_ME_SAYS;}
    /**
     * Every Read me an earlier build wrote by hand, word for word: one still saying exactly that is said again (see {@link
     * #readMeAgain}). The 0.3.008 one also as the guard leaves it once it was saved again (decision 114), its codes and their
     * lines gone. Those made from the README since 0.4.010 are known by their SHA-256 instead ({@link ReadMe#shipped}).
     */
    static final String[] READ_ME_BEFORE={READ_ME_0_2,READ_ME_0_3_008,PrivateCode.scrub(READ_ME_0_3_008),READ_ME_0_3_011,READ_ME_0_3_012,READ_ME_0_3_013,READ_ME_0_3_015,READ_ME_0_3_016,READ_ME_0_3_050,READ_ME_0_4_008,READ_ME_0_4_009};

    /** Whether a README's body is one a build wrote and nobody changed: by hand before 0.4.010, from the README since. */
    static boolean readMeUntouched(String body) {
        if(body==null)return false;
        if(body.equals(READ_ME_SAYS)||body.equals(readMeSays())||ReadMe.shipped(body))return true;
        for(String before:READ_ME_BEFORE)if(before.equals(body))return true;
        return false;
    }

    /**
     * README said again where it still says exactly what a build wrote, so a notebook that has one learns what came since
     * (decisions 111, 221), and an untouched Read me renamed README with it (the owner, 2026-10-19: "name it this way too,
     * README"; decision 221). One somebody changed is theirs, and is left as it is, under its name. Written as typing it would
     * be: the old words kept as a version, a revision more, and to whoever has it, as anything written here.
     *
     * @return whether one was said again
     */
    boolean readMeAgain(){return readMeAgain(false);}
    /**
     * @param anew the language was just changed here (Settings, Language): an untouched README is said in it, whichever
     *             language it was in. At a start it is said again only where it is English, or this device's language, and
     *             an older text: one of the owner's devices set to another language leaves it as that one wrote it, so two
     *             devices in two languages never write it back and forth (decision 232).
     */
    boolean readMeAgain(boolean anew) {
        // README wears an icon of its own, not a page's (the owner, 2026-10-19: "Read me needs a specific icon, not the
        // generic file one"; decision 214), where nobody gave it another, under either name.
        boolean dressed=false;
        for(String id:ids(getReadableDatabase(),"SELECT id FROM notes WHERE title IN (?,?) AND (icon IS NULL OR icon='')",READ_ME_TITLES))
            if(!onlyReads(id))try{setIcon(Branch.Kind.PAGE,id,READ_ME_ICON);dressed=true;}catch(RuntimeException notNow){/* as it was */}
        List<String> ids=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id","title","body"},"title IN (?,?) AND "+HERE,READ_ME_TITLES,null,null,null)) {
            while(c.moveToNext()) {
                String body=c.getString(2);
                if(READ_ME.equals(c.getString(1))&&readMeSays().equals(body))continue;// already said
                if(!readMeUntouched(body))continue;
                String in=ReadMe.language(body);
                if(anew||in==null||"en".equals(in)||in.equals(Say.language()))ids.add(c.getString(0));
            }
        }
        boolean said=false;
        for(String id:ids) {
            if(onlyReads(id))continue;
            Note n=get(id);if(n==null||!n.complete)continue;
            keepVersion(id,"");
            n.title=READ_ME;n.body=readMeSays();n.writers=null;n.revision=n.revision+1;n.updated=System.currentTimeMillis();
            save(n);said=true;
        }
        return said||dressed;
    }
    static final String READ_ME_ICON="book-open-text";

    /** What one thing owes, ready to be counted or shown by name. */
    List<Outbox.Wait> owed(Branch.Kind kind,String id) {
        List<Outbox.Wait> owed=new ArrayList<>();
        Map<String,Boolean> reads=new HashMap<>();
        // Not a copy this phone may only read. Every other holder refuses what a reader sends (Post.arrived
        // weighs the sender's standing), so counting it as owed only kept its mark waiting and the retries
        // going every quarter of an hour, for ever, for something nobody would ever take.
        List<Outbox.Page> pages=pagesUnder(kind,id);Map<String,Long> sent=sent();
        for(Outbox.Wait wait:Outbox.waiting(withOwnHolders(shares(),pages,sent),pages,sent))
            if(!reads.computeIfAbsent(wait.page,this::onlyReads))owed.add(wait);
        return owed;
    }

    /**
     * The rules, and beside them a rule on each note itself for every one of this owner's own devices that has had it: a
     * note one of my devices holds stays in step with it wherever either of them puts it (the owner, 2026-10-19: "we have to
     * make sure it stays in sync even if we move it out of a folder only on one device"; decision 211). A device of mine with
     * no bond with everything has a note through the folder it is in, and moved out of that folder on one device only, it
     * went to nobody from there: that device's writing and files stopped, while the other went on sending its own, each
     * answered as put with what was there, and the two never came together. Not for a device whose bond with everything
     * says what it may do already, nor one taken off the note or a folder above it, nor a device no longer paired as mine.
     *
     * @param sent what reached whom, as {@link #sent} reads it: a device has had a note where it has a row there
     */
    List<Sharing.Rule> withOwnHolders(List<Sharing.Rule> rules,java.util.Collection<Outbox.Page> pages,Map<String,Long> sent) {
        if(pages.isEmpty())return rules;
        List<Sharing.Rule> every=everyRule();
        Set<String> bonded=new HashSet<>();
        for(Sharing.Rule rule:every)if(rule.scope==Sharing.Scope.LIBRARY)bonded.add(rule.address);
        List<Contact> mine=new ArrayList<>();
        for(Contact one:addresses())if(one.mine&&one.paired()&&!bonded.contains(one.address))mine.add(one);
        if(mine.isEmpty())return rules;
        List<Sharing.Rule> all=new ArrayList<>(rules);
        for(Outbox.Page page:pages) {
            List<String> path=page.path();
            for(Contact one:mine) {
                if(!sent.containsKey(Outbox.mark(one.address,page.id)))continue;
                boolean off=false;
                // Nor one given less, or nothing, below a folder ("not here", decision 293): a rule on the note would undo it.
                for(Sharing.Rule rule:every)if((rule.level==Sharing.Level.GONE||rule.here)&&rule.address.equals(one.address)&&Sharing.covers(rule,path))off=true;
                if(!off)all.add(new Sharing.Rule(Sharing.Scope.PAGE,page.id,one.address,true));
            }
        }
        return all;
    }

    /** A note that came from somebody and that this phone was given to read, not to write in. */
    boolean onlyReads(String id) {
        Note note=get(id);
        return note!=null&&note.theirs&&myLevel(Sharing.Scope.PAGE,id)==Sharing.Level.READ;
    }

    private static int held(Map<String,Set<String>> owedIn,String id) {
        Set<String> pages=owedIn.get(id);
        return pages==null?0:pages.size();
    }

    /**
     * The colour one collection or page was given. Which colour, never a pixel value. A new decision, now (decision 108): it
     * travels with the thing, a note's in its parcel and a collection's in its carton, so its revision moves on with it and
     * it is owed to everybody who has it, as a rename is; and the later decision wins wherever it arrives.
     */
    void paint(Branch.Kind kind,String id,int colour) {
        decide(kind,id,kind==Branch.Kind.PAGE?"colour":"tint","colourDecided",colour);
    }

    /**
     * How strongly one note's or one folder's colour lands, or {@link Tint#USUAL} to wash it at the usual strength again (the
     * owner, 2026-10-06: "it should be specific to the elements selected"; decision 107). Since decision 108 it travels as
     * its colour does (the owner, 2026-10-06: "when sharing everything should travel, then on the other device it can be set
     * individually"): a new decision, now, owed to everybody who has the thing.
     */
    void tone(Branch.Kind kind,String id,int tone) {
        decide(kind,id,"tone","toneDecided",Tint.toned(tone)?tone:Tint.USUAL);
    }

    /**
     * One half of a thing's look decided here, now: written with the time, and its revision moved on so it is owed to whoever
     * has it. Not where it is what it was: nothing is sent for nothing. And not the revision of a note this device only
     * reads: what a reader sends is refused, and a count ahead of its owner's would have the owner's next words taken for
     * older ones. Its look is still its own here, and stays, being decided later than the owner's.
     */
    private void decide(Branch.Kind kind,String id,String column,String decided,int value) {
        String table=table(kind);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            try(Cursor c=db.query(table,new String[]{column},"id=?",new String[]{id},null,null,null,"1")) {
                if(!c.moveToFirst()||c.getInt(0)==value){db.setTransactionSuccessful();return;}
            }
            boolean moves=kind!=Branch.Kind.PAGE||!onlyReads(id);
            db.execSQL("UPDATE "+table+" SET "+column+"=?,"+decided+"=?"+(moves?",revision=revision+1":"")+" WHERE id=?",
                new Object[]{value,System.currentTimeMillis(),id});
            if(shelf(kind))followLook(db,id,!"tone".equals(column),value);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * A note's or a folder's look as it travels (decision 108): {colour, strength, when the colour was decided, when the
     * strength was}; the times 0 where never.
     */
    long[] lookOf(Branch.Kind kind,String id) {
        boolean note=kind==Branch.Kind.PAGE;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{note?"colour":"tint","tone","colourDecided","toneDecided"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?new long[]{c.getInt(0),c.getInt(1),c.getLong(2),c.getLong(3)}:new long[]{Tint.NONE,Tint.USUAL,0L,0L};
        }
    }

    /**
     * A look that arrived, taken half by half where it was decided later than this device's (the owner, 2026-10-06: "when
     * sharing everything should travel, then on the other device it can be set individually"; decision 108): a colour or a
     * strength set here afterwards stays, an older one here is replaced. The time is taken with it, so it goes on as the
     * decision it was, and nothing is owed back: no revision moves. A half never decided anywhere says nothing.
     *
     * @return whether anything here changed
     */
    boolean decidedArrived(Branch.Kind kind,String id,int colour,long colourAt,int tone,long toneAt) {
        boolean note=kind==Branch.Kind.PAGE;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            long[] here=lookOf(kind,id);
            ContentValues v=new ContentValues();
            if(colourAt>here[2]&&(colour==Tint.NONE||Tint.known(colour))){v.put(note?"colour":"tint",colour);v.put("colourDecided",colourAt);}
            if(toneAt>here[3]){v.put("tone",Tint.toned(tone)?tone:Tint.USUAL);v.put("toneDecided",toneAt);}
            boolean changed=v.size()>0&&db.update(table(kind),v,"id=?",new String[]{id})>0;
            if(changed&&!note){if(v.containsKey("tint"))followLook(db,id,true,colour);if(v.containsKey("tone"))followLook(db,id,false,Tint.toned(tone)?tone:Tint.USUAL);}
            db.setTransactionSuccessful();
            return changed;
        } finally {db.endTransaction();}
    }

    /** The tone a thing has of its own now, or {@link Tint#USUAL}, for the menu that is about to offer to change it. */
    int toneOf(Branch.Kind kind,String id) {
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"tone"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&Tint.toned(c.getInt(0))?c.getInt(0):Tint.USUAL;
        }
    }

    /**
     * The rung one note is read at on this device, or {@link Reading#NONE} to read it at the device's own again.
     * Like its colour it is this device's business: nothing is owed to anybody because of it.
     */
    void size(String id,int rung) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();v.put("rung",Reading.stored(rung));
            db.update("notes",v,"id=?",new String[]{id});
            // Set for the whole note (Home's menu, where no tab is open; decision 349): every tab reads at it again.
            writeTabLooks(db,id,tabLooksOf(db,id).noteRung());
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * Whether one note shows its writing lines on this device. Like its colour and its size it is this device's business:
     * nothing is owed to anybody because of it.
     */
    void lined(String id,boolean on) {
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();v.put("lines",on?1:0);
            db.update("notes",v,"id=?",new String[]{id});
            // Set for the whole note (Home's menu, where no tab is open; decision 349): every tab shows it again.
            writeTabLooks(db,id,tabLooksOf(db,id).noteLines());
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** Every note shown without its writing lines on this device, by id: the rest are ruled. */
    Set<String> plain() {
        Set<String> ids=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id"},"lines=0",null,null,null,null)) {
            while(c.moveToNext())ids.add(c.getString(0));
        }
        return ids;
    }

    /** Whether one note shows its writing lines here now, for the menu about to offer to change it. */
    boolean linedOf(String id) {
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"lines"},"id=?",new String[]{id},null,null,null,"1")) {
            return !c.moveToFirst()||c.getInt(0)!=0;
        }
    }

    // ---- each tab's own lines and size (TabLooks; the owner, 2026-11-16; decision 349) --------------------------------------

    /** How each tab of one note is read here, where a tab has a look of its own. */
    TabLooks tabLooksOf(String note){return tabLooksOf(getReadableDatabase(),note);}
    private static TabLooks tabLooksOf(SQLiteDatabase db,String note) {
        Map<String,TabLooks.Look> rows=new java.util.LinkedHashMap<>();
        try(Cursor c=db.query("tab_looks",new String[]{"tab","lines","rung","numbers"},"note=?",new String[]{note==null?"":note},null,null,null)) {
            while(c.moveToNext())rows.put(c.getString(0),new TabLooks.Look(c.isNull(1)?null:c.getInt(1)!=0,c.isNull(2)?null:Reading.stored(c.getLong(2)),!c.isNull(3)&&c.getInt(3)!=0));
        }
        return TabLooks.from(rows);
    }

    /** One note's tabs' looks written down whole, in place of what was kept: what the open note has, after any change to it. */
    void tabLooks(String note,TabLooks looks) {
        if(note==null)return;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{writeTabLooks(db,note,looks);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    private static void writeTabLooks(SQLiteDatabase db,String note,TabLooks looks) {
        db.delete("tab_looks","note=?",new String[]{note});
        if(looks==null)return;
        for(Map.Entry<String,TabLooks.Look> one:looks.rows().entrySet()) {
            ContentValues v=new ContentValues();v.put("note",note);v.put("tab",one.getKey());
            v.put("lines",one.getValue().lines==null?null:one.getValue().lines?1:0);
            v.put("rung",one.getValue().rung);
            v.put("numbers",one.getValue().numbers==null?null:1);
            db.insertWithOnConflict("tab_looks",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    /** Whether one tab of a note shows its writing lines here: its own say, else the note's. */
    boolean linedOf(String note,String tab){return tabLooksOf(note).lines(tab,linedOf(note));}

    /** The rung one tab of a note is read at here: its own, else the note's; {@link Reading#NONE} for the device's. */
    int rungOf(String note,String tab){return tabLooksOf(note).rung(tab,rungOf(note));}

    /** One tab's writing lines on or off, from the open note's menu; the rest of the note as it was. */
    void lined(String note,String tab,boolean on){changeTabLooks(note,looks->looks.withLines(tab,on));}

    /** Whether one tab of a note shows its line numbers in the margin here (see {@link Numbering}). */
    boolean numberedOf(String note,String tab){return tabLooksOf(note).numbers(tab);}

    /** One tab's line numbers in the margin on or off, from the open note's menu; the rest of the note as it was. */
    void numbered(String note,String tab,boolean on){changeTabLooks(note,looks->looks.withNumbers(tab,on));}

    /** One tab's size ({@link Reading#NONE}: the device's), from the open note's menu; the rest of the note as it was. */
    void size(String note,String tab,int rung){changeTabLooks(note,looks->looks.withRung(tab,Reading.stored(rung)));}

    /** A tab added from the one that was open: it starts as that one looked (see {@link TabLooks#added}). */
    void tabAdded(String note,String from,String added){changeTabLooks(note,looks->looks.added(from,added));}

    /**
     * A note's tabs changed here from {@code was} to {@code now}: each look goes with its renamed tab, and a removed tab's goes
     * with it (see {@link TabLooks#carried}, {@link TabLooks#kept}).
     */
    void tabsChanged(String note,String was,String now){changeTabLooks(note,looks->looks.carried(TabFiles.carried(was,now)).kept(now));}

    private void changeTabLooks(String note,java.util.function.UnaryOperator<TabLooks> change) {
        if(note==null)return;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            TabLooks was=tabLooksOf(db,note),now=change.apply(was);
            if(!now.equals(was))writeTabLooks(db,note,now);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * What a note or folder sends when it opens, the ordinary one's kept here in the notebook (the owner, 2026-10-06:
     * "could we even make it that if one note is open, it sends a help request to a contact...fully secretly?"; decision
     * 113): whether it is on, the addresses it goes to, and the few words the owner wrote. This device's own, never sent,
     * so a forensic look at the phone's data can find it; a private thing keeps the same inside the vault instead.
     */
    static final class HelpWhenOpened {
        final boolean on; final java.util.List<String> to; final String words;
        HelpWhenOpened(boolean on,java.util.List<String> to,String words){this.on=on;this.to=to;this.words=words==null?"":words;}
    }

    /** Set, or cleared, whether a note or folder sends a help request when it opens, to whom, and with what words. */
    void helpWhenOpened(Branch.Kind kind,String id,boolean on,java.util.List<String> to,String words) {
        ContentValues v=new ContentValues();
        v.put("helpOnOpen",on?1:0);
        v.put("helpTo",on&&to!=null?String.join("\n",to):"");
        v.put("helpWords",on&&words!=null?words:"");
        getWritableDatabase().update(table(kind),v,"id=?",new String[]{id});
    }

    /** What a note or folder sends when it opens now, for the menu about to offer to change it, and for the opening itself. */
    HelpWhenOpened helpWhenOpenedOf(Branch.Kind kind,String id) {
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"helpOnOpen","helpTo","helpWords"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return new HelpWhenOpened(false,new java.util.ArrayList<>(),"");
            java.util.List<String> to=new java.util.ArrayList<>();
            for(String a:c.getString(1).split("\n"))if(!a.trim().isEmpty())to.add(a.trim());
            return new HelpWhenOpened(c.getInt(0)!=0,to,c.getString(2));
        }
    }

    /** One ordinary note or folder set to send a help request when it opens, for the owner's Profile to list (decision 115). */
    static final class HelpTrigger {
        final Branch.Kind kind; final String id; final String name;
        HelpTrigger(Branch.Kind kind,String id,String name){this.kind=kind;this.id=id;this.name=name==null||name.isEmpty()?"Untitled":name;}
    }

    /**
     * Every ordinary note and folder set to send a help request when it opens (the owner, 2026-10-06: the alarm "should be
     * set in profile"; decision 115): for the owner's Profile to list, add to and remove from, now that the switch lives
     * there and not in each thing's menu. This device's own, in the notebook, as decision 113 keeps it; a private thing's is
     * inside the vault and listed from inside the private space, so none of those is ever here.
     */
    List<HelpTrigger> helpTriggers() {
        List<HelpTrigger> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id","title","body"},"helpOnOpen=1 AND "+HERE,null,null,null,ORDER)) {
            while(c.moveToNext())out.add(new HelpTrigger(Branch.Kind.PAGE,c.getString(0),headingOf(c.getString(1),c.getString(2))));
        }
        try(Cursor c=getReadableDatabase().query("things",new String[]{"id","name"},"helpOnOpen=1 AND binned=0 AND archived=0 AND accepted=1",null,null,null,"name ASC")) {
            while(c.moveToNext())out.add(new HelpTrigger(Branch.Kind.COLLECTION,c.getString(0),c.getString(1)));
        }
        return out;
    }
    /** What a note is called: its title, else its first line, else Untitled (as Note.heading, for a bare cursor row). */
    private static String headingOf(String title,String body) {
        String head=title==null?"":title.trim();
        if(head.isEmpty()&&body!=null){int line=body.indexOf('\n');head=(line<0?body:body.substring(0,line)).trim();}
        return head.isEmpty()?"Untitled":head;
    }

    /** The rung one note has of its own now, for the menu that is about to offer to change it. */
    int rungOf(String id) {
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"rung"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?Reading.stored(c.getLong(0)):Reading.NONE;
        }
    }

    /** Every note that has a rung of its own, by id: the rest are read at the device's. */
    Map<String,Integer> rungs() {
        Map<String,Integer> own=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("notes",new String[]{"id","rung"},"rung>=0",null,null,null,null)) {
            while(c.moveToNext()){int rung=Reading.stored(c.getLong(1));if(Reading.known(rung))own.put(c.getString(0),rung);}
        }
        return own;
    }

    /** The colour a thing has now, for the menu that is about to offer to change it. */
    int colourOf(Branch.Kind kind,String id) {
        boolean note=kind==Branch.Kind.PAGE;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{note?"colour":"tint"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getInt(0):Tint.NONE;
        }
    }

    // ---- the icon and the picture a thing wears (docs/HOME.md, step 4) -------------------------------------------

    /*
     * Both are kept in the thing's own row - a note's in notes, a collection's in things - so they go wherever the row
     * goes, backups included (decision 30): the icon by its name in Lucide's set, the picture as Base64 text of its bytes,
     * empty for none. They travel with the thing: a note's in the path its parcel carries, so it goes the way a change
     * the note owes goes - its revision moves on, with the same words; a collection's in its carton, whose revision moves
     * on too, and its icon in every path through it.
     */

    /** Whether a kind of line is a thing that wears a look of its own: a note, or a collection. */
    private static boolean wears(Branch.Kind kind){return kind==Branch.Kind.PAGE||shelf(kind);}

    /** A picture as it is kept, or null for none - or for text that is not a picture that may be kept. */
    private static byte[] picture(String kept) {
        if(kept==null||kept.isEmpty())return null;
        try {
            byte[] bytes=android.util.Base64.decode(kept,android.util.Base64.NO_WRAP);
            return Thumb.takes(bytes)?bytes:null;
        } catch(IllegalArgumentException damaged){return null;}
    }

    /** A picture as it is written into a row: its bytes as Base64 text, or empty for none. */
    private static String kept(byte[] picture){return picture==null||picture.length==0?"":android.util.Base64.encodeToString(picture,android.util.Base64.NO_WRAP);}

    /** An icon's name as it may be kept from somewhere else: bounded as a parcel bounds it, empty for none. */
    private static String iconFrom(String said) {
        String name=said==null?"":said.trim();
        return name.length()>Parcel.ICON_MOST?"":name;
    }

    /** The icon a note or a collection wears, by name; empty for its default, and for anything else. */
    String iconOf(Branch.Kind kind,String id) {
        if(!wears(kind)||id==null)return "";
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"icon"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";
        }
    }

    /**
     * The icon a note or a collection is drawn with here: its own on this device where it has one, else the one everybody
     * sees ({@link #iconOf}, which is what travels).
     */
    String wornIcon(Branch.Kind kind,String id){String[] own=ownLook(kind,id);return own!=null?own[0]:iconOf(kind,id);}
    /** The picture a note or a collection is drawn with here, as {@link #wornIcon}. */
    byte[] wornImage(Branch.Kind kind,String id){String[] own=ownLook(kind,id);return own!=null?picture(own[1]):imageOf(kind,id);}

    /** This device's own look for a thing, {icon, picture as kept}, or null where it shows the one everybody sees. */
    String[] ownLook(Branch.Kind kind,String id) {
        if(!wears(kind)||id==null)return null;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"myicon","myimage"},"id=?",new String[]{id},null,null,null,"1")) {
            if(!c.moveToFirst())return null;
            String icon=c.isNull(0)?"":c.getString(0),image=c.isNull(1)?"":c.getString(1);
            return icon.isEmpty()&&image.isEmpty()?null:new String[]{icon,image};
        }
    }
    boolean hasOwnLook(Branch.Kind kind,String id){return ownLook(kind,id)!=null;}

    /**
     * An icon only this device shows on a thing (the owner, 2026-10-03: "for me" or "for everybody"), its own picture taken
     * off; null or empty for none, which shows the one everybody sees again. Nothing is sent and the thing's revision does
     * not move: it is this device's business, as its colour is. Allowed on a thing this device only reads.
     */
    void setOwnIcon(Branch.Kind kind,String id,String icon) {
        String name=icon==null?"":icon.trim();
        if(!name.isEmpty()&&!Icons.known(name))throw new IllegalArgumentException("There is no icon called that.");
        ownLook(kind,id,name,"");
    }
    /** A picture only this device shows on a thing, its own icon kept under it; null or nothing takes it off. */
    void setOwnImage(Branch.Kind kind,String id,byte[] thumb) {
        if(thumb!=null&&thumb.length>0&&!Thumb.takes(thumb))
            throw new IllegalArgumentException(Thumb.fits(thumb)?"That is not a picture Mininotes can show.":"That picture is too big to keep with it.");
        String[] was=ownLook(kind,id);
        ownLook(kind,id,was==null?"":was[0],kept(thumb));
    }
    /** The thing shown with the look everybody sees again, here. */
    void dropOwnLook(Branch.Kind kind,String id){ownLook(kind,id,"","");}
    private void ownLook(Branch.Kind kind,String id,String icon,String image) {
        if(!wears(kind))throw new IllegalArgumentException("Only a note or a folder wears an icon or a picture.");
        if(id==null||home(id))throw new IllegalArgumentException("Home has no icon of its own.");
        ContentValues v=new ContentValues();v.put("myicon",icon);v.put("myimage",image);
        if(getWritableDatabase().update(table(kind),v,"id=?",new String[]{id})==0)
            throw new IllegalStateException(kind==Branch.Kind.PAGE?"That note is not here any more.":"That folder is not here any more.");
    }

    /** The picture a note or a collection wears, as its bytes; null for none. */
    byte[] imageOf(Branch.Kind kind,String id) {
        if(!wears(kind)||id==null)return null;
        try(Cursor c=getReadableDatabase().query(table(kind),new String[]{"image"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?picture(c.getString(0)):null;
        }
    }

    /**
     * A note or a collection given an icon from the set, or its default again (null or empty). Choosing an icon, or the
     * default, takes its picture off as well: a thing wears one look at a time, and the one just chosen is the one to
     * see. One change, however much of it changed: a collection's revision moves on, so its carton goes to whoever has
     * it; a note's does, with the same words, so the note goes to whoever has it the way anything it owes does.
     *
     * @throws IllegalArgumentException for a name this build's set does not have, for anything but a note or a
     *         collection, and for a thing this device may only read
     */
    void setIcon(Branch.Kind kind,String id,String icon) {
        String name=icon==null?"":icon.trim();
        if(!name.isEmpty()&&!Icons.known(name))throw new IllegalArgumentException("There is no icon called that.");
        look(kind,id,name,"");
    }

    /**
     * A note or a collection given a picture, or its picture taken off (null, or nothing): the icon it had stays
     * underneath, and is worn again when the picture goes. Its revision moves on as for {@link #setIcon}.
     *
     * @param thumb a square thumbnail, as {@link Thumb} makes one: refused unless {@link Thumb#takes} it
     * @throws IllegalArgumentException for bytes too big to travel or that are not a picture, and as for setIcon
     */
    void setImage(Branch.Kind kind,String id,byte[] thumb) {
        if(thumb!=null&&thumb.length>0&&!Thumb.takes(thumb))
            throw new IllegalArgumentException(Thumb.fits(thumb)?"That is not a picture Mininotes can show.":"That picture is too big to keep with it.");
        look(kind,id,null,kept(thumb));
    }

    /** The look written, where it changes: null leaves that half as it is. */
    private void look(Branch.Kind kind,String id,String icon,String image) {
        if(!wears(kind))throw new IllegalArgumentException("Only a note or a folder wears an icon or a picture.");
        if(id==null||home(id))throw new IllegalArgumentException("Home has no icon of its own.");
        boolean note=kind==Branch.Kind.PAGE;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            String wasIcon,wasImage;boolean theirs;
            try(Cursor c=db.query(table(kind),new String[]{"icon","image","theirs"},"id=?",new String[]{id},null,null,null,"1")) {
                if(!c.moveToFirst())throw new IllegalStateException(note?"That note is not here any more.":"That folder is not here any more.");
                wasIcon=c.isNull(0)?"":c.getString(0);wasImage=c.isNull(1)?"":c.getString(1);theirs=c.getInt(2)==1;
            }
            String nowIcon=icon==null?wasIcon:icon, nowImage=image==null?wasImage:image;
            if(nowIcon.equals(wasIcon)&&nowImage.equals(wasImage)){db.setTransactionSuccessful();return;}
            // What a reader changes would never be taken anywhere: the owner's next word would put it back.
            if(theirs&&(note?onlyReads(id):myLevel(Sharing.Scope.THING,id)==Sharing.Level.READ))
                throw new IllegalArgumentException(note?"That note is read only here.":"That folder is read only here.");
            db.execSQL("UPDATE "+table(kind)+" SET icon=?,image=?,revision=revision+1 WHERE id=?",new Object[]{nowIcon,nowImage,id});
            if(!note)followIcon(db,id,wasIcon,nowIcon);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /**
     * Each note and collection among these lines given the icon and the picture it wears, so a screen draws them without
     * asking for each: a read or two for the lot, of those lines' rows that wear anything - never every picture in the
     * notebook for a screen that shows five. Every other line is left as it is.
     */
    void dress(List<Branch> lines) {
        if(lines==null||lines.isEmpty())return;
        timed(lines);toned(lines);unseen(lines);
        Set<String> notes=new HashSet<>(),things=new HashSet<>();
        for(Branch one:lines)if(one.kind==Branch.Kind.PAGE)notes.add(one.id);else if(shelf(one.kind))things.add(one.id);
        Map<String,String[]> worn=looks("notes",notes);worn.putAll(looks("things",things));
        if(worn.isEmpty())return;
        for(Branch one:lines) {
            String[] look=one.kind==Branch.Kind.PAGE||shelf(one.kind)?worn.get((one.kind==Branch.Kind.PAGE?"n:":"c:")+one.id):null;
            if(look==null)continue;
            one.icon=look[0];one.image=picture(look[1]);
        }
    }

    /**
     * How strongly each note's and each folder's colour lands (decision 107), for those with a tone of their own: one
     * read of each table for the lot, of the rows that have one, which are few. The rest are left at the usual.
     */
    private void toned(List<Branch> lines) {
        Map<String,Integer> own=new HashMap<>();
        for(String table:new String[]{"things","notes"})
            try(Cursor c=getReadableDatabase().query(table,new String[]{"id","tone"},"tone>=0",null,null,null,null)){while(c.moveToNext())own.put(c.getString(0),c.getInt(1));}
        for(Branch one:lines)if(one.kind==Branch.Kind.PAGE||shelf(one.kind)){Integer tone=own.get(one.id);one.tone=tone!=null&&Tint.toned(tone)?tone:Tint.USUAL;}
    }

    /**
     * The notes somebody else changed that have not been opened here since (the owner, 2026-10-14: "as we have the mention
     * new on elements in Temp, let's have the same everywhere a change hasn't been viewed, on notes when an update is
     * shared"), by id. Kept in this device's settings, as the files' "new" is kept on this device: never sent, nothing in a
     * note's row, so a save that writes the whole row cannot undo it.
     */
    private static final String UNSEEN="unseen";

    /** Changed here by somebody else, and not seen yet: it wears "new" until it is opened. */
    void unseen(String note) {
        if(note==null||note.isEmpty())return;
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=new HashSet<>(kept.getStringSet(UNSEEN,new HashSet<String>()));
            if(next.add(note))kept.edit().putStringSet(UNSEEN,next).apply();
        }
    }

    /** Opened, or open as it changed: no longer new, nor updated. */
    void seen(String note) {
        if(note==null)return;
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=new HashSet<>(kept.getStringSet(UNSEEN,new HashSet<String>()));
            if(next.remove(note))kept.edit().putStringSet(UNSEEN,next).apply();
            Set<String> mine=new HashSet<>(kept.getStringSet(UPDATED,new HashSet<String>()));
            if(mine.remove(note))kept.edit().putStringSet(UPDATED,mine).apply();
        }
    }

    /**
     * Changed on another of the owner's own devices and not opened here since (the owner, 2026-10-19: "we have to display
     * clearly the updated folder and note: when I push an update from the laptop, the updated notes on phones should present
     * it in their icon; maybe we need one more icon with the check mark to illustrate something freshly updated"; decision
     * 220). Kept beside "new", in this device's settings, and cleared as a note is opened.
     */
    private static final String UPDATED="updated";
    void updatedHere(String note) {
        if(note==null||note.isEmpty())return;
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        synchronized(ASKING) {
            Set<String> next=new HashSet<>(kept.getStringSet(UPDATED,new HashSet<String>()));
            if(next.add(note))kept.edit().putStringSet(UPDATED,next).apply();
        }
    }
    Set<String> updatedNotes(){return new HashSet<>(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(UPDATED,new HashSet<String>()));}

    /** The notes that wear "new", by id. */
    Set<String> unseenNotes() {
        return new HashSet<>(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(UNSEEN,new HashSet<String>()));
    }

    /**
     * Which lines are new: a note somebody else changed, not opened since, and every folder it is in, however deep; and every
     * folder a file that came and was not opened yet is in (the owner, 2026-10-14: "to guide the user it should be at the
     * folder level too").
     */
    private void unseen(List<Branch> lines) {
        // Updated on another of my own devices (decision 220): ✓ on the note and the folders it is in, where nothing says new.
        Set<String> mine=updatedNotes();
        if(!mine.isEmpty()) {
            Set<String> inside=new HashSet<>();for(String note:mine)inside.addAll(above(note));
            for(Branch one:lines)
                if(one.kind==Branch.Kind.PAGE&&mine.contains(one.id)||shelf(one.kind)&&inside.contains(one.id))one.updated=true;
        }
        Set<String> notes=unseenNotes();
        boolean any=false;
        for(Branch one:lines)if(shelf(one.kind)){any=true;break;}
        Set<String> folders=any?foldersWithNew(notes):new HashSet<>();
        if(notes.isEmpty()&&folders.isEmpty())return;
        for(Branch one:lines) {
            if(one.kind==Branch.Kind.PAGE&&notes.contains(one.id))one.fresh=true;
            else if(shelf(one.kind)&&folders.contains(one.id))one.fresh=true;
        }
    }

    /** The folders anything new is in, however deep: a note somebody else changed, a file that came, neither opened since. */
    private Set<String> foldersWithNew(Set<String> notes) {
        Set<String> folders=new HashSet<>();
        for(String note:notes)folders.addAll(above(note));
        Tree tree=null;
        for(String in:ids(getReadableDatabase(),"SELECT note FROM files WHERE fresh=1 AND gone=0 AND accepted=1 AND "+heldIs(Branch.Kind.COLLECTION))) {
            if(in==null||home(in))continue;
            if(tree==null)tree=tree();
            folders.add(in);folders.addAll(tree.above(in));
        }
        return folders;
    }

    /**
     * What is new here: files that came and notes somebody else changed, not opened since, files first, the newest first.
     * What the "new" at the top of Home lists, each a tap from being opened (the owner, 2026-10-14).
     */
    List<Branch> whatIsNew() {
        List<Branch> out=new ArrayList<>(filesWhere("fresh=1","added DESC",null));
        for(String id:unseenNotes()) {
            Note n=get(id);
            if(n==null||n.deleted||n.archived)continue;
            out.add(new Branch(Branch.Kind.PAGE,n.id,n.book,n.heading(),"",0,0,false,n.colour));
        }
        return out;
    }

    /**
     * Temp opened: what it shows is seen, notes and files alike, so none of it says "new" any more (the owner, 2026-10-29:
     * "the new tag should be removed as soon as I open the temp folder, not that we have to click the elements individually";
     * decision 286). A folder in Temp keeps saying it while something new is inside it, as a folder anywhere does.
     */
    void seenInTemp() {
        for(Branch one:temporaryShown(System.currentTimeMillis())) {
            if(one.kind==Branch.Kind.FILE)opened(one.id);
            else if(one.kind==Branch.Kind.PAGE)seen(one.id);
        }
    }

    /** Whether anything in Temp is new: what its tile says, as a folder with something new in it says. */
    boolean tempHasNew() {
        List<Branch> in=temporary(System.currentTimeMillis());
        unseen(in);
        for(Branch one:in)if(one.fresh)return true;
        return false;
    }

    /** Which lines are temporary (decision 71), so each wears its timer wherever it is drawn (decision 93). */
    private void timed(List<Branch> lines) {
        Set<String> all=new HashSet<>();
        for(String table:new String[]{"things","notes","files"})
            try(Cursor c=getReadableDatabase().query(table,new String[]{"id"},"until>0",null,null,null,null)){while(c.moveToNext())all.add(c.getString(0));}
        for(Branch one:lines)one.temporary=all.contains(one.id);
    }

    /** The look of those rows of one table that wear anything, keyed as the dock keys them: {icon, picture as kept}. */
    private Map<String,String[]> looks(String table,Set<String> ids) {
        Map<String,String[]> out=new HashMap<>();
        List<String> all=new ArrayList<>(ids);
        // A few hundred at a time: SQLite takes only so many values in one question.
        for(int from=0;from<all.size();from+=400) {
            List<String> some=all.subList(from,Math.min(all.size(),from+400));
            String marks=String.join(",",java.util.Collections.nCopies(some.size(),"?"));
            try(Cursor c=getReadableDatabase().rawQuery("SELECT id,icon,image,myicon,myimage FROM "+table+" WHERE id IN ("+marks+") AND (icon<>'' OR image<>'' OR myicon<>'' OR myimage<>'')",
                    some.toArray(new String[0]))) {
                while(c.moveToNext()) {
                    // A look of this device's own, where it has one, over the one everybody sees.
                    boolean mine=!c.getString(3).isEmpty()||!c.getString(4).isEmpty();
                    out.put(("notes".equals(table)?"n:":"c:")+c.getString(0),mine?new String[]{c.getString(3),c.getString(4)}
                        :new String[]{c.isNull(1)?"":c.getString(1),c.isNull(2)?"":c.getString(2)});
                }
            }
        }
        return out;
    }

    /**
     * The look a note arrived with, taken - or not. Its icon and picture ride in its path (see {@link Parcel.Sent#icon})
     * and are said whole every time, so they are taken from whatever arrived that is not behind what is here: a revision
     * past this device's, or - two devices having each changed the note to the same count - whichever look comes later in
     * one fixed order, which both devices then agree on. Not from what is behind: a copy that took the long way round would
     * put back a look somebody has since changed. The words are weighed on their own (see {@link Arriving}), so a look
     * changed on a device that was behind with the words is still taken where its count is ahead.
     *
     * @param before the note as it was before this arrived, or null where it was not here
     * @param copy   whether this device only reads it: then what the owner sends is the look, where the words were taken
     */
    /**
     * When a note is to be gone, as it arrived (Temp): taken as its look is, from what is not behind what is here. Said as
     * nothing by a build from before, which changes nothing.
     */
    private void untilArrived(String id,Note before,long revision,Parcel.Sent parcel,boolean copy,Arriving.Decision said) {
        if(parcel==null||parcel.until<0||get(id)==null)return;
        boolean take=before==null||copy?said.what!=Arriving.What.OLDER:revision>before.revision;
        if(!take||untilOf(Branch.Kind.PAGE,id)==parcel.until)return;
        ContentValues v=new ContentValues();v.put("until",parcel.until);
        getWritableDatabase().update("notes",v,"id=?",new String[]{id});
    }

    private void lookArrived(String id,Note before,long revision,Parcel.Sent parcel,boolean copy,Arriving.Decision said) {
        if(parcel==null||parcel.path==null||get(id)==null)return;
        String icon=iconFrom(parcel.icon), image=Thumb.takes(parcel.image)?kept(parcel.image):"";
        String wasIcon=before==null?"":iconOf(Branch.Kind.PAGE,id), wasImage=before==null?"":keptImage("notes",id);
        boolean take;
        if(before==null||copy)take=said.what!=Arriving.What.OLDER;
        else if(revision!=before.revision)take=revision>before.revision;
        else take=(icon+"\u0000"+image).compareTo(wasIcon+"\u0000"+wasImage)>0;
        if(!take||icon.equals(wasIcon)&&image.equals(wasImage))return;
        ContentValues v=new ContentValues();v.put("icon",icon);v.put("image",image);
        getWritableDatabase().update("notes",v,"id=?",new String[]{id});
    }

    /** A row's picture as it is kept, as text: empty for none. */
    private String keptImage(String table,String id) {
        try(Cursor c=getReadableDatabase().query(table,new String[]{"image"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";
        }
    }

    // ---- the archive and the bin ---------------------------------------------------------------------------

    /** The two places a thing can be put instead of being on the shelves. */
    static final String ARCHIVE="archive", BIN="bin", TOOLS="tools", TEMP="temp", RECENT="recent", OPEN="open";
    /** When Temp was last opened or given something here, for Recent (decision 229). */
    static final String TEMP_USED="tempUsed";
    /**
     * Whether a file let go on Temp on another of my devices is shown on Home as well as in Temp (the owner, 2026-10-04: "On
     * laptop, the Temp files are also shown on the desktop, where is the setting for that"; decision 98). Off unless switched
     * on. Kept as a string, as the PC keeps every setting, so both apps read it here.
     */
    static final String TEMP_ON_HOME="tempOnHome";
    /** Whether Read me stands on Home: yes unless switched off in Show on Home (decision 214). */
    boolean readMeOnHome(){return !"false".equals(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString(READ_ME_ON_HOME,"true"));}
    void setReadMeOnHome(boolean on){where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString(READ_ME_ON_HOME,String.valueOf(on)).apply();}
    static final String READ_ME_ON_HOME="show_readme";
    boolean tempOnHome(){return "true".equals(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString(TEMP_ON_HOME,"false"));}
    /** Switched, and so for those already here: each temporary file from my other devices shown in Temp or on Home moves. */
    void setTempOnHome(boolean on) {
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString(TEMP_ON_HOME,String.valueOf(on)).apply();
        List<String[]> mine=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,origin FROM files WHERE until>0 AND gone=0 AND theirs=1 AND shown=?",new String[]{on?TEMP:""})) {
            while(c.moveToNext())mine.add(new String[]{c.getString(0),c.getString(1)});
        }
        for(String[] one:mine)if(mineDevice(one[1],""))
            getWritableDatabase().execSQL("UPDATE files SET shown=? WHERE id=?",new Object[]{on?"":TEMP,one[0]});
    }

    /** Shared with me, the place (decision 94): its id, which a file's {@code shown} names when it shows there. */
    static final String SHARED="shared-with-me";
    /** Messages, the place (decision 145): brief messages with the people paired here. */
    static final String MESSAGES="messages";

    // ---- Temp, Recent, and what is on its way (docs/HOME.md, decisions 70 to 73) ----------------------------------------

    /**
     * A note or a collection made temporary: gone, for everybody who has it, at {@code until} (0: not temporary any more).
     * A note's revision moves on with it, so the time goes with the note to whoever has it. A collection is temporary with
     * every note in it, however deep, each of which carries its own time; the collection itself goes here when its time
     * comes.
     */
    void makeTemporary(Branch.Kind kind,String id,long until) {
        long when=Math.max(0L,until);
        // Put in Temp: Temp used, for Recent (decision 229). Taken off it is not a use of it.
        if(when>0)touch(Branch.Kind.TEMP,TEMP);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            if(kind==Branch.Kind.PAGE) {
                db.execSQL("UPDATE notes SET until=?,revision=revision+1 WHERE id=?",new Object[]{when,id});
            } else if(shelf(kind)) {
                List<String> all=tree().within(id);
                for(String one:all) {
                    db.execSQL("UPDATE things SET until=? WHERE id=?",new Object[]{when,one});
                    db.execSQL("UPDATE notes SET until=?,revision=revision+1 WHERE book=? AND deleted=0",new Object[]{when,one});
                }
            } else if(kind==Branch.Kind.FILE) {
                // A file's time is this device's: when it comes, the file is taken out as any is, and that goes to the others.
                db.execSQL("UPDATE files SET until=? WHERE id=?",new Object[]{when,id});
                // Not temporary any more: one shown only in Temp is on Home again (decision 98).
                if(when==0)db.execSQL("UPDATE files SET shown='' WHERE id=? AND shown=?",new Object[]{id,TEMP});
            } else throw new IllegalArgumentException("Only a note, a folder or a file can be made temporary.");
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** When a note or a collection is to be gone; 0 for never. */
    long untilOf(Branch.Kind kind,String id) {
        if(kind!=Branch.Kind.PAGE&&!shelf(kind)&&kind!=Branch.Kind.FILE)return 0L;
        try(Cursor c=getReadableDatabase().query(kind==Branch.Kind.FILE?"files":table(kind),new String[]{"until"},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):0L;
        }
    }

    /**
     * A note's time in Temp that never comes: it stays in Temp, and its words go instead, once Temp's time has passed since it was
     * last written (the owner, 2026-10-31: "In temps, we should have the possibility to put there a permanent note thats stays but
     * it content is delete, put it by default and make it in its menu that it can be turned off"; decision 307). It travels as any
     * time does, so all the owner's devices agree. A build before this one lists it in Temp and never takes it away.
     */
    static final long STAYS=Long.MAX_VALUE;
    static boolean stays(long until){return until==STAYS;}
    /**
     * A thing in Temp until somebody deletes it by hand, its words and all (the owner, 2026-11-02, in a thing's Temporary… box: "an
     * option 'until I delete it'"; decision 317). Never reached, so never taken, and not STAYS, so a note keeps its words. It travels
     * as any time does; a build before this one shows it as a time thousands of years away and never takes it either.
     */
    static final long KEEPS=Long.MAX_VALUE-1;
    static boolean keeps(long until){return until==KEEPS;}
    /** Kept once the notepad was made here, so it is never made again by itself, whatever was done with it after. */
    static final String NOTEPAD_MADE="notepadMade";

    /** Temp's time here ("Things stay"): minutes, a number on the phone and words on the PC, both read so. */
    long tempSpan() {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        try{return Math.max(1L,kept.getLong("tempMinutes",24*60))*60_000L;}
        catch(RuntimeException asWords){try{return Math.max(1L,Long.parseLong(kept.getString("tempMinutes","1440")))*60_000L;}catch(RuntimeException none){return 24*3_600_000L;}}
    }

    /** The notepad's id: the same on every device of one person, so theirs are one note, not one each. */
    static String notepadId(String person){return UUID.nameUUIDFromBytes(("mininotes notepad "+person).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();}

    /** Made in Temp, staying, the first time this build runs here, unless it came from another device first; never again by itself. */
    void notepadOnce(String person) {
        android.content.SharedPreferences kept=where.getSharedPreferences("settings",Context.MODE_PRIVATE);
        if(kept.getLong(NOTEPAD_MADE,0L)!=0L)return;
        kept.edit().putLong(NOTEPAD_MADE,System.currentTimeMillis()).apply();
        notepad(person,true);
    }

    /** Whether the notepad is here, in Temp and staying. */
    boolean notepadOn(String person) {
        Note here=get(notepadId(person));
        return here!=null&&!here.deleted&&stays(untilOf(Branch.Kind.PAGE,here.id));
    }

    /**
     * On: the notepad in Temp and staying, made where it is not here (back from the bin where it is there). Off: an ordinary Temp
     * note, gone in Temp's time, as anything in Temp is.
     */
    void notepad(String person,boolean on) {
        String id=notepadId(person);Note here=get(id);
        if(!on){if(here!=null&&!here.deleted&&stays(untilOf(Branch.Kind.PAGE,id)))makeTemporary(Branch.Kind.PAGE,id,System.currentTimeMillis()+tempSpan());return;}
        if(here==null) {
            // Never written in yet: not the note last written, which a start opens (latest), until somebody writes in it.
            Note pad=new Note();pad.id=id;pad.book=Things.HOME;pad.title=Say.t("Notepad");pad.revision=1;pad.updated=0L;
            save(pad);
        } else if(here.deleted)restore(Branch.Kind.PAGE,id);
        makeTemporary(Branch.Kind.PAGE,id,STAYS);
    }

    /** "Gone in 3 days", and the like: how long a temporary thing has, said as a person would. */
    static String goneIn(long until,long now) {
        // In the language in use, as each app shows it whole or inside a sentence of its own (decision 256).
        if(stays(until))return Say.t("Stays in Temp");
        if(keeps(until))return Say.t("Stays until you delete it");
        long left=until-now;
        if(left<=60_000L)return Say.t("Gone in a moment");
        long minutes=left/60_000L,hours=left/3_600_000L,days=left/86_400_000L;
        if(days>=2)return Say.t("Gone in {0} days",days);
        if(hours>=2)return Say.t("Gone in {0} hours",hours);
        if(minutes>=90)return Say.t("Gone in an hour");
        return minutes<=1?Say.t("Gone in 1 minute"):Say.t("Gone in {0} minutes",minutes);
    }

    /** Everything temporary that is still here, soonest gone first, each saying how long it has. */
    List<Branch> temporary(long now) {
        List<Branch> out=new ArrayList<>();
        // Nothing inside something put away, or waiting to be accepted (decision 109): what is in it is not to be seen.
        Tree tree=tree();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,parent,tint,until FROM things WHERE until>0 AND "+LIVE+" ORDER BY until ASC",null)) {
            while(c.moveToNext()){if(!tree.live(tree.above(c.getString(0))))continue;
                out.add(new Branch(Branch.Kind.COLLECTION,c.getString(0),c.getString(2),c.getString(1),goneIn(c.getLong(4),now),0,0,true,c.getInt(3)));}
        }
        try(Cursor c=getReadableDatabase().query("notes",ROW,"until>0 AND "+HERE,null,null,null,"until ASC")) {
            while(c.moveToNext()) {
                Note page=read(c,false);
                if(!tree.live(tree.aboveIn(page.book)))continue;
                out.add(new Branch(Branch.Kind.PAGE,page.id,page.book,page.heading(),goneIn(untilOf(Branch.Kind.PAGE,page.id),now),0,0,false,page.colour));
            }
        }
        out.addAll(filesWhere("until>0 AND away=0","until ASC",file->goneIn(file[0],now)));
        return out;
    }

    /**
     * Lines listed somewhere else than where they are - Temp, Recent - each as the collection it really is in draws it, with
     * its mark and whatever else that knows. A line not found there is left as it was.
     */
    List<Branch> asDrawn(List<Branch> lines) {
        Map<String,List<Branch>> byParent=new java.util.LinkedHashMap<>();
        for(Branch one:lines)byParent.computeIfAbsent(one.parent==null||home(one.parent)||Sharing.EVERYTHING.equals(one.parent)?Things.HOME:one.parent,any->new ArrayList<>()).add(one);
        Map<String,Branch> found=new HashMap<>();
        for(Map.Entry<String,List<Branch>> group:byParent.entrySet()) {
            Level there=home(group.getKey())?inside(Branch.Kind.LIBRARY,Sharing.EVERYTHING):inside(Branch.Kind.COLLECTION,group.getKey());
            for(Branch one:there.holds)found.put(one.kind+":"+one.id,one);
        }
        List<Branch> out=new ArrayList<>();
        for(Branch one:lines) {
            Branch drawn=found.get((one.kind==Branch.Kind.BOOK?Branch.Kind.COLLECTION:one.kind)+":"+one.id);
            if(drawn==null)drawn=found.get(Branch.Kind.BOOK+":"+one.id);
            // As it is drawn where it is: its words there are what its face counts (a collection's mini-grid).
            out.add(drawn==null?one:drawn);
        }
        return out;
    }

    /** As many as Temp lists, so its count never promises what is not in it, nothing inside what waits included (decision 109). */
    /**
     * What Temp's card shows: what is temporary, less what is inside a folder that is in Temp itself, temporary with it (decision
     * 152) and shown inside it. Listed at Temp's top too, a note made in such a folder looked made there (the owner, 2026-10-28:
     * "When I create a folder in temp and added a note to it, the note was created in the root temp folder"; decision 272).
     * {@link #temporary} stays whole: sending and the end of Temp's time go by every temporary thing.
     */
    List<Branch> temporaryShown(long now) {
        List<Branch> all=temporary(now),out=new ArrayList<>();
        Set<String> folders=new HashSet<>();
        for(Branch one:all)if(one.kind==Branch.Kind.COLLECTION)folders.add(one.id);
        for(Branch one:all)if(one.parent==null||!folders.contains(one.parent))out.add(one);
        return out;
    }
    int temporaryCount() {
        // Less a note that stays in Temp, the notepad (decision 307): always there, so counting it said nothing, a 1 over a Temp
        // with nothing else in it, open or not (the owner, 2026-11-04: "a 1 on top of the temp folder but nothing in it ... it even
        // stay after the folder has been open"; decision 326). Listed in Temp still; only what comes and goes is counted.
        int n=0;
        for(Branch one:temporaryShown(System.currentTimeMillis()))if(one.kind!=Branch.Kind.PAGE||!stays(untilOf(Branch.Kind.PAGE,one.id)))n++;
        return n;
    }

    /**
     * What is temporary and whose time has come, gone for good here, as the bin's Delete for good takes it. Every device
     * that has it does the same at the same time, so it is gone for everybody without anything being sent.
     *
     * @return how many things went
     */
    int expire(long now) {
        // A note that stays in Temp is never taken: its words go, a version kept first, once Temp's time has passed since it was last
        // written (decision 307). Every device does it at the same time, as with the rest, so nothing is sent.
        List<String> emptied=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM notes WHERE until=? AND deleted=0 AND body<>'' AND updated<=?",
            new String[]{String.valueOf(STAYS),String.valueOf(now-tempSpan())})){while(c.moveToNext())emptied.add(c.getString(0));}
        for(String id:emptied)try{keepVersion(id,"");Note n=get(id);if(n==null)continue;n.body="";n.updated=now;save(n);}catch(RuntimeException notNow){/* next time */}
        List<String[]> due=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM notes WHERE until>0 AND until<=?",new String[]{String.valueOf(now)})) {
            while(c.moveToNext())due.add(new String[]{Branch.Kind.PAGE.name(),c.getString(0)});
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM things WHERE until>0 AND until<=?",new String[]{String.valueOf(now)})) {
            while(c.moveToNext())due.add(new String[]{Branch.Kind.COLLECTION.name(),c.getString(0)});
        }
        int gone=0;
        for(String[] one:due)try{erase(Branch.Kind.valueOf(one[0]),one[1]);gone++;}catch(RuntimeException alreadyGone){/* went with what held it */}
        // A file whose time has come is taken out as any is (drop), which says so to whoever it went to.
        List<String> files=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM files WHERE until>0 AND until<=?",new String[]{String.valueOf(now)})) {
            while(c.moveToNext())files.add(c.getString(0));
        }
        for(String id:files){drop(id);gone++;}
        return gone;
    }

    /** A note or a collection opened here, now: what Recent lists. Never sent. */
    void touch(Branch.Kind kind,String id) {
        // Temp, a place with no row: when it was opened or something put in it, kept on this device (decision 229).
        if(kind==Branch.Kind.TEMP){where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putLong(TEMP_USED,System.currentTimeMillis()).apply();return;}
        if((kind!=Branch.Kind.PAGE&&!shelf(kind))||id==null||home(id))return;
        // Opened, so what somebody else changed in it has been seen.
        if(kind==Branch.Kind.PAGE)seen(id);
        ContentValues v=new ContentValues();v.put("touched",System.currentTimeMillis());
        getWritableDatabase().update(table(kind),v,"id=?",new String[]{id});
    }

    /**
     * A note or a folder taken out of Recent (the owner, 2026-10-11: "the option to take the element out of Recent"; decision
     * 154): kept on this device with when, so it is back once it is opened or written in again after that.
     */
    void outOfRecent(String id) {
        if(id==null||id.isEmpty())return;
        Map<String,Long> out=outOfRecent();out.put(id,System.currentTimeMillis());
        StringBuilder kept=new StringBuilder();long old=System.currentTimeMillis()-90L*86_400_000L;
        for(Map.Entry<String,Long> one:out.entrySet())if(one.getValue()>old)kept.append(one.getKey()).append('\t').append(one.getValue()).append('\n');
        where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("recentOut",kept.toString()).apply();
    }
    private Map<String,Long> outOfRecent() {
        Map<String,Long> out=new HashMap<>();
        for(String line:where.getSharedPreferences("settings",Context.MODE_PRIVATE).getString("recentOut","").split("\n")) {
            String[] part=line.split("\t");
            if(part.length==2)try{out.put(part[0],Long.parseLong(part[1]));}catch(NumberFormatException damaged){/* left out */}
        }
        return out;
    }

    /** What was opened or written in since {@code since}, the latest first: notes and collections, at most fifty. */
    List<Branch> recent(long since) {
        List<Object[]> found=new ArrayList<>();
        Map<String,Long> taken=outOfRecent();
        Tree tree=tree();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,parent,tint,touched FROM things WHERE touched>=? AND "+LIVE+" ORDER BY touched DESC LIMIT 50",
                new String[]{String.valueOf(since)})) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                // Inside something waiting to be accepted, or put away, it is not to be seen (decision 109).
                if(!tree.live(up))continue;
                if(taken.getOrDefault(c.getString(0),0L)>=c.getLong(4))continue;
                found.add(new Object[]{c.getLong(4),new Branch(Branch.Kind.COLLECTION,c.getString(0),c.getString(2),c.getString(1),
                    up.isEmpty()?Say.t("folder on Home"):Say.t("folder in {0}",tree.names(up)),0,0,true,c.getInt(3))});
            }
        }
        // Its row and when it was last opened: the row alone has no "touched", which sorted every note by its writing only.
        String[] withTouched=java.util.Arrays.copyOf(ROW,ROW.length+1);withTouched[ROW.length]="touched";
        try(Cursor c=getReadableDatabase().query("notes",withTouched,"MAX(touched,updated)>=CAST(? AS INTEGER) AND "+HERE,new String[]{String.valueOf(since)},null,null,"MAX(touched,updated) DESC","50")) {
            while(c.moveToNext()) {
                Note page=read(c,false);
                // A note that arrived in a folder still waiting to be accepted is new, and still not to be seen (decision 109).
                if(!tree.live(tree.aboveIn(page.book)))continue;
                long at=Math.max(page.updated,whole(c,"touched",0));
                if(taken.getOrDefault(page.id,0L)>=at)continue;
                found.add(new Object[]{at,new Branch(Branch.Kind.PAGE,page.id,page.book,page.heading(),
                    noteIn(page.book),0,0,false,page.colour)});
            }
        }
        // And Temp, where it was used lately (the owner, 2026-10-21: "let's make sure Temp folder is listed in recent when used";
        // decision 229): opened, or something put in it. Taken out of Recent as anything is, and back once used again.
        long tempAt=where.getSharedPreferences("settings",Context.MODE_PRIVATE).getLong(TEMP_USED,0L);
        if(tempAt>=since&&taken.getOrDefault(TEMP,0L)<tempAt) {
            int n=temporaryCount();
            found.add(new Object[]{tempAt,new Branch(Branch.Kind.TEMP,TEMP,Sharing.EVERYTHING,"Temp",n<=0?"":n==1?Say.t("1 thing"):Say.t("{0} things",n),0,0,true)});
        }
        found.sort((one,other)->Long.compare((Long)other[0],(Long)one[0]));
        List<Branch> out=new ArrayList<>();
        for(Object[] one:found){if(out.size()>=50)break;out.add((Branch)one[1]);}
        return out;
    }

    int recentCount(long since){return recent(since).size();}

    /**
     * What a code accepted here is bringing, as it stands on Home until it comes (the owner, 2026-10-03: "the asset should
     * already be added as waiting on Home"): one line for each accepting that named what it brings.
     */
    List<Branch> waitingOnHome() {
        List<Branch> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("accepting",new String[]{"address","name","what","kind"},"scope<>? AND what<>'' AND tries<60",
                new String[]{Linking.SCOPE},null,null,"at ASC")) {
            while(c.moveToNext()) {
                String who=c.getString(1);
                Branch line=new Branch(Branch.Kind.WAITING,"waiting:"+c.getString(0),Sharing.EVERYTHING,c.getString(2),
                    "Waiting for "+(who==null||who.isEmpty()?"them":who)+" to send it",0,0,"collection".equals(c.getString(3)));
                out.add(line);
            }
        }
        return out;
    }

    /** What an accepting is bringing, said: its name and whether it is a note or a collection, for its place on Home. */
    void acceptingWhat(String address,String what,String kind) {
        ContentValues v=new ContentValues();v.put("what",what==null?"":what.trim());v.put("kind",kind==null?"":kind);
        getWritableDatabase().update("accepting",v,"address=?",new String[]{address});
    }

    /** What an accepted code brings, read from its offer ("the note …", "the collection …"), kept for its place on Home. */
    void acceptingOffer(String address,String offer) {
        String said=offer==null?"":offer.trim();
        if(said.startsWith("the note "))acceptingWhat(address,said.substring(9),"note");
        else if(said.startsWith("the collection "))acceptingWhat(address,said.substring(15),"collection");
        // Said as a folder by a later build, should one ever send it so (decision 94).
        else if(said.startsWith("the folder "))acceptingWhat(address,said.substring(11),"collection");
    }

    /** No longer waited for: the line on Home goes, and nothing more is asked of them. */
    void stopWaiting(String address){getWritableDatabase().delete("accepting","address=?",new String[]{address});}

    /** Where a thing's row is: a note's in its own table, every collection's among the things. */
    private static String table(Branch.Kind kind){return kind==Branch.Kind.PAGE?"notes":"things";}

    /** Puts one thing away, or takes it out again. What it holds goes with it, still inside it. */
    void putAway(Branch.Kind kind,String id,boolean bin,boolean away) {
        if(kind==Branch.Kind.FILE) {
            ContentValues v=new ContentValues();v.put("away",away?(bin?2:1):0);getWritableDatabase().update("files",v,"id=?",new String[]{id});
            // Its note's list goes out again: in the bin, it is taken out of the note everywhere; put back, it is there again.
            String note=parentOf("files","note",id);java.util.function.Consumer<String> out=filesOut;
            // A file of a folder kept outside: into the bin, or back, on the mirrors card too, so the owner's other devices
            // keep theirs in step (the owner, 2026-12-22, answer a). Only by a device that may change it.
            if(away==bin&&mirroredFile(getReadableDatabase(),id)&&mayChangeFile(id))mirrorBin(MirrorCard.FILE,id,bin);
            if(out!=null&&note!=null&&!home(note))out.accept(note);
            return;
        }
        ContentValues v=new ContentValues();v.put(bin?(kind==Branch.Kind.PAGE?"deleted":"binned"):"archived",away?1:0);
        getWritableDatabase().update(table(kind),v,"id=?",new String[]{id});
    }

    /**
     * Back on the shelves. Whatever holds it comes back too, however far up, because a page put back into a
     * collection that is itself in the bin would be back nowhere.
     */
    void restore(Branch.Kind kind,String id) {
        if(kind==Branch.Kind.FILE){putAway(kind,id,false,false);return;}
        List<String> up=above(id);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            ContentValues v=new ContentValues();v.put(kind==Branch.Kind.PAGE?"deleted":"binned",0);v.put("archived",0);
            db.update(table(kind),v,"id=?",new String[]{id});
            ContentValues shelf=new ContentValues();shelf.put("binned",0);shelf.put("archived",0);
            for(String one:up)db.update("things",shelf,"id=?",new String[]{one});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private String parentOf(String table,String column,String id) {
        try(Cursor c=getReadableDatabase().query(table,new String[]{column},"id=?",new String[]{id},null,null,null,"1")) {
            return c.moveToFirst()?c.getString(0):null;
        }
    }

    /** Gone for good: the thing, everything inside it, and every sharing rule that pointed at any of it. */
    void erase(Branch.Kind kind,String id) {
        // A file is taken out as any is, which says so to whoever it went to.
        if(kind==Branch.Kind.FILE){drop(id);return;}
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{burn(db,kind,id);db.setTransactionSuccessful();}finally{db.endTransaction();}
        sweep();
    }

    private void burn(SQLiteDatabase db,Branch.Kind kind,String id){burn(db,kind,id,new HashSet<>());}

    private void burn(SQLiteDatabase db,Branch.Kind kind,String id,Set<String> gone) {
        if(!gone.add(id))return;
        boolean note=kind==Branch.Kind.PAGE;
        // Everything inside a collection, however deep: the collections it holds, then its notes.
        if(!note) {
            for(String inner:childrenOf("things","parent",id))burn(db,Branch.Kind.COLLECTION,inner,gone);
            for(String page:childrenOf("notes","book",id))burn(db,Branch.Kind.PAGE,page,gone);
        }
        // What a thing holds goes with it: the rows first, and the bytes when the writing has been committed.
        db.delete("files","note=?",new String[]{id});
        // And whatever was still waiting for somebody to say they had it: there is nothing left to have.
        db.delete("handed","page=?",new String[]{id});
        db.delete(table(kind),"id=?",new String[]{id});
        String scope=scopeIs(note?Sharing.Scope.PAGE:Sharing.Scope.THING);
        db.delete("shares",scope+" AND target=?",new String[]{id});
        db.delete("standing",scope+" AND target=?",new String[]{id});
    }

    private List<String> childrenOf(String table,String column,String id) {
        List<String> held=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query(table,new String[]{"id"},column+"=?",new String[]{id},null,null,null)) {
            while(c.moveToNext())held.add(c.getString(0));
        }
        return held;
    }

    /** Everything in the bin, gone for good, and how many things that was. */
    int emptyBin() {
        List<Branch> waiting=heldIn(true);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{for(Branch thing:waiting)if(thing.kind!=Branch.Kind.FILE)burn(db,thing.kind,thing.id);db.setTransactionSuccessful();}
        finally{db.endTransaction();}
        for(Branch thing:waiting)if(thing.kind==Branch.Kind.FILE)drop(thing.id);
        sweep();
        return waiting.size();
    }

    /**
     * What is in the archive, or what is in the bin: collections first, those on Home and then each level in, then
     * pages, each saying what it is and where it came from. Only the thing itself is listed — what it holds travels
     * inside it.
     */
    List<Branch> heldIn(boolean bin) {
        List<Branch> away=new ArrayList<>();
        Tree tree=tree();
        List<Object[]> shelves=new ArrayList<>();
        String collections="SELECT t.id,t.name,t.parent,(SELECT COUNT(*) FROM things i WHERE i.parent=t.id),"
            +"(SELECT COUNT(*) FROM notes n WHERE n.book=t.id),t.tint FROM things t WHERE t."+(bin?"binned":"archived")+"=1"
            +" ORDER BY t.ordinal ASC, t.updated DESC";
        try(Cursor c=getReadableDatabase().rawQuery(collections,null)) {
            while(c.moveToNext()) {
                List<String> up=tree.above(c.getString(0));
                shelves.add(new Object[]{up.size(),new Branch(Branch.Kind.COLLECTION,c.getString(0),up.isEmpty()?"":c.getString(2),
                    c.getString(1),(up.isEmpty()?Say.t("folder"):Say.t("folder in {0}",tree.names(up)))+" · "+Things.holds(c.getInt(3),c.getInt(4)),
                    0,0,false,c.getInt(5))});
            }
        }
        shelves.sort((one,other)->Integer.compare((Integer)one[0],(Integer)other[0]));
        for(Object[] one:shelves)away.add((Branch)one[1]);
        try(Cursor c=getReadableDatabase().query("notes",ROW,(bin?"deleted":"archived")+"=1",null,null,null,ORDER)) {
            while(c.moveToNext()) {
                Note page=read(c,false);
                away.add(new Branch(Branch.Kind.PAGE,page.id,page.book,page.heading(),
                    noteIn(page.book),0,0,false,page.colour));
            }
        }
        away.addAll(filesWhere("away="+(bin?2:1),"added DESC",null));
        // And a note's own files put there: said with the note they came out of, and put back into it (decision 193).
        try(Cursor c=getReadableDatabase().query("files",FILE_ROW,"away=? AND gone=0 AND "+heldIs(Branch.Kind.PAGE),
                new String[]{String.valueOf(bin?2:1)},null,null,"added DESC")) {
            while(c.moveToNext()){Held file=held(c);Note in=get(file.note);
                away.add(fileLine(file,file.note,in==null?Say.t("file"):Say.t("file from “{0}”",in.heading())));}
        }
        return away;
    }

    /** How many things are waiting in the archive, or in the bin. */
    int awayCount(boolean bin) {
        int count=0;
        for(String ask:new String[]{"SELECT COUNT(*) FROM things WHERE "+(bin?"binned":"archived")+"=1",
                "SELECT COUNT(*) FROM notes WHERE "+(bin?"deleted":"archived")+"=1","SELECT COUNT(*) FROM files WHERE away="+(bin?2:1)})
            try(Cursor c=getReadableDatabase().rawQuery(ask,null)) {
                if(c.moveToFirst())count+=c.getInt(0);
            }
        return count;
    }

    // ---- moving things between shelves --------------------------------------------------------------------

    // Something you just moved arrives at the top of where it landed, which is where you are looking for it.
    /** A note into any collection, or onto Home. */
    void movePage(String page,String book) {
        long now=System.currentTimeMillis();
        // Another grid, so no cell there yet: it takes the first free one (see Layout).
        ContentValues v=new ContentValues();v.put("book",home(book)?Things.HOME:book);v.put("updated",now);v.put("place",-now);v.put("cell",Layout.NONE);
        getWritableDatabase().update("notes",v,"id=?",new String[]{page});
    }

    /** The page of Home a row's cell is on, or {@link Layout#NO_PAGE}. */
    private int pageOf(String table,String id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT page FROM "+table+" WHERE id=?",new String[]{id})){return c.moveToFirst()?c.getInt(0):Layout.NO_PAGE;}
    }

    /** The cell a row was put in, or {@link Layout#NONE}. */
    private int cellOf(String table,String id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT cell FROM "+table+" WHERE id=?",new String[]{id})){return c.moveToFirst()?c.getInt(0):Layout.NONE;}
    }

    /**
     * A collection onto Home, or into any collection that is not itself or inside it (docs/HOME.md, decision 14).
     *
     * @throws IllegalArgumentException where it cannot go there, which is said in words the person can be shown
     */
    void moveBook(String book,String collection) {
        String into=home(collection)?Things.HOME:collection;
        Tree tree=tree();
        boolean holds=Things.HOME.equals(into)||tree.rows.containsKey(into);
        if(!Things.mayGoInto(tree.parents,book,into,holds))
            throw new IllegalArgumentException(holds?"A folder cannot go inside itself, or inside anything it holds."
                :"Only a folder can hold a folder.");
        long now=System.currentTimeMillis();
        ContentValues v=new ContentValues();v.put("parent",into);v.put("updated",now);v.put("ordinal",-now);v.put("cell",Layout.NONE);
        getWritableDatabase().update("things",v,"id=?",new String[]{book});
    }

    /**
     * The order of one level, written as the reader left it. Places are rewritten for the whole level at
     * once, in one transaction, so a list is never half reordered; `updated` is untouched, because putting
     * a page somewhere is not writing on it. Collections and notes are ordered each among their own kind.
     */
    void order(Branch.Kind kind,List<String> ids) {
        boolean note=kind==Branch.Kind.PAGE;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try {
            for(int at=0;at<ids.size();at++) {
                ContentValues v=new ContentValues();v.put(note?"place":"ordinal",at);
                db.update(table(kind),v,"id=?",new String[]{ids.get(at)});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    // ---- the addresses you share with ---------------------------------------------------------------------

    /** An address you share with, under the name you gave it. */
    static final class Contact {
        final String address,name; final boolean mine;
        /** What Maxima knows this device as, once its node has been told about it; empty until then. */
        final String contact;
        /** The keys to seal for it and to check it by, as they arrived in its pairing line; empty until paired. */
        final byte[] agreement,signing;
        /**
         * For a device of yours: whose it is, by their id (see {@link Persons}), and when its name - which is then
         * what your own devices call it, not your name - was decided. Empty and 0 for anybody else's.
         */
        final String person; final long named;
        Contact(String address,String name,boolean mine){this(address,name,mine,"",new byte[0],new byte[0]);}
        Contact(String address,String name,boolean mine,String contact,byte[] agreement,byte[] signing) {
            this(address,name,mine,contact,agreement,signing,"",0);
        }
        Contact(String address,String name,boolean mine,String contact,byte[] agreement,byte[] signing,String person,long named) {
            this(address,name,mine,contact,agreement,signing,person,named,"");
        }
        Contact(String address,String name,boolean mine,String contact,byte[] agreement,byte[] signing,String person,long named,String via) {
            this(address,name,mine,contact,agreement,signing,person,named,via,"",0);
        }
        Contact(String address,String name,boolean mine,String contact,byte[] agreement,byte[] signing,String person,long named,String via,
                String parlons,long parlonsDecided) {
            this(address,name,mine,contact,agreement,signing,person,named,via,parlons,parlonsDecided,"","",false,false,0);
        }
        Contact(String address,String name,boolean mine,String contact,byte[] agreement,byte[] signing,String person,long named,String via,
                String parlons,long parlonsDecided,String sharedName,String picked,boolean showPicked,boolean pickedHere,long pickedAt) {
            this.address=address;this.name=name;this.mine=mine;this.contact=contact;
            this.agreement=agreement;this.signing=signing;this.person=person==null?"":person;this.named=named;
            this.via=via==null?"":via;this.parlons=parlons==null?"":parlons;this.parlonsDecided=parlonsDecided;
            this.sharedName=sharedName==null?"":sharedName;this.picked=picked==null?"":picked;
            this.showPicked=showPicked;this.pickedHere=pickedHere;this.pickedAt=pickedAt;
        }
        /** Their Parlons! address, empty where none is set, and when that was decided (see {@link Parlons}, decision 101). */
        final String parlons; final long parlonsDecided;
        /**
         * The name they share, and the name we pick for them (decision 124). {@code showPicked} is which one is shown.
         * {@code pickedHere} keeps the name we pick on this device only. {@code pickedAt} is when that was decided.
         * Empty and off for a device that has only the name it arrived with, which is then what {@link #name} shows.
         */
        final String sharedName,picked; final boolean showPicked,pickedHere; final long pickedAt;
        /** The name they share: the one kept for that, or the name the row shows where none has been set apart yet. */
        String shared(){return sharedName==null||sharedName.isEmpty()?name:sharedName;}
        /** How it came to be known here: empty for a code scanned or a device connected, {@link Linking#VIA} for a list. */
        final String via;
        /** Whether this device can be sealed for: an address alone is somewhere to send nothing. */
        boolean paired(){return agreement.length>0&&signing.length>0;}
        /** Whether it is here only because a list of people for something shared named it: see {@link Linking}. */
        boolean listed(){return Linking.VIA.equals(via);}
    }

    /** Saved once, then picked: an address is long, and retyping one is how pages reach the wrong person. */
    /**
     * Every device this one can reach.
     *
     * <p>A row with no address in it is not one of them. One got written before the address was checked,
     * and it showed in the list as a second device with the same name as the first - two identical names,
     * one of which can never be sent to and gives no sign of it until a send fails. They are left in the
     * table rather than deleted, because a row nobody asked to remove is not one to remove quietly, and
     * they are simply not a device you can pick.
     */
    /**
     * A word that moves whenever anything in the notebook is written: which connection, and how many rows it has changed
     * since it opened (SQLite's total_changes). One connection writes and reads here, the PC's and the phone's alike (the
     * phone's without WAL), so nothing written escapes it. What an upkeep round works out from the whole notebook is kept
     * while it stands (decision 261). A write that changes nothing does not move it; one rolled back still does.
     */
    String changes() {
        SQLiteDatabase db=getReadableDatabase();
        try(Cursor c=db.rawQuery("SELECT total_changes()",null)) {
            return System.identityHashCode(db)+":"+(c.moveToFirst()?c.getLong(0):-1);
        }
    }

    List<Contact> addresses() {
        List<Contact> known=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("addresses",null,"TRIM(address)<>''",null,null,null,"added ASC")) {
            while(c.moveToNext())known.add(readContact(c));
        }
        return known;
    }

    /** One saved address, or null. */
    Contact address(String address) {
        try(Cursor c=getReadableDatabase().query("addresses",null,"address=?",new String[]{address},null,null,null,"1")) {
            return c.moveToFirst()?readContact(c):null;
        }
    }

    private static Contact readContact(Cursor c) {
        return new Contact(c.getString(c.getColumnIndexOrThrow("address")),
            c.getString(c.getColumnIndexOrThrow("name")),c.getInt(c.getColumnIndexOrThrow("mine"))==1,
            c.getString(c.getColumnIndexOrThrow("contact")),
            unwritten(c.getString(c.getColumnIndexOrThrow("agreement"))),
            unwritten(c.getString(c.getColumnIndexOrThrow("signing"))),
            c.getString(c.getColumnIndexOrThrow("person")),c.getLong(c.getColumnIndexOrThrow("named")),
            c.getString(c.getColumnIndexOrThrow("via")),
            c.getString(c.getColumnIndexOrThrow("parlons")),c.getLong(c.getColumnIndexOrThrow("parlonsDecided")),
            said(c,"sharedName",""),said(c,"picked",""),whole(c,"showPicked",0)==1,whole(c,"pickedHere",0)==1,whole(c,"pickedAt",0));
    }

    private static byte[] unwritten(String kept) {
        if(kept==null||kept.isEmpty())return new byte[0];
        try{return android.util.Base64.decode(kept,android.util.Base64.NO_WRAP);}catch(RuntimeException e){return new byte[0];}
    }
    private static String written(byte[] raw) {
        return raw==null||raw.length==0?"":android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP);
    }

    /**
     * A key as the one form this table keeps them in.
     *
     * <p>The same key travels in two shapes: the long one Java hands out, and the thirty-three bytes a
     * pairing code carries. Stored as they arrive, two rows for one device hold two different strings, and
     * every test of "is this the same device?" says no — which is how a phone ended up filed twice, once
     * under an address nothing can be sent to. So whichever shape arrives, one shape is written down.
     */
    /** A key in the one form this table keeps them in, for a card that names a device by its signing key. */
    String keyOf(byte[] raw){return canonical(raw);}

    private static String canonical(byte[] raw) {
        if(raw==null||raw.length==0)return "";
        try{return written(Point.read(raw).getEncoded());}
        catch(Exception notAKey){return written(raw);}
    }

    /** The same, for something already written down. */
    private static String canonical(String kept) {
        return canonical(unwritten(kept));
    }

    /** The keys a device handed over when it was paired with. Its address and name are kept as they were. */
    void pairedWith(String address,String name,boolean mine,byte[] agreement,byte[] signing) {
        // Keys without an address to send them to is not a device, it is half of one. Refused here rather
        // than kept and found out later, when the only sign is a send that fails for no stated reason.
        if(address==null||address.trim().isEmpty())
            throw new IllegalArgumentException("That code carried no address to send to.");
        // This device itself: its own code scanned, or itself on a list of who has a note (decision 324).
        if(isMine(canonical(signing)))throw new IllegalArgumentException("That is this device's own code.");

        // A device is its keys, not its address.
        //
        // The address changes: a node that has not reached a relay yet gives out one thing and a node
        // that has gives out another, and a phone that moves house gives out a third. Keyed on the
        // address, scanning the same phone's code again made a second device with the same name beside
        // the first - and everything already pointing at the old one, every share rule and every record
        // of what got through, went on pointing at an address nothing answers. So the row is found by its
        // signing key, and what is found is moved rather than duplicated.
        String was=deviceKeyed(signing);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            // Every other row for this same device, not only the newest of them. Two rows with one key
            // is one device wearing two addresses, and the one that answers first decides what a note
            // arriving says it came from - which is how a note turned up from an address nothing can be
            // sent to, and how an acceptance went on waiting for an answer that had already arrived.
            for(String other:everyAddressOf(signing)) {
                if(other.equals(address)||other.equals(was))continue;
                db.execSQL("UPDATE OR REPLACE shares SET address=? WHERE address=?",new String[]{address,other});
                db.execSQL("UPDATE OR REPLACE sent SET address=? WHERE address=?",new String[]{address,other});
                db.execSQL("UPDATE OR REPLACE handed SET address=? WHERE address=?",new String[]{address,other});
                db.execSQL("UPDATE OR REPLACE refused SET address=? WHERE address=?",new String[]{address,other});
                db.execSQL("UPDATE OR REPLACE accepting SET address=? WHERE address=?",new String[]{address,other});
                movedFiles(db,other,address);
                db.delete("addresses","address=?",new String[]{other});
            }
            boolean moving=was!=null&&!was.equals(address);
            if(moving) {
                // Anything already sitting under the new address is a stub of the same device.
                db.delete("addresses","address=?",new String[]{address});
                // What points at it comes along: otherwise a re-scan silently unshares everything.
                db.execSQL("UPDATE OR REPLACE shares SET address=? WHERE address=?",new String[]{address,was});
                db.execSQL("UPDATE OR REPLACE sent SET address=? WHERE address=?",new String[]{address,was});
                db.execSQL("UPDATE OR REPLACE handed SET address=? WHERE address=?",new String[]{address,was});
                db.execSQL("UPDATE OR REPLACE refused SET address=? WHERE address=?",new String[]{address,was});
                // And whatever still waits for it to answer, or the waiting would be for an address nobody is at.
                db.execSQL("UPDATE OR REPLACE accepting SET address=? WHERE address=?",new String[]{address,was});
                movedFiles(db,was,address);
            }
            Contact already=was!=null?address(was):address(address);
            ContentValues v=new ContentValues();
            // A device of yours already named among your devices keeps that name: its code carries your name,
            // which is what other people see, not what your own devices call it.
            boolean ownName=already!=null&&already.mine&&already.named>0;
            String shared=already!=null&&!already.sharedName.isEmpty()?already.sharedName:(ownName?already.name:name);
            if(shared==null)shared="";
            v.put("address",address);
            v.put("name",already!=null&&already.showPicked&&!already.picked.isEmpty()?already.picked:ownName?already.name:name);
            v.put("sharedName",shared);
            v.put("picked",already==null?"":already.picked);
            v.put("showPicked",already!=null&&already.showPicked?1:0);
            v.put("pickedHere",already!=null&&already.pickedHere?1:0);
            v.put("pickedAt",already==null?0:already.pickedAt);
            v.put("named",ownName?already.named:0);v.put("person",already==null?"":already.person);
            // Whether this is a device of yours was said once, deliberately, and a re-scan is not the
            // moment to quietly change it back.
            v.put("mine",already!=null?(already.mine?1:0):(mine?1:0));
            v.put("added",System.currentTimeMillis());
            v.put("agreement",canonical(agreement));v.put("signing",canonical(signing));
            v.put("contact",already==null?"":already.contact);
            // Their Parlons! address stays theirs through a re-scan, as their name does (decision 101).
            v.put("parlons",already==null?"":already.parlons);v.put("parlonsDecided",already==null?0:already.parlonsDecided);
            if(db.insertWithOnConflict("addresses",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
                throw new IllegalStateException("Could not save that device");
            if(moving)db.delete("addresses","address=?",new String[]{was});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** What says which files came from a device, and which it has, follows it to where it is now. */
    private static void movedFiles(SQLiteDatabase db,String was,String now) {
        db.execSQL("UPDATE files SET origin=? WHERE origin=?",new String[]{now,was});
        db.execSQL("UPDATE incoming SET origin=? WHERE origin=?",new String[]{now,was});
        db.execSQL("UPDATE OR REPLACE listed SET origin=? WHERE origin=?",new String[]{now,was});
        db.execSQL("UPDATE OR REPLACE reached SET address=? WHERE address=?",new String[]{now,was});
        db.execSQL("UPDATE OR IGNORE transfers SET address=? WHERE address=?",new String[]{now,was});
    }

    /**
     * One row per device, wherever there is more than one.
     *
     * <p>Done when the app opens, because a duplicate is not something the owner did and not something
     * they should have to tidy. It arises on its own: an address is a snapshot, a device that moved was
     * filed again under the new one, and the two rows then carry the same keys. Whichever answered first
     * decided what an arriving note said it came from - and if that was the older, it said it came from an
     * address nothing can be sent to.
     *
     * <p>The newest row wins, and everything pointing at the others is carried to it.
     */
    void tidyDevices() {
        java.util.Map<String,List<String>> byKey=new java.util.LinkedHashMap<>();
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"signing","address"},
                "signing<>'' AND TRIM(address)<>''",null,null,null,"added ASC")) {
            while(c.moveToNext())
                byKey.computeIfAbsent(canonical(c.getString(0)),any->new ArrayList<>()).add(c.getString(1));
        }
        SQLiteDatabase db=getWritableDatabase();
        for(List<String> same:byKey.values()) {
            if(same.size()<2)continue;
            String keep=same.get(same.size()-1);
            db.beginTransaction();
            try {
                // And the survivor's keys are rewritten in the one form, so the next opening has nothing
                // left to do.
                ContentValues one=new ContentValues();
                try(Cursor c=getReadableDatabase().query("addresses",new String[]{"agreement","signing"},
                        "address=?",new String[]{keep},null,null,null,"1")) {
                    if(c.moveToFirst()) {
                        one.put("agreement",canonical(c.getString(0)));
                        one.put("signing",canonical(c.getString(1)));
                        db.update("addresses",one,"address=?",new String[]{keep});
                    }
                }
                // And the latest Parlons! address any of its rows had, which is the person's, not the row's (decision 101).
                Contact latest=null;
                for(String other:same){Contact row=address(other);if(row!=null&&(latest==null||row.parlonsDecided>latest.parlonsDecided))latest=row;}
                if(latest!=null&&latest.parlonsDecided>0) {
                    ContentValues parlons=new ContentValues();parlons.put("parlons",latest.parlons);parlons.put("parlonsDecided",latest.parlonsDecided);
                    db.update("addresses",parlons,"address=?",new String[]{keep});
                }
                // And the latest name we picked for it, which is the person's, not the row's (decision 124).
                Contact called=null;
                for(String other:same){Contact row=address(other);if(row!=null&&(called==null||row.pickedAt>called.pickedAt))called=row;}
                if(called!=null&&called.pickedAt>0) {
                    Contact kept=address(keep);
                    String shared=kept==null||kept.sharedName.isEmpty()?(kept==null?"":kept.name):kept.sharedName;
                    ContentValues pick=new ContentValues();
                    pick.put("picked",called.picked);pick.put("showPicked",called.showPicked?1:0);
                    pick.put("pickedHere",called.pickedHere?1:0);pick.put("pickedAt",called.pickedAt);
                    pick.put("name",Called.display(shared,called.picked,called.showPicked));
                    db.update("addresses",pick,"address=?",new String[]{keep});
                }
                for(String other:same) {
                    if(other.equals(keep))continue;
                    db.execSQL("UPDATE OR REPLACE shares SET address=? WHERE address=?",new String[]{keep,other});
                    db.execSQL("UPDATE OR REPLACE sent SET address=? WHERE address=?",new String[]{keep,other});
                    db.execSQL("UPDATE OR REPLACE handed SET address=? WHERE address=?",new String[]{keep,other});
                    db.execSQL("UPDATE OR REPLACE refused SET address=? WHERE address=?",new String[]{keep,other});
                    db.execSQL("UPDATE OR REPLACE accepting SET address=? WHERE address=?",new String[]{keep,other});
                    db.execSQL("UPDATE notes SET origin=? WHERE origin=?",new String[]{keep,other});
                    db.execSQL("UPDATE things SET origin=? WHERE origin=?",new String[]{keep,other});
                    movedFiles(db,other,keep);
                    db.delete("addresses","address=?",new String[]{other});
                }
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
        }
    }

    /**
     * A shelf filed under an old name, taken over under the new one.
     *
     * <p>Only where there is nothing under the new name yet: if both exist, the one already in use stays
     * and the other is left for {@link #tidyShelves} to clear away if it is empty.
     */
    private void adopt(String was,String now) {
        if(was.isEmpty()||now.isEmpty()||was.equals(now))return;
        if(there("things",was)&&!there("things",now)) {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues v=new ContentValues();v.put("id",now);
                db.update("things",v,"id=?",new String[]{was});
                // Whatever it held, collections and notes, is still in it.
                db.execSQL("UPDATE things SET parent=? WHERE parent=?",new String[]{now,was});
                db.execSQL("UPDATE notes SET book=? WHERE book=?",new String[]{now,was});
                db.execSQL("UPDATE OR REPLACE shares SET target=? WHERE target=?",new String[]{now,was});
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
        }
    }

    private boolean there(String table,String id) {
        try(Cursor c=getReadableDatabase().query(table,new String[]{"id"},"id=?",new String[]{id},
                null,null,null,"1")) {
            return c.moveToFirst();
        }
    }

    /**
     * Empty copies of a shelf somebody shares, cleared away.
     *
     * <p>They came from the same shelf arriving twice under two names, back when a shelf was named after
     * the address it came from. Only the empty ones go, and only where another shelf from the same device
     * has the same name: nothing that holds anything is ever removed by tidying.
     */
    /**
     * Anything already here that came from somebody, with that somebody written down as having it.
     *
     * <p>For things that arrived before the membership travelled with them. Without it, a collection
     * somebody shared with you lists them under "not shared with", which is the one thing they are not.
     */
    void tidyOrigins() {
        owned("things",Sharing.Scope.THING);
        owned("notes",Sharing.Scope.PAGE);
    }

    private void owned(String table,Sharing.Scope scope) {
        java.util.List<String[]> theirs=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT id,origin FROM "+table+" WHERE theirs=1 AND TRIM(origin)<>''",null)) {
            while(c.moveToNext())theirs.add(new String[]{c.getString(0),c.getString(1)});
        }
        for(String[] one:theirs) {
            boolean known=false;
            for(Sharing.Rule rule:membership(scope,one[0]))
                if(one[1].equals(rule.address))known=true;
            if(known||one[1].trim().isEmpty())continue;
            Contact who=address(one[1]);
            // Where it came from is where they were that day. A device's address moves, and one that is
            // nobody's any more is not somebody to write down as having a thing: this wrote them down
            // again at every opening, a share with nobody that nothing could be sealed for - so the pad
            // said "waiting to go" for ever and every Sync of everything ended in "somebody has not been
            // paired yet". The next thing to arrive from them says where they are now; see landed.
            if(who==null)continue;
            ContentValues v=new ContentValues();
            v.put("scope",scopeHere(scope,one[0]).name());v.put("target",one[0]);v.put("address",one[1]);
            v.put("level",Sharing.Level.ADMIN.said());v.put("mine",1);
            v.put("changed",1L);v.put("added",System.currentTimeMillis());
            v.put("who",who==null?"":canonical(who.signing));v.put("name",who==null?"":who.name);
            getWritableDatabase().insertWithOnConflict("shares",null,v,SQLiteDatabase.CONFLICT_IGNORE);
        }
    }

    /**
     * Rows that can never do anything, cleared away.
     *
     * <p>A share with no address to send to is not a share: nothing can be sealed for nobody, and the
     * attempt is reported as "somebody has not been paired yet" — which sends the reader looking for a
     * pairing problem that is not there. A device with no keys is the same thing from the other end.
     * Both were written by this app and neither is anybody's decision to keep.
     */
    void tidyBroken() {
        SQLiteDatabase db=getWritableDatabase();
        db.delete("shares","TRIM(address)=''",null);
        db.delete("addresses","TRIM(address)='' OR signing='' OR agreement=''",null);
        // And a line nobody decided - worked out from where something once came from - that points at an
        // address no device here is at any more. One somebody did decide is left: that they are not
        // paired yet is then the truth, and worth being told.
        db.delete("shares","changed<=1 AND address NOT IN (SELECT address FROM addresses)",null);
    }

    void tidyShelves() {
        SQLiteDatabase db=getWritableDatabase();
        // A shelf of ours that came back to us as somebody else's. It happens when you share something
        // with a phone that shares it on, or back: what arrives describes their shelf, and ours is where
        // the notes already are - so theirs stays empty beside it with the same name on it. Only the empty
        // ones go - nothing in them, no collection, no note, no file - and a note arriving for one would build
        // it again. Deepest first, a level a time: one emptied by the pass before goes in the next.
        for(int pass=0;pass<Things.DEEPEST;pass++)
            if(db.delete("things","theirs=1 AND "+HOLDS_NOTHING+" AND name IN (SELECT name FROM things WHERE theirs=0)",null)==0)break;
        // Copies of one shelf of theirs, told apart as the two kinds were: those on Home, and those inside another.
        clearEmpty(db,"SELECT id,name,origin,parent FROM things WHERE theirs=1");
    }

    /** A collection that holds nothing at all: no collection, no note, and no file. */
    private static final String HOLDS_NOTHING="id NOT IN (SELECT book FROM notes) AND id NOT IN (SELECT parent FROM things)"
        +" AND id NOT IN (SELECT note FROM files)";

    private void clearEmpty(SQLiteDatabase db,String list) {
        java.util.Map<String,List<String>> alike=new java.util.LinkedHashMap<>();
        try(Cursor c=db.rawQuery(list,null)) {
            while(c.moveToNext())
                alike.computeIfAbsent(c.getString(2)+"\u0000"+c.getString(1)+"\u0000"+home(c.getString(3)),any->new ArrayList<>())
                    .add(c.getString(0));
        }
        for(List<String> same:alike.values()) {
            if(same.size()<2)continue;
            for(String one:same) {
                boolean empty;
                try(Cursor c=db.rawQuery("SELECT COUNT(*) FROM things WHERE id=? AND "+HOLDS_NOTHING,new String[]{one})){empty=c.moveToFirst()&&c.getLong(0)>0;}
                if(!empty)continue;
                // Leave at least one, even if every copy is empty.
                if(same.size()-1<1)break;
                db.delete("things","id=?",new String[]{one});
                db.delete("shares","target=?",new String[]{one});
                same.remove(one);
                break;
            }
        }
    }

    /** Every address this one device is filed under, which should be one and sometimes is not. */
    private List<String> everyAddressOf(byte[] signing) {
        List<String> all=new ArrayList<>();
        String key=canonical(signing);
        if(key.isEmpty())return all;
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"address","signing"},
                "signing<>''",null,null,null,null)) {
            while(c.moveToNext())if(key.equals(canonical(c.getString(1))))all.add(c.getString(0));
        }
        return all;
    }

    /** One device by the key it signs with, whatever address it is filed under. */
    private Contact byKey(String key) {
        if(key==null||key.trim().isEmpty())return null;
        for(Contact one:addresses())if(key.equals(canonical(one.signing)))return one;
        return null;
    }

    /** The address a device is filed under now, found by the key it signs with, or null for a new one. */
    private String deviceKeyed(byte[] signing) {
        String key=canonical(signing);
        if(key.isEmpty())return null;
        // Compared in the one form, not as it happens to be written: rows put there by an older build
        // hold the long shape and a code read today carries the short one.
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"address","signing"},
                "signing<>''",null,null,null,"added ASC")) {
            while(c.moveToNext())if(key.equals(canonical(c.getString(1))))return c.getString(0);
        }
        return null;
    }

    /** What Maxima came to know this address as, so a message can be handed to it by name. */
    void knownAs(String address,String contact) {
        ContentValues v=new ContentValues();v.put("contact",contact);
        getWritableDatabase().update("addresses",v,"address=?",new String[]{address});
    }
    void addAddress(String address,String name,boolean mine) {
        if(address==null||address.trim().isEmpty())
            throw new IllegalArgumentException("That code carried no address to send to.");
        Contact already=address(address.trim());
        ContentValues v=new ContentValues();v.put("address",address);v.put("name",name);
        String shared=already!=null&&!already.sharedName.isEmpty()?already.sharedName:(name==null?"":name);
        v.put("sharedName",shared);
        if(already!=null) {
            v.put("picked",already.picked);v.put("showPicked",already.showPicked?1:0);
            v.put("pickedHere",already.pickedHere?1:0);v.put("pickedAt",already.pickedAt);
            if(already.showPicked&&!already.picked.isEmpty())v.put("name",already.picked);
        }
        v.put("mine",mine?1:0);v.put("added",System.currentTimeMillis());
        if(getWritableDatabase().insertWithOnConflict("addresses",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("Could not save the address");
    }
    void removeAddress(String address) {
        // A device forgotten here is not offered again with Link because another of mine still lists it (decision 277); paired
        // again by a code, it is offered as anything paired is (Post.notLinked).
        Contact them=address(address);
        if(them!=null&&them.signing!=null&&them.signing.length>0)forgotten(Persons.key(them.signing),true);
        getWritableDatabase().delete("addresses","address=?",new String[]{address});forgetWithoutAsking(address);
    }
    /** The keys of devices forgotten here, as {@link Persons#key} writes them: kept in this device's settings, never sent. */
    Set<String> forgotten(){return new HashSet<>(where.getSharedPreferences("settings",Context.MODE_PRIVATE).getStringSet(FORGOTTEN,new HashSet<String>()));}
    void forgotten(String key,boolean in) {
        if(key==null||key.isEmpty())return;
        synchronized(WITHOUT_ASKING) {
            Set<String> now=forgotten();
            if(in?now.add(key):now.remove(key))where.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putStringSet(FORGOTTEN,now).apply();
        }
    }
    private static final String FORGOTTEN="forgottenDevices";

    /**
     * Remove this person, its first half (decision 163: "off everything I shared with them, out of my people, and they are
     * told; with a question"): every thing given to them on its own that this device may change, taken off, as Take off
     * does each. What is given them through a group stays the group's. The things taken off, to be told about.
     */
    List<Sharing.Rule> offEverything(String address) {
        List<Sharing.Rule> off=new ArrayList<>();
        long now=System.currentTimeMillis();
        for(Sharing.Rule rule:shares())
            if(rule.address.equals(address)&&rule.level!=Sharing.Level.GONE&&!ownerOf(rule)&&mayChange(rule)){decide(rule,Sharing.Level.GONE,now);off.add(rule);}
        return off;
    }

    /**
     * Whether an address is another device of yours. It decides which way things travel — both ways with
     * your own devices, one way to anybody else — and it is the kind of thing you set once by looking at a
     * list, not by answering a question in the middle of adding something.
     */
    void setMine(String address,boolean mine) {
        ContentValues v=new ContentValues();v.put("mine",mine?1:0);
        // A device that is not yours is nobody's of yours: whose it is is known again from its next card.
        if(!mine)v.put("person","");
        // Only the address is changed. What each share lets this address do is its own setting, decided
        // where the sharing is decided: the same person may read one book of yours and work in another.
        getWritableDatabase().update("addresses",v,"address=?",new String[]{address});
    }

    /**
     * What a device of yours is called among your devices, and when that was decided - from its own hello when the
     * two bonded, or from a card (see {@link Persons}). The caller has decided it is yours: marked so here, or listed
     * as yours on a card from a device that is yours at both ends - which is the owner's word, even where the switch
     * here was never turned. Whether the decision is later than the one here is the caller's to weigh too.
     */
    boolean ownDeviceNamed(byte[] signing,String name,long decided) {
        if(name==null||name.trim().isEmpty())return false;
        String shared=name.trim();
        // Every row filed under its key, not only the first, so no row of it is left with the old name. True only
        // where something changed, so the same card twice says nothing new. The name they share moves. The name we
        // pick stays, and keeps being the one shown where that was chosen (decision 124).
        int changed=0;
        for(String address:everyAddressOf(signing)) {
            Contact row=address(address);
            String shown=Called.display(shared,row==null?"":row.picked,row!=null&&row.showPicked);
            ContentValues v=new ContentValues();v.put("sharedName",shared);v.put("named",decided);v.put("name",shown);
            changed+=getWritableDatabase().update("addresses",v,"address=? AND (name<>? OR sharedName<>? OR named<>?)",
                new String[]{address,shown,shared,Long.toString(decided)});
        }
        return changed>0;
    }

    /** Whose a device of yours is, by their id: every device of yours paired here, once this one's owner is known. */
    void ownDevicesAre(String person) {
        ContentValues v=new ContentValues();v.put("person",person==null?"":person);
        getWritableDatabase().update("addresses",v,"mine=1",null);
        ContentValues none=new ContentValues();none.put("person","");
        getWritableDatabase().update("addresses",none,"mine=0",null);
    }

    /**
     * Every device paired here, by its key in one form, and when its name was decided: 0 for a name nobody decided
     * among your devices, which any decision is later than. Not only the ones marked yours - a card from a device
     * that is yours at both ends names the devices it counts as yours, and those are yours by its word (see Persons).
     */
    java.util.Map<String,Long> devicesNamed() {
        java.util.Map<String,Long> named=new java.util.HashMap<>();
        for(Contact one:addresses())if(one.paired())named.put(Persons.key(one.signing),one.named);
        return named;
    }

    private static int shared(List<Sharing.Rule> rules,Sharing.Scope scope,String target) {
        int count=0;
        for(Sharing.Rule rule:rules)if(alike(rule.scope,scope)&&rule.target.equals(target))count++;
        return count;
    }

    /** Every sharing rule in the pad. Small enough to read whole, and the audience of a page is decided in memory. */
    List<Sharing.Rule> shares() {
        List<Sharing.Rule> rules=new ArrayList<>();
        // Somebody taken off keeps a row, at GONE, so that an older copy of the list cannot put them back.
        // A membership without that is a membership where removing somebody is undone by the next message.
        // And "not here" at GONE is read with the rules, since it is what sets aside a folder's rule (decision 293; see
        // Sharing.standingOn): what reaches whom is asked of these rules and of nothing else.
        try(Cursor c=getReadableDatabase().query("shares",null,"level>0 OR here=1",null,null,null,"added ASC")) {
            while(c.moveToNext()){Sharing.Rule one=rule(c);if(one!=null)rules.add(one);}
        }
        return rules;
    }

    /**
     * Every row, including the people who were taken off: what travels, and what merges. A collection's rows are
     * read whatever level they were written at (see {@link #scopeHere}).
     */
    List<Sharing.Rule> membership(Sharing.Scope scope,String target) {
        List<Sharing.Rule> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("shares",null,scopeIs(scope)+" AND target=?",
                new String[]{target},null,null,"added ASC")) {
            while(c.moveToNext()){Sharing.Rule one=rule(c);if(one!=null)all.add(one);}
        }
        return all;
    }

    /** One row as a rule, or null for a level a later build wrote that this one does not know: passed over, not thrown. */
    private static Sharing.Rule rule(Cursor c) {
        Sharing.Scope scope;
        try{scope=Sharing.Scope.valueOf(c.getString(c.getColumnIndexOrThrow("scope")));}catch(IllegalArgumentException unknown){return null;}
        return new Sharing.Rule(scope,
            c.getString(c.getColumnIndexOrThrow("target")),c.getString(c.getColumnIndexOrThrow("address")),
            Sharing.Level.of(c.getInt(c.getColumnIndexOrThrow("level"))),
            c.getLong(c.getColumnIndexOrThrow("changed")),
            c.getString(c.getColumnIndexOrThrow("who")),
            c.getInt(c.getColumnIndexOrThrow("here"))==1);
    }

    /**
     * One person's standing in one thing, written down with when it was decided.
     *
     * <p>Taking somebody off is a decision like any other, so it is written down as one rather than by
     * deleting the row: a list that forgets a removal is a list where the removal comes undone the next
     * time an older copy of it arrives.
     */
    void setLevel(Sharing.Scope scope,String target,String address,Sharing.Level level,String name) {
        setLevel(scope,target,address,level,name,System.currentTimeMillis());
    }

    /**
     * @param changed when it was decided, where that was somewhere else and some time ago
     * @param scope   the level it was asked at; written at whatever the thing's rows already say (see {@link #scopeHere})
     */
    void setLevel(Sharing.Scope scope,String target,String address,Sharing.Level level,String name,long changed) {
        setLevel(scope,target,address,level,name,changed,false);
    }

    /**
     * @param here "not here" (decision 293; see Sharing.Rule#here): for this device it stands in place of what a folder above
     *             or everything gives. Any other decision written over the row is a rule that only adds again.
     */
    void setLevel(Sharing.Scope scope,String target,String address,Sharing.Level level,String name,long changed,boolean here) {
        scope=scopeHere(scope,target);
        NoteStore.Contact who=address(address);
        ContentValues v=new ContentValues();
        v.put("scope",scope.name());v.put("target",target);v.put("address",address);
        v.put("level",level.said());v.put("mine",level.writes()?1:0);v.put("here",here&&scope!=Sharing.Scope.LIBRARY?1:0);
        v.put("changed",changed);v.put("added",System.currentTimeMillis());
        String before=sharedName(scope,target,address);
        // A device never paired here is known by the key its list gave: kept, or a later list naming the same key
        // would not find this row, and somebody taken off would be put back.
        v.put("who",who!=null&&who.signing.length>0?canonical(who.signing):sharedKey(scope,target,address));
        // Nobody named: the device's own name, or else the one this row already had from the list it came in.
        v.put("name",name!=null?name:who!=null&&who.name!=null&&!who.name.isBlank()?who.name:before);
        if(getWritableDatabase().insertWithOnConflict("shares",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("Could not save who this is shared with");
    }

    /** What one row of a list calls its device; empty where it says nothing. */
    private String sharedName(Sharing.Scope scope,String target,String address){return sharedColumn("name",scope,target,address);}
    /** The key one row of a list knows its device by; empty where it says nothing. */
    private String sharedKey(Sharing.Scope scope,String target,String address){return sharedColumn("who",scope,target,address);}
    private String sharedColumn(String column,Sharing.Scope scope,String target,String address) {
        try(Cursor c=getReadableDatabase().query("shares",new String[]{column},scopeIs(scope)+" AND target=? AND address=?",
                new String[]{target,address},null,null,null,"1")) {
            return c.moveToFirst()&&c.getString(0)!=null?c.getString(0):"";
        }
    }

    /**
     * A membership that arrived, folded into the one here.
     *
     * <p>Per person, the later decision stands. Not the later message: two admins out of touch with each
     * other both have a say, and the only thing they can agree on afterwards without asking anybody is
     * which of them decided last.
     *
     * @param names what the list calls each device, by key (or by address where it gave no key): the name is what
     *              lets a device never paired here be said by name rather than as "A device", so it is kept even
     *              where the decision beside it is not new
     * @return how many entries this phone did not already have as new or newer
     */
    int mergeMembership(Sharing.Scope scope,String target,List<Sharing.Rule> theirs,java.util.Map<String,String> names) {
        if(theirs==null||theirs.isEmpty())return 0;
        // Written at the level the thing's rows already say, whatever level the list came at: see scopeHere.
        scope=scopeHere(scope,target);
        java.util.Map<String,Sharing.Rule> mine=new java.util.HashMap<>();
        for(Sharing.Rule one:membership(scope,target))
            mine.put(one.key.isEmpty()?one.address:one.key,one);
        int changed=0;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(Sharing.Rule one:theirs) {
                String by=one.key.isEmpty()?one.address:one.key;
                Sharing.Rule here=mine.get(by);
                String said=names==null?null:names.get(by);
                // The name it had here, where the list says none: a row replaced loses everything it did not say.
                String name=said!=null&&!said.isBlank()?said:here==null?"":sharedName(scope,target,here.address);
                if(here!=null&&here.changed>=one.changed) {
                    if(said!=null&&!said.isBlank()&&sharedName(scope,target,here.address).isEmpty()) {
                        ContentValues v=new ContentValues();v.put("name",said);
                        db.update("shares",v,"scope=? AND target=? AND address=?",new String[]{scope.name(),target,here.address});
                    }
                    continue;
                }
                String where=here!=null&&one.address.trim().isEmpty()?here.address:one.address;
                // A device this one can seal for is filed where its contact is, whatever address the list last saw it
                // at: a row at another address is somebody nothing here can reach, and its round was drawn dashed.
                Contact known=one.key.isEmpty()?null:byKey(one.key);
                if(known!=null&&known.paired())where=known.address;
                if(where.trim().isEmpty())continue;
                ContentValues v=new ContentValues();
                v.put("scope",scope.name());v.put("target",target);
                v.put("address",where);
                v.put("level",one.level.said());v.put("mine",one.level.writes()?1:0);v.put("here",one.here?1:0);
                v.put("changed",one.changed);v.put("added",System.currentTimeMillis());
                v.put("who",one.key);v.put("name",name);
                db.insertWithOnConflict("shares",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                if(here!=null&&!here.address.equals(where))
                    db.delete("shares","scope=? AND target=? AND address=?",
                        new String[]{scope.name(),target,here.address});
                changed++;
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return changed;
    }

    /**
     * Which level a note is actually shared at — its own, the book's, or the collection's. See {@link #sharedAt(List)}.
     */
    Sharing.Scope sharedAt(String collection,String book,String page) {
        Sharing.Rule on=sharedAt(Sharing.path(collection,book,page));
        return on==null?null:on.scope;
    }

    /**
     * The nearest thing up a path that is shared by itself - the thing at its end, or the collection nearest it, and
     * so on up to Home - said as the first rule on it: its level and its id. Null where nothing on the path is.
     *
     * <p>The membership belongs to whichever of those carries the rule, because that is the thing people
     * were given. Sharing a collection and then listing its members note by note would be a different list
     * on every note in it.
     */
    Sharing.Rule sharedAt(List<String> path) {
        List<Sharing.Rule> rules=shares();
        for(int at=path.size()-1;at>=0;at--)
            for(Sharing.Rule rule:rules)
                if(rule.scope!=Sharing.Scope.LIBRARY&&rule.target.equals(path.get(at)))return rule;
        return null;
    }

    /**
     * The membership of one thing, as it travels: every device, by key, with when it was decided. With no "not here" on it
     * (decision 293): a list said to nobody in particular, a file's sleeve, is said as a build from before reads it.
     */
    List<Parcel.Member> travelling(Sharing.Scope scope,String target){return travelling(scope,target,null);}

    /**
     * The same, as it goes to one device: an entry that is "not here" is on it only where that device's build has said it reads
     * one ({@link Receipt#NOT_HERE}). To any other it is left off, so a build from before never takes it for a rule that only
     * adds; it stays among the devices that read it, and this one goes on keeping it.
     */
    List<Parcel.Member> travelling(Sharing.Scope scope,String target,String to) {
        List<Parcel.Member> going=new ArrayList<>();
        if(scope==null)return going;
        boolean reads=to!=null&&Post.readsNotHere(where,address(to));
        // Everybody on it, those left off included, so a device of mine left off is not put back by ownDevicesFor below.
        List<Parcel.Member> all=new ArrayList<>();
        for(Sharing.Rule rule:membership(scope,target)) {
            Contact who=address(rule.address);
            // By the name it has here, or else the one its list came with: a device this one never paired with
            // went on in the list with no name, and every device after this one had nothing to call it.
            String name=who!=null&&who.name!=null&&!who.name.isBlank()?who.name:memberName(rule.address);
            // And the key to seal for it, where this device has one and it is still on the thing: that is what lets
            // everybody on the list reach everybody else on it (see Linking). Nobody taken off is handed on.
            byte[] seal=who!=null&&who.paired()&&rule.level!=Sharing.Level.GONE?shortened(who.agreement):null;
            Parcel.Member one=new Parcel.Member(rule.key.isEmpty()&&who!=null?canonical(who.signing):rule.key,
                rule.address,name,rule.level.said(),rule.changed,seal,rule.here);
            all.add(one);
            if(!rule.here||reads)going.add(one);
        }
        // And this phone, which is a member of anything it shares and never appears in its own list: as the weakest
        // decision there is, at what it may do here - Admin only where it is whose the thing is. Every device said Admin
        // until 0.1.040, and a device nothing else was known about was an admin wherever its list went.
        Sharing.Level mine=owns(scope,target)?Sharing.Level.ADMIN:myLevel(scope,target);
        going.add(new Parcel.Member(mySigningKey,myAddress,myName,(mine==null?Sharing.Level.WRITE:mine).said(),1L,myAgreement));
        going.addAll(ownDevicesFor(all,mine==null?Sharing.Level.WRITE:mine));
        return going;
    }

    /**
     * This owner's other devices, which have the thing through the bond between them (Add my device) and so
     * have no row on the thing itself: on the list as this device is, at what it may do here, as the weakest decision.
     * Left off, nobody the thing was shared with ever heard of them - the owner, 2026-10-03: the grocery list went
     * between Parisa and the laptop that shared it, and never between Parisa and his phones, whose asking to link she
     * could only refuse, since no list of hers named them. Everybody on a thing is linked through it.
     */
    List<Parcel.Member> ownDevicesFor(List<Parcel.Member> already,Sharing.Level level) {
        List<Parcel.Member> more=new ArrayList<>();
        Set<String> bonded=new HashSet<>();
        for(Sharing.Rule rule:shares())if(rule.scope==Sharing.Scope.LIBRARY&&rule.level!=Sharing.Level.GONE)bonded.add(rule.address);
        Set<String> listed=new HashSet<>();
        for(Parcel.Member one:already){listed.add(one.address);if(!one.key.isEmpty())listed.add(one.key);}
        for(Contact one:addresses()) {
            if(!one.mine||!one.paired()||!bonded.contains(one.address))continue;
            String key=canonical(one.signing);
            if(listed.contains(one.address)||listed.contains(key))continue;
            more.add(new Parcel.Member(key,one.address,one.name,level.said(),1L,shortened(one.agreement)));
            listed.add(one.address);listed.add(key);
        }
        return more;
    }

    /** A key in the short form a list carries, whichever form it is kept in; null where it is not a key. */
    private static byte[] shortened(byte[] kept) {
        try{return Point.shorten(Point.read(kept));}catch(Exception notAKey){return null;}
    }

    /**
     * What this phone calls itself and signs with, so it can name itself in a membership.
     *
     * <p>Set once when the app starts. The notebook has no business fetching keys; it is told.
     */
    String mySigningKey="", myName="", myAddress="";
    /** And the key to seal for it, short, so the others on a list can reach it: see {@link Linking}. */
    byte[] myAgreement=new byte[0];

    /** Which level a list that arrived is the list of: a note's own where it says nothing, or says what is not known. */
    private static Sharing.Scope listScope(String said) {
        if(said!=null&&!said.isEmpty())
            try{return Sharing.Scope.valueOf(said);}catch(IllegalArgumentException unknown){/* a note's own */}
        return Sharing.Scope.PAGE;
    }

    /**
     * What a list that arrived is the list of, by this phone's own name for it; empty where it names nothing.
     *
     * <p>Under the shelf's name here, whoever sent it: see Parcel.shelfHere. A list for the owner's own book, sent
     * back by an admin who had added somebody, was filed under a name for a book that is not on this phone, and the
     * owner never heard about the person. A collection's list is the list of the sender's id for it, which every build
     * since lists travelled says; where it is not said, a 0.1 COLLECTION is the note's top collection and a BOOK its
     * second, as the sender named them. A THING that names nothing is the note's own.
     *
     * @param top    the sender's id for the top collection above the note, or empty
     * @param second the sender's id for the one inside that, or empty
     */
    private String listedThing(String from,String note,Sharing.Scope scope,String target,String top,String second) {
        if(!onShelf(scope))return target.isEmpty()?note:target;
        String theirs=!target.isEmpty()?target:scope==Sharing.Scope.COLLECTION?top:scope==Sharing.Scope.BOOK?second:"";
        if(theirs==null||theirs.isEmpty())return scope==Sharing.Scope.THING?note:"";
        return shelfId(from,theirs);
    }

    private String listedThing(String from,String note,Parcel.Sent parcel,Sharing.Scope scope) {
        String[] two=topTwo(parcel);
        return listedThing(from,note,scope,parcel.target,two[0],two[1]);
    }

    // ---- linked through what is shared: see Linking ------------------------------------------------------------

    /**
     * Whether the device a list came from may say who has the thing here: it is whose the thing is, or an admin of it
     * here - or, for a thing of this phone's own, an admin this phone made. Asked after the list is folded in, as
     * anything about a list is. Only such a list links anybody.
     */
    boolean listFromASay(String from,String note,Parcel.Sent parcel) {
        if(parcel==null||from==null)return false;
        Sharing.Scope scope=listScope(parcel.scope);
        String here=listedThing(from,note,parcel,scope);
        if(here.isEmpty())return false;
        String origin=cameFrom(kindFor(scope),here);
        if(!origin.isEmpty())return hasASay(from,scope,here,origin);
        // Another of the owner's own devices, about a thing of the owner's: the owner.
        if(isOwner(from,origin))return true;
        Contact who=address(from);
        String key=who==null?"":canonical(who.signing);
        for(Sharing.Rule rule:membership(scope,here))
            if((rule.address.equals(from)||!key.isEmpty()&&key.equals(rule.key))&&rule.level.shares())return true;
        return false;
    }

    /** The keys, as lists write them, of every device this one can seal for - paired, or linked through a list. */
    Set<String> linkedKeys() {
        Set<String> keys=new HashSet<>();
        for(Contact one:addresses())if(one.paired())keys.add(canonical(one.signing));
        return keys;
    }

    /**
     * A device a list of people named, written down as linked through it: its keys, its address and the name the list
     * gave it, as nobody's device of this owner's. Nothing is written where the same device is already here with its
     * keys - paired by a code, or linked before - so a list never changes what a pairing said.
     *
     * @param waiting whether nothing is to go to it until it answers: true where this phone is the one asking
     * @return whether it was written down now
     */
    boolean linkThrough(String address,String name,byte[] agreement,byte[] signing,boolean waiting) {
        String key=canonical(signing);
        if(key.isEmpty()||agreement==null||agreement.length==0||address==null||address.trim().isEmpty())return false;
        if(isMine(key))return false;
        Contact already=byKey(key);
        if(already!=null&&already.paired())return false;
        pairedWith(address,name==null||name.isBlank()?"":name.trim(),false,agreement,signing);
        ContentValues v=new ContentValues();v.put("via",Linking.VIA);
        getWritableDatabase().update("addresses",v,"address=?",new String[]{address});
        filedWhereItIs(address,key);
        if(waiting)accepting(address,name,Linking.SCOPE,Linking.TARGET,true);
        return true;
    }

    /**
     * Every row of every list that names a device by its key, moved to the address its contact is at. Lists carry the
     * address the sender last saw, which need not be the one this device reaches it by; a row left at the other one
     * belonged to nobody here, so the device was drawn as a dashed "not linked" round and sent nothing, linked or not.
     */
    private void filedWhereItIs(String address,String key) {
        if(key==null||key.isEmpty())return;
        getWritableDatabase().execSQL("UPDATE OR REPLACE shares SET address=? WHERE who=? AND address<>?",new String[]{address,key,address});
    }

    /**
     * Linking put right, once a run: every list row filed where its device's contact is, and waiting given up for a
     * device that is no longer here at all. For notebooks written by the first build that linked, where both went wrong.
     */
    void tidyLinks() {
        for(Contact one:addresses())if(one.paired())filedWhereItIs(one.address,canonical(one.signing));
        getWritableDatabase().execSQL("DELETE FROM accepting WHERE scope=? AND address NOT IN (SELECT address FROM addresses)",
            new String[]{Linking.SCOPE});
    }

    /** The devices linked through a list that have not answered yet: nothing of anything goes to them until they do. */
    /** Whether a device ever answered about anything here: one that never did cannot be said to have an old Mininotes. */
    boolean everHeard(String address) {
        try(Cursor c=getReadableDatabase().query("sent",new String[]{"at"},"address=? AND at>0",new String[]{address},null,null,null,"1")){return c.moveToFirst();}
    }

    /** When this device began waiting for one linked through a list to answer; 0 for one it is not waiting for. */
    long linkingSince(String address) {
        try(Cursor c=getReadableDatabase().query("accepting",new String[]{"at"},"scope=? AND address=?",new String[]{Linking.SCOPE,address},null,null,null,"1")) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    Set<String> linkingNow() {
        Set<String> waiting=new HashSet<>();
        try(Cursor c=getReadableDatabase().query("accepting",new String[]{"address"},"scope=?",new String[]{Linking.SCOPE},
                null,null,null)) {
            while(c.moveToNext())waiting.add(c.getString(0));
        }
        return waiting;
    }

    /**
     * The row of a list here that names a device by the key it signs with, on a thing still here and at any level but
     * taken off; null where none does. What a hello from a device not linked here has to find: see {@link Linking#names}.
     */
    Sharing.Rule namesDevice(byte[] signing) {
        List<Sharing.Rule> here=new ArrayList<>();
        for(Sharing.Rule rule:shares())
            if(rule.scope!=Sharing.Scope.LIBRARY&&!thingName(kindFor(rule.scope),rule.target).isEmpty())here.add(rule);
        return Linking.names(here,signing);
    }

    /** What People and devices says under each device linked through a list, by its address. */
    Map<String,String> linkedLines() {
        Map<String,String> lines=new java.util.HashMap<>();
        for(Contact one:addresses())if(one.listed())lines.put(one.address,Linking.through(listedIn(one.address)));
        return lines;
    }

    /**
     * A membership that arrived with a note, folded into the one here.
     *
     * <p>Filed under this phone's own name for the thing, which is not the name the sender used: a shelf
     * of theirs is kept under an id made from who they are and what they call it. See {@link Parcel}.
     */
    void tookMembership(String from,String note,Parcel.Sent parcel) {
        if(parcel==null)return;
        Sharing.Scope scope=listScope(parcel.scope);
        Note mine=get(note);
        tookList(from,scope,listedThing(from,note,parcel,scope),parcel.members,mine==null||mine.theirs);
    }

    /** A collection's list, arriving with it on its own (see {@link Carton}): filed as a note's is. */
    void tookMembership(String from,String collection,Carton.Sent carton) {
        if(carton==null)return;
        // A collection's list is a collection's, whatever it says: one that says nothing is its own.
        Sharing.Scope scope=listScope(carton.scope);
        if(!onShelf(scope))scope=Sharing.Scope.THING;
        String top=carton.path.size()>0?carton.path.get(0).id:carton.id,
            second=carton.path.size()>1?carton.path.get(1).id:carton.path.size()==1?carton.id:"";
        String here=listedThing(from,collection,scope,carton.target,top,second);
        String whose=whoseHere(Branch.Kind.COLLECTION,collection);
        tookList(from,scope,here,carton.members,whose==null||!whose.isEmpty());
    }

    /**
     * One list, folded in: whoever sent it written down as having the thing, and then everybody it names.
     *
     * @param theirs whether the thing is somebody else's here, or not here yet: only then is what the list says this
     *               device may do with it kept, since what somebody says this device may do with its own is nothing
     */
    private void tookList(String from,Sharing.Scope scope,String here,List<Parcel.Member> members,boolean theirs) {
        Contact who=address(from);
        String by=who==null||who.signing.length==0?from:canonical(who.signing);
        if(here.isEmpty())return;
        // Whether it comes from whoever the thing is from - or, for a thing not here yet, from whoever it will then be
        // from. What anybody else's list says about the owner and the admins is not taken: see Sharing.mayCarry.
        String whose=whoseHere(kindFor(scope),here);
        boolean fromOwner=whose==null||isOwner(from,whose);

        // Whoever sent it has it. Obvious, and it was not being written down: a thing that arrived from
        // somebody listed them under "not shared with", which is the one thing they demonstrably are not.
        // Written weakly - as of the beginning of time - so that any real word from them outranks it.
        if(!by.isEmpty()&&!from.trim().isEmpty()) {
            boolean known=false;
            for(Sharing.Rule rule:membership(scope,here))
                if(by.equals(rule.key)||from.equals(rule.address))known=true;
            if(!known) {
                ContentValues v=new ContentValues();
                v.put("scope",scopeHere(scope,here).name());v.put("target",here);v.put("address",from);
                // At Admin only for whoever it is from: anybody else nothing is known about writes, until a list says.
                v.put("level",(fromOwner?Sharing.Level.ADMIN:Sharing.Level.WRITE).said());v.put("mine",1);
                v.put("changed",1L);v.put("added",System.currentTimeMillis());
                v.put("who",by);v.put("name",who==null?"":who.name);
                getWritableDatabase().insertWithOnConflict("shares",null,v,SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        if(members.isEmpty())return;
        List<Sharing.Rule> listed=new ArrayList<>();
        java.util.Map<String,String> names=new java.util.HashMap<>();
        for(Parcel.Member one:members) {
            if(isMine(one.key)) {
                // Ourselves, from their side. Never a share - that would be this phone sending to itself -
                // but it is the only place this phone is told what it may do, so it is kept where it can.
                // Only for a thing of theirs: what somebody says this phone may do with its own is nothing.
                Sharing.Level said=Sharing.Level.of(one.level);
                if(theirs&&Sharing.mayCarry(fromOwner,false,myLevel(scope,here),said))
                    stands(scope,here,said,one.changed);
                continue;
            }
            String where=one.address;
            // The sender's own entry carries no address in lists written before this: a phone does not
            // know the address others reach it at. It is the phone this arrived from, so it is that one.
            if(where.trim().isEmpty()&&!one.key.isEmpty()&&one.key.equals(by))where=from;
            if(where.trim().isEmpty()) {
                Contact known=byKey(one.key);
                if(known!=null)where=known.address;
            }
            // Somebody we have no way to reach and no way to name is not something to write down. They
            // will be in the next list that arrives, with an address on it.
            if(where.trim().isEmpty())continue;
            if(!fromOwner) {
                Sharing.Rule before=memberHere(scope,here,where,one.key);
                Sharing.Level was=before==null?null:before.level;
                // "Not here" decides what they have from above as well (decision 293): an admin through a folder is an admin.
                if(one.here){Sharing.Rule up=Sharing.above(shares(),pathFor(scope,here),java.util.Collections.singletonList(where),one.key);
                    if(up!=null&&(was==null||up.level.ordinal()>was.ordinal()))was=up.level;}
                boolean aboutOwner=ownerMember(where,one.key,whose);
                if(!Sharing.mayCarry(false,aboutOwner,was,Sharing.Level.of(one.level)))continue;
            }
            listed.add(new Sharing.Rule(scope,here,where,Sharing.Level.of(one.level),one.changed,one.key,one.here));
            if(!one.name.isBlank())names.put(one.key.isEmpty()?where:one.key,one.name.trim());
        }
        mergeMembership(scope,here,listed,names);
    }

    /** One member's row on a thing, found by the key it signs with or else its address; null where there is none. */
    private Sharing.Rule memberHere(Sharing.Scope scope,String target,String address,String key) {
        Sharing.Rule found=null;
        for(Sharing.Rule rule:membership(scope,target)) {
            if(key!=null&&!key.isEmpty()&&key.equals(rule.key))return rule;
            if(rule.address.equals(address))found=rule;
        }
        return found;
    }

    /** What this phone was told it may do with one thing. The later decision stands, as for anybody. */
    void stands(Sharing.Scope scope,String target,Sharing.Level level,long changed) {
        if(scope==null||target==null||target.isEmpty()||level==null)return;
        SQLiteDatabase db=getWritableDatabase();
        // Kept at the level the thing's row already says, as its list is (see scopeHere).
        String kept=null;
        try(Cursor c=db.query("standing",new String[]{"changed","scope"},scopeIs(scope)+" AND target=?",
                new String[]{target},null,null,"changed DESC","1")) {
            if(c.moveToFirst()){if(c.getLong(0)>changed)return;kept=c.getString(1);}
        }
        ContentValues v=new ContentValues();
        v.put("scope",kept!=null?kept:scopeHere(scope,target).name());v.put("target",target);v.put("level",level.said());v.put("changed",changed);
        db.insertWithOnConflict("standing",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * What this phone may do with something another device shares with it, or null where nothing says.
     *
     * <p>On the thing itself, or on whatever holds it however far up: somebody made an admin of a collection
     * is an admin of everything in it. The most that any of them says.
     */
    Sharing.Level myLevel(Sharing.Scope scope,String target) {
        List<String> where=new ArrayList<>();
        where.add(target);
        // A file: on itself, or on whatever keeps it and everything above that (see filePath).
        if(scope==Sharing.Scope.FILE)where.addAll(filePath(target));
        else if(scope!=Sharing.Scope.LIBRARY)where.addAll(above(target));
        Sharing.Level most=null;
        for(String one:where) {
            if(one==null||one.isEmpty())continue;
            try(Cursor c=getReadableDatabase().query("standing",new String[]{"level"},"target=?",
                    new String[]{one},null,null,"level DESC","1")) {
                if(!c.moveToFirst())continue;
                Sharing.Level said=Sharing.Level.of(c.getInt(0));
                if(most==null||said.ordinal()>most.ordinal())most=said;
            }
        }
        if(most!=null||scope==Sharing.Scope.FILE)return most;
        // Told nothing: a note at least says whether this phone may write in it.
        Boolean writes=mayWriteIn(scope==Sharing.Scope.PAGE?Branch.Kind.PAGE:Branch.Kind.COLLECTION,target);
        return writes==null?null:writes?Sharing.Level.WRITE:Sharing.Level.READ;
    }

    /**
     * Everybody this thing already reaches, by any rule at any level — its own, or one on any collection
     * above it. Who it reaches is one question; which rule does it is another, and the sheet needs both to
     * say what can be undone here and what has to be undone where it was given.
     */
    Map<String,Boolean> reaches(Sharing.Scope scope,String target){return reaches(shares(),scope,target);}

    /** The same, with the rules already read: for asking it of many things at once. */
    Map<String,Boolean> reaches(List<Sharing.Rule> rules,Sharing.Scope scope,String target) {
        if(scope==Sharing.Scope.LIBRARY||target==null||home(target))return Sharing.audience(rules,new ArrayList<>());
        return Sharing.audience(rules,scope==Sharing.Scope.FILE?filePath(target):pathOf(target));
    }

    /**
     * What gives this address what it has, when the rule is not on this thing itself.
     *
     * <p>"Through what holds this" is true and tells you nothing: the question anybody asks next is
     * <i>through what?</i> - and the answer decides where to go to change it. So it is named.
     *
     * @return the thing, named, or empty when the rule is on this thing or there is none
     */
    String grantedBy(Sharing.Scope scope,String target,String address) {
        List<String> path=pathFor(scope,target);
        // Only a rule that stands: none that "not here" sets aside, and never "not here" itself (decision 293).
        for(Sharing.Rule rule:Sharing.standingOn(shares(),path)) {
            if(!rule.address.equals(address)||rule.level==Sharing.Level.GONE)continue;
            if(alike(rule.scope,scope)&&rule.target.equals(target))continue;
            if(!Sharing.covers(rule,path))continue;
            // Shown under a person's name as it is: in the language in use.
            if(rule.scope==Sharing.Scope.LIBRARY)return Say.t("Everything on this phone");
            if(onShelf(rule.scope))return Say.t("{0} folder",nameOf(rule.target,true));
        }
        return "";
    }

    /** A thing's path as its rules are weighed along: nothing for everything, a file's from where it is kept, else from Home down to it. */
    List<String> pathFor(Sharing.Scope scope,String target) {
        if(scope==Sharing.Scope.LIBRARY||target==null||home(target))return new ArrayList<>();
        return scope==Sharing.Scope.FILE?filePath(target):pathOf(target);
    }

    /**
     * What one device may do with one thing, chosen in that thing's Share box, or taken off it ({@code GONE}), decided now (the
     * owner, 2026-10-30: "this button retirer here, it should also be there for every contact including own devices"; decision
     * 293). The one way a Share box changes a row: never anybody's bond with everything. Where a folder above or everything
     * gives them more than was chosen, it is written "not here" (see Sharing.here), which stands in place of that for this
     * thing and everything inside it; otherwise as a rule of their own, as before, which lifts any "not here". A device of
     * mine on a thing of mine is the owner as a person, and still has its own say here: the owner chooses it. Refused where
     * this device has no say in them (Sharing.mayChange), may not give that level, or for a file that has it from its folder,
     * whose sleeve cannot say "not here".
     */
    void decideHere(Sharing.Scope scope,String target,String address,Sharing.Level to,long when) {
        Contact who=address(address);
        if(who==null||!who.paired())throw new IllegalStateException("They are no longer in People and devices.");
        String key=canonical(who.signing),origin=cameFrom(kindFor(scope),target);
        if(!origin.isEmpty()&&(origin.equals(address)||!key.isEmpty()&&key.equals(keyOf(origin))))throw new IllegalStateException("Nobody can change the owner's role.");
        boolean owner=owns(scope,target);
        Sharing.Level mine=owner?null:myLevel(scope,target);
        List<Sharing.Rule> every=shares();
        List<String> path=pathFor(scope,target),them=java.util.Collections.singletonList(address);
        Sharing.Rule now=Sharing.standing(every,path,them,key),up=Sharing.above(every,path,them,key);
        Sharing.Level has=now==null?Sharing.Level.GONE:now.level,above=up==null||up.level==Sharing.Level.GONE?null:up.level;
        if(!Sharing.mayChange(owner,mine,has,false))throw new IllegalStateException(to==Sharing.Level.GONE
            ?"Only its owner can take an admin off, and only its owner or an admin can take anybody off.":"Only its owner can make somebody an admin or change an admin's role.");
        if(to!=Sharing.Level.GONE&&!mayGive(scope,target).contains(to))
            throw new IllegalStateException(to==Sharing.Level.ADMIN?"Only its owner can make somebody an admin.":"Only its owner or an admin can share this.");
        boolean here=Sharing.here(to,above);
        if(here&&scope==Sharing.Scope.FILE)throw new IllegalStateException("That could not be changed.");
        Sharing.Rule row=null;
        for(Sharing.Rule one:membership(scope,target))if(one.address.equals(address)||!key.isEmpty()&&key.equals(one.key))row=one;
        if(to==Sharing.Level.GONE) {
            // Nothing to take: not on it, and nothing above gives it to them.
            if(!here&&(row==null||row.level==Sharing.Level.GONE))return;
            removeShare(new Sharing.Rule(scope,target,address,Sharing.Level.GONE,when,key),when,here);
            return;
        }
        setLevel(scope,target,address,to,null,when,here);
        if(scope==Sharing.Scope.FILE)reportFollows(target,address,to,null);
    }

    /** Every thing with "not here" on it, once each: what goes again to a build that has just said it reads it (decision 293). */
    List<Groups.Changed> notHereOn() {
        Map<String,Groups.Changed> on=new java.util.LinkedHashMap<>();
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"scope","target"},"here=1",null,null,null,"added ASC")) {
            while(c.moveToNext()) {
                Sharing.Scope scope;try{scope=Sharing.Scope.valueOf(c.getString(0));}catch(IllegalArgumentException unknown){continue;}
                on.putIfAbsent(thingAt(scope,c.getString(1)),new Groups.Changed(scope,c.getString(1)));
            }
        }
        return new ArrayList<>(on.values());
    }

    List<Sharing.Rule> sharesOn(Sharing.Scope scope,String target) {
        List<Sharing.Rule> here=new ArrayList<>();
        for(Sharing.Rule rule:shares())if(alike(rule.scope,scope)&&rule.target.equals(target))here.add(rule);
        return here;
    }

    /**
     * Somebody given a thing, at the level the rule says, decided now.
     *
     * <p>It wrote the row without its level for as long as rows have had one: `mine` went in, `level` was
     * left to the table's default, and the default is <i>read</i>. So everybody given something at
     * pairing time was a reader by the column everything reads, whatever the offer had said - which
     * showed nowhere while a reader could write, and would have made every new share read-only the day
     * that stopped.
     */
    void addShare(Sharing.Rule rule) {
        setLevel(rule.scope,rule.target,rule.address,rule.level,null);
    }

    /**
     * Somebody taken off. A decision, written down as one with when it was made, so that it travels in the
     * list and an older copy of the list cannot put them back - the row itself used to go, and the next
     * word they wrote wrote them back in, since whoever sends a thing is written down as having it. And
     * nothing is waited for from them any more.
     */
    void removeShare(Sharing.Rule rule,long when){removeShare(rule,when,false);}

    /** @param here "not here" (decision 293): taken away below a folder that gives them the thing, which goes on giving them the rest. */
    void removeShare(Sharing.Rule rule,long when,boolean here) {
        setLevel(rule.scope,rule.target,rule.address,Sharing.Level.GONE,null,when,here);
        for(Outbox.Page page:pagesUnder(kindFor(rule.scope),rule.target))
            getWritableDatabase().delete("handed","address=? AND page=?",new String[]{rule.address,page.id});
        getWritableDatabase().delete("handed","address=? AND page=?",new String[]{rule.address,rule.target});
    }

    void removeShare(Sharing.Rule rule){removeShare(rule,System.currentTimeMillis());}

    // ---- people in groups: see Groups (decision 100) -------------------------------------------------------------

    /** Every group here that is not deleted, by name. My devices is not among them: it is never kept (see Groups#MINE). */
    List<Groups.Group> groups() {
        List<Groups.Group> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("groups",null,"gone=0",null,null,null,"name COLLATE NOCASE ASC")) {
            while(c.moveToNext())all.add(new Groups.Group(c.getString(c.getColumnIndexOrThrow("id")),c.getString(c.getColumnIndexOrThrow("name")),
                c.getLong(c.getColumnIndexOrThrow("decided")),false));
        }
        return all;
    }

    /** A group, made here and named; its id, which every device of yours will know it by. */
    String makeGroup(String name) {
        String called=Groups.name(name),id=Groups.newId(new java.security.SecureRandom());
        ContentValues v=new ContentValues();v.put("id",id);v.put("name",called);v.put("decided",System.currentTimeMillis());v.put("gone",0);
        if(getWritableDatabase().insertWithOnConflict("groups",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)throw new IllegalStateException("Could not save that group");
        return id;
    }

    /** A group named again, decided now, so the name travels to every device of yours and stands there. */
    void renameGroup(String id,String name) {
        if(Groups.MINE.equals(id))throw new IllegalStateException("My devices keeps its name.");
        ContentValues v=new ContentValues();v.put("name",Groups.name(name));v.put("decided",System.currentTimeMillis());
        getWritableDatabase().update("groups",v,"id=? AND gone=0",new String[]{id});
    }

    /**
     * A group deleted, decided now. Its people stay where they are, and keep whatever was given to them on their own; what
     * the group gave them is taken away. What changed, for the caller to send.
     */
    List<Groups.Changed> deleteGroup(String id) {
        if(Groups.MINE.equals(id))throw new IllegalStateException("My devices cannot be deleted.");
        ContentValues v=new ContentValues();v.put("gone",1);v.put("decided",System.currentTimeMillis());
        getWritableDatabase().update("groups",v,"id=?",new String[]{id});
        return applyGroups();
    }

    /**
     * Who is in each group here, by group id, My devices first: every member paired here, and for My devices every device
     * marked My device and paired. A member whose device is not paired here is kept all the same, and counts once it is.
     */
    Map<String,List<Contact>> inGroups() {
        Map<String,List<Contact>> in=new java.util.LinkedHashMap<>();
        Map<String,Contact> byKey=new HashMap<>();
        List<Contact> mine=new ArrayList<>();
        for(Contact one:addresses())if(one.paired()){byKey.put(canonical(one.signing),one);if(one.mine)mine.add(one);}
        in.put(Groups.MINE,mine);
        for(Groups.Group one:groups())in.put(one.id,new ArrayList<>());
        try(Cursor c=getReadableDatabase().query("members",new String[]{"grp","signing"},"gone=0",null,null,null,"decided ASC")) {
            while(c.moveToNext()) {
                List<Contact> at=in.get(c.getString(0));Contact who=byKey.get(c.getString(1));
                if(at!=null&&who!=null&&!at.contains(who))at.add(who);
            }
        }
        return in;
    }

    /**
     * Somebody put in a group, or taken out of it, decided now; what that gives them or takes from them follows at once.
     * What changed, for the caller to send.
     */
    List<Groups.Changed> putInGroup(String group,String address,boolean in) {
        if(Groups.MINE.equals(group))throw new IllegalStateException("My devices is every device marked My device.");
        Contact who=address(address);
        if(who==null||!who.paired())throw new IllegalStateException("Only a paired device can be put in a group.");
        ContentValues v=new ContentValues();
        v.put("grp",group);v.put("signing",canonical(who.signing));v.put("decided",System.currentTimeMillis());v.put("gone",in?0:1);
        if(getWritableDatabase().insertWithOnConflict("members",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)throw new IllegalStateException("Could not save that");
        return applyGroups();
    }

    /** The level a group share is kept at: a collection's at THING, whichever of the three it was asked at (see onShelf). */
    private static Sharing.Scope groupScope(Sharing.Scope scope){return onShelf(scope)?Sharing.Scope.THING:scope;}

    /**
     * A thing given to a group at a level, or taken from it ({@code GONE}), decided now: refused where this device may not
     * give that, as {@link #give} is. Everybody in the group has it, or no longer has it from the group, at once. What
     * changed, for the caller to send.
     */
    List<Groups.Changed> shareWithGroup(Sharing.Scope scope,String target,String group,Sharing.Level level) {
        List<Sharing.Level> may=mayGive(scope,target);
        if(level==Sharing.Level.GONE?may.isEmpty():!may.contains(level))
            throw new IllegalStateException(level==Sharing.Level.ADMIN?"Only its owner can make somebody an admin.":"Only its owner or an admin can share this.");
        ContentValues v=new ContentValues();
        v.put("grp",group);v.put("scope",groupScope(scope).name());v.put("target",target);v.put("level",level.name());v.put("decided",System.currentTimeMillis());
        if(getWritableDatabase().insertWithOnConflict("group_shares",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("Could not save who this is shared with");
        return applyGroups();
    }

    /** Every thing given to a group or taken from one, as kept: what travels, and what {@link #applyGroups} reads. */
    private List<Groups.Given> givenToGroups() {
        List<Groups.Given> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("group_shares",null,null,null,null,null,"grp ASC,scope ASC,target ASC")) {
            while(c.moveToNext()) {
                Sharing.Scope scope;Sharing.Level level;
                try{scope=Sharing.Scope.valueOf(c.getString(c.getColumnIndexOrThrow("scope")));level=Sharing.Level.valueOf(c.getString(c.getColumnIndexOrThrow("level")));}
                catch(IllegalArgumentException unknown){continue;}
                all.add(new Groups.Given(c.getString(c.getColumnIndexOrThrow("grp")),scope,c.getString(c.getColumnIndexOrThrow("target")),level,
                    c.getLong(c.getColumnIndexOrThrow("decided"))));
            }
        }
        return all;
    }

    /** The groups a thing is given to here, My devices first, then by name: each one line in Who has access. */
    List<Groups.Given> groupsOn(Sharing.Scope scope,String target) {
        Map<String,String> names=new HashMap<>();
        for(Groups.Group one:groups())names.put(one.id,one.name);
        List<Groups.Given> on=new ArrayList<>();
        for(Groups.Given one:givenToGroups())
            if(one.level!=Sharing.Level.GONE&&alike(one.scope,scope)&&one.target.equals(target)&&(Groups.MINE.equals(one.group)||names.containsKey(one.group)))on.add(one);
        on.sort((a,b)->Groups.MINE.equals(a.group)?-1:Groups.MINE.equals(b.group)?1:names.get(a.group).compareToIgnoreCase(names.get(b.group)));
        return on;
    }

    /** Who has a thing because a group gave it to them, by address, and which group: folded under its line in Who has access. */
    Map<String,String> fromGroups(Sharing.Scope scope,String target) {
        Map<String,String> from=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("shares",new String[]{"address","grp"},scopeIs(scope)+" AND target=? AND level>0 AND grp<>''",
                new String[]{target},null,null,null)) {
            while(c.moveToNext())from.put(c.getString(0),c.getString(1));
        }
        return from;
    }

    // ---- what a group has, what a person has, and a member's own rights (decision 103) ------------------------------

    /**
     * One thing a group or a person has, as their page in People and devices lists it (the owner, 2026-10-05: "seeing what
     * is shared with this group"; decision 103): what it is called, the rights on it, and what this device may make of
     * them. For a person, the rule itself and the group it came through, empty where it was given to them on their own.
     */
    static final class Shared {
        final Sharing.Scope scope; final String target,name,group; final Sharing.Level level;
        /** A person's rule; null on a group's line. */
        final Sharing.Rule rule;
        /** Whether this device may change these rights or take them away, whether they are the thing's owner, and what it may give. */
        final boolean mayChange,owner; final List<Sharing.Level> give;
        Shared(Sharing.Scope scope,String target,String name,String group,Sharing.Level level,Sharing.Rule rule,boolean mayChange,boolean owner,List<Sharing.Level> give) {
            this.scope=scope;this.target=target;this.name=name;this.group=group==null?"":group;this.level=level;this.rule=rule;
            this.mayChange=mayChange;this.owner=owner;this.give=give;
        }
        /** What it is, for the box that opens on it. */
        Branch.Kind kind(){return kindFor(scope);}
        /** As a line says it: a folder says it is one, a note or a file is its name. */
        String said(){return scope==Sharing.Scope.LIBRARY?Say.t("Everything"):onShelf(scope)?Say.t("{0} folder",name):name;}
    }

    /** What a thing is called on such a line; never empty. */
    private String calledHere(Sharing.Scope scope,String target) {
        if(scope==Sharing.Scope.LIBRARY)return Say.t("Everything");
        String name=thingName(kindFor(scope),target);
        return name==null||name.trim().isEmpty()?Say.t(scope==Sharing.Scope.PAGE?"Untitled note":"Untitled"):name;
    }

    /**
     * What is shared with a group, by name: each thing given to it and not taken away, that is here, with the group's rights
     * on it. My devices ({@link Groups#MINE}) lists what was given to it as a group; what the bond gives is not a group's.
     */
    List<Shared> sharedWithGroup(String group) {
        List<Shared> all=new ArrayList<>();
        for(Groups.Given one:givenToGroups()) {
            if(!one.group.equals(group)||one.level==Sharing.Level.GONE||!thingHere(one.scope,one.target))continue;
            List<Sharing.Level> give=mayGive(one.scope,one.target);
            all.add(new Shared(one.scope,one.target,calledHere(one.scope,one.target),group,one.level,null,!give.isEmpty(),false,give));
        }
        all.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return all;
    }

    /**
     * What is shared with one person, by name: every rule about their device that stands, with the group it came through,
     * empty for one given to them on their own.
     */
    List<Shared> sharedWith(String address) {
        List<Shared> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("shares",null,"address=? AND level>0",new String[]{address},null,null,"added ASC")) {
            while(c.moveToNext()) {
                Sharing.Rule rule=rule(c);if(rule==null)continue;
                String from=c.getString(c.getColumnIndexOrThrow("grp"));
                all.add(new Shared(rule.scope,rule.target,calledHere(rule.scope,rule.target),from,rule.level,rule,mayChange(rule),ownerOf(rule),mayGive(rule.scope,rule.target)));
            }
        }
        all.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return all;
    }

    /**
     * Where somebody stands on one thing, as Share with says it beside their name (the owner, 2026-10-05: "for the group the
     * rights could be defined at the group level or at the individual group's members level"; decision 103).
     */
    static final class Stands {
        /**
         * Not on it; their own rights; a group's; taken off by hand though a group of theirs has it; its owner; through what holds
         * it; taken away here though what holds it gives it to them ("Removed here", decision 293).
         */
        static final int NONE=0,OWN=1,GROUP=2,REMOVED=3,OWNER=4,ABOVE=5,HERE=6;
        final int how; final Sharing.Level level; final String group;
        /** The rule that stands, for changing it; null where there is none on the thing itself. */
        final Sharing.Rule rule;
        /** Whether this device may change where they stand. */
        final boolean may;
        Stands(int how,Sharing.Level level,String group,Sharing.Rule rule,boolean may){this.how=how;this.level=level;this.group=group==null?"":group;this.rule=rule;this.may=may;}
        /** Whether they have the thing now, however they came by it. */
        boolean has(){return how==OWN||how==GROUP||how==OWNER||how==ABOVE;}
    }

    /**
     * Where every paired device stands on one thing, by address: see {@link Stands}. Every one of them may be changed on this
     * thing alone where this device has a say in them (decision 293): through a folder above or everything too, and a device
     * of mine, which is the owner of a thing of mine only as a person.
     */
    Map<String,Stands> standsOn(Sharing.Scope scope,String target) {
        Map<String,Stands> all=new HashMap<>();
        boolean gives=!mayGive(scope,target).isEmpty(),owner=owns(scope,target);
        Sharing.Level mine=owner?null:myLevel(scope,target);
        List<Sharing.Rule> every=shares();List<String> path=pathFor(scope,target);
        Map<String,Sharing.Rule> rules=new HashMap<>();Map<String,String> from=new HashMap<>();
        try(Cursor c=getReadableDatabase().query("shares",null,scopeIs(scope)+" AND target=?",new String[]{target},null,null,"added ASC")) {
            while(c.moveToNext()){Sharing.Rule rule=rule(c);if(rule==null)continue;rules.put(rule.address,rule);from.put(rule.address,c.getString(c.getColumnIndexOrThrow("grp")));}
        }
        // Who a group of theirs gives this to, whatever stands in the way: what tells taken off by hand from never given.
        Set<String> wanted=new HashSet<>();
        Map<String,List<Contact>> in=inGroups();
        for(Groups.Given one:givenToGroups())
            if(one.level!=Sharing.Level.GONE&&alike(one.scope,scope)&&one.target.equals(target))for(Contact who:in.getOrDefault(one.group,new ArrayList<>()))wanted.add(who.address);
        String origin=cameFrom(kindFor(scope),target),originKey=origin.isEmpty()?"":keyOf(origin);
        for(Contact one:addresses()) {
            if(!one.paired())continue;
            Sharing.Rule rule=rules.get(one.address);String group=from.getOrDefault(one.address,""),key=canonical(one.signing);
            // What a folder above or everything gives them, which "not here" on this thing stands in place of.
            Sharing.Rule up=Sharing.above(every,path,java.util.Collections.singletonList(one.address),key);
            Sharing.Level above=up==null||up.level==Sharing.Level.GONE?null:up.level;
            // Whoever it came from is its owner, and only they: a device of mine is the owner of a thing of mine as a person,
            // and each still has its own say on it here (decision 293; until then it was Owner, with nothing to change).
            if(!origin.isEmpty()&&(origin.equals(one.address)||!originKey.isEmpty()&&originKey.equals(key)))
                all.put(one.address,new Stands(Stands.OWNER,null,"",rule,false));
            else if(rule!=null&&rule.here&&rule.level==Sharing.Level.GONE&&above!=null)
                all.put(one.address,new Stands(Stands.HERE,null,"",rule,Sharing.mayChange(owner,mine,above,false)));
            else if(rule!=null&&rule.level!=Sharing.Level.GONE)
                all.put(one.address,new Stands(group.isEmpty()?Stands.OWN:Stands.GROUP,rule.level,group,rule,
                    Sharing.mayChange(owner,mine,above!=null&&above.ordinal()>rule.level.ordinal()?above:rule.level,false)));
            else if(above!=null)
                // A file's sleeve cannot say "not here", so a file has it from its folder until it is changed there.
                all.put(one.address,new Stands(Stands.ABOVE,above,"",null,scope!=Sharing.Scope.FILE&&Sharing.mayChange(owner,mine,above,false)));
            else all.put(one.address,new Stands(rule!=null&&group.isEmpty()&&wanted.contains(one.address)?Stands.REMOVED:Stands.NONE,null,"",rule,gives));
        }
        return all;
    }

    /**
     * As the group: somebody's own rights on a thing given up, so that they have what their groups give again; also after
     * they were taken off it by hand (the owner, 2026-10-05; decision 103). Their rule is marked as a group's, and
     * {@link #applyGroups} then sets it to the highest level any of their groups gives, as it does for everybody else in
     * them. Refused where no group they are in gives this here, since there would be nothing to follow and they would be
     * left without it. What changed, for the caller to send.
     */
    List<Groups.Changed> asTheGroup(Sharing.Scope scope,String target,String address) {
        Contact who=address(address);
        if(who==null||!who.paired())throw new IllegalStateException("They are no longer in People and devices.");
        List<Sharing.Level> may=mayGive(scope,target);
        if(may.isEmpty())throw new IllegalStateException("Only its owner or an admin can share this.");
        String origin=cameFrom(kindFor(scope),target);
        if(!origin.isEmpty()&&(origin.equals(address)||keyOf(origin).equals(canonical(who.signing))))throw new IllegalStateException("Nobody can change the owner's role.");
        // A group of theirs that gives this, at a level this device may give: the same test applyGroups makes.
        String follows="";
        Map<String,List<Contact>> in=inGroups();
        for(Groups.Given one:givenToGroups()) {
            if(one.level==Sharing.Level.GONE||!alike(one.scope,scope)||!one.target.equals(target)||!may.contains(one.level)||!thingHere(one.scope,one.target))continue;
            for(Contact member:in.getOrDefault(one.group,new ArrayList<>()))if(member.address.equals(address))follows=one.group;
        }
        if(follows.isEmpty())throw new IllegalStateException("No group they are in has this.");
        getWritableDatabase().execSQL("UPDATE shares SET grp=? WHERE "+scopeIs(scope)+" AND target=? AND address=?",new String[]{follows,target,address});
        return applyGroups();
    }

    /** Whether a thing is here at all: a group's share of something not here yet gives nobody anything until it is. */
    private boolean thingHere(Sharing.Scope scope,String target) {
        if(scope==Sharing.Scope.LIBRARY)return true;
        String table=scope==Sharing.Scope.PAGE?"notes":scope==Sharing.Scope.FILE?"files":"things";
        try(Cursor c=getReadableDatabase().query(table,new String[]{"id"},"id=?",new String[]{target},null,null,null,"1")){return c.moveToFirst();}
    }

    /** One thing's place, whichever of a collection's three levels it was written at. */
    private static String thingAt(Sharing.Scope scope,String target){return (onShelf(scope)?"THING":scope.name())+"\n"+target;}

    /**
     * Live groups (the owner, 2026-10-05: a share follows the group): every rule a group gives, made, and every rule a group
     * gave and no longer does, taken away. Idempotent, and in one transaction, so it can be asked whenever anything a group
     * depends on may have changed: its people, its things, a card from another device of yours, a device paired.
     *
     * <p>Per person and thing, the highest level any of their groups gives stands. Never over a rule given to them on their
     * own, which a group neither raises nor takes away; never over somebody taken off by hand since the group gave it, which
     * is the later decision; and only where this device may give that level, as a share made here would be. Only rules a
     * group made here are taken away, still marked with the group, so it can give them again. What changed, for the caller
     * to send: a list travels with its thing, and with nothing else.
     */
    List<Groups.Changed> applyGroups() {
        Map<String,Groups.Changed> changed=new java.util.LinkedHashMap<>();
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            Map<String,List<Contact>> in=inGroups();
            // When each person was put in each group: a group gives what it has from the later of that and the giving.
            Map<String,Long> joined=new HashMap<>();
            Map<String,Contact> byKey=new HashMap<>();
            for(Contact one:addresses())if(one.paired())byKey.put(canonical(one.signing),one);
            try(Cursor c=db.query("members",new String[]{"grp","signing","decided"},"gone=0",null,null,null,null)) {
                while(c.moveToNext()){Contact who=byKey.get(c.getString(1));if(who!=null)joined.put(c.getString(0)+"\n"+who.address,c.getLong(2));}
            }
            // What each person should have from groups: the highest level, the group it comes from, and since when.
            Map<String,Object[]> want=new java.util.LinkedHashMap<>();
            for(Groups.Given one:givenToGroups()) {
                List<Contact> people=in.get(one.group);
                if(one.level==Sharing.Level.GONE||people==null||people.isEmpty()||!thingHere(one.scope,one.target))continue;
                if(!mayGive(one.scope,one.target).contains(one.level))continue;
                // Whoever the thing came from is its owner, and no group makes them anything less.
                String origin=cameFrom(kindFor(one.scope),one.target),originKey=origin.isEmpty()?"":keyOf(origin);
                for(Contact who:people) {
                    if(!origin.isEmpty()&&(origin.equals(who.address)||!originKey.isEmpty()&&originKey.equals(canonical(who.signing))))continue;
                    String at=thingAt(one.scope,one.target)+"\n"+who.address;
                    long since=Math.max(one.decided,joined.getOrDefault(one.group+"\n"+who.address,0L));
                    Object[] had=want.get(at);
                    if(had==null||((Sharing.Level)had[0]).ordinal()<one.level.ordinal())
                        want.put(at,new Object[]{one.level,one.group,since,one.scope,one.target,who.address});
                }
            }
            // What is here now, with the group each rule came from.
            Map<String,Object[]> here=new HashMap<>();
            try(Cursor c=db.query("shares",new String[]{"scope","target","address","level","grp","changed","who"},null,null,null,null,null)) {
                while(c.moveToNext()) {
                    Sharing.Scope scope;try{scope=Sharing.Scope.valueOf(c.getString(0));}catch(IllegalArgumentException unknown){continue;}
                    here.put(thingAt(scope,c.getString(1))+"\n"+c.getString(2),new Object[]{scope,c.getString(1),c.getString(2),Sharing.Level.of(c.getInt(3)),
                        c.getString(4)==null?"":c.getString(4),c.getLong(5),c.getString(6)});
                }
            }
            for(Map.Entry<String,Object[]> one:want.entrySet()) {
                Object[] wanted=one.getValue(),has=here.get(one.getKey());
                Sharing.Level level=(Sharing.Level)wanted[0];String group=(String)wanted[1];
                if(has!=null) {
                    Sharing.Level now=(Sharing.Level)has[3];String from=(String)has[4];
                    // Given on their own: theirs whatever the group does. Taken off by hand after the group gave it: off.
                    if(from.isEmpty()&&(now!=Sharing.Level.GONE||(Long)has[5]>=(Long)wanted[2]))continue;
                    if(!from.isEmpty()&&now==level&&from.equals(group))continue;
                }
                Sharing.Scope scope=(Sharing.Scope)wanted[3];String target=(String)wanted[4],address=(String)wanted[5];
                setLevel(scope,target,address,level,null);
                db.execSQL("UPDATE shares SET grp=? WHERE "+scopeIs(scope)+" AND target=? AND address=?",new String[]{group,target,address});
                changed.put(thingAt(scope,target),new Groups.Changed(scope,target));
            }
            long now=System.currentTimeMillis();
            for(Map.Entry<String,Object[]> one:here.entrySet()) {
                Object[] has=one.getValue();String from=(String)has[4];
                if(from.isEmpty()||has[3]==Sharing.Level.GONE||want.containsKey(one.getKey()))continue;
                Sharing.Scope scope=(Sharing.Scope)has[0];String target=(String)has[1],address=(String)has[2];
                removeShare(new Sharing.Rule(scope,target,address,(Sharing.Level)has[3],(Long)has[5],(String)has[6]),now);
                db.execSQL("UPDATE shares SET grp=? WHERE "+scopeIs(scope)+" AND target=? AND address=?",new String[]{from,target,address});
                changed.put(thingAt(scope,target),new Groups.Changed(scope,target));
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return new ArrayList<>(changed.values());
    }

    /** Every group, everybody in each and every thing given to each, deleted and taken away included: the card that travels. */
    Groups.Card groupsCard() {
        List<Groups.Group> groups=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("groups",null,null,null,null,null,"id ASC")) {
            while(c.moveToNext())groups.add(new Groups.Group(c.getString(c.getColumnIndexOrThrow("id")),c.getString(c.getColumnIndexOrThrow("name")),
                c.getLong(c.getColumnIndexOrThrow("decided")),c.getInt(c.getColumnIndexOrThrow("gone"))==1));
        }
        List<Groups.Member> members=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("members",null,null,null,null,null,"grp ASC,signing ASC")) {
            while(c.moveToNext())members.add(new Groups.Member(c.getString(c.getColumnIndexOrThrow("grp")),c.getString(c.getColumnIndexOrThrow("signing")),
                c.getLong(c.getColumnIndexOrThrow("decided")),c.getInt(c.getColumnIndexOrThrow("gone"))==1));
        }
        return new Groups.Card(groups,members,givenToGroups());
    }

    /**
     * A card from another device of yours, folded into the groups here row by row: the later decision stands, and one made
     * at the same moment is no news. A member whose device is not paired here is kept all the same. Whether anything here
     * changed; what that gives or takes is {@link #applyGroups}'s, which the caller asks next.
     */
    boolean mergeGroups(Groups.Card card) {
        if(card==null)return false;
        boolean changed=false;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(Groups.Group one:card.groups) {
                if(Groups.MINE.equals(one.id)||!Groups.later(one.decided,decidedIn(db,"groups","id=?",one.id)))continue;
                ContentValues v=new ContentValues();v.put("id",one.id);v.put("name",one.name);v.put("decided",one.decided);v.put("gone",one.gone?1:0);
                db.insertWithOnConflict("groups",null,v,SQLiteDatabase.CONFLICT_REPLACE);changed=true;
            }
            for(Groups.Member one:card.members) {
                if(!Groups.later(one.decided,decidedIn(db,"members","grp=? AND signing=?",one.group,one.key)))continue;
                ContentValues v=new ContentValues();v.put("grp",one.group);v.put("signing",one.key);v.put("decided",one.decided);v.put("gone",one.gone?1:0);
                db.insertWithOnConflict("members",null,v,SQLiteDatabase.CONFLICT_REPLACE);changed=true;
            }
            for(Groups.Given one:card.given) {
                String scope=groupScope(one.scope).name();
                if(!Groups.later(one.decided,decidedIn(db,"group_shares","grp=? AND scope=? AND target=?",one.group,scope,one.target)))continue;
                ContentValues v=new ContentValues();
                v.put("grp",one.group);v.put("scope",scope);v.put("target",one.target);v.put("level",one.level.name());v.put("decided",one.decided);
                db.insertWithOnConflict("group_shares",null,v,SQLiteDatabase.CONFLICT_REPLACE);changed=true;
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return changed;
    }

    /** When a row was last decided, or -1 where there is none, which anything is later than. */
    private static long decidedIn(SQLiteDatabase db,String table,String where,String... args) {
        try(Cursor c=db.query(table,new String[]{"decided"},where,args,null,null,null,"1")){return c.moveToFirst()?c.getLong(0):-1;}
    }

    // ---- a person's Parlons! address: see Parlons (decision 101) -----------------------------------------------------

    /**
     * A person's Parlons! address set, or removed with an empty one, decided at {@code decided}: on every row their device
     * is filed under, so no row of it keeps the old one. What is kept, checked loosely and found inside a pasted line (see
     * {@link Parlons#address}); an address that is not one is refused with words that say so, and nothing is changed.
     */
    String setParlons(String address,String value,long decided) {
        String kept=Parlons.address(value);
        Contact who=address(address);
        if(who==null)throw new IllegalStateException("That person is no longer in People and devices.");
        ContentValues v=new ContentValues();v.put("parlons",kept);v.put("parlonsDecided",decided);
        List<String> rows=who.paired()?everyAddressOf(who.signing):new ArrayList<>();
        if(!rows.contains(address))rows.add(address);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(String one:rows)db.update("addresses",v,"address=?",new String[]{one});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return kept;
    }

    // ---- what Mininotes did, for the History page (History; decision 305) ------------------------------------------------

    /**
     * Something that happened, kept as a line. The same thing with the same device again within ten minutes of its line is
     * that line, its time moved on; lines older than thirty days, and beyond two thousand, are let go. Never throws: the
     * history is never the reason a note does not go or come.
     */
    void happened(History.Kind kind,String thing,String address,long now){happened(kind,thing,address,now,"");}

    /** The same, with the road the last send to that device went (decision 322; see {@link Routes#road}): the line's road now. */
    void happened(History.Kind kind,String thing,String address,long now,String road){happened(kind,thing,address,now,road,-1);}

    /**
     * The same, with how long it waited, in milliseconds, -1 where not known (decision 355; see {@link History.Line}). A line
     * that several make up keeps the longest wait among them: what the owner looks for is whether anything sat waiting.
     */
    void happened(History.Kind kind,String thing,String address,long now,String road,long waited) {
        if(kind==null||address==null||address.isEmpty())return;
        String what=thing==null?"":thing,how=road==null?"":road;
        long wait=Math.max(-1,waited);
        try {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                long line=-1,was=0;
                try(Cursor c=db.rawQuery("SELECT id,at FROM history WHERE kind=? AND thing=? AND address=? ORDER BY at DESC LIMIT 1",
                    new String[]{kind.code,what,address})){if(c.moveToFirst()){line=c.getLong(0);was=c.getLong(1);}}
                if(line>=0&&History.together(was,now)) {
                    if(how.isEmpty())db.execSQL("UPDATE history SET at=?, times=times+1 WHERE id=?",new Object[]{now,line});
                    else db.execSQL("UPDATE history SET at=?, times=times+1, road=? WHERE id=?",new Object[]{now,how,line});
                    if(wait>=0)db.execSQL("UPDATE history SET waited=MAX(waited,?) WHERE id=?",new Object[]{wait,line});
                }
                else {
                    ContentValues v=new ContentValues();
                    v.put("at",now);v.put("kind",kind.code);v.put("thing",what);v.put("address",address);v.put("times",1);v.put("road",how);
                    v.put("waited",wait);
                    db.insert("history",null,v);
                }
                db.execSQL("DELETE FROM history WHERE at<?",new Object[]{now-History.KEPT});
                db.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY at DESC LIMIT "+History.MOST+")");
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
        } catch(RuntimeException notKept){/* the history is a courtesy, never in the way */}
    }

    /** A line as the page shows it: the line, its thing's name now (empty for a device back), and the device's or person's name. */
    record HistoryShown(History.Line line,String title,String who) {}

    /**
     * Every line, newest first, with its thing's name and its device's as they are now. A line whose thing is no longer in the
     * notebook (deleted for good, or never kept here) or whose device is no longer known says nothing, and is let go.
     */
    List<HistoryShown> history() {
        java.util.Map<String,String> names=new java.util.HashMap<>();
        for(Contact one:addresses())names.put(one.address,one.name==null?"":one.name);
        List<HistoryShown> shown=new ArrayList<>();List<Long> gone=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT h.id,h.at,h.kind,h.thing,h.address,h.times,n.title,n.deleted,f.name,h.road,h.waited FROM history h "
            +"LEFT JOIN notes n ON n.id=h.thing LEFT JOIN files f ON f.id=h.thing ORDER BY h.at DESC,h.id DESC",null)) {
            while(c.moveToNext()) {
                History.Kind kind=History.Kind.of(c.getString(2));
                String who=names.get(c.getString(4));
                // A note in the bin is not shown, and keeps its lines for if it comes back.
                if(kind!=null&&!kind.file()&&kind!=History.Kind.BACK&&!c.isNull(6)&&c.getInt(7)!=0)continue;
                String title=kind==null?null:kind==History.Kind.BACK?"":kind.file()?c.getString(8):c.getString(6);
                if(title==null||who==null){gone.add(c.getLong(0));continue;}
                shown.add(new HistoryShown(new History.Line(c.getLong(0),c.getLong(1),kind,c.getString(3),c.getString(4),c.getInt(5),c.getString(9),c.getLong(10)),title,who));
            }
        }
        if(!gone.isEmpty())try {
            SQLiteDatabase db=getWritableDatabase();
            for(Long one:gone)db.delete("history","id=?",new String[]{String.valueOf(one)});
        } catch(RuntimeException notNow){/* let go next time */}
        return shown;
    }

    // ---- how long what goes waited, for History (decision 355) -----------------------------------------------------------

    /**
     * Since when something of each note owed to an address has waited for their answer, noted in {@code waiting} as a round
     * first finds it owed: before any try, so time spent with no network here, or with nothing that would take it, counts too.
     * Neither {@code handed} (its time moves on with each try, and only a taken try writes it) nor {@code sent} (written at the
     * answer) keeps that. A newer revision while one is still unanswered keeps the first time: nothing has stopped waiting.
     * What is already noted in this run is not written again, so a round over a long-owed notebook writes nothing.
     */
    void owedSince(List<Outbox.Wait> owed,long now) {
        if(owed==null||owed.isEmpty())return;
        List<Outbox.Wait> fresh=new ArrayList<>();
        for(Outbox.Wait one:owed)if(one!=null&&!owedNoted.contains(one.address+"\n"+one.page+"\n"+one.revision))fresh.add(one);
        if(fresh.isEmpty())return;
        try {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                for(Outbox.Wait one:fresh) {
                    db.execSQL("INSERT OR IGNORE INTO waiting(address,thing,revision,since) VALUES(?,?,?,?)",new Object[]{one.address,one.page,one.revision,now});
                    db.execSQL("UPDATE waiting SET revision=? WHERE address=? AND thing=? AND revision<?",new Object[]{one.revision,one.address,one.page,one.revision});
                }
                db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            // Bounded: a long run forgets what it noted and notes it again once, which INSERT OR IGNORE makes harmless.
            if(owedNoted.size()>20_000)owedNoted.clear();
            for(Outbox.Wait one:fresh)owedNoted.add(one.address+"\n"+one.page+"\n"+one.revision);
        } catch(RuntimeException notKept){/* the history is a courtesy, never in the way */}
    }
    private final Set<String> owedNoted=java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Their answer came about {@code thing} at {@code revision} (0 for a file): how long it had waited, in milliseconds, from
     * {@link #owedSince} or, for a file, from its list first going to them ({@link #told}); -1 where nothing was noted. The
     * wait is over where the answer covers the newest revision noted; an answer about an older one, arriving late, leaves the
     * newer still waiting from the same time. Waits older than History keeps are let go here, so one never answered is not
     * read months later as a wait. Never throws.
     */
    long waited(String address,String thing,long revision,long now) {
        if(address==null||thing==null)return -1;
        try {
            SQLiteDatabase db=getWritableDatabase();
            db.execSQL("DELETE FROM waiting WHERE since<?",new Object[]{now-History.KEPT});
            long since=-1,noted=0;
            try(Cursor c=db.rawQuery("SELECT since,revision FROM waiting WHERE address=? AND thing=?",new String[]{address,thing})) {
                if(c.moveToFirst()){since=c.getLong(0);noted=c.getLong(1);}
            }
            if(since<0)return -1;
            if(revision>=noted)db.execSQL("DELETE FROM waiting WHERE address=? AND thing=?",new Object[]{address,thing});
            return Math.max(0,now-since);
        } catch(RuntimeException notKept){return -1;}
    }

    // ---- brief messages, for the Inbox (Message; decision 145) -----------------------------------------------------------

    /** One message, as the notebook keeps it. */
    static final class Said {
        final String id,address,words,parlons; final boolean outgoing,delivered,seen; final int kind,tries; final long at,handedAt;
        Said(String id,String address,boolean outgoing,int kind,String words,String parlons,long at,boolean delivered,boolean seen,int tries,long handedAt) {
            this.id=id;this.address=address;this.outgoing=outgoing;this.kind=kind;this.words=words==null?"":words;this.parlons=parlons==null?"":parlons;
            this.at=at;this.delivered=delivered;this.seen=seen;this.tries=tries;this.handedAt=handedAt;
        }
        /** What it says on a line. */
        String line(){return Message.said(kind,words);}
    }

    private static Said said(Cursor c) {
        return new Said(c.getString(c.getColumnIndexOrThrow("id")),c.getString(c.getColumnIndexOrThrow("address")),
            c.getInt(c.getColumnIndexOrThrow("outgoing"))!=0,c.getInt(c.getColumnIndexOrThrow("kind")),
            c.getString(c.getColumnIndexOrThrow("words")),c.getString(c.getColumnIndexOrThrow("parlons")),
            c.getLong(c.getColumnIndexOrThrow("at")),c.getInt(c.getColumnIndexOrThrow("delivered"))!=0,
            c.getInt(c.getColumnIndexOrThrow("seen"))!=0,c.getInt(c.getColumnIndexOrThrow("tries")),c.getLong(c.getColumnIndexOrThrow("handedAt")));
    }

    /**
     * A message kept: one written here, to go, or one that arrived. Kept once by its id: a second arrival of the same one,
     * its answer having gone astray, changes nothing. Whether it was new.
     */
    boolean keepMessage(String id,String address,boolean outgoing,int kind,String words,String parlons,long at) {
        if(id==null||id.isEmpty()||address==null||address.isEmpty())throw new IllegalArgumentException("A message needs an id and a person.");
        ContentValues v=new ContentValues();
        v.put("id",id);v.put("address",address);v.put("outgoing",outgoing?1:0);v.put("kind",kind);
        v.put("words",words==null?"":words);v.put("parlons",parlons==null?"":parlons);v.put("at",at);
        v.put("delivered",0);v.put("seen",outgoing?1:0);
        return getWritableDatabase().insertWithOnConflict("messages",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
    }

    /** Its far end said it has it. */
    void messageDelivered(String id){ContentValues v=new ContentValues();v.put("delivered",1);getWritableDatabase().update("messages",v,"id=? AND outgoing=1",new String[]{id});}

    /** Handed on once more, now. */
    void messageHanded(String id,long at){getWritableDatabase().execSQL("UPDATE messages SET tries=tries+1, handedAt=? WHERE id=?",new Object[]{at,id});}

    /** One person's messages, both ways, oldest first. */
    List<Said> messagesWith(String address) {
        List<Said> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("messages",null,"address=?",new String[]{address},null,null,"at, id")){while(c.moveToNext())all.add(said(c));}
        return all;
    }

    /** The latest message with each person, newest first: the Inbox's list. */
    List<Said> threads() {
        List<Said> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT * FROM messages m WHERE at=(SELECT MAX(at) FROM messages WHERE address=m.address) "
            +"GROUP BY address ORDER BY at DESC",null)){while(c.moveToNext())all.add(said(c));}
        return all;
    }

    /** How many messages came that have not been seen, from anybody, or from one person. */
    int unseenMessages(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM messages WHERE outgoing=0 AND seen=0",null)){return c.moveToFirst()?c.getInt(0):0;}}
    int unseenFrom(String address){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM messages WHERE outgoing=0 AND seen=0 AND address=?",new String[]{address})){return c.moveToFirst()?c.getInt(0):0;}}

    /** Everything from one person seen. */
    void seenFrom(String address){ContentValues v=new ContentValues();v.put("seen",1);getWritableDatabase().update("messages",v,"address=? AND outgoing=0",new String[]{address});}

    /** Messages written here that their far end has not said it has: what is handed on again. */
    List<Said> undeliveredMessages() {
        List<Said> all=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("messages",null,"outgoing=1 AND delivered=0",null,null,null,"at")){while(c.moveToNext())all.add(said(c));}
        return all;
    }

    /** One message, or null. */
    Said message(String id) {
        try(Cursor c=getReadableDatabase().query("messages",null,"id=?",new String[]{id},null,null,null)){return c.moveToFirst()?said(c):null;}
    }

    /** This person's own Parlons! address, kept here to answer with, or empty. */
    String myParlons() {
        try(Cursor c=getReadableDatabase().query("mine",new String[]{"value"},"key='parlons'",null,null,null,null)){return c.moveToFirst()?c.getString(0):"";}
    }

    /** Kept, checked as any Parlons! address is, and when; empty forgets it. Returns what was kept. */
    String setMyParlons(String value){return setMyParlons(value,System.currentTimeMillis());}
    String setMyParlons(String value,long decided) {
        String kept=value==null||value.trim().isEmpty()?"":Parlons.address(value);
        ContentValues v=new ContentValues();v.put("key","parlons");v.put("value",kept);
        getWritableDatabase().insertWithOnConflict("mine",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        ContentValues at=new ContentValues();at.put("key","parlonsAt");at.put("value",String.valueOf(decided));
        getWritableDatabase().insertWithOnConflict("mine",null,at,CONFLICT_REPLACE_);
        return kept;
    }
    private static final int CONFLICT_REPLACE_=SQLiteDatabase.CONFLICT_REPLACE;

    /** When this person's own address was last decided, here or on another of their devices; 0 for never. */
    long myParlonsAt() {
        try(Cursor c=getReadableDatabase().query("mine",new String[]{"value"},"key='parlonsAt'",null,null,null,null)) {
            try{return c.moveToFirst()?Long.parseLong(c.getString(0)):0;}catch(NumberFormatException no){return 0;}
        }
    }

    /** This person's own address as a card, by this device's key: what goes to the people paired here (decision 147). */
    Parlons.Card myParlonsCard(){return new Parlons.Card(canonical(mySigningKey),myParlons(),myParlonsAt());}

    /** Whether a card is about the device that sent it: a person giving their own address, not one about somebody else. */
    boolean aboutSender(Contact from,Parlons.Card card){return from!=null&&card!=null&&!card.key.isEmpty()&&canonical(from.signing).equals(card.key);}

    /** Your own address, decided on another of your devices: kept where it is later than what is here. Whether it changed. */
    boolean takeMyParlons(Parlons.Card card) {
        if(card==null||!Parlons.later(card.decided,myParlonsAt()))return false;
        try{setMyParlons(card.address,card.decided);return true;}catch(IllegalArgumentException notOne){return false;}
    }

    // ---- a person's picture: see Face (decision 158) ----------------------------------------------------------------------

    /** This person's own picture, as it goes to everybody paired; null for none. */
    byte[] myFace(){return picture(mineValue("face"));}
    /** When it was last decided, here or on another of their devices; 0 for never. */
    long myFaceAt(){try{return Long.parseLong(mineValue("faceAt"));}catch(NumberFormatException never){return 0;}}
    private String mineValue(String key) {
        try(Cursor c=getReadableDatabase().query("mine",new String[]{"value"},"key=?",new String[]{key},null,null,null)){return c.moveToFirst()?c.getString(0):"";}
    }
    private void mineValue(String key,String value) {
        ContentValues v=new ContentValues();v.put("key",key);v.put("value",value);
        getWritableDatabase().insertWithOnConflict("mine",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }
    /** Your picture set, or taken off with null, decided now or at {@code decided}. */
    void setMyFace(byte[] thumb){setMyFace(thumb,System.currentTimeMillis());}
    void setMyFace(byte[] thumb,long decided) {
        if(thumb!=null&&thumb.length>0&&!Thumb.takes(thumb))throw new IllegalArgumentException(Thumb.fits(thumb)?"That is not a picture Mininotes can show.":"That picture is too big to keep.");
        mineValue("face",kept(thumb));mineValue("faceAt",String.valueOf(decided));
    }
    /** Your picture as a card, by this device's key. */
    Face.Card myFaceCard(){byte[] mine=myFace();return new Face.Card(canonical(mySigningKey),mine,myFaceAt());}

    /** This device's own signing key, in the one form cards carry it. */
    String myKeyCanonical(){return mySigningKey==null?"":canonical(mySigningKey);}
    /** Whether a key, in whatever form it was written, is this device's own; never while this device's is not known yet. */
    boolean isMine(String key){String me=myKeyCanonical();return !me.isEmpty()&&key!=null&&!key.isEmpty()&&me.equals(canonical(key));}

    /**
     * This device's own key, told to the notebook from its keys, before anything arriving is taken in: a list of who has a
     * note names this device too, and with its own key not known yet it took its own entry for a stranger, kept itself as
     * a contact and sent to itself every 30 s (the Pro, 2026-11-04; decision 324). Any row of itself already kept, gone.
     */
    void knowMyself(byte[] signingPublic) {
        if(signingPublic==null||signingPublic.length==0)return;
        if(mySigningKey==null||mySigningKey.isEmpty())mySigningKey=java.util.Base64.getEncoder().encodeToString(signingPublic);
        forgetSelf();
    }

    /** Every contact holding this device's own key, and what was shared with it, gone; how many. Nothing while the key is not known. */
    int forgetSelf() {
        if(myKeyCanonical().isEmpty())return 0;
        List<String> gone=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"address","signing"},null,null,null,null,null)) {
            while(c.moveToNext())if(isMine(c.getString(1)))gone.add(c.getString(0));
        }
        SQLiteDatabase db=getWritableDatabase();
        for(String address:gone) {
            String[] at={address};
            for(String table:new String[]{"shares","accepting","sent","handed","refused","reached"})db.delete(table,"address=?",at);
            db.delete("addresses","address=?",at);forgetWithoutAsking(address);
        }
        if(!gone.isEmpty())android.util.Log.w("Mininotes/Store","forgot "+gone.size()+" contact(s) holding this device's own key");
        return gone.size();
    }
    /** Whether a card about whose a device is, is about the device that sent it. */
    boolean aboutSender(Contact from,AboutMe.Card card){return from!=null&&card!=null&&!card.key.isEmpty()&&canonical(from.signing).equals(card.key);}

    /**
     * Whose a contact's device is, by their person id, from that device's own card (see AboutMe): kept in the settings, by
     * address, beside the notebook and not in it. Whether it changed.
     */
    boolean belongsTo(String address,String person) {
        if(address==null||!Persons.isId(person))return false;
        android.content.SharedPreferences kept=where.getSharedPreferences("persons",0);
        if(person.equals(kept.getString(address,"")))return false;
        kept.edit().putString(address,person).apply();
        return true;
    }
    /** Whose a contact's device is, as its card said; empty where it never said. */
    String personOf(String address){return address==null?"":where.getSharedPreferences("persons",0).getString(address,"");}
    /** Whether a picture card is about the device that sent it. */
    boolean aboutSender(Contact from,Face.Card card){return from!=null&&card!=null&&!card.key.isEmpty()&&canonical(from.signing).equals(card.key);}
    /** Your own picture, decided on another of your devices: kept where it is later. Whether it changed. */
    boolean takeMyFace(Face.Card card) {
        if(card==null||card.decided<=myFaceAt())return false;
        setMyFace(card.removed()?null:card.picture,card.decided);return true;
    }
    /** A person's own picture, from them: on every row their device is filed under, where it was decided later. Whether it changed. */
    boolean takeFace(Face.Card card) {
        if(card==null)return false;
        List<String> rows;
        try{rows=everyAddressOf(java.util.Base64.getDecoder().decode(card.key));}catch(IllegalArgumentException notAKey){return false;}
        if(rows.isEmpty())return false;
        long had=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT MAX(faceDecided) FROM addresses WHERE address IN ("+String.join(",",java.util.Collections.nCopies(rows.size(),"?"))+")",rows.toArray(new String[0]))){if(c.moveToFirst())had=c.getLong(0);}
        if(card.decided<=had)return false;
        ContentValues v=new ContentValues();v.put("face",kept(card.removed()?null:card.picture));v.put("faceDecided",card.decided);
        for(String one:rows)getWritableDatabase().update("addresses",v,"address=?",new String[]{one});
        return true;
    }
    /**
     * The picture a person wears here: the one picked for them on this device, else the one they gave; null for none. Null
     * address: yours.
     */
    byte[] faceOf(String address) {
        if(address==null)return myFace();
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"faceHere","face"},"address=?",new String[]{address},null,null,null,"1")) {
            if(!c.moveToFirst())return null;
            byte[] here=picture(c.getString(0));
            return here!=null?here:picture(c.getString(1));
        }
    }
    /** Whether the picture a person wears here was picked on this device. */
    boolean faceIsPickedHere(String address) {
        try(Cursor c=getReadableDatabase().query("addresses",new String[]{"faceHere"},"address=?",new String[]{address},null,null,null,"1")){return c.moveToFirst()&&picture(c.getString(0))!=null;}
    }
    /** A picture picked for a person on this device, or taken off with null: on every row their device is filed under. Never sent. */
    void setFaceHere(String address,byte[] thumb) {
        if(thumb!=null&&thumb.length>0&&!Thumb.takes(thumb))throw new IllegalArgumentException(Thumb.fits(thumb)?"That is not a picture Mininotes can show.":"That picture is too big to keep.");
        Contact who=address(address);
        List<String> rows=who!=null&&who.signing.length>0?everyAddressOf(who.signing):List.of(address);
        ContentValues v=new ContentValues();v.put("faceHere",kept(thumb));
        for(String one:rows)getWritableDatabase().update("addresses",v,"address=?",new String[]{one});
    }

    /** A person's Parlons! address, empty where none is set or they are not here. */
    String parlons(String address) {
        Contact who=address==null?null:address(address);
        return who==null?"":who.parlons;
    }

    /** Every Parlons! address set here, by the address of the device it is on: what a menu reads its words from. */
    Map<String,String> parlonsBook() {
        Map<String,String> all=new HashMap<>();
        for(Contact one:addresses())if(!one.parlons.isEmpty())all.put(one.address,one.parlons);
        return all;
    }

    /** A person's Parlons! address as a card carries it to another device of yours, or null for a device never paired. */
    Parlons.Card parlonsCard(String address) {
        Contact who=address(address);
        if(who==null||!who.paired())return null;
        return new Parlons.Card(canonical(who.signing),who.parlons,who.parlonsDecided);
    }

    /** What became of a card from another device of yours. */
    enum ParlonsTaken{TAKEN,OLDER,UNKNOWN}

    /**
     * A Parlons! card from another device of yours: kept on every row of the person it is about, found by the key their
     * device signs with, where it was decided later than what is here. Somebody not known here is not made up from it.
     */
    ParlonsTaken takeParlons(Parlons.Card card) {
        if(card==null)return ParlonsTaken.UNKNOWN;
        List<String> rows;
        try{rows=everyAddressOf(java.util.Base64.getDecoder().decode(card.key));}catch(IllegalArgumentException notAKey){return ParlonsTaken.UNKNOWN;}
        if(rows.isEmpty())return ParlonsTaken.UNKNOWN;
        long had=0;
        for(String one:rows){Contact who=address(one);if(who!=null)had=Math.max(had,who.parlonsDecided);}
        if(!Parlons.later(card.decided,had))return ParlonsTaken.OLDER;
        ContentValues v=new ContentValues();v.put("parlons",card.address);v.put("parlonsDecided",card.decided);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(String one:rows)db.update("addresses",v,"address=?",new String[]{one});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        return ParlonsTaken.TAKEN;
    }

    // ---- the name we pick for a person or a device: see Called (decision 124) ---------------------------------------

    /**
     * The name we pick for a person, or none, and whether it is the one shown. {@code onlyHere} keeps it on this device.
     * Decided at {@code decided}. On every row their device is filed under. The name they share is left as it was, and
     * copied off the name the row shows the first time, so picking a name does not forget what they called themselves.
     */
    void setCalled(String address,String picked,boolean showPicked,boolean onlyHere,long decided) {
        Contact who=address(address);
        if(who==null)throw new IllegalStateException("That person is no longer in People and devices.");
        String ours=Called.clip(picked);
        boolean show=showPicked&&!ours.isEmpty();
        String shared=who.sharedName.isEmpty()?who.name:who.sharedName;
        ContentValues v=new ContentValues();
        v.put("sharedName",shared);v.put("picked",ours);v.put("showPicked",show?1:0);
        v.put("pickedHere",onlyHere?1:0);v.put("pickedAt",decided);
        v.put("name",Called.display(shared,ours,show));
        List<String> rows=who.paired()?everyAddressOf(who.signing):new ArrayList<>();
        if(!rows.contains(address))rows.add(address);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(String one:rows)db.update("addresses",v,"address=?",new String[]{one});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    /** The name we pick, as a card carries it, or null for a device never paired or never decided. */
    Called.Card calledCard(String address) {
        Contact who=address(address);
        if(who==null||!who.paired()||who.pickedAt<=0)return null;
        return new Called.Card(canonical(who.signing),who.picked,who.showPicked,who.pickedAt);
    }

    /** What became of a card from another device of yours. */
    enum CalledTaken{TAKEN,OLDER,KEPT_HERE,UNKNOWN}

    /**
     * A card from another device of yours: kept where it was decided later, on every row of that device. A name kept on
     * this device only is left as it is. Somebody not known here is not made up from it.
     */
    CalledTaken takeCalled(Called.Card card) {
        if(card==null)return CalledTaken.UNKNOWN;
        List<String> rows;
        try{rows=everyAddressOf(java.util.Base64.getDecoder().decode(card.key));}catch(IllegalArgumentException notAKey){return CalledTaken.UNKNOWN;}
        if(rows.isEmpty())return CalledTaken.UNKNOWN;
        boolean keptHere=false,older=false,wrote=false;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(String one:rows) {
                Contact who=address(one);
                if(who==null)continue;
                if(who.pickedHere&&who.pickedAt>0){keptHere=true;continue;}
                if(!Called.later(card.decided,who.pickedAt)){older=true;continue;}
                String shared=who.sharedName.isEmpty()?who.name:who.sharedName;
                ContentValues v=new ContentValues();
                v.put("sharedName",shared);v.put("picked",Called.clip(card.picked));
                v.put("showPicked",card.showPicked&&!Called.clip(card.picked).isEmpty()?1:0);
                v.put("pickedAt",card.decided);
                v.put("name",Called.display(shared,card.picked,card.showPicked));
                db.update("addresses",v,"address=?",new String[]{one});
                wrote=true;
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        if(wrote)return CalledTaken.TAKEN;
        if(keptHere)return CalledTaken.KEPT_HERE;
        if(older)return CalledTaken.OLDER;
        return CalledTaken.UNKNOWN;
    }

    // ---- backups -----------------------------------------------------------------------------------------

    /**
     * Everything, as one piece of text. Files are listed here by name, kind and size; the bytes travel
     * beside this in the backup itself, which is why a backup is now a zip rather than one file of text.
     */
    String backup() throws JSONException {
        JSONArray a=new JSONArray();
        try(Cursor c=getReadableDatabase().query("notes",null,null,null,null,null,"updated DESC")) {
            while(c.moveToNext()) {
                Note note=read(c,true);
                JSONObject written=note.json();
                // Its icon and its picture, which are in its row and so go where the row goes (decision 30).
                String icon=said(c,"icon",""),image=said(c,"image","");
                if(!icon.isEmpty())written.put("icon",icon);
                if(!image.isEmpty())written.put("image",image);
                // How strongly its colour lands here, where it has a strength of its own (decision 107): for a restore of
                // this pad, as its size is; an addition does not take it.
                if(Tint.toned(note.tone))written.put("tone",note.tone);
                // And when its look was decided (decision 108), so a restored pad weighs what arrives as it did.
                if(note.colourDecided>0)written.put("colourDecided",note.colourDecided);
                if(note.toneDecided>0)written.put("toneDecided",note.toneDecided);
                // And each tab's own lines and size (decision 349), for a restore of this pad as its own size is; a build from
                // before reads past it.
                TabLooks looks=tabLooksOf(note.id);
                if(!looks.isEmpty()) {
                    JSONObject tabs=new JSONObject();
                    for(Map.Entry<String,TabLooks.Look> one:looks.rows().entrySet()) {
                        JSONObject look=new JSONObject();
                        if(one.getValue().lines!=null)look.put("lines",one.getValue().lines.booleanValue());
                        if(one.getValue().rung!=null)look.put("rung",one.getValue().rung.intValue());
                        if(one.getValue().numbers!=null)look.put("numbers",true);
                        tabs.put(one.getKey(),look);
                    }
                    written.put("tabLooks",tabs);
                }
                JSONArray files=new JSONArray();
                // And the tab each is under, where it is not the first (decision 299); a build from before reads past it.
                Map<String,String> tabs=tabsOf(note.id);
                for(Held file:filesOf(Branch.Kind.PAGE,note.id)) {
                    JSONObject one=new JSONObject().put("id",file.id).put("name",file.name).put("kind",file.kind)
                        .put("bytes",file.bytes).put("added",file.added);
                    String tab=tabs.get(file.id);
                    if(tab!=null&&!tab.isEmpty())one.put("tab",tab);
                    files.put(one);
                }
                if(files.length()>0)written.put("files",files);
                a.put(written);
            }
        }
        // The shelves travel with what is on them. A backup of notes alone restores onto a phone that has
        // nowhere to put them: the collections they name would not exist, and the notes would be nowhere. Every
        // collection at every depth, each naming what it is in, with the files kept with it.
        JSONArray things=new JSONArray();
        try(Cursor c=getReadableDatabase().query("things",null,null,null,null,null,ORDINAL)) {
            while(c.moveToNext()) {
                JSONObject written=new JSONObject()
                    .put("id",c.getString(c.getColumnIndexOrThrow("id")))
                    .put("name",c.getString(c.getColumnIndexOrThrow("name")))
                    .put("parent",c.getString(c.getColumnIndexOrThrow("parent")))
                    .put("updated",c.getLong(c.getColumnIndexOrThrow("updated")))
                    .put("place",c.getLong(c.getColumnIndexOrThrow("ordinal")))
                    .put("colour",c.getInt(c.getColumnIndexOrThrow("tint")))
                    .put("archived",c.getInt(c.getColumnIndexOrThrow("archived"))==1)
                    .put("deleted",c.getInt(c.getColumnIndexOrThrow("binned"))==1);
                String icon=said(c,"icon",""),image=said(c,"image","");
                if(!icon.isEmpty())written.put("icon",icon);
                if(!image.isEmpty())written.put("image",image);
                int tone=(int)whole(c,"tone",Tint.USUAL);
                if(Tint.toned(tone))written.put("tone",tone);
                for(String decided:new String[]{"colourDecided","toneDecided"}){long at=whole(c,decided,0L);if(at>0)written.put(decided,at);}
                things.put(written);
            }
        }
        for(int at=0;at<things.length();at++) {
            JSONObject one=things.getJSONObject(at);
            JSONArray files=new JSONArray();
            for(Held file:filesOf(Branch.Kind.COLLECTION,one.getString("id")))
                files.put(new JSONObject().put("id",file.id).put("name",file.name).put("kind",file.kind)
                    .put("bytes",file.bytes).put("added",file.added));
            if(files.length()>0)one.put("files",files);
        }
        // And the files kept on Home - what came from other devices - which Home, having no row of its own, carries here.
        JSONArray home=new JSONArray();
        for(Held file:filesOf(Branch.Kind.COLLECTION,Things.HOME))
            home.put(new JSONObject().put("id",file.id).put("name",file.name).put("kind",file.kind)
                .put("bytes",file.bytes).put("added",file.added));
        return new JSONObject().put("app","mininotes.v1").put("version",1)
            .put("things",things).put("home",home).put("notes",a).toString(2);
    }

    /** Every file the backup should carry, so the writer knows what to put beside the text. */
    List<Held> everyFile() {
        List<Held> all=new ArrayList<>();
        // Not one gone for everybody, whose bytes went when it did (see Sleeve).
        try(Cursor c=getReadableDatabase().query("files",FILE_ROW,"gone=0",null,null,null,"added ASC")) {
            while(c.moveToNext())all.add(held(c));
        }
        return all;
    }

    /**
     * A backup read back in, either way a person might mean it.
     *
     * <p><b>Adding</b> keeps what is here and brings the backup's notes in beside it, as copies under ids of
     * their own — the same backup can be added twice and the first copy keeps its own files. Shelves are
     * reused where they already exist and made where they do not, so notes never land nowhere.
     *
     * <p><b>Replacing</b> is a restore: everything here goes and the pad becomes what the backup was, ids
     * included, so the sharing rules that pointed at those things still point at them. It happens in one
     * transaction — a restore that failed half way would be worse than the one it replaced.
     */
    int importBackup(String input,boolean replacing) throws JSONException {
        JSONObject root=new JSONObject(input);
        if(!root.getString("app").equals("mininotes.v1")||root.getInt("version")!=1)throw new JSONException("Unsupported backup");
        JSONArray a=root.getJSONArray("notes");if(a.length()>1000)throw new JSONException("Maximum 1,000 notes per import");
        // Collections at every depth, from a backup written since they nested; else a 0.1 backup's collections and
        // books, each book under its collection.
        JSONArray things=root.optJSONArray("things");
        JSONArray shelves=things!=null?null:root.optJSONArray("collections"), volumes=things!=null?null:root.optJSONArray("books");
        List<Note> incoming=new ArrayList<>();
        List<Held> arriving=new ArrayList<>();
        // The tab each note's file is under, by its id here, where the backup says one (decision 299).
        Map<String,String> tabbed=new HashMap<>();
        // Each note's icon and picture, written once the note is: {id, icon, picture as kept}.
        List<String[]> looks=new ArrayList<>();
        // Each note's tabs' own lines and size, by its id, for a restore only, as its own size is (decision 349).
        Map<String,TabLooks> tabLooks=new HashMap<>();
        for(int i=0;i<a.length();i++) {JSONObject o=a.getJSONObject(i);Note n=new Note();
            // A restore is the pad as it was, ids included; an addition is a copy, which needs its own.
            if(replacing&&!o.optString("id").isEmpty())n.id=o.getString("id");
            n.title=o.getString("title");n.body=o.getString("body");n.notebook=o.getString("tag");
            // A backup written before books existed lands in the first book rather than nowhere.
            n.book=o.optString("book",SchemaMigrations.FIRST_BOOK);
            n.pinned=o.getBoolean("pinned");n.deleted=o.getBoolean("deleted");n.updated=o.getLong("updated");
            // A backup written before pages could be dragged keeps its old order: newest first.
            n.place=o.optLong("place",-n.updated);
            n.archived=o.optBoolean("archived",false);
            n.colour=o.optInt("colour",Tint.NONE);
            // The size it was read at belongs to the pad it was read on: a restore is that pad, an addition is not.
            if(replacing)n.rung=Reading.stored(o.optLong("rung",Reading.NONE));
            if(replacing)n.lines=o.optBoolean("lines",true);
            JSONObject tabs=replacing?o.optJSONObject("tabLooks"):null;
            if(tabs!=null) {
                Map<String,TabLooks.Look> rows=new HashMap<>();
                for(java.util.Iterator<String> names=tabs.keys();names.hasNext();) {
                    String name=names.next();JSONObject look=tabs.optJSONObject(name);
                    if(look==null||name.length()>Sections.NAME_MOST)continue;
                    rows.put(name,new TabLooks.Look(look.has("lines")?look.optBoolean("lines",true):null,look.has("rung")?Reading.stored(look.optLong("rung",Reading.NONE)):null,look.optBoolean("numbers",false)));
                }
                TabLooks kept=TabLooks.from(rows);
                if(!kept.isEmpty())tabLooks.put(n.id,kept);
            }
            // And how strongly its colour landed there (decision 107), written once the note is: a save does not say it.
            if(replacing)n.tone=o.optInt("tone",Tint.USUAL);
            if(replacing){n.colourDecided=Math.max(0L,o.optLong("colourDecided",0L));n.toneDecided=Math.max(0L,o.optLong("toneDecided",0L));}
            n.revision=Math.max(0,o.optLong("revision",0));
            if(n.title.length()>NoteLimit.TITLE||n.body.length()>NoteLimit.NOTE||n.notebook.length()>40||n.updated<0)throw new JSONException("Invalid note limits");
            incoming.add(n);
            String icon=iconFrom(o.optString("icon","")),image=o.optString("image","");
            if(picture(image)==null)image="";
            if(!icon.isEmpty()||!image.isEmpty())looks.add(new String[]{n.id,icon,image});
            // A file is only a file of the note if its bytes came with the backup: a row pointing at
            // nothing would be a name you can tap and never open.
            files(o.optJSONArray("files"),n.id,Branch.Kind.PAGE,n.updated,replacing,arriving,tabbed);
        }
        // And the files kept with a collection, which stay with it: a collection is not copied by an addition.
        for(int i=0;things!=null&&i<things.length();i++) {
            JSONObject o=things.getJSONObject(i);
            String id=o.optString("id");
            if(id.isEmpty()||!replacing&&there("things",id))continue;
            files(o.optJSONArray("files"),id,Branch.Kind.COLLECTION,o.optLong("updated",System.currentTimeMillis()),replacing,arriving,tabbed);
        }
        // The files on Home, as copies where the backup is added, as they were where it replaces what is here.
        JSONArray home=root.optJSONArray("home");
        files(home,Things.HOME,Branch.Kind.COLLECTION,System.currentTimeMillis(),replacing,arriving,tabbed);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            if(replacing) {
                // A backup from before Home carried no files, and never said anything about the ones that came: those
                // are left as they are, as they were by every restore before, rather than lost to a backup that never held them.
                if(home==null)db.delete("files","NOT (note=? AND "+heldIs(Branch.Kind.COLLECTION)+")",new String[]{Things.HOME});
                else db.delete("files",null,null);
                db.delete("notes",null,null);
                // A backup carries no writers, so its notes are nobody's: none of what was here is drawn over them.
                db.delete("writers",null,null);
                // And every tab's look, which the backup's notes bring their own of.
                db.delete("tab_looks",null,null);
                // Collections and books are left as the move to things left them, unread: only things are what is here.
                db.delete("things",null,null);
            }
            for(int i=0;things!=null&&i<things.length();i++)shelf(db,things.getJSONObject(i),things.getJSONObject(i).optString("parent",Things.HOME),replacing);
            for(int i=0;shelves!=null&&i<shelves.length();i++)shelf(db,shelves.getJSONObject(i),Things.HOME,replacing);
            for(int i=0;volumes!=null&&i<volumes.length();i++)
                shelf(db,volumes.getJSONObject(i),volumes.getJSONObject(i).optString("collection",SchemaMigrations.FIRST_COLLECTION),replacing);
            // A backup from before the shelves travelled, restored onto a pad with none, still needs one: the first
            // collection, and the first one inside it, where a note that names no collection is.
            if(replacing&&(things==null||things.length()==0)&&(shelves==null||shelves.length()==0)) {
                long now=System.currentTimeMillis();
                for(String[] first:new String[][]{{SchemaMigrations.FIRST_COLLECTION,Things.HOME,"My notes"},
                        {SchemaMigrations.FIRST_BOOK,SchemaMigrations.FIRST_COLLECTION,"Notes"}}) {
                    ContentValues v=new ContentValues();
                    v.put("id",first[0]);v.put("parent",first[1]);v.put("kind","collection");v.put("name",first[2]);
                    v.put("made",now);v.put("updated",now);
                    db.insertWithOnConflict("things",null,v,SQLiteDatabase.CONFLICT_IGNORE);
                }
            }
            for(Note n:incoming)save(db,n);
            for(Note n:incoming)if(Tint.toned(n.tone)){ContentValues v=new ContentValues();v.put("tone",n.tone);db.update("notes",v,"id=?",new String[]{n.id});}
            for(Note n:incoming)if(n.colourDecided>0||n.toneDecided>0){ContentValues v=new ContentValues();v.put("colourDecided",n.colourDecided);v.put("toneDecided",n.toneDecided);db.update("notes",v,"id=?",new String[]{n.id});}
            for(String[] look:looks) {
                ContentValues v=new ContentValues();v.put("icon",look[1]);v.put("image",look[2]);
                db.update("notes",v,"id=?",new String[]{look[0]});
            }
            for(Held file:arriving)keep(db,file);
            for(Map.Entry<String,TabLooks> one:tabLooks.entrySet())writeTabLooks(db,one.getKey(),one.getValue());
            long tabsAt=System.currentTimeMillis();
            for(Map.Entry<String,String> one:tabbed.entrySet())
                db.execSQL("INSERT OR REPLACE INTO filetab(id,tab,at) VALUES(?,?,?)",new Object[]{one.getKey(),one.getValue(),tabsAt});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        sweep();
        return incoming.size();
    }

    /**
     * The files a backup lists for one thing, kept only where their bytes came with it: a row pointing at nothing
     * would be a name you can tap and never open. An addition gives each a new id, as it does the notes.
     */
    private void files(JSONArray kept,String with,Branch.Kind kind,long updated,boolean replacing,List<Held> arriving,Map<String,String> tabs) throws JSONException {
        for(int f=0;kept!=null&&f<kept.length();f++) {
            JSONObject file=kept.getJSONObject(f);
            String came=Attachment.idOf(Attachment.entry(file.optString("id")));
            if(came==null||!landingFor(came).isFile())continue;
            String id=replacing?came:UUID.randomUUID().toString();
            Held own=new Held(id,with,Attachment.named(file.optString("name")),
                Attachment.kind(file.optString("kind")),landingFor(came).length(),file.optLong("added",updated),kind);
            if(!landingFor(came).renameTo(fileFor(own.id)))continue;
            arriving.add(own);
            String tab=file.optString("tab","");
            if(kind==Branch.Kind.PAGE&&!tab.isEmpty()&&tab.length()<=Sections.NAME_MOST)tabs.put(own.id,tab);
        }
    }

    /**
     * One collection from a backup, wherever it sat. Replacing writes it as it was; adding leaves a collection that
     * is already here alone — the notes are the copies, not the shelves they sit on.
     */
    private void shelf(SQLiteDatabase db,JSONObject said,String parent,boolean replacing) throws JSONException {
        String id=said.optString("id");
        if(id.isEmpty())return;
        if(!replacing) {
            try(Cursor c=db.query("things",new String[]{"id"},"id=?",new String[]{id},null,null,null,"1")) {
                if(c.moveToFirst())return;
            }
        }
        String name=said.optString("name","Untitled");
        if(name.length()>80)name=name.substring(0,80);
        long updated=Math.max(0,said.optLong("updated",System.currentTimeMillis()));
        ContentValues v=new ContentValues();
        v.put("id",id);v.put("parent",home(parent)?Things.HOME:parent);v.put("kind","collection");v.put("name",name);
        v.put("made",updated);v.put("updated",updated);
        v.put("ordinal",said.optLong("place",-updated));
        v.put("tint",said.optInt("colour",Tint.NONE));
        // How strongly it lands belongs to the pad it was set on (decision 107): a restore is that pad, an addition is not.
        if(replacing&&Tint.toned(said.optInt("tone",Tint.USUAL)))v.put("tone",said.optInt("tone",Tint.USUAL));
        if(replacing)for(String decided:new String[]{"colourDecided","toneDecided"})v.put(decided,Math.max(0L,said.optLong(decided,0L)));
        v.put("archived",said.optBoolean("archived",false)?1:0);
        v.put("binned",said.optBoolean("deleted",false)?1:0);
        // Its icon and its picture, where the backup carries them: a picture that is not one is left out.
        String image=said.optString("image","");
        v.put("icon",iconFrom(said.optString("icon","")));v.put("image",picture(image)==null?"":image);
        if(db.insertWithOnConflict("things",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("Could not restore a folder");
    }
}
