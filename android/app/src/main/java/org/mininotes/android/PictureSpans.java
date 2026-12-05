// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Editable;
import android.text.Layout;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ReplacementSpan;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Pictures in the writing on the phone (decision 353, docs/PICTURES.md): each picture line of the page whose file the note has
 * is drawn as its picture, over the line's words, at its width of the paper, taking whole writing lines; any other line stays
 * words, so nothing is ever hidden. The words stay in the page as they are: copying, saving, merging and history see the line.
 *
 * <p>The rules are {@link PictureLines}'s and {@link PicturePage}'s; this only draws. The pictures are read off the interface
 * thread by the {@link Loader}, made no wider than the paper, and kept a while in a {@link Cache} the screen owns.
 */
final class PictureSpans {
    /** Reads one of the note's pictures, made no wider than {@code widest}, and hands it back on the interface thread (null if unreadable). */
    interface Loader { void load(String id,int widest,Consumer<Loaded> then); }

    /** A picture read: drawn at most this big, and how big it is itself, upright. */
    static final class Loaded {
        final Bitmap picture;final int wide,high;
        Loaded(Bitmap picture,int wide,int high){this.picture=picture;this.wide=wide;this.high=high;}
    }

    /** The pictures read lately, by file id: a note opened again draws them at once. */
    static final class Cache extends android.util.LruCache<String,Loaded> {
        Cache(){super((int)Math.min(48L*1024*1024,Runtime.getRuntime().maxMemory()/8));}
        @Override protected int sizeOf(String id,Loaded one){return one.picture==null?1:Math.max(1,one.picture.getAllocationByteCount());}
    }

    private final Pad page;
    private final Loader loader;
    private final Cache cache;
    /** The note's own picture files, by id: only their lines are drawn as pictures. */
    private Set<String> files=Collections.emptySet();
    /** The ids being read now, so a picture is asked for once. */
    private final Set<String> asking=new HashSet<>();
    /** The ids that could not be read: drawn as a pale space with their words, not asked for again. */
    private final Set<String> unreadable=new HashSet<>();
    private final Paint ground=new Paint(),edge=new Paint(Paint.ANTI_ALIAS_FLAG),said=new Paint(Paint.ANTI_ALIAS_FLAG),drawing=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final float dp;
    /** The chosen picture's outline, made once rather than at every frame. */
    private final RectF outline=new RectF();
    /** Told when a picture read changed how many lines it takes: what is laid over the page (the boxes) is placed again. */
    Runnable laidOut;

    PictureSpans(Pad page,Loader loader,Cache cache) {
        this.page=page;this.loader=loader;this.cache=cache;
        dp=page.getResources().getDisplayMetrics().density;
        edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(2*dp);
        colours(0x14000000,0xFF1A73E8,0xFF5F6368);
        // After every change of the words, the page's own watchers first: a picture line written, pasted, moved or broken is
        // drawn as it now is at once, so a picture never stands over words that are no longer its line.
        page.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
            @Override public void afterTextChanged(Editable e){refresh();}
        });
    }

    /** The colours a picture is drawn with: the pale space before it is read, the outline when it is chosen, its words meanwhile. */
    void colours(int blank,int outline,int words) {
        ground.setColor(blank);edge.setColor(outline);said.setColor(words);
        page.invalidate();
    }

    /** The note's picture files, known: their lines are drawn as pictures from now on. */
    void files(Set<String> ids) {
        Set<String> now=ids==null?Collections.emptySet():new HashSet<>(ids);
        if(now.equals(files))return;
        files=now;
        // A file that could not be read may have arrived since (a shared note's words can come before its pictures).
        unreadable.clear();
        refresh();
    }

    /** The ids of the pictures that can be drawn: the note's own picture files. */
    Set<String> files(){return Collections.unmodifiableSet(files);}

    /** Every picture line of the page drawn as it now is: a span put on each one shown, taken off any line that is not one now. */
    void refresh() {
        Editable text=page.getText();
        if(text==null)return;
        Shown[] had=text.getSpans(0,text.length(),Shown.class);
        if(had.length==0&&(files.isEmpty()||!PictureLines.any(text.toString())))return;
        List<PictureLines.Picture> want=PictureLines.shown(text.toString(),files);
        for(Shown one:had) {
            int from=text.getSpanStart(one),to=text.getSpanEnd(one);
            // By place, not by equals: two lines showing the same picture are two pictures.
            int same=-1;
            for(int i=0;i<want.size()&&same<0;i++){PictureLines.Picture p=want.get(i);if(p.from==from&&p.to==to&&p.id.equals(one.id)&&p.width==one.percent&&p.words.equals(one.words))same=i;}
            if(same>=0)want.remove(same);else text.removeSpan(one);
        }
        for(PictureLines.Picture p:want)text.setSpan(new Shown(p.id,p.width,p.words),p.from,p.to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** The picture drawn at a point of the page (its touch coordinates), or null where there is none. */
    Shown at(float x,float y) {
        Shown one=onLine(y);
        float px=x-page.getTotalPaddingLeft()+page.getScrollX();
        return one!=null&&!one.drawn.isEmpty()&&px>=one.drawn.left-4*dp&&px<=one.drawn.right+4*dp?one:null;
    }

    /** The picture on the layout line at a point of the page, wherever across it the point is; null where that line is words. */
    Shown onLine(float y) {
        Layout out=page.getLayout();
        if(out==null)return null;
        int py=(int)(y-page.getTotalPaddingTop()+page.getScrollY());
        int v=out.getLineForVertical(py);
        // Under the last line is the paper, not the picture: a tap there makes lines as it always did.
        if(py<out.getLineTop(v)||py>=out.getLineBottom(v))return null;
        Shown[] there=page.getText().getSpans(out.getLineStart(v),out.getLineEnd(v),Shown.class);
        return there.length==0?null:there[0];
    }

    /** Which line of the page's words a picture drawn is on, or -1 where it has been taken off. */
    int lineOf(Shown one) {
        Editable text=page.getText();
        int from=text.getSpanStart(one);
        return from<0?-1:PictureLines.lineOf(text.toString(),from);
    }

    /** One picture chosen (an outline round it) or let go. */
    void choose(Shown one,boolean chosen){if(one!=null){one.chosen=chosen;page.invalidate();}}

    /** The paper's width, the room a whole picture has. */
    private int paper() {
        int w=page.getWidth()-page.getTotalPaddingLeft()-page.getTotalPaddingRight();
        return w>0?w:page.getResources().getDisplayMetrics().widthPixels;
    }

    /** One writing line's height and the spacing under it, as the page lays its words out. */
    private int[] unit(Paint paint) {
        Paint.FontMetricsInt own=paint.getFontMetricsInt();
        int words=own.descent-own.ascent;
        int spacing=Math.round(words*(page.getLineSpacingMultiplier()-1)+page.getLineSpacingExtra());
        return new int[]{Math.max(1,words+spacing),Math.max(0,spacing),own.descent};
    }

    /** A picture read, or being asked for: what is known of its size so far. */
    private Loaded known(String id) {
        Loaded got=cache.get(id);
        if(got!=null||asking.contains(id)||unreadable.contains(id))return got;
        asking.add(id);
        final int widest=paper();
        loader.load(id,widest,loaded->{
            asking.remove(id);
            if(loaded==null||loaded.picture==null){unreadable.add(id);page.invalidate();return;}
            cache.put(id,loaded);
            again(id);
        });
        return null;
    }

    /**
     * A picture now read is laid out again where it is drawn: its height known, the lines it takes may change. Taking its span
     * off and putting it back lays only its own paragraph out again.
     */
    private void again(String id) {
        Editable text=page.getText();
        for(Shown one:text.getSpans(0,text.length(),Shown.class)) {
            if(!one.id.equals(id))continue;
            int from=text.getSpanStart(one),to=text.getSpanEnd(one);
            if(from<0)continue;
            text.removeSpan(one);text.setSpan(one,from,to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        page.invalidate();
        if(laidOut!=null)laidOut.run();
    }

    /**
     * One picture drawn over its line's words: as wide as its share of the paper, as high as it needs, the line made as many
     * writing lines tall as that takes, so the words after it sit on the rules again (PICTURES.md: "a picture takes as many
     * lines as its height needs").
     */
    final class Shown extends ReplacementSpan {
        final String id,words;final int percent;
        boolean chosen;
        /** Where it was last drawn, in the page's own coordinates: a tap is matched against it. Empty until it is drawn. */
        final RectF drawn=new RectF();

        Shown(String id,int percent,String words){this.id=id;this.percent=percent;this.words=words;}

        private int[] size(Paint paint) {
            Loaded got=known(id);
            int[] u=unit(paint);
            return PicturePage.size(paper(),percent,got==null?0:got.wide,got==null?0:got.high,u[0],u[1]);
        }

        @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm) {
            int[] s=size(paint);
            if(fm!=null) {
                int[] u=unit(paint);
                // As many lines as it takes, less the spacing the page puts under every line itself.
                int tall=s[2]*u[0]-u[1];
                fm.descent=u[2];fm.ascent=u[2]-tall;
                fm.top=fm.ascent;fm.bottom=fm.descent;fm.leading=0;
            }
            return s[0];
        }

        @Override public void draw(Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint paint) {
            int[] s=size(paint),u=unit(paint);
            int room=Math.max(s[1],s[2]*u[0]-u[1]);
            float t=top+Math.max(0,(room-s[1])/2f);
            RectF at=drawn;at.set(x,t,x+s[0],t+s[1]);
            Loaded got=cache.get(id);
            if(got!=null&&got.picture!=null&&!got.picture.isRecycled())canvas.drawBitmap(got.picture,null,at,drawing);
            else {
                canvas.drawRoundRect(at,6*dp,6*dp,ground);
                // Its words meanwhile, so a picture still being read, or one that cannot be, says what it is.
                if(!words.isEmpty()) {
                    said.setTextSize(paint.getTextSize());
                    String w=words;float most=s[0]-16*dp;
                    while(w.length()>1&&said.measureText(w)>most)w=w.substring(0,w.length()-1);
                    if(most>0)canvas.drawText(w,x+8*dp,t+Math.min(s[1]-8*dp,8*dp-said.ascent()),said);
                }
            }
            if(chosen) {
                float out=edge.getStrokeWidth();
                outline.set(at.left-out,at.top-out,at.right+out,at.bottom+out);
                canvas.drawRoundRect(outline,4*dp,4*dp,edge);
            }
        }
    }
}
