package org.mininotes.android;

import java.awt.*;
import javax.swing.*;

/**
 * Every switch in one window. Whatever can be turned on or off - the lock and its ways in, updating by
 * itself, listening while the window is closed, the tree - is here, so nobody has to hunt for it.
 */
final class DesktopSettings {
    private DesktopSettings(){}

    /**
     * The six marks, drawn as they are drawn everywhere else, each with one short line: the same lines as the
     * phone's (SyncMark.meaning), and the round a person wears under a title, with its dot.
     */
    static JPanel legend() {
        JPanel all=DesktopUi.column();
        for(SyncMark one:new SyncMark[]{SyncMark.HERE,SyncMark.WAITING,SyncMark.SENT,SyncMark.GONE,SyncMark.PAUSED,SyncMark.STUCK}) {
            JPanel line=new JPanel(new BorderLayout(12,0));line.setOpaque(false);line.setBorder(BorderFactory.createEmptyBorder(4,0,4,0));
            JLabel mark=new JLabel(new DesktopMark(one,20,false));mark.setVerticalAlignment(SwingConstants.TOP);
            mark.getAccessibleContext().setAccessibleName(DesktopMark.said(one));
            line.add(mark,BorderLayout.WEST);line.add(DesktopUi.note(one.meaning(),340,DesktopUi.INK,DesktopUi.BODY));
            DesktopUi.add(all,line);
        }
        return all;
    }

    static void open(Desktop app){open(app,null);}

    /**
     * @param find what the bar at the top opens with, a section's heading as the main search found it (decision 367), so the
     *             page opens on that section alone; null for the whole page
     */
    static void open(Desktop app,String find) {
        JDialog[] box={null};
        JPanel body=DesktopUi.column();

        // The language first: everything under it is said in it (decision 160). Taken in when Mininotes opens again.
        java.util.List<String> languageCodes=new java.util.ArrayList<>(),languageNames=new java.util.ArrayList<>();
        languageCodes.add(Say.SYSTEM);languageNames.add(Say.t("This PC's language"));
        for(java.util.Map.Entry<String,String> one:Say.LANGUAGES.entrySet()){languageCodes.add(one.getKey());languageNames.add(one.getValue());}
        JComboBox<String> language=new JComboBox<>(languageNames.toArray(new String[0]));
        language.setSelectedIndex(Math.max(0,languageCodes.indexOf(app.context.getSharedPreferences("settings",0).getString("language",Say.SYSTEM))));

        language.addActionListener(e->{
            String chosen=languageCodes.get(language.getSelectedIndex());
            if(chosen.equals(app.context.getSharedPreferences("settings",0).getString("language",Say.SYSTEM)))return;
            app.chooseLanguage(chosen);
        });
        // Each name in its own script, in a face that can draw it.
        language.setRenderer(new javax.swing.DefaultListCellRenderer(){
            @Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list,Object value,int index,boolean selected,boolean focused) {
                java.awt.Component shown=super.getListCellRendererComponent(list,value,index,selected,focused);
                shown.setFont(DesktopUi.fontFor(String.valueOf(value),list.getFont()));return shown;
            }
        });
        DesktopUi.add(body,DesktopUi.heading("Language"));DesktopUi.gap(body,DesktopUi.S);
        DesktopUi.add(body,DesktopUi.row(DesktopUi.body("Language"),language));
        DesktopUi.gap(body,DesktopUi.L);
        // The language packs Translate… downloaded, each taken off here (docs/TRANSLATION.md).
        DesktopUi.add(body,DesktopUi.heading("Translation"));DesktopUi.gap(body,DesktopUi.S);
        JPanel packs=DesktopUi.column();DesktopUi.add(body,packs);
        Runnable[] listPacks={null};
        listPacks[0]=()->{
            packs.removeAll();
            java.util.Map<String,Long> here=DesktopTranslate.installed(app);
            if(here.isEmpty())DesktopUi.add(packs,DesktopUi.quiet("No language packs on this PC. Translate… in a note's menu downloads the ones it needs."));
            for(java.util.Map.Entry<String,Long> one:here.entrySet()) {
                String named=Translation.name(one.getKey());
                JButton remove=DesktopUi.button("Remove",()->{
                    try{DesktopTranslate.remove(app,one.getKey());}catch(java.io.IOException e){app.failed(e);}
                    listPacks[0].run();
                });
                DesktopUi.add(packs,DesktopUi.row(DesktopUi.body(named+"  ·  "+DesktopTranslate.megabytes(one.getValue())),remove));
            }
            packs.revalidate();packs.repaint();
        };
        listPacks[0].run();
        DesktopUi.gap(body,DesktopUi.L);
        // Security first: it is the one that protects everything else.
        DesktopUi.add(body,DesktopUi.heading("Security"));DesktopUi.gap(body,DesktopUi.S);
        DesktopUi.add(body,DesktopLock.panel(app,box));
        DesktopUi.gap(body,DesktopUi.L);

        // Backup: where backups go, when, and what opens them, on a page of its own (decision 329; the owner, 2026-11-05:
        // "The backup setup page should be available from the general setting").
        DesktopUi.add(body,DesktopUi.heading("Backup"));DesktopUi.gap(body,DesktopUi.S);
        int folders=DesktopBackups.places(app).size();
        DesktopUi.add(body,DesktopUi.card(null,DesktopUi.row(DesktopUi.body(folders==0?Say.t("No place for backups yet"):folders==1?Say.t("1 place for backups"):Say.t("{0} places for backups",String.valueOf(folders))),
            DesktopUi.button("Backups…",()->{box[0].dispose();DesktopBackups.open(app);}))));
        DesktopUi.gap(body,DesktopUi.L);

        // Sync: whether notes go by themselves, and how soon after the writing stops.
        DesktopUi.add(body,DesktopUi.heading("Sync"));DesktopUi.gap(body,DesktopUi.S);
        int[] waits={NoteStore.RIGHT_AWAY,3,10,30,120};String[] names={"Right away","After 3 seconds","After 10 seconds","After 30 seconds","After 2 minutes"};
        int now=app.syncAfter();
        JCheckBox syncing=DesktopUi.toggle("Sync automatically",now>=0);
        JComboBox<String> after=DesktopUi.combo(names);int at=2;for(int i=0;i<waits.length;i++)if(waits[i]==now)at=i;after.setSelectedIndex(at);after.setEnabled(now>=0);
        syncing.addActionListener(e->{after.setEnabled(syncing.isSelected());app.setSyncAfter(syncing.isSelected()?waits[after.getSelectedIndex()]:NoteStore.WHEN_ASKED);});
        after.addActionListener(e->{if(syncing.isSelected())app.setSyncAfter(waits[after.getSelectedIndex()]);});
        JPanel afterHolder=new JPanel(new GridBagLayout());afterHolder.setOpaque(false);afterHolder.add(after);
        JPanel sync=DesktopUi.column();sync.add(DesktopUi.switchRow("Sync automatically",syncing));
        sync.add(DesktopUi.row(DesktopUi.body("Send changes"),afterHolder));
        DesktopUi.add(sync,DesktopUi.note(NoteStore.RIGHT_AWAY_COSTS,380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));DesktopUi.gap(sync,DesktopUi.S);
        DesktopUi.add(sync,DesktopUi.note("Off: a note goes when you click its mark.",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        DesktopUi.add(body,DesktopUi.card(null,sync));
        DesktopUi.gap(body,DesktopUi.L);

        // Sharing, a section of its own (the owner, 2026-12-01: "Partagé avec moi va dans ... is not clear to me how the settings
        // works, can we structure it differently?"): where what people share with you arrives, said as what it does, Shared with
        // me first. The same choice is in Shared with me's own menu, where it acts (see DesktopSharedTo).
        DesktopUi.add(body,DesktopUi.heading("Sharing"));DesktopUi.gap(body,DesktopUi.S);
        JPanel sharing=DesktopUi.column();
        sharing.add(DesktopUi.row(DesktopUi.body("What is shared with you arrives in"),DesktopSharedTo.combo(app)));
        DesktopUi.add(body,DesktopUi.card(null,sharing));
        DesktopUi.gap(body,DesktopUi.L);

        // The marks say where a thing stands without words, so the words are kept here, once, for whoever asks.
        DesktopUi.add(body,DesktopUi.heading("What the marks mean"));DesktopUi.gap(body,DesktopUi.S);
        DesktopUi.add(body,DesktopUi.card(null,legend()));
        DesktopUi.gap(body,DesktopUi.L);

        // How notes travel: only between the owner's devices, or also through helpers - the relays below it.
        DesktopUi.add(body,DesktopUi.heading("How notes travel"));DesktopUi.gap(body,DesktopUi.S);
        DesktopUi.add(body,DesktopUi.card(null,travel(app)));
        DesktopUi.gap(body,DesktopUi.L);

        // Direct: the devices reach this PC without a relay, once Windows lets them in.
        DesktopUi.add(body,DesktopUi.heading("Direct connections"));DesktopUi.gap(body,DesktopUi.S);
        JCheckBox direct=DesktopUi.toggle("Let devices reach this PC directly",false);direct.setEnabled(false);
        DesktopUi.Text directSaid=DesktopUi.note("Asking Windows…",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f));
        JPanel directCard=DesktopUi.column();directCard.add(DesktopUi.switchRow("Let devices reach this PC directly",direct));
        DesktopUi.add(directCard,directSaid);
        // What this PC holds for the owner's phones until they collect it (see Home): one line, only while sharing runs.
        DesktopUi.Text homeSaid=DesktopUi.note(" ",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f));
        DesktopUi.gap(directCard,DesktopUi.S);DesktopUi.add(directCard,homeSaid);
        if(!app.offline)app.connectivity.submit(Node::home,line->homeSaid.setText(line.isEmpty()?" ":Say.t(line)),e->{});
        DesktopUi.add(body,DesktopUi.card(null,directCard));
        DesktopUi.gap(body,DesktopUi.L);
        boolean[] quiet={false};
        java.util.function.Consumer<DesktopFirewall.State> shown=state->{
            quiet[0]=true;direct.setSelected(state.allowed());quiet[0]=false;direct.setEnabled(true);
            directSaid.setText(Say.t(!state.allowed()
                ?"Off: Windows keeps other devices out, so yours cannot reach this PC directly. On, your devices at home (and, when your router allows it, from anywhere) send to this PC straight. Windows asks your permission."
                :state.publicHere()
                    ?"On, but Windows calls this network public, so it stays closed here. It opens on networks set as private, like your home."
                    :"On: your devices reach this PC without a relay at home, and from outside when your router opens a port. Only messages sealed to this PC are accepted."));
        };
        app.connectivity.submit(DesktopFirewall::read,shown::accept,e->directSaid.setText(Say.t("Windows did not say whether it lets devices in.")));
        direct.addActionListener(e->{
            if(quiet[0])return;boolean want=direct.isSelected();
            direct.setEnabled(false);directSaid.setText(Say.t(want?"Waiting for your answer in Windows' permission box…":"Closing it again. Windows asks your permission…"));
            app.connectivity.submit(()->DesktopFirewall.set(want),shown::accept,failure->{
                directSaid.setText(Say.t(failure.getMessage()==null?"Nothing was changed.":failure.getMessage()));
                app.connectivity.submit(DesktopFirewall::read,shown::accept,none->direct.setEnabled(true));
            });
        });

        // Updates.
        DesktopUi.add(body,DesktopUi.heading("Updates"));DesktopUi.gap(body,DesktopUi.S);
        JCheckBox auto=DesktopUi.toggle("Update automatically",app.autoUpdate());
        auto.addActionListener(e->app.setAutoUpdate(auto.isSelected()));
        JPanel updates=DesktopUi.column();updates.add(DesktopUi.switchRow("Update automatically",auto));
        // Which version this is stays said, on its own line, now the sentence it ended is gone (decision 302).
        DesktopUi.add(updates,DesktopUi.note("Updated at the next restart.",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        DesktopUi.add(updates,DesktopUi.note(Say.t("Mininotes v{0}",Desktop.VERSION),380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        DesktopUi.gap(updates,DesktopUi.S);DesktopUi.add(updates,DesktopUi.actions(DesktopUi.button("Check now",()->{box[0].dispose();app.lookForUpdate(true);})));
        DesktopUi.add(body,DesktopUi.card(null,updates));
        DesktopUi.gap(body,DesktopUi.L);

        // In the background.
        DesktopUi.add(body,DesktopUi.heading("While the window is closed"));DesktopUi.gap(body,DesktopUi.S);
        DesktopUi.Text said=DesktopUi.note(SystemTray.isSupported()?"Mininotes stays in the system tray, so notes can arrive.":"The system tray is not available here. Keep the window open or minimised.",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f));
        JCheckBox listen=DesktopUi.toggle("Keep listening",app.listenInTray);listen.setEnabled(SystemTray.isSupported()&&!app.offline);
        listen.addActionListener(e->app.setTrayListening(listen.isSelected(),said));
        JPanel background=DesktopUi.column();background.add(DesktopUi.switchRow("Keep listening",listen));DesktopUi.add(background,said);
        DesktopUi.add(body,DesktopUi.card(null,background));
        DesktopUi.gap(body,DesktopUi.L);

        // The window.
        DesktopUi.add(body,DesktopUi.heading("Window"));DesktopUi.gap(body,DesktopUi.S);
        JCheckBox tree=DesktopUi.toggle("Show the tree",app.treeShown());
        tree.addActionListener(e->app.showTree(tree.isSelected()));
        JPanel window=DesktopUi.column();window.add(DesktopUi.switchRow("Show the tree",tree));
        // What Home shows, under one heading, each by its name only (the owner, 2026-10-04: "instead of repeating Show at each
        // element, change the title of the section to Show on Home and use only the element name"; decision 95).
        DesktopUi.gap(window,DesktopUi.M);DesktopUi.add(window,DesktopUi.quiet("Show on Home"));
        // Recent, listed down the right of the window (decisions 77 and 86).
        JCheckBox opened=DesktopUi.toggle("Recent",app.openListWanted());
        opened.addActionListener(e->app.setOpenListWanted(opened.isSelected()));
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow("Recent",opened));
        // The archive and the bin as icons on Home, as a phone keeps its bin on its desktop (decision 41); off, in ⋯.
        // Home's places, each on Home or not, as Home's right-click switches them (decision 78).
        for(String[] place:Desktop.PLACES_ON_HOME) {
            String id=place[0];JCheckBox placeOn=DesktopUi.toggle(place[1],app.onHome(id));
            placeOn.addActionListener(e->app.setOnHome(id,placeOn.isSelected()));
            DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow(place[1],placeOn));
        }
        DesktopUi.add(window,DesktopUi.note("Off, each is in ⋯.",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        // How long what is carried onto Temp stays (decision 79).
        JComboBox<String> stay=DesktopUi.combo(Desktop.TEMP_SPANS);stay.setSelectedIndex(app.tempSpan());
        stay.addActionListener(e->app.setTempSpan(stay.getSelectedIndex()));
        JPanel stayRow=new JPanel(new BorderLayout(12,0));stayRow.setOpaque(false);stayRow.add(DesktopUi.body("Temp: things stay"),BorderLayout.WEST);
        JPanel holdStay=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));holdStay.setOpaque(false);holdStay.add(stay);stayRow.add(holdStay,BorderLayout.EAST);
        DesktopUi.gap(window,DesktopUi.S);DesktopUi.add(window,stayRow);
        // The notepad that stays in Temp, its words going in Temp's time (decision 307): made once by itself, on or off here too.
        JCheckBox notepad=DesktopUi.toggle("Temp: a notepad that stays",app.store.notepadOn(Post.me(app.context).id));
        notepad.addActionListener(e->{boolean on=notepad.isSelected();app.disk.submit(()->{app.store.notepad(Post.me(app.context).id,on);return null;},done->app.refresh(),app::failed);});
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow("Temp: a notepad that stays",notepad));
        // Temp as a note to self (decision 84).
        JCheckBox toMine=DesktopUi.toggle("Temp: send what is in it",app.tempToMine());
        toMine.addActionListener(e->app.setTempToMine(toMine.isSelected()));
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow("Temp: send what is in it",toMine));
        DesktopUi.add(window,DesktopUi.note("What is let go on Temp goes to your other devices, and to the people you choose.",380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        DesktopUi.gap(window,4);DesktopUi.add(window,app.button("Who it goes to\u2026",app::chooseTempDevices));
        // Where what comes on Temp from my other devices shows: in Temp only, unless this is on (decision 98).
        JCheckBox tempHome=DesktopUi.toggle("Temp: also show on Home",app.store.tempOnHome());
        tempHome.addActionListener(e->app.setTempOnHome(tempHome.isSelected()));
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow("Temp: also show on Home",tempHome));
        // How long Recent keeps what was opened (the owner: "an option letting the user decide for how long").
        int[] keepDays={1,3,7,30};int kept=java.util.Arrays.binarySearch(keepDays,app.recentDays());
        JComboBox<String> keeps=DesktopUi.combo(new String[]{"A day","Three days","A week","A month"});keeps.setSelectedIndex(Math.max(0,kept));
        keeps.addActionListener(e->app.setRecentDays(keepDays[keeps.getSelectedIndex()]));
        JPanel keepRow=new JPanel(new BorderLayout(12,0));keepRow.setOpaque(false);keepRow.add(DesktopUi.body("Recent keeps"),BorderLayout.WEST);
        JPanel holdKeeps=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));holdKeeps.setOpaque(false);holdKeeps.add(keeps);keepRow.add(holdKeeps,BorderLayout.EAST);
        DesktopUi.gap(window,DesktopUi.S);DesktopUi.add(window,keepRow);
        // Favourites and the search on Home (decision 47), as Home's right-click switches them.
        JCheckBox dockOn=DesktopUi.toggle("Dock",app.showing(Desktop.SHOW_DOCK));
        dockOn.addActionListener(e->app.setShowing(Desktop.SHOW_DOCK,dockOn.isSelected()));
        JCheckBox searchOn=DesktopUi.toggle("Search",app.showing(Desktop.SHOW_SEARCH));
        searchOn.addActionListener(e->app.setShowing(Desktop.SHOW_SEARCH,searchOn.isSelected()));
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.switchRow("Dock",dockOn));window.add(DesktopUi.switchRow("Search",searchOn));
        // The same ladder as in a note's menu and on the phone: ten rungs. Here it is this PC's, for every note that
        // has no size of its own; one that has keeps it (see Reading).
        JPanel sizeHolder=new JPanel(new GridBagLayout());sizeHolder.setOpaque(false);sizeHolder.add(DesktopLook.ladder(app::textSize,app::setTextSize));
        // Its words on their own line and the ladder under them: beside a ladder this wide, "Taille du texte des notes" was cut
        // to "des note" (the owner's screenshot, 2026-12-01).
        DesktopUi.gap(window,DesktopUi.S);window.add(DesktopUi.row(DesktopUi.body("Text size of notes"),null));
        JPanel ladderRow=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));ladderRow.setOpaque(false);ladderRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        ladderRow.add(sizeHolder);window.add(ladderRow);
        DesktopUi.add(body,DesktopUi.card(null,window));
        DesktopUi.gap(body,DesktopUi.L);

        // Pictures made smaller on their way in, and those already here (the owner, 2026-10-06; decision 112).
        DesktopUi.add(body,DesktopUi.heading("Pictures and files"));DesktopUi.gap(body,DesktopUi.S);
        JCheckBox shrinkOn=DesktopUi.toggle(Shrink.SWITCH,app.store.shrinkPictures());
        shrinkOn.addActionListener(e->app.store.setShrinkPictures(shrinkOn.isSelected()));
        JPanel pictures=DesktopUi.column();pictures.add(DesktopUi.switchRow(Shrink.SWITCH,shrinkOn));
        DesktopUi.add(pictures,DesktopUi.note(Shrink.SWITCH_UNDER,380,DesktopUi.QUIET,DesktopUi.BODY.deriveFont(12.5f)));
        DesktopUi.gap(pictures,DesktopUi.S);DesktopUi.add(pictures,DesktopUi.actions(DesktopUi.button(Shrink.ALREADY,()->{box[0].dispose();app.shrinkHere();})));
        DesktopUi.add(body,DesktopUi.card(null,pictures));
        DesktopUi.gap(body,DesktopUi.L);

        // Who wrote what: whether it shows, and the colour your own writing takes. Other people's are theirs.
        DesktopUi.add(body,DesktopUi.heading("Writing colours"));DesktopUi.gap(body,DesktopUi.S);
        JCheckBox whoWrote=DesktopUi.toggle("Show who wrote what",app.whoWrote);
        whoWrote.addActionListener(e->app.setWhoWrote(whoWrote.isSelected()));
        JPanel writing=DesktopUi.column();writing.add(DesktopUi.switchRow("Show who wrote what",whoWrote));
        JPanel myInk=new JPanel(new GridBagLayout());myInk.setOpaque(false);
        writing.add(DesktopUi.row(DesktopUi.body("My writing colour"),myInk));
        app.inkRow(null,(you,row)->{myInk.add(row);myInk.revalidate();myInk.repaint();});
        DesktopUi.add(body,DesktopUi.card(null,writing));

        // The bar at the top (the owner, 2026-12-01: "a search bar in Settings (e.g. "Partagé")"; decision 367): the sections
        // that answer what is typed stay, the others are put away until it is emptied (SettingsFind). Read from the page as
        // it is drawn, in the language it is drawn in, so nothing on it can be missed.
        JTextField bar=new JTextField();bar.setName("settingsFind");bar.getAccessibleContext().setAccessibleName(Say.t("Find a setting"));
        bar.putClientProperty("JTextField.placeholderText",Say.t("Find a setting"));
        JLabel none=new JLabel(" ");none.setName("settingsNone");none.setFont(DesktopUi.BODY.deriveFont(13f));none.setForeground(DesktopUi.QUIET);none.setVisible(false);
        java.util.List<java.util.List<Component>> sections=sections(body);
        java.util.Set<Component> away=new java.util.HashSet<>();
        JScrollPane scroll=DesktopUi.scrolling(body);
        Runnable look=()->{
            String typed=bar.getText().trim();int answering=0;
            for(java.util.List<Component> section:sections) {
                java.util.List<String> lines=new java.util.ArrayList<>();for(Component one:section)said(one,lines);
                boolean stays=typed.isEmpty()||SettingsFind.answers(typed,"",lines);
                if(stays)answering++;
                // Only what the bar itself put away comes back: a line the page hides for its own reasons stays hidden.
                for(Component one:section) {
                    if(stays){if(away.remove(one))one.setVisible(true);}
                    else if(one.isVisible()){one.setVisible(false);away.add(one);}
                }
            }
            none.setText(answering==0?Say.t("Nothing found for “{0}”.",typed):" ");none.setVisible(answering==0);
            body.revalidate();body.repaint();scroll.getViewport().setViewPosition(new java.awt.Point(0,0));
        };
        bar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){look.run();}public void removeUpdate(javax.swing.event.DocumentEvent e){look.run();}public void changedUpdate(javax.swing.event.DocumentEvent e){}});
        JPanel top=new JPanel(new BorderLayout(0,4));top.setOpaque(false);top.setBorder(BorderFactory.createEmptyBorder(0,0,DesktopUi.S,0));top.add(bar);top.add(none,BorderLayout.SOUTH);
        JPanel page=new JPanel(new BorderLayout());page.setOpaque(false);page.add(top,BorderLayout.NORTH);page.add(scroll);
        if(find!=null&&!find.isBlank())bar.setText(find);
        box[0]=DesktopUi.sheet(app.frame,"Settings",page,null,true);
        box[0].getRootPane().putClientProperty("focus",bar);
        DesktopUi.show(box[0],540,760);
    }

    /**
     * The page's sections, as the bar keeps or puts them away: each heading with everything under it down to the next heading.
     * A heading is one of the page's own bold lines (DesktopUi.heading); one inside a card, like Relays, is part of its section.
     */
    static java.util.List<java.util.List<Component>> sections(JPanel body) {
        java.util.List<java.util.List<Component>> all=new java.util.ArrayList<>();java.util.List<Component> now=null;
        for(Component one:body.getComponents()) {
            if(one instanceof DesktopUi.Text heading&&heading.getFont().isBold()){now=new java.util.ArrayList<>();all.add(now);}
            if(now==null){now=new java.util.ArrayList<>();all.add(now);}
            now.add(one);
        }
        return all;
    }
    /** Every word a part of the page says: its lines, its buttons and switches, and what its choices offer. */
    static void said(Component part,java.util.List<String> into) {
        if(part instanceof JLabel label&&label.getText()!=null)into.add(label.getText());
        else if(part instanceof AbstractButton button&&button.getText()!=null)into.add(button.getText());
        else if(part instanceof javax.swing.text.JTextComponent words&&!words.isEditable())into.add(words.getText());
        else if(part instanceof JComboBox<?> choice)for(int i=0;i<choice.getItemCount();i++)into.add(String.valueOf(choice.getItemAt(i)));
        if(part instanceof java.awt.Container holds)for(Component inner:holds.getComponents())said(inner,into);
    }

    /**
     * The two ways notes travel (see Relays.ONLY_MINE): a real choice between two, so a round mark beside each,
     * with what each means under it. The relays are part of the second way and shown only while it is chosen.
     * The change is applied while Mininotes runs, and the line under the choice says so until it has.
     */
    private static JPanel travel(Desktop app) {
        JPanel card=DesktopUi.column();
        java.awt.Font small=DesktopUi.BODY.deriveFont(12.5f);
        boolean mine=Node.onlyMine(app.context);
        JRadioButton only=way(Relays.ONLY_MINE,mine),helpers=way(Relays.HELPERS,!mine);
        ButtonGroup ways=new ButtonGroup();ways.add(only);ways.add(helpers);
        card.add(wayRow(Relays.ONLY_MINE,only));
        DesktopUi.add(card,DesktopUi.note(Relays.travelLine(true),380,DesktopUi.QUIET,small));
        DesktopUi.gap(card,DesktopUi.S);
        card.add(wayRow(Relays.HELPERS,helpers));
        DesktopUi.add(card,DesktopUi.note(Relays.travelLine(false),380,DesktopUi.QUIET,small));
        // What is going on once a way is chosen; nothing, and no room, until then.
        DesktopUi.Text said=DesktopUi.note(" ",380,DesktopUi.QUIET,small);said.setVisible(false);
        DesktopUi.add(card,said);
        // The helpers themselves, under the way that uses them.
        JPanel through=DesktopUi.column();
        DesktopUi.gap(through,DesktopUi.M);DesktopUi.add(through,DesktopUi.heading("Relays"));DesktopUi.gap(through,DesktopUi.S);
        DesktopUi.add(through,relays(app));
        through.setVisible(!mine);
        DesktopUi.add(card,through);
        boolean[] was={mine};
        java.util.function.Consumer<Boolean> choose=on->{
            if(on==was[0])return;
            was[0]=on;through.setVisible(!on);card.revalidate();card.repaint();
            only.setEnabled(false);helpers.setEnabled(false);said.setVisible(true);
            said.setText(Say.t(on?"Letting go of every relay…":"Connecting to your relays…"));
            app.connectivity.submit(()->{Node.onlyMine(app.context,on);return null;},
                done->{only.setEnabled(true);helpers.setEnabled(true);said.setText(Say.t(on?"Notes go only between your devices now.":"Helpers carry notes when needed now."));},
                failure->{was[0]=!on;(on?helpers:only).setSelected(true);through.setVisible(on);only.setEnabled(true);helpers.setEnabled(true);said.setText(Say.t("That could not be changed."));});
        };
        only.addActionListener(e->choose.accept(true));
        helpers.addActionListener(e->choose.accept(false));
        return card;
    }
    private static JRadioButton way(String name,boolean chosen) {
        JRadioButton mark=new JRadioButton("",chosen);mark.setOpaque(false);mark.setFocusPainted(false);
        mark.getAccessibleContext().setAccessibleName(Say.t(name));mark.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return mark;
    }
    /** A way's name with its mark at the right, where a switch would be; the name chooses it too. */
    private static JPanel wayRow(String name,JRadioButton mark) {
        DesktopUi.Text words=DesktopUi.body(name);
        words.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent e){if(mark.isEnabled()&&!mark.isSelected())mark.doClick();}});
        return DesktopUi.row(words,mark);
    }

    /** Where a relay's state is read: the running node. The gallery, which runs none, draws one of each. */
    static java.util.function.Function<String,String> stateOf=Node::relayState;

    /**
     * The switch for the public relays, the owner's own relays each with its state and a Remove, and a field to
     * add one. Adding asks the relay first and keeps it only if it answered; every change is applied while
     * Mininotes runs, and what is going on is said in the line under the field until it has ended.
     */
    private static JPanel relays(Desktop app) {
        JPanel card=DesktopUi.column();
        java.awt.Font small=DesktopUi.BODY.deriveFont(12.5f);
        JCheckBox publicOn=DesktopUi.toggle(Relays.SWITCH,Node.publicRelays(app.context));
        card.add(DesktopUi.switchRow(Relays.SWITCH,publicOn));
        DesktopUi.Text means=DesktopUi.note(Node.relaysLine(app.context),380,DesktopUi.QUIET,small);
        DesktopUi.add(card,means);
        JPanel mine=DesktopUi.column();
        DesktopUi.gap(card,DesktopUi.S);DesktopUi.add(card,mine);
        JTextField typed=new JTextField(18);typed.putClientProperty("JTextField.placeholderText","host:port");
        typed.getAccessibleContext().setAccessibleName(Say.t("Add a relay, as host:port"));
        DesktopUi.Text said=DesktopUi.note(" ",380,DesktopUi.QUIET,small);
        Runnable[] draw={null};
        // What the line and the rows say now, to redraw only when it changed: a redraw every few seconds would flicker.
        java.util.function.Supplier<String> now=()->{
            StringBuilder told=new StringBuilder(Node.relaysLine(app.context));
            for(String one:Node.ownRelays(app.context))told.append('\n').append(one).append(' ').append(stateOf.apply(one));
            return told.toString();
        };
        String[] seen={null};
        // The line follows the relays by itself while Settings is open (decision 354, the owner 2026-11-17): looked at every
        // three seconds while it is showing, redrawn only when it changed, and stopped once it is no longer shown.
        javax.swing.Timer follow=new javax.swing.Timer(3000,tick->{
            if(!means.isDisplayable()){((javax.swing.Timer)tick.getSource()).stop();return;}
            if(means.isShowing()&&!now.get().equals(seen[0]))draw[0].run();
        });
        means.addHierarchyListener(change->{
            if((change.getChangeFlags()&(java.awt.event.HierarchyEvent.SHOWING_CHANGED|java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED))==0)return;
            if(means.isShowing()){if(!follow.isRunning())follow.start();}
            else follow.stop();
        });
        draw[0]=()->{
            mine.removeAll();
            for(String one:Node.ownRelays(app.context)) {
                String state=stateOf.apply(one);
                JButton[] remove={null};
                remove[0]=DesktopUi.button("Remove",()->{
                    remove[0].setEnabled(false);said.setText(Say.t("Letting go of {0}…",one));
                    app.connectivity.submit(()->{Node.removeRelay(app.context,one);return null;},
                        done->{said.setText(Say.t("Removed {0}.",one));draw[0].run();},
                        failure->{said.setText(Say.t("{0} could not be removed.",one));remove[0].setEnabled(true);});
                });
                remove[0].getAccessibleContext().setAccessibleName(Say.t("Remove {0}",one));
                // The address, its state quietly under it, and its button on the right, the edge under Add's.
                JPanel named=DesktopUi.column();DesktopUi.add(named,DesktopUi.body(one));
                if(!state.isEmpty())DesktopUi.add(named,DesktopUi.quiet(state));
                mine.add(DesktopUi.row(named,remove[0]));
            }
            means.setText(Say.t(Node.relaysLine(app.context)));
            mine.revalidate();mine.repaint();
            seen[0]=now.get();
        };
        draw[0].run();
        boolean[] quiet={false};
        publicOn.addActionListener(e->{
            if(quiet[0])return;boolean on=publicOn.isSelected();
            publicOn.setEnabled(false);said.setText(Say.t(on?"Connecting to the public relays…":"Letting go of the public relays…"));
            app.connectivity.submit(()->{Node.publicRelays(app.context,on);return null;},
                done->{publicOn.setEnabled(true);said.setText(Say.t(on?"The public relays are on.":"Only your relays are used now."));draw[0].run();},
                failure->{quiet[0]=true;publicOn.setSelected(!on);quiet[0]=false;publicOn.setEnabled(true);said.setText(Say.t("That could not be changed."));});
        });
        JButton[] adds={null};
        Runnable adding=()->{
            JButton add=adds[0];
            String problem=Relays.problem(typed.getText());
            if(problem!=null){said.setText(Say.t(problem));return;}
            String one=Relays.parse(typed.getText());
            java.util.List<String> kept=Node.ownRelays(app.context);
            if(kept.contains(one)){said.setText(Say.t("{0} is already one of your relays.",one));return;}
            if(kept.size()>=Relays.MOST){said.setText(Say.t("Eight relays is the most. Remove one first."));return;}
            add.setEnabled(false);typed.setEnabled(false);said.setText(Say.t("Checking {0}…",one));
            // Whether it was kept, known here rather than read off the words said: in French they never start "Added" (the owner's
            // screenshot, 2026-11-02: the address stayed in the field after Ajouté).
            boolean[] added={false};
            app.connectivity.submit(()->{
                if(!Node.relayAnswers(one))return Say.t("{0} did not answer, so it was not added. Check the address, and that the relay is running.",one);
                SwingUtilities.invokeLater(()->said.setText(Say.t("Connecting to {0}…",one)));
                boolean connected=Node.addRelay(app.context,one);
                added[0]=true;
                return connected?Say.t("Added. Connected to {0}.",one)
                    :Node.running()?Say.t("Added. {0} answered but did not take this PC yet; it is tried again every few minutes.",one)
                    :"Added. It is used once sharing starts.";
            },outcome->{
                add.setEnabled(true);typed.setEnabled(true);said.setText(Say.t(outcome));
                if(added[0])typed.setText("");
                draw[0].run();
            },failure->{add.setEnabled(true);typed.setEnabled(true);said.setText(Say.t("It could not be checked."));});
        };
        adds[0]=DesktopUi.button("Add",adding);typed.addActionListener(e->adding.run());
        card.add(DesktopUi.row(typed,adds[0]));
        DesktopUi.add(card,said);
        // How to have one of your own (the owner's OK, 2026-11-07, of "Your own relay… in Settings, Relays").
        DesktopUi.gap(card,4);
        DesktopUi.add(card,DesktopUi.actions(DesktopUi.button("Your own relay…",()->DesktopBackups.ownRelay(app,SwingUtilities.getWindowAncestor(card)))));
        // The same relays on every device of the owner's (decision 316): what is chosen here goes to them at the next round.
        JCheckBox same=DesktopUi.toggle(Relays.SAME,Node.relaysSame(app.context));
        DesktopUi.gap(card,DesktopUi.S);card.add(DesktopUi.switchRow(Relays.SAME,same));
        DesktopUi.add(card,DesktopUi.note(Relays.SAME_MEANS,380,DesktopUi.QUIET,small));
        same.addActionListener(e->{
            boolean on=same.isSelected();
            app.connectivity.submit(()->{Node.relaysSame(app.context,on);if(on&&Node.running())Node.roundNow();return null;},
                done->said.setText(Say.t(on?Relays.SAME_ON:Relays.SAME_OFF)),failure->said.setText(Say.t("That could not be changed.")));
        });
        return card;
    }
}
