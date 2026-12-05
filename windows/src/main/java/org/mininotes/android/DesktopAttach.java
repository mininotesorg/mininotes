// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/**
 * Attach a file's box (the owner, 2026-12-01: "Joindre un fichier: From the clipboard, and a search bar"; settled 2026-12-04;
 * decision 363). One box where the file comes from: a search bar over the files already kept in Mininotes, with any note or
 * folder, to keep one here as well; From the clipboard, which takes whatever was copied, a file, a picture, or words as a
 * text file ({@link Attachment#copied}); and this PC, in Windows' own box. Whatever is chosen comes to the caller as plain
 * files and goes the road every attachment takes: the same limits, sealed on the way in, said in the bar.
 */
final class DesktopAttach {
    private DesktopAttach(){}

    static final int WIDE=460;

    /**
     * @param title what the box is called: Attach a file on a note, Add a file on a folder
     * @param own   what the files are for, a note's or a folder's id: its own files are not offered again
     * @param into  takes the files chosen, to keep them
     */
    static JDialog open(Desktop d,Window over,String title,String own,Consumer<List<Path>> into) {
        JPanel body=new JPanel(new BorderLayout(0,DesktopUi.S));body.setOpaque(false);
        JTextField find=new JTextField(26);find.setName("attachFind");find.getAccessibleContext().setAccessibleName(Say.t("Find a file kept in Mininotes"));
        find.putClientProperty("JTextField.placeholderText",Say.t("Find a file kept in Mininotes"));
        body.add(find,BorderLayout.NORTH);
        DefaultListModel<NoteStore.Branch> found=new DefaultListModel<>();JList<NoteStore.Branch> list=new JList<>(found);list.setName("attachFound");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer((l,one,index,selected,focused)->{
            JPanel line=new JPanel(new BorderLayout(8,0));line.setBorder(BorderFactory.createEmptyBorder(5,8,5,8));
            line.setBackground(selected?l.getSelectionBackground():l.getBackground());
            JLabel name=new JLabel(DesktopMenus.shortly(one.name),DesktopIcons.glyph("file",16),JLabel.LEADING);name.setFont(DesktopUi.BODY.deriveFont(14f));
            name.setForeground(selected?l.getSelectionForeground():DesktopUi.INK);line.add(name,BorderLayout.NORTH);
            JLabel where=new JLabel(one.detail==null?"":one.detail);where.setFont(DesktopUi.BODY.deriveFont(12.5f));
            where.setForeground(selected?l.getSelectionForeground():DesktopUi.QUIET);where.setBorder(BorderFactory.createEmptyBorder(0,24,0,0));line.add(where);
            return line;});
        // Under the list, quietly: what the bar is for until something is typed, then what it found, or the clipboard's answer.
        final String hint=Say.t("Type a name to find a file already kept in Mininotes.");
        JLabel none=new JLabel(hint);none.setName("attachNone");none.setFont(DesktopUi.BODY.deriveFont(13f));none.setForeground(DesktopUi.QUIET);
        none.setBorder(BorderFactory.createEmptyBorder(2,2,0,0));
        JScrollPane scroll=new JScrollPane(list);scroll.setBorder(BorderFactory.createLineBorder(DesktopUi.LINE));scroll.setPreferredSize(new Dimension(WIDE,220));
        JPanel middle=new JPanel(new BorderLayout(0,4));middle.setOpaque(false);middle.add(scroll);middle.add(none,BorderLayout.SOUTH);body.add(middle);
        JDialog[] box={null};
        // One button, the next thing to do: with a file found and chosen it attaches it; before that it opens this PC's files.
        JButton[] main={null};
        Runnable pc=()->{box[0].dispose();List<Path> sources=DesktopPick.open(over,title,true);if(!sources.isEmpty())into.accept(sources);};
        Runnable kept=()->{NoteStore.Branch one=list.getSelectedValue();if(one==null)return;box[0].dispose();
            d.status.setText(Say.t(Given.adding(1)));
            d.disk.submit(()->{NoteStore.Held held=d.store.keptFile(one.id);if(held==null)throw new IllegalStateException("That file is no longer kept here");return plain(d,held);},
                copy->into.accept(List.of(copy)),d::failed);};
        main[0]=DesktopUi.primary("From this PC…",()->{if(list.getSelectedValue()!=null)kept.run();else pc.run();});main[0].setName("attachMain");
        Runnable named=()->{String words=list.getSelectedValue()!=null?"Attach":"From this PC…";main[0].setText(Say.t(words));main[0].putClientProperty("words",words);};
        list.addListSelectionListener(e->named.run());
        list.addMouseListener(new MouseAdapter(){@Override public void mouseClicked(MouseEvent e){if(e.getClickCount()==2&&list.getSelectedValue()!=null)kept.run();}});
        JButton clip=DesktopUi.button("From the clipboard",()->{
            try{List<Path> copied=copied();
                if(copied.isEmpty()){none.setText(Say.t("Nothing on the clipboard: copy a file, a picture or some text first"));return;}
                box[0].dispose();into.accept(copied);}
            catch(Exception unreadable){none.setText(Say.t("The clipboard could not be read"));}});
        clip.setName("attachClipboard");
        // Read a moment after the typing stops; an answer to words since changed is let go.
        int[] asked={0};
        Runnable read=()->{int mine=++asked[0];String words=find.getText().trim();
            if(!SearchTerm.enough(words)){found.clear();none.setText(hint);named.run();return;}
            d.disk.submit(()->{List<NoteStore.Branch> out=new ArrayList<>();
                for(NoteStore.Branch one:d.store.lookingEverywhere(words))if(one.kind==NoteStore.Branch.Kind.FILE&&(own==null||!own.equals(one.parent)))out.add(one);
                return out;},rows->{if(mine!=asked[0]||!box[0].isDisplayable())return;found.clear();for(NoteStore.Branch one:rows)found.addElement(one);
                    none.setText(rows.isEmpty()?Say.t("Nothing found for “{0}”.",words):" ");named.run();},d::failed);};
        javax.swing.Timer settle=new javax.swing.Timer(250,e->read.run());settle.setRepeats(false);
        find.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){settle.restart();}public void removeUpdate(javax.swing.event.DocumentEvent e){settle.restart();}public void changedUpdate(javax.swing.event.DocumentEvent e){}});
        // Enter in the bar takes the first one found, as a search does.
        find.addActionListener(e->{if(list.getSelectedValue()==null&&!found.isEmpty())list.setSelectedIndex(0);if(list.getSelectedValue()!=null)kept.run();});
        box[0]=DesktopUi.sheet(over,title,body,DesktopUi.footer(clip,DesktopUi.button("Cancel",()->box[0].dispose()),main[0]),false);box[0].setName("attachBox");
        box[0].getRootPane().putClientProperty("focus",find);
        DesktopUi.show(box[0],WIDE+60,480);
        return box[0];
    }

    /** A file kept in the notebook as a plain one under its own name, in this PC's temporary folder, gone when Mininotes closes. */
    static Path plain(Desktop d,NoteStore.Held held) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DesktopFiles.copyOut(d.context,d.store.fileFor(held.id).toPath(),bytes);
        Path dir=Files.createTempDirectory("mininotes-attach");Path plain=dir.resolve(DesktopFiles.onDisk(held.name));
        Files.write(plain,bytes.toByteArray());plain.toFile().deleteOnExit();dir.toFile().deleteOnExit();
        return plain;
    }

    /** What is on the clipboard as files to keep: the files copied, or the picture as a PNG, or the words as a text file. Empty for nothing. */
    static List<Path> copied() throws Exception {
        Clipboard clip=Toolkit.getDefaultToolkit().getSystemClipboard();
        List<Path> files=new ArrayList<>();
        if(clip.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
            @SuppressWarnings("unchecked") List<File> given=(List<File>)clip.getData(DataFlavor.javaFileListFlavor);
            for(File one:given)if(one.isFile())files.add(one.toPath());
        }
        BufferedImage picture=null;
        if(files.isEmpty()&&clip.isDataFlavorAvailable(DataFlavor.imageFlavor))picture=DesktopIconPicker.buffered((Image)clip.getData(DataFlavor.imageFlavor));
        String words=null;
        if(files.isEmpty()&&picture==null&&clip.isDataFlavorAvailable(DataFlavor.stringFlavor))words=(String)clip.getData(DataFlavor.stringFlavor);
        return files(files,picture,words,System.currentTimeMillis());
    }

    /** The same, from what was read: apart from the clipboard, so it can be tried without one. */
    static List<Path> files(List<Path> files,BufferedImage picture,String words,long now) throws Exception {
        switch(Attachment.copied(!files.isEmpty(),picture!=null,words!=null&&!words.isBlank())) {
            case FILES: return files;
            case PICTURE: {
                // Named for when it came, as a picture pasted on a note is; a colon is not for a file's name (DesktopFiles.onDisk).
                Path dir=Files.createTempDirectory("mininotes-attach");Path png=dir.resolve(DesktopFiles.onDisk(Attachment.picture(now)));
                if(!javax.imageio.ImageIO.write(picture,"png",png.toFile()))throw new IllegalStateException("That picture could not be kept");
                png.toFile().deleteOnExit();dir.toFile().deleteOnExit();return List.of(png);
            }
            case WORDS: {
                Path dir=Files.createTempDirectory("mininotes-attach");Path text=dir.resolve(Attachment.wordsName(words));
                Files.write(text,words.getBytes(StandardCharsets.UTF_8));text.toFile().deleteOnExit();dir.toFile().deleteOnExit();return List.of(text);
            }
            default: return List.of();
        }
    }
}
