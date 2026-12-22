// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The mark a folder kept in step wears in Windows Explorer (the owner, 2026-12-22; docs/FILES.md, decision 380): the
 * folder's own icon, a folder with Mininotes' arrows, and a tip under the pointer, through the folder's desktop.ini.
 *
 * <p>Explorer reads a folder's desktop.ini only when the folder is read-only or system, so the folder takes the read-only
 * flag (on a folder it stops nothing being written in it). A desktop.ini somebody else wrote is never touched: the folder
 * then stays as it is. Taking the mark away deletes only the desktop.ini Mininotes wrote, and clears read-only only where
 * Mininotes set it, which the file itself remembers.
 *
 * <p>The PC's alone: FolderMirror leaves desktop.ini out of what it takes in and writes, so the mark never travels.
 */
final class DesktopFolderMark {
    private DesktopFolderMark(){}

    static final String INI="desktop.ini";
    /** The section that says the file is Mininotes', and holds what it changed. */
    static final String OURS="[Mininotes]";
    private static final String SET_READ_ONLY="SetReadOnly";

    // ---- one folder -------------------------------------------------------------------------------------------------

    /** What marking a folder did. */
    enum Marked { MARKED, ALREADY, FOREIGN, NOT_A_FOLDER }

    /**
     * The mark put on one folder: its desktop.ini written (UTF-16 with its BOM, what Explorer reads whatever the language),
     * hidden and system, and the folder read-only. Written again only where its words changed (another language, the icon moved).
     */
    static Marked mark(Path folder,Path icon,String tip) throws IOException {
        if(!Files.isDirectory(folder))return Marked.NOT_A_FOLDER;
        Path ini=folder.resolve(INI);
        boolean setReadOnly;
        if(Files.exists(ini,LinkOption.NOFOLLOW_LINKS)) {
            String was=read(ini);
            if(!ours(was))return Marked.FOREIGN;
            setReadOnly="1".equals(value(was,SET_READ_ONLY));
            if(was.equals(text(icon,tip,setReadOnly))){shown(folder,ini);return Marked.ALREADY;}
        } else setReadOnly=!readOnly(folder);
        DosFileAttributeView file=dos(ini);
        // A hidden or system file cannot be written over as it is: plain for the moment it is rewritten.
        if(file!=null&&Files.exists(ini,LinkOption.NOFOLLOW_LINKS)){file.setHidden(false);file.setSystem(false);file.setReadOnly(false);}
        Files.write(ini,bytes(text(icon,tip,setReadOnly)));
        shown(folder,ini);
        refresh(folder);
        return Marked.MARKED;
    }

    /** The mark taken away: Mininotes' own desktop.ini deleted, read-only cleared where Mininotes set it. False where none was its. */
    static boolean unmark(Path folder) throws IOException {
        Path ini=folder.resolve(INI);
        if(!Files.exists(ini,LinkOption.NOFOLLOW_LINKS))return false;
        String was=read(ini);
        if(!ours(was))return false;
        DosFileAttributeView file=dos(ini);
        if(file!=null){file.setHidden(false);file.setSystem(false);file.setReadOnly(false);}
        Files.delete(ini);
        DosFileAttributeView dir=dos(folder);
        if(dir!=null&&"1".equals(value(was,SET_READ_ONLY)))dir.setReadOnly(false);
        refresh(folder);
        return true;
    }

    /** Whether a folder wears Mininotes' mark. */
    static boolean marked(Path folder) {
        Path ini=folder.resolve(INI);
        try{return Files.exists(ini,LinkOption.NOFOLLOW_LINKS)&&ours(read(ini));}catch(IOException unreadable){return false;}
    }

    static String text(Path icon,String tip,boolean setReadOnly) {
        // CRLF, as Windows' own ini files are; the comment says to anybody who opens it whose it is.
        return "; Mininotes keeps this folder in step, and wrote this file to mark it. It takes it away when it no longer does.\r\n"
            +"[.ShellClassInfo]\r\n"
            +"IconResource="+icon.toAbsolutePath()+",0\r\n"
            +"InfoTip="+tip.replace("\r"," ").replace("\n"," ")+"\r\n"
            +OURS+"\r\n"
            +SET_READ_ONLY+"="+(setReadOnly?"1":"0")+"\r\n";
    }
    static byte[] bytes(String text) {
        byte[] body=text.getBytes(StandardCharsets.UTF_16LE),all=new byte[body.length+2];
        all[0]=(byte)0xFF;all[1]=(byte)0xFE;System.arraycopy(body,0,all,2,body.length);
        return all;
    }
    /** A desktop.ini as written by anybody: UTF-16 with a BOM (Explorer's own), UTF-8, else the plain ANSI most tools write. */
    static String read(Path ini) throws IOException {
        byte[] b=Files.readAllBytes(ini);
        if(b.length>=2&&(b[0]&0xFF)==0xFF&&(b[1]&0xFF)==0xFE)return new String(b,2,b.length-2,StandardCharsets.UTF_16LE);
        if(b.length>=2&&(b[0]&0xFF)==0xFE&&(b[1]&0xFF)==0xFF)return new String(b,2,b.length-2,StandardCharsets.UTF_16BE);
        if(b.length>=3&&(b[0]&0xFF)==0xEF&&(b[1]&0xFF)==0xBB&&(b[2]&0xFF)==0xBF)return new String(b,3,b.length-3,StandardCharsets.UTF_8);
        return new String(b,StandardCharsets.ISO_8859_1);
    }
    static boolean ours(String ini) {
        for(String line:ini.split("\r?\n"))if(line.strip().equalsIgnoreCase(OURS))return true;
        return false;
    }
    /** A key's value in Mininotes' own section; null where it has none. */
    private static String value(String ini,String key) {
        boolean in=false;
        for(String line:ini.split("\r?\n")) {
            String l=line.strip();
            if(l.startsWith("["))in=l.equalsIgnoreCase(OURS);
            else if(in&&l.regionMatches(true,0,key+"=",0,key.length()+1))return l.substring(key.length()+1).strip();
        }
        return null;
    }

    private static DosFileAttributeView dos(Path p){return Files.getFileAttributeView(p,DosFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);}
    private static boolean readOnly(Path folder) throws IOException {
        DosFileAttributeView v=dos(folder);if(v==null)return false;
        DosFileAttributes a=v.readAttributes();return a.isReadOnly();
    }
    /** The file hidden and system, the folder read-only: what makes Explorer read it. Nothing where the disk has no such flags. */
    private static void shown(Path folder,Path ini) throws IOException {
        DosFileAttributeView file=dos(ini),dir=dos(folder);
        if(file!=null){file.setHidden(true);file.setSystem(true);}
        if(dir!=null&&!dir.readAttributes().isReadOnly())dir.setReadOnly(true);
    }

    // ---- Explorer told ----------------------------------------------------------------------------------------------

    private interface Shell extends StdCallLibrary {
        void SHChangeNotify(int event,int flags,WString first,Pointer second);
    }
    private static Shell shell;private static boolean noShell;
    /** Explorer told the folder changed, so a window open on it shows the mark now and not at its next look. */
    static synchronized void refresh(Path folder) {
        if(noShell||!System.getProperty("os.name","").startsWith("Windows"))return;
        try {
            if(shell==null)shell=Native.load("shell32",Shell.class);
            // SHCNE_UPDATEITEM: the folder as an item of its parent, whose icon is the one that changed; then SHCNE_UPDATEDIR
            // on the parent, whose window draws it. SHCNF_PATHW with SHCNF_FLUSHNOWAIT: handed over now, never waited on. The
            // item alone, unflushed, left an open Explorer window with the plain folder (the owner, 2026-12-22, 0.4.072).
            Path whole=folder.toAbsolutePath();
            shell.SHChangeNotify(0x00002000,0x3005,new WString(whole.toString()),null);
            if(whole.getParent()!=null)shell.SHChangeNotify(0x00001000,0x3005,new WString(whole.getParent().toString()),null);
        } catch(Throwable none){noShell=true;}
    }

    // ---- the icon ---------------------------------------------------------------------------------------------------

    private static final Color GREEN=new Color(0x285646),PAPER=new Color(0xF5F0E4);

    /** Lucide's folder-sync in Mininotes' green on a folder of its paper, the app icon's two colours, at one size. */
    static BufferedImage image(int size) {
        BufferedImage image=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
            java.awt.geom.Path2D.Float folder=DesktopIcons.shape("folder",size);
            if(folder!=null){g.setColor(PAPER);g.fill(folder);}
            DesktopIcons.draw(g,"folder-sync",0,0,size,GREEN);
        } finally {g.dispose();}
        return image;
    }

    /**
     * Where the icon is: %LOCALAPPDATA%\Mininotes\folder.ico, a place that stays when Mininotes is updated, so every
     * desktop.ini keeps pointing at it; drawn there when it is missing. Null where it cannot be had: nothing is marked then.
     */
    static Path icon() {
        String local=System.getenv("LOCALAPPDATA");
        if(local==null)return null;
        Path ico=Path.of(local,"Mininotes","folder.ico");
        try{iconAt(ico);return ico;}catch(IOException|RuntimeException none){return null;}
    }
    static void iconAt(Path ico) throws IOException {
        if(Files.isRegularFile(ico)&&Files.size(ico)>0)return;
        Files.createDirectories(ico.getParent());
        org.mininotes.desktop.platform.AtomicFile.write(ico,DesktopIcon.ico(DesktopFolderMark::image));
    }

    // ---- every folder kept on disk ----------------------------------------------------------------------------------

    /** Folders marked, or found with somebody else's desktop.ini, since Mininotes started: not looked at again at each pass. */
    private static final Set<Path> seen=ConcurrentHashMap.newKeySet();

    /**
     * Every folder kept on disk, its folders in it included, wearing the mark: called after a folder is kept or taken in,
     * and after each look, which is when a folder made in Mininotes or in Explorer has become one. Never fails a look.
     */
    static void keep(DesktopOnDisk onDisk){keep(onDisk,DesktopFolderMark::icon);}
    /** The same, the icon where the tests put it. */
    static void keep(DesktopOnDisk onDisk,java.util.function.Supplier<Path> icons) {
        List<Path> folders=new ArrayList<>();
        for(DesktopOnDisk.Link l:onDisk.links())if(l.folder()&&!l.isLost()&&!seen.contains(l.path()))folders.add(l.path());
        if(folders.isEmpty())return;
        Path icon=icons.get();
        if(icon==null)return;
        String tip=Say.t("Kept in step by Mininotes");
        for(Path f:folders) {
            try{if(mark(f,icon,tip)!=Marked.NOT_A_FOLDER)seen.add(f);}
            catch(IOException|RuntimeException e){org.mininotes.desktop.platform.util.Log.i("Mininotes/OnDisk","Folder mark not written: "+e);}
        }
    }

    /**
     * A folder of a folder kept in step taken away, its things each put in the bin in Mininotes (decision 380a): only where
     * nothing is left in it but Mininotes' own mark, which goes first, with the read-only flag it set. False where anything
     * else is in it (somebody else's desktop.ini included): the folder stays as it is.
     */
    static boolean removeFolder(Path folder) throws IOException {
        try(java.nio.file.DirectoryStream<Path> in=Files.newDirectoryStream(folder)) {
            for(Path p:in)if(!p.getFileName().toString().equalsIgnoreCase(INI)||!ours(read(p)))return false;
        }
        unmark(folder);
        seen.remove(folder);
        Files.delete(folder);
        return true;
    }

    /** The mark taken off a folder no longer kept on disk, and off each of its folders: before Mininotes forgets where they are. */
    static void drop(DesktopOnDisk onDisk,String id) {
        for(DesktopOnDisk.Link l:onDisk.links()) {
            if(!l.folder()||!(l.id().equals(id)||l.under().equals(id)))continue;
            seen.remove(l.path());
            try{unmark(l.path());}
            catch(IOException|RuntimeException e){org.mininotes.desktop.platform.util.Log.i("Mininotes/OnDisk","Folder mark not taken away: "+e);}
        }
    }
}
