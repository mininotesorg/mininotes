// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.mininotes.desktop.platform.AtomicFile;

/**
 * Notes and folders kept as files too (the owner, 2026-10-13; docs/FILES.md, decision 162), on the PC: a note written as
 * Markdown in a folder anywhere on the PC, an external drive included, and kept up to date both ways; a folder kept on disk,
 * any file in it kept in step (decision 174).
 *
 * <p>What is decided (new, changed, moved, both changed, lost, written out) is FolderMirror's, shared with the phone
 * (decision 379). This class gives it the PC's disk by path ({@link OnThisPc}), speaks to the rest of the PC in paths as it
 * always did, and keeps what only the PC has: Windows watching its folders, the menus, the boxes and the line over a note
 * whose file is lost.
 *
 * <p>Never written out: a private space and anything in it, and anything while the notebook is locked (decision 114's
 * guard, at this door). The writing refuses them itself, whatever a menu offered. Blocking: run on the notebook's worker.
 */
final class DesktopOnDisk extends FolderMirror {
    /** One note or folder kept on disk, as the notebook keeps it, its place a path: what the PC's screens and tests read. */
    record Link(String id,String kind,Path path,String hash,long at,long revision,String head,String under,String lost) {
        boolean note(){return NOTE.equals(kind);}
        boolean folder(){return FOLDER.equals(kind);}
        boolean file(){return FILE.equals(kind);}
        boolean isLost(){return !lost.isEmpty();}
        static Link of(FolderMirror.Link l) {
            return l==null?null:new Link(l.id(),l.kind(),Path.of(l.where()),l.hash(),l.at(),l.revision(),l.head(),l.under(),l.lost());
        }
    }

    /**
     * @param privately whether an id is a private space's or in one: never written out (decision 111)
     * @param locked    whether the notebook is locked, or locking: nothing is written out then
     */
    DesktopOnDisk(NoteStore store,Predicate<String> privately,BooleanSupplier locked) {
        super(store,new OnThisPc(),privately,locked);
    }

    // ---- the shared logic, in paths ---------------------------------------------------------------------------------
    // A place given to FolderMirror is the path made absolute and plain, as it always was before it was kept or compared.

    private static String where(Path p){return p.toAbsolutePath().normalize().toString();}

    List<Link> links(){List<Link> all=new ArrayList<>();for(FolderMirror.Link l:kept())all.add(Link.of(l));return all;}
    Link link(String id){return Link.of(kept(id));}
    /** Where a thing kept on disk is, as last read; null for one not kept. */
    Path pathOf(String id){String w=whereOf(id);return w==null?null:Path.of(w);}

    Link keepNote(String id,Path folder) throws IOException{return Link.of(keepNote(id,where(folder)));}
    /** The save box gives the file: its folder is where the note is kept, its name what the note is called. */
    Link keepNoteAs(String id,Path file) throws IOException{return Link.of(keepNoteAs(id,file.toAbsolutePath().toString()));}
    Change findIt(String id,Path picked) throws IOException{return findIt(id,where(picked));}
    NoteStore.Note open(Path picked,String folder) throws IOException{return open(where(picked),folder);}
    Link keepFolder(String id,Path parent) throws IOException{return Link.of(keepFolder(id,where(parent)));}
    Link syncFile(Path picked) throws IOException{return Link.of(syncFile(where(picked)));}
    Link syncFolder(Path picked) throws IOException{return Link.of(syncFolder(where(picked)));}
    Link syncFolder(Path picked,String in) throws IOException{return Link.of(syncFolder(where(picked),in));}

    /** The folders Windows is asked to watch: each note's, and every folder in a folder kept on disk. */
    Set<Path> watched(){Set<Path> dirs=new HashSet<>();for(String w:toWatch())dirs.add(Path.of(w));return dirs;}

    /** A file's hash, read as it streams: a film is never held in memory to be compared. Also Open's working copies'. */
    static String hashOf(Path file) throws IOException {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(java.io.InputStream in=Files.newInputStream(file)){byte[] piece=new byte[65536];int n;while((n=in.read(piece))!=-1)digest.update(piece,0,n);}
            return Update.hex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException none){throw new IllegalStateException(none);}
    }

    /** Whether a path is on a drive, or a share, that is not there now: unplugged, not lost. */
    static boolean driveGone(Path p) {
        Path root=p.getRoot();
        return root!=null&&!Files.exists(root);
    }
    /** The drive a path is on, as Windows says it: E:, or the share. */
    static String drive(Path p) {
        Path root=p.getRoot();if(root==null)return "";
        String r=root.toString();
        return r.endsWith("\\")&&r.length()>1?r.substring(0,r.length()-1):r;
    }

    // ---- the disk ---------------------------------------------------------------------------------------------------

    /**
     * The PC's disk as FolderMirror sees it: a place is a Windows path, compared as Windows compares them (case does not
     * count), written whole through AtomicFile so a file is never left half written.
     */
    static final class OnThisPc implements FolderMirror.Access {
        @Override public Entry stat(String where) {
            Path p=Path.of(where);
            BasicFileAttributes a;
            try{a=Files.readAttributes(p,BasicFileAttributes.class);}catch(IOException|RuntimeException none){return null;}
            Path name=p.getFileName();
            return new Entry(where,name==null?null:name.toString(),a.isDirectory(),a.size(),a.lastModifiedTime().toMillis());
        }
        @Override public List<Entry> list(String folder) throws IOException {
            List<Entry> out=new ArrayList<>();
            try(DirectoryStream<Path> in=Files.newDirectoryStream(Path.of(folder))) {
                for(Path p:in) {
                    Path f=p.toAbsolutePath().normalize();
                    long size=0,modified=0;
                    try{BasicFileAttributes a=Files.readAttributes(f,BasicFileAttributes.class);size=a.size();modified=a.lastModifiedTime().toMillis();}
                    catch(IOException|RuntimeException unreadable){/* taken as nothing to read yet */}
                    out.add(new Entry(f.toString(),f.getFileName().toString(),Files.isDirectory(f),size,modified));
                }
            }
            return out;
        }
        @Override public byte[] read(String where) throws IOException{return Files.readAllBytes(Path.of(where));}
        @Override public java.io.InputStream open(String where) throws IOException{return Files.newInputStream(Path.of(where));}
        @Override public void write(String where,byte[] bytes) throws IOException{AtomicFile.write(Path.of(where),bytes);}
        @Override public void makeFolder(String where) throws IOException{Files.createDirectories(Path.of(where));}
        @Override public void move(String from,String to) throws IOException{Files.move(Path.of(from),Path.of(to));}
        @Override public String kind(String where) throws IOException{return Files.probeContentType(Path.of(where));}
        @Override public String child(String folder,String name){return Path.of(folder).resolve(name).toAbsolutePath().normalize().toString();}
        @Override public String parent(String where){Path p=Path.of(where).getParent();return p==null?null:p.toString();}
        @Override public String name(String where){Path p=Path.of(where).getFileName();return p==null?null:p.toString();}
        @Override public boolean same(String a,String b){return Path.of(a).equals(Path.of(b));}
        @Override public boolean within(String where,String folder){return Path.of(where).startsWith(Path.of(folder));}
        @Override public String moved(String where,String was,String now){Path w=Path.of(was);return Path.of(now).resolve(w.relativize(Path.of(where))).toString();}
        @Override public int order(String a,String b){return Path.of(a).compareTo(Path.of(b));}
        @Override public boolean away(String where){return driveGone(Path.of(where));}
        /**
         * In the running app, a file deleted because it was deleted on another device or put in the bin in Mininotes goes to
         * the Recycle Bin, as DesktopPrivate moves an original there, so it is where the owner looks first; where Windows will
         * not, it is deleted, its bytes kept in Mininotes' bin or its words in the notebook. The tests never fill it.
         */
        static volatile boolean recycle;
        @Override public void delete(String where) throws IOException {
            Path p=Path.of(where);
            if(recycle)try{if(java.awt.Desktop.isDesktopSupported()&&java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH)
                &&java.awt.Desktop.getDesktop().moveToTrash(p.toFile())&&!Files.exists(p))return;}catch(RuntimeException|Error refused){/* deleted below */}
            Files.delete(p);
        }
        /** Mininotes' mark in Explorer taken off before (decision 380), or the folder would never be empty of it. */
        @Override public boolean removeFolder(String where) throws IOException{return DesktopFolderMark.removeFolder(Path.of(where));}
        @Override public String drive(String where){return DesktopOnDisk.drive(Path.of(where));}
        @Override public void log(String line){org.mininotes.desktop.platform.util.Log.i("Mininotes/OnDisk",line);}
    }

    // ---- on the PC's screen -----------------------------------------------------------------------------------------

    /** Windows asked to say when anything changes in the folders watched: a look follows a moment later, once it settled. */
    static final class Watch implements AutoCloseable {
        private final WatchService service;private final Map<Path,WatchKey> keys=new HashMap<>();private final Runnable changed;
        Watch(Runnable changed) throws IOException {
            this.changed=changed;service=FileSystems.getDefault().newWatchService();
            Thread t=new Thread(this::listen,"mininotes-ondisk");t.setDaemon(true);t.start();
        }
        /** The folders to watch now: new ones added, ones no longer wanted let go. A folder that cannot be watched is looked at in the rounds. */
        synchronized void watch(Set<Path> dirs) {
            for(Iterator<Map.Entry<Path,WatchKey>> it=keys.entrySet().iterator();it.hasNext();){var one=it.next();if(!dirs.contains(one.getKey())||!one.getValue().isValid()){one.getValue().cancel();it.remove();}}
            for(Path d:dirs)if(!keys.containsKey(d))
                try{keys.put(d,d.register(service,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_DELETE,StandardWatchEventKinds.ENTRY_MODIFY));}
                catch(IOException|RuntimeException unwatchable){/* the round every half minute still looks */}
        }
        private void listen() {
            while(true) {
                WatchKey key;
                try{key=service.take();}catch(InterruptedException|ClosedWatchServiceException closed){return;}
                key.pollEvents();key.reset();changed.run();
            }
        }
        @Override public void close(){try{service.close();}catch(IOException closed){/* closed */}}
    }

    private Watch watch;private javax.swing.Timer soonTimer,round;private boolean looking,again,firstLook=true;

    /**
     * Started once the window is up: every file kept looked at, the folders watched, and a look again a moment after
     * anything changes in them, after anything is saved or arrives, and every half minute for what Windows cannot watch
     * (a drive plugged in again, a folder on another computer).
     */
    void start(Desktop d) {
        OnThisPc.recycle=true;
        soonTimer=new javax.swing.Timer(700,e->look(d));soonTimer.setRepeats(false);
        round=new javax.swing.Timer(30_000,e->look(d));round.start();
        try{watch=new Watch(()->javax.swing.SwingUtilities.invokeLater(this::soon));}catch(IOException|RuntimeException none){watch=null;}
        look(d);
    }
    /** A look a moment from now; more changes before then wait for the same one. */
    void soon(){if(soonTimer!=null)soonTimer.restart();}
    void stop() {
        if(soonTimer!=null)soonTimer.stop();if(round!=null)round.stop();
        if(watch!=null)watch.close();watch=null;soonTimer=null;round=null;
    }
    private void look(Desktop d) {
        if(soonTimer==null)return;
        if(looking){again=true;return;}
        looking=true;
        // Each look also marks in Explorer any folder that has become one kept on disk since (decision 380).
        d.disk.submit(()->{List<Change> did=pass();DesktopFolderMark.keep(this);return new Object[]{did,watched()};},got->{
            looking=false;
            @SuppressWarnings("unchecked") List<Change> changes=(List<Change>)got[0];
            @SuppressWarnings("unchecked") Set<Path> dirs=(Set<Path>)got[1];
            if(watch!=null)watch.watch(dirs);
            said(d,changes);
            // Asked once at start for what was left waiting, as it is when it happens.
            if(firstLook){firstLook=false;d.disk.submit(this::filesAsked,asked->asked.forEach((id,name)->askWhichFile(d,id,name)),e->{});}
            if(again){again=false;soon();}
        },e->looking=false);
    }

    /**
     * What a look did, said: what was taken in, found or lost, on the bar; the note on the page follows what was taken in;
     * and what was taken in goes on as any edit goes. Writing a file is what is expected, and is not said each time.
     */
    private void said(Desktop d,List<Change> changes) {
        String words=null;boolean drawn=false;
        for(Change c:changes) {
            switch(c.did()) {
                case TOOK_IN->{d.sendSoon(c.id());d.follow(c.id());words=Say.t("Taken in from {0}",c.name());}
                case BOTH->{Link l=link(c.id());if(l!=null&&l.file())askWhichFile(d,c.id(),c.name());else words=lostWords(ASK,c.name(),pathOf(c.id()));}
                // A file's own words, as the phone says them: a file has no Versions; a note's go there.
                case READ_ONLY->{Link l=link(c.id());words=l!=null&&l.file()?Say.t("Read only here. What changed in {0} is not sent",c.name()):Say.t("Read only here. What {0} said is kept in Versions",c.name());}
                case SET_ASIDE->words=Say.t("Read only here. Your changes are kept beside it as {0}",c.name());
                case ADDED->{d.sendSoon(c.id());words=Say.t("{0} added from the folder on disk",c.name());}
                case FILE_ADDED->{d.fileToMine(c.id());words=Say.t("{0} added from the folder on disk",c.name());}
                case FILE_TAKEN->{d.fileToMine(c.id());words=Say.t("Taken in from {0}",c.name());}
                case FOUND->{d.follow(c.id());words=Say.t("{0} found again",c.name());}
                // Deleted from the folder on disk: in the bin here, and on the owner's other devices (decision 380a).
                case DELETED->{words=Say.t("{0} was deleted from its folder on this PC. It is in the bin",c.name());}
                // Put back with no copy of its bytes on this PC yet: said once, never a silent wait.
                case NOT_BACK->words=Say.t("{0} cannot be put back yet: none of your devices has sent it",c.name());
                case LOST->words=lostWords(state(c.id()),c.name(),pathOf(c.id()));
                default->{}
            }
            drawn|=c.did()!=Did.NOTHING&&c.did()!=Did.WROTE;
        }
        if(words!=null){d.status.setToolTipText(null);d.status.setText(words);}
        if(drawn)d.refresh();
        else if(d.home!=null)d.home.repaint();
        d.lostStrip.update(d);
    }

    /**
     * Which version a file changed on this PC and in Mininotes keeps, asked in a box of its own that waits for the owner;
     * nothing is written over until then. Closed without an answer, it is asked again from the file's menu.
     */
    static void askWhichFile(Desktop d,String id,String name) {
        if(asking.contains(id))return;
        asking.add(id);
        Object[] ways={Say.t("Keep the file on this PC"),Say.t("Keep the version from Mininotes"),Say.t("Decide later")};
        javax.swing.SwingUtilities.invokeLater(()->{
            int picked=javax.swing.JOptionPane.showOptionDialog(d.frame,
                Say.t("{0} was changed on this PC and in Mininotes. Which version should it keep? The other one is replaced.",name),
                Say.t("Changed in two places"),javax.swing.JOptionPane.DEFAULT_OPTION,javax.swing.JOptionPane.QUESTION_MESSAGE,null,ways,ways[0]);
            asking.remove(id);
            if(picked!=0&&picked!=1){d.status.setText(Say.t("{0} waits: which version to keep, from its menu",name));return;}
            boolean theDisk=picked==0;
            d.disk.submit(()->d.onDisk.settleFile(id,theDisk),c->{
                if(theDisk)d.fileToMine(id);
                d.status.setText(theDisk?Say.t("Taken in from {0}",name):Say.t("{0} on this PC is Mininotes' version now",name));
                d.refresh();
            },e->failed(d,e));
        });
    }
    private static final Set<String> asking=new HashSet<>();

    /** Why a file is lost, in a few words with its name. */
    static String lostWords(String why,String name,Path path) {
        if(DRIVE.equals(why))return Say.t("{0} is on {1}, not connected",name,path==null?"":drive(path));
        if(OTHER.equals(why))return Say.t("{0} now holds another note",name);
        if(LONG.equals(why))return Say.t("{0} is too long to take in",name);
        if(ASK.equals(why))return Say.t("{0} changed here and in its file. Which words should it keep?",name);
        Path in=path==null?null:path.getParent();
        return Say.t("{0} is no longer in {1}",name,in==null||in.getFileName()==null?String.valueOf(in):in.getFileName().toString());
    }

    /** The menu lines for a note or a folder, kept on disk or not. A private thing never has them (decision 111). */
    static void rows(Desktop d,javax.swing.JPopupMenu menu,NoteStore.Branch thing) {
        boolean note=thing.kind==NoteStore.Branch.Kind.PAGE,folder=DesktopMoving.shelf(thing.kind);
        if(!note&&!folder||d.onDisk==null)return;
        String state=d.onDisk.state(thing.id);
        // Where it lives, here and on the other devices, is the menu's first lines (see whereRows).
        if(state==null) {
            // A folder kept on a phone arrives an ordinary folder here; kept on this PC too, the two are mirrors.
            javax.swing.JMenuItem keep=DesktopMenus.item("Save on my device…");
            keep.addActionListener(a->{if(note)keepAsFile(d,thing);else keepAsFolder(d,thing);});menu.add(keep);
            return;
        }
        javax.swing.JMenuItem show=DesktopMenus.item("Show in Explorer");show.addActionListener(a->showInExplorer(d,thing.id));menu.add(show);
        if(!state.isEmpty()&&note){javax.swing.JMenuItem find=DesktopMenus.item("Find it…");find.addActionListener(a->findIt(d,thing.id));menu.add(find);}
        if(!d.onDisk.underFolder(thing.id)){javax.swing.JMenuItem inside=DesktopMenus.item("Keep it inside only");inside.addActionListener(a->insideOnly(d,thing.id));menu.add(inside);}
        // Out of Mininotes altogether, the file left where it is (the owner, 2026-10-14: "here we miss remove from the app").
        if(!d.onDisk.underFolder(thing.id)){javax.swing.JMenuItem out=DesktopMenus.item("Remove from the app…");out.addActionListener(a->outOfTheApp(d,thing));menu.add(out);}
    }

    /**
     * Where a folder lives, the first lines of its menu (the owner, 2026-10-18: "this folder should be shown in the app as
     * external folder and the content of it saved of course out of the app"; decision 197): on this PC, then on each of the
     * owner's other devices that keeps it (decision 379); a folder inside one kept on disk too, its own place. Lines, not
     * something to click. Whether any was added, so a separator can part them from the rest.
     */
    static boolean whereRows(Desktop d,javax.swing.JPopupMenu menu,NoteStore.Branch thing) {
        if(d.onDisk==null||!DesktopMoving.shelf(thing.kind))return false;
        boolean any=false;
        Path there=d.onDisk.state(thing.id)==null?null:d.onDisk.pathOf(thing.id);
        if(there!=null){javax.swing.JMenuItem lives=DesktopMenus.plain(Say.t("On this PC: {0}",there.toString()));lives.setEnabled(false);menu.add(lives);any=true;}
        for(String[] one:d.onDisk.elsewhere(thing.id)){javax.swing.JMenuItem other=DesktopMenus.plain(Say.t("Also on {0}: {1}",one[0],one[1]));other.setEnabled(false);menu.add(other);any=true;}
        return any;
    }

    /**
     * Remove from the app: Mininotes no longer keeps it, and the file or the folder on disk stays exactly as it is, where it
     * is. What was in Mininotes goes to the bin, so it can still be put back; nothing on the disk is touched.
     */
    static void outOfTheApp(Desktop d,NoteStore.Branch thing) {
        Path p=d.onDisk.pathOf(thing.id);
        // Asked first, as the "…" promises, in the words of a linked file's Remove from Mininotes… (decision 178).
        if(!DesktopUi.confirm(d.frame,Say.t("Remove “{0}” from Mininotes on this PC?",thing.name),
            Say.t("Nothing is deleted. {0} on this PC stays where it is, as it is. What is in Mininotes goes to the bin, where you can put it back. Your other devices keep theirs.",p==null||p.getFileName()==null?"":p.getFileName().toString()),
            Say.t("Remove from Mininotes"),false))return;
        d.disk.submit(()->{DesktopFolderMark.drop(d.onDisk,thing.id);return d.onDisk.keepInsideOnly(thing.id);},notIn->{
            d.putAway(thing,true);
            d.status.setText(notIn.isEmpty()?Say.t("Removed from Mininotes. {0} stays where it is",p==null?"":p.getFileName().toString()):notBroughtIn(notIn));
            d.lostStrip.update(d);
        },e->failed(d,e));
    }

    /** The folder last chosen, offered first next time; Documents the first time. */
    private static java.io.File lastFolder(Desktop d) {
        String kept=d.context.getSharedPreferences("settings",0).getString("onDiskFolder","");
        if(!kept.isEmpty()&&Files.isDirectory(Path.of(kept)))return new java.io.File(kept);
        java.io.File documents=new java.io.File(System.getProperty("user.home"),"Documents");
        return documents.isDirectory()?documents:new java.io.File(System.getProperty("user.home"));
    }
    private static Path chooseFolder(Desktop d,String title) {
        try {
            Path chosen=DesktopFileDialog.folder(d.frame,title,lastFolder(d).toPath(),"Keep here");
            if(chosen!=null)d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",chosen.toString()).apply();
            return chosen;
        } catch(DesktopFileDialog.Unavailable old){/* Java's own box, then */}
        javax.swing.JFileChooser pick=new javax.swing.JFileChooser(lastFolder(d));
        pick.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);pick.setDialogTitle(Say.t(title));
        if(pick.showDialog(d.frame,Say.t("Keep here"))!=javax.swing.JFileChooser.APPROVE_OPTION||pick.getSelectedFile()==null)return null;
        Path chosen=pick.getSelectedFile().toPath().toAbsolutePath();
        d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",chosen.toString()).apply();
        return chosen;
    }
    /** Said when the notebook is encrypted: what is written out is not (docs/FILES.md, accepted by the owner). */
    private static String plain(Desktop d){return DesktopLock.locked(d.context.getFilesDir().toPath())?" "+Say.t("The file is not encrypted."):"";}
    private static String folderName(Path p){return p.getFileName()==null?p.toString():p.getFileName().toString();}
    private static void failed(Desktop d,Exception e){d.status.setText(Say.t(e.getMessage()==null?"That did not finish. Please try again.":e.getMessage()));}

    /** Keep as a file…: the folder chosen, the note written there, and said. */
    static void keepAsFile(Desktop d,NoteStore.Branch note) {
        // Saved first, so the name the box offers is the note's title as it is now (the owner, 2026-10-13: "by default the
        // name when saving should be the title of the note").
        d.save(()->d.disk.submit(()->{NoteStore.Note n=d.store.get(note.id);return n==null?"Untitled":NoteFile.fileName(name(n));},named->{
            Path file;
            try{file=DesktopFileDialog.save(d.frame,"Keep as a file",lastFolder(d).toPath(),named+NoteFile.EXTENSION,"Keep here");}
            catch(DesktopFileDialog.Unavailable old){
                // Java's own box where Windows' cannot be had: the folder chosen, the note's title as the name.
                Path folder=chooseFolder(d,"Keep as a file");file=folder==null?null:folder.resolve(named+NoteFile.EXTENSION);
            }
            if(file==null)return;
            Path chosen=file.toAbsolutePath();
            d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",chosen.getParent().toString()).apply();
            d.status.setText(Say.t("Writing the file…"));
            d.disk.submit(()->d.onDisk.keepNoteAs(note.id,chosen),l->{
                d.status.setText(Say.t("Kept as {0} in {1}",l.path().getFileName().toString(),folderName(chosen.getParent()))+plain(d));
                // Named otherwise in the box: the note took that name, which goes as any rename goes.
                d.sendSoon(note.id);d.follow(note.id);d.refresh();d.onDisk.soon();
            },e->failed(d,e));
        },e->failed(d,e)));
    }
    /** Keep as a folder on disk…: the folder and all in it written in the one chosen, and kept both ways. */
    static void keepAsFolder(Desktop d,NoteStore.Branch folder) {
        Path parent=chooseFolder(d,"Keep as a folder on disk");
        if(parent==null)return;
        d.save(()->{
            d.status.setText(Say.t("Writing the files…"));
            d.disk.submit(()->{Link kept=d.onDisk.keepFolder(folder.id,parent);DesktopFolderMark.keep(d.onDisk);return kept;},l->{
                d.status.setText(Say.t("Kept as the folder {0} in {1}",l.path().getFileName().toString(),folderName(parent))+plain(d));
                d.refresh();d.onDisk.soon();
            },e->failed(d,e));
        });
    }

    /** Share a file through Mininotes…: the file chosen, taken in where it is, said, and shown on Home. */
    static void syncFile(Desktop d) {
        List<Path> files;
        try{files=DesktopFileDialog.openAny(d.frame,"Share a file through Mininotes",lastFolder(d).toPath(),false);}
        catch(DesktopFileDialog.Unavailable old) {
            javax.swing.JFileChooser pick=new javax.swing.JFileChooser(lastFolder(d));pick.setDialogTitle(Say.t("Share a file through Mininotes"));
            if(pick.showOpenDialog(d.frame)!=javax.swing.JFileChooser.APPROVE_OPTION||pick.getSelectedFile()==null)return;
            files=List.of(pick.getSelectedFile().toPath());
        }
        if(files==null||files.isEmpty())return;
        Path file=files.get(0);
        d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",file.toAbsolutePath().getParent().toString()).apply();
        d.status.setToolTipText(null);d.status.setText(Say.t("Taking in {0}…",file.getFileName().toString()));
        d.disk.submit(()->d.onDisk.syncFile(file),l->{
            d.fileToMine(l.id());
            d.status.setText(Say.t("{0} stays where it is. Each version you save goes to your devices",l.path().getFileName().toString()));
            d.refresh();d.onDisk.soon();
        },e->failed(d,e));
    }

    /** Keep a Windows folder in sync…: the folder chosen, taken in, said while it is, and shown on Home. */
    static void syncFolder(Desktop d){syncFolder(d,Things.HOME);}
    /** The same from a +: the folder made where the + is (Home, or a folder of Mininotes not kept outside already). */
    static void syncFolder(Desktop d,String in) {
        Path dir=chooseFolder(d,"Sync a folder of this PC");
        if(dir==null)return;
        d.save(()->{
            d.status.setToolTipText(null);d.status.setText(Say.t("Taking in {0}…",dir.getFileName()==null?dir.toString():dir.getFileName().toString()));
            d.disk.submit(()->{Link kept=d.onDisk.syncFolder(dir,in);DesktopFolderMark.keep(d.onDisk);return kept;},l->{
                d.status.setText(Say.t("{0} is kept in step with Mininotes and your devices",l.path().getFileName().toString())+plain(d));
                d.refresh();d.onDisk.soon();
            },e->failed(d,e));
        });
    }

    /** Open a Markdown file…: each one chosen a note kept as that file, on Home; the last one opened. */
    static void openFile(Desktop d) {
        try {
            List<Path> files=DesktopFileDialog.open(d.frame,"Open a Markdown file",lastFolder(d).toPath(),true);
            if(files==null||files.isEmpty())return;
            d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",files.get(0).toAbsolutePath().getParent().toString()).apply();
            open(d,files,Things.HOME,null);return;
        } catch(DesktopFileDialog.Unavailable old){/* Java's own box, then */}
        javax.swing.JFileChooser pick=new javax.swing.JFileChooser(lastFolder(d));
        pick.setMultiSelectionEnabled(true);pick.setDialogTitle(Say.t("Open a Markdown file"));
        pick.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Markdown (*.md)","md","markdown"));
        if(pick.showOpenDialog(d.frame)!=javax.swing.JFileChooser.APPROVE_OPTION)return;
        java.io.File[] chosen=pick.getSelectedFiles();if(chosen.length==0&&pick.getSelectedFile()!=null)chosen=new java.io.File[]{pick.getSelectedFile()};
        List<Path> files=new ArrayList<>();for(java.io.File f:chosen)files.add(f.toPath());
        if(files.isEmpty())return;
        d.context.getSharedPreferences("settings",0).edit().putString("onDiskFolder",files.get(0).toAbsolutePath().getParent().toString()).apply();
        open(d,files,Things.HOME,null);
    }

    /**
     * Markdown files made notes kept as themselves, where they are: from Open a Markdown file…, or dropped on Home or a
     * folder ({@code place}: the place a drop on Temp's icon puts them in, or null). One is opened on the page; many are said.
     */
    static void open(Desktop d,List<Path> files,String folder,String place) {
        d.save(()->{
            d.status.setText(Say.t("Opening the file…"));
            d.disk.submit(()->{
                List<NoteStore.Note> made=new ArrayList<>();List<String> refused=new ArrayList<>();
                for(Path f:files)try{NoteStore.Note n=d.onDisk.open(f,folder);made.add(n);if(place!=null)d.intoPlaceNow(NoteStore.Branch.Kind.PAGE,n.id,place);}
                catch(IOException|RuntimeException e){refused.add(f.getFileName()+": "+Say.t(e.getMessage()==null?"It could not be read.":e.getMessage()));}
                return new Object[]{made,refused};
            },got->{
                @SuppressWarnings("unchecked") List<NoteStore.Note> made=(List<NoteStore.Note>)got[0];
                @SuppressWarnings("unchecked") List<String> refused=(List<String>)got[1];
                d.refresh();d.onDisk.soon();
                for(NoteStore.Note n:made)d.sendSoon(n.id);
                if(!refused.isEmpty()){d.status.setText(Say.t(refused.get(0)));return;}
                if(made.size()==1){d.open(made.get(0).id);d.status.setText(Say.t("{0} opened as a note",files.get(0).getFileName().toString()));}
                else d.status.setText(Say.t("{0} Markdown files opened as notes",made.size()));
            },e->failed(d,e));
        });
    }

    /** Show in Explorer: the file chosen in its folder, or the folder kept on disk opened; where it is gone, what is left of the way to it. */
    static void showInExplorer(Desktop d,String id) {
        Path p=d.onDisk.pathOf(id);
        if(p==null)return;
        try {
            if(Files.isRegularFile(p))new ProcessBuilder("explorer.exe","/select,",p.toString()).start();
            else if(Files.isDirectory(p))new ProcessBuilder("explorer.exe",p.toString()).start();
            else if(p.getParent()!=null&&Files.isDirectory(p.getParent())){new ProcessBuilder("explorer.exe",p.getParent().toString()).start();d.status.setText(lostWords(GONE,p.getFileName().toString(),p));}
            else d.status.setText(lostWords(driveGone(p)?DRIVE:GONE,p.getFileName().toString(),p));
        } catch(IOException none){d.status.setText(Say.t("Explorer could not be opened"));}
    }

    /** The files a folder let go of could not bring in, named: no copy of them can be read on this PC (gone, or in the bin with no bytes). */
    static String notBroughtIn(List<String> names){return Say.t("{0} could not be brought into Mininotes: no copy of it can be read here",String.join(", ",names));}

    /** Keep it inside only: no longer kept on disk. The note stays, and so does the file, where it is. */
    static void insideOnly(Desktop d,String id) {
        Path p=d.onDisk.pathOf(id);
        d.disk.submit(()->{DesktopFolderMark.drop(d.onDisk,id);return d.onDisk.keepInsideOnly(id);},notIn->{
            d.status.setText(notIn.isEmpty()?Say.t("Kept inside Mininotes only. {0} stays where it is",p==null?"":p.getFileName().toString()):notBroughtIn(notIn));
            d.refresh();d.lostStrip.update(d);
        },e->failed(d,e));
    }

    /**
     * Which words a note changed in both places keeps: the file's, taken in as an edit made outside, Mininotes' own kept in
     * Versions; or Mininotes', written to the file, the file's kept in Versions. Nothing anybody wrote is lost either way.
     */
    static void settle(Desktop d,String id,boolean theFiles) {
        d.disk.submit(()->{d.onDisk.settled(id,theFiles);return null;},done->{
            d.status.setToolTipText(null);d.status.setText(Say.t(theFiles?"The file's words are kept. Mininotes' are in Versions":"Mininotes' words are kept. The file's are in Versions"));
            d.onDisk.soon();d.lostStrip.update(d);
        },e->failed(d,e));
    }

    /** Find it…: the file picked where it is now, taken only if it is this note's. */
    static void findIt(Desktop d,String id) {
        Path was=d.onDisk.pathOf(id);
        java.io.File from=was!=null&&was.getParent()!=null&&Files.isDirectory(was.getParent())?was.getParent().toFile():lastFolder(d);
        Path picked;
        try {
            List<Path> got=DesktopFileDialog.open(d.frame,"Find it",from.toPath(),false);
            if(got==null||got.isEmpty())return;
            picked=got.get(0);
        } catch(DesktopFileDialog.Unavailable old) {
            javax.swing.JFileChooser pick=new javax.swing.JFileChooser(from);
            pick.setDialogTitle(Say.t("Find it"));pick.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Markdown (*.md)","md","markdown"));
            if(pick.showOpenDialog(d.frame)!=javax.swing.JFileChooser.APPROVE_OPTION||pick.getSelectedFile()==null)return;
            picked=pick.getSelectedFile().toPath();
        }
        Path file=picked;
        d.status.setText(Say.t("Looking at the file…"));
        d.disk.submit(()->d.onDisk.findIt(id,file),c->{
            d.status.setText(Say.t("{0} found again",file.getFileName().toString()));
            d.follow(id);if(c.did()==Did.TOOK_IN||c.did()==Did.BOTH)d.sendSoon(id);
            d.refresh();d.lostStrip.update(d);
        },e->failed(d,e));
    }

    /** The line on the open note while its file is lost: what happened, then Keep it inside only and Find it…. */
    static final class Strip extends javax.swing.JPanel {
        private final javax.swing.JLabel words=new javax.swing.JLabel();
        private final javax.swing.JPanel buttons=new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT,8,0));
        private String shownFor,shownWhy;
        Strip() {
            super(new java.awt.BorderLayout(12,0));
            setOpaque(false);setBorder(javax.swing.BorderFactory.createEmptyBorder(6,30,6,38));setVisible(false);
            words.setFont(DesktopUi.BODY.deriveFont(13.5f));words.setForeground(DesktopUi.INK);
            buttons.setOpaque(false);add(words,java.awt.BorderLayout.CENTER);add(buttons,java.awt.BorderLayout.EAST);
        }
        @Override protected void paintComponent(java.awt.Graphics g) {
            java.awt.Color warning=DesktopMark.ink(NoteLine.Tone.FAILED.mark);
            g.setColor(DesktopUi.mix(warning,DesktopUi.PAPER,0.88f));g.fillRect(0,0,getWidth(),getHeight());
            g.setColor(DesktopUi.mix(warning,DesktopUi.PAPER,0.6f));g.fillRect(0,getHeight()-1,getWidth(),1);
        }
        /** What the line says now, or null while it is put away: what the tests read. */
        String said(){return isVisible()?words.getText():null;}
        /** Shown, said again, or put away, for the note now open. */
        void update(Desktop d) {
            String id=d.noteShown();
            String why=id==null||d.onDisk==null?null:d.onDisk.state(id);
            if(why==null||why.isEmpty()){if(isVisible()){setVisible(false);revalidate();}shownFor=null;return;}
            if(id.equals(shownFor)&&why.equals(shownWhy)&&isVisible())return;
            shownFor=id;shownWhy=why;
            Path p=d.onDisk.pathOf(id);
            String said=lostWords(why,p==null?"":p.getFileName().toString(),p);
            words.setText(said);words.getAccessibleContext().setAccessibleName(said);
            words.setIcon(new javax.swing.Icon(){
                public int getIconWidth(){return 18;}public int getIconHeight(){return 18;}
                public void paintIcon(java.awt.Component c,java.awt.Graphics g,int x,int y){DesktopIcons.draw((java.awt.Graphics2D)g,"file-exclamation-point",x,y,18,DesktopMark.ink(NoteLine.Tone.FAILED.mark));}
            });words.setIconTextGap(8);
            buttons.removeAll();
            // Changed in both places: the two ways, the file's words the filled one, since an edit outside is what was just done.
            if(ASK.equals(why)) {
                buttons.add(DesktopUi.button("Keep Mininotes' words",()->settle(d,id,false)));
                buttons.add(DesktopUi.primary("Keep the file's words",()->settle(d,id,true)));
                setVisible(true);revalidate();repaint();return;
            }
            // The next thing to do is to find it: the one filled button, last, where the eye ends. Keeping it inside only is the other way out.
            if(!d.onDisk.underFolder(id))buttons.add(DesktopUi.button("Keep it inside only",()->insideOnly(d,id)));
            buttons.add(DesktopUi.primary("Find it…",()->findIt(d,id)));
            setVisible(true);revalidate();repaint();
        }
    }
}
