// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A folder kept outside on several of the owner's devices, between those devices (decisions 379, 380): what one device keeps
 * outside and where, so the others can say "Also on Pixel 7: Documents › Mininotes › Projects"; and what was put in the bin,
 * or put back, inside such a folder, so a deletion reaches the other mirrors (the owner, 2026-12-22, answer a: "deleted on
 * one side, deleted in the mirrors", each device keeping it in its bin). A note's or a folder's bin was each device's own
 * until now; a file's already travels with its folder's list (decision 206), so files are not on this card.
 *
 * <p>Sealed as every card is, only for a device marked as yours at both ends whose build has said it reads one
 * ({@link Receipt#MIRRORS}): a build from before would take these bytes for a note. Holds no Android types: the format and
 * its bounds are unit tested.
 */
final class MirrorCard {
    /** The format, and the first four bytes: no other card's. */
    static final byte[] MAGIC={'M','N','O','1'};
    /** One byte after the magic, so a later build can say more without being read as this one. */
    static final int FORMAT=1;
    /** More than anybody keeps, and bounds a stranger's count cannot pass. */
    static final int FOLDERS_MOST=500, BINS_MOST=2000, LINE_MOST=1000, KIND_MOST=20;
    static final int CARD_MOST=Envelope.MAX_TEXT;
    /** The kinds a bin row can be: a note, a folder, a file. */
    static final String NOTE="note",FOLDER="folder",FILE="file";

    /** A folder kept outside on the sending device: its id there, and where it is, said as its owner reads it. */
    record Kept(String id,String line) {}
    /** Put in the bin there (binned) or put back (not), and when that was decided there: a newer word wins. */
    record Bin(String kind,String id,boolean binned,long at) {}
    /** The whole card: what the sender keeps outside now, and the bin's words of its folders. */
    record Card(List<Kept> kept,List<Bin> bins) {}

    private MirrorCard(){}

    /** Whether a card goes to a device: mine here, reading these, and counting this one as its owner's too. */
    static boolean goesTo(boolean mineHere,boolean reads,boolean mineThere){return mineHere&&reads&&mineThere;}

    static byte[] wrap(Card card) {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.write(MAGIC);out.writeByte(FORMAT);
            int folders=Math.min(card.kept().size(),FOLDERS_MOST);
            out.writeInt(folders);
            for(int at=0;at<folders;at++){Kept k=card.kept().get(at);Parcel.put(out,k.id(),Parcel.ID_MOST);Parcel.put(out,clip(k.line()),LINE_MOST);}
            // The newest first, so where a card would be too big the oldest words are the ones left off.
            List<Bin> bins=new ArrayList<>(card.bins());bins.sort((a,b)->Long.compare(b.at(),a.at()));
            int many=Math.min(bins.size(),BINS_MOST);
            out.writeInt(many);
            for(int at=0;at<many;at++){Bin b=bins.get(at);Parcel.put(out,b.kind(),KIND_MOST);Parcel.put(out,b.id(),Parcel.ID_MOST);out.writeBoolean(b.binned());out.writeLong(b.at());}
            out.flush();
            return bytes.toByteArray();
        } catch(IOException cannot){throw new IllegalStateException(cannot);}
    }

    static boolean isCard(byte[] said) {
        if(said==null||said.length<MAGIC.length)return false;
        for(int at=0;at<MAGIC.length;at++)if(said[at]!=MAGIC[at])return false;
        return true;
    }

    /** A card read whole, or null where it is not one, is too big, or does not read whole: nothing half taken. */
    static Card open(byte[] said) {
        if(!isCard(said)||said.length>CARD_MOST)return null;
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(said,MAGIC.length,said.length-MAGIC.length))) {
            if(in.readUnsignedByte()!=FORMAT)return null;
            int folders=in.readInt();
            if(folders<0||folders>FOLDERS_MOST)return null;
            List<Kept> kept=new ArrayList<>(folders);
            for(int at=0;at<folders;at++)kept.add(new Kept(Parcel.get(in,Parcel.ID_MOST),Parcel.get(in,LINE_MOST)));
            int many=in.readInt();
            if(many<0||many>BINS_MOST)return null;
            List<Bin> bins=new ArrayList<>(many);
            for(int at=0;at<many;at++) {
                String kind=Parcel.get(in,KIND_MOST),id=Parcel.get(in,Parcel.ID_MOST);boolean binned=in.readBoolean();long when=in.readLong();
                // A kind this build does not know, or a row with no id, is left: never a guess at what to delete.
                if((NOTE.equals(kind)||FOLDER.equals(kind)||FILE.equals(kind))&&!id.isEmpty()&&when>0)bins.add(new Bin(kind,id,binned,when));
            }
            return new Card(kept,bins);
        } catch(IOException|RuntimeException damaged){return null;}
    }

    private static String clip(String line){return line==null?"":line.length()>LINE_MOST/4?line.substring(0,LINE_MOST/4):line;}
}
