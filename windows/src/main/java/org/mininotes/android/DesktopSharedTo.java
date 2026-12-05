// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Where what people share with this PC arrives (decisions 92 and 94): Shared with me, Home, or a folder on Home. One choice,
 * offered in two places (the owner, 2026-12-01: "is not clear to me how the settings works, can we structure it
 * differently?"): Settings' Sharing section, and the menu of Shared with me itself, where it acts. Shared with me comes first,
 * as it is what happens unless somebody chooses otherwise.
 */
final class DesktopSharedTo {
    /** The words over the choice, in both places. */
    static final String SAYS="What is shared with you arrives in";

    /** The places to choose from, Shared with me first, then Home, then the folders: their names and their ids for Settings. */
    private static void places(Desktop app,List<String> names,List<String> ids) {
        names.add(NoteStore.SHARED_WITH_ME);ids.add("");
        names.add("Home");ids.add(Things.HOME);
        for(NoteStore.Shelf one:app.store.collections()){names.add(one.name);ids.add(one.id);}
    }

    private static String chosen(Desktop app){return app.context.getSharedPreferences("settings",0).getString(NoteStore.SHARED_TO,"");}
    private static void choose(Desktop app,String id){app.context.getSharedPreferences("settings",0).edit().putString(NoteStore.SHARED_TO,id).apply();}

    /** A dropdown for Settings, filled once the folders are read from the disk. */
    static JComboBox<String> combo(Desktop app) {
        JComboBox<String> box=DesktopUi.combo(new String[]{NoteStore.SHARED_WITH_ME,"Home"});box.setEnabled(false);
        List<String> names=new ArrayList<>(),ids=new ArrayList<>();
        app.disk.submit(()->{places(app,names,ids);return null;},done->{
            box.removeAllItems();for(String name:names)box.addItem(Say.t(name));
            box.setSelectedIndex(Math.max(0,ids.indexOf(chosen(app))));
            box.addActionListener(e->{int picked=box.getSelectedIndex();if(picked>=0&&picked<ids.size())choose(app,ids.get(picked));});
            box.setEnabled(true);
        },app::failed);
        return box;
    }

    /** The same choice as a menu, each place a line with a tick on the one in use: for Shared with me's own menu. */
    static JMenu menu(Desktop app) {
        JMenu menu=new JMenu(Say.t(SAYS));
        List<String> names=new ArrayList<>(),ids=new ArrayList<>();
        places(app,names,ids);
        String now=chosen(app);int at=Math.max(0,ids.indexOf(now));
        ButtonGroup one=new ButtonGroup();
        for(int i=0;i<names.size();i++) {
            String id=ids.get(i);
            JRadioButtonMenuItem item=new JRadioButtonMenuItem(Say.t(names.get(i)),i==at);
            item.addActionListener(e->choose(app,id));
            one.add(item);menu.add(item);
        }
        return menu;
    }

    private DesktopSharedTo(){}
}
