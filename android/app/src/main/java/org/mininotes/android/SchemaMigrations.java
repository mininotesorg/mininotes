// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The ordered schema of the local notebook. An upgrade is a sequence of additive statements, never a
 * drop and recreate: an installed build must not lose notes because the schema moved. Holds no Android
 * types, so the version rules are unit tested without a device.
 */
final class SchemaMigrations {
    static final int VERSION=68;

    /** Every pad starts with one collection holding one book, so writing never begins with a decision. */
    static final String FIRST_COLLECTION="collection-first", FIRST_BOOK="book-first";

    private static final String NOTES_TABLE=
        "CREATE TABLE notes(id TEXT PRIMARY KEY,title TEXT NOT NULL,body TEXT NOT NULL,notebook TEXT NOT NULL,"
        +"pinned INTEGER NOT NULL,deleted INTEGER NOT NULL,updated INTEGER NOT NULL)";
    /** The list filters on deleted and orders by pinned then updated; a reverse index scan serves that directly. */
    private static final String VIEW_INDEX="CREATE INDEX IF NOT EXISTS notes_view ON notes(deleted,pinned,updated)";

    private static final String NOW="CAST(strftime('%s','now') AS INTEGER)*1000";
    private static final String COLLECTIONS="CREATE TABLE IF NOT EXISTS collections(id TEXT PRIMARY KEY,name TEXT NOT NULL,updated INTEGER NOT NULL)";
    private static final String BOOKS="CREATE TABLE IF NOT EXISTS books(id TEXT PRIMARY KEY,collection TEXT NOT NULL,name TEXT NOT NULL,updated INTEGER NOT NULL)";
    /** One row per address that a level is shared with. The primary key makes adding the same address twice a no-op. */
    private static final String SHARES="CREATE TABLE IF NOT EXISTS shares(scope TEXT NOT NULL,target TEXT NOT NULL,address TEXT NOT NULL,"
        +"mine INTEGER NOT NULL,added INTEGER NOT NULL,PRIMARY KEY(scope,target,address))";
    private static final String BOOK_COLUMN="ALTER TABLE notes ADD COLUMN book TEXT NOT NULL DEFAULT '"+FIRST_BOOK+"'";
    private static final String FIRST_COLLECTION_ROW="INSERT OR IGNORE INTO collections(id,name,updated) VALUES('"+FIRST_COLLECTION+"','My notes',"+NOW+")";
    private static final String FIRST_BOOK_ROW="INSERT OR IGNORE INTO books(id,collection,name,updated) VALUES('"+FIRST_BOOK+"','"+FIRST_COLLECTION+"','Notes',"+NOW+")";
    /** Addresses you share with, kept once so they are picked rather than pasted each time. */
    private static final String ADDRESSES="CREATE TABLE IF NOT EXISTS addresses(address TEXT PRIMARY KEY,name TEXT NOT NULL,"
        +"mine INTEGER NOT NULL,added INTEGER NOT NULL)";
    private static final String BOOKS_INDEX="CREATE INDEX IF NOT EXISTS books_collection ON books(collection)";
    private static final String PAGES_INDEX="CREATE INDEX IF NOT EXISTS notes_book ON notes(book,deleted,updated)";

    /**
     * The order the reader put things in, one number per row, smallest first. Seeded as the negative of
     * `updated` so an upgraded pad opens in exactly the order it closed in — newest first — and so anything
     * made later, which also starts at minus the clock, arrives at the top rather than at the end.
     */
    private static final String[] PLACES={
        "ALTER TABLE collections ADD COLUMN place INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN place INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN place INTEGER NOT NULL DEFAULT 0",
        "UPDATE collections SET place=-updated",
        "UPDATE books SET place=-updated",
        "UPDATE notes SET place=-updated",
        "CREATE INDEX IF NOT EXISTS notes_place ON notes(book,deleted,place)",
    };

    /**
     * Nothing is thrown away by surprise. A page already carried `deleted`, which now means the bin rather
     * than gone; collections and books gain the same, and all three gain `archived` for what is only put
     * away. Existing soft-deleted pages therefore turn up in the bin, which is where they belong.
     */
    private static final String[] AWAY={
        "ALTER TABLE collections ADD COLUMN archived INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN archived INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN archived INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE collections ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * The colour a single collection, book or page was given, as which colour rather than as a pixel value,
     * so it holds when the paper under it moves. 0 is no colour of its own, which is what everything starts
     * as and what an unknown number falls back to.
     */
    private static final String[] COLOURS={
        "ALTER TABLE collections ADD COLUMN colour INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN colour INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN colour INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * Which revision of which page reached which address. Maxima carries a message to a contact rather than
     * holding it for collection, so the sending side is the only place that can know what got through: a row
     * appears here when an address has received a page, and everything written after it is owed again.
     */
    private static final String[] OUTBOX={
        "CREATE TABLE IF NOT EXISTS sent(address TEXT NOT NULL,page TEXT NOT NULL,revision INTEGER NOT NULL,"
        +"at INTEGER NOT NULL,PRIMARY KEY(address,page))",
    };

    /**
     * Files kept with a note. The bytes live in the app's own folder, one file to a row; this table is what
     * says whose they are, what they were called and how big they are. They follow their note: putting it
     * away takes them with it, and deleting it for good deletes them for good.
     */
    private static final String[] FILES={
        "CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY,note TEXT NOT NULL,name TEXT NOT NULL,"
        +"kind TEXT NOT NULL,bytes INTEGER NOT NULL,added INTEGER NOT NULL,place INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS files_note ON files(note,place)",
    };

    /**
     * A file can be kept with a collection or a book as well as a note. The column the file already had
     * holds whichever one it belongs to; this says which kind that is. Everything already in the table was
     * kept with a note, which is what the default says, so nothing has to be moved.
     */
    private static final String[] FILES_ANYWHERE={
        "ALTER TABLE files ADD COLUMN held TEXT NOT NULL DEFAULT 'note'",
        "CREATE INDEX IF NOT EXISTS files_held ON files(held,note,place)",
    };

    /**
     * What a device you have paired with is, beyond an address: the keys to seal for it and to check it by,
     * and the name Maxima knows it under so a message can be handed to it. And, on a note, whether it came
     * from somebody else and which address it came from — a note of theirs is never written back to them.
     */
    private static final String[] PAIRED={
        "ALTER TABLE addresses ADD COLUMN contact TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN agreement TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN signing TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN theirs INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN origin TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN revision INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * Every version a note has had: what it said, when that was kept, and where it came from — this phone,
     * or an address that sent it. Nothing is ever overwritten out of existence: putting an old version back
     * writes a new one rather than erasing what happened in between, and a note two people wrote at once
     * keeps both sides here rather than choosing between them silently.
     */
    private static final String[] VERSIONS={
        "CREATE TABLE IF NOT EXISTS versions(id TEXT PRIMARY KEY,note TEXT NOT NULL,revision INTEGER NOT NULL,"
        +"at INTEGER NOT NULL,source TEXT NOT NULL,title TEXT NOT NULL,body TEXT NOT NULL)",
        "CREATE INDEX IF NOT EXISTS versions_note ON versions(note,at DESC)",
    };

    /**
     * A collection and a book can have come from somebody else, the same way a note already could, and a
     * shelf you were given has to be told apart from one you made. And what this phone will no longer take
     * in: unsubscribing cannot stop somebody sending - only they can decide that - but it can stop what
     * they send being put on the shelves, which is the part this phone owns.
     */
    private static final String[] SHARED_IN={
        "ALTER TABLE collections ADD COLUMN theirs INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE collections ADD COLUMN origin TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE books ADD COLUMN theirs INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN origin TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN writes INTEGER NOT NULL DEFAULT 0",
        "CREATE TABLE IF NOT EXISTS refused(address TEXT NOT NULL,target TEXT NOT NULL,"
        +"kind TEXT NOT NULL,at INTEGER NOT NULL,PRIMARY KEY(address,target))",
    };

    /**
     * An offer taken up, until the phone that made it answers.
     *
     * <p>An acceptance is one message to a phone that may be asleep, in a drawer, or being updated - and a
     * message to a node nobody is listening on is gone. Kept here instead, and said again every time this
     * app opens, until something arrives from them: otherwise accepting something works when the two
     * phones happen to be awake together and silently does nothing when they are not.
     */
    private static final String[] ACCEPTING={
        "CREATE TABLE IF NOT EXISTS accepting(address TEXT PRIMARY KEY,name TEXT NOT NULL,"
        +"scope TEXT NOT NULL,target TEXT NOT NULL,writes INTEGER NOT NULL,at INTEGER NOT NULL,"
        +"tries INTEGER NOT NULL DEFAULT 0)",
    };

    /**
     * A collection or a book can be a favourite, the way a note already could.
     *
     * <p>Notes have carried `pinned` since the first schema and nothing ever read it. It is what a
     * favourite is; the other two levels only lacked the column.
     */
    private static final String[] FAVOURITES={
        "ALTER TABLE collections ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0",
        "CREATE INDEX IF NOT EXISTS notes_recent ON notes(deleted,archived,updated)",
    };

    /**
     * Who has a thing, kept by everybody who has it.
     *
     * <p>A share was one row saying "this address may write": enough for one phone handing something out,
     * and not enough for a thing several people hold. It gains what it takes to be a membership that can
     * travel and be merged — the level rather than a yes or no, the device by the key it signs with
     * rather than by an address that moves, and when the decision was made, so that two people deciding at
     * once settle on the later decision rather than on whichever message arrived last.
     *
     * <p>Existing rows keep their meaning: what was "may write" becomes WRITE, and what was not becomes
     * READ. `changed` is seeded from when the row was added, so an old decision never outranks a new one.
     */
    private static final String[] MEMBERS={
        "ALTER TABLE shares ADD COLUMN level INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE shares ADD COLUMN changed INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE shares ADD COLUMN who TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE shares ADD COLUMN name TEXT NOT NULL DEFAULT ''",
        "UPDATE shares SET level=CASE WHEN mine=1 THEN 2 ELSE 1 END",
        "UPDATE shares SET changed=added WHERE changed=0",
    };

    /**
     * How long a thing waits after the writing stops before it goes.
     *
     * <p>Zero means "whatever the thing above says", so a collection can be set once and every book and
     * note in it follows; a negative number means it waits to be asked. Set on any of the three levels,
     * because a shopping list somebody is reading in a shop and a diary are not the same thing.
     */
    private static final String[] PAUSE={
        "ALTER TABLE collections ADD COLUMN pause INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE books ADD COLUMN pause INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN pause INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * What the network took, and nobody has yet said they have.
     *
     * <p>`sent` was written when the network took a message, and read as though somebody had received it.
     * Those are different events. From here on `sent` means what it was always read as — the far phone said
     * it has this — and this table holds the time in between: handed over, when, and how many times, so
     * that what was never answered can be tried again. Rows already in `sent` are left as they are: most
     * of them are true. Where one is not, it claims the far phone has more than it does - and a note now
     * says what it was written on top of, so the older of the two beliefs is the one a merge uses.
     */
    private static final String[] HANDED={
        "CREATE TABLE IF NOT EXISTS handed(address TEXT NOT NULL,page TEXT NOT NULL,revision INTEGER NOT NULL,"
        +"at INTEGER NOT NULL,tries INTEGER NOT NULL,PRIMARY KEY(address,page))",
    };

    /**
     * What two phones last both had, kept apart from what was last delivered.
     *
     * <p>`sent.revision` is the revision the far phone has said it received, and it is what the mark
     * shows. `agreed` is the revision at which its note and this one said the same thing, and it is what a
     * merge is made against. They were one number, and they are not one thing: a phone can receive a note,
     * put it together with its own, and end somewhere else. Nought for every row there is, which is "never
     * agreed": the first time two copies meet after this they are put together with nothing assumed, so
     * where they differ both keep everything, and where they are the same nothing happens at all.
     */
    private static final String[] AGREED={
        "ALTER TABLE sent ADD COLUMN agreed INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * What this phone itself may do with a thing another device shares with it.
     *
     * <p>Every member of a shared thing is written down in `shares` - except the phone doing the writing,
     * which leaves its own entry out, and has to: a row there is somebody to send to, and a phone that
     * wrote itself down sent itself its own notes. So its own standing had nowhere to live, and a phone
     * made an admin went on saying it could write, because whether it could write was the only thing about
     * itself it kept. Here, with when it was decided, so an older word never overrules a newer one.
     */
    private static final String[] STANDING={
        "CREATE TABLE IF NOT EXISTS standing(scope TEXT NOT NULL,target TEXT NOT NULL,level INTEGER NOT NULL,"
        +"changed INTEGER NOT NULL,PRIMARY KEY(scope,target))",
    };

    /**
     * Stopped for now, or left.
     *
     * <p>`refused` was one thing: what this phone has stopped taking in, which it can start again by
     * itself. Leaving is another. The others are told, the copy here becomes this phone's own, and only
     * being given the thing again brings it back - so what arrives late from somebody who has not heard
     * yet has to be told apart from an invitation that is newer than the leaving, and `at` is what it is
     * told apart by.
     */
    private static final String[] LEAVING={
        "ALTER TABLE refused ADD COLUMN gone INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * What was given at pairing time is what the offer said.
     *
     * <p>Since rows have had a level, the one thing that wrote a row without one was giving somebody a
     * thing off their code: `mine` went in as the offer said, `level` was left to the table's default,
     * and the default is <i>read</i>. Nothing read `mine` any more, so everybody given something that way
     * was a reader by the column everything reads - which showed nowhere while a reader could still write,
     * and would have made every such share read-only the day that stopped. Those rows, and only those,
     * say one thing in `mine` and another in `level`; they are made to agree with the offer, and dated from
     * when they were made, so that they can be outranked by a decision and not by any list that arrives.
     */
    private static final String[] GIVEN={
        "UPDATE shares SET level=2 WHERE level=1 AND mine=1",
        "UPDATE shares SET changed=added WHERE changed=0",
    };

    /**
     * What this device is carrying for others, sealed for somebody else: see {@link Courier}. One row per
     * sender, recipient, note and kind, so a newer revision replaces an older one; the bytes as text, since
     * nothing else here is kept as bytes. `tried` and `tries` say when it was last brought, and how often.
     */
    private static final String[] CARRIED={
        "CREATE TABLE IF NOT EXISTS carried(sender TEXT NOT NULL,recipient TEXT NOT NULL,page TEXT NOT NULL,"
        +"sort INTEGER NOT NULL,revision INTEGER NOT NULL,bytes TEXT NOT NULL,size INTEGER NOT NULL,"
        +"kept INTEGER NOT NULL,tried INTEGER NOT NULL DEFAULT 0,tries INTEGER NOT NULL DEFAULT 0,"
        +"PRIMARY KEY(sender,recipient,page,sort))",
    };

    /**
     * Files go with a shared note (see {@link Enclosure}). A file says which device it came from - empty for
     * one added here, which is every file there is so far - so that device's list can take out only what it
     * put in. What has gone up is remembered with where it is and the key that opens it, so it goes up once;
     * what somebody listed and is not here yet waits to be fetched, or was taken out here and is not fetched
     * back; who has said they have which file is written down, since only they can say so; and the newest
     * list taken from each device, so an older one arriving late changes nothing.
     */
    private static final String[] FILES_TRAVEL={
        "ALTER TABLE files ADD COLUMN origin TEXT NOT NULL DEFAULT ''",
        "CREATE TABLE IF NOT EXISTS published(id TEXT PRIMARY KEY,manifest TEXT NOT NULL,at INTEGER NOT NULL,"
        +"tried INTEGER NOT NULL DEFAULT 0,tries INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS incoming(id TEXT PRIMARY KEY,note TEXT NOT NULL,origin TEXT NOT NULL,"
        +"name TEXT NOT NULL,kind TEXT NOT NULL,bytes INTEGER NOT NULL,manifest TEXT NOT NULL,"
        +"tried INTEGER NOT NULL DEFAULT 0,tries INTEGER NOT NULL DEFAULT 0,declined INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS incoming_note ON incoming(note,origin)",
        "CREATE TABLE IF NOT EXISTS reached(id TEXT NOT NULL,address TEXT NOT NULL,has INTEGER NOT NULL DEFAULT 0,"
        +"at INTEGER NOT NULL,tells INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(id,address))",
        "CREATE TABLE IF NOT EXISTS listed(note TEXT NOT NULL,origin TEXT NOT NULL,at INTEGER NOT NULL,"
        +"PRIMARY KEY(note,origin))",
    };

    /**
     * What the PC holds for its owner's phones until they collect it: see {@link Home}. Sealed for the phone it
     * is for, so kept as it came, the bytes as text like everything else here. Named by the hash of the bytes,
     * which is what the phone says it has; who left it, who it is for, which note and revision, and how long
     * what is sealed inside is, are what the outside of it says, and are what lets a note sealed again replace
     * the copy it would otherwise pile on.
     */
    private static final String[] HELD={
        "CREATE TABLE IF NOT EXISTS held(id TEXT PRIMARY KEY,sender TEXT NOT NULL,recipient TEXT NOT NULL,"
        +"page TEXT NOT NULL,revision INTEGER NOT NULL,sealed INTEGER NOT NULL,bytes TEXT NOT NULL,size INTEGER NOT NULL,"
        +"kept INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS held_recipient ON held(recipient,kept)",
    };

    /**
     * Files sent straight to a device, belonging to no note (see {@link Drop}): one row per sending, either way -
     * who it is to or from, by the address the device is filed under, its name as it was then, where it stands,
     * which offer of it is the latest, and when it was last tried - and one per file in it. The id a sending
     * travels under is its own column, so one device's id can never land on another's sending. A file's bytes are
     * kept in the pad's own folder like an attachment's, sealed the same way, under an id made here; `theirs` is
     * the sender's name for it, `here` says the bytes are in, `relay` that its pieces are to go up to a relay.
     */
    private static final String[] TRANSFERS={
        "CREATE TABLE IF NOT EXISTS transfers(id TEXT PRIMARY KEY,wire TEXT NOT NULL,way TEXT NOT NULL,address TEXT NOT NULL,"
        +"name TEXT NOT NULL,state INTEGER NOT NULL,at INTEGER NOT NULL,revision INTEGER NOT NULL DEFAULT 1,"
        +"tried INTEGER NOT NULL DEFAULT 0,tries INTEGER NOT NULL DEFAULT 0,seen INTEGER NOT NULL DEFAULT 0)",
        "CREATE UNIQUE INDEX IF NOT EXISTS transfers_wire ON transfers(wire,address,way)",
        "CREATE TABLE IF NOT EXISTS transferred(id TEXT PRIMARY KEY,batch TEXT NOT NULL,theirs TEXT NOT NULL DEFAULT '',"
        +"name TEXT NOT NULL,kind TEXT NOT NULL,bytes INTEGER NOT NULL,manifest TEXT NOT NULL DEFAULT '',"
        +"here INTEGER NOT NULL DEFAULT 0,relay INTEGER NOT NULL DEFAULT 0,tried INTEGER NOT NULL DEFAULT 0,"
        +"tries INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS transferred_batch ON transferred(batch)",
    };

    /**
     * One person on every device they own (see {@link Persons}). A device of yours is filed with whose it is
     * (`person`), which device of yours told this one about it (`via`, empty for one paired here), whether it is
     * yours no longer (`gone`), and when its name was decided (`named`), so the later decision stands whichever
     * card arrives first. `persons` is one row per person known, with what they were known by before; it is for
     * the steps after this one, where somebody else's devices are known as one person too.
     */
    private static final String[] PERSONS={
        "ALTER TABLE addresses ADD COLUMN person TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN via TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN gone INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE addresses ADD COLUMN named INTEGER NOT NULL DEFAULT 0",
        "CREATE TABLE IF NOT EXISTS persons(id TEXT PRIMARY KEY,name TEXT NOT NULL DEFAULT '',changed INTEGER NOT NULL DEFAULT 0,"
        +"aliases TEXT NOT NULL DEFAULT '',mine INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS addresses_person ON addresses(person)",
    };

    /**
     * The size one note is read at (see {@link Reading}): which rung of the ladder, kept on this device as its
     * colour is and never sent anywhere. -1 is none of its own, which is what every note already here starts
     * as, so each is read at the size it always was.
     */
    private static final String[] RUNGS={
        "ALTER TABLE notes ADD COLUMN rung INTEGER NOT NULL DEFAULT -1",
    };

    /**
     * Who wrote what in each note (see {@link Writers}), and the colour each writer is drawn in: kept on this device
     * and never sent anywhere, beside the notes rather than in their rows, so nothing that reads or sends a note sees
     * it. A note with no row here is nobody's, which is what every note already here starts as: drawn as it always was.
     * The trace names the text the runs are about, so runs that no longer fit their note are never drawn over it.
     */
    private static final String[] WRITERS={
        "CREATE TABLE IF NOT EXISTS writers(note TEXT PRIMARY KEY,runs TEXT NOT NULL DEFAULT '',trace TEXT NOT NULL DEFAULT '')",
        "CREATE TABLE IF NOT EXISTS inks(writer TEXT PRIMARY KEY,colour INTEGER NOT NULL DEFAULT 0)",
    };

    /**
     * Notes and collections, nested as deep as anybody likes (see {@link Things} and docs/HOME.md).
     *
     * <p>Three fixed levels become two kinds of thing. Every collection and every book becomes a row here, under
     * its own id: a collection under {@link Things#HOME}, a book under the collection it was in - with its name,
     * colour, place, favourite, bin and archive flags, where it came from and how long it waits. Nothing moves and
     * nothing is deleted: `collections` and `books` stay as they were, and are not read again. A note keeps its
     * place in the tree in its own row, where everything that reads a note already looks (decision 8): its `book`
     * is now whichever collection it is in. What a note gains is what the new Home shows of it - an icon, a
     * picture, a place in the dock - none of which it has yet. The first favourites on the shelves go into the
     * dock, in the order the Favourites place listed them: collections, then books, then notes, each by place.
     * And a file kept with a book is kept with a collection, which that book now is.
     */
    private static final String THINGS_TABLE="CREATE TABLE IF NOT EXISTS things(id TEXT PRIMARY KEY,parent TEXT NOT NULL,"
        +"kind TEXT NOT NULL DEFAULT 'collection',name TEXT NOT NULL DEFAULT '',icon TEXT NOT NULL DEFAULT '',"
        +"image TEXT NOT NULL DEFAULT '',tint INTEGER NOT NULL DEFAULT 0,ordinal INTEGER NOT NULL DEFAULT 0,"
        +"favourite INTEGER NOT NULL DEFAULT 0,dock INTEGER NOT NULL DEFAULT 0,archived INTEGER NOT NULL DEFAULT 0,"
        +"binned INTEGER NOT NULL DEFAULT 0,theirs INTEGER NOT NULL DEFAULT 0,origin TEXT NOT NULL DEFAULT '',"
        +"pause INTEGER NOT NULL DEFAULT 0,revision INTEGER NOT NULL DEFAULT 0,made INTEGER NOT NULL DEFAULT 0,"
        +"updated INTEGER NOT NULL DEFAULT 0,gone INTEGER NOT NULL DEFAULT 0)";
    /** A live favourite, as the dock is filled from: on the shelves, neither binned nor archived. */
    private static final String LIVE_THING="favourite=1 AND binned=0 AND archived=0";
    private static final String[] THINGS={
        THINGS_TABLE,
        "CREATE INDEX IF NOT EXISTS things_parent ON things(parent,binned,archived,ordinal)",
        // Or ignore: a collection and a book under one id would lose one of them here, and the counts taken
        // around this step (see NoteStore.onUpgrade) refuse the whole step if that happens.
        "INSERT OR IGNORE INTO things(id,parent,kind,name,tint,ordinal,favourite,archived,binned,theirs,origin,pause,made,updated)"
            +" SELECT id,'"+Things.HOME+"','collection',name,colour,place,pinned,archived,deleted,theirs,origin,pause,updated,updated FROM collections",
        "INSERT OR IGNORE INTO things(id,parent,kind,name,tint,ordinal,favourite,archived,binned,theirs,origin,pause,made,updated)"
            +" SELECT id,collection,'collection',name,colour,place,pinned,archived,deleted,theirs,origin,pause,updated,updated FROM books",
        "ALTER TABLE notes ADD COLUMN icon TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN image TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN dock INTEGER NOT NULL DEFAULT 0",
        "UPDATE files SET held='collection' WHERE held='book'",
        // The dock's first fill: each live favourite counted after every one that comes before it - a collection
        // on Home before one inside another, then by place, then by id so that no two ever tie.
        "UPDATE things SET dock=(SELECT COUNT(*) FROM things o WHERE o."+LIVE_THING.replace(" AND "," AND o.")
            +" AND ((o.parent<>'"+Things.HOME+"')<(things.parent<>'"+Things.HOME+"')"
            +" OR ((o.parent<>'"+Things.HOME+"')=(things.parent<>'"+Things.HOME+"')"
            +" AND (o.ordinal<things.ordinal OR (o.ordinal=things.ordinal AND o.id<=things.id))))) WHERE "+LIVE_THING,
        "UPDATE notes SET dock=(SELECT COUNT(*) FROM things WHERE "+LIVE_THING+")+(SELECT COUNT(*) FROM notes o"
            +" WHERE o.pinned=1 AND o.deleted=0 AND o.archived=0 AND (o.place<notes.place OR (o.place=notes.place AND o.id<=notes.id)))"
            +" WHERE pinned=1 AND deleted=0 AND archived=0",
        "UPDATE things SET dock=0 WHERE dock>"+Things.DOCK_PHONE,
        "UPDATE notes SET dock=0 WHERE dock>"+Things.DOCK_PHONE,
    };

    /** The version the notebook is at just before collections and books become things. */
    static final int BEFORE_THINGS=29;
    /** What the move to things must leave as it found it, by name, in the order the counts below are taken. */
    static final String[] COUNTED={"collections and books","notes","files","shares","favourites","binned","archived"};
    /** Counted at {@link #BEFORE_THINGS}. */
    static final String[] COUNT_BEFORE={
        "SELECT (SELECT COUNT(*) FROM collections)+(SELECT COUNT(*) FROM books)",
        "SELECT COUNT(*) FROM notes",
        "SELECT COUNT(*) FROM files",
        "SELECT COUNT(*) FROM shares",
        "SELECT (SELECT COUNT(*) FROM collections WHERE pinned=1)+(SELECT COUNT(*) FROM books WHERE pinned=1)+(SELECT COUNT(*) FROM notes WHERE pinned=1)",
        "SELECT (SELECT COUNT(*) FROM collections WHERE deleted=1)+(SELECT COUNT(*) FROM books WHERE deleted=1)+(SELECT COUNT(*) FROM notes WHERE deleted=1)",
        "SELECT (SELECT COUNT(*) FROM collections WHERE archived=1)+(SELECT COUNT(*) FROM books WHERE archived=1)+(SELECT COUNT(*) FROM notes WHERE archived=1)",
    };
    /** The same things counted just after the step to things, and nothing later. */
    static final String[] COUNT_AFTER={
        "SELECT COUNT(*) FROM things",
        "SELECT COUNT(*) FROM notes",
        "SELECT COUNT(*) FROM files",
        "SELECT COUNT(*) FROM shares",
        "SELECT (SELECT COUNT(*) FROM things WHERE favourite=1)+(SELECT COUNT(*) FROM notes WHERE pinned=1)",
        "SELECT (SELECT COUNT(*) FROM things WHERE binned=1)+(SELECT COUNT(*) FROM notes WHERE deleted=1)",
        "SELECT (SELECT COUNT(*) FROM things WHERE archived=1)+(SELECT COUNT(*) FROM notes WHERE archived=1)",
    };

    /**
     * Received files are kept on Home (docs/HOME.md, step 2 and decision 6). The drop box kept them in a place of its
     * own, in no note; with the drop box gone, every received file that is here becomes a file kept on Home under the
     * same id - its bytes are already in the shed under that id, so nothing is copied - saying which device it came
     * from, when it came, and whether it is new: new where nobody has looked at its sending yet, as the drop box's
     * count said. Its row among the sendings is not deleted but marked as moved: the sending stays behind it to answer
     * the device that sent it if it offers again, and from here nothing lists it or keeps its bytes for it.
     */
    private static final String RECEIVED_HERE="FROM transferred f JOIN transfers t ON t.id=f.batch WHERE t.way='in' AND f.here=1";
    private static final String[] HOME_FILES={
        "ALTER TABLE files ADD COLUMN fresh INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE transferred ADD COLUMN moved INTEGER NOT NULL DEFAULT 0",
        "INSERT OR IGNORE INTO files(id,note,name,kind,bytes,added,place,held,origin,fresh)"
            +" SELECT f.id,'"+Things.HOME+"',f.name,f.kind,f.bytes,t.at,-t.at,'collection',t.address,CASE WHEN t.seen=0 THEN 1 ELSE 0 END "
            +RECEIVED_HERE+" AND f.moved=0",
        // Only where its file on Home is there: a row ignored above is left unmoved, and the counts below refuse the step.
        "UPDATE transferred SET moved=1 WHERE here=1 AND moved=0 AND batch IN (SELECT id FROM transfers WHERE way='in')"
            +" AND id IN (SELECT id FROM files WHERE note='"+Things.HOME+"' AND held='collection')",
    };

    /** The version the notebook is at just before received files move to Home. */
    static final int BEFORE_HOME_FILES=30;
    /** What that move must leave as it found it: every received file here, now on Home; one file row more for each; as many new. */
    static final String[] COUNTED_HOME={"received files","files","new"};
    static final String[] COUNT_BEFORE_HOME={
        "SELECT COUNT(*) "+RECEIVED_HERE,
        "SELECT (SELECT COUNT(*) FROM files)+(SELECT COUNT(*) "+RECEIVED_HERE+")",
        "SELECT COUNT(*) "+RECEIVED_HERE+" AND t.seen=0",
    };
    static final String[] COUNT_AFTER_HOME={
        "SELECT COUNT(*) "+RECEIVED_HERE+" AND f.moved=1 AND f.id IN (SELECT id FROM files WHERE note='"+Things.HOME+"' AND held='collection')",
        "SELECT COUNT(*) FROM files",
        "SELECT COUNT(*) FROM files WHERE note='"+Things.HOME+"' AND fresh=1",
    };

    /**
     * A step that moves something, and so counts what it must leave as it found it, before and after, inside the
     * upgrade's own transaction (see NoteStore.onUpgrade and docs/HOME.md, decision 11): any difference refuses the
     * whole upgrade, which leaves the notebook where it was for the build before to open.
     */
    static final class Checked {
        /** The version the step starts from, and what is said when it is refused and when it is done. */
        final int from; final String refused,done; final String[] counted,before,after;
        Checked(int from,String refused,String done,String[] counted,String[] before,String[] after) {
            this.from=from;this.refused=refused;this.done=done;this.counted=counted;this.before=before;this.after=after;
        }
    }
    static final List<Checked> CHECKED=List.of(
        // What is said when refused is one sentence per step, in the language in use: {0} what differs, {1} the build that opens it.
        new Checked(BEFORE_THINGS,"The notebook could not be moved to notes and collections: {0}. Nothing was changed; {1} still opens it.","moved to notes and collections",
            COUNTED,COUNT_BEFORE,COUNT_AFTER),
        new Checked(BEFORE_HOME_FILES,"The received files could not be moved to Home: {0}. Nothing was changed; {1} still opens it.","received files moved to Home",
            COUNTED_HOME,COUNT_BEFORE_HOME,COUNT_AFTER_HOME));

    /** Which build opens a notebook left at this version, for the words a refused upgrade ends with. */
    static String stillOpens(int version) {
        return version<=BEFORE_THINGS?"Mininotes 0.1.041":version<=BEFORE_HOME_FILES?"Mininotes 0.2.001":"the Mininotes before this one";
    }

    /** What differs between the counts before and after, said by name and number; null where nothing does. */
    static String differs(long[] before,long[] after){return differs(COUNTED,before,after);}

    static String differs(String[] names,long[] before,long[] after) {
        if(before==null||after==null||before.length!=names.length||after.length!=names.length)
            return Say.t("the counts could not be taken");
        StringBuilder said=new StringBuilder();
        for(int at=0;at<names.length;at++)
            // Each count said whole in the language in use, its name too: these words go on the refusal's screen.
            if(before[at]!=after[at])said.append(said.length()==0?"":", ").append(Say.t("{0} {1} became {2}",Say.t(names[at]),before[at],after[at]));
        return said.length()==0?null:said.toString();
    }

    /** The counts as one line for a log: numbers only, never a name or a word of a note. */
    static String counted(long[] counts){return counted(COUNTED,counts);}

    static String counted(String[] names,long[] counts) {
        StringBuilder said=new StringBuilder();
        for(int at=0;at<names.length&&counts!=null&&at<counts.length;at++)
            said.append(at==0?"":", ").append(names[at]).append(' ').append(counts[at]);
        return said.toString();
    }

    /**
     * Where each icon stands on its grid, on this device (see {@link Layout}; docs/HOME.md, decision 39). The owner asked to
     * move things freely on Home, not have them sorted one after the other: a note, a collection and a file each keep
     * the cell they were put in, as one number, row by {@link Layout#WIDEST} and column. Every row already here starts
     * with none, which is drawn exactly as the grid was drawn before - one after the other, in the owner's order - until
     * something on that grid is first moved.
     */
    private static final String[] CELLS={
        "ALTER TABLE things ADD COLUMN cell INTEGER NOT NULL DEFAULT -1",
        "ALTER TABLE notes ADD COLUMN cell INTEGER NOT NULL DEFAULT -1",
        "ALTER TABLE files ADD COLUMN cell INTEGER NOT NULL DEFAULT -1",
    };

    /**
     * Which page of Home each icon stands on, on this device (see {@link Layout#pages}; docs/HOME.md, decisions 45-50):
     * Home is pages in every direction now, and a cell is a cell on a page. Every row already here has none, which
     * {@link Layout#pages} reads as the one long grid it was - the centre page while it fits, the pages below for the rest.
     */
    private static final String[] PAGES={
        "ALTER TABLE things ADD COLUMN page INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN page INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN page INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * A note's writing lines, shown or not, on this device (the owner, 2026-10-03: "display the writing lines or not in the
     * background of the notes, just as we are able to change the colours"), kept beside its colour and never sent; and the
     * name and kind of what an accepted code is bringing, so it stands on Home as waiting from the moment it is accepted.
     */
    private static final String[] WAITING_LINES={
        "ALTER TABLE notes ADD COLUMN lines INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE accepting ADD COLUMN what TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE accepting ADD COLUMN kind TEXT NOT NULL DEFAULT ''",
    };

    /**
     * Two things of this device's own, never sent (the owner, 2026-10-03). Where a note or a collection is shown here when
     * that is not where it is: a thing somebody shares stays where the sharing has it, linked as before, and is shown
     * wherever this person put it ("in the background they must stay linked, but visually the user needs to be able to put
     * all its assets, shared or not, wherever he wants"). And a look of its own - an icon or a picture - that only this
     * device shows, beside the one everybody sees ("set the icon of a note individually or for everybody when shared").
     */
    private static final String[] SHOWN_MINE={
        "ALTER TABLE notes ADD COLUMN shown TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE things ADD COLUMN shown TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN myicon TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN myimage TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE things ADD COLUMN myicon TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE things ADD COLUMN myimage TEXT NOT NULL DEFAULT ''",
    };

    /**
     * The colour each person chose for themselves, as their notes said it, and when they chose it (the owner, 2026-10-03:
     * "each participant should be able to pick an individual writing colour and everyone should see all others' writing
     * colour"). A colour given to somebody on this device stays in {@code inks} and wins over this. This device's own
     * choice is kept here too, under {@link Writers#ME}, with when it was made, so the owner's devices take the newer.
     */
    private static final String[] SAID_INKS={
        "CREATE TABLE IF NOT EXISTS said_inks(writer TEXT PRIMARY KEY,colour INTEGER NOT NULL,at INTEGER NOT NULL)",
    };

    /**
     * Temp and Recent (the owner, 2026-10-03): when a note or a collection is to be gone, for everybody who has it (0 for
     * never), which travels with a note; and when it was last opened here, which does not.
     */
    private static final String[] TEMP_RECENT={
        "ALTER TABLE notes ADD COLUMN until INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN until INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN touched INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN touched INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * A file in a place, as a note can be (the owner, 2026-10-04: "please build everything"; decision 87): put away (1 the
     * archive, 2 the bin), to be gone at a time (0 never), and starred (when, 0 never). This device's own, as where a thing
     * is put is: a list that travels says nothing of them.
     */
    private static final String[] FILE_PLACES={
        "ALTER TABLE files ADD COLUMN away INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN until INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN starred INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * A file shared on its own, like a note (the owner, 2026-10-04: "a picture or any file kept loose in a collection or on
     * Home should be shareable like a note"; decision 92): whether it came from somebody, its own revision, which its
     * sleeve travels under, and whether its owner deleted it for everybody, kept hidden until everybody has heard (see
     * {@link Sleeve}); and where this device shows one that arrived ("Shared with me", or as the owner set it), as a note's
     * shown is. And a file waited for on its own, kept on Home when it comes rather than with a note or a collection.
     */
    private static final String[] FILE_SHARING={
        "ALTER TABLE files ADD COLUMN theirs INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN revision INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN gone INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN shown TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE incoming ADD COLUMN alone INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * A file shared on its own, written in (the owner, 2026-10-04: "please now take care of the ones not done yet"; decision
     * 93): when its name was last chosen and when its bytes were last replaced, by whoever did it, so the later of two always
     * stands everywhere whichever arrives first; the revision at which this device last changed it itself, which a writer
     * owes everybody on it until they answer; and, for one waited for, whose it is as its sleeve names it, and whether it is
     * a new version of a file here, which replaces it only once it is fetched.
     */
    private static final String[] FILE_VERSIONS={
        "ALTER TABLE files ADD COLUMN named INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN replaced INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN changed INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE incoming ADD COLUMN owner TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE incoming ADD COLUMN replaces INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * A file let go on Temp on another of this owner's devices (decision 95): when it is to be gone, kept with its fetch
     * until it is here, then given to the file.
     */
    private static final String[] TEMP_FILES={
        "ALTER TABLE incoming ADD COLUMN until INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * People in groups (the owner, 2026-10-05; decision 100; see {@link Groups}): each group with when it was named or
     * deleted; who is in it, by the key their device signs with, and when they were put in or taken out; and every thing
     * given to a group, with its level and when, GONE where it was taken away and never deleted, as `shares` keeps its
     * rows. And the group a person's rule came from, empty for one given to them on their own: a rule a group made is
     * taken away when the group is, and a rule given directly never is.
     */
    private static final String[] GROUPS={
        "CREATE TABLE IF NOT EXISTS groups(id TEXT PRIMARY KEY,name TEXT NOT NULL,decided INTEGER NOT NULL,gone INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS members(grp TEXT NOT NULL,signing TEXT NOT NULL,decided INTEGER NOT NULL,gone INTEGER NOT NULL DEFAULT 0,"
        +"PRIMARY KEY(grp,signing))",
        "CREATE TABLE IF NOT EXISTS group_shares(grp TEXT NOT NULL,scope TEXT NOT NULL,target TEXT NOT NULL,level TEXT NOT NULL,"
        +"decided INTEGER NOT NULL,PRIMARY KEY(grp,scope,target))",
        "ALTER TABLE shares ADD COLUMN grp TEXT NOT NULL DEFAULT ''",
    };

    /**
     * A person's Parlons! address (the owner, 2026-10-05; decision 101; see {@link Parlons}), on their card here, and when
     * it was decided, so the later of two decisions stands on every device of the owner's: nobody has one yet.
     */
    private static final String[] PARLONS={
        "ALTER TABLE addresses ADD COLUMN parlons TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN parlonsDecided INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * How strongly a thing's colour lands, the thing's own (the owner, 2026-10-06: "the color intensity applies to the
     * whole app, it should be specific to the elements selected"; decision 107): which tone of {@link Tint#TONES}, beside
     * its colour, or -1 for the usual one, which is what every note and every folder there is starts with, so nothing
     * changes its look. Kept on this device as a note's size is: never sent, and put back only by a restore of this pad.
     */
    private static final String[] TONES={
        "ALTER TABLE notes ADD COLUMN tone INTEGER NOT NULL DEFAULT -1",
        "ALTER TABLE things ADD COLUMN tone INTEGER NOT NULL DEFAULT -1",
    };

    /**
     * When a thing's colour and when its strength were last decided, anywhere (the owner, 2026-10-06: "when sharing everything
     * should travel, then on the other device it can be set individually"; decision 108): both travel with the thing, and on
     * arrival the later decision wins, so a device that sets its own afterwards keeps it. 0 for never decided, which is every
     * note and every folder there is: nothing that arrives without a decision changes anybody's look.
     */
    private static final String[] LOOK_DECIDED={
        "ALTER TABLE notes ADD COLUMN toneDecided INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN toneDecided INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN colourDecided INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN colourDecided INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * Something another person shares with me for the first time waits for my answer (the owner, 2026-10-06: "When someone
     * shares something with me, I need an alert, a pop-up at first telling me, and it should go in Shared with me, and there I
     * should have an accept or refuse"; decision 109). Whether a note, a folder, a file or a file still coming was accepted
     * here: 1 for every row there is, so the upgrade asks nothing, and 0 only for what arrives new from somebody else and lands
     * on Home. And, on the sender's side, who refused what they shared, with the few words they sent, if any, and whether the
     * owner has seen it said.
     */
    private static final String[] ACCEPTED={
        "ALTER TABLE notes ADD COLUMN accepted INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE things ADD COLUMN accepted INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE files ADD COLUMN accepted INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE incoming ADD COLUMN accepted INTEGER NOT NULL DEFAULT 1",
        "CREATE TABLE IF NOT EXISTS refusals(address TEXT NOT NULL,target TEXT NOT NULL,kind TEXT NOT NULL,name TEXT NOT NULL DEFAULT '',"
        +"words TEXT NOT NULL DEFAULT '',at INTEGER NOT NULL,PRIMARY KEY(address,target))",
    };

    /**
     * A note or folder set to send a help request the moment it opens (the owner, 2026-10-06: "could we even make it that if
     * one note is open, it sends a help request to a contact with the phone location, all this of course fully secretly?";
     * decision 113). For an ordinary note or folder the setting lives here, in the notebook: whether it is on (0 for every
     * note and every folder there is, so nothing sends by the upgrade), the addresses it goes to, newline between, and the
     * few words the owner wrote. Kept on this device only, as a thing's strength is: never sent, so a forensic look at the
     * phone's data can find it. A private note or folder keeps the same inside the vault instead, where nothing outside shows
     * it (decision 111); never here.
     */
    private static final String[] HELP={
        "ALTER TABLE notes ADD COLUMN helpOnOpen INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN helpOnOpen INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN helpTo TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE things ADD COLUMN helpTo TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE notes ADD COLUMN helpWords TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE things ADD COLUMN helpWords TEXT NOT NULL DEFAULT ''",
    };

    /**
     * The name a person or a device shares, and the name we pick for them (the owner, 2026-10-07: "we should see the name
     * they share, the name we pick"). Empty for every device already here, so the name the row already has stays the one
     * they share until a name is picked. Showing the picked name is off, and a picked name is for all of this owner's
     * devices, until somebody says this device only.
     */
    private static final String[] CALLED={
        "ALTER TABLE addresses ADD COLUMN sharedName TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN picked TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN showPicked INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE addresses ADD COLUMN pickedHere INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE addresses ADD COLUMN pickedAt INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * Brief messages to and from people paired here, for the Inbox (decision 145): each kept by its own id, so one that
     * arrives twice is kept once; whether it went out or came in; its kind, words and any Parlons! address it carries; when;
     * whether its far end said it has it, whether it was seen here, and how often and when it was last handed on.
     */
    private static final String[] MESSAGES={
        "CREATE TABLE IF NOT EXISTS messages(id TEXT PRIMARY KEY, address TEXT NOT NULL, outgoing INTEGER NOT NULL, "
            +"kind INTEGER NOT NULL, words TEXT NOT NULL DEFAULT '', parlons TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL, "
            +"delivered INTEGER NOT NULL DEFAULT 0, seen INTEGER NOT NULL DEFAULT 0, tries INTEGER NOT NULL DEFAULT 0, "
            +"handedAt INTEGER NOT NULL DEFAULT 0)",
        "CREATE INDEX IF NOT EXISTS messages_by_address ON messages(address, at)",
        // What is this person's own, kept here and nowhere else: their Parlons! address, to answer when somebody asks for it.
        "CREATE TABLE IF NOT EXISTS mine(key TEXT PRIMARY KEY, value TEXT NOT NULL)",
    };

    /**
     * A person's picture (decision 158): the one they gave, which travels from them and wears the time it was decided, and
     * one picked for them on this device, which never travels and is worn over theirs. Base64 text of a {@link Thumb}.
     */
    private static final String[] FACES={
        "ALTER TABLE addresses ADD COLUMN face TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE addresses ADD COLUMN faceDecided INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE addresses ADD COLUMN faceHere TEXT NOT NULL DEFAULT ''",
    };

    /**
     * Notes and folders kept as files on this device too (decision 162): for each, where on the disk, the hash and the time of
     * the file as last written or taken in and the note's revision then, header lines another editor keeps there (for a
     * folder, its name then), the folder kept on disk it is kept under, and why it was lost where it was. This device's own: a path means nothing elsewhere, and none of it is ever sent.
     */
    private static final String[] ON_DISK={
        "CREATE TABLE IF NOT EXISTS ondisk(id TEXT PRIMARY KEY, kind TEXT NOT NULL DEFAULT 'note', path TEXT NOT NULL, "
            +"hash TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL DEFAULT 0, revision INTEGER NOT NULL DEFAULT 0, head TEXT NOT NULL DEFAULT '', "
            +"under TEXT NOT NULL DEFAULT '', lost TEXT NOT NULL DEFAULT '')",
    };

    /**
     * The dock on its own, no longer the first favourites (the owner, 2026-10-18: "add to the dock ... independent of add to
     * the favourites even if at first everything added to the favourite should be added to the dock"; decision 190): its
     * order on this device, never sent. Filled with every live favourite, the dock's own first, then the rest as they were.
     */
    private static final String[] DOCKED={
        "ALTER TABLE things ADD COLUMN docked INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE notes ADD COLUMN docked INTEGER NOT NULL DEFAULT 0",
        "UPDATE things SET docked=CASE WHEN dock>0 THEN dock ELSE 100000 END WHERE favourite=1",
        "UPDATE notes SET docked=CASE WHEN dock>0 THEN dock ELSE 100000 END WHERE pinned=1",
    };

    /**
     * Stamps on Minima through Integritas (decision 199): what was stamped here, by its fingerprint and when; and this
     * device's own secrets, an Integritas key, kept in the notebook so they are as locked as it is, and never in a backup.
     */
    private static final String[] STAMPS={
        "CREATE TABLE IF NOT EXISTS stamps(id TEXT PRIMARY KEY, kind TEXT NOT NULL, hash TEXT NOT NULL, at INTEGER NOT NULL, request TEXT NOT NULL DEFAULT '')",
        "CREATE TABLE IF NOT EXISTS secrets(name TEXT PRIMARY KEY, value TEXT NOT NULL)",
    };

    /**
     * A help request is set inside a private space alone now (decision 201): one set on an ordinary note or folder is taken
     * away, and with it the trace it left in the notebook.
     */
    private static final String[] HELP_PRIVATE_ONLY={
        "UPDATE notes SET helpOnOpen=0, helpTo='', helpWords='' WHERE helpOnOpen<>0 OR helpTo<>'' OR helpWords<>''",
        "UPDATE things SET helpOnOpen=0, helpTo='', helpWords='' WHERE helpOnOpen<>0 OR helpTo<>'' OR helpWords<>''",
    };

    /** Where on Minima a stamp was found, kept with it once a verification finds it (decision 203). */
    private static final String[] STAMP_FOUND={
        "ALTER TABLE stamps ADD COLUMN block INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE stamps ADD COLUMN txpow TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE stamps ADD COLUMN recorded TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE stamps ADD COLUMN name TEXT NOT NULL DEFAULT ''",
    };

    /**
     * A note's file taken out on one device is taken out of the note everywhere (decision 206): one this device let go because
     * that device said so is marked, so that device putting it back brings it back here too.
     */
    private static final String[] TAKEN_OUT={
        "ALTER TABLE incoming ADD COLUMN taken INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * Every stamp on Minima kept, each its own row (the owner, 2026-10-19: "all stamped versions of the notes should be easily
     * retrievable"; decision 218): what was stamped and when, how far it is (waiting for Minima, confirmed, or not seen in
     * time), how often it was looked for, where on Minima it landed, and for a note the exact text whose fingerprint went,
     * so that version can be read again and put back. The stamps table stays as it was; what it holds is copied here.
     */
    private static final String[] STAMPED={
        "CREATE TABLE IF NOT EXISTS stamped(n INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL DEFAULT '', "
            +"hash TEXT NOT NULL, at INTEGER NOT NULL, request TEXT NOT NULL DEFAULT '', said TEXT NOT NULL DEFAULT '', address TEXT NOT NULL DEFAULT '', "
            +"state TEXT NOT NULL DEFAULT 'waiting', tries INTEGER NOT NULL DEFAULT 0, checked INTEGER NOT NULL DEFAULT 0, block INTEGER NOT NULL DEFAULT 0, "
            +"txpow TEXT NOT NULL DEFAULT '', tx TEXT NOT NULL DEFAULT '', recorded TEXT NOT NULL DEFAULT '', title TEXT, words TEXT)",
        "CREATE INDEX IF NOT EXISTS stamped_id ON stamped(id, at)",
        "INSERT INTO stamped(id,kind,name,hash,at,request,state,block,txpow,recorded) SELECT id,kind,name,hash,at,request,"
            +"CASE WHEN block>0 THEN 'confirmed' ELSE 'unseen' END,block,txpow,recorded FROM stamps",
    };

    /**
     * The NFT Integritas mints for a verification with its PDF report, kept with the stamps of that fingerprint (the owner,
     * 2026-10-19: "in the details we should link as much as possible to the Minima explorer, like we have in the PDF report";
     * decision 224): its coin id and the transaction that made it, as verify/file gives them. Nothing already there changes.
     */
    private static final String[] STAMP_NFT={
        "ALTER TABLE stamped ADD COLUMN nft TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE stamped ADD COLUMN nfttx TEXT NOT NULL DEFAULT ''",
    };

    /**
     * "Not here" (decision 293; see {@link Sharing.Rule#here}): a row on one thing that, for its device, stands in place of
     * every rule on a folder above it or on everything. Every row there is now is a rule that only adds, as before.
     */
    private static final String[] NOT_HERE={
        "ALTER TABLE shares ADD COLUMN here INTEGER NOT NULL DEFAULT 0",
    };

    /**
     * The tab of its note each file is under, by the tab's name, empty for a first tab with none of its own, and when that was
     * decided (decision 299; see {@link TabFiles}). A table of its own by the file's id rather than columns of {@code files}:
     * a file's row is written whole again when it is kept again (a recording, a stamp's report), which would forget its tab,
     * and the tab of a file still waiting to be fetched is kept before it has a row. A file with no line here is under the
     * first tab, as every file already kept is.
     */
    private static final String[] FILE_TABS={
        "CREATE TABLE IF NOT EXISTS filetab(id TEXT PRIMARY KEY, tab TEXT NOT NULL DEFAULT '', at INTEGER NOT NULL DEFAULT 0)",
    };
    // What Mininotes did, for the History page (decision 305): ids and addresses only, never a title or a word of a note.
    private static final String[] HISTORY={
        "CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, kind TEXT NOT NULL, "
            +"thing TEXT NOT NULL DEFAULT '', address TEXT NOT NULL DEFAULT '', times INTEGER NOT NULL DEFAULT 1)",
        "CREATE INDEX IF NOT EXISTS history_at ON history(at)",
    };
    // How what reached somebody went: direct, left at the PC, or the relays that took it (decision 322; see Routes.road).
    private static final String[] HISTORY_ROAD={
        "ALTER TABLE history ADD COLUMN road TEXT NOT NULL DEFAULT ''",
    };

    private static String stamped(String trigger,String table,String event,String when) {
        return "CREATE TRIGGER IF NOT EXISTS "+trigger+" AFTER "+event+" ON "+table+" WHEN "+when
            +" BEGIN UPDATE "+table+" SET arrived=CAST((julianday('now')-2440587.5)*86400000 AS INTEGER) WHERE id=NEW.id; END";
    }
    /**
     * When each thing came to where it is, on this device (the owner, 2026-11-09: "the latest added element is positioned
     * last"; decision 336). Notes had no date but their last writing. Triggers, because a thing is made and moved from a
     * dozen places, arrivals from other devices among them: a row new here, a move to another folder and a move into Temp
     * each say now. A row replaced by a save carries its date in (NoteStore), so only a real arrival is new. What is already
     * there has only its last writing, or the date a file or a folder was made.
     */
    private static final String[] ARRIVED={
        "ALTER TABLE notes ADD COLUMN arrived INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE things ADD COLUMN arrived INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE files ADD COLUMN arrived INTEGER NOT NULL DEFAULT 0",
        "UPDATE notes SET arrived=updated",
        "UPDATE things SET arrived=CASE WHEN made>0 THEN made ELSE updated END",
        "UPDATE files SET arrived=added",
        stamped("notes_arrived","notes","INSERT","NEW.arrived=0"),
        stamped("notes_moved","notes","UPDATE OF book","NEW.book<>OLD.book"),
        stamped("notes_to_temp","notes","UPDATE OF until","NEW.until>0 AND OLD.until=0"),
        stamped("things_arrived","things","INSERT","NEW.arrived=0"),
        stamped("things_moved","things","UPDATE OF parent","NEW.parent<>OLD.parent"),
        stamped("things_to_temp","things","UPDATE OF until","NEW.until>0 AND OLD.until=0"),
        stamped("files_arrived","files","INSERT","NEW.arrived=0"),
        stamped("files_moved","files","UPDATE OF note","NEW.note<>OLD.note"),
        stamped("files_to_temp","files","UPDATE OF until","NEW.until>0 AND OLD.until=0"),
    };
    /**
     * How each tab of a note is read on this device, its writing lines and its text size (the owner, 2026-11-16; decision 349;
     * see {@link TabLooks}): by the note and the tab's name, as a file's tab is kept, empty for a first tab with no name of its
     * own. NULL in either is that tab following the note's own ({@code notes.lines}, {@code notes.rung}), which is what every
     * tab already does, so the table starts empty and nothing already there changes. A rung of -1 is the device's size.
     */
    private static final String[] TAB_LOOKS={
        "CREATE TABLE IF NOT EXISTS tab_looks(note TEXT NOT NULL, tab TEXT NOT NULL, lines INTEGER, rung INTEGER, PRIMARY KEY(note,tab))",
    };
    /**
     * How long what went or came waited, for History (decision 355; see {@link History.Line}): -1, not known, on every line
     * kept before, so they say what they said. And since when something of a note or a file has waited for an address's
     * answer, which nothing kept says: {@code handed}'s time moves on with each try and {@code sent}'s is the answer's. Starts
     * empty; a row goes when the answer comes (NoteStore.waited).
     */
    /**
     * Each tab's line numbers, shown in the margin or not (the owner, 2026-12-01, of a message from a person using Mininotes: "is it
     * possible to get sequence number automatically?"; see {@link TabLooks} and {@link Numbering}). NULL, as on every row kept
     * before, is no numbers: nothing already there changes.
     */
    private static final String[] TAB_NUMBERS={
        "ALTER TABLE tab_looks ADD COLUMN numbers INTEGER",
    };
    /**
     * A folder kept outside on several of the owner's devices (decisions 379, 380a): what was put in the bin, or put back, of
     * what is in such a folder, with when it was decided, so the deletion goes to the owner's other devices and an older word
     * never undoes a newer one (mirrorbin); and where each of the owner's other devices keeps a folder outside, as its card
     * says, for the line "Also on {device}: …" (mirrorelse). Both start empty: nothing kept before changes.
     */
    private static final String[] MIRRORS={
        "CREATE TABLE IF NOT EXISTS mirrorbin(id TEXT PRIMARY KEY, kind TEXT NOT NULL, binned INTEGER NOT NULL DEFAULT 1, at INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS mirrorelse(id TEXT NOT NULL, address TEXT NOT NULL, line TEXT NOT NULL DEFAULT '', PRIMARY KEY(id,address))",
    };
    /**
     * The texts a note's senders said their note held before the one taken from them, by {@link Arriving#trace}: behind
     * what is here although this device never held them (the owner, 2026-12-23: a paragraph being typed on the PC came
     * back several times over, each an earlier state of it that another device had passed on). Starts empty: nothing
     * kept before changes. See {@link NoteStore#heldHere}.
     */
    private static final String[] BEHIND={
        "CREATE TABLE IF NOT EXISTS behind(note TEXT NOT NULL, trace TEXT NOT NULL, at INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(note,trace))",
    };
    private static final String[] WAITED={
        "ALTER TABLE history ADD COLUMN waited INTEGER NOT NULL DEFAULT -1",
        "CREATE TABLE IF NOT EXISTS waiting(address TEXT NOT NULL, thing TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0, since INTEGER NOT NULL, PRIMARY KEY(address,thing))",
    };

    /** STEPS[i] upgrades a database at version i+1 to version i+2. */
    private static final String[][] STEPS={
        {VIEW_INDEX},
        // Pages gain the book they sit on. Existing notes default into the first book rather than being moved
        // by a statement that could half-run, and the two seed rows are ignored if a fresh install made them.
        {COLLECTIONS,BOOKS,SHARES,BOOK_COLUMN,FIRST_COLLECTION_ROW,FIRST_BOOK_ROW,BOOKS_INDEX,PAGES_INDEX},
        // 3 -> 4: the addresses you share with become a list of their own.
        {ADDRESSES},
        // 4 -> 5: every collection, book and page carries the place the reader dragged it to.
        PLACES,
        // 5 -> 6: the archive and the bin, as two flags every thing carries.
        AWAY,
        // 6 -> 7: a colour of its own, for anything that wants one.
        COLOURS,
        // 7 -> 8: what has reached which address, so what is still owed can be shown.
        OUTBOX,
        // 8 -> 9: files kept with a note.
        FILES,
        // 9 -> 10: what a paired device is, and which notes came from one.
        PAIRED,
        // 10 -> 11: every version a note has had.
        VERSIONS,
        // 11 -> 12: a file can be kept with a collection or a book, not only with a note.
        FILES_ANYWHERE,
        // 12 -> 13: a shelf can have come from somebody, and this phone can stop taking what they send.
        SHARED_IN,
        // 13 -> 14: an offer taken up, said again until the phone that made it answers.
        ACCEPTING,
        // 14 -> 15: a collection or a book can be a favourite too.
        FAVOURITES,
        // 15 -> 16: a share becomes a membership: a level, a device, and when it was decided.
        MEMBERS,
        // 16 -> 17: how long a thing waits after the writing stops before it goes.
        PAUSE,
        // 17 -> 18: handed to the network is not the same as arrived.
        HANDED,
        // 18 -> 19: and arrived is not the same as agreed.
        AGREED,
        // 19 -> 20: what this phone itself may do with what is shared with it.
        STANDING,
        // 20 -> 21: stopped for now is not the same as left.
        LEAVING,
        // 21 -> 22: what was given at pairing time is what the offer said.
        GIVEN,
        // 22 -> 23: what this device carries for two others that are not on at the same time.
        CARRIED,
        // 23 -> 24: the files kept with a shared note go with it.
        FILES_TRAVEL,
        // 24 -> 25: what the PC holds for its owner's phones until they collect it.
        HELD,
        // 25 -> 26: files sent straight to a device, and received, belonging to no note.
        TRANSFERS,
        // 26 -> 27: one person on every device they own, and two names for each device.
        PERSONS,
        // 27 -> 28: a note can be read at a size of its own.
        RUNGS,
        // 28 -> 29: who wrote what, and the colour each writer is drawn in.
        WRITERS,
        // 29 -> 30: collections and books become things, nested as deep as anybody likes.
        THINGS,
        // 30 -> 31: received files are kept on Home, new until opened.
        HOME_FILES,
        // 31 -> 32: an icon stays in the cell it was put in, with empty cells left empty.
        CELLS,
        // 32 -> 33: Home is pages in every direction, and an icon stands on one.
        PAGES,
        // 33 -> 34: writing lines on or off, note by note; and what is on its way, waiting on Home.
        WAITING_LINES,
        // 34 -> 35: a thing shown where this person put it, and a look only this device shows.
        SHOWN_MINE,
        // 35 -> 36: the colour each person chose, as it came with their notes.
        SAID_INKS,
        // 36 -> 37: what is to be gone, and when; and what was opened lately.
        TEMP_RECENT,
        // 37 -> 38: a file archived, binned, temporary or starred.
        FILE_PLACES,
        // 38 -> 39: a file shared on its own, like a note.
        FILE_SHARING,
        // 39 -> 40: a file shared on its own, renamed or replaced by whoever may write in it.
        FILE_VERSIONS,
        // 40 -> 41: when a file let go on Temp on another of my devices is to be gone, carried with its fetch.
        TEMP_FILES,
        // 41 -> 42: people in groups, and the group a person's rule came from.
        GROUPS,
        // 42 -> 43: a person's Parlons! address, and when it was decided.
        PARLONS,
        // 43 -> 44: how strongly its colour lands, for each note and each folder.
        TONES,
        // 44 -> 45: when a thing's colour and its strength were last decided, which travel with them.
        LOOK_DECIDED,
        // 45 -> 46: what somebody else shares with me first waits for my answer; who refused what I shared.
        ACCEPTED,
        // 46 -> 47: a note or folder set to send a help request when it opens, to whom, and with what words (decision 113).
        HELP,
        // 47 -> 48: the name they share, and the name we pick, for a person or a device (decision 124).
        CALLED,
        // 48 -> 49: brief messages, for the Inbox (decision 145).
        MESSAGES,
        // 49 -> 50: a person's picture (decision 158).
        FACES,
        // 50 -> 51: notes and folders kept as files on this device too (decision 162).
        ON_DISK,
        // 51 -> 52: the dock on its own, in its own order on this device (decision 190).
        DOCKED,
        // 52 -> 53: stamps on Minima, and this device's secrets (decision 199).
        STAMPS,
        // 53 -> 54: help requests on ordinary things taken away (decision 201).
        HELP_PRIVATE_ONLY,
        // 54 -> 55: where on Minima a stamp was found (decision 203).
        STAMP_FOUND,
        // 55 -> 56: a note's file taken out everywhere (decision 206).
        TAKEN_OUT,
        // 56 -> 57: every stamp on Minima kept, with how far it is and a note's stamped text (decision 218).
        STAMPED,
        // 57 -> 58: the NFT of a verification, kept with its stamps (decision 224).
        STAMP_NFT,
        // 58 -> 59: somebody taken away below a folder, or given less there (decision 293).
        NOT_HERE,
        // 59 -> 60: the tab of its note each file is under (decision 299).
        FILE_TABS,
        // 60 -> 61: what Mininotes did, for the History page (decision 305).
        HISTORY,
        // 61 -> 62: how what reached somebody went (decision 322).
        HISTORY_ROAD,
        ARRIVED,
        // 63 -> 64: each tab's own writing lines and text size (decision 349).
        TAB_LOOKS,
        // 64 -> 65: how long what went or came waited (decision 355).
        WAITED,
        // 65 -> 66: each tab's line numbers in the margin.
        TAB_NUMBERS,
        // 66 -> 67: deletions in a folder kept outside, and where the owner's other devices keep one (decision 380).
        MIRRORS,
        // 67 -> 68: the texts behind a note that came by way of another device.
        BEHIND,
    };

    /** The one collection and the one book a pad cannot be without, for a restore that carries neither. */
    static String firstCollection(){return FIRST_COLLECTION_ROW;}
    static String firstBook(){return FIRST_BOOK_ROW;}

    /** Statements for a database created directly at the current {@link #VERSION}. */
    static List<String> create() {
        List<String> statements=new ArrayList<>(List.of(NOTES_TABLE,VIEW_INDEX,COLLECTIONS,BOOKS,SHARES,
            "ALTER TABLE notes ADD COLUMN book TEXT NOT NULL DEFAULT '"+FIRST_BOOK+"'",
            FIRST_COLLECTION_ROW,FIRST_BOOK_ROW,BOOKS_INDEX,PAGES_INDEX,ADDRESSES));
        Collections.addAll(statements,PLACES);
        Collections.addAll(statements,AWAY);
        Collections.addAll(statements,COLOURS);
        Collections.addAll(statements,OUTBOX);
        Collections.addAll(statements,FILES);
        Collections.addAll(statements,PAIRED);
        Collections.addAll(statements,VERSIONS);
        Collections.addAll(statements,FILES_ANYWHERE);
        Collections.addAll(statements,SHARED_IN);
        Collections.addAll(statements,ACCEPTING);
        Collections.addAll(statements,FAVOURITES);
        Collections.addAll(statements,MEMBERS);
        Collections.addAll(statements,PAUSE);
        Collections.addAll(statements,HANDED);
        Collections.addAll(statements,AGREED);
        Collections.addAll(statements,STANDING);
        Collections.addAll(statements,LEAVING);
        Collections.addAll(statements,GIVEN);
        Collections.addAll(statements,CARRIED);
        Collections.addAll(statements,FILES_TRAVEL);
        Collections.addAll(statements,HELD);
        Collections.addAll(statements,TRANSFERS);
        Collections.addAll(statements,PERSONS);
        Collections.addAll(statements,RUNGS);
        Collections.addAll(statements,WRITERS);
        // After the first collection and book are made, so they become things as every upgraded one does.
        Collections.addAll(statements,THINGS);
        Collections.addAll(statements,HOME_FILES);
        Collections.addAll(statements,CELLS);
        Collections.addAll(statements,PAGES);
        Collections.addAll(statements,WAITING_LINES);
        Collections.addAll(statements,SHOWN_MINE);
        Collections.addAll(statements,SAID_INKS);
        Collections.addAll(statements,TEMP_RECENT);
        Collections.addAll(statements,FILE_PLACES);
        Collections.addAll(statements,FILE_SHARING);
        Collections.addAll(statements,FILE_VERSIONS);
        Collections.addAll(statements,TEMP_FILES);
        Collections.addAll(statements,GROUPS);
        Collections.addAll(statements,PARLONS);
        Collections.addAll(statements,TONES);
        Collections.addAll(statements,LOOK_DECIDED);
        Collections.addAll(statements,ACCEPTED);
        Collections.addAll(statements,HELP);
        Collections.addAll(statements,CALLED);
        Collections.addAll(statements,MESSAGES);
        Collections.addAll(statements,FACES);
        Collections.addAll(statements,ON_DISK);
        Collections.addAll(statements,DOCKED);
        Collections.addAll(statements,STAMPS);
        Collections.addAll(statements,STAMP_FOUND);
        Collections.addAll(statements,TAKEN_OUT);
        Collections.addAll(statements,STAMPED);
        Collections.addAll(statements,STAMP_NFT);
        Collections.addAll(statements,NOT_HERE);
        Collections.addAll(statements,FILE_TABS);
        Collections.addAll(statements,HISTORY);
        Collections.addAll(statements,HISTORY_ROAD);
        Collections.addAll(statements,ARRIVED);
        Collections.addAll(statements,TAB_LOOKS);
        Collections.addAll(statements,WAITED);
        Collections.addAll(statements,TAB_NUMBERS);
        Collections.addAll(statements,MIRRORS);
        Collections.addAll(statements,BEHIND);
        return statements;
    }

    /** Ordered statements that move an existing database from one version to another. */
    static List<String> upgrade(int from,int to) {
        if(from<1||to<1||from>VERSION||to>VERSION)throw new IllegalArgumentException("Unknown notebook schema version");
        if(from>to)throw new IllegalArgumentException("This notebook was written by a newer version of Mininotes");
        List<String> statements=new ArrayList<>();
        for(int version=from;version<to;version++)Collections.addAll(statements,STEPS[version-1]);
        return statements;
    }

    private SchemaMigrations(){}
}
