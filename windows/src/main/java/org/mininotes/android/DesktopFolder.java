package org.mininotes.android;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.*;

/**
 * A collection opened on Home: a rounded card over the dimmed Home, as a folder opens on a phone's desktop and as the
 * phone's own does (docs/HOME.md, step 3). Its name at the top - a click or F2 and it becomes the field it already looks
 * like - its mark and its ⋯, then its grid, and its own + at the foot. A collection inside it opens in the same card,
 * with ‹ and the name of the one it is in to go back up (decision 21): a stack of cards would hide the Home they belong
 * to. Esc goes up a level and then closes it; a click on the dimmed Home closes it at once.
 *
 * <p>The Favourites collection opens the same way, listing the favourites the dock has no room for; it is a place, not
 * a collection, and is never renamed. So do the archive and the bin, while they are on Home (decision 41): what waits in
 * them, a click on each offering where it goes from there, and on the bin's ⋯, Empty the bin. While the card is up, Tab
 * goes round the card and nothing under it.
 */
final class DesktopFolder extends JComponent {
    private final DesktopHome home;
    private final Desktop pad;
    /** The card itself, and in it the bar, the grid and the +. */
    final JPanel card;
    final JPanel head=new JPanel(new BorderLayout(8,0));
    final DesktopHome.Icons grid;
    /**
     * A folder shown as an album (decision 217): its pictures as squares over its grid, which holds what else it has, all in
     * one scroll. The scroll shows the grid alone for every other folder.
     */
    final DesktopAlbum.Grid album;
    final DesktopAlbum.View albumView;
    private final JScrollPane scroll;
    private final JButton plus;
    /** Where the card is: every collection from the one opened on Home down to the one it shows; or the Favourites alone. */
    private final List<NoteStore.Branch> trail=new ArrayList<>();
    private final Map<String,Integer> positions=new java.util.HashMap<>();
    private void holdPosition(){if(isOpen())positions.put(last().id,scroll.getViewport().getViewPosition().y);}
    /** The collection the card shows, as last read, as the thing its menu and its mark are about; null among the favourites. */
    private NoteStore.Branch thing;
    /** The collection it is in, as last read: what "up a level" means, and what ‹ says. */
    private String parent=Things.HOME,parentName="Home";
    /** Which collection the grid shows, so a card that moves on starts at its top and one read again stays where it was. */
    private String shown="";
    /** A collection whose name is to be typed as soon as its card is drawn: one just made, or two notes just put together. */
    private String nameNext;
    /** The field its name is typed in, while it is. */
    private JTextField naming;
    private boolean lit;
    /** The face before the card's name. */
    private static final int FACE=26;

    DesktopFolder(DesktopHome home) {
        this.home=home;this.pad=home.pad;
        setLayout(null);setOpaque(false);
        grid=new DesktopHome.Icons(home,DesktopHome.Where.CARD);
        scroll=new JScrollPane(grid);scroll.setBorder(null);scroll.setOpaque(false);scroll.getViewport().setOpaque(false);
        // The scroll bar's strip is the card's ground, not white (see DesktopScroll).
        scroll.putClientProperty("ground",(java.util.function.Supplier<Color>)this::ground);
        scroll.getVerticalScrollBar().setUnitIncrement(24);scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        album=new DesktopAlbum.Grid(DesktopAlbum.squares(pad,DesktopAlbum.MADE),this::openPicture,
            (one,on)->pad.home.fileMenu(one.line()).show(on,on.getWidth()/2,on.getHeight()/2));
        albumView=new DesktopAlbum.View(album);
        plus=home.plusButton(this::madeIn);
        JLayeredPane body=new JLayeredPane(){
            @Override public void doLayout() {
                scroll.setBounds(0,0,getWidth(),getHeight());
                Dimension p=plus.getPreferredSize();plus.setBounds(getWidth()-p.width-14,getHeight()-p.height-12,p.width,p.height);
            }
        };
        body.add(scroll,JLayeredPane.DEFAULT_LAYER);body.add(plus,JLayeredPane.PALETTE_LAYER);
        card=new JPanel(new BorderLayout(0,4)){
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(ground());g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,26,26);
                g.setColor(DesktopUi.LINE.darker());g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,26,26);g.dispose();
            }
        };
        card.setOpaque(false);card.setBorder(BorderFactory.createEmptyBorder(10,12,4,12));
        head.setOpaque(false);head.setBorder(BorderFactory.createEmptyBorder(0,4,0,4));
        // Under the bar, in Shared with me only: what waits for an answer, above what was shared and accepted (decision 109).
        waits.setOpaque(false);waits.setVisible(false);
        JPanel top=new JPanel(new BorderLayout());top.setOpaque(false);top.add(head,BorderLayout.NORTH);top.add(waits);
        card.add(top,BorderLayout.NORTH);card.add(body);
        add(card);
        // Tab goes round the card while it is up: what is under the dim cannot be reached until it goes.
        setFocusCycleRoot(true);setFocusTraversalPolicy(new LayoutFocusTraversalPolicy());
        // A click on the dimmed Home round the card closes it, as a click beside every box here does. The dim takes the
        // pointer, so nothing under it is clicked or scrolled by mistake.
        addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){if(!card.getBounds().contains(e.getPoint())&&!home.carry.carrying())close();}});
        addMouseMotionListener(new MouseMotionAdapter(){});addMouseWheelListener(e->{});
        // A right-click on the card itself, not on an icon: what can be made in it, then the collection's own menu.
        MouseAdapter room=new MouseAdapter(){
            // A press on the empty room lets go of the icons chosen there (decision 292), as Explorer's does.
            public void mousePressed(MouseEvent e){if(!e.isControlDown())home.clearChoice();if(SwingUtilities.isLeftMouseButton(e)&&e.getComponent()==grid)grid.bandStart(e);if(e.isPopupTrigger()&&thing!=null)pad.roomMenu(thing,e.getComponent(),e.getX(),e.getY());}
            public void mouseReleased(MouseEvent e){if(e.getComponent()==grid)grid.bandEnd();if(e.isPopupTrigger()&&thing!=null)pad.roomMenu(thing,e.getComponent(),e.getX(),e.getY());}
            // A box dragged over the empty room chooses what it covers (the owner, 2026-11-07).
            public void mouseDragged(MouseEvent e){if(e.getComponent()==grid)grid.bandDrag(e);}
        };
        grid.addMouseMotionListener(room);
        for(JComponent part:new JComponent[]{card,grid,head,album,albumView})part.addMouseListener(room);scroll.getViewport().addMouseListener(room);
        card.getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("F2"),"rename");
        card.getActionMap().put("rename",new AbstractAction(){public void actionPerformed(ActionEvent e){startNaming();}});
    }

    /** The card's paper: the collection's colour washed over it, as a room is, so the card is the collection you stand in. */
    private Color ground(){return DesktopLook.wash(thing!=null?thing.colour:listing()?pad.placeColour(last().id):Tint.NONE,DesktopUi.PAPER,0.12f,0.72f,
        thing!=null?pad.toneOf(thing):Tint.tone(listing()?pad.placeTone(last().id):Tint.USUAL,pad.usual));}

    @Override public void doLayout() {
        int w=getWidth(),h=getHeight();
        // From just under the toolbar, over the first row of Home's icons, so no mark on them peeks out above the card.
        // Not the whole window (the owner, 2026-10-03: "the group should not be shown full screen so that we have space to move
        // the notes"): two thirds of its height, in the middle, with Home round it to carry things out onto.
        int wide=Math.max(Math.min(w-40,300),Math.min(w-96,6*DesktopHome.CELL+2*DesktopHome.SIDE+28)),high=Math.min(Math.max(Math.min(h-24,240),h-30),Math.max(240,Math.round(h*0.66f)));
        // Stepped aside, it is laid out beyond the window: still there, so the carry that began in it goes on, and not seen.
        card.setBounds(aside?-4*Math.max(w,wide):(w-wide)/2,Math.max(0,(h-high)/2),wide,high);
    }
    @Override protected void paintComponent(Graphics g) {
        // Home dimmed under the card; darker while a thing carried out of it would come up a level there.
        if(aside)return;
        g.setColor(new Color(20,24,20,lit?110:64));g.fillRect(0,0,getWidth(),getHeight());
    }

    /**
     * The card out of the way while a thing carried out of it is taken up a level, as a phone's own folder closes when an
     * icon is pulled out over its edge (the owner, 2026-10-03: "we have to be able to move out of a group by a drag and
     * drop"); until then only the sides of the window round the card were up a level. Back when the carry ends.
     */
    private boolean aside;
    boolean aside(){return aside;}
    void stepAside(boolean now){if(aside==now)return;aside=now;doLayout();repaint();}

    boolean isOpen(){return isVisible()&&!trail.isEmpty();}
    private NoteStore.Branch last(){return trail.get(trail.size()-1);}
    /** Whether the card is the Favourites', where things are only listed and never kept. */
    boolean amongFavourites(){return !trail.isEmpty()&&last().kind==NoteStore.Branch.Kind.FAVOURITES;}
    /** Whether the card is one of Home's places - the favourites, the archive, the bin - where things are only listed. */
    boolean listing(){return !trail.isEmpty()&&Grid.place(last().kind);}
    /** Whether the card is the archive's or the bin's, where things wait to be put back. */
    boolean away(){return !trail.isEmpty()&&(last().kind==NoteStore.Branch.Kind.ARCHIVE||last().kind==NoteStore.Branch.Kind.BIN);}
    /** Whether the card is Temp's or Recent's, which list things that are elsewhere: each opens where it is. */
    /** Whether the card open is Recent's. */
    boolean inRecent(){return isOpen()&&!trail.isEmpty()&&last().kind==NoteStore.Branch.Kind.RECENT;}
    boolean lists(){return !trail.isEmpty()&&(last().kind==NoteStore.Branch.Kind.TEMP||last().kind==NoteStore.Branch.Kind.RECENT||last().kind==NoteStore.Branch.Kind.SHARED);}
    /** Whether the card is the bin's. */
    boolean inBin(){return !trail.isEmpty()&&last().kind==NoteStore.Branch.Kind.BIN;}
    /** Whether the card open is Temp's. */
    boolean inTemp(){return !trail.isEmpty()&&last().kind==NoteStore.Branch.Kind.TEMP;}
    /** The collection the card shows, or Home when it shows none. */
    String id(){return trail.isEmpty()||listing()?Things.HOME:last().id;}
    /**
     * Where the card's + makes things: the collection shown, or the place where a place takes new things (Temp, the archive,
     * the bin, Favourites), Home for the others. Not {@link #id}, which is Home for every place: Temp's + made notes on Home
     * (the owner, 2026-10-28; decision 266).
     */
    String madeIn(){return listing()&&Desktop.takesNew(last().id)?last().id:id();}
    /** The collection it is in, or Home: where a thing carried out onto the dimmed Home goes. */
    String parentId(){return parent;}
    String parentName(){return parentName;}
    /** The collection shown, as last read, for the Share button and the menus; null when none is. */
    NoteStore.Branch shown(){return isOpen()&&!listing()?thing:null;}
    /** The place whose card is up - Favourites, Recent, Temp, the archive, the bin - or null. */
    NoteStore.Branch placeShown(){return isOpen()&&listing()?last():null;}
    /** Where the card is now, for a read of the notebook to take with it. */
    List<NoteStore.Branch> path(){return isOpen()?new ArrayList<>(trail):List.of();}
    /** Whether a name is being typed on it: Home is not drawn again under the field. */
    boolean naming(){return naming!=null;}

    // ---- opening and closing ------------------------------------------------------------------------------------------

    /** A collection on Home, clicked: its card. */
    void open(NoteStore.Branch collection){open(collection,false);}
    void open(NoteStore.Branch collection,boolean name){positions.clear();trail.clear();trail.add(step(collection));nameNext=name?collection.id:null;draw();}
    /** The Favourites icon, clicked: the favourites the dock has no room for. */
    void openFavourites(){positions.clear();trail.clear();trail.add(DesktopHome.favouritesPlace());nameNext=null;draw();}
    /** The archive or the bin, clicked on Home: what waits in it. */
    void openPlace(NoteStore.Branch place) {
        positions.clear();trail.clear();trail.add(place);nameNext=null;
        // Temp takes what is let go on it from the moment it opens, not only once its things are read (decision 325).
        if(place.kind==NoteStore.Branch.Kind.TEMP){putClientProperty(DesktopHome.KEEPS,place);card.putClientProperty(DesktopHome.KEEPS,place);grid.putClientProperty(DesktopHome.KEEPS,place);}
        draw();
    }
    /** A collection inside the card, clicked: the same card, one level in. */
    void into(NoteStore.Branch collection){into(collection,false);}
    void into(NoteStore.Branch collection,boolean name){if(!isOpen()){open(collection,name);return;}holdPosition();trail.add(step(collection));nameNext=name?collection.id:null;draw();}
    /**
     * A collection from anywhere else - the tree, the dock, the search, the overview, a favourite: its card over Home, with
     * the trail above it being where it really is, however deep, so ‹ goes up to what holds it.
     */
    void openAt(String id){openAt(id,false);}
    void openAt(String id,boolean name) {
        pad.disk.submit(()->{
            List<NoteStore.Branch> steps=new ArrayList<>();
            for(String up:pad.store.above(id))steps.add(new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,up,"",pad.store.collectionName(up),"",0,0,true));
            steps.add(new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,id,"",pad.store.collectionName(id),"",0,0,true));
            return steps;
        },steps->{positions.clear();trail.clear();trail.addAll(steps);nameNext=name?id:null;pad.showHome();draw();},pad::failed);
    }
    private static NoteStore.Branch step(NoteStore.Branch collection) {
        return new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,collection.id,collection.parent,collection.name,"",0,0,true,collection.colour);
    }

    /** ‹, or Esc: one level up, in the same card, or the card closed where there is no level above it but Home. */
    void up(){if(trail.size()>1){holdPosition();trail.remove(trail.size()-1);nameNext=null;draw();}else close();}

    /** Put away, and Home under it is what is seen again, the keyboard on the icon the card was opened from. */
    void close() {
        // The pinned menu's This folder goes with the card.
        pad.pinnedMenu.soon();
        String from=trail.isEmpty()?null:trail.get(0).id;
        if(naming!=null)finishNaming(true);
        trail.clear();positions.clear();thing=null;shown="";nameNext=null;setVisible(false);lit=false;waiting(List.of());
        // Home's own + back, now the card's is gone.
        home.plus.setVisible(true);
        home.focusThing(from);
        home.refreshIfStale();
    }

    /** The card for where the trail ends, over Home: up at once with its name from the trail, then read and drawn. */
    private void draw() {
        pad.pinnedMenu.soon();
        if(trail.isEmpty())return;
        NoteStore.Branch now=last();
        boolean fresh=!now.id.equals(shown);
        if(fresh){grid.fill(List.of(),null);asAlbum(false);thing=listing()?null:now;bar(now);}
        // A place's card has a + too, where things can be made in it (decision 87): not Recent, nor Tools.
        plus.setVisible(!listing()||Desktop.takesNew(now.id));
        // One + at a time: while the card is up, its own is the one, and Home's under the dim goes.
        home.plus.setVisible(false);
        setVisible(true);revalidate();repaint();
        // A collection's card is one of the things opened, for Recent, when it opens, not each time it is drawn again (it
        // went back to the top of Recent over the note opened from it); the places are not things.
        if(fresh&&now.kind==NoteStore.Branch.Kind.COLLECTION){pad.overview.remember(Overview.Kind.COLLECTION,now.id);
            String opened=now.id;pad.disk.submit(()->{pad.store.touch(NoteStore.Branch.Kind.COLLECTION,opened);return null;},done->pad.openList.refresh(),e->{});}
        // A help request, where this folder is set to send one when it opens (decision 113): once per opening, not each redraw.
        if(fresh&&now.kind==NoteStore.Branch.Kind.COLLECTION)pad.helpOnOpened(NoteStore.Branch.Kind.COLLECTION,now.id);
        // Opened under a thing being carried: in sight again, and only the card read, since Home waits for the carry to end.
        if(home.carry.carrying()){stepAside(false);home.refreshCard();}else home.refresh();
    }

    /** The name of the collection the card shows. */
    String name(){return trail.isEmpty()?"Home":last().name;}
    /** How deep the card is: 1 for a collection on Home. */
    int depth(){return trail.size();}

    // ---- reading and drawing ------------------------------------------------------------------------------------------

    /**
     * What the card needs, read on the disk with the rest of Home: how much of the trail is still there, and for the
     * collection it ends in, its name, its colour, what it is in, and what it holds; for the archive or the bin, what
     * waits there, each dressed in its own look.
     */
    void read(List<NoteStore.Branch> path,Map<String,Object> got) {
        if(path.isEmpty())return;
        NoteStore.Branch end=path.get(path.size()-1);
        if(end.kind==NoteStore.Branch.Kind.FAVOURITES)return;
        // Tools: the places kept in it. Temp: what is to be gone, soonest first. Recent: what was opened lately (decisions 71, 72).
        if(end.kind==NoteStore.Branch.Kind.TOOLS){got.put("card",home.inTools(pad.store.awayCount(false),pad.store.awayCount(true),pad.store.temporaryCount()));return;}
        // Temp opened, so used: in Recent (decision 229).
        // And what it shows, seen: no "new" left on it to click away one by one (decision 286).
        if(end.kind==NoteStore.Branch.Kind.TEMP){pad.store.touch(NoteStore.Branch.Kind.TEMP,NoteStore.TEMP);pad.store.seenInTemp();List<NoteStore.Branch> temp=pad.store.asDrawn(pad.store.temporaryShown(System.currentTimeMillis()));pad.store.dress(temp);got.put("card",pad.store.inOrder(NoteStore.TEMP,temp));return;}
        if(end.kind==NoteStore.Branch.Kind.RECENT){List<NoteStore.Branch> lately=pad.store.asDrawn(pad.store.recent(System.currentTimeMillis()-pad.recentDays()*86_400_000L));pad.store.dress(lately);got.put("card",lately);return;}
        // Shared with me: the files shown there, kept on Home, and what is still coming to it (decision 94); and first, what
        // waits for an answer (decision 109).
        if(end.kind==NoteStore.Branch.Kind.SHARED){List<NoteStore.Branch> shown=new java.util.ArrayList<>(pad.store.contents(NoteStore.SHARED));shown.addAll(pad.store.coming(NoteStore.SHARED));got.put("card",shown);
            got.put("waitingFor",pad.store.waitingForYou());return;}
        if(end.kind==NoteStore.Branch.Kind.ARCHIVE||end.kind==NoteStore.Branch.Kind.BIN) {
            List<NoteStore.Branch> waiting=pad.store.heldIn(end.kind==NoteStore.Branch.Kind.BIN);
            pad.store.dress(waiting);
            got.put("card",waiting);
            return;
        }
        // The trail is kept across a trip to a note, and what it names can have been put away since.
        for(int at=0;at<path.size();at++)if(path.get(at).kind==NoteStore.Branch.Kind.COLLECTION&&!pad.store.stillThere(path.get(at).kind,path.get(at).id)){got.put("keep",at);return;}
        String in=pad.store.collectionOfBook(end.id);
        List<NoteStore.Branch> holds=pad.store.inOrder(end.id,pad.store.contents(end.id));
        got.put("card",holds);
        // Shown as an album here: its pictures, newest first, of those it shows (decision 217).
        if(pad.store.album(end.id))got.put("album",Album.shown(Album.pictures(pad.store.filesOf(NoteStore.Branch.Kind.COLLECTION,end.id)),holds));
        got.put("name",pad.store.collectionName(end.id));
        got.put("tint",pad.store.colourOf(NoteStore.Branch.Kind.COLLECTION,end.id));
        // And how strongly it lands, its own (decision 107).
        got.put("tone",pad.store.toneOf(NoteStore.Branch.Kind.COLLECTION,end.id));
        // What it wears, for the face before its name.
        got.put("icon",pad.store.wornIcon(NoteStore.Branch.Kind.COLLECTION,end.id));
        byte[] image=pad.store.wornImage(NoteStore.Branch.Kind.COLLECTION,end.id);if(image!=null)got.put("image",image);
        got.put("parent",in==null||in.isEmpty()?Things.HOME:in);
        got.put("parentName",in==null||in.isEmpty()?"Home":pad.store.collectionName(in));
    }

    /** The card drawn from what was read, if it is still where it was when it was read. */
    void fill(List<NoteStore.Branch> path,Map<String,Object> got) {
        if(!isOpen()||!same(path))return;
        Object keep=got.get("keep");
        if(keep!=null) {
            // Out to the last level that is still there, and said: a card that quietly becomes another is worse.
            int at=(Integer)keep;String gone=path.get(at).name;
            while(trail.size()>at)trail.remove(trail.size()-1);
            pad.status.setToolTipText(null);pad.status.setText(Say.t("“{0}” was put away",gone));
            if(trail.isEmpty())close();else draw();
            return;
        }
        NoteStore.Branch end=last();
        List<NoteStore.Branch> lines;
        if(amongFavourites()){thing=null;parent=Things.HOME;parentName="Home";lines=home.allFavourites();}
        else if(away()||listing()) {
            @SuppressWarnings("unchecked") List<NoteStore.Branch> held=(List<NoteStore.Branch>)got.get("card");
            thing=null;parent=Things.HOME;parentName="Home";lines=held==null?List.of():held;
        }
        else {
            @SuppressWarnings("unchecked") List<NoteStore.Branch> held=(List<NoteStore.Branch>)got.get("card");
            lines=held==null?List.of():held;
            parent=(String)got.getOrDefault("parent",Things.HOME);parentName=(String)got.getOrDefault("parentName","Home");
            String name=(String)got.getOrDefault("name",end.name);int tint=(Integer)got.getOrDefault("tint",Tint.NONE);
            thing=new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,end.id,NoteStore.home(parent)?Sharing.EVERYTHING:parent,name==null?end.name:name,"",0,0,true,tint);
            thing.icon=(String)got.getOrDefault("icon","");thing.image=(byte[])got.get("image");thing.tone=(Integer)got.getOrDefault("tone",Tint.USUAL);
            trail.set(trail.size()-1,step(thing));
            if(trail.size()>1&&parentName!=null&&trail.get(trail.size()-2).kind==NoteStore.Branch.Kind.COLLECTION&&trail.get(trail.size()-2).id.equals(parent)){NoteStore.Branch above=trail.get(trail.size()-2);
                trail.set(trail.size()-2,new NoteStore.Branch(NoteStore.Branch.Kind.COLLECTION,above.id,above.parent,parentName,"",0,0,true,above.colour));}
        }
        // Files from Explorer let go on the card are kept with this collection (decision 23); on Temp's, in Temp (decision 150,
        // lost when places stopped having a thing: they fell on Home, decision 266); in any other place, on Home.
        NoteStore.Branch keeps=thing!=null?thing:end.kind==NoteStore.Branch.Kind.TEMP?end:null;
        // The dimmed Home round the card too: while a card is open, it is where things go.
        putClientProperty(DesktopHome.KEEPS,keeps);card.putClientProperty(DesktopHome.KEEPS,keeps);grid.putClientProperty(DesktopHome.KEEPS,keeps);
        album.putClientProperty(DesktopHome.KEEPS,keeps);albumView.putClientProperty(DesktopHome.KEEPS,keeps);
        bar(end);
        // What waits for an answer is an icon in the same grid, not a strip of buttons (decision 127).
        @SuppressWarnings("unchecked") List<NoteStore.Branch> waitingFor=end.kind==NoteStore.Branch.Kind.SHARED?(List<NoteStore.Branch>)got.getOrDefault("waitingFor",List.of()):List.of();
        if(!waitingFor.isEmpty()){List<NoteStore.Branch> all=new java.util.ArrayList<>(waitingFor);all.addAll(lines);lines=all;}
        waiting(List.of());
        boolean same=end.id.equals(shown);shown=end.id;
        // An album: its pictures as squares, and under them what else it holds, as the folder draws it (decision 217).
        @SuppressWarnings("unchecked") List<NoteStore.Held> pictures=away()||listing()?null:(List<NoteStore.Held>)got.get("album");
        asAlbum(pictures!=null);
        if(pictures!=null) {
            Map<String,NoteStore.Branch> byId=new java.util.HashMap<>();for(NoteStore.Branch one:lines)byId.put(one.id,one);
            List<DesktopAlbum.Picture> squares=new ArrayList<>();
            for(NoteStore.Held one:pictures){NoteStore.Branch line=byId.get(one.id);if(line!=null)squares.add(new DesktopAlbum.Picture(line,one));}
            lines=Album.others(lines,pictures);
            album.fill(squares);albumView.others(grid,!lines.isEmpty());
        }
        if(!same)scroll.getViewport().setViewPosition(new java.awt.Point(0,0));
        grid.fill(lines,lines.isEmpty()&&pictures==null?nothingYet(end.kind):null);
        int restored=positions.getOrDefault(end.id,0);
        if(!same)SwingUtilities.invokeLater(()->{if(isOpen()&&last().id.equals(end.id))scroll.getViewport().setViewPosition(new java.awt.Point(0,restored));});
        home.wantPreviews(lines);
        card.repaint();
        // The keyboard to the first icon as it reads, top left, wherever the icons were put.
        if(!same&&restored==0&&naming==null&&!end.id.equals(nameNext))SwingUtilities.invokeLater(()->{if(albumShown&&!album.pictures.isEmpty()){focusPicture(0);return;}
            DesktopHome.Tile first=grid.first();if(first!=null)first.requestFocusInWindow();else if(plus.isVisible())plus.requestFocusInWindow();});
        if(end.id.equals(nameNext)){nameNext=null;startNaming();}
    }

    /** Whether the card shows an album now. */
    boolean albumShown;
    /** The album, or the folder's grid alone, in the card's scroll; the grid shown again for a folder that is not one. */
    private void asAlbum(boolean on) {
        if(on==albumShown&&scroll.getViewport().getView()==(on?albumView:grid))return;
        albumShown=on;
        if(on)albumView.others(grid,true);else{grid.setVisible(true);album.fill(List.of());}
        scroll.setViewportView(on?albumView:grid);scroll.getViewport().setOpaque(false);
        scroll.revalidate();scroll.repaint();
    }
    /** A square clicked: its picture large, with the rest of the album either side of it. */
    private void openPicture(int at){DesktopAlbum.open(pad,id(),album.pictures,at);}
    /** The keyboard to one of the album's squares: the first as it opens, the one last shown large as the viewer closes. */
    void focusPicture(int at) {
        for(Component one:album.getComponents())if(one instanceof DesktopAlbum.Square square&&square.at==at){square.requestFocusInWindow();return;}
    }

    /** Shared with me's first part, under the bar: what waits for an answer, a line each (decision 109). Empty, not shown. */
    final JPanel waits=new JPanel(new BorderLayout());
    /** The lines in it as last drawn, for a test to read. */
    List<NoteStore.Branch> asking=List.of();
    /** How tall the part may grow before it scrolls: three lines and a half, so the files under it still show. */
    private static final int WAITS_TALL=212;

    /**
     * Waiting for you (the owner, 2026-10-06: "it should go in Shared with me, and there I should have an accept or refuse";
     * decision 109): its heading, then each thing that waits, its icon, its name, who it is from and the rights they gave,
     * and Refuse and Accept side by side, Accept the primary one. Not drawn where nothing waits.
     */
    private void waiting(List<NoteStore.Branch> lines) {
        asking=lines;waits.removeAll();
        if(lines.isEmpty()){waits.setVisible(false);waits.revalidate();return;}
        JPanel list=DesktopUi.column();
        for(NoteStore.Branch one:lines) {
            JLabel face=new JLabel(DesktopHome.faceIcon(()->one,32,()->pad.usual));face.getAccessibleContext().setAccessibleName("");
            JPanel words=DesktopUi.column();
            DesktopUi.Text name=DesktopUi.body(one.name==null||one.name.isBlank()?"Untitled":one.name);
            DesktopUi.add(words,name);DesktopUi.add(words,DesktopUi.quiet(one.detail));
            JPanel left=new JPanel(new BorderLayout(10,0));left.setOpaque(false);
            JPanel faceMiddle=new JPanel(new GridBagLayout());faceMiddle.setOpaque(false);faceMiddle.add(face);left.add(faceMiddle,BorderLayout.WEST);
            JPanel wordsMiddle=new JPanel(new GridBagLayout());wordsMiddle.setOpaque(false);
            GridBagConstraints at=new GridBagConstraints();at.anchor=GridBagConstraints.WEST;at.weightx=1;at.fill=GridBagConstraints.HORIZONTAL;wordsMiddle.add(words,at);
            left.add(wordsMiddle);
            JButton refuse=DesktopUi.danger(FirstShare.REFUSE,()->pad.refuseWaiting(one)),accept=DesktopUi.primary(FirstShare.ACCEPT,()->pad.acceptWaiting(one));
            refuse.getAccessibleContext().setAccessibleName(Say.t("Refuse {0}",one.name));accept.getAccessibleContext().setAccessibleName(Say.t("Accept {0}",one.name));
            JPanel line=DesktopUi.row(left,DesktopUi.actions(refuse,accept));line.setName("waiting "+one.name);
            list.add(line);
        }
        JPanel part=DesktopUi.column();part.setBorder(BorderFactory.createEmptyBorder(0,10,8,10));
        DesktopUi.add(part,DesktopUi.heading(FirstShare.WAITING));DesktopUi.gap(part,4);
        JScrollPane rows=DesktopUi.scrolling(list);rows.putClientProperty("ground",DesktopUi.PAPER);
        // As tall as its lines, up to three and a half of them; past that it scrolls, and the files under it stay in sight.
        rows.setPreferredSize(new Dimension(10,Math.min(WAITS_TALL,list.getPreferredSize().height+4)));
        DesktopUi.add(part,rows);
        // Then a thin line, and what was shared with you and accepted under it.
        JSeparator under=new JSeparator();under.setForeground(DesktopUi.LINE);DesktopUi.gap(part,6);DesktopUi.add(part,under);
        waits.add(part);waits.setVisible(true);waits.revalidate();waits.repaint();
    }

    /** What an empty card says: what to do, or where things come from. */
    private static String nothingYet(NoteStore.Branch.Kind kind) {
        return switch(kind) {
            case FAVOURITES -> "Every favourite is in the dock.";
            case ARCHIVE -> "Nothing archived. Archive a note or a folder from its menu, or carry it onto the Archive.";
            case BIN -> "The bin is empty.";
            case TOOLS -> "Everything is on Home. Right-click the archive, the bin, Temp or Recent to keep it in Tools.";
            case TEMP -> "Nothing temporary. Carry a note onto Temp, or choose Temporary… in its menu.";
            case RECENT -> "Nothing opened lately.";
            case SHARED -> "Nothing shared with you yet. A file somebody shares with you shows here.";
            default -> "Nothing in it yet. Click + to add a note or a folder, or drop files here.";
        };
    }

    /** Whether the trail is the one that was read: the reader may have gone in or out of the card since. */
    private boolean same(List<NoteStore.Branch> path) {
        if(path.size()!=trail.size())return false;
        for(int at=0;at<path.size();at++)if(!path.get(at).id.equals(trail.get(at).id))return false;
        return true;
    }

    /**
     * The card's bar: ‹ and the collection it is in, where it is inside another; its name, clicked to rename it; its
     * mark; and its ⋯, the collection's own menu. A place's card has its name and nothing to rename or ask - but the
     * bin's ⋯, which empties it.
     */
    /** The card's ‹ and the collection it is in, where it is inside another: held on while carrying, the card goes up. */
    JButton back;

    private void bar(NoteStore.Branch end) {
        head.removeAll();back=null;
        boolean place=Grid.place(end.kind);
        // The two sides as wide as each other, so the name stands in the middle of the card.
        JPanel left=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0)),right=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
        left.setOpaque(false);right.setOpaque(false);
        if(trail.size()>1) {
            String above=trail.get(trail.size()-2).name;
            JButton back=new JButton("‹  "+(above==null||above.isBlank()?Say.t("Untitled"):above));
            back.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            back.setFont(DesktopUi.BODY.deriveFont(13f));back.setForeground(DesktopUi.QUIET);back.setFocusPainted(false);
            back.setToolTipText(Say.t("Back to {0} (Esc)",above));back.getAccessibleContext().setAccessibleName(Say.t("Back to {0}",above));
            back.addActionListener(e->up());left.add(back);
            this.back=back;
        }
        // Temp too: what is in it goes to other devices, so its card says whether something waits, and its mark sends it.
        NoteStore.Branch markOn=end.kind==NoteStore.Branch.Kind.TEMP?end:place?null:thing;
        if(markOn!=null){SyncMark mark=pad.marks.get(markOn.id);
            if(mark!=null){NoteStore.Branch about=markOn;JLabel ring=DesktopMark.button(mark,20,true,()->pad.markClicked(about,mark));right.add(ring);}}
        // Every card's ⋯, a place's as a folder's at any depth: the very menu a right-click on it opens (the owner, 2026-10-04:
        // "the Temp folder and all other folders should have the 3 dots menu for contextual settings, just as the right
        // click"; decision 98). A place's is its menu on Home; a folder's its own.
        java.util.function.Supplier<JPopupMenu> menu=cardMenu(end);
        if(menu!=null) {
            JButton more=new JButton(Desktop.dots());
            more.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            more.setFocusPainted(false);more.setToolTipText(Say.t("Menu"));more.getAccessibleContext().setAccessibleName(Say.t("Menu"));
            more.addActionListener(e->menu.get().show(more,0,more.getHeight()));
            right.add(more);
        }
        int side=Math.max(Math.max(left.getPreferredSize().width,right.getPreferredSize().width),120);
        left.setPreferredSize(new Dimension(side,left.getPreferredSize().height));right.setPreferredSize(new Dimension(side,right.getPreferredSize().height));
        JPanel l=new JPanel(new GridBagLayout());l.setOpaque(false);l.add(left);JPanel r=new JPanel(new GridBagLayout());r.setOpaque(false);r.add(right);
        head.add(l,BorderLayout.WEST);head.add(r,BorderLayout.EAST);
        // A place's own name in the language in use, as its tile on Home says it: the Bin open in French said "Bin" (the owner,
        // 2026-10-30; decision 291). A folder's name is the owner's own and is never looked up.
        String said=place?Say.t(end.name):DesktopHome.named(thing!=null?thing:end);
        JLabel name=new JLabel(said,SwingConstants.CENTER);name.setFont(DesktopUi.BODY.deriveFont(Font.BOLD,18f));name.setForeground(DesktopUi.INK);
        name.setBorder(BorderFactory.createEmptyBorder(8,0,8,0));
        if(!place) {
            name.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));name.setToolTipText(Say.t("Click to rename (F2)"));
            name.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e))startNaming();}});
        }
        name.getAccessibleContext().setAccessibleName(place?said:Say.t("The folder {0}",said));
        if(place) {
            // A place's own face before its name, as a collection's is (the owner, 2026-10-03: "their icon displayed at the top
            // beside the name just like other assets").
            JLabel glyph=new JLabel(DesktopHome.faceIcon(()->end,FACE,()->pad.usual));glyph.getAccessibleContext().setAccessibleName("");
            JPanel named=new JPanel(new GridBagLayout());named.setOpaque(false);
            GridBagConstraints at=new GridBagConstraints();at.insets=new Insets(0,0,0,8);named.add(glyph,at);at.insets=new Insets(0,0,0,0);named.add(name,at);
            head.add(named);head.revalidate();head.repaint();return;
        }
        if(thing==null){head.add(name);head.revalidate();head.repaint();return;}
        // Before its name, the face it wears on Home, as a note's is before its title: a click chooses another.
        JButton face=new JButton(DesktopHome.faceIcon(()->thing,FACE,()->pad.usual));
        face.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        face.setMargin(new Insets(2,2,2,2));face.setFocusPainted(false);face.setToolTipText(Say.t("Change its icon"));
        face.getAccessibleContext().setAccessibleName(Say.t("The folder's icon: choose another"));
        face.addActionListener(e->{if(thing!=null)DesktopIconPicker.open(pad,thing);});
        JPanel named=new JPanel(new GridBagLayout());named.setOpaque(false);
        GridBagConstraints at=new GridBagConstraints();at.insets=new Insets(0,0,0,8);named.add(face,at);at.insets=new Insets(0,0,0,0);named.add(name,at);
        head.add(named);
        head.revalidate();head.repaint();
    }

    /** The menu the card's ⋯ opens, the one a right-click on what the card is opens; null where there is none. */
    java.util.function.Supplier<JPopupMenu> cardMenu(NoteStore.Branch end) {
        if(!Grid.place(end.kind)){NoteStore.Branch about=thing;return about==null?null:()->pad.thingMenu(about);}
        return pad.home==null?null:()->withoutOpen(pad.home.menuFor(end));
    }
    /**
     * The place's menu less its Open, which in its own open card does nothing (the owner, 2026-10-11: "we should only present
     * elements that have a function"), and the line under it.
     */
    static JPopupMenu withoutOpen(JPopupMenu menu) {
        if(menu==null||menu.getComponentCount()==0)return menu;
        if(menu.getComponent(0) instanceof JMenuItem first&&"Open".equals(DesktopMenus.words(first))) {
            menu.remove(0);
            if(menu.getComponentCount()>0&&menu.getComponent(0) instanceof JSeparator)menu.remove(0);
        }
        return menu;
    }

    /** A colour chosen for the collection while its card is up: the card takes it at once, as the page does. */
    void painted(){if(card!=null)card.repaint();}
    /** A strength set for the collection whose card is up, or for something on it: the card is drawn at it at once (decision 107). */
    void toned(String id,int step){if(thing!=null&&thing.id.equals(id))thing.tone=step;if(card!=null)card.repaint();}

    /** Home darker while a thing carried out of the card would come up a level there. */
    void lit(boolean on){if(lit!=on){lit=on;repaint();}}

    // ---- the name, typed where it is ----------------------------------------------------------------------------------

    /** The name becomes the field it already looks like, chosen so typing replaces it. Enter keeps it, Esc leaves it as it was. */
    void startNaming() {
        if(naming!=null||thing==null||listing())return;
        JTextField field=new JTextField(thing.name);field.setFont(DesktopUi.BODY.deriveFont(Font.BOLD,18f));field.setHorizontalAlignment(SwingConstants.CENTER);
        field.getAccessibleContext().setAccessibleName(Say.t("Name of the folder"));field.setToolTipText(Say.t("Type a name, then Enter"));
        naming=field;
        Component was=((BorderLayout)head.getLayout()).getLayoutComponent(BorderLayout.CENTER);if(was!=null)head.remove(was);
        JPanel holder=new JPanel(new GridBagLayout());holder.setOpaque(false);
        GridBagConstraints fill=new GridBagConstraints();fill.fill=GridBagConstraints.HORIZONTAL;fill.weightx=1;fill.insets=new Insets(4,0,4,0);holder.add(field,fill);
        head.add(holder);head.revalidate();head.repaint();
        field.addActionListener(e->finishNaming(true));
        // Esc here is the field's: it leaves the name as it was, and the card stays up.
        field.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"),"cancel");
        field.getActionMap().put("cancel",new AbstractAction(){public void actionPerformed(ActionEvent e){finishNaming(false);}});
        field.addFocusListener(new FocusAdapter(){public void focusLost(FocusEvent e){if(!e.isTemporary())finishNaming(true);}});
        pad.status.setToolTipText(null);pad.status.setText(Say.t("Type a name for the folder, then Enter"));
        SwingUtilities.invokeLater(()->{field.requestFocusInWindow();field.selectAll();});
    }

    /** The name kept, if it changed and is not empty, one Undo from what it was; or left as it was. */
    private void finishNaming(boolean keep) {
        JTextField field=naming;if(field==null||thing==null)return;
        naming=null;
        String was=thing.name==null?"":thing.name,now=field.getText().trim();
        NoteStore.Branch about=thing;
        bar(last());
        if(!keep||now.isEmpty()||now.equals(was)){pad.status.setText(" ");home.refreshIfStale();return;}
        thing=new NoteStore.Branch(about.kind,about.id,about.parent,now,about.detail,0,0,true,about.colour);thing.icon=about.icon;thing.image=about.image;
        trail.set(trail.size()-1,step(thing));bar(last());
        pad.disk.submit(()->{pad.store.renameCollection(about.id,now);return null;},done->{
            pad.status.setText(Say.t("Renamed to {0}",now));
            // Only where there was a name before, as on the phone: back to a made-up one is no undo.
            if(!was.isBlank()&&!was.equals(NoteStore.UNTITLED))pad.canUndo(was,()->{pad.store.renameCollection(about.id,was);return null;});
            pad.refresh();
        },pad::failed);
    }
}
