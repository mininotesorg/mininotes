// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The boxes of the blank sheet (decision 352, docs/SHEET.md), drawn over the page: the page ({@link Pad}) holds only the tab's
 * words without their box lines, and each box is a small field of its own laid over the paper where {@link Boxes#place} puts
 * it, so a box line never shows as text and the page's own editing, marks, links and writers stay as they were.
 *
 * <p>Kept in step with the page at every frame, before it is drawn: the page's scroll, its layout (width, size, the keyboard
 * taking room) and its words, which move the lines the boxes sit on. The rules (where a box goes, how it is kept, how rows move)
 * are all {@link Boxes}'s, the same on the PC; who wrote what is {@link BoxWriters}'s.
 */
@android.annotation.SuppressLint({"ViewConstructor","ClickableViewAccessibility"})
final class BoxLayer extends FrameLayout {
    /** What the note's screen does for the boxes. */
    interface Host {
        /** Whether the note takes writing: on a note only read, boxes are shown, never made, moved or changed. */
        boolean writable();
        /** A box was written in, moved or emptied: the note is written down as typing on the page is. */
        void changed();
        /** Enter in a box: the cursor goes back to the page, on this row (made where it is past the last line). */
        void backToPage(int row);
        /** The keyboard, for a box the cursor was put in. */
        void writeIn(EditText box);
        /** A field codes can be typed in, watched as the page is (decision 111). */
        void watch(EditText box);
        /** The ids of the note's own picture files: only a box holding one of them is drawn as a picture (decision 375). */
        java.util.Set<String> pictureFiles();
        /** One of the note's pictures, where it is read already; else null, and, where {@code then} is given, read meanwhile and {@code then} run once it is (never where it cannot be read). */
        PictureSpans.Loaded picture(String id,int widest,Runnable then);
        /** A picture in a box was tapped: what can be done with it is offered. */
        void pictureTapped(View at,Chosen picture);
    }

    /** A picture in a box, for the menu a tap on it opens (decision 375). */
    interface Chosen {
        String id();
        /** Whether it is drawn half the page wide (then it can be made smaller), not a third (then larger). */
        boolean half();
        /** Whether it is on the page's first line, with none above to move up to. */
        boolean first();
        /** A third to half, or half to a third. */
        void resize();
        /** Up or down by so many lines. */
        void move(int by);
        /** Carried from now: the next finger put on it moves it at once, anywhere on the page, and it lands where it is let go. */
        void carry();
        /** Taken out of the text; the file stays among the note's files. */
        void remove();
    }

    /**
     * The room the page's words leave for a picture beside them (decision 375): the first lines of a paragraph begin after
     * the picture, the rest under it. Android lays a paragraph out again when a span of this kind is put on or taken off
     * (UpdateLayout), and makes room only on the side a paragraph begins.
     */
    static final class Beside implements android.text.style.LeadingMarginSpan.LeadingMarginSpan2,android.text.style.UpdateLayout {
        final int margin,lines;
        Beside(int margin,int lines){this.margin=margin;this.lines=lines;}
        @Override public int getLeadingMargin(boolean first){return first?margin:0;}
        @Override public int getLeadingMarginLineCount(){return lines;}
        @Override public void drawLeadingMargin(android.graphics.Canvas c,android.graphics.Paint p,int x,int dir,int top,int baseline,int bottom,CharSequence text,int start,int end,boolean first,Layout layout){}
    }

    /**
     * A space of the page's words drawn as wide as it takes to reach past a picture lying in the middle of the paper (the
     * owner, 2026-12-05: text on both sides of the picture): the words before it stay left of the picture and those after it
     * begin right of it. Only drawn so: the note's words are not changed, and it is never written down.
     */
    static final class Gap extends android.text.style.ReplacementSpan {
        final int wide;
        Gap(int wide){this.wide=wide;}
        @Override public int getSize(android.graphics.Paint paint,CharSequence text,int start,int end,android.graphics.Paint.FontMetricsInt fm){return wide;}
        /** A word with no space before the picture is parted at a letter: the letter is drawn where it was, the room comes after it. */
        @Override public void draw(android.graphics.Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,android.graphics.Paint paint) {
            if(end>start&&!Character.isWhitespace(text.charAt(start)))canvas.drawText(text,start,end,x,y,paint);
        }
    }

    private final class Item {
        int row,percent;
        /** Who wrote its words (as long as them), and its line. */
        Writers words;String line;
        final EditText view;final TextView dots;
        Boxes.Spot spot;boolean dragging;
        /** The picture it is drawn as, where its words are a picture's line and the note has that file (decision 375). */
        PictureLines.Picture picture;
        /** A picture's size on the paper, the page lines it covers, and whether it sits at the right (beside right-to-left words). */
        int wide,high,rows=1;boolean right;String drawn;
        /** Away from the edge: its top and left on the paper, where the words were parted for it; -1 at the edge. */
        int freeTop=-1,freeLeft;
        Item(EditText view,TextView dots){this.view=view;this.dots=dots;}
        String words(){return view.getText().toString();}
        Boxes.Box box(){return new Boxes.Box(row,percent,words());}
    }

    private final Pad page;
    private final Host host;
    private final List<Item> items=new ArrayList<>();
    /** The tab as it was read: its text, its page and its boxes, so a tab nobody changed is written back letter for letter. */
    private String readText="",readPage="";
    private List<Boxes.Box> readBoxes=new ArrayList<>();
    /** The page's words the boxes' rows are true of (see {@link #pageChanged}). */
    private String lastPage="";
    /** While boxes are being put on, not typed in. */
    private boolean quiet;
    /** Placed again before the next frame: the page's words, its layout or a box changed. */
    private boolean dirty=true;
    private Layout laidOut;private float laidWidth=-1,laidSize=-1;
    /** Each page line's top, where each one begins, and the paper's width, as last placed. */
    private int[] tops=new int[0],starts=new int[0];
    private float paper=1;
    private Item focused;
    private final int gap,least,cursorRoom,dotsWide,far;
    private final Rect clip=new Rect();
    private final List<Object> marks=new ArrayList<>();
    /** Whether the page's words were given room beside a picture: taken back when no picture is left. */
    private boolean flowed;
    /** The pictures asked for and not read yet, or not readable: asked once. */
    private final java.util.Set<String> asked=new java.util.HashSet<>();

    /** Before every frame: placed again where anything changed, then put where the page is scrolled to. */
    private final ViewTreeObserver.OnPreDrawListener beforeDrawing;

    BoxLayer(Context c,Pad page,Host host) {
        super(c);
        this.page=page;this.host=host;
        beforeDrawing=()->{
            if(dirty||page.getLayout()!=laidOut||page.getWidth()!=laidWidth||page.getTextSize()!=laidSize)place();
            follow();
            return true;
        };
        float dp=getResources().getDisplayMetrics().density;
        gap=Math.round(8*dp);least=Math.round(48*dp);cursorRoom=Math.round(6*dp);dotsWide=Math.round(22*dp);far=Math.round(48*dp);
        // A box's dashed edge and its dots are drawn a little outside it; the layer itself keeps to the page's paper.
        setClipChildren(false);
        page.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
            @Override public void afterTextChanged(Editable e){dirty=true;}
        });
        // The keyboard taking room, or the screen turning: the box written in is kept in view.
        page.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            dirty=true;
            if(b-t!=ob-ot&&focused!=null){final Item was=focused;post(()->{if(focused==was)reveal(was);});}
        });
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();page.getViewTreeObserver().addOnPreDrawListener(beforeDrawing);}
    @Override protected void onDetachedFromWindow() {
        ViewTreeObserver seen=page.getViewTreeObserver();
        if(seen.isAlive())seen.removeOnPreDrawListener(beforeDrawing);
        super.onDetachedFromWindow();
    }

    // ---- the tab's boxes ------------------------------------------------------------------------------------------------

    /**
     * The open tab's boxes, put over its page: {@code sheet} is the tab's words parted (null for a tab with no box line),
     * {@code parted} their writers, {@code pageNow} the page's words as the note reads them.
     */
    void load(Boxes.Tab sheet,String tabWords,BoxWriters.Parted parted,String pageNow) {
        quiet=true;
        try {
            for(Item one:new ArrayList<>(items))drop(one);
            focused=null;marks.clear();
            readText=tabWords==null?"":tabWords;
            readPage=sheet==null?readText:sheet.page;
            readBoxes=sheet==null?new ArrayList<>():new ArrayList<>(sheet.boxes);
            for(int i=0;i<readBoxes.size();i++) {
                Boxes.Box b=readBoxes.get(i);
                Item one=add(b.row,b.percent,b.words);
                one.words=parted!=null&&i<parted.words.size()?parted.words.get(i).copy():Writers.unknown(b.words.length());
                one.line=parted!=null&&i<parted.lines.size()?parted.lines.get(i):Writers.UNKNOWN;
            }
            lastPage=pageNow==null?"":pageNow;
        } finally {quiet=false;}
        dirty=true;invalidate();page.invalidate();
    }

    /** Who wrote the boxes, known now: each box still as it was read takes them. */
    void followWriters(Boxes.Tab sheet,BoxWriters.Parted parted) {
        if(sheet==null||parted==null)return;
        for(int i=0;i<items.size()&&i<sheet.boxes.size()&&i<parted.words.size();i++) {
            Item one=items.get(i);
            if(!one.words().equals(sheet.boxes.get(i).words))continue;
            one.words=parted.words.get(i).copy();one.line=parted.lines.get(i);
        }
    }

    /** Whether the tab has boxes, or had when it was read: only then is its text made with them. */
    boolean active(){return !readBoxes.isEmpty()||!items.isEmpty();}

    /** The boxes with words, as they are now. */
    List<Boxes.Box> boxes() {
        List<Boxes.Box> out=new ArrayList<>();
        for(Item one:items){Boxes.Box b=one.box();if(!b.empty())out.add(b);}
        return out;
    }
    private List<Boxes.Box> all(){List<Boxes.Box> out=new ArrayList<>();for(Item one:items)out.add(one.box());return out;}

    /** Whether the tab is as it was read: then its text is the text it was read from, letter for letter. */
    private boolean asRead(String page){return page.equals(readPage)&&boxes().equals(readBoxes);}

    /** The tab's words: the page's, then its boxes' lines ({@link Boxes#text}). */
    String text(String page) {
        String p=page==null?"":page;
        if(asRead(p))return readText;
        return Boxes.text(p,all());
    }

    /** Who wrote {@link #text(String)}, or null where the tab is as it was read (its writers as read are the ones). */
    Writers writers(String page,Writers pageWriters) {
        String p=page==null?"":page;
        if(asRead(p))return null;
        List<Writers> words=new ArrayList<>();List<String> lines=new ArrayList<>();
        for(Item one:items){words.add(one.words);lines.add(one.line);}
        return BoxWriters.text(p,pageWriters,all(),words,lines);
    }

    /** The page was written in: the boxes' rows move with the lines that came or went above them. */
    void pageChanged(String now) {
        String was=lastPage;lastPage=now==null?"":now;
        if(items.isEmpty())return;
        List<Boxes.Box> moved=BoxWriters.afterEdit(all(),was,lastPage);
        for(int i=0;i<items.size()&&i<moved.size();i++){items.get(i).row=moved.get(i).row;items.get(i).percent=moved.get(i).percent;}
        dirty=true;
    }

    /** A note only read: its boxes are shown, and cannot be written in, moved or made. */
    void readOnly() {
        for(Item one:items)still(one);
        if(focused!=null)focused.view.clearFocus();
    }
    private void still(Item one) {
        EditText v=one.view;
        v.setKeyListener(null);v.setFocusable(false);v.setFocusableInTouchMode(false);v.setCursorVisible(false);v.setLongClickable(false);
        one.dots.setVisibility(GONE);
    }

    /** A private code in a box is never written down (decision 111): taken out, as save takes them out of the page. */
    void scrub() {
        for(Item one:items) {
            Editable text=one.view.getText();
            List<int[]> codes=PrivateCode.runs(text);
            if(codes.isEmpty())continue;
            android.view.inputmethod.BaseInputConnection.removeComposingSpans(text);
            for(int i=codes.size()-1;i>=0;i--)text.delete(codes.get(i)[0],codes.get(i)[1]);
        }
    }

    // ---- a tap on the paper ---------------------------------------------------------------------------------------------

    /**
     * Where a box would start at a point of the page (the page's own coordinates), or null: on empty paper, to the right of a
     * line's words or under the last line. Not on words, near the end of a line, or at the start of a line under the writing.
     * Asked by a hold on the page, whose menu then offers Write in a box and Paste in a box (the owner, 2026-12-01: "The box
     * should only be accessible form a right click, paste in a box"): a tap no longer starts one.
     */
    Boxes.Box spotAt(float x,float y) {
        Layout out=page.getLayout();
        if(out==null||!host.writable())return null;
        float width=paperWidth();
        float px=x-page.getTotalPaddingLeft()+page.getScrollX(),py=y-page.getTotalPaddingTop()+page.getScrollY();
        if(px<0||px>width||py<0)return null;
        CharSequence text=page.getText();
        int last=out.getLineCount()-1,lineHeight=Math.max(1,page.getLineHeight());
        // Close enough to the end of a line's words, it is that line's end the finger wanted.
        float near=Math.max(far,lineHeight*1.5f);
        int row;
        if(py<out.getLineBottom(last)) {
            int v=out.getLineForVertical((int)py);
            int end=out.getLineEnd(v);
            // Only the last line of a paragraph has paper after its words: a line that wraps is full to the edge.
            if(v<last&&(end==0||text.charAt(end-1)!='\n'))return null;
            // Beside a picture there is no box (docs/PICTURES.md: "a picture line is never a box").
            if(picture(text,out.getLineStart(v),end))return null;
            float words=out.getParagraphDirection(v)==Layout.DIR_RIGHT_TO_LEFT?width:out.getLineMax(v);
            if(px<words+near)return null;
            row=paragraphOf(text,out.getLineStart(v));
        } else {
            if(px<near)return null;
            row=paragraphOf(text,text.length())+(int)((py-out.getLineTop(last))/lineHeight);
        }
        if(Boxes.percent(px,width)>=Boxes.PERCENT_MOST&&px>width-least)return null;
        return Boxes.made(row,px,width);
    }

    /**
     * A box started at a spot {@link #spotAt} gave, the cursor in it, with these words in it (Paste in a box) or none (Write in
     * a box). Not kept until something is written in it.
     */
    void start(Boxes.Box made,String words) {
        if(made==null||!host.writable())return;
        quiet=true;
        Item one;
        try{one=add(made.row,made.percent,"");one.words=Writers.none();one.line=Writers.ME;}finally{quiet=false;}
        place();follow();
        one.view.requestFocus();
        // Pasted: on one line, as a box holds one paragraph (Boxes.oneLine), typed in as the finger would, so it is kept.
        if(words!=null&&!words.isBlank()){String line=words.strip().replaceAll("\\s*\\R\\s*"," ");one.view.getText().insert(0,line);one.view.setSelection(line.length());}
        host.writeIn(one.view);
    }

    /**
     * Whether a stretch of the page holds a picture drawn in the writing (decision 353): its line is full, so a box kept on that
     * row is drawn on the first row under it with room, never beside or over the picture.
     */
    private static boolean picture(CharSequence text,int from,int to) {
        return text instanceof android.text.Spanned&&((android.text.Spanned)text).getSpans(from,Math.max(from,to),PictureSpans.Shown.class).length>0;
    }

    /** A picture in the writing was read, and the lines it takes may have changed: the boxes placed again before the next frame. */
    void again(){dirty=true;invalidate();}

    /** Which page line a place in the page's words is on. */
    private static int paragraphOf(CharSequence text,int offset) {
        int n=0;
        for(int i=0;i<offset&&i<text.length();i++)if(text.charAt(i)=='\n')n++;
        return n;
    }

    private float paperWidth(){return Math.max(1,page.getWidth()-page.getTotalPaddingLeft()-page.getTotalPaddingRight());}

    // ---- one box ----------------------------------------------------------------------------------------------------------

    private Item add(int row,int percent,String words) {
        final EditText view=new EditText(getContext());
        final TextView dots=new TextView(getContext());
        final Item one=new Item(view,dots);
        one.row=row;one.percent=percent;one.words=Writers.unknown(words.length());one.line=Writers.UNKNOWN;
        view.setPadding(0,0,0,0);view.setBackground(null);
        view.setMinHeight(0);view.setMinimumHeight(0);view.setMinWidth(0);view.setMinimumWidth(0);
        view.setGravity(Gravity.TOP|Gravity.START);
        // One paragraph: Enter ends the box, and its words wrap at the paper's edge.
        view.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        view.setHorizontallyScrolling(false);view.setMaxLines(Integer.MAX_VALUE);
        // As the page: the keyboard never takes the note over, and learns from it only where the page lets it (decision 222).
        view.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN
            |(page.getImeOptions()&EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        view.setFilters(new InputFilter[]{(source,start,end,dest,dstart,dend)->{
            String in=source.subSequence(start,end).toString();
            return in.indexOf('\n')<0&&in.indexOf('\r')<0?null:Boxes.oneLine(in);
        }});
        look(view);
        view.setText(words);
        view.setContentDescription(Say.t("{0}",words));
        host.watch(view);
        view.setOnEditorActionListener((v,action,event)->{
            boolean enter=event!=null&&event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER;
            if(action!=EditorInfo.IME_ACTION_DONE&&!enter)return false;
            if(event==null||event.getAction()==android.view.KeyEvent.ACTION_DOWN)end(one);
            return true;
        });
        view.addTextChangedListener(new TextWatcher() {
            String replaced;
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){replaced=!quiet&&count>0&&after>0?s.subSequence(start,start+count).toString():null;}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                if(quiet)return;
                // As on the page (Pad.typed): a keyboard that writes a word again whole leaves the letters it kept to their writer.
                String was=replaced;replaced=null;
                if(was!=null&&was.length()==before) {
                    int same=0,tail=0;
                    while(same<before&&same<count&&was.charAt(same)==s.charAt(start+same))same++;
                    while(tail<before-same&&tail<count-same&&was.charAt(before-1-tail)==s.charAt(start+count-1-tail))tail++;
                    start+=same;before-=same+tail;count-=same+tail;
                }
                one.words.edit(start,before,count,Writers.ME);
                if(one.words.length()!=s.length())one.words=Writers.of(Writers.ME,s.length());
            }
            @Override public void afterTextChanged(Editable e) {
                if(quiet)return;
                view.setContentDescription(Say.t("{0}",e.toString()));
                dirty=true;
                host.changed();
            }
        });
        view.setOnFocusChangeListener((v,has)->{
            if(has){focused=one;edge(one,true);return;}
            if(focused==one)focused=null;
            edge(one,false);
            // Left empty, it is gone (docs/SHEET.md): after the focus has finished moving.
            post(()->{if(!view.hasFocus()&&items.contains(one)&&one.words().isBlank()){drop(one);dirty=true;}});
        });
        // The dots on its left, while it is written in: held, then dragged, it is moved, and lands on a line.
        dots.setText("⠿");dots.setGravity(Gravity.CENTER);dots.setTextColor(faint());
        dots.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        dots.setVisibility(GONE);
        dots.setOnTouchListener(new OnTouchListener() {
            float fromX,fromY,viewX,viewY;boolean held;
            final Runnable hold=()->{held=true;one.dragging=true;dots.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);};
            @Override public boolean onTouch(View v,MotionEvent e) {
                switch(e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if(!host.writable())return false;
                        fromX=e.getRawX();fromY=e.getRawY();viewX=view.getTranslationX();viewY=view.getTranslationY();held=false;
                        if(v.getParent()!=null)v.getParent().requestDisallowInterceptTouchEvent(true);
                        v.postDelayed(hold,ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if(!held) {
                            // The dots do nothing else: a finger that moves on them carries the box at once, held first or not
                            // (the owner, 2026-12-04: "we are not able to drag and move the boxes").
                            int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
                            if(Math.abs(e.getRawX()-fromX)<=slop&&Math.abs(e.getRawY()-fromY)<=slop)return true;
                            v.removeCallbacks(hold);held=true;one.dragging=true;
                        }
                        view.setTranslationX(viewX+e.getRawX()-fromX);view.setTranslationY(viewY+e.getRawY()-fromY);
                        dots.setTranslationX(view.getTranslationX()-dotsWide);dots.setTranslationY(view.getTranslationY());
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.removeCallbacks(hold);
                        boolean drop=held&&e.getActionMasked()==MotionEvent.ACTION_UP;
                        held=false;one.dragging=false;
                        if(drop)moved(one);
                        dirty=true;
                        return true;
                    default: return true;
                }
            }
        });
        items.add(one);
        addView(view,new LayoutParams(least,LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.START));
        addView(dots,new LayoutParams(dotsWide,Math.max(1,page.getLineHeight()),Gravity.TOP|Gravity.START));
        if(!host.writable())still(one);
        return one;
    }

    private void drop(Item one) {
        items.remove(one);
        if(focused==one)focused=null;
        if(carrying==one)carrying=null;
        removeView(one.view);removeView(one.dots);
    }

    // ---- a picture in a box (decision 375) ------------------------------------------------------------------------------

    /**
     * A picture put in a box on a row (Paste in a box, with a picture copied): at the paper's left, a third of the page wide,
     * the page's words beside it. Kept at once, as it has its words.
     */
    void startPicture(int row,PictureLines.Picture picture){startPicture(row,picture,false);}
    /** The same, and where {@code carry} is set the picture follows the next finger put on it (Drag to move). */
    void startPicture(int row,PictureLines.Picture picture,boolean carry) {
        if(picture==null||!host.writable())return;
        Boxes.Box made=Boxes.pictured(row,picture);
        quiet=true;
        Item one;
        try{one=add(made.row,made.percent,made.words);one.words=Writers.of(Writers.ME,made.words.length());one.line=Writers.ME;}finally{quiet=false;}
        if(carry){if(carrying!=null)carrying.view.setAlpha(1f);carrying=one;one.view.setAlpha(0.75f);}
        dirty=true;invalidate();page.invalidate();
        host.changed();
    }

    /** A box whose words are a picture's line, the note having that file: drawn as the picture from now on, not written in. */
    private void asPicture(final Item one,PictureLines.Picture p) {
        one.picture=p;one.drawn=null;
        still(one);
        EditText v=one.view;
        v.setTextColor(0);v.setHintTextColor(0);v.setHighlightColor(0);
        // Its line is its words still, so it is kept as any box; unseen, and never slid about inside the picture.
        v.setMovementMethod(null);v.setTextSize(TypedValue.COMPLEX_UNIT_PX,1);
        v.setContentDescription(Say.t("{0}",p.words));
        v.setClickable(true);
        // A finger on the picture slides the page under it as anywhere else: what it does is handed to the page, but for a
        // plain tap, which is the picture's own.
        v.setOnTouchListener(new OnTouchListener() {
            float fromX,fromY,viewX,viewY;boolean moved,held,carriedFar;
            // Held still, then moved: the picture is carried anywhere on the page, and lands on the line it is let go on, as
            // far across as it was let go (the owner, 2026-12-04: "we are not able to drag and move the boxes, with image or
            // text in it", then "move the box freely anywhere in the note").
            final Runnable hold=()->{
                if(moved||!host.writable()||!items.contains(one))return;
                held=true;carriedFar=false;one.dragging=true;viewX=v.getTranslationX();viewY=v.getTranslationY();
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);v.setAlpha(0.75f);
                MotionEvent stop=MotionEvent.obtain(android.os.SystemClock.uptimeMillis(),android.os.SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,0,0,0);
                page.dispatchTouchEvent(stop);stop.recycle();
                if(v.getParent()!=null)v.getParent().requestDisallowInterceptTouchEvent(true);
            };
            @Override public boolean onTouch(View w,MotionEvent e) {
                int what=e.getActionMasked();
                if(what==MotionEvent.ACTION_DOWN) {
                    fromX=e.getRawX();fromY=e.getRawY();moved=false;held=false;
                    // Move was chosen in its menu: it follows the finger from the first touch.
                    if(carrying==one)hold.run();else w.postDelayed(hold,ViewConfiguration.getLongPressTimeout());
                }
                else if(what==MotionEvent.ACTION_MOVE&&!held) {
                    int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
                    if(Math.abs(e.getRawX()-fromX)>slop||Math.abs(e.getRawY()-fromY)>slop){moved=true;w.removeCallbacks(hold);}
                }
                if(held) {
                    if(what==MotionEvent.ACTION_MOVE) {
                        int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
                        if(Math.abs(e.getRawX()-fromX)>slop||Math.abs(e.getRawY()-fromY)>slop)carriedFar=true;
                        w.setTranslationX(viewX+e.getRawX()-fromX);w.setTranslationY(viewY+e.getRawY()-fromY);
                    }
                    else if(what==MotionEvent.ACTION_UP||what==MotionEvent.ACTION_CANCEL) {
                        boolean chosen=carrying==one;
                        held=false;one.dragging=false;w.setAlpha(1f);if(chosen)carrying=null;
                        // Held and let go where it was: its menu, as a hold on a picture in the writing opens one (the owner,
                        // 2026-12-05: "a long push doesnt bring the menu anymore").
                        if(what==MotionEvent.ACTION_UP&&!carriedFar&&!chosen)w.performClick();
                        else if(what==MotionEvent.ACTION_UP)carried(one);
                        dirty=true;invalidate();page.invalidate();
                    }
                    return true;
                }
                if(what==MotionEvent.ACTION_UP||what==MotionEvent.ACTION_CANCEL)w.removeCallbacks(hold);
                boolean tap=what==MotionEvent.ACTION_UP&&!moved&&e.getEventTime()-e.getDownTime()<ViewConfiguration.getLongPressTimeout();
                MotionEvent to=MotionEvent.obtain(e);
                to.offsetLocation(w.getTranslationX()-page.getLeft(),w.getTranslationY()-page.getTop());
                if(tap)to.setAction(MotionEvent.ACTION_CANCEL);
                page.dispatchTouchEvent(to);to.recycle();
                if(tap)w.performClick();
                return true;
            }
        });
        v.setOnClickListener(tapped->host.pictureTapped(v,new Chosen() {
            @Override public String id(){return one.picture==null?"":one.picture.id;}
            @Override public boolean half(){return one.picture!=null&&one.picture.width>=PictureLines.HALF;}
            @Override public boolean first(){return one.row<=0;}
            @Override public void resize() {
                if(!host.writable()||!items.contains(one))return;
                Boxes.Box now=Boxes.resized(one.box(),!half());
                if(now==null)return;
                quiet=true;try{one.view.setText(now.words);}finally{quiet=false;}
                one.words=Writers.of(Writers.ME,now.words.length());one.line=Writers.ME;
                one.picture=Boxes.pictureOf(now);one.drawn=null;
                dirty=true;invalidate();page.invalidate();host.changed();
            }
            @Override public void move(int by) {
                if(!host.writable()||!items.contains(one))return;
                int to=Math.max(0,Math.min(Boxes.ROW_MOST,one.row+by));
                if(to==one.row)return;
                one.row=to;one.line=Writers.ME;
                dirty=true;invalidate();page.invalidate();host.changed();
            }
            @Override public void carry() {
                if(!host.writable()||!items.contains(one))return;
                if(carrying!=null&&carrying!=one)carrying.view.setAlpha(1f);
                carrying=one;one.view.setAlpha(0.75f);
                one.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
            @Override public void remove() {
                if(!host.writable()||!items.contains(one))return;
                drop(one);
                dirty=true;invalidate();page.invalidate();host.changed();
            }
        }));
    }

    /**
     * A picture let go after it was held and carried: on the page line nearest where its top was let go, as far across as it
     * was let go. At the paper's edge the words run beside it; anywhere else it lies beside them (Boxes.freePicture).
     */
    private void carried(Item one) {
        float left=page.getLeft()+page.getTotalPaddingLeft()-page.getScrollX(),top=page.getTop()+page.getTotalPaddingTop()-page.getScrollY();
        int to=Math.max(0,Math.min(Boxes.ROW_MOST,rowAt(one.view.getTranslationY()-top+page.getLineHeight()/2f)));
        // Too near the edge to leave words a column on its left, it is at the edge, the words beside it.
        float let=one.view.getTranslationX()-left;
        int across=let<paperWidth()*0.2f?0:Boxes.picturePercent(let,paperWidth(),one.wide);
        if(to==one.row&&across==one.percent)return;
        one.row=to;one.percent=across;one.line=Writers.ME;
        host.changed();
    }

    /** Whether a point of the page (its touch coordinates) is on a picture in a box: a hold there starts no box. */
    boolean onPicture(float x,float y) {
        for(Item one:items) {
            if(one.picture==null||one.spot==null)continue;
            float left=one.view.getTranslationX()-page.getLeft(),top=one.view.getTranslationY()-page.getTop();
            if(x>=left&&x<=left+one.wide&&y>=top&&y<=top+one.high)return true;
        }
        return false;
    }

    /** A picture box's picture, drawn where it is read; a pale space meanwhile, asked for once. */
    private void draw(final Item one) {
        int widest=Math.max(1,Math.round(paper));
        PictureSpans.Loaded got=host.picture(one.picture.id,widest,asked.contains(one.picture.id)?null:()->{asked.remove(one.picture.id);dirty=true;for(Item each:items)each.drawn=null;invalidate();page.invalidate();});
        asked.add(one.picture.id);
        int line=Math.max(1,page.getLineHeight());
        int[] size=PicturePage.size(Math.round(paper),Boxes.pictureWide(one.picture.width),got==null?0:got.wide,got==null?0:got.high,line,0);
        one.wide=size[0];one.high=size[1];
        String key=one.picture.id+(got==null||got.picture==null?":none":":read");
        if(key.equals(one.drawn))return;
        one.drawn=key;
        if(got!=null&&got.picture!=null&&!got.picture.isRecycled())one.view.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(),got.picture));
        else{GradientDrawable pale=new GradientDrawable();pale.setColor(0x14000000);pale.setCornerRadius(6*getResources().getDisplayMetrics().density);one.view.setBackground(pale);}
        one.view.setPadding(0,0,0,0);
    }

    /**
     * The page's words given room beside the pictures (decision 375), paragraph by paragraph from the top, each laid out
     * again before the next is measured: a paragraph that begins beside a picture begins after it for as many lines as reach
     * the picture's foot. Each picture begins on its row, or on the first under the picture before it. Fills each picture's
     * rows, and its row where it was moved down.
     */
    private void flow(Layout out,List<Boxes.Box> boxes) {
        android.text.Editable text=page.getText();
        List<Integer> order=Boxes.picturesInOrder(boxes,i->items.get(i).picture!=null&&!Boxes.freePicture(boxes.get(i)));
        java.util.Set<Beside> kept=new java.util.HashSet<>();
        int length=text.length(),lines=paragraphOf(text,length)+1,line=Math.max(1,page.getLineHeight());
        int next=0,at=0,margin=0;float foot=-1;Item open=null;
        for(int p=0;p<lines;p++) {
            int e=TextUtils.indexOf(text,'\n',at);if(e<0)e=length;
            int first=out.getLineForOffset(at),top=out.getLineTop(first);
            if(next<order.size()&&boxes.get(order.get(next)).row<=p&&top>=foot) {
                open=items.get(order.get(next++));
                open.rows=0;open.right=out.getParagraphDirection(first)==Layout.DIR_RIGHT_TO_LEFT;
                foot=top+open.high;margin=open.wide+gap;
            }
            int beside=open!=null&&!picture(text,at,e)?Boxes.beside(top,foot,line):0;
            if(open!=null&&foot>top)open.rows++;
            int end=Math.min(length,e+1);
            Beside[] had=text.getSpans(at,end,Beside.class);
            Beside same=null;
            for(Beside one:had)if(same==null&&beside>0&&one.margin==margin&&one.lines==beside&&text.getSpanStart(one)==at&&text.getSpanEnd(one)==end)same=one;
            for(Beside one:had)if(one!=same&&text.getSpanStart(one)>=at&&!kept.contains(one))text.removeSpan(one);
            if(beside>0&&end>at) {
                if(same==null){same=new Beside(margin,beside);text.setSpan(same,at,end,android.text.Spanned.SPAN_PARAGRAPH);}
                kept.add(same);
            }
            at=e+1;
        }
        for(Beside one:text.getSpans(0,length,Beside.class))if(!kept.contains(one))text.removeSpan(one);
        flowed=!kept.isEmpty();
        // Past the last line the paper is empty: a picture goes on down it, one ruled line per row.
        int bottom=out.getLineBottom(out.getLineCount()-1),under=0;
        if(open!=null&&foot>bottom){open.rows+=(int)Math.ceil((foot-bottom)/line);under=Math.max(under,Math.round(foot-bottom));}
        int row=lines;
        if(open!=null)row=Math.max(row,lines+(int)Math.ceil(Math.max(0,foot-bottom)/line));
        while(next<order.size()) {
            Item one=items.get(order.get(next));
            row=Math.max(row,boxes.get(order.get(next)).row);
            one.rows=Math.max(1,(int)Math.ceil(one.high/(float)line));one.right=false;
            under=Math.max(under,(row-lines+1+one.rows)*line);
            row+=one.rows;next++;
        }
    }

    /**
     * The page's words parted either side of each picture carried away from the edge: on every line of the paper the picture
     * lies on, the last space before the picture's left is drawn wide enough to reach past its right ({@link Gap}), line by
     * line from the top, each laid out again before the next is looked at. A line that ends before the picture is left as it
     * is; one whose first word reaches under the picture parts at its first space. Words written right to left are not parted.
     */
    private void part(Layout out,boolean pictures) {
        android.text.Editable text=page.getText();
        // Left alone where the words are parted already as they should be: placing again changes nothing, so it settles.
        if(pictures&&parted&&parting(out,false))return;
        if(parted)for(Gap one:text.getSpans(0,text.length(),Gap.class))text.removeSpan(one);
        parted=false;
        for(Item one:items)one.freeTop=-1;
        if(pictures)parting(page.getLayout(),true);
    }
    /** The picture whose menu's Move was chosen, until it has been carried once. */
    private Item carrying;
    /** Whether any of the page's spaces is drawn wide for a picture. */
    private boolean parted;
    /** The parting made ({@code make}), or looked at: whether the page's wide spaces are exactly those it would make. */
    private boolean parting(Layout out,boolean make) {
        android.text.Editable text=page.getText();
        if(out==null)return false;
        int found=0;
        List<Boxes.Box> boxes=all();
        int line=Math.max(1,page.getLineHeight());
        for(int i:Boxes.picturesInOrder(boxes,at->items.get(at).picture!=null&&Boxes.freePicture(boxes.get(at)))) {
            Item one=items.get(i);
            out=page.getLayout();if(out==null)return false;
            int length=text.length(),paragraphs=paragraphOf(text,length)+1,row=boxes.get(i).row;
            int last=out.getLineCount()-1,top;
            if(row<paragraphs){int at=0;for(int p=0;p<row;p++)at=TextUtils.indexOf(text,'\n',at)+1;top=out.getLineTop(out.getLineForOffset(at));}
            else top=out.getLineTop(last)+(row-(paragraphs-1))*line;
            int left=Math.round(Math.max(0,Math.min(boxes.get(i).percent*paper/100f,paper-one.wide)));
            one.freeTop=top;one.freeLeft=left;one.right=false;
            int reach=left+one.wide+gap;
            for(int v=out.getLineForVertical(top);v<out.getLineCount()&&out.getLineTop(v)<top+one.high;v++) {
                if(out.getLineTop(v)<top||out.getParagraphDirection(v)==Layout.DIR_RIGHT_TO_LEFT)continue;
                int from=out.getLineStart(v),to=out.getLineEnd(v);
                if(picture(text,from,to)||out.getLineMax(v)<=left-gap)continue;
                int at=-1;
                for(int k=from;k<to&&k<length;k++) {
                    char c=text.charAt(k);
                    if(c!=' '&&c!='\t')continue;
                    if(out.getPrimaryHorizontal(k)<=left)at=k;else break;
                }
                // No space before the picture on this line (one long word, a link): parted after the last letter that ends
                // before it (the owner's screen, 2026-12-05: letters ran under the picture).
                if(at<0) {
                    android.text.TextPaint ink=page.getPaint();
                    for(int k=from;k<to-1&&k<length;k++) {
                        char c=text.charAt(k);
                        if(c=='\n'||Character.isSurrogate(c)||Character.isSurrogate(text.charAt(k+1)))continue;
                        if(out.getPrimaryHorizontal(k)+ink.measureText(text,k,k+1)<=left)at=k;else break;
                    }
                }
                if(at<0)continue;
                int wide=Math.round(reach-out.getPrimaryHorizontal(at));
                if(wide<=0)continue;
                if(!make) {
                    Gap[] there=text.getSpans(at,at+1,Gap.class);
                    if(there.length!=1||text.getSpanStart(there[0])!=at||Math.abs(there[0].wide-wide)>1)return false;
                    found++;continue;
                }
                text.setSpan(new Gap(wide),at,at+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);parted=true;
                out=page.getLayout();if(out==null)return false;
            }
        }
        return make||found==text.getSpans(0,text.length(),Gap.class).length;
    }

    /** No picture is left: the page's words take the whole paper again. */
    private void unflow() {
        if(!flowed&&page.under==0)return;
        android.text.Editable text=page.getText();
        for(Beside one:text.getSpans(0,text.length(),Beside.class))text.removeSpan(one);
        flowed=false;page.under=0;
    }

    /** A box let go after its dots were dragged: on the line nearest where its top was let go, as far across as it was. */
    private void moved(Item one) {
        float left=page.getLeft()+page.getTotalPaddingLeft()-page.getScrollX(),top=page.getTop()+page.getTotalPaddingTop()-page.getScrollY();
        float x=one.view.getTranslationX()-left,y=one.view.getTranslationY()-top+page.getLineHeight()/2f;
        Boxes.Box there=one.box().at(rowAt(y),Boxes.percent(Math.max(0,x),paperWidth()));
        if(there.row==one.row&&there.percent==one.percent)return;
        one.row=there.row;one.percent=there.percent;one.line=Writers.ME;
        dirty=true;
        host.changed();
        one.view.requestFocus();
    }

    /** Enter in a box: it ends, and the cursor goes to the page under it. */
    private void end(Item one) {
        int rows=one.spot==null?1:one.spot.rows;
        host.backToPage(one.row+rows);
    }

    /** The page line at a height of the page's words. */
    private int rowAt(float y) {
        Layout out=page.getLayout();
        if(out==null||y<=0)return 0;
        int last=out.getLineCount()-1;
        CharSequence text=page.getText();
        if(y<out.getLineBottom(last))return paragraphOf(text,out.getLineStart(out.getLineForVertical((int)y)));
        return paragraphOf(text,text.length())+(int)((y-out.getLineTop(last))/Math.max(1,page.getLineHeight()));
    }

    /** A box looks as the page does: its size, its ink, its letters and its line spacing (decision 349's per-tab look). */
    private void look(EditText view) {
        if(view.getTextSize()!=page.getTextSize())view.setTextSize(TypedValue.COMPLEX_UNIT_PX,page.getTextSize());
        if(view.getTypeface()!=page.getTypeface())view.setTypeface(page.getTypeface());
        if(view.getCurrentTextColor()!=page.getCurrentTextColor())view.setTextColor(page.getCurrentTextColor());
        if(view.getLineSpacingExtra()!=page.getLineSpacingExtra()||view.getLineSpacingMultiplier()!=page.getLineSpacingMultiplier())
            view.setLineSpacing(page.getLineSpacingExtra(),page.getLineSpacingMultiplier());
        if(view.getIncludeFontPadding()!=page.getIncludeFontPadding())view.setIncludeFontPadding(page.getIncludeFontPadding());
    }

    private int faint(){int ink=page.getCurrentTextColor();return (ink&0x00FFFFFF)|0x70000000;}

    /** The dashed edge and the dots, only while the box is written in. */
    private void edge(Item one,boolean on) {
        if(!on){one.view.setBackground(null);one.dots.setVisibility(GONE);return;}
        GradientDrawable dashed=new GradientDrawable();
        float dp=getResources().getDisplayMetrics().density;
        dashed.setStroke(Math.max(1,Math.round(dp)),faint(),4*dp,3*dp);dashed.setCornerRadius(3*dp);
        int out=Math.round(3*dp);
        one.view.setBackground(new InsetDrawable(dashed,-out,-out,-out,-out));
        // The background was given padding of its own by nothing: the words stay where the line puts them.
        one.view.setPadding(0,0,0,0);
        if(host.writable())one.dots.setVisibility(VISIBLE);
    }

    // ---- where each box is drawn --------------------------------------------------------------------------------------------

    /** Every box placed again (Boxes.place) from the page as it is laid out now. */
    private void place() {
        dirty=false;
        Layout out=page.getLayout();
        laidOut=out;laidWidth=page.getWidth();laidSize=page.getTextSize();
        // A tab with no box costs nothing: an ordinary note's typing is not slowed by any of this.
        if(out==null)return;
        if(items.isEmpty()){unflow();if(parted)part(out,false);return;}
        paper=paperWidth();
        // The boxes that are pictures (decision 375): known as such once the note's files are, sized, and the page's words
        // given room beside them before anything is measured.
        boolean pictures=false;
        java.util.Set<String> files=host.pictureFiles();
        for(Item one:items) {
            if(one.picture==null){PictureLines.Picture p=PictureLines.parse(one.words());if(p!=null&&files!=null&&files.contains(p.id))asPicture(one,p);}
            if(one.picture!=null){draw(one);pictures=true;}
        }
        if(pictures)flow(out,all());else unflow();
        part(out,pictures);
        CharSequence text=page.getText();
        int lines=paragraphOf(text,text.length())+1;
        float[] ends=new float[lines];tops=new int[lines];starts=new int[lines];final boolean[] wrapped=new boolean[lines];
        int at=0;
        for(int p=0;p<lines;p++) {
            int e=TextUtils.indexOf(text,'\n',at);if(e<0)e=text.length();
            int v=out.getLineForOffset(e);
            starts[p]=at;tops[p]=out.getLineTop(v);wrapped[p]=out.getLineForOffset(at)!=v;
            ends[p]=out.getParagraphDirection(v)==Layout.DIR_RIGHT_TO_LEFT||picture(text,at,e)?paper:out.getLineMax(v);
            at=e+1;
        }
        for(Item one:items){if(one.picture!=null)continue;look(one.view);
            ViewGroup.LayoutParams dotsAt=one.dots.getLayoutParams();int high=Math.max(1,page.getLineHeight());
            if(dotsAt.height!=high){dotsAt.height=high;one.dots.setLayoutParams(dotsAt);}
            if(one.dots.getTextSize()!=page.getTextSize())one.dots.setTextSize(TypedValue.COMPLEX_UNIT_PX,page.getTextSize());}
        final List<Boxes.Box> boxes=all();
        List<Boxes.Spot> spots=Boxes.place(ends,paper,gap,least,boxes,new Boxes.Measure() {
            @Override public float width(int box) {
                String words=items.get(box).words();
                return words.isEmpty()?least:items.get(box).view.getPaint().measureText(words)+cursorRoom;
            }
            @Override public float pictureWide(int box){return items.get(box).picture==null?0:Math.max(1,items.get(box).wide);}
            @Override public int pictureRows(int box,int row) {
                Item one=items.get(box);
                if(!Boxes.freePicture(boxes.get(box)))return Math.max(1,one.rows);
                // Away from the edge: the page lines from its row whose tops it reaches down past.
                int foot=rowTop(row)+one.high,n=1;
                while(n<Boxes.ROW_MOST&&rowTop(row+n)<foot)n++;
                return n;
            }
            @Override public boolean wraps(int row){return row>=0&&row<wrapped.length&&wrapped[row];}
            @Override public boolean around(){return true;}
            @Override public int rows(int box,float room) {
                EditText v=items.get(box).view;String words=v.getText().toString();
                if(words.isEmpty())return 1;
                return StaticLayout.Builder.obtain(words,0,words.length(),v.getPaint(),Math.max(1,(int)room))
                    .setLineSpacing(v.getLineSpacingExtra(),v.getLineSpacingMultiplier()).setIncludePad(v.getIncludeFontPadding())
                    .build().getLineCount();
            }
        });
        int under=0;
        for(int i=0;i<items.size()&&i<spots.size();i++) {
            Item one=items.get(i);Boxes.Spot s=spots.get(i);
            one.spot=s;
            int wide=(int)Math.ceil(s.rows>1?s.room:Math.min(s.room,s.end-s.x));
            wide=Math.max(1,wide);
            ViewGroup.LayoutParams size=one.view.getLayoutParams();
            if(one.picture!=null) {
                int w=Math.max(1,one.wide),h=Math.max(1,one.high);
                if(size.width!=w||size.height!=h){size.width=w;size.height=h;one.view.setLayoutParams(size);}
                if(Boxes.freePicture(boxes.get(i)))one.right=false;
                // As far as any picture reaches under the last line of words, the page can be brought up to show it.
                under=Math.max(under,(one.freeTop>=0?one.freeTop:rowTop(s.row))+h-out.getLineBottom(out.getLineCount()-1));
                continue;
            }
            if(size.width!=wide){size.width=wide;one.view.setLayoutParams(size);}
        }
        if(pictures&&page.under!=under){page.under=under;page.invalidate();}
    }

    /** The top of a page line in the page's words: a line of words, or one ruled line per row past the last. */
    private int rowTop(int row) {
        if(tops.length==0)return row*Math.max(1,page.getLineHeight());
        if(row<tops.length)return tops[row];
        return tops[tops.length-1]+(row-(tops.length-1))*Math.max(1,page.getLineHeight());
    }

    /** Each box put where its spot is on the screen, with the page as it is scrolled now; nothing drawn off the paper. */
    private void follow() {
        float left=page.getLeft()+page.getTotalPaddingLeft()-page.getScrollX(),top=page.getTop()+page.getTotalPaddingTop()-page.getScrollY();
        for(Item one:items) {
            if(one.spot==null||one.dragging)continue;
            float x=left+(one.picture!=null&&one.right?Math.max(0,paper-one.wide):one.spot.x),y=top+rowTop(one.spot.row);
            if(one.picture!=null&&one.freeTop>=0){x=left+one.freeLeft;y=top+one.freeTop;}
            if(one.view.getTranslationX()!=x)one.view.setTranslationX(x);
            if(one.view.getTranslationY()!=y)one.view.setTranslationY(y);
            if(one.dots.getTranslationX()!=x-dotsWide)one.dots.setTranslationX(x-dotsWide);
            if(one.dots.getTranslationY()!=y)one.dots.setTranslationY(y);
        }
        int fromTop=page.getTop()+Math.max(0,page.getTotalPaddingTop()-Math.round(3*getResources().getDisplayMetrics().density));
        // The page's own padding, not getTotalPaddingBottom: that one counts the empty paper under the last line of words as
        // padding, which cut a picture off where the writing ended (the owner's screens, 2026-12-04).
        int toBottom=page.getBottom()-page.getCompoundPaddingBottom();
        if(clip.left!=0||clip.top!=fromTop||clip.right!=getWidth()||clip.bottom!=toBottom){clip.set(0,fromTop,getWidth(),toBottom);setClipBounds(new Rect(clip));}
    }

    /** A box brought into view on the page, if it is not. */
    private void reveal(Item one) {
        if(one.spot==null)place();
        if(one.spot==null)return;
        int line=Math.max(1,page.getLineHeight());
        int y=rowTop(one.spot.row),high=one.spot.rows*line;
        int seen=page.getHeight()-page.getTotalPaddingTop()-page.getCompoundPaddingBottom();
        int scroll=page.getScrollY();
        if(y>=scroll&&y+high<=scroll+seen)return;
        page.scrollTo(page.getScrollX(),Math.max(0,y-Math.max(0,seen/3)));
    }

    // ---- find ------------------------------------------------------------------------------------------------------------

    /** Where the words looked for are in the boxes, in order: {box, from, to}, box counted among those with words. */
    List<int[]> find(String wanted) {
        List<int[]> out=new ArrayList<>();
        if(wanted==null||wanted.isEmpty())return out;
        int n=0;
        for(Item one:items) {
            if(one.words().isBlank()||one.picture!=null)continue;
            String said=one.words().toLowerCase(java.util.Locale.ROOT);
            for(int from=said.indexOf(wanted);from>=0;from=said.indexOf(wanted,from+wanted.length()))out.add(new int[]{n,from,from+wanted.length()});
            n++;
        }
        return out;
    }

    /** Matches in the boxes marked as the find bar marks the page; the one in hand brought into view, the cursor on it. */
    void mark(List<int[]> found,int current,int now,int other) {
        unmark();
        List<Item> written=new ArrayList<>();
        for(Item one:items)if(!one.words().isBlank()&&one.picture==null)written.add(one);
        for(int i=0;i<found.size();i++) {
            int[] at=found.get(i);
            if(at[0]>=written.size())continue;
            Item one=written.get(at[0]);
            if(at[2]>one.view.length())continue;
            Object mark=new android.text.style.BackgroundColorSpan(i==current?now:other);
            one.view.getText().setSpan(mark,at[1],at[2],android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);marks.add(mark);
            if(i==current) {
                reveal(one);
                if(host.writable()&&one.view.isFocusable()){one.view.requestFocus();one.view.setSelection(at[1],at[2]);}
            }
        }
    }

    /** The find bar's marks taken off the boxes. */
    void unmark() {
        for(Item one:items)for(Object mark:marks)one.view.getText().removeSpan(mark);
        marks.clear();
    }
}
