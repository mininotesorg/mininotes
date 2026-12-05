// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.awt.*;
import java.awt.Point;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.*;

/**
 * The blank sheet on the PC (decision 352, docs/SHEET.md): the open tab's boxes, words written anywhere on the paper. The rules
 * are the shared {@link Boxes}; this is only how the PC shows them. Each box is a small text field lying on the page itself
 * (a child of it), so it scrolls with the page, at the page's font, size and ink; placed by {@link Boxes#place} from where
 * the page's own lines end. The page holds only the tab's page; the tab's words are put back together by {@link #text}.
 *
 * <p>Nothing here touches a tab with no box: {@link #text} is then the page itself and {@link #unchanged} is the page
 * against the tab's words, as the page was compared before (an ordinary note is written byte for byte as it was).
 *
 * <p>A box may hold a picture (decision 375; the owner, 2026-12-04: "We should also be able to past in box, images included"
 * and "When a picture is in a text box, we have to make sure that the text written in the note is moved around the picture"):
 * a box whose words are exactly a picture's line, the note having that file. It is drawn as the picture ({@link Shown}) at the
 * paper's left on its row, a third or half the page wide, and the page's words on the drawn lines beside it begin after it
 * ({@link #flow}, read by the page's line view, FlushMarks); the lines under its foot take the whole paper again.
 */
final class DesktopSheet implements DesktopFindBar.Sheet {
    private final Desktop d;
    private final Desktop.Paper page;
    /** The tab's words as last read, its page and its boxes then (to know whether anything changed), and its writers. */
    private String readText="",readPage="";
    private List<Boxes.Box> readBoxes=new ArrayList<>();
    private Writers readPageWho=Writers.none();
    /** The boxes on the page now, in their order. */
    private final List<One> boxes=new ArrayList<>();
    /** The page as the boxes' rows know it: each change to it moves them with its lines (Boxes.afterEdit). */
    private String lastPage="";
    /** While the page's words are put, not typed: the boxes do not move with them. */
    private boolean holding;
    /** The room kept between words and a box, and the narrowest a box may begin on a row, in line heights. */
    private static final float GAP=0.7f,LEAST=3f;
    private static final int DOTS=10;

    /** One box on the page: its row and percent (its words are its field's), who wrote its line, and its two components. */
    private final class One {
        Boxes.Box box;
        /** Who wrote its line as it was read, and that line; null for a box made here. The line end before it: its writer. */
        Writers who;String whoLine;String before=Writers.ME;
        final Field field;final Dots dots;
        boolean over,dragging;
        /** The picture it is drawn as, where its words are a picture's line and the note has that file (decision 375); null for words. */
        PictureLines.Picture picture;
        /** A picture's own component, its size on the paper, where it begins down the page from the first line's top, and the page rows it covers. */
        Shown shown;int wide,high,top,rows=1;
        One(Boxes.Box box){this.box=box;field=new Field(this);dots=new Dots(this);field.setText(box.words);field.forget();}
        Boxes.Box now(){return box.with(field.getText());}
    }

    DesktopSheet(Desktop d) {
        this.d=d;this.page=d.page;
        page.afterPut=this::synced;
        DocumentListener changed=new DocumentListener(){
            public void insertUpdate(DocumentEvent e){pageChanged();}
            public void removeUpdate(DocumentEvent e){pageChanged();}
            public void changedUpdate(DocumentEvent e){}
        };
        page.getDocument().addDocumentListener(changed);
        page.addPropertyChangeListener("document",e->{
            if(e.getOldValue() instanceof Document was)was.removeDocumentListener(changed);
            if(e.getNewValue() instanceof Document now)now.addDocumentListener(changed);
        });
        // The tab's look (decision 349) and whether it can be written in: the boxes follow the page.
        for(String property:new String[]{"font","foreground","editable","enabled"})page.addPropertyChangeListener(property,e->restyle());
        page.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){layoutSoon();}});
        // A click on empty paper no longer starts a box: it puts the cursor in the page's own writing, at the end of that line
        // or on new lines under the writing (decision 267), and a box is made only when asked for, from the right-click menu
        // (the owner, 2026-12-01: "Even when we input text, it seem if we are not at the line first position, it put it in a
        // box, this is quite annoying. The box should only be accessible form a right click, paste in a box"). See writeAt.
    }

    /** Write in a box, from the right-click menu: a box started where the page was right-clicked, the cursor in it. */
    void writeAt(Point at){if(blankAt(at))make(at);}

    /**
     * Paste in a box, from the right-click menu: a box started where the page was right-clicked, with the words on the clipboard
     * in it, on one line as a box holds them. Nothing where the clipboard holds no words.
     */
    void pasteAt(Point at) {
        if(!blankAt(at))return;
        java.awt.datatransfer.Clipboard clip=Toolkit.getDefaultToolkit().getSystemClipboard();
        String words=null;
        try{if(clip.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.stringFlavor))words=(String)clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor);}
        catch(Exception none){/* no words, then */}
        if(words!=null&&!words.isBlank()){pasteAt(at,words);return;}
        // A picture copied, or picture files, with no words to them: the picture goes in a box (the owner, 2026-12-04: "We
        // should also be able to past in box, images included after a long press in a note"; decision 375).
        try {
            List<Path> files=new ArrayList<>();
            if(clip.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                @SuppressWarnings("unchecked") List<File> given=(List<File>)clip.getData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                for(File one:given)if(one.isFile())files.add(one.toPath());
            }
            BufferedImage picture=files.isEmpty()&&clip.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)
                ?DesktopIconPicker.buffered((Image)clip.getData(java.awt.datatransfer.DataFlavor.imageFlavor)):null;
            pasteAt(at,files,picture);
        } catch(Exception unreadable){d.status.setText(Say.t("That picture could not be read from the clipboard"));}
    }

    /**
     * The same with picture files or a picture, as read from the clipboard: kept with the note the way a picture pasted on
     * the page is (Desktop.attach, attachPicture: the same limits, sealed on the way in, said in the bar), then each put in a
     * box on the row clicked, a third of the page wide, the note's words beside it. A file that is not a picture is only kept.
     */
    void pasteAt(Point at,List<Path> files,BufferedImage picture) {
        String note=d.noteShown();
        if(note==null||!blankAt(at))return;
        int row=rowAt(at.y),tab=d.tab;
        java.util.function.Consumer<List<NoteStore.Held>> inBox=kept->{if(d.tab==tab&&note.equals(d.noteShown()))pictured(row,kept);};
        if(files!=null&&!files.isEmpty())d.attach(note,null,files,-1,inBox);
        else if(picture!=null)d.attachPicture(note,null,picture,false,inBox);
    }

    /** Pictures just kept with the open note, each in a box of its own from a row down: kept at once, as they have their words. */
    private void pictured(int row,List<NoteStore.Held> kept) {
        if(!page.isEditable()||kept==null)return;
        boolean any=false;
        for(NoteStore.Held file:kept) {
            if(!PictureLines.isId(file.id))continue;
            // One of the note's pictures from now, before its files are read again: drawn as a picture at once.
            d.pictures.known(file);
            dropEmpty(null);
            if(boxes.isEmpty())lastPage=page.getText();
            boxes.add(new One(Boxes.pictured(row++,new PictureLines.Picture(PictureLines.wordsFor(file.name),file.id,PictureLines.THIRD))));
            any=true;
        }
        if(!any)return;
        restyle();
        d.boxWritten();
        placeNow();
        filesSay();
    }

    /** The note's files list says again which pictures are "in the text": those in boxes are (PicturePage.inText). */
    private void filesSay(){if(d.fileCards!=null)d.fileCards.again();}

    /** The same with these words, as read from the clipboard. */
    void pasteAt(Point at,String words) {
        if(words==null||words.isBlank()||!blankAt(at))return;
        One one=make(at);
        if(one!=null)one.field.replaceSelection(words.strip().replaceAll("\\s*\\R\\s*"," "));
    }

    // ---- read and written ------------------------------------------------------------------------------------------

    /**
     * A tab's words read: the page they leave and their boxes put on it. {@code keep}: the same words read again for who wrote
     * them, the boxes as they are on the page now (written in, moved) staying.
     */
    void read(String tabWords,Writers who,boolean keep) {
        String text=tabWords==null?"":tabWords;
        Writers w=who!=null&&who.length()==text.length()?who:Writers.unknown(text.length());
        if(keep&&text.equals(readText)){parted(text,w,true);return;}
        // The box written in now, found again after the words are read anew (writing that arrived), with its caret.
        int focused=-1,caret=0;
        for(int i=0;i<boxes.size();i++)if(boxes.get(i).field.isFocusOwner()){focused=i;caret=boxes.get(i).field.getCaretPosition();}
        clear();
        readText=text;
        parted(text,w,false);
        lastPage=readPage;
        restyle();
        if(focused>=0&&focused<boxes.size()){Field f=boxes.get(focused).field;f.setCaretPosition(Math.min(caret,f.getDocument().getLength()));SwingUtilities.invokeLater(f::requestFocusInWindow);}
    }

    /** The tab's words parted into its page, the page's writers, and its boxes with who wrote their lines. */
    private void parted(String text,Writers w,boolean writersOnly) {
        if(!Boxes.any(text)) {
            readPage=text;readPageWho=w;
            if(!writersOnly)readBoxes=new ArrayList<>();
            return;
        }
        Boxes.Tab tab=Boxes.of(text);
        readPage=tab.page;
        // The page's writers: its lines' own, and for the line end between two of them, the one that ended the first.
        List<Writers> parts=new ArrayList<>();
        int at=0,kept=0,lastEnd=-1,box=0;
        while(true) {
            int end=text.indexOf('\n',at);if(end<0)end=text.length();
            if(Boxes.isLine(text.substring(at,end))) {
                if(box<tab.boxes.size()&&!writersOnly) {
                    String line=text.substring(at,end);if(line.endsWith("\r"))line=line.substring(0,line.length()-1);
                    One one=new One(tab.boxes.get(box));
                    one.whoLine=line;one.who=w.slice(at,at+line.length());
                    if(at>0)one.before=w.at(at-1);
                    boxes.add(one);
                }
                box++;
            } else {
                if(kept>0)parts.add(lastEnd>=0&&lastEnd<text.length()?w.slice(lastEnd,lastEnd+1):Writers.of(Writers.UNKNOWN,1));
                parts.add(w.slice(at,end));kept++;lastEnd=end;
            }
            if(end>=text.length())break;
            at=end+1;
        }
        Writers pageWho=Writers.join(parts.toArray(new Writers[0]));
        readPageWho=pageWho.length()==readPage.length()?pageWho:Writers.unknown(readPage.length());
        if(!writersOnly)readBoxes=new ArrayList<>(tab.boxes);
    }

    /** What the page shows of the tab read, and who wrote it. */
    String page(){return readPage;}
    Writers pageWriters(){return readPageWho.copy();}
    /** Whether the tab read had any box. */
    boolean any(){return !readBoxes.isEmpty();}

    /** The boxes as they are now, written in or not. */
    private List<Boxes.Box> current(){List<Boxes.Box> out=new ArrayList<>(boxes.size());for(One one:boxes)out.add(one.now());return out;}

    /** The tab's words now: the page, then each box with words as its line. With no box, the page itself. */
    String text(String pageNow){return boxes.isEmpty()?pageNow:Boxes.text(pageNow,current());}

    /** Whether the tab says what it said when read: the page and the boxes as they were, so its words are kept as they came. */
    boolean unchanged(String pageNow) {
        if(boxes.isEmpty()&&readBoxes.isEmpty())return pageNow.equals(readText);
        return Boxes.text(pageNow,current()).equals(Boxes.text(readPage,readBoxes));
    }

    /** Who wrote each letter of {@link #text}: the page's writers, then each box's line, written here where it was not read. */
    Writers writers(String pageNow,Writers pageWho) {
        if(boxes.isEmpty())return pageWho;
        List<Writers> parts=new ArrayList<>();parts.add(pageWho);
        int length=pageNow.length();
        for(One one:boxes) {
            Boxes.Box b=one.now();
            if(b.empty())continue;
            String line=Boxes.line(b);
            if(length>0){parts.add(Writers.of(one.before,1));length++;}
            if(one.who==null||one.whoLine==null)one.who=Writers.of(Writers.ME,line.length());
            else if(!line.equals(one.whoLine))one.who=Writers.follow(line,Writers.ME,one.whoLine,one.who);
            one.whoLine=line;
            parts.add(one.who);length+=line.length();
        }
        return Writers.join(parts.toArray(new Writers[0]));
    }

    /** The boxes' fields, for the private code guard. */
    List<JTextComponent> fields(){List<JTextComponent> out=new ArrayList<>();for(One one:boxes)out.add(one.field);return out;}

    /** Words put on the page by something else than the page's own put: the boxes do not move with them. */
    void hold(Runnable put){holding=true;try{put.run();}finally{holding=false;}synced();}

    /** The page's words were put: the boxes' rows are about the page as it is now. */
    private void synced(){lastPage=page.getText();layoutSoon();}

    /** The page written in: the boxes move with the lines added or taken out above them (docs/SHEET.md). */
    private void pageChanged() {
        if(holding||page.putting())return;
        if(boxes.isEmpty()){lastPage=null;return;}
        String now=page.getText();
        if(lastPage!=null&&!lastPage.equals(now)) {
            List<Boxes.Box> moved=Boxes.afterEdit(current(),lastPage,now);
            for(int i=0;i<boxes.size()&&i<moved.size();i++){Boxes.Box m=moved.get(i);One one=boxes.get(i);if(m.row!=one.box.row)one.box=one.box.at(m.row,one.box.percent);}
        }
        lastPage=now;
        layoutSoon();
    }

    private void clear() {
        for(One one:boxes){page.remove(one.field);page.remove(one.dots);if(one.shown!=null)page.remove(one.shown);}
        if(menuNow!=null){menuNow.setVisible(false);menuNow=null;chosen=null;}
        boxes.clear();
        page.revalidate();page.repaint();
    }

    // ---- clicked, made, ended -------------------------------------------------------------------------------------

    private int lineHeight(){return Math.max(1,page.getFontMetrics(page.getFont()).getHeight());}
    private int paperWidth(){Insets in=page.getInsets();return Math.max(1,page.getWidth()-in.left-in.right);}

    /**
     * Whether a point of the page is empty paper where a box begins: to the right of a line's words (on the last row its words
     * take), or below the last line away from where a line starts (there a click makes lines under the writing, decision 267).
     * Never on words, nor in the margin where the arrow chooses a line.
     */
    boolean blankAt(Point p) {
        if(!page.isEditable()||!page.isEnabled())return false;
        Insets in=page.getInsets();
        if(p.x<in.left||p.x>page.getWidth()-in.right||p.y<in.top)return false;
        int h=lineHeight();
        try {
            int length=page.getDocument().getLength();
            Rectangle2D last=page.modelToView2D(length);
            if(last==null)return false;
            if(p.y>=last.getMaxY())return p.x-in.left>=2*h;
            int on=page.viewToModel2D(p);
            // Beside a picture in the writing is not a place for a box: boxes never stand on a picture's line (decision 353).
            if(page.onPicture(on))return false;
            Element root=page.getDocument().getDefaultRootElement();
            Element line=root.getElement(root.getElementIndex(on));
            int end=Math.min(length,line.getEndOffset()-1);
            Rectangle2D words=page.modelToView2D(end);
            if(words==null||p.y<words.getY()||p.y>=words.getMaxY())return false;
            return p.x>words.getX()+h/2f;
        } catch(BadLocationException notLaidOut){return false;}
    }

    /** The row a place on the page is on: a line of the page (the one whose rows it is among), or one ruled line per row past the last. */
    private int rowAt(int y) {
        try {
            int length=page.getDocument().getLength();
            Rectangle2D last=page.modelToView2D(length);
            Element root=page.getDocument().getDefaultRootElement();
            int lines=root.getElementCount();
            if(last!=null&&y>=last.getMaxY())return lines-1+(int)Math.floor((y-last.getY())/lineHeight());
            int on=page.viewToModel2D(new Point(page.getInsets().left,Math.max(page.getInsets().top,y)));
            return root.getElementIndex(on);
        } catch(BadLocationException notLaidOut){return 0;}
    }

    /** A box started where the page was right-clicked: not in the note until something is written in it. */
    private One make(Point at) {
        if(!page.isEditable())return null;
        dropEmpty(null);
        if(boxes.isEmpty())lastPage=page.getText();
        One one=new One(Boxes.made(rowAt(at.y),at.x-page.getInsets().left,paperWidth()));
        boxes.add(one);
        restyle();
        placeNow();
        SwingUtilities.invokeLater(()->one.field.requestFocusInWindow());
        return one;
    }

    /** Boxes left with nothing in them go, but the one given (the one being written in). */
    private void dropEmpty(One but) {
        boolean gone=false;
        for(int i=boxes.size()-1;i>=0;i--){One one=boxes.get(i);if(one!=but&&one.now().empty()&&!one.field.isFocusOwner()){page.remove(one.field);page.remove(one.dots);boxes.remove(i);gone=true;}}
        if(gone){page.revalidate();page.repaint();}
    }

    /** Enter in a box: it ends, and the cursor goes back to the page under it. */
    private void end(One one) {
        int row=one.box.row;
        Element root=page.getDocument().getDefaultRootElement();
        int lines=root.getElementCount();
        page.requestFocusInWindow();
        if(row+1<lines)page.setCaretPosition(root.getElement(row+1).getStartOffset());
        else try {
            Rectangle2D last=page.modelToView2D(page.getDocument().getLength());
            page.setCaretPosition(page.getDocument().getLength());
            if(last!=null&&page.isEditable())page.reach(new Point(page.getInsets().left,(int)Math.round(last.getY()+(row+2-lines)*lineHeight()+lineHeight()/2.0)));
        } catch(BadLocationException notLaidOut){/* at the end of the words */}
        SwingUtilities.invokeLater(()->dropEmpty(null));
    }

    // ---- placed and drawn -----------------------------------------------------------------------------------------

    /** The boxes' look and whether they can be written in, from the page's (decision 349 for size and ink). */
    private void restyle() {
        boolean writes=page.isEditable()&&page.isEnabled();
        for(One one:boxes) {
            if(one.field.getParent()!=page){page.add(one.field);page.add(one.dots);}
            one.field.setFont(page.getFont());one.field.setForeground(page.getForeground());one.field.setCaretColor(page.getCaretColor());
            one.field.setEditable(writes);
            one.dots.setVisible(false);
        }
        layoutSoon();
    }

    private boolean laying;
    private void layoutSoon(){if(laying)return;laying=true;SwingUtilities.invokeLater(()->{laying=false;placeNow();});}

    /** The pictures a box may be drawn as changed (a file came or went, a picture was read and its size is known): placed again. */
    void again(){if(!boxes.isEmpty())layoutSoon();}

    /** Each box where Boxes.place puts it, from where each line of the page ends now. */
    void placeNow() {
        if(boxes.isEmpty()){unflow();return;}
        Insets in=page.getInsets();int width=paperWidth(),h=lineHeight();
        Element root=page.getDocument().getDefaultRootElement();int lines=root.getElementCount();
        float[] ends=new float[lines];int[] ys=new int[lines];boolean[] wrapped=new boolean[lines];
        // The boxes that are pictures (decision 375): known as such once the note's files are, sized, and the page's words
        // given room beside them before anything is measured.
        boolean pictures=false;
        for(One one:boxes) {
            PictureLines.Picture p=d.pictures==null?null:d.pictures.shown(PictureLines.parse(one.field.getText()));
            if(p==null){if(one.picture!=null)asWords(one);continue;}
            asPicture(one,p);
            Dimension own=d.pictures.natural(p.id);
            int[] size=PicturePage.size(width,Boxes.pictureWide(p.width),own==null?0:own.width,own==null?0:own.height,h,0);
            one.wide=size[0];one.high=size[1];
            pictures=true;
        }
        int first;
        try {
            // The page's own lines laid out at the width it has now, before the words are given their room.
            Rectangle2D start=page.modelToView2D(0);
            if(start==null)return;
            first=(int)Math.round(start.getY());
            if(pictures)flow(current(),h);else unflow();
            for(int i=0;i<lines;i++) {
                Element line=root.getElement(i);int end=Math.min(page.getDocument().getLength(),line.getEndOffset()-1);
                Rectangle2D r=page.modelToView2D(end);
                if(r==null)return;
                ends[i]=end==line.getStartOffset()?0:(float)Math.max(0,r.getX()-in.left);ys[i]=(int)Math.round(r.getY());
                Rectangle2D begins=page.modelToView2D(line.getStartOffset());
                wrapped[i]=begins!=null&&Math.round(begins.getY())!=ys[i];
                // A picture's line is full: a box is never put beside a picture in the writing (decision 353).
                if(page.onPicture(line.getStartOffset()))ends[i]=width;
            }
        } catch(BadLocationException notLaidOut){layoutSoon();return;}
        List<Boxes.Box> now=current();
        FontMetrics metrics=page.getFontMetrics(page.getFont());
        List<Boxes.Spot> spots=Boxes.place(ends,width,GAP*h,LEAST*h,now,new Boxes.Measure() {
            @Override public float width(int box){return Math.max(h/2f,metrics.stringWidth(now.get(box).words)+3);}
            @Override public int rows(int box,float room){return wrapped(boxes.get(box).field,room);}
            @Override public float pictureWide(int box){return boxes.get(box).picture==null?0:Math.max(1,boxes.get(box).wide);}
            @Override public int pictureRows(int box,int row) {
                if(!Boxes.freePicture(now.get(box)))return Math.max(1,boxes.get(box).rows);
                // Away from the edge: the page lines from its row whose tops it reaches down past.
                int foot=yOf(ys,row,h)+boxes.get(box).high,n=1;
                while(n<Boxes.ROW_MOST&&yOf(ys,row+n,h)<foot)n++;
                return n;
            }
            @Override public boolean wraps(int row){return row>=0&&row<wrapped.length&&wrapped[row];}
        });
        int lowest=0;boolean resized=false;
        for(int i=0;i<spots.size();i++) {
            Boxes.Spot s=spots.get(i);One one=boxes.get(i);
            if(one.picture!=null) {
                // At the paper's left, where the words were given room for it (flow): its top the top of the row it begins on.
                // Carried away from the edge (Boxes.freePicture): where it was let go, on the row the rule gives it.
                Rectangle at=Boxes.freePicture(now.get(i))
                    ?new Rectangle(in.left+Math.round(s.x),yOf(ys,s.row,h),Math.max(1,one.wide),Math.max(1,one.high))
                    :new Rectangle(in.left,first+one.top,Math.max(1,one.wide),Math.max(1,one.high));
                if(one.dragging){lowest=Math.max(lowest,at.y+at.height);continue;}
                if(!at.equals(one.shown.getBounds())){one.shown.setBounds(at);one.field.setBounds(at);resized=true;}
                lowest=Math.max(lowest,at.y+at.height);
                continue;
            }
            int y=s.row<lines?ys[s.row]:ys[lines-1]+(s.row-(lines-1))*h;
            int x=in.left+Math.round(s.x),w=Math.max(4,Math.round(s.rows<=1?s.end-s.x:s.room));
            if(!one.dragging) {
                one.field.setBounds(x,y,w,h*Math.max(1,s.rows));
                one.dots.setBounds(x-DOTS-3,y,DOTS,h);
            }
            one.field.getAccessibleContext().setAccessibleName(one.field.getText());
            lowest=Math.max(lowest,y+h*Math.max(1,s.rows));
        }
        // The page is as tall as the lowest box (Desktop.Paper.getPreferredSize): a picture that reaches under the last line of
        // words can be scrolled to, all of it, and the page is shorter again once it is smaller or gone.
        if(lowest+in.bottom>page.getHeight()||resized)page.revalidate();
        page.repaint();
    }

    /** The top of a row on the page: a line of words, or one ruled line per row past the last. */
    private static int yOf(int[] ys,int row,int h){return ys.length==0?row*h:row<ys.length?ys[row]:ys[ys.length-1]+(row-(ys.length-1))*h;}

    // ---- a picture in a box (decision 375) --------------------------------------------------------------------------

    /** A box whose words are a picture's line, the note having that file: drawn as the picture from now on, not written in. */
    private void asPicture(One one,PictureLines.Picture p) {
        one.picture=p;
        if(one.shown==null)one.shown=new Shown(one);
        if(one.shown.getParent()!=page){page.add(one.shown);one.field.setVisible(false);one.dots.setVisible(false);one.over=false;}
        one.shown.getAccessibleContext().setAccessibleName(p.words);
    }

    /** A picture box whose file the note no longer has, or whose picture cannot be read: its words again, so nothing is hidden. */
    private void asWords(One one) {
        one.picture=null;one.rows=1;
        if(one.shown!=null)page.remove(one.shown);
        one.field.setVisible(true);
        page.revalidate();
    }

    /**
     * The page's words given room beside the pictures, line by line from the top, as the phone gives it (BoxLayer.flow): a
     * line whose top is above a picture's foot begins after the picture, for as many of its drawn rows as reach the foot
     * (Boxes.beside); the rows under the foot begin at the paper's left again. Each picture begins on its row, or on the
     * first under the picture before it, as Boxes.place puts them. Fills each picture's top and the page rows it covers; where
     * the room kept changed, every line of the page is laid out again.
     */
    private void flow(List<Boxes.Box> now,int h) {
        Element root=page.getDocument().getDefaultRootElement();
        int lines=root.getElementCount(),wide=page.laidOutWidth(),gap=Math.round(GAP*h);
        List<Integer> order=Boxes.picturesInOrder(now,i->boxes.get(i).picture!=null&&!Boxes.freePicture(now.get(i)));
        Map<Element,int[]> beside=new IdentityHashMap<>();
        int next=0,top=0,foot=-1,margin=0;One open=null;
        // No further than the last picture's foot: the lines under it are as they would be with no picture.
        for(int p=0;p<lines&&(next<order.size()||top<foot);p++) {
            if(next<order.size()&&now.get(order.get(next)).row<=p&&top>=foot) {
                open=boxes.get(order.get(next++));
                open.rows=0;open.top=top;foot=top+open.high;margin=open.wide+gap;
            }
            Element line=root.getElement(p);
            // A picture in the writing keeps its own line, as on the phone.
            int rows=open!=null&&!page.onPicture(line.getStartOffset())?Boxes.beside(top,foot,h):0;
            if(open!=null&&foot>top)open.rows++;
            if(rows>0)beside.put(line,new int[]{margin,rows});
            top+=FlushMarks.rows(page,p,wide,rows>0?margin:0,rows)*h;
        }
        // Past the last line the paper is empty: a picture goes on down it, one ruled line per row.
        int under=open==null?0:(int)Math.ceil(Math.max(0,foot-top)/(double)h),row=lines+under;
        if(open!=null)open.rows+=under;
        for(;next<order.size();next++) {
            One one=boxes.get(order.get(next));
            row=Math.max(row,now.get(order.get(next)).row);
            one.rows=Math.max(1,(int)Math.ceil(one.high/(double)h));one.top=top+(row-lines)*h;
            row+=one.rows;
        }
        if(!same(beside,page.beside)){page.beside=beside;FlushMarks.again(page);}
    }

    /** No picture is left: the page's words take the whole paper again. */
    private void unflow(){if(!page.beside.isEmpty()){page.beside=Map.of();FlushMarks.again(page);}}

    private static boolean same(Map<Element,int[]> a,Map<Element,int[]> b) {
        if(a.size()!=b.size())return false;
        for(Map.Entry<Element,int[]> one:a.entrySet())if(!java.util.Arrays.equals(one.getValue(),b.get(one.getKey())))return false;
        return true;
    }

    /** The menu of the picture box clicked, while it is open, and that box. */
    private JPopupMenu menuNow;
    private One chosen;
    JPopupMenu menuNow(){return menuNow;}

    /**
     * A picture in a box clicked: what a picture in the writing offers (DesktopPictureLines.choose), at the two widths a box
     * draws one: Open, Smaller or Larger, Move up, Move down, Remove from the text. On a note only read, Open alone.
     */
    private void menu(One one) {
        if(one.picture==null||one.shown==null||!boxes.contains(one))return;
        boolean writes=page.isEditable()&&page.isEnabled();
        String id=one.picture.id;
        JPopupMenu menu=new JPopupMenu();menu.setName("pictureBoxMenu");
        JMenuItem open=DesktopMenus.item("Open");open.addActionListener(e->d.pictures.openFile(id));menu.add(open);
        if(writes) {
            boolean half=Boxes.pictureWide(one.picture.width)==PictureLines.HALF;
            menu.addSeparator();
            JMenuItem size=half?DesktopMenus.item("Smaller"):DesktopMenus.item("Larger");size.addActionListener(e->resize(one,!half));menu.add(size);
            if(one.box.row>0){JMenuItem up=DesktopMenus.item("Move up");up.addActionListener(e->move(one,-1));menu.add(up);}
            JMenuItem down=DesktopMenus.item("Move down");down.addActionListener(e->move(one,1));menu.add(down);
            menu.addSeparator();
            JMenuItem out=DesktopMenus.item("Remove from the text");out.addActionListener(e->remove(one));menu.add(out);
        }
        menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener(){
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e){}
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e){SwingUtilities.invokeLater(()->{if(menuNow==menu){menuNow=null;chosen=null;page.repaint();}});}
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e){}
        });
        menuNow=menu;chosen=one;one.shown.repaint();
        if(!page.isShowing())return;
        Rectangle at=one.shown.getBounds(),view=page.getVisibleRect();
        int high=menu.getPreferredSize().height;
        menu.show(page,at.x+8,Math.max(view.y,Math.min(at.y+at.height+4,view.y+view.height-high)));
    }

    /** Which picture boxes there are, by their place among the boxes: for the menu's doings, and to be tried. */
    List<Integer> pictures(){List<Integer> out=new ArrayList<>();for(int i=0;i<boxes.size();i++)if(boxes.get(i).picture!=null)out.add(i);return out;}
    /** Where a picture box is drawn on the page, or null for a box of words. */
    Rectangle pictureBounds(int box){return box<0||box>=boxes.size()||boxes.get(box).picture==null?null:boxes.get(box).shown.getBounds();}
    /** A click on a picture box: its menu. */
    void choose(int box){if(box>=0&&box<boxes.size())menu(boxes.get(box));}
    /** Smaller or Larger: a third of the page or half of it (Boxes.resized). */
    void resize(int box,boolean larger){if(box>=0&&box<boxes.size())resize(boxes.get(box),larger);}
    /** Move up or Move down a row. */
    void move(int box,int by){if(box>=0&&box<boxes.size())move(boxes.get(box),by);}
    /** Remove from the text: the box goes, the picture stays among the note's files. */
    void remove(int box){if(box>=0&&box<boxes.size())remove(boxes.get(box));}

    private void resize(One one,boolean larger) {
        if(!page.isEditable()||!boxes.contains(one))return;
        Boxes.Box now=Boxes.resized(one.now(),larger);
        if(now==null||now.words.equals(one.field.getText()))return;
        // Through its field, as words written in a box are: the note is changed and saved as after any writing (Field.written).
        one.field.setText(now.words);
        placeNow();
        page.scrollRectToVisible(one.shown.getBounds());
    }

    private void move(One one,int by) {
        if(!page.isEditable()||!boxes.contains(one))return;
        int to=Math.max(0,Math.min(Boxes.ROW_MOST,one.box.row+by));
        if(to==one.box.row)return;
        one.box=one.box.at(to,one.box.percent);
        d.boxWritten();
        placeNow();
        if(one.shown!=null)page.scrollRectToVisible(one.shown.getBounds());
    }

    private void remove(One one) {
        if(!page.isEditable()||!boxes.remove(one))return;
        page.remove(one.field);page.remove(one.dots);if(one.shown!=null)page.remove(one.shown);
        page.revalidate();page.repaint();
        d.boxWritten();
        placeNow();
        filesSay();
    }

    /**
     * A picture in a box, lying on the paper at its left: drawn from the pictures the page reads and keeps for the writing
     * (DesktopPictureLines), over the paper's own colour so no ruled line or chosen words show through it. A click or a
     * right-click on it opens its menu; it is never written in.
     */
    private final class Shown extends JPanel {
        private final One one;
        Shown(One one) {
            super(null);
            this.one=one;setName("pictureBox");setOpaque(false);setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            // Dragged with the left button, it is carried anywhere on the page and lands on the line it is let go on, as far
            // across as it was let go (the owner, 2026-12-04: "we are not able to drag and move the boxes, with image or text
            // in it", then "move the box freely anywhere in the note").
            MouseAdapter mouse=new MouseAdapter(){
                Point pressed;boolean carried;
                @Override public void mousePressed(MouseEvent e){pressed=e.getPoint();carried=false;}
                @Override public void mouseDragged(MouseEvent e) {
                    if(pressed==null||!SwingUtilities.isLeftMouseButton(e)||!page.isEditable())return;
                    if(!carried&&pressed.distance(e.getPoint())<=4)return;
                    carried=true;one.dragging=true;
                    Point on=SwingUtilities.convertPoint(Shown.this,e.getPoint(),page);
                    setLocation(on.x-pressed.x,on.y-pressed.y);page.repaint();
                }
                @Override public void mouseReleased(MouseEvent e) {
                    Point was=pressed;pressed=null;
                    if(carried) {
                        carried=false;one.dragging=false;
                        int to=Math.max(0,Math.min(Boxes.ROW_MOST,rowAt(getY()+lineHeight()/2)));
                        int across=Boxes.picturePercent(getX()-page.getInsets().left,paperWidth(),getWidth());
                        if((to!=one.box.row||across!=one.box.percent)&&boxes.contains(one)){one.box=one.box.at(to,across);d.boxWritten();}
                        placeNow();
                        return;
                    }
                    if(was==null||was.distance(e.getPoint())>4)return;
                    if(SwingUtilities.isLeftMouseButton(e)||SwingUtilities.isRightMouseButton(e))menu(one);
                }
            };
            addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        @Override protected void paintComponent(Graphics original) {
            if(one.picture==null)return;
            Graphics2D g=(Graphics2D)original.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(page.getBackground());g.fillRect(0,0,getWidth(),getHeight());
                BufferedImage picture=d.pictures.image(one.picture.id,getWidth(),getHeight());
                // Not read yet: a quiet frame until it is, as a picture in the writing has.
                if(picture==null){g.setColor(DesktopUi.LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,8,8);}
                else g.drawImage(picture,0,0,getWidth(),getHeight(),null);
                if(chosen==one&&menuNow!=null){g.setColor(Desktop.ACCENT);g.setStroke(new BasicStroke(2f));g.drawRect(1,1,getWidth()-3,getHeight()-3);}
            } finally{g.dispose();}
        }
    }

    /** How many rows a box's words take wrapped at a width: its field's own wrapping, so what is placed is what is drawn. */
    private int wrapped(Field field,float room) {
        int h=lineHeight();
        Dimension was=field.getSize();
        field.setSize(Math.max(1,Math.round(room)),Short.MAX_VALUE);
        int rows=Math.max(1,(int)Math.ceil(field.getPreferredSize().height/(double)h));
        field.setSize(was);
        return rows;
    }

    // ---- the find bar ---------------------------------------------------------------------------------------------

    @Override public String tabText(){return boxes.isEmpty()?null:text(page.getText());}

    @Override public void show(int box,int from,int to,boolean focus) {
        // The index among the boxes with words, as they are in the tab's text.
        int seen=-1;
        for(One one:boxes) {
            if(one.now().empty())continue;
            if(++seen!=box)continue;
            // A picture is shown, with nothing to choose in it: its words are not drawn.
            if(one.picture!=null&&one.shown!=null){Rectangle at=one.shown.getBounds();at.grow(0,80);page.scrollRectToVisible(at);return;}
            int length=one.field.getDocument().getLength();
            one.field.select(Math.min(from,length),Math.min(to,length));
            one.field.getCaret().setSelectionVisible(true);
            Rectangle at=one.field.getBounds();at.grow(0,80);page.scrollRectToVisible(at);
            if(focus)one.field.requestFocusInWindow();
            one.over=true;one.field.repaint();page.repaint();
            return;
        }
    }

    // ---- a box --------------------------------------------------------------------------------------------------------

    /** A box's words, lying on the paper: no edge but a dashed one while written in or pointed at. One paragraph. */
    private final class Field extends JTextArea {
        private final One one;
        private final javax.swing.undo.UndoManager undo=new javax.swing.undo.UndoManager();
        private boolean quiet=true;
        Field(One one) {
            this.one=one;
            setOpaque(false);setBackground(new Color(0,0,0,0));setBorder(BorderFactory.createEmptyBorder());setLineWrap(true);setWrapStyleWord(true);setMargin(new Insets(0,0,0,0));
            // One paragraph: a line end typed or pasted is a space (Boxes.oneLine keeps it so when written).
            ((AbstractDocument)getDocument()).setDocumentFilter(new DocumentFilter(){
                @Override public void insertString(FilterBypass fb,int offset,String s,AttributeSet a)throws BadLocationException{super.insertString(fb,offset,flat(s),a);}
                @Override public void replace(FilterBypass fb,int offset,int length,String s,AttributeSet a)throws BadLocationException{super.replace(fb,offset,length,flat(s),a);}
            });
            getDocument().addUndoableEditListener(e->{if(!quiet)undo.addEdit(e.getEdit());});
            getDocument().addDocumentListener(new DocumentListener(){
                public void insertUpdate(DocumentEvent e){written();} public void removeUpdate(DocumentEvent e){written();} public void changedUpdate(DocumentEvent e){}
            });
            // Its own Ctrl+Z, before the window's, which takes back the page's writing.
            InputMap keys=getInputMap(WHEN_FOCUSED);ActionMap acts=getActionMap();
            for(String key:new String[]{"ENTER","shift ENTER","KP_ENTER"})keys.put(KeyStroke.getKeyStroke(key),"box-end");
            acts.put("box-end",new AbstractAction(){public void actionPerformed(ActionEvent e){end(one);}});
            keys.put(KeyStroke.getKeyStroke("control Z"),"box-undo");keys.put(KeyStroke.getKeyStroke("control Y"),"box-redo");
            acts.put("box-undo",new AbstractAction(){public void actionPerformed(ActionEvent e){if(isEditable()&&undo.canUndo())undo.undo();}});
            acts.put("box-redo",new AbstractAction(){public void actionPerformed(ActionEvent e){if(isEditable()&&undo.canRedo())undo.redo();}});
            addFocusListener(new FocusAdapter(){
                @Override public void focusGained(FocusEvent e){shown();}
                @Override public void focusLost(FocusEvent e){
                    // Left empty, it is gone (docs/SHEET.md); a window switched away from is not leaving it.
                    if(!e.isTemporary()&&one.now().empty()){SwingUtilities.invokeLater(()->{if(!isFocusOwner()&&one.now().empty()&&boxes.remove(one)){page.remove(Field.this);page.remove(one.dots);page.revalidate();page.repaint();}});}
                    one.over=false;shown();
                }
            });
            MouseAdapter hover=new MouseAdapter(){
                @Override public void mouseEntered(MouseEvent e){one.over=true;shown();}
                @Override public void mouseExited(MouseEvent e){one.over=false;SwingUtilities.invokeLater(DesktopSheet.this::shownAll);}
            };
            addMouseListener(hover);
        }
        /** Words set as read: nothing to take back, and not writing. */
        void forget(){undo.discardAllEdits();quiet=false;}
        private String flat(String s){return s==null?null:Boxes.oneLine(s);}
        private void written() {
            if(quiet)return;
            getAccessibleContext().setAccessibleName(getText());
            d.boxWritten();
            layoutSoon();
        }
        void shown(){one.dots.setVisible(one.picture==null&&isEditable()&&(isFocusOwner()||one.over||one.dragging));page.repaint();repaint();}
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if(isFocusOwner()&&isEditable()||one.over) {
                Graphics2D g2=(Graphics2D)g.create();
                g2.setColor(Desktop.QUIET);
                g2.setStroke(new BasicStroke(1f,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,10f,new float[]{3f,3f},0f));
                g2.drawRect(0,0,getWidth()-1,getHeight()-1);
                g2.dispose();
            }
        }
    }

    private void shownAll(){
        Point at=page.getMousePosition(true);
        for(One one:boxes){one.over=at!=null&&(one.field.getBounds().contains(at)||one.dots.getBounds().contains(at)&&one.dots.isVisible());one.field.shown();}
    }

    /** The dots on a box's left, shown while it is written in or pointed at: pulled, they move it; let go, it snaps to a line. */
    private final class Dots extends JComponent {
        private final One one;
        private Point grabbed;
        Dots(One one) {
            this.one=one;setVisible(false);setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            MouseAdapter pull=new MouseAdapter(){
                @Override public void mouseEntered(MouseEvent e){one.over=true;one.field.shown();}
                @Override public void mouseExited(MouseEvent e){if(!one.dragging){one.over=false;SwingUtilities.invokeLater(DesktopSheet.this::shownAll);}}
                @Override public void mousePressed(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)&&page.isEditable()){grabbed=e.getPoint();one.dragging=true;}}
                @Override public void mouseDragged(MouseEvent e) {
                    if(grabbed==null)return;
                    Point on=SwingUtilities.convertPoint(Dots.this,e.getPoint(),page);
                    int x=on.x-grabbed.x,y=on.y-grabbed.y;
                    setLocation(x,y);one.field.setLocation(x+DOTS+3,y);page.repaint();
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if(grabbed==null)return;
                    grabbed=null;one.dragging=false;
                    Insets in=page.getInsets();
                    int x=one.field.getX()-in.left,y=one.field.getY()+lineHeight()/2;
                    Boxes.Box moved=one.box.at(rowAt(y),Boxes.percent(Math.max(0,x),paperWidth()));
                    if(!moved.equals(one.box)&&!one.now().empty()){one.box=moved;d.boxWritten();}
                    else if(!moved.equals(one.box))one.box=moved;
                    placeNow();one.field.requestFocusInWindow();
                }
            };
            addMouseListener(pull);addMouseMotionListener(pull);
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2=(Graphics2D)g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Desktop.QUIET);
            int cx=getWidth()/2,cy=getHeight()/2;
            for(int r=-1;r<=1;r++)for(int c=0;c<2;c++)g2.fillOval(cx-3+c*4,cy-1+r*5,3,3);
            g2.dispose();
        }
    }
}
