// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.awt.*;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.Document;
import javax.swing.text.Element;

/**
 * Pictures in the writing on the PC (decision 353, docs/PICTURES.md); not to be confused with {@link DesktopPictures}, which
 * makes pictures smaller as they are kept. A picture is a line of the tab's words in the form
 * Markdown uses for one ({@link PictureLines}); where its file is one of the open note's pictures, the page's line view
 * ({@link FlushMarks}) gives that line the height of the picture, as whole ruled lines, and the page ({@link Desktop.Paper})
 * draws the picture over it. Any other line stays words, so nothing is ever hidden.
 *
 * <p>The pictures are read through the lock as every attached file is ({@link DesktopFiles#copyOut}), on a thread of their
 * own, never on the one the note's saves wait on; made small once to at most {@link #MOST} pixels wide, then once more at the
 * size drawn, and kept while the note is open. Every change to the words goes through the page's own document, as typing
 * does: saved, sent and taken back with Ctrl+Z as any edit is.
 */
final class DesktopPictureLines {
    /** The room before a picture, where the cursor stands before it; and above and under it, inside its lines. */
    static final int SIDE=3,PAD=4;
    /** The widest a picture is kept in memory, in pixels: wider than any page it is drawn on. */
    static final int MOST=1600;

    private final Desktop app;
    private final Desktop.Paper page;
    /** The note whose pictures these are, or null. */
    private String note;
    /** Bumped when another note is shown: what was being read for the one before is let go. */
    private int generation;
    /** The open note's files by id, and those of them that are pictures this PC can draw. Read and changed on the event thread only. */
    private Map<String,NoteStore.Held> files=Map.of();
    private final Set<String> ids=new HashSet<>();
    /** Each picture as read (at most MOST wide), its own size, and the copies made at the sizes drawn. */
    private final Map<String,BufferedImage> whole=new HashMap<>();
    private final Map<String,Dimension> natural=new HashMap<>();
    private final Map<String,BufferedImage> sized=new HashMap<>();
    /** Being read, could not be read (shown as words then), being made at a size. */
    private final Set<String> loading=new HashSet<>(),broken=new HashSet<>(),scaling=new HashSet<>();
    /** The line of the picture chosen with a click, drawn with an outline, or -1. */
    private int chosen=-1;
    /** The menu of the picture chosen, while it is open. */
    private JPopupMenu menuNow;
    /** While these rules change the words themselves: not a change that lets go of the picture chosen. */
    private boolean applying;
    /** Where the cursor was, to know which way it was going when it lands inside a picture's words. */
    private int lastDot;
    private boolean snapping;

    private static final ExecutorService READING=Executors.newSingleThreadExecutor(work->{
        Thread one=new Thread(work,"mininotes-pictures");one.setDaemon(true);one.setPriority(Thread.NORM_PRIORITY-1);return one;});

    /** A picture line where it is on the page: the picture, its line, where the line begins and where its words end. */
    record Spot(PictureLines.Picture picture,int line,int from,int to){}

    DesktopPictureLines(Desktop app) {
        this.app=app;this.page=app.page;
        page.pictures=this;
        keys();pointer();caret();
        DocumentListener changed=new DocumentListener(){
            public void insertUpdate(DocumentEvent e){edited();}
            public void removeUpdate(DocumentEvent e){edited();}
            public void changedUpdate(DocumentEvent e){}
        };
        page.getDocument().addDocumentListener(changed);
        page.addPropertyChangeListener("document",e->{
            if(e.getOldValue() instanceof Document was)was.removeDocumentListener(changed);
            if(e.getNewValue() instanceof Document now)now.addDocumentListener(changed);
        });
    }

    /** Words changed by anything but these rules: the picture chosen is let go, its line may have moved. */
    private void edited(){if(!applying&&chosen>=0){chosen=-1;page.repaint();}}

    // ---- the note's pictures ------------------------------------------------------------------------------------------

    /**
     * The note shown, and its files read again (see DesktopFileCards.show, which every change to a note's files comes
     * through): a picture line is drawn as a picture only where its file is one of the note's pictures.
     */
    void show(String shown) {
        if(!Objects.equals(shown,note)) {
            note=shown;generation++;
            files=Map.of();ids.clear();whole.clear();natural.clear();sized.clear();loading.clear();broken.clear();scaling.clear();
            chosen=-1;menuNow=null;
            FlushMarks.again(page);
        }
        if(shown==null||app.store==null)return;
        int now=generation;
        app.disk.submit(()->app.store.notAway(app.store.filesOf(NoteStore.Branch.Kind.PAGE,shown)),given->{
            if(now!=generation)return;
            Map<String,NoteStore.Held> by=new HashMap<>();Set<String> pictures=new HashSet<>();
            for(NoteStore.Held one:given){by.put(one.id,one);if(DesktopFileCards.picture(one))pictures.add(one.id);}
            files=by;
            if(!pictures.equals(ids)){ids.clear();ids.addAll(pictures);if(chosen>=0&&spot(chosen)==null)chosen=-1;FlushMarks.again(page);boxes();}
        },failed->{/* the lines stay words until the files are read again */});
    }

    /** The boxes that hold a picture are drawn again (decision 375, DesktopSheet): which files are pictures, or a picture's size, changed. */
    private void boxes(){if(app.blank!=null)app.blank.again();}

    /** A file just kept with the open note: one of its pictures from now, before the note's files are read again. */
    void known(NoteStore.Held file) {
        Map<String,NoteStore.Held> by=new HashMap<>(files);by.put(file.id,file);files=by;
        if(DesktopFileCards.picture(file))ids.add(file.id);
    }

    /** Whether a file of the open note is one of its pictures this PC draws in the writing. */
    boolean shows(String id){return id!=null&&ids.contains(id)&&!broken.contains(id);}

    /** A line read as a picture, drawn as one: its file is one of the note's pictures, and could be read. Null where it is words. */
    PictureLines.Picture shown(PictureLines.Picture parsed) {
        if(parsed==null||!shows(parsed.id))return null;
        if(!whole.containsKey(parsed.id))load(parsed.id);
        return parsed;
    }

    /** The ids of the files whose pictures are in some words: the note's files list says "in the text" by them. */
    static Set<String> inText(String body) {
        // Those in boxes too (decision 375): the shared rule, one with the phone.
        return new HashSet<>(PicturePage.inText(body));
    }

    /** A picture's own size once it is read, or null: a picture in a box is sized from it (decision 375, DesktopSheet). */
    Dimension natural(String id){return natural.get(id);}

    /** One of the note's files opened as its card opens it: for a picture in a box. */
    void openFile(String id) {
        NoteStore.Held file=files.get(id);
        if(file!=null)DesktopOpening.open(app,file);
    }

    // ---- sizes ----------------------------------------------------------------------------------------------------------

    /**
     * The size a picture is drawn at on a page this wide: its width percent of the page, or the picture's own width where
     * that is smaller (PICTURES.md: "as wide as the page (or as wide as the picture, when it is smaller)"), and no taller
     * than {@link PictureLines#tallest} of the page (one rule with the phone). Before it is read: a frame of the width, a little shorter than wide.
     */
    Dimension drawn(PictureLines.Picture p,int pageWidth) {
        int room=Math.max(16,pageWidth-2*SIDE),wide=Math.max(16,room*p.width/100);
        Dimension own=natural.get(p.id);
        if(own==null)return new Dimension(wide,Math.max(16,Math.min(160,wide*9/16)));
        int w=Math.min(wide,Math.max(1,own.width));
        int h=Math.max(1,(int)Math.round((double)w*own.height/Math.max(1,own.width)));
        int tallest=PictureLines.tallest(room);
        if(h>tallest){w=Math.max(1,(int)Math.round((double)w*tallest/h));h=tallest;}
        return new Dimension(w,h);
    }

    /** How many ruled lines a picture's line takes: as many as its height needs, with a little room above and under it. */
    int rows(PictureLines.Picture p,int pageWidth,int lineHeight) {
        int line=Math.max(1,lineHeight);
        return Math.max(1,(int)Math.ceil((drawn(p,pageWidth).height+2.0*PAD)/line));
    }

    /** Where the cursor stands after a picture, from the line's left. */
    int right(PictureLines.Picture p,int pageWidth){return SIDE+drawn(p,pageWidth).width+2;}

    /** The middle of a picture, from the line's left: a click before it puts the cursor before the picture, after it after. */
    int middle(PictureLines.Picture p,int pageWidth){return SIDE+drawn(p,pageWidth).width/2;}

    // ---- where the pictures are on the page -----------------------------------------------------------------------------

    /** The picture line a place in the words is on, drawn as a picture, or null. */
    Spot spotAt(int offset) {
        if(ids.isEmpty())return null;
        Document doc=page.getDocument();Element root=doc.getDefaultRootElement();
        return spot(root.getElementIndex(Math.max(0,Math.min(offset,doc.getLength()))));
    }

    /** The picture on one line of the page, drawn as a picture, or null where that line is words. */
    Spot spot(int index) {
        if(ids.isEmpty())return null;
        Document doc=page.getDocument();Element root=doc.getDefaultRootElement();
        if(index<0||index>=root.getElementCount())return null;
        Element line=root.getElement(index);
        int from=line.getStartOffset(),to=Math.min(doc.getLength(),line.getEndOffset());
        String words;
        try{words=doc.getText(from,Math.max(0,to-from));}catch(BadLocationException gone){return null;}
        if(words.endsWith("\n"))words=words.substring(0,words.length()-1);
        if(!words.startsWith(PictureLines.OPEN))return null;
        PictureLines.Picture p=shown(PictureLines.parse(words));
        if(p==null)return null;
        int end=from+words.length();
        if(words.endsWith("\r"))end--;
        return new Spot(p,index,from,end);
    }

    /** Where a picture is drawn on the page, or null before the page is laid out. */
    Rectangle bounds(Spot s) {
        try {
            Rectangle2D r=page.modelToView2D(s.from());
            if(r==null)return null;
            Dimension d=drawn(s.picture(),page.laidOutWidth());
            return new Rectangle((int)Math.round(r.getX())+SIDE,(int)Math.round(r.getY())+PAD,d.width,d.height);
        } catch(BadLocationException notLaidOut){return null;}
    }

    /** The picture under a point of the page, or null: on the picture itself, not beside it. */
    Spot pictureAt(Point at) {
        if(ids.isEmpty())return null;
        int near;
        try{near=page.viewToModel2D(at);}catch(RuntimeException notLaidOut){return null;}
        if(near<0)return null;
        Spot s=spotAt(near);
        Rectangle b=s==null?null:bounds(s);
        return b!=null&&b.contains(at)?s:null;
    }

    /**
     * Which side of a picture the cursor is on: -1 before it, 1 after it, 0 on words. Words typed there go on a line of their
     * own (see Desktop.Paper.replaceSelection): on the picture's line they would turn it into words.
     */
    int side(int caret) {
        Spot s=spotAt(caret);
        if(s==null)return 0;
        return caret==s.from()?-1:caret==s.to()?1:0;
    }

    // ---- drawn ------------------------------------------------------------------------------------------------------------

    /**
     * The pictures in view drawn over their lines, after everything else on the page: chosen, with an outline; inside what is
     * chosen of the words, washed as chosen words are. A picture not read yet is a quiet frame until it is.
     */
    void paint(Graphics original) {
        if(ids.isEmpty())return;
        Rectangle view=page.getVisibleRect(),clip=original.getClipBounds(),area=clip==null?view:view.intersection(clip);
        if(area.isEmpty())return;
        int first,last;
        try {
            first=page.viewToModel2D(new Point(area.x,area.y));
            last=page.viewToModel2D(new Point(area.x+area.width,area.y+area.height));
        } catch(RuntimeException notLaidOut){return;}
        Element root=page.getDocument().getDefaultRootElement();
        int a=root.getElementIndex(Math.max(0,first)),b=root.getElementIndex(Math.max(0,last));
        Graphics2D g=(Graphics2D)original.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int chosenFrom=Math.min(page.getSelectionStart(),page.getSelectionEnd()),chosenTo=Math.max(page.getSelectionStart(),page.getSelectionEnd());
            for(int i=Math.min(a,b);i<=Math.max(a,b);i++) {
                Spot s=spot(i);if(s==null)continue;
                Rectangle at=bounds(s);
                if(at==null||!at.intersects(area))continue;
                BufferedImage picture=image(s.picture().id,at.width,at.height);
                if(picture==null) {
                    g.setColor(DesktopUi.LINE);g.drawRoundRect(at.x,at.y,at.width-1,at.height-1,8,8);
                } else g.drawImage(picture,at.x,at.y,at.width,at.height,null);
                if(chosenTo>chosenFrom&&chosenFrom<=s.from()&&chosenTo>=s.to()) {
                    Color c=page.getSelectionColor();
                    g.setColor(new Color(c.getRed(),c.getGreen(),c.getBlue(),110));g.fillRect(at.x,at.y,at.width,at.height);
                }
                if(i==chosen) {
                    g.setColor(Desktop.ACCENT);g.setStroke(new BasicStroke(2f));
                    g.drawRoundRect(at.x-2,at.y-2,at.width+3,at.height+3,6,6);
                }
            }
        } finally{g.dispose();}
    }

    /**
     * A picture at the size it is drawn: made at that size off the event thread, the whole one drawn smaller by the graphics
     * meanwhile. Null while it is read.
     */
    BufferedImage image(String id,int w,int h) {
        BufferedImage big=whole.get(id);
        if(big==null){load(id);return null;}
        if(big.getWidth()==w&&big.getHeight()==h)return big;
        String key=id+"@"+w+"x"+h;
        BufferedImage made=sized.get(key);
        if(made!=null)return made;
        if(scaling.add(key)) {
            int now=generation;
            READING.execute(()->{
                BufferedImage small;
                try{small=scaled(big,w,h);}catch(Throwable tooBig){small=null;}
                BufferedImage done=small;
                SwingUtilities.invokeLater(()->{
                    scaling.remove(key);
                    if(now!=generation||done==null)return;
                    if(sized.size()>48)sized.clear();
                    sized.put(key,done);page.repaint();
                });
            });
        }
        return big;
    }

    /** A picture read through the lock, off the event thread, then every line measured again. One that cannot be read stays words. */
    private void load(String id) {
        if(whole.containsKey(id)||broken.contains(id)||!loading.add(id))return;
        NoteStore.Held file=files.get(id);int now=generation;
        READING.execute(()->{
            BufferedImage got=null;Dimension size=null;
            try {
                if(file==null||file.bytes<=Attachment.LIMIT) {
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    DesktopFiles.copyOut(app.context,app.store.fileFor(id).toPath(),bytes);
                    byte[] raw=bytes.toByteArray();
                    // Read as an album reads one (DesktopAlbum.large): about the size needed, never a phone's whole 4000 pixels,
                    // and turned as its camera said.
                    int[] measured=DesktopPictures.PAINTER.size(raw);
                    BufferedImage opened=measured==null?null:DesktopAlbum.large(raw,MOST,MOST);
                    if(opened!=null) {
                        boolean turned=DesktopPictures.PAINTER.turn(raw)>=5;
                        size=new Dimension(turned?measured[1]:measured[0],turned?measured[0]:measured[1]);
                        got=opened.getWidth()>MOST?scaled(opened,MOST,(int)Math.max(1,Math.round((double)opened.getHeight()*MOST/opened.getWidth()))):opened;
                    }
                }
            } catch(Throwable unreadable){got=null;}
            BufferedImage read=got;Dimension own=size;
            SwingUtilities.invokeLater(()->{
                if(now!=generation)return;
                loading.remove(id);
                if(read==null||own==null)broken.add(id);else{whole.put(id,read);natural.put(id,own);}
                FlushMarks.again(page);boxes();
            });
        });
    }

    /** A picture made smaller in halves, then to the size: one step from large to small leaves it rough. */
    static BufferedImage scaled(BufferedImage from,int w,int h) {
        BufferedImage now=from;int cw=from.getWidth(),ch=from.getHeight();
        while(cw/2>=w&&ch/2>=h){cw/=2;ch/=2;now=step(now,cw,ch);}
        return step(now,Math.max(1,w),Math.max(1,h));
    }
    private static BufferedImage step(BufferedImage from,int w,int h) {
        BufferedImage to=new BufferedImage(Math.max(1,w),Math.max(1,h),from.getColorModel().hasAlpha()?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
        Graphics2D g=to.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(from,0,0,to.getWidth(),to.getHeight(),null);g.dispose();
        return to;
    }

    // ---- the words changed ------------------------------------------------------------------------------------------------

    /**
     * An edit made by these rules put on the page through its own document, only the letters that change, as typing would:
     * the note saved and sent as after any edit, who wrote the rest kept, and Ctrl+Z taking it back.
     */
    void apply(PictureLines.Edit edit) {
        if(edit==null)return;
        String was=page.getText(),now=edit.text;
        int same=0,most=Math.min(was.length(),now.length());
        while(same<most&&was.charAt(same)==now.charAt(same))same++;
        int tail=0;
        while(tail<most-same&&was.charAt(was.length()-1-tail)==now.charAt(now.length()-1-tail))tail++;
        Document doc=page.getDocument();
        applying=true;
        try {
            if(was.length()-same-tail>0)doc.remove(same,was.length()-same-tail);
            if(now.length()-same-tail>0)doc.insertString(same,now.substring(same,now.length()-tail),null);
        } catch(BadLocationException moved){return;}
        finally{applying=false;}
        page.setCaretPosition(Math.max(0,Math.min(edit.caret,doc.getLength())));
    }

    /**
     * Pictures just kept with the open note put in its words where the cursor was (PICTURES.md: "the picture comes where the
     * cursor is, on a line of its own"), one under the other, each saying its file's name without its ending.
     */
    void put(List<NoteStore.Held> kept,int at) {
        if(kept==null||kept.isEmpty()||!page.isEditable())return;
        int caret=Math.max(0,Math.min(at,page.getDocument().getLength()));
        for(NoteStore.Held file:kept) {
            if(!PictureLines.isId(file.id))continue;
            known(file);
            PictureLines.Edit edit=PictureLines.insert(page.getText(),caret,new PictureLines.Picture(PictureLines.wordsFor(file.name),file.id,PictureLines.WHOLE));
            apply(edit);caret=edit.caret;
        }
        FlushMarks.again(page);
    }

    // ---- the keys -----------------------------------------------------------------------------------------------------------

    /** Backspace just after a picture, or Delete just before it, takes it out of the text (PictureLines.backspace, delete). */
    private void keys() {
        ActionMap map=page.getActionMap();
        Action back=map.get(DefaultEditorKit.deletePrevCharAction),ahead=map.get(DefaultEditorKit.deleteNextCharAction);
        if(back!=null)map.put(DefaultEditorKit.deletePrevCharAction,new AbstractAction(){
            public void actionPerformed(ActionEvent e){if(!took(true))back.actionPerformed(e);}
        });
        if(ahead!=null)map.put(DefaultEditorKit.deleteNextCharAction,new AbstractAction(){
            public void actionPerformed(ActionEvent e){if(!took(false))ahead.actionPerformed(e);}
        });
    }

    /** Backspace or Delete next to a picture drawn as one, done by the shared rules; false where the key does as usual. */
    boolean took(boolean backward) {
        if(!page.isEditable()||page.below()>0||ids.isEmpty()||page.getSelectionStart()!=page.getSelectionEnd())return false;
        int caret=page.getCaretPosition();
        int k=page.getDocument().getDefaultRootElement().getElementIndex(caret);
        if(spot(k)==null&&spot(backward?k-1:k+1)==null)return false;
        String text=page.getText();
        PictureLines.Edit edit=backward?PictureLines.backspace(text,caret):PictureLines.delete(text,caret);
        if(edit==null)return false;
        boolean out=edit.line<0&&!edit.text.equals(text);
        apply(edit);
        if(out)filesSay();
        return true;
    }

    /**
     * The cursor never stays inside a picture's words, which are not drawn: landing there (an arrow key), it goes on past
     * the picture the way it was going.
     */
    private void caret() {
        page.addCaretListener(e->{
            int dot=e.getDot(),was=lastDot;lastDot=dot;
            if(snapping||applying||dot!=e.getMark()||ids.isEmpty())return;
            Spot s=spotAt(dot);
            if(s==null||dot<=s.from()||dot>=s.to())return;
            int to=dot>=was?s.to():s.from();
            SwingUtilities.invokeLater(()->{
                if(page.getCaretPosition()!=dot||page.getSelectionStart()!=page.getSelectionEnd())return;
                snapping=true;
                try{page.setCaretPosition(Math.min(to,page.getDocument().getLength()));lastDot=page.getCaretPosition();}
                finally{snapping=false;}
            });
        });
    }

    // ---- chosen with a click -------------------------------------------------------------------------------------------------

    /** A click on a picture chooses it: an outline, and what can be done with it under it. A press anywhere else lets it go. */
    private void pointer() {
        MouseAdapter pointer=new MouseAdapter(){
            Point pressed;Spot on;
            @Override public void mouseMoved(MouseEvent e){if(pictureAt(e.getPoint())!=null)page.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));}
            @Override public void mousePressed(MouseEvent e) {
                pressed=e.getPoint();
                on=SwingUtilities.isLeftMouseButton(e)&&!e.isShiftDown()&&e.getClickCount()==1?pictureAt(pressed):null;
                if(on==null&&chosen>=0){chosen=-1;page.repaint();}
            }
            @Override public void mouseReleased(MouseEvent e) {
                Spot was=on;on=null;
                if(was==null||pressed==null||pressed.distance(e.getPoint())>4)return;
                Spot now=pictureAt(e.getPoint());
                if(now!=null&&now.line()==was.line())choose(now);
            }
        };
        page.addMouseListener(pointer);page.addMouseMotionListener(pointer);
    }

    /** The line of the picture chosen, or -1. */
    int chosen(){return chosen;}

    /** The menu of the picture chosen, while it is open. */
    JPopupMenu menuNow(){return menuNow;}

    /**
     * A picture chosen: its outline, and under it Open, Smaller, Larger, Move up, Move down and Remove from the text (PICTURES.md);
     * on a note only read, Open alone does anything.
     */
    void choose(Spot s) {
        Rectangle at=bounds(s);
        if(at==null)return;
        chosen=s.line();page.repaint();
        boolean writes=page.isEditable();
        int lines=page.getDocument().getDefaultRootElement().getElementCount();
        JPopupMenu menu=new JPopupMenu();menu.setName("pictureMenu");
        JMenuItem open=DesktopMenus.item("Open");open.addActionListener(e->open(s));menu.add(open);
        menu.addSeparator();
        JMenuItem smaller=DesktopMenus.item("Smaller");smaller.setEnabled(writes&&s.picture().width>PictureLines.THIRD);smaller.addActionListener(e->wider(s,false));menu.add(smaller);
        JMenuItem larger=DesktopMenus.item("Larger");larger.setEnabled(writes&&s.picture().width<PictureLines.WHOLE);larger.addActionListener(e->wider(s,true));menu.add(larger);
        JMenuItem up=DesktopMenus.item("Move up");up.setEnabled(writes&&s.line()>0);up.addActionListener(e->move(s,-1));menu.add(up);
        JMenuItem down=DesktopMenus.item("Move down");down.setEnabled(writes&&s.line()<lines-1);down.addActionListener(e->move(s,1));menu.add(down);
        menu.addSeparator();
        JMenuItem out=DesktopMenus.item("Remove from the text");out.setEnabled(writes);out.addActionListener(e->remove(s));menu.add(out);
        menu.addPopupMenuListener(new PopupMenuListener(){
            public void popupMenuWillBecomeVisible(PopupMenuEvent e){}
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                // Closed without choosing: the picture is let go. Chosen from, the line chosen next says what stays.
                SwingUtilities.invokeLater(()->{if(menuNow==menu){menuNow=null;chosen=-1;page.repaint();}});
            }
            public void popupMenuCanceled(PopupMenuEvent e){}
        });
        menuNow=menu;
        if(!page.isShowing())return;
        Rectangle view=page.getVisibleRect();
        int high=menu.getPreferredSize().height;
        int y=Math.max(view.y,Math.min(at.y+at.height+4,view.y+view.height-high));
        menu.show(page,at.x+8,y);
    }

    /** The picture on that line, if it is still the one chosen: the words may have changed under the menu. */
    private PictureLines.Picture still(Spot s,String text) {
        PictureLines.Picture p=PictureLines.at(text,s.line());
        return p!=null&&p.id.equals(s.picture().id)?p:null;
    }

    private void open(Spot s) {
        menuNow=null;chosen=-1;page.repaint();
        NoteStore.Held file=files.get(s.picture().id);
        if(file!=null)DesktopOpening.open(app,file);
    }

    /** Smaller or Larger: a third, half, the whole page's width. */
    void wider(Spot s,boolean larger) {
        if(!page.isEditable())return;
        String text=page.getText();PictureLines.Picture p=still(s,text);
        if(p==null)return;
        again(PictureLines.put(text,s.line(),larger?p.larger():p.smaller(),page.getCaretPosition()));
    }

    /** Move up or Move down a line. */
    void move(Spot s,int by) {
        if(!page.isEditable()||still(s,page.getText())==null)return;
        again(PictureLines.move(page.getText(),s.line(),by,page.getCaretPosition()));
    }

    /** Remove from the text: the picture stays among the note's files. */
    void remove(Spot s) {
        if(!page.isEditable()||still(s,page.getText())==null)return;
        PictureLines.Edit edit=PictureLines.remove(page.getText(),s.line());
        if(edit==null)return;
        menuNow=null;chosen=-1;
        apply(edit);page.repaint();
        filesSay();
    }

    /** An edit to a chosen picture made, and the picture still chosen where it is now, its menu under it again. */
    private void again(PictureLines.Edit edit) {
        if(edit==null)return;
        menuNow=null;
        apply(edit);
        chosen=edit.line;page.repaint();
        SwingUtilities.invokeLater(()->{
            Spot now=chosen<0?null:spot(chosen);
            if(now==null)return;
            Rectangle at=bounds(now);
            if(at!=null)page.scrollRectToVisible(at);
            choose(now);
        });
    }

    /** The note's files list says again which are "in the text". */
    private void filesSay(){if(app.fileCards!=null)app.fileCards.again();}
}
