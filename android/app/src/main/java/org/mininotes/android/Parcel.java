// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * What is inside a sealed envelope: a note, and where it lives.
 *
 * <p>A note on its own is not much use to the person receiving it. It arrived out of a book, in a
 * collection, and those are what say what it is <i>about</i> — dropped into whatever book happened to be
 * first on the other phone, the same note means something else entirely. So the shelf it stood on travels
 * with it and is built on the far side.
 *
 * <p>This is the plaintext the envelope seals, so everything here is as private as the note is. The
 * envelope handles who may read it; this only says what it says.
 *
 * <p>Holds no Android types: the wire format and its bounds are unit tested.
 */
final class Parcel {

    /** The format, and the first four bytes. A later shape gets a later magic, never a silent change. */
    static final byte[] MAGIC={'M','N','B','1'};

    /** Bounds on what a stranger can make us allocate while reading one. */
    static final int NAME_MOST=200, ID_MOST=100, TEXT_MOST=200000;
    /** Room for a key in either shape, long or short. */
    static final int KEY_MOST=4096;
    /** A Maxima address is a whole public key and then where to reach it. */
    static final int ADDRESS_MOST=1024;

    /** One device that has this thing, as the list of them travels. */
    static final class Member {
        final String key,address,name; final int level; final long changed;
        /**
         * The key to seal for this device, in its short form, or empty where the sender does not know it. It is what
         * lets everybody on a list reach everybody else on it without having paired: see {@link Linking}. It rides
         * after the list of files, where a build from before stops reading, so it is said only where that list is.
         */
        final byte[] agreement;
        /**
         * "Not here" (decision 293; see {@link Sharing.Rule#here}): this entry, for this device, stands in place of what a folder
         * above the thing or everything gives it. Said behind {@link #HERE_MARK}, and only to a build that has said it reads it
         * ({@link Receipt#NOT_HERE}): to any other, such an entry is not on the list at all.
         */
        final boolean here;
        Member(String key,String address,String name,int level,long changed) {
            this(key,address,name,level,changed,null);
        }
        Member(String key,String address,String name,int level,long changed,byte[] agreement) {
            this(key,address,name,level,changed,agreement,false);
        }
        Member(String key,String address,String name,int level,long changed,byte[] agreement,boolean here) {
            this.key=key==null?"":key;this.address=address==null?"":address;
            this.name=name==null?"":name;this.level=level;this.changed=changed;
            this.agreement=agreement==null?new byte[0]:agreement;this.here=here;
        }
        /** The same entry, "not here" or not. */
        Member here(boolean here){return new Member(key,address,name,level,changed,agreement,here);}
    }

    /**
     * One collection above a note, as the path tail says it (see {@link Things} and docs/HOME.md): the sender's id for
     * it, its name, its icon and colour, and where the sender keeps it among what is beside it. The icon, colour and
     * order are used only where the collection is first made here; its name is followed, as a shelf's always was.
     */
    static final class Step {
        final String id,name,icon; final int tint; final long ordinal;
        Step(String id,String name,String icon,int tint,long ordinal) {
            this.id=id==null?"":id;this.name=name==null?"":name;this.icon=icon==null?"":icon;
            this.tint=tint;this.ordinal=ordinal;
        }
    }

    /** A note, the shelf it stood on, and who else has it. */
    static final class Sent {
        final String collection,collectionName,book,bookName,title,body;
        /** What the other end may do with it: false is read, true is read and write it back. */
        final boolean writes;
        /**
         * Everybody who has the thing this note came out of, and at what standing.
         *
         * <p>So that a shared thing is held by the people who hold it rather than by whoever began it.
         * Without this, every copy but one is a copy that cannot say who else is reading, and only the
         * phone that started the sharing can hand it on.
         */
        final java.util.List<Member> members;
        /** Which thing the members are the members of — the level and the id at the sender's end. */
        final String scope,target;
        /**
         * Whether the sender wants to be told this arrived — see {@link Receipt}.
         *
         * <p>Asked for rather than assumed, because of who might be listening. A build from before answers
         * existed reads anything it does not recognise as a note written the old way, as bare text: send
         * it an answer it never asked for and it would write those five bytes over the note. So only a
         * phone that asks is answered, and only a phone that knows what an answer is will ask.
         */
        final boolean answer;
        /**
         * The revision both phones last had, as the sender believes it, or -1 where it did not say.
         *
         * <p>A merge is made against the text two phones last agreed on, and each phone has its own idea
         * of what that was. Either can be wrong in the same direction: thinking the other has more than it
         * does. So both ideas are used, and the older one wins - an agreement takes two, and a base that is
         * too old only makes a merge work harder, where one that is too new throws somebody's writing away
         * as something they must have deleted.
         */
        final long basedOn;
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes) {
            this(collection,collectionName,book,bookName,title,body,writes,
                java.util.Collections.<Member>emptyList(),"","");
        }
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,false);
        }
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,answer,-1L);
        }
        /**
         * Whether the sender's build can carry things for others and be brought them - see {@link Courier}.
         *
         * <p>Said, never assumed, for the reason {@link #answer} is: a build that does not know that format
         * would read it as a note written the oldest way and write it over somebody's words. So nothing of
         * it goes to a device until a note from that device has said this.
         */
        final boolean carries;
        /**
         * The colour the sender chose for themselves ({@link Tint}; NONE for none), and when they chose it; 0 where they
         * never did, and then nothing is said. It rides after the path, behind a mark of its own, where a build from
         * before stops reading. Set after the parcel is made, as the sender's and not the note's.
         */
        int ink=Tint.NONE;long inkAt=0L;
        /**
         * When the note is to be gone, on every device that has it (Temp; the owner, 2026-10-03: "gone for everybody"): a
         * time, 0 for not temporary any more, -1 where the sender says nothing. After the path, behind a mark of its own.
         */
        long until=-1L;
        /**
         * The note's own colour and how strongly it lands, and when each was last decided (the owner, 2026-10-06: "when
         * sharing everything should travel, then on the other device it can be set individually"; decision 108). Said only
         * where one was ever decided (a time past 0); the usual strength travels as the usual, {@link Tint#USUAL}. After the
         * path, behind a mark of its own, after the colour and the time above, so a build from before reads those and
         * stops here. Set after the parcel is made, as the ink is.
         */
        int colour=Tint.NONE,tone=Tint.USUAL;long colourDecided=0L,toneDecided=0L;
        /** Whether the look above was said at all. */
        boolean looks(){return colourDecided>0||toneDecided>0;}
        /**
         * The stamps on Minima of the note and of the files it keeps, the newest first, or null where none are said (decision
         * 251): a stamp travels with what is shared. The last thing after the path, behind {@link StampCard#WITH_MARK}, so a
         * build from before reads all it ever read and stops there; only with a path. Set after the parcel is made, as the
         * ink is, and said in the room the rest leaves.
         */
        java.util.List<StampCard.Row> stamps;
        /**
         * Only what changed since a revision the receiving device confirmed, in place of the whole text (decision 320; see
         * {@link Delta}); null for a whole note. Where it is said the body is {@link Delta#IN_TAIL}, and the receiver rebuilds the text before
         * anything else reads it. After the path, behind {@link Delta#MARK}, and only ever sealed for a device that has said
         * it reads changes ({@link Receipt#CHANGES}): a build from before would stop at the mark and take the body as it is.
         */
        Delta change;
        /** Whether a change was said at all: said and not read whole is a change refused, never an empty note. */
        boolean changeSaid;
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer,long basedOn) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,answer,basedOn,false);
        }
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer,long basedOn,boolean carries) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,answer,basedOn,carries,
                null,0L);
        }
        /**
         * The files the note keeps at the sender's end, or null where the sender did not say - a build from
         * before files travelled, or a list that would not fit. See {@link Enclosure}.
         *
         * <p>Null and empty are not the same thing, and the difference is the whole of what makes this safe:
         * an empty list says the note keeps nothing, so whatever came from that device is taken out; a list
         * not said takes nothing out.
         */
        final java.util.List<Enclosure.Listed> files;
        /**
         * When the sender wrote that list, by its own clock. The same note can go twice at one revision - a
         * file added, or gone up - and a list carried the long way round can arrive after a newer one; only
         * the newest list from a device is taken. Compared only with what the same device said before.
         */
        final long filesAsOf;
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer,long basedOn,boolean carries,
             java.util.List<Enclosure.Listed> files,long filesAsOf) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,answer,basedOn,carries,
                files,filesAsOf,null);
        }
        /**
         * The texts the sender's note has said before this one, newest first, each by its {@link Arriving#trace}; or
         * null where the sender did not say. What arrived was written on top of every one of them, so a device whose
         * note says one of them exactly has nothing the sender does not, and takes what came: see
         * {@link Arriving#weigh(String,long,String,long,String,long,boolean,boolean)}.
         *
         * <p>Rides after the keys, which ride after the files: a build from before stops reading before it.
         */
        final java.util.List<String> history;
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer,long basedOn,boolean carries,
             java.util.List<Enclosure.Listed> files,long filesAsOf,java.util.List<String> history) {
            this(collection,collectionName,book,bookName,title,body,writes,members,scope,target,answer,basedOn,carries,
                files,filesAsOf,history,null,"",null);
        }
        /**
         * Every collection above the note from Home down, or null where the sender did not say - a build from before
         * collections nested, or a parcel too big to say it in. Empty is a note on Home. See {@link Things}.
         *
         * <p>Rides after the texts held before, which a build from before reads and stops after; so it is said only
         * behind a list of files, and the texts are said - as none - where there are none, to stand in front of it.
         */
        final java.util.List<Step> path;
        /** The note's own icon, by its name in the set, and its picture: empty where it has none. Said with the path. */
        final String icon; final byte[] image;
        Sent(String collection,String collectionName,String book,String bookName,
             String title,String body,boolean writes,java.util.List<Member> members,
             String scope,String target,boolean answer,long basedOn,boolean carries,
             java.util.List<Enclosure.Listed> files,long filesAsOf,java.util.List<String> history,
             java.util.List<Step> path,String icon,byte[] image) {
            this.path=path;this.icon=icon==null?"":icon;this.image=image==null?new byte[0]:image;
            this.history=history;
            this.files=files;this.filesAsOf=filesAsOf;
            this.answer=answer;this.basedOn=basedOn<0?-1L:basedOn;this.carries=carries;
            this.collection=collection;this.collectionName=collectionName;
            this.book=book;this.bookName=bookName;this.title=title;this.body=body;this.writes=writes;
            this.members=members==null?java.util.Collections.<Member>emptyList():members;
            this.scope=scope==null?"":scope;this.target=target==null?"":target;
        }
    }

    /** The most members one thing may be shared with. A list, not a broadcast network. */
    static final int MEMBERS_MOST=64;
    /**
     * Room for what says where one file is and the key that opens it: a sixteen-megabyte file is some
     * ninety pieces named by their hash, and a few places to fetch them from.
     */
    static final int MANIFEST_MOST=16384;
    /** How many earlier texts a note says it held: enough for a device that missed a morning's writing. */
    static final int HISTORY_MOST=48;
    /** What says the list of earlier texts begins, so bytes after the keys that are anything else are left alone. */
    private static final int HISTORY_MARK=0x4d4e4831;   // "MNH1"
    /** What says the path begins, after the texts held before. */
    private static final int PATH_MARK=0x4d4e5031;      // "MNP1"
    /** Before the sender's own colour, after the path: see {@link Sent#ink}. */
    private static final int INK_MARK=0x4d4e4931;       // "MNI1"
    /** Before when the note is to be gone, after the path: see {@link Sent#until}. */
    private static final int UNTIL_MARK=0x4d4e5431;     // "MNT1"
    /** Before the note's own colour and strength, after the path: see {@link Sent#colour}. */
    static final int LOOK_MARK=0x4d4e4c31;      // "MNL1"
    /**
     * Before which entries of the list are "not here" (decision 293; see {@link Member#here}), after the look, in a parcel and in
     * a carton. Never sealed for a build that has not said it reads it, so one from before never meets a mark it stops at
     * before the stamps that follow.
     */
    static final int HERE_MARK=0x4d4e5831;      // "MNX1"
    /**
     * Before the tab each file on the list is under (decision 299; see {@link Enclosure.Listed#tab}): the last thing in a
     * parcel, after its stamps, so a build from before reads the stamps and then stops at a mark it does not know, at the end.
     * Nothing at all where no file has a tab decided, so such a list is said byte for byte as before.
     */
    static final int TABS_MARK=0x4d4e5531;      // "MNU1"
    /** Room for a tab's name: forty letters ({@link Sections#NAME_MOST}), each up to four bytes. */
    static final int TAB_MOST=Sections.NAME_MOST*4;
    /** Room for an icon's name in the set, and for a picture: a square thumbnail of at most 32 KB (decision 4). */
    static final int ICON_MOST=64, IMAGE_MOST=32*1024;

    private Parcel(){}

    /** The parcel, with as many of its stamps as an envelope takes after it. */
    static byte[] wrap(Sent sent) throws IOException {return stamped(sent,bare(sent),Envelope.MAX_TEXT);}

    /**
     * Which tab each file on the list is under, behind {@link #TABS_MARK}: how many files, as many as the list says, then for
     * each its tab and when that was decided. Empty where there is no list or no path (a parcel with no tail), or no file on
     * it has a tab decided.
     */
    static byte[] tabs(Sent sent) {
        if(sent.files==null||sent.path==null)return new byte[0];
        int files=Math.min(sent.files.size(),Enclosure.FILES_MOST);
        boolean any=false;
        for(int at=0;at<files;at++)any|=sent.files.get(at).tabAt>0;
        if(!any)return new byte[0];
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)) {
            out.writeInt(TABS_MARK);out.writeInt(files);
            for(int at=0;at<files;at++) {
                Enclosure.Listed one=sent.files.get(at);
                // A name too long for a tab line is no tab's: said as the first tab's.
                String tab=one.tab==null||one.tab.getBytes(StandardCharsets.UTF_8).length>TAB_MOST?"":one.tab;
                put(out,tab,TAB_MOST);out.writeLong(one.tab==null?0L:one.tabAt);
            }
        } catch(IOException cannot){return new byte[0];}
        return bytes.toByteArray();
    }

    /**
     * The tabs read, their mark read already, onto the list as it was read: whether they read whole. A count that is not the
     * list's, or a name that does not read, leaves every file as it came, no tab said, as a build from before sent it.
     */
    static boolean readTabs(DataInputStream in,java.util.List<Enclosure.Listed> files) throws IOException {
        if(files==null||in.available()<4)return false;
        int many=in.readInt();
        if(many!=files.size())return false;
        String[] tab=new String[many];long[] when=new long[many];
        for(int at=0;at<many;at++) {
            tab[at]=get(in,TAB_MOST);
            if(in.available()<8)return false;
            when[at]=in.readLong();
        }
        for(int at=0;at<many;at++)if(when[at]>0)files.set(at,files.get(at).under(tab[at],when[at]));
        return true;
    }

    /** What a parcel says without its stamps. */
    private static byte[] bare(Sent sent) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.write(MAGIC);
        out.writeBoolean(sent.writes);
        put(out,sent.collection,ID_MOST);
        put(out,sent.collectionName,NAME_MOST);
        put(out,sent.book,ID_MOST);
        put(out,sent.bookName,NAME_MOST);
        // The guard at the door (the owner, 2026-10-06; decision 114): no private code, nor the rest of its line, is ever
        // sealed for another device, whatever the note handed in says.
        put(out,PrivateCode.scrub(sent.title),NAME_MOST);
        put(out,PrivateCode.scrub(sent.body),TEXT_MOST);
        // Everything after this point is what a build before memberships never wrote. One that never saw
        // it reads the six fields above and stops, which is exactly what it did before.
        put(out,sent.scope,ID_MOST);
        put(out,sent.target,ID_MOST);
        int many=Math.min(sent.members.size(),MEMBERS_MOST);
        out.writeInt(many);
        for(int at=0;at<many;at++) {
            Member one=sent.members.get(at);
            put(out,one.key,KEY_MOST);
            put(out,one.address,ADDRESS_MOST);
            put(out,one.name,NAME_MOST);
            out.writeInt(one.level);
            out.writeLong(one.changed);
        }
        // And after that, what a build before answers never wrote. Same rule: the older reader stops
        // where it always stopped.
        out.writeBoolean(sent.answer);
        out.writeLong(sent.basedOn);
        // And after that, what a build before carrying never wrote: it reads the number above and stops.
        out.writeBoolean(sent.carries);
        // And after that, what a build before files travelled never wrote: it reads the flag above and stops.
        // Nothing at all where the sender says nothing, so that "no list" and "nothing on it" stay apart.
        if(sent.files!=null) {
            out.writeLong(sent.filesAsOf);
            int files=Math.min(sent.files.size(),Enclosure.FILES_MOST);
            out.writeInt(files);
            for(int at=0;at<files;at++) {
                Enclosure.Listed one=sent.files.get(at);
                put(out,one.id,ID_MOST);
                put(out,one.name,NAME_MOST);
                put(out,one.kind,NAME_MOST);
                out.writeLong(one.bytes);
                put(out,one.manifest,MANIFEST_MOST);
            }
            // And after the files, the key to seal for each device on the list, in the list's order. Only here,
            // behind a list of files: a build from before reads that list and stops, where with no list it would
            // read these bytes as one, fail, and take the note for bare text written over somebody's words. And only
            // where there is a key to give: a list with none ends where it always ended.
            // A path is said after the texts held before, so where there is a path there are texts - none, if need be.
            boolean pathed=sent.path!=null;
            boolean keyed=sent.history!=null||pathed;
            for(int at=0;at<many;at++){int length=sent.members.get(at).agreement.length;if(length>0&&length<=KEY_MOST)keyed=true;}
            // Where the texts held before follow, the keys are said even where none is known - each as nothing, which a
            // build from before reads as no key - so that what follows them is never read as keys, or keys as it.
            if(keyed) {
                out.writeInt(many);
                for(int at=0;at<many;at++) {
                    byte[] agreement=sent.members.get(at).agreement;
                    out.writeInt(agreement.length<=KEY_MOST?agreement.length:0);
                    if(agreement.length<=KEY_MOST)out.write(agreement);
                }
            }
            if(sent.history!=null||pathed) {
                int held=sent.history==null?0:Math.min(sent.history.size(),HISTORY_MOST);
                out.writeInt(HISTORY_MARK);
                out.writeInt(held);
                for(int at=0;at<held;at++)out.write(traceBytes(sent.history.get(at)));
            }
            if(pathed) {
                writePath(out,sent.path,sent.icon,sent.image);
                if(sent.inkAt>0){out.writeInt(INK_MARK);out.writeInt(sent.ink);out.writeLong(sent.inkAt);}
                if(sent.until>=0){out.writeInt(UNTIL_MARK);out.writeLong(sent.until);}
                // Last: a build from before stops at a mark it does not know, and has read everything above by then.
                if(sent.looks()){out.writeInt(LOOK_MARK);out.writeInt(sent.colour);out.writeInt(sent.tone);out.writeLong(sent.colourDecided);out.writeLong(sent.toneDecided);}
                writeHeres(out,sent.members,many);
                // Only what changed (decision 320): in the parcel itself, never cut for room as stamps are, since without it
                // there is no text. Behind its own mark where it holds a piece of a line (decision 356), only ever made for a
                // device that has said it reads one.
                if(sent.change!=null){out.writeInt(sent.change.mark());sent.change.write(out);}
            }
        }
        out.flush();
        return bytes.toByteArray();
    }

    /**
     * The same, made to fit in {@code most} bytes: an envelope takes no more than {@link Envelope#MAX_TEXT},
     * and a build on the far side refuses anything bigger whole. Where the list will not fit, the files that
     * say most about where they are go on being named but stop saying where, biggest first - they are not
     * with everybody yet, and say so - and where even their names will not fit, the list is not said at all,
     * which takes nothing out at the far end.
     */
    static byte[] wrap(Sent sent,int most) throws IOException {
        Sent fitted=fitted(sent,most);
        // A change rides after the path; a parcel cut down to no path would carry no text at all. The sender
        // sends the note whole instead, having caught this; no words, since nobody is ever shown them.
        if(sent.change!=null&&fitted.path==null)throw new IOException();
        return stamped(fitted,bare(fitted),most);
    }

    /**
     * A parcel's bytes and then its stamps (decision 251), as many as fit in {@code most}, the oldest left off first: only
     * after a path, where a build from before has stopped reading.
     */
    private static byte[] stamped(Sent sent,byte[] parcel,int most) {
        if(sent.files==null||sent.path==null)return parcel;
        // The files' tabs go last (decision 299), their room kept first: a few bytes a file, saying where each is shown. Where
        // even they do not fit they are left unsaid, which changes nothing at the far end.
        byte[] tabs=tabs(sent);
        if(parcel.length+tabs.length>most)tabs=new byte[0];
        byte[] with=StampCard.with(sent.stamps,most-parcel.length-tabs.length);
        if(with.length==0&&tabs.length==0)return parcel;
        byte[] all=java.util.Arrays.copyOf(parcel,parcel.length+with.length+tabs.length);
        System.arraycopy(with,0,all,parcel.length,with.length);
        System.arraycopy(tabs,0,all,parcel.length+with.length,tabs.length);
        return all;
    }

    /** The parcel as it goes in {@code most} bytes without its stamps: see {@link #wrap(Sent,int)}. */
    private static Sent fitted(Sent sent,int most) throws IOException {
        if(bare(sent).length<=most||sent.files==null)return sent;
        java.util.List<Enclosure.Listed> lighter=new java.util.ArrayList<>(sent.files);
        while(true) {
            int biggest=-1;
            for(int at=0;at<lighter.size();at++)
                if(!lighter.get(at).manifest.isEmpty()&&(biggest<0||lighter.get(at).manifest.length()>lighter.get(biggest).manifest.length()))biggest=at;
            if(biggest<0)break;
            lighter.set(biggest,lighter.get(biggest).unsaid());
            Sent tried=with(sent,lighter);
            if(bare(tried).length<=most)return tried;
        }
        return with(sent,null);
    }

    private static Sent with(Sent sent,java.util.List<Enclosure.Listed> files) {
        Sent lighter=new Sent(sent.collection,sent.collectionName,sent.book,sent.bookName,sent.title,sent.body,sent.writes,
            sent.members,sent.scope,sent.target,sent.answer,sent.basedOn,sent.carries,files,sent.filesAsOf,
            files==null?null:sent.history,files==null?null:sent.path,sent.icon,sent.image);
        lighter.ink=sent.ink;lighter.inkAt=sent.inkAt;lighter.until=sent.until;
        lighter.colour=sent.colour;lighter.tone=sent.tone;lighter.colourDecided=sent.colourDecided;lighter.toneDecided=sent.toneDecided;
        lighter.stamps=sent.stamps;lighter.change=sent.change;lighter.changeSaid=sent.changeSaid;
        return lighter;
    }

    /**
     * The same parcel, saying only what changed (decision 320): the body left empty, and the change behind its mark. Nothing
     * else in it differs from the whole note's, so its list, files, path and look are taken exactly as they always were.
     */
    static Sent asChange(Sent sent,Delta change) {
        Sent going=withText(sent,Delta.IN_TAIL);
        going.change=change;going.changeSaid=true;
        return going;
    }

    /** The same parcel with this text as its body and no change: a change rebuilt into the whole note it stands for. */
    static Sent withText(Sent sent,String body) {
        Sent whole=new Sent(sent.collection,sent.collectionName,sent.book,sent.bookName,sent.title,body,sent.writes,
            sent.members,sent.scope,sent.target,sent.answer,sent.basedOn,sent.carries,sent.files,sent.filesAsOf,
            sent.history,sent.path,sent.icon,sent.image);
        whole.ink=sent.ink;whole.inkAt=sent.inkAt;whole.until=sent.until;
        whole.colour=sent.colour;whole.tone=sent.tone;whole.colourDecided=sent.colourDecided;whole.toneDecided=sent.toneDecided;
        whole.stamps=sent.stamps;
        return whole;
    }

    /**
     * What arrived, or null when this is not one.
     *
     * <p>Notes sent by a build that had no shelf to send were the text and nothing else. One of those still
     * reads: it comes back with no collection and no book, and the caller puts it where it puts anything
     * whose shelf it was not told.
     */
    static Sent open(byte[] said) {
        if(said==null)return null;
        if(said.length<MAGIC.length)return null;
        for(int at=0;at<MAGIC.length;at++)if(said[at]!=MAGIC[at])return null;
        try(DataInputStream in=new DataInputStream(new java.io.ByteArrayInputStream(said,MAGIC.length,
                said.length-MAGIC.length))) {
            boolean writes=in.readBoolean();
            String collection=get(in,ID_MOST), collectionName=get(in,NAME_MOST);
            String book=get(in,ID_MOST), bookName=get(in,NAME_MOST);
            // And none taken in from one (decision 114): a build from before the guard may still send one.
            String title=PrivateCode.scrub(get(in,NAME_MOST)), body=PrivateCode.scrub(get(in,TEXT_MOST));
            // A note sent by a build that knew nothing of memberships simply ends here.
            if(in.available()<=0)return new Sent(collection,collectionName,book,bookName,title,body,writes);
            String scope=get(in,ID_MOST), target=get(in,ID_MOST);
            int many=in.readInt();
            if(many<0||many>MEMBERS_MOST)throw new IllegalArgumentException("A list of "+many);
            java.util.List<Member> members=new java.util.ArrayList<>(many);
            for(int at=0;at<many;at++)
                members.add(new Member(get(in,KEY_MOST),get(in,ADDRESS_MOST),get(in,NAME_MOST),
                    in.readInt(),in.readLong()));
            boolean answer=in.available()>0&&in.readBoolean();
            // Not said at all, or said whole. A few bytes of a number is a parcel that was cut short, and
            // half a parcel is not a parcel wherever the cut fell.
            long basedOn=-1L;
            if(in.available()>0) {
                if(in.available()<8)throw new IllegalArgumentException("Cut short");
                basedOn=in.readLong();
            }
            boolean carries=in.available()>0&&in.readBoolean();
            // A list of files, said whole or not at all, like the number above.
            java.util.List<Enclosure.Listed> files=null;long asOf=0L;
            if(in.available()>0) {
                if(in.available()<12)throw new IllegalArgumentException("Cut short");
                asOf=in.readLong();
                int count=in.readInt();
                if(count<0||count>Enclosure.FILES_MOST)throw new IllegalArgumentException("A list of "+count+" files");
                files=new java.util.ArrayList<>(count);
                for(int at=0;at<count;at++) {
                    String id=get(in,ID_MOST), name=get(in,NAME_MOST), kind=get(in,NAME_MOST);
                    long size=in.readLong();
                    if(size<0)throw new IllegalArgumentException("A file of "+size+" bytes");
                    files.add(new Enclosure.Listed(id,name,kind,size,get(in,MANIFEST_MOST)));
                }
                members=sealedFor(in,members);
            }
            java.util.List<String> history=files==null?null:heldBefore(in);
            Path path=history==null?null:readPath(in);
            Sent read=new Sent(collection,collectionName,book,bookName,title,body,writes,members,scope,target,
                answer,basedOn,carries,files,asOf,history,path==null?null:path.steps,path==null?"":path.icon,
                path==null?null:path.image);
            if(path!=null)tail(in,read);
            // A body that says the change is in the tail is a change, whether or not the tail read that far: refused if it did
            // not, never taken as the note's words (decision 320).
            if(Delta.IN_TAIL.equals(body))read.changeSaid=true;
            return read;
        } catch(IOException | IllegalArgumentException broken) {
            // Half a parcel is not a parcel. Nothing partly read is handed back.
            return null;
        }
    }

    /**
     * The list again, each device with the key to seal for it where the sender said one. Read on its own, as a hello's
     * tail is: keys that do not read leave the list as a build from before would have sent it, which is whole.
     */
    private static java.util.List<Member> sealedFor(DataInputStream in,java.util.List<Member> members) {
        try {
            if(in.available()<4||in.readInt()!=members.size())return members;
            java.util.List<Member> keyed=new java.util.ArrayList<>(members.size());
            for(Member one:members) {
                int length=in.readInt();
                if(length<0||length>KEY_MOST)return members;
                byte[] key=new byte[length];in.readFully(key);
                keyed.add(new Member(one.key,one.address,one.name,one.level,one.changed,key));
            }
            return keyed;
        } catch(IOException damaged){return members;}
    }

    /**
     * The texts the sender's note held before, where they follow the keys; null where they do not, or do not read -
     * a list that does not read whole is no list, and the note is weighed by its counts as it always was.
     */
    private static java.util.List<String> heldBefore(DataInputStream in) {
        try {
            if(in.available()<8||in.readInt()!=HISTORY_MARK)return null;
            int held=in.readInt();
            if(held<0||held>HISTORY_MOST||in.available()<held*Arriving.TRACE_BYTES)return null;
            java.util.List<String> history=new java.util.ArrayList<>(held);
            byte[] one=new byte[Arriving.TRACE_BYTES];
            StringBuilder hex=new StringBuilder();
            for(int at=0;at<held;at++) {
                in.readFully(one);hex.setLength(0);
                for(byte b:one)hex.append(String.format(Locale.ROOT,"%02x",b));
                history.add(hex.toString());
            }
            return history;
        } catch(IOException damaged){return null;}
    }

    /** A path as it was read: the collections from Home down, and the thing's own icon and picture. */
    static final class Path {
        final java.util.List<Step> steps; final String icon; final byte[] image;
        Path(java.util.List<Step> steps,String icon,byte[] image){this.steps=steps;this.icon=icon;this.image=image;}
    }

    /** The path, then the thing's own icon and picture: see {@link Sent#path}. Also how a {@link Carton} says its path. */
    static void writePath(DataOutputStream out,java.util.List<Step> path,String icon,byte[] image) throws IOException {
        int steps=Math.min(path==null?0:path.size(),Things.DEEPEST);
        out.writeInt(PATH_MARK);
        out.writeInt(steps);
        for(int at=0;at<steps;at++) {
            Step one=path.get(at);
            put(out,one.id,ID_MOST);put(out,one.name,NAME_MOST);put(out,one.icon,ICON_MOST);
            out.writeInt(one.tint);out.writeLong(one.ordinal);
        }
        put(out,icon,ICON_MOST);
        byte[] picture=image==null||image.length>IMAGE_MOST?new byte[0]:image;
        out.writeInt(picture.length);out.write(picture);
    }

    /**
     * The path and the icon and picture after it; null where they are not there or do not read whole - a path that
     * does not read is no path, and the note lands where its two old fields say.
     */
    static Path readPath(DataInputStream in) {
        try {
            if(in.available()<8||in.readInt()!=PATH_MARK)return null;
            int steps=in.readInt();
            if(steps<0||steps>Things.DEEPEST)return null;
            java.util.List<Step> path=new java.util.ArrayList<>(steps);
            for(int at=0;at<steps;at++)
                path.add(new Step(get(in,ID_MOST),get(in,NAME_MOST),get(in,ICON_MOST),in.readInt(),in.readLong()));
            String icon=get(in,ICON_MOST);
            int length=in.readInt();
            if(length<0||length>IMAGE_MOST)return null;
            byte[] image=new byte[length];in.readFully(image);
            return new Path(path,icon,image);
        } catch(IOException | IllegalArgumentException damaged){return null;}
    }

    /**
     * What follows the path, each behind its mark, in any order: the sender's colour, when the note is to be gone, the
     * note's own colour and strength, and the stamps of the note and its files (decision 251). A
     * mark not known here ends the reading, and what was read stands; what does not read whole is left unsaid.
     */
    private static void tail(DataInputStream in,Sent into) {
        try {
            while(in.available()>=4) {
                int mark=in.readInt();
                if(mark==INK_MARK) {
                    if(in.available()<12)return;
                    int colour=in.readInt();long at=in.readLong();
                    if(at>0&&colour>=0&&colour<Tint.count()){into.ink=colour;into.inkAt=at;}
                } else if(mark==UNTIL_MARK) {
                    if(in.available()<8)return;
                    long until=in.readLong();
                    if(until>=0)into.until=until;
                } else if(mark==LOOK_MARK) {
                    if(in.available()<24)return;
                    int colour=in.readInt(),tone=in.readInt();long colourAt=in.readLong(),toneAt=in.readLong();
                    // Each half taken where it is a decision: no colour is one; a colour this build has not got is not taken,
                    // and a strength that is no tone is the usual.
                    if(colourAt>0&&(colour==Tint.NONE||Tint.known(colour))){into.colour=colour;into.colourDecided=colourAt;}
                    if(toneAt>0){into.tone=Tint.toned(tone)?tone:Tint.USUAL;into.toneDecided=toneAt;}
                } else if(mark==StampCard.WITH_MARK) {
                    java.util.List<StampCard.Row> rows=StampCard.with(in);
                    if(rows==null)return;
                    into.stamps=rows;
                } else if(mark==HERE_MARK) {
                    if(!readHeres(in,into.members))return;
                } else if(mark==TABS_MARK) {
                    // Which tab each file is under (decision 299): see readTabs.
                    if(!readTabs(in,into.files))return;
                } else if(mark==Delta.MARK||mark==Delta.INSIDE_MARK) {
                    // Only what changed (decision 320), its stretches pieces of lines behind INSIDE_MARK (decision 356). Said and
                    // not read whole leaves the change null: refused, and the whole note asked for, never the body taken.
                    into.changeSaid=true;
                    into.change=Delta.read(in,mark==Delta.INSIDE_MARK);
                    if(into.change==null)return;
                } else return;
            }
        } catch(IOException | IllegalArgumentException damaged){/* unsaid */}
    }

    /**
     * Which entries of a list are "not here", behind {@link #HERE_MARK}: how many entries, then a byte each, 1 for "not here".
     * Nothing at all where none is, so a list without one is said byte for byte as before.
     */
    static void writeHeres(DataOutputStream out,java.util.List<Member> members,int many) throws IOException {
        boolean any=false;
        for(int at=0;at<many;at++)any|=members.get(at).here;
        if(!any)return;
        out.writeInt(HERE_MARK);out.writeInt(many);
        for(int at=0;at<many;at++)out.writeByte(members.get(at).here?1:0);
    }

    /**
     * The same read, its mark read already, into the list as it was read: whether it read whole. A count that is not the list's,
     * or a byte that is neither 0 nor 1, marks nobody: "not here" that does not read is not said, and the entry stays the rule
     * that only adds it always was.
     */
    static boolean readHeres(DataInputStream in,java.util.List<Member> members) throws IOException {
        if(in.available()<4)return false;
        int many=in.readInt();
        if(many!=members.size()||in.available()<many)return false;
        boolean[] here=new boolean[many];
        for(int at=0;at<many;at++){int one=in.readUnsignedByte();if(one>1)return false;here[at]=one==1;}
        for(int at=0;at<many;at++)if(here[at])members.set(at,members.get(at).here(true));
        return true;
    }

    /** A trace as the bytes it is written in: anything that is not one is written as nothing that matches. */
    private static byte[] traceBytes(String trace) {
        byte[] out=new byte[Arriving.TRACE_BYTES];
        if(trace==null||trace.length()!=Arriving.TRACE_BYTES*2)return out;
        for(int at=0;at<out.length;at++) {
            int high=Character.digit(trace.charAt(at*2),16), low=Character.digit(trace.charAt(at*2+1),16);
            if(high<0||low<0)return new byte[Arriving.TRACE_BYTES];
            out[at]=(byte)(high*16+low);
        }
        return out;
    }

    static void put(DataOutputStream out,String said,int most) throws IOException {
        byte[] bytes=(said==null?"":said).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>most)throw new IOException("Too long to send: "+bytes.length+" of "+most);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static String get(DataInputStream in,int most) throws IOException {
        int length=in.readInt();
        if(length<0||length>most)throw new IllegalArgumentException("A field said it was "+length+" long");
        byte[] bytes=new byte[length];
        in.readFully(bytes);
        return new String(bytes,StandardCharsets.UTF_8);
    }

    /**
     * What to call somebody else's collection or book on this phone.
     *
     * <p>Their id cannot be used as it stands. Every pad is made with the same first collection and the
     * same first book, under the same two ids — so a note shared out of somebody's first book, filed under
     * the id it arrived with, would land inside <i>your</i> first book and look like something you wrote.
     * Worse, two people's collections would become one.
     *
     * <p>So the local name for a shelf of theirs is made from who they are and what they call it: the same
     * every time, so the second note lands beside the first, and different for every person, so no two
     * people's shelves can ever be confused for each other.
     */
    /** How every id made by {@link #localId} begins. No id made on a phone for its own shelf begins so. */
    static final String FROM="from-";

    /**
     * Where a shelf named in something that arrived is on this phone.
     *
     * <p>A shelf of somebody else's is filed under an id made from who they are and what they call it.
     * That was worked out afresh from whoever sent the note, which is right while notes only ever come from
     * the shelf's owner and wrong the moment anybody else sends one: a note that came back to the owner
     * from somebody it was shared with named the owner's own book by the made-up id, and the owner's phone
     * made up another from that and built a second book beside the first; and a third phone given the book
     * by an admin filed it under a different id from the one it would have had from the owner. So an id
     * that is already made up is not made up again. It is one of this phone's own shelves, come home - or
     * it is the name everybody but the owner already knows the shelf by, and is kept as it is.
     *
     * @param myKey the key this phone signs with, as the others write it
     * @param own   this phone's own shelves of that kind
     * @param by    who sent it: the key they sign with, or their address where no key is known
     */
    static String shelfHere(String myKey,java.util.Collection<String> own,String by,String theirs) {
        if(theirs==null||theirs.trim().isEmpty())return "";
        if(!theirs.startsWith(FROM))return localId(by,theirs);
        if(myKey!=null&&!myKey.isEmpty()&&own!=null)
            for(String mine:own)if(localId(myKey,mine).equals(theirs))return mine;
        return theirs;
    }

    static String localId(String address,String theirs) {
        if(theirs==null||theirs.trim().isEmpty())return "";
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256")
                .digest((address+"\0"+theirs).getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(FROM);
            for(int at=0;at<12;at++)out.append(String.format(Locale.ROOT,"%02x",digest[at]));
            return out.toString();
        } catch(Exception noDigest) {
            // Cannot happen: SHA-256 is required of every Java. Named rather than swallowed all the same.
            throw new IllegalStateException("SHA-256 is missing",noDigest);
        }
    }
}
