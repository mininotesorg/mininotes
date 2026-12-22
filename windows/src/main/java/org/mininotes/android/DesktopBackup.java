package org.mininotes.android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

final class DesktopBackup {
    private static final String TEXT="mininotes-backup.json";
    /**
     * The private file, as every backup carries it whether anything is private or not (decision 111): the same size for
     * everybody, random without a password, and put back as it was by a restore, where it opens with the same passwords.
     */
    static final String PAGES="pages";
    private static final long TEXT_LIMIT=32L*1024*1024;
    /** The start of a backup written while the notebook was locked: this, then its lock, then the sealed zip. */
    static final byte[] LOCKED={'M','N','B','1'};

    /**
     * A backup proposed (the owner, 2026-10-22: "Generally speaking we should propose a backup system. It should be clear
     * that any private element can't be backed up"; decision 235): when one was last saved here, and when this version first
     * opened the notebook, kept in its settings; the line the status strip says once 30 days have gone by with neither.
     */
    static final String BACKED_UP="backedUp",FIRST_SEEN="backupCountedFrom";
    static final String REMIND="No backup in 30 days. Back up now…";
    static final long REMIND_AFTER=30L*24*60*60*1000;
    /** Whether to propose one now: notes to lose, and 30 days since the last backup, or since counting began for none. */
    static boolean due(long now,long backedUp,long countedFrom,boolean anyNotes) {
        long since=Math.max(backedUp,countedFrom);
        return anyNotes&&since>0&&now-since>=REMIND_AFTER;
    }
    /** A time kept as words; 0 for none or anything unreadable. */
    static long number(String kept){try{return kept==null?0:Long.parseLong(kept.trim());}catch(NumberFormatException no){return 0;}}

    static void write(NoteStore store,Path target) throws Exception{write(store,target,null,null,null);}
    static void write(NoteStore store,Path target,byte[] key,byte[] lock) throws Exception{write(store,target,key,lock,null);}
    /**
     * With a key and its lock, the backup is sealed whole, and carries the lock so it opens with the same
     * password or recovery words anywhere - on a new PC, after this one is gone. The zip inside is never
     * written to disk plain: it is sealed as it is made.
     */
    static void write(NoteStore store,Path target,byte[] key,byte[] lock,Slots pages) throws Exception {
        writeSaved(store,target,key,lock,pages);
    }
    static void writeSaved(NoteStore store,Path target,byte[] key,byte[] lock,Slots pages) throws Exception{writeSaved(store,target,key,lock,pages,true);}
    /** With {@code files} false, the notes alone: smaller, and a restore of it brings back no file (decision 329). */
    static void writeSaved(NoteStore store,Path target,byte[] key,byte[] lock,Slots pages,boolean files) throws Exception {
        Path temp=Files.createTempFile(target.toAbsolutePath().getParent(),".mininotes-backup-",".tmp");
        var db=store.getWritableDatabase();db.beginTransaction();
        try {
            try(FileOutputStream file=new FileOutputStream(temp.toFile())) {
                // Read from the notebook here, on the thread holding it: the zip is made on another.
                List<NoteStore.Held> held=files?store.everyFile():List.of();
                if(key==null){zip(store,store.backup(),held,file,null,pages);}
                else {
                    DataOutputStream head=new DataOutputStream(file);head.write(LOCKED);head.writeShort(lock.length);head.write(lock);head.flush();
                    PipedInputStream plain=new PipedInputStream(1<<16);PipedOutputStream into=new PipedOutputStream(plain);
                    String text=store.backup();Exception[] failed={null};
                    Thread making=new Thread(()->{try(into){zip(store,text,held,into,key,pages);}catch(Exception e){failed[0]=e;}},"mininotes-backup");
                    making.start();
                    try{Sealed.seal(key,plain,file);}finally{making.join();}
                    if(failed[0]!=null)throw failed[0];
                }
                file.flush();file.getFD().sync();
            }
            Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            db.setTransactionSuccessful();
        } finally{db.endTransaction();Files.deleteIfExists(temp);}
    }
    private static void zip(NoteStore store,String text,List<NoteStore.Held> held,OutputStream out,byte[] key,Slots pages) throws IOException {
        ZipOutputStream zip=new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry(TEXT));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        for(NoteStore.Held one:held) {
            if(Attachment.idOf(Attachment.entry(one.id))==null)throw new IOException("Invalid attachment identifier");
            // A file whose one copy is in a folder kept on disk is not in the backup: the folder itself is what is backed up
            // (decision 380e). A restore leaves out a file it has no bytes for.
            if(store.bytesAt(one.id).isOutside())continue;
            zip.putNextEntry(new ZipEntry(Attachment.entry(one.id)));
            // Plain inside the backup, which is itself sealed when locked: it opens anywhere with its own lock. Unpacked too
            // (decision 112), so a backup is the files' own bytes, as an older build reads them.
            Path kept=store.fileFor(one.id).toPath();Shrink.Unpacking plain=Shrink.unpacking(zip);
            if(DesktopFiles.sealed(kept)){try(InputStream in=new BufferedInputStream(Files.newInputStream(kept))){Sealed.open(key,in,plain);}catch(Vault.Refused r){throw new IOException("An attachment could not be opened: "+r.getMessage());}}
            else Files.copy(kept,plain);
            plain.finish();
            zip.closeEntry();
        }
        if(pages!=null) {
            zip.putNextEntry(new ZipEntry(PAGES));
            try{pages.portable(zip);}catch(java.security.GeneralSecurityException e){throw new IOException("The backup could not be written",e);}
            zip.closeEntry();
        }
        zip.finish();zip.flush();
    }

    /** What opens a locked backup: given its lock, the key, or null if they gave up. */
    interface Unlock{byte[] key(byte[] lock) throws Exception;}

    static boolean locked(Path source) {
        byte[] head=new byte[LOCKED.length];
        try(InputStream in=Files.newInputStream(source)){return in.readNBytes(head,0,head.length)==head.length&&Arrays.equals(head,LOCKED);}
        catch(IOException e){return false;}
    }

    static int add(NoteStore store,Path source) throws Exception{return add(store,source,null);}
    static int add(NoteStore store,Path source,Unlock unlock) throws Exception{return add(store,source,unlock,false);}
    /** Replacing is a restore, as on the phone: the pad becomes what the backup was, ids and files included. */
    static int add(NoteStore store,Path source,Unlock unlock,boolean replacing) throws Exception{return add(store,source,unlock,replacing,null);}
    /** With {@code pages}, a restore puts the private file the backup carries in place of this one's; adding leaves it. */
    static int add(NoteStore store,Path source,Unlock unlock,boolean replacing,Slots pages) throws Exception {
        if(Files.size(source)>Attachment.PLENTY+TEXT_LIMIT+(long)Slots.COUNT*Slots.INNER+(2<<20))throw new IOException("That backup is too large");
        File[] staged={null};
        Map<String,Path> files=new LinkedHashMap<>();String text=null;
        Path staging=Files.createTempDirectory(store.landing().toPath(),"backup-");
        Thread[] opening={null};Exception[] failed={null};
        try {
        InputStream raw=new BufferedInputStream(Files.newInputStream(source));
        if(locked(source)) {
            DataInputStream head=new DataInputStream(raw);head.readFully(new byte[LOCKED.length]);
            byte[] lock=new byte[head.readUnsignedShort()];head.readFully(lock);
            byte[] key=unlock==null?null:unlock.key(lock);
            if(key==null){raw.close();throw new IOException("That backup is locked, and was not opened.");}
            PipedInputStream plain=new PipedInputStream(1<<16);PipedOutputStream into=new PipedOutputStream(plain);
            InputStream sealed=raw;
            opening[0]=new Thread(()->{try(into;sealed){Sealed.open(key,sealed,into);}catch(Exception e){failed[0]=e;}},"mininotes-backup-open");
            opening[0].start();raw=plain;
        }
        try(BufferedInputStream in=new BufferedInputStream(raw)) {
            in.mark(4);boolean zip=in.read()=='P'&&in.read()=='K';in.reset();
            if(!zip)text=new String(bounded(in,TEXT_LIMIT),StandardCharsets.UTF_8);
            else try(ZipInputStream archive=new ZipInputStream(in)) {
                Set<String> entries=new HashSet<>();long total=0;ZipEntry entry;
                while((entry=archive.getNextEntry())!=null) {
                    if(!entries.add(entry.getName()))throw new IOException("Duplicate backup entry");
                    if(entry.getName().equals(TEXT))text=new String(bounded(archive,TEXT_LIMIT),StandardCharsets.UTF_8);
                    // Laid down beside the file now, put in its place only once the notes are in.
                    else if(entry.getName().equals(PAGES)){if(pages!=null&&replacing)staged[0]=pages.stage(archive);else archive.transferTo(OutputStream.nullOutputStream());}
                    else {
                        String id=Attachment.idOf(entry.getName());
                        if(id==null)throw new IOException("Unexpected backup entry");
                        Path pending=staging.resolve(id);files.put(id,pending);
                        try(OutputStream out=Files.newOutputStream(pending)){total+=copyBounded(archive,out,Attachment.LIMIT);}
                        // A restore takes the place of what is here, so only its own files have to fit.
                        if(total+(replacing?0:store.weight())>Attachment.PLENTY)throw new IOException("Not enough attachment space");
                    }
                }
                // Read to the very end: a locked backup's last piece carries the check that it is whole.
                in.transferTo(OutputStream.nullOutputStream());
            }
        }
        if(opening[0]!=null){opening[0].join();if(failed[0]!=null)throw new IOException(failed[0] instanceof Vault.Refused?"That backup could not be opened: "+failed[0].getMessage():"That backup could not be opened.",failed[0]);}
        if(text==null)throw new IOException("Choose the backup Mininotes made: that file is not a Mininotes backup");
        // Validate before writing any staged attachment. The store owns ID remapping.
        new org.json.JSONObject(text).getJSONArray("notes");
        try {
            for(var entry:files.entrySet())Files.move(entry.getValue(),store.landingFor(entry.getKey()).toPath(),StandardCopyOption.REPLACE_EXISTING);
            int count=store.importBackup(text,replacing);
            if(staged[0]!=null){pages.adopt(staged[0]);staged[0]=null;}
            return count;
        } finally {for(String id:files.keySet())Files.deleteIfExists(store.landingFor(id).toPath());}
        } finally {for(Path path:files.values())Files.deleteIfExists(path);Files.deleteIfExists(staging);if(staged[0]!=null)staged[0].delete();}
    }
    private static byte[] bounded(InputStream in,long limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();copyBounded(in,out,limit);
        return out.toByteArray();
    }
    private static long copyBounded(InputStream in,OutputStream out,long limit) throws IOException {
        byte[] buffer=new byte[8192];int count;long total=0;
        while((count=in.read(buffer))!=-1) {total+=count;if(total>limit)throw new IOException("Backup entry is too large");out.write(buffer,0,count);}
        return total;
    }
}
