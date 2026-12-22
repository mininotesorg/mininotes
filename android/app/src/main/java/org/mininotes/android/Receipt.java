// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

/**
 * "I have it." What a phone says back when a note has arrived and been written down.
 *
 * <p>The network can say that it took a message. It cannot say that anybody received one, and it will take
 * a message for a phone that is asleep, switched off, or no longer there. For a long time this app wrote
 * "delivered" on the network's word, and everything that leaned on that was leaning on nothing: the mark
 * that says a note is up to date, and — worse — the text two phones are taken to have agreed on, which is
 * what every merge is made against. A phone that had been handing notes to the network on behalf of
 * somebody who never got them took that person's next words for old news and set them aside in silence.
 *
 * <p>So the far end answers, and only its answer counts. Which note and which revision ride in the
 * envelope's own header, where they are sealed and signed like everything else; this is the few bytes
 * inside that say what kind of message it is.
 *
 * <p>Said after the note is written down, never before: an answer that went out ahead of the writing
 * would be a promise, and this is a receipt.
 *
 * <p>Holds no Android types, so the format is unit tested.
 */
final class Receipt {
    /** The format, and the first four bytes. */
    static final byte[] MAGIC={'M','N','R','1'};

    /**
     * It arrived, and is written down - but this phone's note does not now say what was sent: the two were
     * put together, or what arrived was older than what was here. A number, so a later build can say more.
     */
    static final int HAVE=1;
    /**
     * It arrived, and this phone's note now says exactly what was sent.
     *
     * <p>The difference matters more than it looks. Every merge is made against the text two phones last
     * both had, and "they received my revision 20" was being taken for "we both have revision 20". A
     * phone that received it, put it together with its own and ended somewhere else had agreed to
     * nothing - and the next thing it wrote was weighed against a text it never had.
     */
    static final int TOOK=3;
    /**
     * Not an answer but a question, in the same five bytes: "send me whatever you have for me."
     *
     * <p>Nothing in Maxima can be fetched. A thing arrives because somebody sent it, so a phone that has
     * been asleep all night has no way to go and get what it missed: it can only wait for the other phones
     * to try again, which they do less and less often. This is how it says it is back. It is what makes
     * Sync a button that does something on the phone that is behind, and not only on the one that is ahead.
     */
    static final int ASK=2;

    /**
     * "I have left this." Said by a phone that has stopped following something somebody shares with it,
     * to everybody who has it - one number for each kind of thing that can be left.
     *
     * <p>A phone could always stop taking a thing in, and nobody was ever told: the owner's mark said
     * "waiting" for ever, and their phone tried again every quarter of an hour for somebody who had gone.
     * Which note rides in the envelope, as it does for every answer; for a book or a collection it is any
     * note out of it, and the phone that hears works out which shelf that is from its own shelves - so
     * nothing here depends on the two phones calling a shelf by the same name, which they do not.
     */
    static final int LEFT_PAGE=4, LEFT_BOOK=5, LEFT_COLLECTION=6;

    /** The number that says a thing shared at this level has been left, or 0 where nothing can be. */
    static int left(Sharing.Scope scope) {
        if(scope==null)return 0;
        switch(scope) {
            case PAGE: return LEFT_PAGE;
            case BOOK: return LEFT_BOOK;
            case COLLECTION: return LEFT_COLLECTION;
            case FILE: return LEFT_FILE;
            default: return 0;
        }
    }

    /** Which kind of thing was left, or null where the number says something else. */
    static Sharing.Scope leftScope(int about) {
        switch(about) {
            case LEFT_PAGE: return Sharing.Scope.PAGE;
            case LEFT_BOOK: return Sharing.Scope.BOOK;
            case LEFT_COLLECTION: return Sharing.Scope.COLLECTION;
            case LEFT_FILE: return Sharing.Scope.FILE;
            default: return null;
        }
    }

    /**
     * "You are off this." Said by whoever took somebody off something - its owner, or an admin of it - to
     * the person taken off, by the same road as leaving: which note in the envelope, and when it was
     * decided where a revision goes.
     *
     * <p>Remove used to be a row deleted on one phone. The person taken off kept a copy that still wore a
     * tick, went on sending what they wrote in it, and had it taken in - and their next word even wrote
     * them back into the list, since whoever sends a thing is written down as having it. Told, their phone
     * does what it does on leaving: the copy becomes their own, and everybody who had the thing hears
     * they are off it, which reaches whoever else had not.
     */
    static final int REMOVED_PAGE=7, REMOVED_BOOK=8, REMOVED_COLLECTION=9;

    /** The number that says somebody is off a thing shared at this level, or 0 where nobody can be. */
    static int removed(Sharing.Scope scope) {
        if(scope==null)return 0;
        switch(scope) {
            case PAGE: return REMOVED_PAGE;
            case BOOK: return REMOVED_BOOK;
            case COLLECTION: return REMOVED_COLLECTION;
            case FILE: return REMOVED_FILE;
            default: return 0;
        }
    }

    /** Which kind of thing somebody was taken off, or null where the number says something else. */
    static Sharing.Scope removedScope(int about) {
        switch(about) {
            case REMOVED_PAGE: return Sharing.Scope.PAGE;
            case REMOVED_BOOK: return Sharing.Scope.BOOK;
            case REMOVED_COLLECTION: return Sharing.Scope.COLLECTION;
            case REMOVED_FILE: return Sharing.Scope.FILE;
            default: return null;
        }
    }

    /**
     * "I have what you were carrying for me." Said to a device that brought something another device left
     * with it (see {@link Courier}), which then lets go of it. Which note, and up to which revision, ride
     * in the envelope as they do for every answer. Only ever said to a device that has just brought
     * something, so only to one that knows what it means. One number for a note brought, one for an answer,
     * so that collecting one never lets go of the other.
     */
    static final int COLLECTED=10, COLLECTED_ANSWER=11;

    /** The number that says what was brought has been collected, by what kind of thing it was. */
    static int collected(int sort){return sort==Courier.ANSWER?COLLECTED_ANSWER:COLLECTED;}

    /**
     * "I have this file" and "I cannot get this file from where you said", about one file kept with a shared
     * note (see {@link Enclosure}). The envelope names the file where it names a note: a file's id is made
     * the way a note's is, sixteen bytes written out. Said only to a device that has shown it knows what an
     * answer is, and read by one from before files travelled as a later build's answer, which is to say not
     * at all.
     *
     * <p>The first is the only thing that lets a file stop saying it is not with everybody yet - as with a
     * note, a relay taking the pieces is not somebody having them. The second is how a device that cannot
     * get the pieces asks for them to go up again: they sit on relays that let things go when their shelf
     * fills, and only the device that has the file can put it back.
     */
    static final int FILE_HERE=12, FILE_MISSING=13;

    /**
     * "This device takes files sent to it on their own" (see {@link Drop}). A sending is never offered to a
     * device that has not said so, because a build from before would write the offer over a note. Said once a run
     * to every paired device that has shown it knows what an answer is - and read by one from before as a later
     * build's answer, which is to say not at all. The envelope names nothing.
     */
    static final int TAKES_FILES=14;

    /**
     * The answers about a sending, which the envelope names where it names a note: every file it lists is here;
     * the person it was for said no; a file cannot be had from where the offer said, so its pieces should go up
     * to a relay. Said only to a device that offered a sending, so only to one that knows them.
     */
    static final int DROP_HAVE=15, DROP_REFUSED=16, DROP_MISSING=17;

    /**
     * "This build knows about persons" (see {@link Persons}), in one of two ways: as it is, to a device this one does
     * not count as its owner's, and with "and you are one of my own devices" to one it does. A card goes only to a
     * device that is yours at both ends, and only the second says so from the far end. Said once a run to every
     * paired device that has shown it knows what an answer is, again when which of the two it would be changes, and
     * said back as {@link #TAKES_FILES} is. A build from before reads either as a later build's answer, which is to
     * say not at all. The envelope names nothing.
     */
    static final int PERSONS=18, PERSONS_MINE=19;

    /**
     * "This device's notebook is locked: what arrives waits sealed until it is opened", and "open again". A locked
     * notebook takes nothing in and answers nothing, so what was sent to it looked on its way for ever, the mark amber
     * with nothing anybody could do; this lets the other devices say it is locked instead. Said as it locks, while it
     * can still seal for them, and once it opens, only to devices that have said {@link #PERSONS} - builds that read an
     * unknown number as a later build's answer, which is to say not at all. The envelope names nothing; when it was
     * said rides in its moment, so a word that took the long way round does not undo a later one.
     */
    static final int LOCKED=20, OPENED=21;

    /**
     * "This build knows about trees": notes and collections nested as deep as anybody likes, a parcel's path, and a
     * collection travelling on its own (see {@link Things}, {@link Carton} and docs/HOME.md). A device that has not
     * said it is a 0.1 device, and is sent only what fits three levels; the rest waits until it says this. Said once
     * a run to every paired device that has shown it knows what an answer is, as {@link #PERSONS} is, and read by a
     * build from before as a later build's answer, which is to say not at all. The envelope names nothing.
     */
    static final int TREE=22;

    /**
     * "This build knows files on their own": a file kept loose on Home or in a collection, shared like a note, in a
     * {@link Sleeve} (docs/HOME.md, decision 92). A sleeve is never sealed for a device that has not said this: a build
     * from before takes anything it does not know for a note written the oldest way, and would write a file's name over
     * somebody's words. Said and heard as {@link #TREE} is, and read by a build from before as a later build's answer, which
     * is to say not at all. The envelope names nothing.
     */
    static final int LOOSE=23;

    /**
     * "I have left this file" and "you are off this file": {@link #LEFT_PAGE} and {@link #REMOVED_PAGE} for a file shared on
     * its own, which the envelope names by its own sixteen bytes. Said only to a device that has said {@link #LOOSE}.
     */
    static final int LEFT_FILE=24, REMOVED_FILE=25;

    /**
     * "This build reads groups" (see {@link Groups}, decision 100). A groups card is never sealed for a device that has not
     * said this: a build from before takes anything it does not know for a note written the oldest way, and would write
     * who is in your groups over somebody's words. Said to the owner's own devices only, the only ones a card goes to, and
     * heard as {@link #LOOSE} is; read by a build from before as a later build's answer, which is to say not at all. The
     * envelope names nothing.
     */
    static final int GROUPS=26;

    /**
     * "This build reads Parlons! addresses" (see {@link Parlons}, decision 101). A Parlons! card is never sealed for a
     * device that has not said this: a build from before would take it for a note written the oldest way. Said to the
     * owner's own devices only, the only ones a card goes to, and heard as {@link #GROUPS} is. The envelope names nothing.
     */
    static final int PARLONS=27;

    /**
     * "This build reads a refusal" (decision 109): somebody refusing what was shared with them, with a few words if they
     * wrote any. A refusal is never sealed for a device that has not said this: it is longer than an answer, and a build from
     * before takes anything it does not know for a note written the oldest way. Said to every paired device that has shown
     * it knows what an answer is, and heard, as {@link #LOOSE} is; read by a build from before as a later build's answer,
     * which is to say not at all. The envelope names nothing.
     */
    static final int REFUSALS=28;

    /**
     * "I refused this", from somebody something was shared with for the first time, who said so (the owner, 2026-10-06:
     * "refuse could be silent or inform the sender with the option to send a message back"; decision 109). Which thing rides
     * in the envelope as it does for a leaving, and when it was refused where a revision does; inside, after these five
     * bytes, the number a leaving of that thing is said by ({@link #left}) and then the words, UTF-8, at most
     * {@link #MOST_WORDS} characters, none at all where nothing was written. Heard as a leaving and more: the person is taken
     * off as {@link #LEFT_PAGE} takes them off, and the refusal and its words are kept for the owner to see. Only ever said
     * to a device that has said {@link #REFUSALS}; one that has not hears {@link #LEFT_PAGE} and the others, and sees what an
     * Unfollow shows it.
     */
    static final int REFUSED=29;
    /** The most a refusal's words can be, in characters: a few words, not a letter. */
    static final int MOST_WORDS=280;

    /** A refusal as it goes: five bytes, the leaving's number, then the words (see {@link #REFUSED}). */
    static byte[] refusal(int left,String words) {
        String said=words==null?"":words.trim();
        if(said.length()>MOST_WORDS)said=said.substring(0,MOST_WORDS);
        byte[] text=said.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] out=new byte[MAGIC.length+2+text.length];
        System.arraycopy(MAGIC,0,out,0,MAGIC.length);
        out[MAGIC.length]=(byte)REFUSED;out[MAGIC.length+1]=(byte)left;
        System.arraycopy(text,0,out,MAGIC.length+2,text.length);
        return out;
    }

    /** What a refusal says: what was refused, as a leaving names it, and the words. */
    static final class Refused {
        final Sharing.Scope scope; final String words;
        Refused(Sharing.Scope scope,String words){this.scope=scope;this.words=words;}
    }

    /** A refusal read, or null where these bytes are not one, or name nothing that can be left. */
    static Refused refused(byte[] said) {
        if(said==null||said.length<MAGIC.length+2)return null;
        for(int at=0;at<MAGIC.length;at++)if(said[at]!=MAGIC[at])return null;
        if((said[MAGIC.length]&0xff)!=REFUSED)return null;
        Sharing.Scope scope=leftScope(said[MAGIC.length+1]&0xff);
        if(scope==null)return null;
        String words=new String(said,MAGIC.length+2,said.length-MAGIC.length-2,java.nio.charset.StandardCharsets.UTF_8).trim();
        return new Refused(scope,words.length()>MOST_WORDS?words.substring(0,MOST_WORDS):words);
    }

    /**
     * "This build reads a help request" (the owner, 2026-10-06: "could we even make it that if one note is open, it sends a
     * help request to a contact with the phone location, all this of course fully secretly?"; decision 113). A help request
     * (see {@link Help}) is never sealed for a device that has not said this: a build from before takes anything it does not
     * know for a note written the oldest way, and would write a cry for help over somebody's words, silently. Said to every
     * paired device that has shown it knows what an answer is, and heard, as {@link #REFUSALS} is; read by a build from before
     * as a later build's answer, which is to say not at all. The envelope names nothing. The request itself rides as a card
     * of its own ({@code MNH1}), read before a note is, as a Parlons! address is.
     */
    static final int HELP=30;

    /**
     * "This build reads the name we pick for a person" (the owner, 2026-10-07: "we need to be able to rename a person or
     * device"; decision 124). That name is never sealed for a device that has not said this: a build from before takes
     * anything it does not know for a note written the oldest way. Said to the owner's own devices only, the only ones a
     * card goes to, and heard as {@link #PARLONS} is. The envelope names nothing. The name itself rides as a card of its
     * own ({@code MNN1}), read before a note is, as a Parlons! address is.
     */
    static final int CALLED=31;

    /**
     * "This build reads a message" (the owner, 2026-10-10: an Inbox of brief messages; decision 145). A message is never
     * sealed for a device that has not said this: a build from before would write it over a note. Said and heard as
     * {@link #HELP} is. The message itself rides as a card of its own ({@code MNM1}), read before a note is.
     */
    static final int MESSAGES=32;

    /**
     * "Your message is kept here": the answer to a message, sealed with the message's own id as its page, so the sender
     * knows which one arrived and stops sending it again. Only an answer from the far end says it got there (HANDSHAKE).
     */
    static final int MESSAGE_KEPT=33;

    /**
     * "This build takes a person's own Parlons! address from them" (the owner, 2026-10-11: "work the Parlons! address setup
     * so that it is easy and intuitive"; decision 147). Said to every paired device, as {@link #HELP} is; a person's own
     * address is never sealed for a device that has not said it: a build from before could read the card as a note. The
     * address rides as the {@link Parlons} card ({@code MNP1}) about the sender's own key.
     */
    static final int PARLONS_OWN=34;
    /**
     * "This build takes a person's own picture from them" (the owner, 2026-10-12; decision 158). Said as {@link #PARLONS_OWN}
     * is, and never a picture sealed for a device that has not said it. The picture rides as the {@link Face} card ({@code MNF1}).
     */
    static final int FACE_OWN=35;

    /**
     * "It waits for me to accept it", said beside the answer to something somebody shared with me for the first time, which
     * waits in Shared with me (decision 109). The answer says it arrived, and it did, but its sender's tick then said
     * "everybody has it" while it was still hidden here, waiting (the connect review, 2026-10-14). With this the sender says
     * "Waiting for Ben to accept" instead. Which note or file rides in the envelope, as for an answer. A build from before
     * reads it as a later build's answer, which is to say not at all, and its tick stays as it was.
     */
    static final int WAITS=36;
    /**
     * "I accepted it": the same note or file, accepted here since, by Accept or by one of my own devices accepting it. Said to
     * whoever {@link #WAITS} was said to, and again until it goes. Read by a build from before as nothing.
     */
    static final int ACCEPTED=37;

    /**
     * "This build reads who a device belongs to" (decision 163, one person on several devices; see {@link AboutMe}). Said to
     * every paired device, as {@link #FACE_OWN} is; the card ({@code MNA1}) is never sealed for a device that has not said it.
     */
    static final int ABOUT_ME=38;

    /**
     * "This build reads stamps on Minima" (decision 252; see {@link StampCard}). Said to the owner's own devices, as
     * {@link #GROUPS} is; the card ({@code MNQ1}) is never sealed for a device that has not said it. It also says the build
     * reads a key card ({@link KeyCard}, {@code MNK1}, since 0.4.006), which is now never sealed for a device that has not said
     * this either: no number said before it came from a build that knows that card.
     */
    static final int STAMPS=39;

    /**
     * "This build links devices of mine one of mine introduces" (decision 268; see {@link Introducing}). Said to the owner's own
     * devices, as {@link #STAMPS} is; {@link #LINK_MINE} is never said to a device that has not said this.
     */
    static final int LINKS_MINE=40;
    /**
     * "Link with this device of mine": said by a device of mine to another of mine, the device it is about named in the envelope's
     * page by the first sixteen bytes of its key's fingerprint ({@link Introducing#which}), which the card of persons it sent
     * lists. Read by a build from before as nothing; never said to one.
     */
    static final int LINK_MINE=41;
    /**
     * "This build reads "not here" on a list" (decision 293; see {@link Sharing.Rule#here}). Said to every paired device, as
     * {@link #ABOUT_ME} is; an entry marked "not here" is left off every list sealed for a device that has not said it, so a
     * build from before never takes one for a rule that only adds, nor meets a mark it would stop reading at.
     */
    static final int NOT_HERE=42;
    /**
     * "This build reads only what changed in a note" (decision 320; see {@link Delta}). Said to every paired device, as
     * {@link #NOT_HERE} is; a change is never sealed for a device that has not said it, which goes on getting every note whole.
     * One that cannot rebuild a change asks for the note whole with {@link #ASK}, which every build answers.
     */
    static final int CHANGES=43;
    /**
     * "This device only keeps backups" (decision 330): said by a backup server, a Mininotes with no screen on the owner's own
     * server, to each of the owner's devices. Heard from one of mine, it is sent nothing from then on (no Temp, no cards, no
     * note even shared with it) but the backups pushed to it, sealed, which it keeps and cannot open.
     */
    static final int KEEPS_BACKUPS=44;
    /**
     * "This build reads a change inside a line" (decision 356; see {@link Delta.Piece}). Said to every paired device, as
     * {@link #CHANGES} is; a change behind {@link Delta#INSIDE_MARK} is never sealed for a device that has not said it, which
     * goes on getting changes of whole lines. A build from before reads this number as nothing.
     */
    static final int CHANGES_INSIDE=45;
    /**
     * "This build reads a mirrors card" (decisions 379, 380; see {@link MirrorCard}): where a folder is kept outside on a
     * device, and what was put in the bin or put back inside one. Said to the owner's own devices, as {@link #STAMPS} is; the
     * card ({@code MNO1}) is never sealed for a device that has not said it. A build from before reads this number as nothing.
     */
    static final int MIRRORS=46;

    private Receipt(){}

    /** The inside of an answer. */
    static byte[] wrap(int what) {
        return new byte[]{MAGIC[0],MAGIC[1],MAGIC[2],MAGIC[3],(byte)what};
    }

    /** What an answer says, or 0 when these bytes are not one. */
    static int open(byte[] said) {
        if(said==null||said.length!=MAGIC.length+1)return 0;
        for(int at=0;at<MAGIC.length;at++)if(said[at]!=MAGIC[at])return 0;
        return said[MAGIC.length]&0xff;
    }
}
