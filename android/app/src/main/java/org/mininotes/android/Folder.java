// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Map;

/**
 * A collection opened on Home: a rounded card over the dimmed grid, as a folder opens on a phone's desktop
 * (docs/HOME.md, step 2). Its name at the top - tapped, it becomes the field it already looks like - its mark and its ⋮,
 * then its grid, and its own + at the foot. A collection inside it opens in the same card, with ‹ and the name of the
 * one it is in to go back up (decision 21): phones do not nest folders, and a stack of cards would hide the grid they
 * belong to. Back goes up a level and then closes it; a tap on the dimmed grid closes it at once.
 *
 * <p>Where it is, is the trail MainActivity has always kept - Home, then every collection down to this one - so the way
 * back from a note, a restart and a moved thing all reopen it where it was. The Favourites collection opens the same
 * way, listing the favourites the dock has no room for; it is a place, not a collection, and is never renamed. So do the
 * archive and the bin, while they are on Home (decision 41): what waits in them, a tap on each asking where it goes from
 * there, and on the bin's ⋮, Empty the bin.
 */
final class Folder {
    private final MainActivity a;
    private final HomeScreen home;
    /** The dim over Home's grid while the card is up, the card on it, and the card's parts. */
    private FrameLayout scrim;
    View card;
    LinearLayout head;
    ScrollView scroll;
    GridLayout grid;
    /**
     * A folder shown as an album (decision 217): its pictures as squares over its grid, which holds what else it has, under
     * a heading, all in one scroll. Gone for every other folder.
     */
    GridLayout album;
    private TextView others;
    /** The pictures the album shows now, in its order: what a square tapped browses through. */
    List<PhoneAlbum.Picture> pictures=java.util.Collections.emptyList();
    /** The card's grid as it was last drawn: each icon in its cell, and the empty cells between (decision 39). */
    HomeScreen.Laid laid;
    /** The card's own +, which the places do not have: nothing is made among the favourites, in the archive or in the bin. */
    private View plus;
    /** Which the card shows - a collection's id, or the favourites' - so a card that moves on starts at its top. */
    private String shown="";
    private final Map<String,Integer> positions=new java.util.HashMap<>();
    private void holdPosition(){if(isOpen()&&scroll!=null)positions.put(last().id,scroll.getScrollY());}
    /** The collection the card shows, as the thing its menu and its mark are about, as last read; null among the favourites. */
    private NoteStore.Branch thing;
    /** The collection it is in, as last read: what "up a level" means, and what ‹ says. */
    private String parent=Things.HOME,parentName="Home";

    Folder(MainActivity a,HomeScreen home){this.a=a;this.home=home;}

    boolean isOpen(){return scrim!=null&&scrim.getParent()!=null&&scrim.getParent()==home.desk;}

    private MainActivity.Step last(){return a.trail.get(a.trail.size()-1);}

    /** Whether the card is the Favourites collection's, where things are only listed and never kept. */
    boolean amongFavourites(){return a.trail.size()>1&&last().kind==NoteStore.Branch.Kind.FAVOURITES;}

    /** Whether the card is one of Home's places - the favourites, the archive, the bin - where things are only listed. */
    boolean listing(){return a.trail.size()>1&&Grid.place(last().kind);}

    /** A listing whose entries open elsewhere, while Back remembers this visit. */
    /** Whether the card open is Recent's. */
    boolean inRecent(){return a.trail.size()>1&&last().kind==NoteStore.Branch.Kind.RECENT;}
    boolean lists(){return a.trail.size()>1&&(last().kind==NoteStore.Branch.Kind.TEMP||last().kind==NoteStore.Branch.Kind.RECENT||last().kind==NoteStore.Branch.Kind.SHARED);}

    /** Whether the card is the bin's, where things wait to be put back or deleted for good. */
    boolean inBin(){return a.trail.size()>1&&last().kind==NoteStore.Branch.Kind.BIN;}
    /** Whether the card open is Temp's. */
    boolean inTemp(){return a.trail.size()>1&&last().kind==NoteStore.Branch.Kind.TEMP;}

    /** The collection the card shows. */
    String id(){return a.trail.size()>1?last().id:Things.HOME;}

    /**
     * What the card shows, as the thing its room's menu is about: the collection as last read, or the place - the
     * favourites, the archive, the bin. Null before the card has been read.
     */
    NoteStore.Branch room() {
        if(a.trail.size()<2)return null;
        MainActivity.Step end=last();
        if(Grid.place(end.kind))return new NoteStore.Branch(end.kind,end.id,Sharing.EVERYTHING,end.name,"",0,0,true);
        return thing;
    }

    /** The collection this one is in, or Home: where a thing dragged out onto the dimmed grid goes. */
    String parentId(){return parent;}
    String parentName(){return parentName;}

    // ---- opening and closing ----------------------------------------------------------------------------------------

    /** A collection on Home's grid, tapped: its card. */
    void open(NoteStore.Branch collection) {
        positions.clear();
        a.trail.clear();a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.LIBRARY,Sharing.EVERYTHING,"Home"));
        a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.COLLECTION,collection.id,collection.name));
        show();
    }

    /** The Favourites collection, tapped: the favourites the dock has no room for. */
    void openFavourites() {
        positions.clear();
        a.trail.clear();a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.LIBRARY,Sharing.EVERYTHING,"Home"));
        a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.FAVOURITES,NoteStore.FAVOURITES,"Favourites"));
        show();
    }

    /** The archive or the bin, tapped on Home: what waits in it. */
    void openPlace(NoteStore.Branch place) {
        positions.clear();
        a.trail.clear();a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.LIBRARY,Sharing.EVERYTHING,"Home"));
        a.trail.add(new MainActivity.Step(place.kind,place.id,place.name));
        show();
    }

    /** A collection inside the card, tapped: the same card, one level in. */
    void into(NoteStore.Branch collection) {
        holdPosition();
        a.trail.add(new MainActivity.Step(NoteStore.Branch.Kind.COLLECTION,collection.id,collection.name));
        show();
    }

    /** ‹, or back: one level up, in the same card, or the card closed where there is no level above it but Home. */
    void up() {
        if(a.trail.size()>2){holdPosition();a.trail.remove(a.trail.size()-1);show();}
        else close();
    }

    /** Put away, and Home under it is what is on the screen again. */
    void close() {
        positions.clear();
        if(scrim!=null&&scrim.getParent()!=null)((ViewGroup)scrim.getParent()).removeView(scrim);
        if(home.homePlus!=null)home.homePlus.setVisibility(View.VISIBLE);
        if(a.viewer!=null)a.viewer.close();
        scrim=null;card=null;head=null;scroll=null;grid=null;album=null;others=null;pictures=java.util.Collections.emptyList();laid=null;plus=null;shown="";thing=null;aside=false;waits=null;
        while(a.trail.size()>1)a.trail.remove(a.trail.size()-1);
        home.refresh();
    }

    /**
     * The card for where the trail ends, over Home: made if it is not up, emptied where it shows something new, and
     * read. Its name is put up at once from the trail, so a card is never blank while the notebook is asked.
     */
    void show() {
        if(!home.showing()||a.trail.size()<2)return;
        if(!isOpen())build();
        // Opened under a thing being carried (held on a collection, or on the card's name to go up): taken out of the way
        // no longer, and only the card read, since Home is not drawn again under a carry.
        if(a.dragging!=null)stepAside(false);
        MainActivity.Step now=last();
        // A place's card has a + too, where things can be made in it (decision 87): not Recent, nor Tools.
        plus.setVisibility(listing()&&!MainActivity.takesNew(now.id)?View.GONE:View.VISIBLE);
        boolean fresh=!now.id.equals(shown);
        if(fresh) {
            grid.removeAllViews();laid=null;
            head.removeAllViews();
            head.addView(title(now.name),new LinearLayout.LayoutParams(-1,-2));
            thing=null;
        }
        // A collection's card is one of the things opened, for Recent, when it opens, not each time it is drawn again (it
        // went back to the top of Recent over the note opened from it); the places are not things.
        if(fresh&&now.kind==NoteStore.Branch.Kind.COLLECTION){home.overview.remember(Overview.Kind.COLLECTION,now.id);
            final String opened=now.id;a.background.submit(()->{a.store.touch(NoteStore.Branch.Kind.COLLECTION,opened);return null;},done->{},e->{});}
        // A help request, where this folder is set to send one when it opens (decision 113): once per opening, not each redraw.
        if(fresh&&now.kind==NoteStore.Branch.Kind.COLLECTION)a.helpOnOpened(NoteStore.Branch.Kind.COLLECTION,now.id);
        if(a.dragging!=null)home.refreshCard();else home.refresh();
    }

    /** The name of the collection the card shows, as the trail has it. */
    String name(){return a.trail.size()>1?last().name:"Home";}

    /** How deep the card is: 1 for a collection on Home, more for one inside it. */
    int depth(){return a.trail.size()-1;}

    /** The dimmed grid, the card on it, and in the card its bar, its grid and its +. */
    private void build() {
        shown="";thing=null;
        scrim=new FrameLayout(a);
        scrim.setBackgroundColor(DIM);
        scrim.setContentDescription(Say.t("Close {0}",last().name));
        // A tap on the dimmed grid round the card closes it, as a tap outside every box here does.
        scrim.setOnClickListener(v->close());
        LinearLayout body=a.column();
        body.setClickable(true);
        body.setElevation(a.dp(12));
        body.setPadding(a.dp(6),a.dp(4),a.dp(6),0);
        head=new LinearLayout(a);head.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(head,new LinearLayout.LayoutParams(-1,-2));
        // Under the bar, in Shared with me only: what waits for an answer, above what was shared and accepted (decision 109).
        waits=a.column();waits.setVisibility(View.GONE);
        body.addView(waits,new LinearLayout.LayoutParams(-1,-2));
        FrameLayout inside=new FrameLayout(a);
        scroll=new ScrollView(a);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        grid=new GridLayout(a);grid.setColumnCount(home.columns(width()));
        grid.setPadding(0,a.dp(2),0,a.dp(88));
        LinearLayout holds=a.column();
        album=new GridLayout(a);album.setVisibility(View.GONE);
        others=a.label("Notes and other files",MainActivity.QUIET,a.MUTED);others.setTypeface(others.getTypeface(),android.graphics.Typeface.BOLD);
        others.setPadding(a.dp(6),a.dp(16),a.dp(6),a.dp(4));others.setVisibility(View.GONE);
        holds.addView(album,new LinearLayout.LayoutParams(-1,-2));holds.addView(others,new LinearLayout.LayoutParams(-1,-2));
        holds.addView(grid,new LinearLayout.LayoutParams(-1,-2));
        scroll.addView(holds,new FrameLayout.LayoutParams(-1,-2));
        inside.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        // Files dragged in from another app and let go on the card are kept with this collection (decision 23) - in the empty
        // cell they were let go in - or with the note or collection in it they were let go on, as on Home.
        body.setOnDragListener((v,event)->!listing()&&home.filesOn(v,event,grid,()->laid,this::id));
        // Laid out again once the card is measured, or its names change size, so its rows fill what is seen of it.
        scroll.addOnLayoutChangeListener((v,l,t,r,b,wl,wt,wr,wb)->home.refit(scroll,laid,this::relay));
        plus=home.plus(this::id);
        inside.addView(plus,home.plusPlace());
        body.addView(inside,new LinearLayout.LayoutParams(-1,0,1));
        // Not the whole of Home (the owner, 2026-10-03: "the group should not be shown full screen so that we have space to
        // move the notes"): a box in the middle, as a phone's own folder is, with Home round it to carry things out onto.
        FrameLayout.LayoutParams place=new FrameLayout.LayoutParams(-1,cardHeight(),Gravity.CENTER);
        place.setMargins(a.dp(CARD_SIDE),0,a.dp(CARD_SIDE),0);
        scrim.addView(body,place);
        // Never taller than the room it has: with the keyboard up, Home is shorter, and the card, centred at the height it
        // opened with, had its top under the bar, so a new folder's name was typed where it could not be seen (the owner,
        // 2026-10-05, on the Graphene). It shrinks to the room, its name at the top in sight, and grows back after.
        final int tall=place.height;
        scrim.addOnLayoutChangeListener((v,left,top,right,bottom,wasLeft,wasTop,wasRight,wasBottom)->{
            int want=Math.max(a.dp(140),Math.min(tall,bottom-top-a.dp(12)));
            if(body.getLayoutParams().height!=want){body.getLayoutParams().height=want;body.post(body::requestLayout);}
        });
        card=body;
        paint(Tint.NONE,Tint.USUAL);
        home.desk.addView(scrim,new FrameLayout.LayoutParams(-1,-1));
        if(home.homePlus!=null)home.homePlus.setVisibility(View.GONE);
    }

    /** How dim Home's grid is under the card, and how much dimmer while a carried thing would come up out of it. */
    private static final int DIM=0x59000000,DIMMER=0x8C000000;

    /** The card's width, in pixels, for its columns: the screen, less the margins round the card and inside it. */
    private int width(){return a.getResources().getDisplayMetrics().widthPixels-a.dp(CARD_SIDE)*2-a.dp(6)*2;}

    /** The room left round the card at each side, and how much of Home's height it takes. */
    private static final int CARD_SIDE=26;private static final float CARD_TALL=0.62f;
    private int cardHeight() {
        int desk=home.desk.getHeight();
        if(desk<=0)desk=a.getResources().getDisplayMetrics().heightPixels*2/3;
        return Math.max(a.dp(260),Math.round(desk*CARD_TALL));
    }

    /** The colour the card is in now and how strongly it lands, the collection's own or the place's (decision 107). */
    private int tintShown=Tint.NONE,toneShown=Tint.USUAL;

    /** The card in its collection's colour, washed as a room is, so the card is the collection you are standing in. */
    private void paint(int tint,int tone) {
        tintShown=tint;toneShown=tone;
        if(card==null)return;
        GradientDrawable paper=new GradientDrawable();
        paper.setColor(Tint.over(tint,a.PAPER,a.wash(tone,0.12f,0.72f),a.darkPaper()));
        paper.setCornerRadius(a.dp(24));paper.setStroke(Math.max(1,a.dp(1)),a.LINE);
        card.setBackground(paper);
    }

    /** A colour chosen for the collection while its menu is over the card: the card takes it at once. */
    void painted(String id,int tint){if(isOpen()&&id.equals(shown))paint(tint,toneShown);}
    /** And a strength chosen for it: the card takes that at once too (decision 107). */
    void toned(String id,int tone){if(isOpen()&&id.equals(shown))paint(tintShown,tone);}

    /** Home's grid darker while a thing carried out of the card would come up a level there. */
    void lit(boolean on){if(scrim!=null&&!aside)scrim.setBackgroundColor(on?DIMMER:DIM);}

    /**
     * The card out of the way while a thing carried out of it is taken up a level, as a phone's own folder closes when an
     * icon is pulled out over its edge (the owner, 2026-10-03: "we have to be able to move out of a group by a drag and
     * drop"); until then the only way up was the thin dimmed strip round the card. Back when the carry ends.
     */
    private boolean aside;
    boolean aside(){return aside;}
    void stepAside(boolean now) {
        if(card==null||scrim==null||aside==now)return;
        aside=now;
        card.setVisibility(now?View.INVISIBLE:View.VISIBLE);
        scrim.setBackgroundColor(now?0:DIM);
    }

    // ---- reading and drawing ------------------------------------------------------------------------------------------

    /**
     * What the card needs, read on the worker with the rest of Home: how much of the trail is still there, and for the
     * collection it ends in, its name, its colour, what it is in, and what it holds - or, among the favourites, those
     * the dock has no room for; in the archive or the bin, what waits there, each dressed in its own look.
     */
    void read(List<MainActivity.Step> path,Map<String,Object> got) {
        MainActivity.Step end=path.get(path.size()-1);
        if(end.kind==NoteStore.Branch.Kind.FAVOURITES){got.put("card",a.store.favouritesAll());return;}
        // Tools: the places kept in it (decision 72). Temp: what is to be gone, soonest first. Recent: what was opened lately.
        if(end.kind==NoteStore.Branch.Kind.TOOLS){got.put("card",home.inTools(a.store.awayCount(false),a.store.awayCount(true),a.store.temporaryCount()));return;}
        if(end.kind==NoteStore.Branch.Kind.TEMP) {
            // Opened, so used: in Recent (decision 229).
            a.store.touch(NoteStore.Branch.Kind.TEMP,NoteStore.TEMP);
            // And what it shows, seen: no "new" left on it to tap away one by one (decision 286).
            a.store.seenInTemp();
            List<NoteStore.Branch> temp=a.store.asDrawn(a.store.temporaryShown(System.currentTimeMillis()));a.store.dress(temp);got.put("card",a.store.inOrder(NoteStore.TEMP,temp));return;
        }
        if(end.kind==NoteStore.Branch.Kind.RECENT) {
            List<NoteStore.Branch> lately=a.store.asDrawn(a.store.recent(System.currentTimeMillis()-a.recentDays()*86_400_000L));a.store.dress(lately);got.put("card",lately);return;
        }
        // Shared with me: the files shown there, kept on Home, and what is still coming to it (decision 94).
        if(end.kind==NoteStore.Branch.Kind.SHARED) {
            List<NoteStore.Branch> shown=new java.util.ArrayList<>(a.store.contents(NoteStore.SHARED));shown.addAll(a.store.coming(NoteStore.SHARED));
            got.put("card",shown);
            // And first, what waits for an answer (decision 109).
            got.put("waitingFor",a.store.waitingForYou());return;
        }
        if(end.kind==NoteStore.Branch.Kind.ARCHIVE||end.kind==NoteStore.Branch.Kind.BIN) {
            List<NoteStore.Branch> waiting=a.store.heldIn(end.kind==NoteStore.Branch.Kind.BIN);
            a.store.dress(waiting);
            got.put("card",waiting);
            return;
        }
        // The trail is remembered across a restart and a trip to a note, and what it names can have been put away since.
        for(int at=1;at<path.size();at++) {
            MainActivity.Step step=path.get(at);
            if(step.kind==NoteStore.Branch.Kind.COLLECTION&&!a.store.stillThere(step.kind,step.id)){got.put("keep",at);return;}
        }
        String in=a.store.collectionOfBook(end.id);
        List<NoteStore.Branch> holds=a.store.inOrder(end.id,a.store.contents(end.id));
        got.put("card",holds);
        // Shown as an album here: its pictures, newest first, of those it shows (decision 217).
        if(a.store.album(end.id))got.put("album",Album.shown(Album.pictures(a.store.filesOf(NoteStore.Branch.Kind.COLLECTION,end.id)),holds));
        got.put("name",a.store.collectionName(end.id));
        got.put("tint",a.store.colourOf(NoteStore.Branch.Kind.COLLECTION,end.id));
        got.put("tone",a.store.toneOf(NoteStore.Branch.Kind.COLLECTION,end.id));
        got.put("parent",in==null||in.isEmpty()?Things.HOME:in);
        got.put("parentName",in==null||in.isEmpty()?"Home":a.store.collectionName(in));
        // Its look, for its face before its name (docs/HOME.md, step 4).
        got.put("icon",a.store.wornIcon(NoteStore.Branch.Kind.COLLECTION,end.id));
        got.put("image",a.store.wornImage(NoteStore.Branch.Kind.COLLECTION,end.id));
    }

    /** The card drawn from what was read, if the trail is still where it was when it was read. */
    void fill(List<MainActivity.Step> path,Map<String,Object> got) {
        if(!isOpen()||!same(path))return;
        Object keep=got.get("keep");
        if(keep!=null) {
            // Out to the last level that is still there, and said: a card that quietly becomes another is worse.
            int at=(Integer)keep;
            String gone=path.get(at).name;
            while(a.trail.size()>at)a.trail.remove(a.trail.size()-1);
            a.toast("“"+gone+"” was put away");
            if(a.trail.size()>1)show();else close();
            return;
        }
        MainActivity.Step end=last();
        // One of Home's places - the favourites, the archive, the bin - rather than a collection.
        boolean place=Grid.place(end.kind);
        @SuppressWarnings("unchecked") List<NoteStore.Branch> lines=(List<NoteStore.Branch>)got.get("card");
        if(lines==null)lines=new java.util.ArrayList<>();
        NoteStore.Branch face=null;
        // A place's card in the colour chosen for it (decision 81).
        if(place){thing=null;parent=Things.HOME;parentName="Home";paint(a.placeColour(end.id),a.placeTone(end.id));}
        else {
            parent=(String)got.get("parent");parentName=(String)got.get("parentName");
            int tint=(Integer)got.get("tint"),tone=(Integer)got.get("tone");
            thing=new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,end.id,NoteStore.home(parent)?Sharing.EVERYTHING:parent,
                (String)got.get("name"),"",0,0,true,tint);
            thing.tone=tone;
            paint(tint,tone);
            // Its face as Home draws it: its picture, its icon, or the mini-grid of as much as it holds.
            face=new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,end.id,thing.parent,thing.name,String.valueOf(lines.size()),0,0,true,tint);
            face.icon=got.get("icon")==null?"":(String)got.get("icon");face.image=(byte[])got.get("image");face.tone=tone;
        }
        bar(end,place,face);
        // What waits for an answer is an icon in the same grid, not a strip of buttons (decision 127).
        @SuppressWarnings("unchecked") List<NoteStore.Branch> waitingFor=end.kind==NoteStore.Branch.Kind.SHARED&&got.get("waitingFor")!=null
            ?(List<NoteStore.Branch>)got.get("waitingFor"):java.util.Collections.<NoteStore.Branch>emptyList();
        if(!waitingFor.isEmpty()){List<NoteStore.Branch> all=new java.util.ArrayList<>(waitingFor);all.addAll(lines);lines=all;}
        waiting(java.util.Collections.emptyList());
        final int kept=scroll.getScrollY();
        final boolean same=end.id.equals(shown);
        shown=end.id;
        // Each icon in its cell, with the empty cells between (decision 39); in a place, one after the other.
        // Temp, Recent and Shared with me list things as Favourites does: tapped, each opens where it really is.
        // A waiting share's tap is Accept, Refuse and See sender.
        HomeScreen.Where where=end.kind==NoteStore.Branch.Kind.FAVOURITES||end.kind==NoteStore.Branch.Kind.TEMP||end.kind==NoteStore.Branch.Kind.RECENT
            ||end.kind==NoteStore.Branch.Kind.SHARED?HomeScreen.Where.FAVOURITES:place?HomeScreen.Where.AWAY:HomeScreen.Where.CARD;
        // An album: its pictures as squares, and under them what else it holds, as the folder draws it (decision 217).
        @SuppressWarnings("unchecked") List<NoteStore.Held> shownPictures=place?null:(List<NoteStore.Held>)got.get("album");
        List<PhoneAlbum.Picture> squares=new java.util.ArrayList<>();
        if(shownPictures!=null) {
            Map<String,NoteStore.Branch> byId=new java.util.HashMap<>();for(NoteStore.Branch one:lines)byId.put(one.id,one);
            for(NoteStore.Held one:shownPictures){NoteStore.Branch line=byId.get(one.id);if(line!=null)squares.add(new PhoneAlbum.Picture(line,one));}
            lines=Album.others(lines,shownPictures);
            java.util.Set<String> still=new java.util.HashSet<>();for(PhoneAlbum.Picture one:squares)still.add(one.held.id);
            if(a.viewer!=null)a.viewer.still(still);
        }
        // Not an album, and one of its pictures is open large (decision 365): one gone from the folder since is not browsed to.
        else if(a.viewer!=null&&end.id.equals(a.viewer.folder)) {
            java.util.Set<String> still=new java.util.HashSet<>();for(NoteStore.Branch one:lines)if(one.kind==NoteStore.Branch.Kind.FILE)still.add(one.id);
            a.viewer.still(still);
        }
        pictures=squares;
        album.setVisibility(shownPictures!=null?View.VISIBLE:View.GONE);
        others.setVisibility(shownPictures!=null&&!lines.isEmpty()?View.VISIBLE:View.GONE);
        grid.setVisibility(shownPictures==null||!lines.isEmpty()?View.VISIBLE:View.GONE);
        if(shownPictures!=null)PhoneAlbum.fill(a,album,squares,width(),lines.isEmpty());else album.removeAllViews();
        laid=home.lay(grid,lines,java.util.Collections.emptyList(),width(),where,scroll.getHeight(),lines.isEmpty()&&shownPictures==null?nothingYet(end.kind):null);
        // Drawn again because something changed: still where it was scrolled to. Opened on another collection: its top.
        int restored=same?kept:positions.getOrDefault(end.id,0);
        scroll.post(()->{if(scroll!=null&&last().id.equals(end.id))scroll.scrollTo(0,restored);});
    }

    /** Shared with me's first part, under the bar: what waits for an answer, a line each (decision 109). Empty, not shown. */
    LinearLayout waits;
    /** The lines in it as last drawn. */
    List<NoteStore.Branch> asking=java.util.Collections.emptyList();

    /**
     * Waiting for you (the owner, 2026-10-06: "it should go in Shared with me, and there I should have an accept or refuse";
     * decision 109): its heading, then each thing that waits, its icon, its name, who it is from and the rights they gave,
     * and under them Refuse and Accept side by side, Accept the primary one. Past three lines it scrolls, so the files under
     * it stay in sight. Not drawn where nothing waits.
     */
    private void waiting(List<NoteStore.Branch> lines) {
        asking=lines;
        if(waits==null)return;
        waits.removeAllViews();
        if(lines.isEmpty()){waits.setVisibility(View.GONE);return;}
        LinearLayout list=a.column();
        for(final NoteStore.Branch one:lines) {
            LinearLayout line=new LinearLayout(a);line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(0,a.dp(6),0,0);
            View face=IconFace.view(a,one,a.dp(36));face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams faceAt=new LinearLayout.LayoutParams(a.dp(36),a.dp(36));faceAt.setMargins(0,0,a.dp(12),0);
            line.addView(face,faceAt);
            LinearLayout words=a.column();
            TextView name=a.line(one.name==null||one.name.trim().isEmpty()?"Untitled":one.name,MainActivity.READING,a.INK);
            words.addView(name);words.addView(a.label(one.detail,MainActivity.QUIET,a.MUTED));
            line.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            list.addView(line,new LinearLayout.LayoutParams(-1,-2));
            // The two buttons under the words, at the right: Refuse in the colour of what cannot be taken back, Accept filled.
            LinearLayout buttons=new LinearLayout(a);buttons.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);buttons.setPadding(0,a.dp(4),0,a.dp(6));
            buttons.addView(pill(FirstShare.REFUSE,one.name,false,()->a.refuseWaiting(one)));
            View accept=pill(FirstShare.ACCEPT,one.name,true,()->a.acceptWaiting(one));
            LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-2,-2);gap.setMargins(a.dp(10),0,0,0);
            buttons.addView(accept,gap);
            list.addView(buttons,new LinearLayout.LayoutParams(-1,-2));
        }
        TextView heading=a.label(FirstShare.WAITING,MainActivity.READING,a.INK);heading.setTypeface(heading.getTypeface(),android.graphics.Typeface.BOLD);
        heading.setPadding(a.dp(10),a.dp(2),a.dp(10),a.dp(2));
        waits.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        ScrollView rows=new ScrollView(a);rows.setVerticalScrollBarEnabled(false);rows.setPadding(a.dp(10),0,a.dp(10),0);
        rows.addView(list,new FrameLayout.LayoutParams(-1,-2));
        // As tall as its lines, up to three of them and a little; past that it scrolls.
        list.measure(View.MeasureSpec.makeMeasureSpec(width(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        waits.addView(rows,new LinearLayout.LayoutParams(-1,Math.min(list.getMeasuredHeight(),a.dp(WAITS_TALL))));
        View under=new View(a);under.setBackgroundColor(a.LINE);
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,Math.max(1,a.dp(1)));rule.setMargins(a.dp(10),a.dp(4),a.dp(10),a.dp(4));
        waits.addView(under,rule);
        waits.setVisibility(View.VISIBLE);
    }
    /** How tall Waiting for you may grow before it scrolls, in dp. */
    private static final int WAITS_TALL=250;

    /** A small button on a line of Waiting for you: filled in the accent for Accept, outlined in the warning colour for Refuse. */
    private View pill(String said,String about,boolean primary,Runnable does) {
        TextView button=a.label(said,MainActivity.QUIET,primary?a.PAPER:a.WARN);
        button.setGravity(Gravity.CENTER);button.setMinHeight(a.dp(40));button.setMinWidth(a.dp(88));
        button.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(8));
        GradientDrawable shape=new GradientDrawable();shape.setCornerRadius(a.dp(10));
        if(primary)shape.setColor(a.ACCENT);else{shape.setColor(a.CARD);shape.setStroke(Math.max(1,a.dp(1)),MainActivity.mix(a.WARN,a.PAPER,0.55f));}
        button.setBackground(shape);
        button.setContentDescription(Say.t(about==null?"{0}":"{0}, {1}",Say.t(said),about));
        button.setOnClickListener(v->does.run());
        return button;
    }

    /** What an empty card says: what to do, or where things come from. */
    private static String nothingYet(NoteStore.Branch.Kind kind) {
        switch(kind) {
            case FAVOURITES: return "Every favourite is in the dock.";
            case ARCHIVE: return "Nothing archived. Archive a note or a folder from its menu, or let go of it on the Archive.";
            case BIN: return "The bin is empty.";
            case TOOLS: return "Everything is on Home. Carry the archive, the bin, Temp or Recent here to keep it in Tools.";
            case TEMP: return "Nothing temporary. Let go of a note on Temp, or choose Temporary… in its menu.";
            case RECENT: return "Nothing opened lately.";
            case SHARED: return "Nothing shared with you yet. A file somebody shares with you shows here.";
            default: return "Nothing in it yet. Tap + to add a note or a folder.";
        }
    }

    /** The card's grid laid out again from what it was last drawn with, where it has been measured since or its names have grown. */
    private void relay() {
        if(!isOpen()||laid==null||grid==null||scroll==null)return;
        laid=home.lay(grid,laid.lines,java.util.Collections.emptyList(),width(),laid.where,scroll.getHeight(),nothingYet(last().kind));
    }

    /** Whether the trail is the one that was read: the reader may have gone in or out of the card since. */
    private boolean same(List<MainActivity.Step> path) {
        if(path.size()!=a.trail.size())return false;
        for(int at=0;at<path.size();at++)if(!path.get(at).id.equals(a.trail.get(at).id))return false;
        return true;
    }

    /**
     * The card's bar: ‹ and the collection it is in, where it is inside another; its face, tapped to choose its icon, and
     * its name, tapped to rename it - the two together in the middle, as a note's face and title are; its mark; and its ⋮,
     * the collection's own menu. A place has its name and its ⋮, and nothing to rename.
     *
     * @param face the collection dressed in its look, for its face; null in a place
     */
    /** The card's ‹ and the collection it is in, where it is inside another: held on while carrying, the card goes up. */
    View back;

    private void bar(MainActivity.Step end,boolean place,NoteStore.Branch face) {
        head.removeAllViews();back=null;
        if(a.trail.size()>2) {
            final String above=a.trail.get(a.trail.size()-2).name;
            TextView back=a.label("‹ "+above,MainActivity.QUIET,a.MUTED);
            back.setSingleLine(true);back.setEllipsize(TextUtils.TruncateAt.END);back.setGravity(Gravity.CENTER_VERTICAL);
            back.setMaxWidth(width()/3);back.setMinHeight(a.dp(48));back.setPadding(a.dp(10),0,a.dp(8),0);
            back.setBackgroundResource(a.borderlessFeedback());
            back.setContentDescription(Say.t("Back to {0}",above));
            back.setOnClickListener(v->up());
            head.addView(back,new LinearLayout.LayoutParams(-2,-2));
            this.back=back;
        } else head.addView(new View(a),new LinearLayout.LayoutParams(a.dp(48),a.dp(48)));
        TextView name=title(place?end.name:thing.name);
        if(!place)a.nameable(name,thing);
        // As tall as it needs, and a finger's height at the least: the field it turns into to be renamed is taller.
        if(place) {
            // A place's own glyph before its name, as a collection's face is (the owner, 2026-10-03: "when we open the bin
            // and archive or any group we should have their icon displayed at the top beside the name").
            LinearLayout named=new LinearLayout(a);named.setGravity(Gravity.CENTER);
            View glyph=end.kind==NoteStore.Branch.Kind.FAVOURITES?home.starFace(a.dp(26)):new View(a);
            if(end.kind!=NoteStore.Branch.Kind.FAVOURITES)glyph.setBackground(IconFace.bare(a,HomeScreen.placeIcon(end.kind),a.INK,0));
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams at=new LinearLayout.LayoutParams(a.dp(26),a.dp(26));at.setMargins(0,0,a.dp(8),0);
            named.addView(glyph,at);
            named.addView(name,new LinearLayout.LayoutParams(-2,-2));
            head.addView(named,new LinearLayout.LayoutParams(0,-2,1));
        }
        else if(face==null)head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        else {
            LinearLayout named=new LinearLayout(a);named.setGravity(Gravity.CENTER);
            FrameLayout reach=new FrameLayout(a);
            reach.addView(IconFace.view(a,face,a.dp(26)),new FrameLayout.LayoutParams(a.dp(26),a.dp(26),Gravity.CENTER));
            reach.setBackgroundResource(a.borderlessFeedback());
            reach.setContentDescription(Say.t("The folder's icon. Tap to change it."));
            final NoteStore.Branch about=thing;
            reach.setOnClickListener(v->a.picker().open(about));
            named.addView(reach,new LinearLayout.LayoutParams(a.dp(40),a.dp(48)));
            named.addView(name,new LinearLayout.LayoutParams(-2,-2));
            head.addView(named,new LinearLayout.LayoutParams(0,-2,1));
        }
        // Temp too: what is in it goes to other devices, so its card says whether something waits, and its mark sends it.
        if(!place)head.addView(a.syncMark(thing));
        else if(end.kind==NoteStore.Branch.Kind.TEMP)head.addView(a.syncMark(new NoteStore.Branch(end.kind,end.id,Sharing.EVERYTHING,end.name,"",0,0,true)));
        final NoteStore.Branch about=place?new NoteStore.Branch(end.kind,end.id,Sharing.EVERYTHING,end.name,"",0,0,true):thing;
        head.addView(a.tap("⋮",about.name,22,a.INK,v->a.menuFor(v,about)));
    }

    /** The card's name, as a name at the top of a screen is: in the middle, bold, and on one line. */
    private TextView title(String said) {
        TextView name=a.label(said,MainActivity.READING,a.INK);
        name.setTypeface(name.getTypeface(),android.graphics.Typeface.BOLD);
        name.setGravity(Gravity.CENTER);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
        name.setMinHeight(a.dp(48));
        return name;
    }
}
