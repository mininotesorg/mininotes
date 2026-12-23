// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The texts behind a note that this device never held: what a sender said its note held before the text taken from it.
 *
 * <p>Three of the owner's devices had one note, and the owner typed in a paragraph on the PC (2026-12-23). The PC saves as
 * the owner types, and each save goes to whichever device is next told: the Pro took one save, the third device the one
 * after. The Pro then passed on what it had taken, as every device does. To the third device that was a text it had never
 * held, from a device that had never held its own, so nothing said one was written on top of the other
 * ({@link Arriving#weigh}): the two were put together against the text of minutes before, the paragraph had changed in
 * both, and both were kept. The third device counted that as a writing of its own and sent it out, the PC took it, and the
 * note gained the paragraph again at every pause ("the text is repeating ... this is bad").
 *
 * <p>The PC had said, with the save the third device took, which texts its note held before: the earlier save was among
 * them. That list was used once, to ask whether the sender had held this device's text, and forgotten. Kept, it answers
 * the question that was missing: a text on it is behind what was taken, whoever brings it later. And said onward with
 * this device's own, it tells the next device the same, so the answer holds whichever of the two heard first.
 *
 * <p>Holds no Android types, so what it decides is unit tested without a device.
 */
final class Behind {

    /**
     * Of what a sender said its note held, what to remember as behind the text now here: not that text itself, each once,
     * and no more than a sender may say.
     */
    static List<String> toKeep(Collection<String> history,String nowSays,int most) {
        List<String> out=new ArrayList<>();
        if(history==null)return out;
        for(String trace:history) {
            if(out.size()>=most)break;
            if(trace==null||trace.isEmpty()||trace.equals(nowSays)||out.contains(trace))continue;
            out.add(trace);
        }
        return out;
    }

    /**
     * What this device says its note held: what it says now, then the texts it kept and those it was told of, one of each
     * in turn, the newest first, each once, {@code most} at the most. In turn because what another device holds may be
     * either: a note with a hundred versions kept would otherwise leave no room for what it was told a moment ago, and
     * a long list just heard none for what this device wrote itself.
     *
     * @param kept the versions kept, by their trace, newest first
     * @param told the texts senders said were behind theirs, newest first
     */
    static List<String> history(String nowSays,List<String> kept,List<String> told,int most) {
        List<String> out=new ArrayList<>();
        if(nowSays!=null)out.add(nowSays);
        int a=0,b=0;boolean fromKept=true;
        while(out.size()<most&&(a<kept.size()||b<told.size())) {
            boolean take=fromKept?a<kept.size():b>=told.size();
            String one=take?kept.get(a++):told.get(b++);
            if(!out.contains(one))out.add(one);
            fromKept=!fromKept;
        }
        return out;
    }

    private Behind(){}
}
