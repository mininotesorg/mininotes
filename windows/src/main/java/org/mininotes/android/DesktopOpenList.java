// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Recent, down the right of the window (the owner, 2026-10-03: "a set of open elements we can go from one to the other
 * directly ... on the side right"; then 2026-10-04: "we would get rid of open and keep only recent", the reordering
 * accepted): one line for each note and collection opened lately, newest first, its face and its name, the one in front
 * marked; a click goes to it. Nothing is closed: what was opened falls out by itself, after as long as Recent keeps
 * things (docs/HOME.md, decisions 77 and 86).
 */
final class DesktopOpenList extends JPanel {
    private final Desktop pad;
    private final JPanel lines=DesktopUi.column();
    /** How many lines at most: what was lately in hand, not a second tree. */
    private static final int MOST=30;
    static final int WIDE=210;
    /**
     * The menu over the list, made as one of its lines is (the owner, 2026-10-18: "it must be perfectly aligned with the
     * Recent list and it must be distanced from it a bit"; decision 192): the same inset, its mark where their faces are,
     * its word where their names start, the same wash under the pointer; then room and a line before Recent.
     */
    final JButton menuRow=new JButton(Say.t("Menu")){
        @Override protected void paintComponent(Graphics g0) {
            if(getModel().isRollover()||getModel().isPressed()) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(0,0,0,getModel().isPressed()?24:14));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);g.dispose();
            }
            super.paintComponent(g0);
        }
    };

    DesktopOpenList(Desktop pad) {
        super(new BorderLayout());this.pad=pad;
        // The line before it is the grip's (decision 83), so it has no edge of its own.
        setBackground(DesktopUi.SHELF);
        setPreferredSize(new Dimension(WIDE,0));
        JPanel head=new JPanel(new BorderLayout());head.setOpaque(false);head.setBorder(BorderFactory.createEmptyBorder(0,12,6,8));
        JLabel title=new JLabel(Say.t("Recent"));title.setFont(DesktopUi.BODY.deriveFont(Font.BOLD,13f));title.setForeground(DesktopUi.QUIET);
        // Over it, the menu (the owner, 2026-10-18: "bring it in the app over Recents"; decision 192; see Desktop.placeMenu).
        menuRow.setIcon(new Icon(){public int getIconWidth(){return 22;}public int getIconHeight(){return 22;}
            public void paintIcon(Component c,Graphics g0,int x,int y){Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(DesktopUi.INK);for(int i=0;i<3;i++)g.fillRoundRect(x+4,y+6+i*5,14,2,2,2);g.dispose();}});
        menuRow.setIconTextGap(10);menuRow.setHorizontalAlignment(SwingConstants.LEFT);
        menuRow.setFont(DesktopUi.BODY.deriveFont(Font.BOLD,13f));menuRow.setForeground(DesktopUi.INK);
        menuRow.setContentAreaFilled(false);menuRow.setBorderPainted(false);menuRow.setFocusPainted(false);menuRow.setRolloverEnabled(true);
        menuRow.setBorder(BorderFactory.createEmptyBorder(5,8,5,4));
        menuRow.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        menuRow.setToolTipText(Say.t("Menu"));menuRow.getAccessibleContext().setAccessibleName(Say.t("Menu"));
        menuRow.addActionListener(e->pad.menu(menuRow));
        JPanel over=new JPanel(new BorderLayout());over.setOpaque(false);over.setBorder(BorderFactory.createEmptyBorder(8,0,0,0));
        // Its line at the list's own inset, with room under it and a line, so it does not read as one of Recent.
        JPanel inset=new JPanel(new BorderLayout());inset.setOpaque(false);inset.setBorder(BorderFactory.createEmptyBorder(0,6,0,6));inset.add(menuRow);
        over.add(inset,BorderLayout.NORTH);
        JComponent rule=new JComponent(){@Override protected void paintComponent(Graphics g){g.setColor(DesktopUi.LINE);g.fillRect(12,getHeight()/2,getWidth()-20,1);}};
        rule.setPreferredSize(new Dimension(10,21));
        over.add(rule,BorderLayout.SOUTH);
        head.add(title,BorderLayout.WEST);
        JPanel heads=new JPanel(new BorderLayout());heads.setOpaque(false);heads.add(over,BorderLayout.NORTH);heads.add(head,BorderLayout.SOUTH);
        add(heads,BorderLayout.NORTH);
        lines.setOpaque(false);lines.setBorder(BorderFactory.createEmptyBorder(0,6,8,6));
        JPanel top=new JPanel(new BorderLayout());top.setOpaque(false);top.add(lines,BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(top);scroll.setBorder(null);scroll.setOpaque(false);scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        // No bar beside it (the owner, 2026-12-01: "Lets remove the scroling bar on the tree on desktop"); the wheel still
        // scrolls it. Of no width rather than switched off: Swing's wheel moves only a bar that is showing.
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(0,0));
        add(scroll);
    }

    /** Drawn again from Recent: names and faces read on the disk, newest first, the one in front marked. Hidden with nothing in it. */
    void refresh() {
        Overview.Open front=pad.inFront();
        long since=System.currentTimeMillis()-pad.recentDays()*86_400_000L;
        pad.disk.submit(()->{
            List<NoteStore.Branch> looks=new ArrayList<>(pad.store.recent(since));
            if(looks.size()>MOST)looks=new ArrayList<>(looks.subList(0,MOST));
            pad.store.dress(looks);
            return looks;
        },got->{
            @SuppressWarnings("unchecked") List<NoteStore.Branch> looks=(List<NoteStore.Branch>)got;
            lines.removeAll();
            for(NoteStore.Branch look:looks) {
                Overview.Open one=new Overview.Open(look.kind==NoteStore.Branch.Kind.PAGE?Overview.Kind.NOTE:Overview.Kind.COLLECTION,look.id);
                lines.add(line(one,look,one.equals(front)));
            }
            boolean was=isVisible(),wanted=pad.openListWanted()&&lines.getComponentCount()>0;
            setVisible(wanted);
            lines.revalidate();lines.repaint();revalidate();repaint();
            if(was!=wanted)pad.placeOpenList();
        },e->{});
    }

    /** One thing opened lately: its face, its name, marked while it is the one in front; a click goes to it. */
    private JComponent line(Overview.Open one,NoteStore.Branch look,boolean front) {
        JPanel row=new JPanel(new BorderLayout(8,0)){
            @Override protected void paintComponent(Graphics g0) {
                if(!front&&!Boolean.TRUE.equals(getClientProperty("over")))return;
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                // The one in front a deeper shade of the list's own colour, not a white card (the owner, 2026-11-15, with a
                // screenshot of a white row on a green list: "a shade of green to highlight the selected element").
                g.setColor(new Color(0,0,0,front?34:14));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);
                if(front){g.setColor(DesktopUi.ACCENT);g.fillRoundRect(0,6,3,getHeight()-12,3,3);}
                g.dispose();
            }
        };
        row.setOpaque(false);row.setBorder(BorderFactory.createEmptyBorder(5,8,5,4));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE,40));row.setAlignmentX(0f);
        JLabel face=new JLabel(DesktopHome.faceIcon(()->look,22,()->pad.usual));
        JLabel name=new JLabel(DesktopHome.named(look));name.setFont(DesktopUi.BODY.deriveFont(front?Font.BOLD:Font.PLAIN,13f));name.setForeground(DesktopUi.INK);
        row.add(face,BorderLayout.WEST);row.add(name);
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        row.setToolTipText(look.kind==NoteStore.Branch.Kind.TEMP?Say.t("Open Temp"):Say.t(one.kind==Overview.Kind.NOTE?"The note {0}":"The folder {0}",DesktopHome.named(look)));
        MouseAdapter hand=new MouseAdapter(){
            public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e))pad.save(()->{
                // Temp, used lately (decision 229): the place itself.
                if(look.kind==NoteStore.Branch.Kind.TEMP){pad.showHome();pad.home.folder.openPlace(DesktopHome.tempPlace(0));}
                else if(one.kind==Overview.Kind.COLLECTION){pad.showHome();pad.home.folder.openPlace(DesktopHome.recentPlace());pad.home.folder.into(look);}
                else pad.goTo(one);
            });}
            public void mouseEntered(MouseEvent e){row.putClientProperty("over",true);row.repaint();}
            public void mouseExited(MouseEvent e){row.putClientProperty("over",false);row.repaint();}
        };
        row.addMouseListener(hand);face.addMouseListener(hand);name.addMouseListener(hand);
        // A right-click: the thing's own menu, as on Home (the owner, 2026-10-11: "everything across the app has a contextual menu").
        // And, at its end, taking it out of Recent, as Recent on Home has (the owner, 2026-10-19: "in the Recent, on a right
        // click, we need to have a remove from Recent option"; decision 210).
        DesktopMenus.onRightClick(row,e->{JPopupMenu menu=pad.thingMenu(look);if(menu==null)menu=new JPopupMenu();else menu.addSeparator();
            JMenuItem out=DesktopMenus.item("Remove from Recent");
            out.addActionListener(a->pad.disk.submit(()->{pad.store.outOfRecent(look.id);return null;},done->{refresh();pad.home.refresh();pad.status.setText(Say.t("Removed from Recent"));},pad::failed));
            menu.add(out);menu.show(e.getComponent(),e.getX(),e.getY());});
        return row;
    }
}
