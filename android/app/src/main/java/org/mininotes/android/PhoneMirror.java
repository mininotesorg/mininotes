// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.UriPermission;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import java.io.IOException;
import java.util.*;

/**
 * Notes, folders and files kept on this phone too, in a folder picked with Android's folder picker (decisions 379, 380): the
 * phone's side of FolderMirror, which decides as it does on the PC. Here are only the phone's parts: its storage reached
 * through the Storage Access Framework ({@link PhoneStorage}), the picker, the menu rows, the mark on a tile, the box that
 * asks which version to keep, and the looks: when Mininotes comes to the front, every few minutes while it is in front,
 * and a moment after anything is saved or arrives. Android cannot say when a folder chosen this way changes.
 */
final class PhoneMirror {
    /** The picker's answers: a folder to keep a note in, to keep a folder in, to find a lost note's file in, to take in. */
    static final int KEEP_FILE=61,KEEP_FOLDER=62,FIND=63,SYNC_FOLDER=64;
    /** How often a look is taken while Mininotes is in front; while it is closed, PhoneMirrorJob's (decision 380b). */
    static final long ROUND=3*60_000L;
    /** How long after a save or an arrival: several together are one look. */
    static final long SOON=2500L;

    final MainActivity a;
    final PhoneStorage phone;
    final FolderMirror mirror;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private String picking,pickingName;
    private boolean looking,again,firstLook=true;
    /** Whether Mininotes is in front, looking by itself: the closed app's look leaves it then. */
    static volatile boolean inFront;

    /**
     * One mirror for the process, the screen's and the closed app's look, so two never write the same folder at once; and
     * looks one at a time ({@link #LOOKING}). Made again where the notebook was swapped for its locked or unlocked copy.
     */
    private static FolderMirror shared;
    static final Object LOOKING=new Object();
    /** Whether an id is in a private space open now, as the screen knows it: never written out (decision 111). */
    static volatile java.util.function.Predicate<String> privateNow=id->false;
    static synchronized FolderMirror shared(android.content.Context c) {
        android.content.Context app=c.getApplicationContext();
        NoteStore store=NoteStore.of(app);
        if(shared==null||shared.store!=store)
            shared=new FolderMirror(store,new PhoneStorage(app),id->privateNow.test(id),()->!PhoneLock.open(app));
        else store.mirror=shared;
        return shared;
    }
    private final Set<String> asking=new HashSet<>();

    PhoneMirror(MainActivity a) {
        this.a=a;phone=new PhoneStorage(a);
        // Never written out: a private thing (decision 111), or anything while the notebook is locked (decision 114).
        privateNow=id->a.privately!=null&&a.privately.holds(id);
        mirror=shared(a);
    }

    // ---- the looks --------------------------------------------------------------------------------------------------

    private final Runnable round=new Runnable(){public void run(){if(!inFront)return;look();handler.postDelayed(this,ROUND);}};
    private final Runnable soonLook=this::look;

    /** In front: a look now, and every few minutes while it stays. */
    void resumed(){inFront=true;handler.removeCallbacks(round);look();handler.postDelayed(round,ROUND);}
    void paused(){inFront=false;handler.removeCallbacks(round);handler.removeCallbacks(soonLook);}
    /** After a save, an arrival or a move: a look a moment from now, where anything is kept outside at all. */
    void soon() {
        if(!inFront||!mirror.keepsAnything())return;
        handler.removeCallbacks(soonLook);handler.postDelayed(soonLook,SOON);
    }
    void look() {
        if(looking){again=true;return;}
        looking=true;
        a.background.submitLater(()->{
            List<FolderMirror.Change> changes;
            synchronized(LOOKING){changes=mirror.pass();}
            // The look while Mininotes is closed, planned only while something is kept on this phone (decision 380b).
            PhoneMirrorJob.plan(a,mirror.keepsAnything());
            // A file deleted from the folder outside: its folder's list goes now, so the other mirrors hear it (decision 380a).
            Set<String> lists=new HashSet<>();
            for(FolderMirror.Change c:changes)if(c.did()==FolderMirror.Did.DELETED){NoteStore.Held f=a.store.file(c.id());if(f!=null&&!NoteStore.home(f.note))lists.add(f.note);}
            if(!lists.isEmpty())a.network.submit(()->{for(String one:lists)Post.filesChanged(a,a.store,a.keys(),one);return null;},done->{},e->{});
            // Which of them are files, asked here on the worker, so the words are a file's.
            Set<String> files=new HashSet<>();
            for(FolderMirror.Change c:changes){FolderMirror.Link l=mirror.kept(c.id());if(l!=null&&l.file())files.add(c.id());}
            Map<String,String> asked=firstLook?mirror.filesAsked():Map.of();
            return new Object[]{changes,files,asked};
        },got->{
            looking=false;
            @SuppressWarnings("unchecked") List<FolderMirror.Change> changes=(List<FolderMirror.Change>)got[0];
            @SuppressWarnings("unchecked") Set<String> files=(Set<String>)got[1];
            @SuppressWarnings("unchecked") Map<String,String> asked=(Map<String,String>)got[2];
            said(changes,files);
            // Asked once at start for what was left waiting, as it is when it happens.
            if(firstLook){firstLook=false;asked.forEach((id,name)->askWhich(id,name,true));}
            if(again){again=false;soon();}
        },e->looking=false);
    }

    /**
     * What a look did, said on the strip at the foot: what was taken in, found or lost; a note taken in goes on as any edit
     * goes, and one open follows it. Writing a file is what is expected, and is not said each time.
     */
    private void said(List<FolderMirror.Change> changes,Set<String> files) {
        String words=null;boolean drawn=false;
        for(FolderMirror.Change c:changes) {
            boolean file=files.contains(c.id());
            switch(c.did()) {
                case TOOK_IN->{a.sendTaken(c.id());a.changedUnderneath(c.id());words=Say.t("Taken in from {0}",c.name());}
                case BOTH->askWhich(c.id(),c.name(),file);
                case READ_ONLY->words=file?Say.t("Read only here. What changed in {0} is not sent",c.name()):Say.t("Read only here. What {0} said is kept in Versions",c.name());
                case SET_ASIDE->words=Say.t("Read only here. Your changes are kept beside it as {0}",c.name());
                case ADDED->{a.sendTaken(c.id());words=Say.t("{0} added from the folder on this phone",c.name());}
                case FILE_ADDED->{a.fileToMine(c.id());words=Say.t("{0} added from the folder on this phone",c.name());}
                case FILE_TAKEN->{a.fileToMine(c.id());words=Say.t("Taken in from {0}",c.name());}
                case FOUND->{a.changedUnderneath(c.id());words=Say.t("{0} found again",c.name());}
                // Deleted from the folder outside: in the bin here, and on the owner's other devices (decision 380a).
                case DELETED->{words=Say.t("{0} was deleted from its folder on this phone. It is in the bin",c.name());}
                // Put back with no copy of its bytes on this phone yet: said once, never a silent wait.
                case NOT_BACK->words=Say.t("{0} cannot be put back yet: none of your devices has sent it",c.name());
                case LOST->words=lostWords(mirror.state(c.id()),c.name(),mirror.whereOf(c.id()));
                default->{}
            }
            drawn|=c.did()!=FolderMirror.Did.NOTHING&&c.did()!=FolderMirror.Did.WROTE;
        }
        if(words!=null)say(words);
        if(drawn)a.refresh();
    }

    /** Said on the busy strip, as automatic work says how it ended, without a box in the way. */
    private void say(String words){a.busyDone(a.busy(words),words);}

    /** Why a thing kept outside is lost, in a few words with its name. */
    String lostWords(String why,String name,String where) {
        if(FolderMirror.DRIVE.equals(why)) {
            String drive=where==null?"":phone.drive(where);
            // The phone's own storage is never taken out: there, its permission was taken back.
            return drive.isEmpty()?Say.t("Mininotes may no longer open the folder of {0}",name):Say.t("{0} is on {1}, not connected",name,drive);
        }
        if(FolderMirror.OTHER.equals(why))return Say.t("{0} now holds another note",name);
        if(FolderMirror.LONG.equals(why))return Say.t("{0} is too long to take in",name);
        if(FolderMirror.ASK.equals(why))return Say.t("{0} changed here and in its file. Which words should it keep?",name);
        String in=where==null?null:PhonePlaces.parent(where);
        return Say.t("{0} is no longer in {1}",name,in==null||PhonePlaces.name(in)==null?"":PhonePlaces.name(in));
    }

    // ---- changed on both sides --------------------------------------------------------------------------------------

    /**
     * Which version a thing changed on this phone and in Mininotes keeps, asked in a box that waits for the owner; nothing is
     * written over until then. Closed without an answer, it is asked again from its menu (Which version to keep…).
     */
    void askWhich(String id,String name,boolean file) {
        if(!asking.add(id))return;
        MainActivity.Box box=a.new Box();
        box.setTitle("Changed in two places");
        if(file) {
            box.setMessage(Say.t("{0} was changed on this phone and in Mininotes. Which version should it keep? The other one is replaced.",name));
            // The edit just made on the phone is the likelier one: the filled button.
            box.setPositiveButton("Keep the file on this phone",(d,w)->{asking.remove(id);settle(id,name,true,true);});
            box.setNegativeButton("Keep the version from Mininotes",(d,w)->{asking.remove(id);settle(id,name,true,false);});
        } else {
            box.setMessage(Say.t("{0} changed here and in its file. Which words should it keep?",name));
            box.setPositiveButton("Keep the file's words",(d,w)->{asking.remove(id);settle(id,name,false,true);});
            box.setNegativeButton("Keep Mininotes' words",(d,w)->{asking.remove(id);settle(id,name,false,false);});
        }
        box.setNeutralButton("Decide later",(d,w)->{});
        android.app.AlertDialog shown=box.show();
        shown.setOnDismissListener(d->{if(asking.remove(id))say(Say.t("{0} waits: which version to keep, from its menu",name));});
    }

    /** The owner's answer: nothing anybody wrote is lost either way (a note's other words go to Versions). */
    private void settle(String id,String name,boolean file,boolean outside) {
        a.background.submit(()->{if(file)mirror.settleFile(id,outside);else mirror.settled(id,outside);return null;},done->{
            if(file&&outside)a.fileToMine(id);
            if(file)say(outside?Say.t("Taken in from {0}",name):Say.t("{0} on this phone is Mininotes' version now",name));
            else say(Say.t(outside?"The file's words are kept. Mininotes' are in Versions":"Mininotes' words are kept. The file's are in Versions"));
            a.refresh();soon();
        },e->say(failed(e)));
    }

    // ---- the menus --------------------------------------------------------------------------------------------------

    /**
     * The rows of a note's or a folder's menu, as the PC's (docs/FOLDER-SCREENS.md, section 6): Keep as… while it is not kept;
     * once kept, where it lives first (a folder), Show in Files, what a lost note offers, and the ways out of being kept.
     * A private thing never has them (decision 111): it is never among these menus anyway.
     */
    void rows(MainActivity.Sheet sheet,NoteStore.Branch thing) {
        boolean note=thing.kind==NoteStore.Branch.Kind.PAGE,folder=thing.kind==NoteStore.Branch.Kind.COLLECTION||thing.kind==NoteStore.Branch.Kind.BOOK;
        if(!note&&!folder)return;
        String state=mirror.state(thing.id);
        // Where it lives, here and on the other devices, is the menu's first lines (see where).
        List<String[]> also=folder?mirror.elsewhere(thing.id):List.of();
        if(state==null) {
            // A folder kept on another device arrives an ordinary folder here; kept here too, the two are mirrors (decision 379).
            sheet.row(note?"Keep as a file…":also.isEmpty()?"Keep as a folder on this phone…":"Keep on this phone too…",()->pick(thing,note?KEEP_FILE:KEEP_FOLDER));
            return;
        }
        sheet.row("Show in Files",()->showInFiles(thing.id));
        if(note&&FolderMirror.ASK.equals(state))sheet.row("Which version to keep…",()->askWhich(thing.id,thing.name,false));
        else if(note&&!state.isEmpty())sheet.row("Find it…",()->pick(thing,FIND));
        if(!mirror.underFolder(thing.id)) {
            sheet.row("Keep it inside only",()->insideOnly(thing.id));
            // Out of Mininotes altogether, the file left where it is, as on the PC.
            sheet.row("Remove from the app…",()->outOfTheApp(thing));
        }
    }

    /**
     * Where a folder lives, the first lines of its menu (docs/FILES.md: "the menu's first line says where"): on this phone,
     * then on each of the owner's other devices that keeps it, as its card says; a folder inside one kept outside too, its
     * own place. Lines, not something to tap. Whether any was added, so a line can part them from the rest.
     */
    boolean where(MainActivity.Sheet sheet,NoteStore.Branch thing) {
        if(thing==null||thing.kind!=NoteStore.Branch.Kind.COLLECTION&&thing.kind!=NoteStore.Branch.Kind.BOOK)return false;
        boolean any=false;
        String where=mirror.state(thing.id)==null?null:mirror.whereOf(thing.id);
        if(where!=null){sheet.dimRow(Say.t("On this phone: {0}",PhonePlaces.pathLine(PhonePlaces.id(where),phone.drive(where))));any=true;}
        for(String[] one:mirror.elsewhere(thing.id)){sheet.dimRow(Say.t("Also on {0}: {1}",one[0],one[1]));any=true;}
        return any;
    }

    /** A file's rows (FOLDER-SCREENS.md, section 7): which version to keep, before Open; Show in Files, after Open with. */
    boolean asks(String id){return FolderMirror.ASK.equals(mirror.state(id));}
    boolean keptHere(String id){return mirror.state(id)!=null||mirror.syncOff(id);}

    /** Sync a folder of this phone…: a folder already here taken in, and kept in step from now on (decision 379, step 5). */
    void syncFolderOfThisPhone(){syncFolderOfThisPhone(Things.HOME);}
    /** The same from a +: the folder made where the + is, Home or a folder of Mininotes not kept outside already. */
    void syncFolderOfThisPhone(String in){syncInto=in==null?Things.HOME:in;pick(null,SYNC_FOLDER);}
    /** Whether a + offers Sync a folder of this phone… where it is. */
    boolean maySyncInto(String in){return mirror.maySyncInto(in);}
    /** Where the folder the picker is open for goes. */
    private String syncInto=Things.HOME;

    // ---- the mark on a tile -----------------------------------------------------------------------------------------

    /**
     * The mark of a thing kept on this phone, on a paper disc, as the PC's badge (FOLDER-SCREENS.md, section 8): a folder
     * kept in step, a note or a file kept as a file, a file linked on its own, syncing off, or a warning when it is lost or
     * waits for an answer. Null where it is not kept. The tile says it to a screen reader ({@link #markWords}).
     */
    View mark(NoteStore.Branch b,int px) {
        String glyph=glyph(b);
        if(glyph==null)return null;
        boolean warn="file-exclamation-point".equals(glyph);
        FrameLayout disc=new FrameLayout(a);
        GradientDrawable round=new GradientDrawable();round.setShape(GradientDrawable.OVAL);
        round.setColor(warn?MainActivity.mix(a.WARN,a.PAPER,0.85f):a.PAPER);round.setStroke(Math.max(1,a.dp(1)),warn?a.WARN:a.LINE);
        disc.setBackground(round);
        View sign=new View(a);sign.setBackground(IconFace.symbol(a,glyph,warn?a.WARN:a.INK));
        disc.addView(sign,new FrameLayout.LayoutParams(px*2/3,px*2/3,Gravity.CENTER));
        disc.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return disc;
    }
    private String glyph(NoteStore.Branch b) {
        if(mirror.syncOff(b.id))return "link-2-off";
        String state=mirror.state(b.id);
        if(state==null)return null;
        if(!state.isEmpty())return "file-exclamation-point";
        boolean under=mirror.underFolder(b.id);
        if((b.kind==NoteStore.Branch.Kind.COLLECTION||b.kind==NoteStore.Branch.Kind.BOOK)&&!under)return "folder-sync";
        if(b.kind==NoteStore.Branch.Kind.FILE&&!under)return "link";
        return "file-check";
    }
    /** What the mark says, for a screen reader, after the tile's name: null where there is none. */
    String markWords(NoteStore.Branch b) {
        String glyph=glyph(b);
        if(glyph==null)return null;
        switch(glyph) {
            case "link-2-off": return Say.t("not synced with the file on this phone");
            case "file-exclamation-point": return Say.t("its file on this phone needs a look");
            case "folder-sync": return Say.t("kept in step with a folder on this phone");
            case "link": return Say.t("linked to a file on this phone");
            // A folder inside one kept in step wears the mark a note written there wears, and is said as what it is.
            default: return b.kind==NoteStore.Branch.Kind.FILE||b.kind==NoteStore.Branch.Kind.PAGE?Say.t("kept as a file on this phone too"):Say.t("in a folder kept in step on this phone");
        }
    }

    // ---- the picker -------------------------------------------------------------------------------------------------

    /**
     * Android's folder picker, opened where it makes sense: at Documents/Mininotes where Mininotes may already write there,
     * else at Documents (decision 380d); for a lost note, at the folder its file was in.
     */
    void pick(NoteStore.Branch thing,int request) {
        picking=thing==null?null:thing.id;pickingName=thing==null?"":thing.name;
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            |Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        Uri start=startAt(request==FIND&&thing!=null?mirror.whereOf(thing.id):null);
        if(start!=null)pick.putExtra(DocumentsContract.EXTRA_INITIAL_URI,start);
        try{a.startActivityForResult(pick,request);}
        catch(ActivityNotFoundException|SecurityException none){picking=null;a.alert(Say.t("This phone has no way to choose a folder."));}
    }
    private Uri startAt(String lostWhere) {
        try {
            if(lostWhere!=null&&PhonePlaces.parent(lostWhere)!=null) {
                String up=PhonePlaces.parent(lostWhere);
                return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(PhonePlaces.tree(up)),PhonePlaces.id(up));
            }
            for(UriPermission held:a.getContentResolver().getPersistedUriPermissions()) {
                String tree=held.getUri().toString();
                if(!held.isWritePermission()||!PhonePlaces.pathLikeTree(tree))continue;
                if(PhonePlaces.within(PhonePlaces.where(tree,PhonePlaces.HOME_FOLDER),PhonePlaces.where(tree,PhonePlaces.treeRoot(tree))))
                    return DocumentsContract.buildDocumentUriUsingTree(held.getUri(),PhonePlaces.HOME_FOLDER);
            }
            return DocumentsContract.buildDocumentUri(PhonePlaces.STORAGE,PhonePlaces.DOCUMENTS);
        } catch(RuntimeException unknown){return null;}
    }

    /** What the picker gave back, for the thing it was opened for. */
    void picked(int request,Uri tree) {
        String id=picking,name=pickingName;picking=null;
        if(tree==null||id==null&&request!=SYNC_FOLDER)return;
        String t=tree.toString();
        // Only the phone's own storage, an SD card or a USB drive: other providers' ids say nothing of where a thing is, and
        // a folder half kept would lose track of its files.
        if(!PhonePlaces.pathLikeTree(t)){a.alert(Say.t("Pick a folder on this phone, its SD card or a USB drive."));return;}
        try{a.getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}
        catch(SecurityException refused){a.alert(Say.t("That did not finish. Please try again."));return;}
        String root=PhonePlaces.where(t,PhonePlaces.treeRoot(t));
        boolean documents=PhonePlaces.documentsItself(t);
        switch(request) {
            case KEEP_FILE->keepAsFile(id,root,documents);
            case KEEP_FOLDER->keepAsFolder(id,name,root,documents);
            case FIND->findIt(id,root);
            case SYNC_FOLDER->syncFolder(root,syncInto);
            default->{}
        }
    }

    /** Documents picked itself: what is kept goes into Documents/Mininotes, made where it is not there yet (decision 380d). */
    private String placeIn(String root,boolean documents) throws IOException {
        if(!documents)return root;
        String home=PhonePlaces.child(root,"Mininotes");
        phone.makeFolder(home);
        return home;
    }

    /** Said when the notebook is encrypted: what is written out is not (docs/FILES.md, accepted by the owner). */
    private String plain(){return PhoneLock.locked(a)?" "+Say.t("The file is not encrypted."):"";}
    /** A refusal of the shared rules says why in its own words; anything else, that it did not finish. */
    static String failed(Exception e) {
        // The shared rules' own refusals are plain IllegalStateException and IOException, in listed words; Android's are
        // subclasses, whose words are an address or a code, never said.
        String said=e.getMessage();
        if(said!=null&&(e instanceof IllegalStateException||e.getClass()==IOException.class))return Say.t(said);
        return Say.t("That did not finish. Please try again.");
    }

    /** Keep as a file…: the note written in the folder picked, kept both ways from now on, and said. */
    private void keepAsFile(String id,String root,boolean documents) {
        a.saveNow();
        int job=a.busy(Say.t("Writing the file…"));
        a.background.submit(()->mirror.keepNote(id,placeIn(root,documents)),l->{
            a.busyDone(job,Say.t("Kept as {0} in {1}",PhonePlaces.name(l.where()),PhonePlaces.name(PhonePlaces.parent(l.where())))+plain());
            a.refresh();soon();
        },e->a.busyDone(job,failed(e)));
    }

    /**
     * Keep as a folder on this phone…: a folder of its name made in the one picked, everything in it written there, and kept
     * both ways. Picked a folder of its name that is empty, as the picker's New folder makes: that one is the folder.
     */
    private void keepAsFolder(String id,String name,String root,boolean documents) {
        a.saveNow();
        int job=a.busy(Say.t("Writing the files…"));
        a.background.submit(()->{
            String in=placeIn(root,documents);
            boolean itself=!documents&&NoteFile.fileName(name).equals(PhonePlaces.name(in));
            return itself?mirror.keepFolderAt(id,in):mirror.keepFolder(id,in);
        },l->{
            a.busyDone(job,Say.t("Kept as the folder {0} in {1}",PhonePlaces.name(l.where()),PhonePlaces.name(PhonePlaces.parent(l.where())))+plain());
            a.refresh();soon();
        },e->a.busyDone(job,failed(e)));
    }

    /** Sync a folder of this phone…: the folder picked taken in as a folder on Home, and kept in step from now on. */
    private void syncFolder(String root,String in) {
        String called=PhonePlaces.name(root)==null?"":PhonePlaces.name(root);
        int job=a.busy(Say.t("Taking in {0}…",called));
        a.background.submit(()->mirror.syncFolder(root,in),l->{
            a.busyDone(job,Say.t("{0} is kept in step with Mininotes and your devices",called)+plain());
            a.refresh();soon();
        },e->a.busyDone(job,failed(e)));
    }

    /** Find it…: the folder its file is in now, picked; the file whose header says it is this note, followed there. */
    private void findIt(String id,String root) {
        int job=a.busy(Say.t("Looking at the file…"));
        a.background.submit(()->{
            for(FolderMirror.Entry e:phone.list(root)) {
                if(e.folder()||!NoteFile.markdownFile(e.name()))continue;
                try{FolderMirror.Change c=mirror.findIt(id,e.where());return new Object[]{c,e.name()};}
                catch(IllegalStateException notThis){/* another note's, or none's */}
            }
            return null;
        },got->{
            if(got==null){a.busyDone(job,Say.t("The note's file is not in that folder."));return;}
            FolderMirror.Change c=(FolderMirror.Change)got[0];
            a.busyDone(job,Say.t("{0} found again",(String)got[1]));
            a.changedUnderneath(id);if(c.did()==FolderMirror.Did.TOOK_IN)a.sendTaken(id);
            a.refresh();
        },e->a.busyDone(job,failed(e)));
    }

    /** Show in Files: the folder opened in the phone's Files, or the folder a file is in; where it is gone, why. */
    void showInFiles(String id) {
        String where=mirror.whereOf(id);
        if(where==null)return;
        a.background.submit(()->{
            FolderMirror.Entry e=phone.stat(where);
            String open=e!=null&&e.folder()?where:PhonePlaces.parent(where);
            FolderMirror.Entry up=open==null?null:phone.stat(open);
            return new Object[]{e,up==null?null:open,phone.away(where)};
        },got->{
            String open=(String)got[1];
            if(got[0]==null){say(lostWords(Boolean.TRUE.equals(got[2])?FolderMirror.DRIVE:FolderMirror.GONE,PhonePlaces.name(where),where));if(open==null)return;}
            if(open==null)return;
            Uri folder=DocumentsContract.buildDocumentUriUsingTree(Uri.parse(PhonePlaces.tree(open)),PhonePlaces.id(open));
            Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(folder,Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{a.startActivity(view);}
            catch(ActivityNotFoundException|SecurityException none) {
                // The Files app of some phones opens only the plain address of a document, not one reached through a tree.
                try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(DocumentsContract.buildDocumentUri(PhonePlaces.STORAGE,PhonePlaces.id(open)),Document.MIME_TYPE_DIR));}
                catch(ActivityNotFoundException|SecurityException neither){say(Say.t("Files could not be opened"));}
            }
        },e->say(failed(e)));
    }

    /** The files a folder let go of could not bring in, named: no copy of them can be read on this phone. */
    private static String notBroughtIn(java.util.List<String> names){return Say.t("{0} could not be brought into Mininotes: no copy of it can be read here",String.join(", ",names));}

    /** Keep it inside only: no longer kept on this phone. The note or folder stays, and so does the file, where it is. */
    private void insideOnly(String id) {
        String where=mirror.whereOf(id);
        a.background.submit(()->mirror.keepInsideOnly(id),notIn->{
            say(notIn.isEmpty()?Say.t("Kept inside Mininotes only. {0} stays where it is",where==null||PhonePlaces.name(where)==null?"":PhonePlaces.name(where)):notBroughtIn(notIn));
            a.refresh();
        },e->say(failed(e)));
    }

    /**
     * Remove from the app: Mininotes no longer keeps it, and the file or the folder stays exactly as it is, where it is. What
     * was in Mininotes goes to the bin, so it can still be put back, as on the PC.
     */
    private void outOfTheApp(NoteStore.Branch thing) {
        String where=mirror.whereOf(thing.id);
        String called=where==null||PhonePlaces.name(where)==null?"":PhonePlaces.name(where);
        // Asked first, as the "…" promises and as the PC's Remove from Mininotes… asks: saying nothing on the phone is deleted.
        MainActivity.Box box=a.new Box();
        box.setTitle(Say.t("Remove “{0}” from Mininotes on this phone?",thing.name));
        box.setMessage(Say.t("Nothing is deleted. {0} on this phone stays where it is, as it is. What is in Mininotes goes to the bin, where you can put it back. Your other devices keep theirs.",called));
        box.setPositiveButton("Remove from Mininotes",(d,w)->a.background.submit(()->mirror.keepInsideOnly(thing.id),notIn->{
            a.putAway(thing,true);
            say(notIn.isEmpty()?Say.t("Removed from Mininotes. {0} stays where it is",called):notBroughtIn(notIn));
        },e->say(failed(e))));
        box.setNegativeButton("Cancel",(d,w)->{});
        box.show();
    }
}
