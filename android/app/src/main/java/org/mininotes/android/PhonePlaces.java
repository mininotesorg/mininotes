// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The phone's places for what is kept outside Mininotes (decision 379), worked out as text: no Android in it, so it is tested
 * on the PC. A place ("where", FolderMirror's) is the folder picker's tree, the address Android gave and keeps the permission
 * for, then a space, then the document's id: "content://com.android.externalstorage.documents/tree/primary%3ADocuments
 * primary:Documents/Mininotes/Projects". A tree's address is encoded and never holds a space, so the first space parts them.
 *
 * <p>Android's own storage (the phone, an SD card, a USB drive) names its documents by path: the volume, a colon, the path
 * on it. Those ids are taken apart here, so a child, a parent or a name is known without asking the phone, and a place not
 * made yet has its id already. Other providers (a cloud drive) give ids that say nothing; they are refused when picked
 * rather than half kept (see {@link #pathLike}).
 */
final class PhonePlaces {
    private PhonePlaces(){}

    /** The provider of the phone's own storage, whose ids are paths. */
    static final String STORAGE="com.android.externalstorage.documents";
    /** The phone's own storage, as its ids name it; an SD card or a USB drive is named by its own number instead. */
    static final String PRIMARY="primary";
    /** Where the picker starts and where a folder kept on this phone goes by default (decision 380d). */
    static final String DOCUMENTS=PRIMARY+":Documents",HOME_FOLDER=DOCUMENTS+"/Mininotes";
    /** What a row on the screen puts between the folders of a path, as the PC's breadcrumbs. */
    static final String BETWEEN=" \u203a ";

    static String where(String tree,String id){return tree+" "+id;}
    static String tree(String where){int s=where==null?-1:where.indexOf(' ');return s<0?(where==null?"":where):where.substring(0,s);}
    static String id(String where){int s=where==null?-1:where.indexOf(' ');return s<0?"":where.substring(s+1);}

    /** The provider a tree's address belongs to: content://AUTHORITY/tree/... */
    static String authority(String tree) {
        if(tree==null||!tree.startsWith("content://"))return "";
        String rest=tree.substring("content://".length());int slash=rest.indexOf('/');
        return slash<0?rest:rest.substring(0,slash);
    }
    /** The id of the folder a tree was picked at, decoded from its address. */
    static String treeRoot(String tree) {
        int at=tree==null?-1:tree.indexOf("/tree/");
        if(at<0)return "";
        String enc=tree.substring(at+"/tree/".length());int slash=enc.indexOf('/');if(slash>=0)enc=enc.substring(0,slash);
        // Android encodes a + as %2B, so a bare + is never a space here.
        try{return URLDecoder.decode(enc.replace("+","%2B"),"UTF-8");}catch(java.io.UnsupportedEncodingException|IllegalArgumentException bad){return "";}
    }

    /** Whether a place's id is a path Mininotes can take apart: the phone's own storage, its SD card or a USB drive. */
    static boolean pathLike(String where){return STORAGE.equals(authority(tree(where)))&&id(where).indexOf(':')>0;}
    static boolean pathLikeTree(String tree){return STORAGE.equals(authority(tree))&&treeRoot(tree).indexOf(':')>0;}

    /** The volume of a path-like id: primary, or the card's number. */
    static String volume(String id){int c=id.indexOf(':');return c<0?"":id.substring(0,c);}
    /** The path of a path-like id on its volume, without a slash at either end; "" for the volume itself. */
    static String path(String id) {
        int c=id.indexOf(':');String p=c<0?id:id.substring(c+1);
        while(p.startsWith("/"))p=p.substring(1);
        while(p.endsWith("/"))p=p.substring(0,p.length()-1);
        return p;
    }

    static String child(String where,String name) {
        String id=id(where),p=path(id);
        return where(tree(where),volume(id)+":"+(p.isEmpty()?name:p+"/"+name));
    }
    /** The folder a place is in, in the same tree (above the tree's own folder it cannot be reached, only named); null at the volume. */
    static String parent(String where) {
        String id=id(where),p=path(id);
        if(p.isEmpty())return null;
        int slash=p.lastIndexOf('/');
        return where(tree(where),volume(id)+":"+(slash<0?"":p.substring(0,slash)));
    }
    /** A place's own name; null for a volume itself, as a drive has none. */
    static String name(String where) {
        String p=path(id(where));
        return p.isEmpty()?null:p.substring(p.lastIndexOf('/')+1);
    }
    /**
     * One place, whichever tree it was reached through: the same provider and the same document. Case does not count, as
     * on Windows: Android's storage finds Budget.xlsx as budget.xlsx, so two names differing only in case are one file.
     */
    static boolean same(String a,String b){return authority(tree(a)).equals(authority(tree(b)))&&key(id(a)).equals(key(id(b)));}
    /** Whether a place is a folder or anywhere inside it. */
    static boolean within(String where,String folder) {
        if(!authority(tree(where)).equals(authority(tree(folder))))return false;
        String w=id(where),f=id(folder);
        if(!volume(w).equalsIgnoreCase(volume(f)))return false;
        String wp=path(w).toLowerCase(Locale.ROOT),fp=path(f).toLowerCase(Locale.ROOT);
        return fp.isEmpty()||wp.equals(fp)||wp.startsWith(fp+"/");
    }
    /** A place inside a folder that moved, where it is now: its own tree kept, which holds the permission. */
    static String moved(String where,String was,String now) {
        if(same(where,was))return where(tree(where),id(now));
        String rest=path(id(where)).substring(path(id(was)).length());
        while(rest.startsWith("/"))rest=rest.substring(1);
        String n=id(now),np=path(n);
        return where(tree(where),volume(n)+":"+(np.isEmpty()?rest:np+"/"+rest));
    }
    /** The order names are taken in: by volume and path, so two looks take them the same way. */
    static int order(String a,String b){return key(id(a)).compareTo(key(id(b)));}
    /** A place as compared: case does not count (see {@link #same}). */
    static String key(String id){return (volume(id)+":"+path(id)).toLowerCase(Locale.ROOT);}

    /** The folders of a place's path, top first: Documents, Mininotes, Projects. */
    static List<String> folders(String id) {
        List<String> out=new ArrayList<>();
        for(String one:path(id).split("/"))if(!one.isEmpty())out.add(one);
        return out;
    }
    /**
     * The line that says where a thing lives on this phone: "Documents › Mininotes › Projects"; on an SD card or a USB drive,
     * that drive's name first, as the phone says it.
     */
    static String pathLine(String id,String drive) {
        List<String> parts=folders(id);
        if(!PRIMARY.equals(volume(id))&&drive!=null&&!drive.isEmpty())parts.add(0,drive);
        return String.join(BETWEEN,parts);
    }

    /** Whether a picked folder is Documents itself: what is kept there goes into Documents/Mininotes (decision 380d). */
    static boolean documentsItself(String tree){return pathLikeTree(tree)&&key(treeRoot(tree)).equals(key(DOCUMENTS));}

    /**
     * A file is never written half (HANDSHAKE: never lose writing): the new bytes go to a hidden file beside it first, the
     * old one is moved aside to another, the new one takes the name, and only then the old one goes. These are their names;
     * a dot first, so nothing takes them in, and a word that is Mininotes' own, so nothing else is taken for one.
     */
    static String newName(String name){return "."+name+".mininotes-new";}
    static String oldName(String name){return "."+name+".mininotes-old";}
}
