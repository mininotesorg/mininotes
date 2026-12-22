// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.content.ContentResolver;
import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * This phone's storage as FolderMirror sees it, through Android's Storage Access Framework (a folder picked once, its
 * permission kept): listed with one query per folder (id, name, kind, size, time), read and written through
 * DocumentsContract, never by path. A place is a tree and a document id of Android's own storage (see PhonePlaces).
 *
 * <p>Never half written: Android has no way to replace a file whole. The new bytes are written to a hidden file beside
 * it and synced to the card; the old file is renamed to another hidden name; the new one takes the name; only then the
 * old one is deleted. Cut short at any step (the phone switched off), the next listing of the folder finds the old one
 * still under its hidden name and the real name free, and puts it back; the note itself is still in Mininotes, so the
 * look after writes it again.
 */
final class PhoneStorage implements FolderMirror.Access {
    /** A refusal from the phone's storage: said as "That did not finish", never as the address it was about. */
    static final class Unwritten extends FileNotFoundException {
        Unwritten(String why){super(why);}
    }

    private static final String[] COLUMNS={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};
    private static final String OLD=".mininotes-old";
    /** How long one listing answers for its folder: a look asks each folder once, not each file in it (decision 379). */
    private static final long FRESH=4000;
    private final Context c;
    private final ContentResolver r;
    private final Map<String,FolderMirror.Entry> seen=new HashMap<>();
    private final Set<String> listed=new HashSet<>();
    private long seenAt;

    PhoneStorage(Context c){this.c=c.getApplicationContext();r=this.c.getContentResolver();}

    /** Case does not count (PhonePlaces.same): a listing answers for Budget.xlsx when budget.xlsx is asked about. */
    private static String key(String where){return PhonePlaces.key(PhonePlaces.id(where));}
    private static Uri doc(String where){return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(PhonePlaces.tree(where)),PhonePlaces.id(where));}
    /** Anything written, moved or deleted: what the listings said no longer holds. */
    private synchronized void forget(){seen.clear();listed.clear();}

    @Override public FolderMirror.Entry stat(String where) {
        synchronized(this) {
            if(System.currentTimeMillis()-seenAt<=FRESH) {
                FolderMirror.Entry e=seen.get(key(where));
                if(e!=null)return new FolderMirror.Entry(where,e.name(),e.folder(),e.size(),e.modified());
                String up=PhonePlaces.parent(where);
                if(up!=null&&listed.contains(key(up)))return null;
            } else{seen.clear();listed.clear();}
        }
        return query(where);
    }
    private FolderMirror.Entry query(String where) {
        if(!PhonePlaces.pathLike(where))return null;
        try(Cursor q=r.query(doc(where),COLUMNS,null,null,null)) {
            return q==null||!q.moveToFirst()?null:entry(where,q);
        } catch(RuntimeException none){return null;}
    }
    private static FolderMirror.Entry entry(String where,Cursor q) {
        String name=q.getString(1);
        boolean folder=Document.MIME_TYPE_DIR.equals(q.getString(2));
        long size=q.isNull(3)?0:q.getLong(3),at=q.isNull(4)?0:q.getLong(4);
        return new FolderMirror.Entry(where,name==null?PhonePlaces.name(where):name,folder,size,at);
    }

    @Override public List<FolderMirror.Entry> list(String folder) throws IOException {
        List<FolderMirror.Entry> out=children(folder);
        // A write cut short left the old file under its hidden name and the real one free: put back before anything is decided.
        Set<String> names=new HashSet<>();for(FolderMirror.Entry e:out)names.add(e.name().toLowerCase(Locale.ROOT));
        boolean back=false;
        for(FolderMirror.Entry e:out) {
            String n=e.name();
            if(e.folder()||!n.startsWith(".")||!n.endsWith(OLD))continue;
            String real=n.substring(1,n.length()-OLD.length());
            if(names.contains(real.toLowerCase(Locale.ROOT)))continue;
            try{rename(e.where(),real);back=true;}catch(IOException stays){log("a file cut short in writing could not be put back");}
        }
        if(back)out=children(folder);
        synchronized(this) {
            if(System.currentTimeMillis()-seenAt>FRESH){seen.clear();listed.clear();seenAt=System.currentTimeMillis();}
            for(FolderMirror.Entry e:out)seen.put(key(e.where()),e);
            listed.add(key(folder));
        }
        return out;
    }
    private List<FolderMirror.Entry> children(String folder) throws IOException {
        if(!PhonePlaces.pathLike(folder))throw new Unwritten("not on this phone's storage");
        String tree=PhonePlaces.tree(folder);
        Uri in=DocumentsContract.buildChildDocumentsUriUsingTree(Uri.parse(tree),PhonePlaces.id(folder));
        List<FolderMirror.Entry> out=new ArrayList<>();
        try(Cursor q=r.query(in,COLUMNS,null,null,null)) {
            if(q==null)throw new Unwritten("not listed");
            while(q.moveToNext())out.add(entry(PhonePlaces.where(tree,q.getString(0)),q));
        } catch(RuntimeException refused){throw new Unwritten("not listed");}
        return out;
    }

    @Override public byte[] read(String where) throws IOException {
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        try(InputStream in=open(where)){byte[] piece=new byte[65536];int n;while((n=in.read(piece))!=-1)all.write(piece,0,n);}
        return all.toByteArray();
    }
    @Override public InputStream open(String where) throws IOException {
        try {
            InputStream in=r.openInputStream(doc(where));
            if(in==null)throw new Unwritten("nothing to read");
            return in;
        } catch(SecurityException|IllegalArgumentException|UnsupportedOperationException refused){throw new Unwritten("not read");}
    }

    @Override public void write(String where,byte[] bytes) throws IOException {
        String name=PhonePlaces.name(where),dir=PhonePlaces.parent(where);
        if(name==null||dir==null)throw new Unwritten("no name");
        FolderMirror.Entry in=stat(dir);
        if(in==null)makeFolder(dir);
        else if(!in.folder())throw new Unwritten("not a folder");
        forget();
        String fresh=PhonePlaces.child(dir,PhonePlaces.newName(name)),old=PhonePlaces.child(dir,PhonePlaces.oldName(name));
        if(query(fresh)!=null)remove(fresh);
        Uri made=create(dir,PhonePlaces.newName(name),"application/octet-stream");
        try {
            try(ParcelFileDescriptor fd=r.openFileDescriptor(made,"w")) {
                if(fd==null)throw new Unwritten("not opened");
                FileOutputStream out=new FileOutputStream(fd.getFileDescriptor());
                out.write(bytes);out.flush();
                // On the card before the old one is let go; a provider that cannot say so is taken at its word.
                try{fd.getFileDescriptor().sync();}catch(java.io.SyncFailedException cannot){/* written all the same */}
            }
            FolderMirror.Entry check=query(fresh);
            if(check==null||check.size()!=bytes.length)throw new Unwritten("not all written");
            FolderMirror.Entry there=query(where);
            if(there!=null&&there.folder())throw new Unwritten("a folder is there");
            // Only the file of exactly this name is ever replaced: Android finds budget.xlsx when Budget.xlsx is asked for, and
            // that one is another file, never moved aside and deleted as this one's old version.
            if(there!=null&&!name.equals(there.name()))throw new Unwritten("another file has that name");
            if(there!=null) {
                // An old one left from a write cut short while the real one is there: the real one is newer. Only Mininotes'
                // own hidden name, exactly, is ever removed.
                FolderMirror.Entry left=query(old);
                if(left!=null&&!PhonePlaces.oldName(name).equals(left.name()))throw new Unwritten("another file has that name");
                if(left!=null)remove(old);
                rename(where,PhonePlaces.oldName(name));
            }
            try{rename(fresh,name);}
            catch(IOException failed) {
                if(there!=null)try{rename(old,name);}catch(IOException stays){/* the next listing puts it back */}
                throw failed;
            }
            if(there!=null)try{remove(old);}catch(IOException stays){/* hidden; removed at the next write */}
        } catch(IOException|RuntimeException failed) {
            try{if(query(fresh)!=null)remove(fresh);}catch(IOException|RuntimeException stays){/* hidden, never taken in */}
            forget();
            if(failed instanceof Unwritten refused)throw refused;
            throw new Unwritten("not written");
        }
        forget();
    }

    /** A document made, under exactly the name asked: Android adds " (1)" where a name is taken, which is not that. */
    private Uri create(String dir,String name,String mime) throws IOException {
        Uri made;
        try{made=DocumentsContract.createDocument(r,doc(dir),mime,name);}
        catch(RuntimeException refused){throw new Unwritten("not made");}
        forget();
        if(made==null)throw new Unwritten("not made");
        String got=DocumentsContract.getDocumentId(made);
        if(!PhonePlaces.same(PhonePlaces.where(PhonePlaces.tree(dir),got),PhonePlaces.child(dir,name))) {
            // Just made, empty, ours: let go.
            try{DocumentsContract.deleteDocument(r,made);}catch(IOException|RuntimeException stays){/* empty and ours */}
            throw new Unwritten("made under another name");
        }
        return made;
    }

    /** Renamed where it is, under exactly that name, or put back and refused. */
    private void rename(String where,String to) throws IOException {
        String want=PhonePlaces.child(PhonePlaces.parent(where),to);
        Uri now;
        try{now=DocumentsContract.renameDocument(r,doc(where),to);}
        catch(RuntimeException refused){forget();throw new Unwritten("not renamed");}
        forget();
        if(now==null){if(query(want)==null)throw new Unwritten("not renamed");return;}
        String got=DocumentsContract.getDocumentId(now);
        if(!PhonePlaces.same(PhonePlaces.where(PhonePlaces.tree(where),got),want)) {
            // Android gave it another name, as it does where one is taken or a letter is refused: put back as it was.
            try{DocumentsContract.renameDocument(r,now,PhonePlaces.name(where));}catch(IOException|RuntimeException stays){/* said by the next look */}
            forget();
            throw new Unwritten("renamed otherwise");
        }
    }

    private void remove(String where) throws IOException {
        boolean gone;
        try{gone=DocumentsContract.deleteDocument(r,doc(where));}
        catch(RuntimeException refused){gone=false;}
        forget();
        if(!gone)throw new Unwritten("not deleted");
    }

    @Override public void makeFolder(String where) throws IOException {
        FolderMirror.Entry e=stat(where);
        if(e!=null){if(e.folder())return;throw new Unwritten("a file is there");}
        String up=PhonePlaces.parent(where),name=PhonePlaces.name(where);
        if(up==null||name==null)throw new Unwritten("no folder");
        makeFolder(up);
        create(up,name,Document.MIME_TYPE_DIR);
    }

    @Override public void move(String from,String to) throws IOException {
        if(stat(to)!=null)throw new Unwritten("something is there already");
        String fromDir=PhonePlaces.parent(from),toDir=PhonePlaces.parent(to);
        if(fromDir==null||toDir==null)throw new Unwritten("no folder");
        if(PhonePlaces.same(fromDir,toDir)){rename(from,PhonePlaces.name(to));return;}
        FolderMirror.Entry what=stat(from);
        if(what==null)throw new Unwritten("not there");
        makeFolder(toDir);
        Uri moved;
        try{moved=DocumentsContract.moveDocument(r,doc(from),doc(fromDir),doc(toDir));}
        catch(RuntimeException|FileNotFoundException cannot){moved=null;}
        forget();
        if(moved!=null) {
            String at=PhonePlaces.where(PhonePlaces.tree(to),DocumentsContract.getDocumentId(moved));
            if(!PhonePlaces.same(at,to))rename(at,PhonePlaces.name(to));
            return;
        }
        // A provider that cannot move: a file copied, checked to be the same bytes, and only then the old one deleted.
        if(what.folder())throw new Unwritten("a folder cannot be moved here");
        byte[] bytes=read(from);
        write(to,bytes);
        if(!Arrays.equals(read(to),bytes))throw new Unwritten("not the same");
        remove(from);
    }

    @Override public String kind(String where) {
        String mime=null;
        try(Cursor q=r.query(doc(where),new String[]{Document.COLUMN_MIME_TYPE},null,null,null)){if(q!=null&&q.moveToFirst())mime=q.getString(0);}
        catch(RuntimeException unknown){/* below */}
        if(Document.MIME_TYPE_DIR.equals(mime))return null;
        if(mime==null||mime.equals("application/octet-stream")){String n=PhonePlaces.name(where);String guessed=n==null?null:java.net.URLConnection.guessContentTypeFromName(n);if(guessed!=null)return guessed;}
        return mime;
    }
    @Override public String child(String folder,String name){return PhonePlaces.child(folder,name);}
    @Override public String parent(String where){return PhonePlaces.parent(where);}
    @Override public String name(String where){return PhonePlaces.name(where);}
    @Override public boolean same(String a,String b){return PhonePlaces.same(a,b);}
    @Override public boolean within(String where,String folder){return PhonePlaces.within(where,folder);}
    @Override public String moved(String where,String was,String now){return PhonePlaces.moved(where,was,now);}
    @Override public int order(String a,String b){return PhonePlaces.order(a,b);}
    @Override public void delete(String where) throws IOException{remove(where);}
    /** Only an empty folder: Android deletes a folder with all in it, so what is in it is listed first (decision 380a). */
    @Override public boolean removeFolder(String where) throws IOException {
        if(!children(where).isEmpty())return false;
        remove(where);
        return true;
    }
    /** Where a folder is, as the phone's owner reads it: Documents › Mininotes › Projects, its card or drive named. */
    @Override public String line(String where){return PhonePlaces.pathLine(PhonePlaces.id(where),drive(where));}

    /** Away, not lost: the permission for its folder taken back, or its SD card or USB drive taken out. */
    @Override public boolean away(String where) {
        String tree=PhonePlaces.tree(where);boolean held=false;
        try{for(UriPermission p:r.getPersistedUriPermissions())if(p.getUri().toString().equals(tree)&&p.isWritePermission())held=true;}
        catch(RuntimeException unknown){held=true;}
        if(!held)return true;
        String volume=PhonePlaces.volume(PhonePlaces.id(where));
        return !PhonePlaces.PRIMARY.equals(volume)&&mounted(volume)==null;
    }
    private StorageVolume mounted(String uuid) {
        StorageManager storage=c.getSystemService(StorageManager.class);
        if(storage==null)return null;
        for(StorageVolume v:storage.getStorageVolumes())
            if(uuid.equalsIgnoreCase(String.valueOf(v.getUuid()))&&android.os.Environment.MEDIA_MOUNTED.equals(v.getState()))return v;
        return null;
    }
    /** The drive as the phone names it: the card's own name where it is in; "" for the phone's own storage. */
    @Override public String drive(String where) {
        String volume=PhonePlaces.volume(PhonePlaces.id(where));
        if(volume.isEmpty()||PhonePlaces.PRIMARY.equals(volume))return "";
        StorageVolume v=mounted(volume);
        String named=v==null?null:v.getDescription(c);
        return named==null||named.isEmpty()?Say.t("an SD card or USB drive"):named;
    }
    @Override public void log(String line){android.util.Log.i("Mininotes/Mirror",line);}
}
