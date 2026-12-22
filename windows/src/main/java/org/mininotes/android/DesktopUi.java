package org.mininotes.android;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.Border;

/**
 * One way to build every screen, so no screen has to decide spacing, type or buttons again.
 *
 * <p>Three text roles (title, body, quiet), one primary button per window, switches for on and off,
 * dropdowns for choices, and space on an eight-point grid. Nothing touches: every group sits inside
 * padding, and every row of buttons has a gap between them.
 */
final class DesktopUi {
    static final Color PAPER=Desktop.PAPER,INK=Desktop.INK,QUIET=Desktop.QUIET,ACCENT=Desktop.ACCENT;
    /** The side bar and bars around the paper: a shade under it. */
    static final Color SHELF=new Color(243,241,234);
    /** Cards: a shade above the paper. */
    static final Color CARD=new Color(255,255,252);
    static final Color LINE=new Color(226,223,213);
    static final Color WARN=new Color(166,68,52);
    static final int S=8,M=16,L=24;
    /**
     * Segoe UI with the system's fallbacks behind it - emoji included, through the font configuration the
     * app starts with - so a note written on a phone reads the same here, not as a row of boxes.
     */
    static final Font BODY=javax.swing.text.StyleContext.getDefaultStyleContext().getFont(family(System.getProperty("mininotes.language","")),Font.PLAIN,14);
    /**
     * The face the app is drawn in, for the language chosen (decision 160): Segoe UI has no Devanagari, Chinese or Japanese,
     * and Java's fallbacks on Windows add them only for a PC set to that language - so Hindi came out as boxes. Each of
     * those scripts gets the Windows face made for it, which has Latin letters too; any other language, Segoe UI.
     */
    static String family(String language) {
        String wanted=switch(language==null?"":language){case "hi"->"Nirmala UI";case "zh"->"Microsoft YaHei UI";case "ja"->"Yu Gothic UI";default->"Segoe UI";};
        return java.util.Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()).contains(wanted)?wanted:"Segoe UI";
    }
    /** The app's language as a Locale, for dates and months: the PC's own locale wrote them, not the language the app is set to. */
    static java.util.Locale locale(){return java.util.Locale.forLanguageTag(Say.language());}
    /** A face that can draw these words: the app's own where it can, else one of Windows' faces for other scripts. */
    static Font fontFor(String words,Font usual) {
        if(words==null||usual.canDisplayUpTo(words)==-1)return usual;
        for(String family:new String[]{"Nirmala UI","Microsoft YaHei UI","Yu Gothic UI","Malgun Gothic","Segoe UI Symbol"}) {
            Font one=new Font(family,usual.getStyle(),usual.getSize());
            if(one.getFamily().equals(family)&&one.canDisplayUpTo(words)==-1)return one;
        }
        return usual;
    }
    private static boolean installed;

    private DesktopUi(){}

    /** The look, once, before anything is drawn. */
    static synchronized void install() {
        if(installed)return;installed=true;
        // Persian is written from right to left: every window, as it opens, laid out mirrored (decision 160).
        if(!GraphicsEnvironment.isHeadless()&&Say.rightToLeft())Toolkit.getDefaultToolkit().addAWTEventListener(event->{
            if(event.getID()==java.awt.event.WindowEvent.WINDOW_OPENED&&event.getSource() instanceof Window w)
                w.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        },AWTEvent.WINDOW_EVENT_MASK);
        // The hand over anything that can be pressed: every button, switch, menu line and drop-down, set as the
        // pointer first reaches it, so no button made anywhere in the app can be left with the arrow.
        if(!GraphicsEnvironment.isHeadless())Toolkit.getDefaultToolkit().addAWTEventListener(event->{
            if(event.getID()!=java.awt.event.MouseEvent.MOUSE_ENTERED)return;
            Object over=event.getSource();
            if((over instanceof AbstractButton||over instanceof JComboBox)&&!((Component)over).isCursorSet())
                ((Component)over).setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        },AWTEvent.MOUSE_EVENT_MASK);
        FlatLaf.setGlobalExtraDefaults(Map.of(
            "@accentColor","#306348","@background","#FAF9F4","@foreground","#2B302B",
            "@selectionBackground","#DCE8DF","@selectionForeground","#2B302B",
            "@selectionInactiveBackground","#E7ECE6","@selectionInactiveForeground","#2B302B"));
        FlatLightLaf.setup();
        UIManager.put("defaultFont",BODY);
        UIManager.put("Component.arc",10);UIManager.put("Button.arc",10);UIManager.put("TextComponent.arc",10);
        UIManager.put("CheckBox.arc",6);UIManager.put("ProgressBar.arc",10);
        UIManager.put("Component.focusWidth",1);UIManager.put("Component.innerFocusWidth",0);
        UIManager.put("Button.margin",new Insets(6,14,6,14));
        UIManager.put("Button.background",CARD);UIManager.put("Button.borderColor",LINE);
        UIManager.put("Button.hoverBackground",new Color(244,242,235));
        UIManager.put("TextField.margin",new Insets(6,10,6,10));UIManager.put("ComboBox.padding",new Insets(4,8,4,8));
        UIManager.put("Component.borderColor",LINE);UIManager.put("Component.disabledBorderColor",LINE);
        UIManager.put("ScrollBar.width",10);UIManager.put("ScrollBar.thumbArc",999);UIManager.put("ScrollBar.thumbInsets",new Insets(2,2,2,2));
        UIManager.put("ScrollBar.track",PAPER);UIManager.put("ScrollBar.showButtons",false);
        // Not seen until the pointer is on it (see DesktopScroll).
        UIManager.put("ScrollBarUI",DesktopScroll.class.getName());UIManager.put(DesktopScroll.class.getName(),DesktopScroll.class);
        UIManager.put("Tree.rowHeight",30);UIManager.put("Tree.paintLines",false);UIManager.put("Tree.selectionArc",8);
        UIManager.put("Tree.selectionInsets",new Insets(0,4,0,4));UIManager.put("Tree.background",SHELF);
        UIManager.put("List.selectionArc",8);UIManager.put("List.selectionInsets",new Insets(0,4,0,4));
        UIManager.put("PopupMenu.borderCornerRadius",10);UIManager.put("MenuItem.selectionArc",6);
        UIManager.put("MenuItem.selectionInsets",new Insets(0,4,0,4));UIManager.put("MenuItem.margin",new Insets(6,12,6,12));
        // Every kind of line keeps the same margin: a submenu (Colour ▸) kept FlatLaf's narrower one, and its
        // name stood left of every other name in the menu.
        for(String kind:new String[]{"Menu","CheckBoxMenuItem","RadioButtonMenuItem"})UIManager.put(kind+".margin",new Insets(6,12,6,12));
        // No menu here has icons, so no room is kept for one: the words start at the edge, not a thumb's width in.
        UIManager.put("MenuItem.minimumIconSize",new Dimension(0,0));UIManager.put("MenuItem.textIconGap",0);
        UIManager.put("CheckBoxMenuItem.minimumIconSize",new Dimension(0,0));
        UIManager.put("TitlePane.unifiedBackground",true);UIManager.put("TitlePane.background",PAPER);
        UIManager.put("SplitPaneDivider.style","plain");UIManager.put("SplitPane.dividerSize",1);
        UIManager.put("Separator.foreground",LINE);UIManager.put("ToolTip.background",CARD);
        UIManager.put("OptionPane.background",PAPER);UIManager.put("Panel.background",PAPER);
        // Every password field: an eye to show what was typed, and a sign when Caps Lock is on.
        UIManager.put("PasswordField.showRevealButton",true);UIManager.put("PasswordField.showCapsLock",true);
    }

    // ---- text ------------------------------------------------------------------------------------------

    static Text title(String text){return new Text(text,BODY.deriveFont(Font.BOLD,20f),INK,0);}
    /** A group's name: the heading inside a window. */
    static Text heading(String text){return new Text(text,BODY.deriveFont(Font.BOLD,15f),INK,0);}
    static Text body(String text){return new Text(text,BODY,INK,0);}
    static Text quiet(String text){return new Text(text,BODY.deriveFont(13f),QUIET,0);}
    /** Quiet text that wraps at a width, measured so it is never cut off or left on one line. */
    static Text note(String text){return note(text,360,QUIET,BODY.deriveFont(13f));}
    static Text note(String text,int width,Color colour,Font font){return new Text(text,font,colour,width);}
    /**
     * Quiet text that takes the whole width it is given and wraps there: a line under a device that reads across its card,
     * never folded into a narrow column beside something else (decision 97).
     */
    static Text spread(String text){return new Text(text,BODY.deriveFont(13f),QUIET,SPREAD);}
    /** The width a spread text wraps at: whatever its column gives it. */
    static final int SPREAD=-1;

    /**
     * Words that can be selected and copied, like any text on a page - an address, a time, a sentence to
     * pass on - but not typed in, and passed over by Tab, which goes from one control to the next.
     */
    static final class Text extends JTextArea {
        private final int wrap;
        Text(String text,Font font,Color colour,int wrap) {
            // In the language chosen (decision 160): looked up by its English, a whole phrase at a time.
            super(Say.t(text));this.wrap=wrap;
            setEditable(false);setOpaque(false);setBorder(null);setMargin(new Insets(0,0,0,0));
            setFont(font);setForeground(colour);setLineWrap(wrap!=0);setWrapStyleWord(true);
            setSelectionColor(new Color(0xDC,0xE8,0xDF));setSelectedTextColor(INK);
            // No blinking caret in something that cannot be typed in; selecting still works.
            setCaret(new javax.swing.text.DefaultCaret(){
                @Override public void setVisible(boolean shown){super.setVisible(false);}
                {setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);}
            });
            // What is shown, in the language chosen: given the English, a screen reader read it in English.
            getAccessibleContext().setAccessibleName(getText());
        }
        @Override public void setText(String text){super.setText(text);if(getAccessibleContext()!=null)getAccessibleContext().setAccessibleName(text);}
        /** Emoji in colour, painted over what is behind this text: a card, a bar or the paper. */
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            ColourEmoji colour=ColourEmoji.get();if(colour==null)return;
            // The colour behind is handed to the painter, not set here: setting it asked for a repaint on every
            // paint, and the whole window redrew itself without end - too busy to hear the close button.
            colour.paint(this,g,ground(this));
        }
        @Override public Dimension getPreferredSize() {
            if(wrap==SPREAD) {
                // As tall as its lines at the width it was given, and asking for no width of its own, so the column decides.
                int wide=getWidth()>0?getWidth():360;if(getWidth()<=0)setSize(wide,Short.MAX_VALUE);
                return new Dimension(Math.min(wide,120),super.getPreferredSize().height);
            }
            if(wrap<=0)return super.getPreferredSize();
            // Laid out at its width first, so the height is that of the lines it really wraps into.
            if(getWidth()!=wrap)setSize(wrap,Short.MAX_VALUE);
            return new Dimension(wrap,super.getPreferredSize().height);
        }
        @Override public Dimension getMaximumSize(){Dimension d=getPreferredSize();return wrap>0?d:new Dimension(Integer.MAX_VALUE,d.height);}
        /** Given another width, a spread text has another height: the column is asked to lay it out again. */
        @Override public void setBounds(int x,int y,int width,int height) {
            boolean wider=wrap==SPREAD&&width!=getWidth();super.setBounds(x,y,width,height);
            if(wider)SwingUtilities.invokeLater(()->{revalidate();repaint();});
        }
    }
    /** The colour actually behind a component: the nearest that says so, or the nearest that paints itself. */
    static Color ground(Component c) {
        for(Component up=c.getParent();up!=null;up=up.getParent()) {
            if(up instanceof JComponent j&&j.getClientProperty("ground") instanceof Color said)return said;
            if(up.isOpaque())return up.getBackground();
        }
        return PAPER;
    }
    /** Tab from control to control, not onto every sentence on the way. */
    static FocusTraversalPolicy skippingText() {
        return new LayoutFocusTraversalPolicy(){
            @Override protected boolean accept(Component c){return !(c instanceof Text)&&super.accept(c);}
        };
    }
    // ---- buttons ---------------------------------------------------------------------------------------

    /** A drop-down whose words are said in the language chosen as they are drawn (decision 160); its items stay English. */
    @SafeVarargs static <E> JComboBox<E> combo(E... items){JComboBox<E> box=new JComboBox<>(items);translate(box);return box;}
    static void translate(JComboBox<?> box) {
        @SuppressWarnings("unchecked") ListCellRenderer<Object> was=(ListCellRenderer<Object>)box.getRenderer();
        box.setRenderer((list,value,index,selected,focused)->was.getListCellRendererComponent(list,value instanceof String s?Say.t(s):value,index,selected,focused));
    }

    static JButton button(String text,Runnable action){JButton b=new JButton(Say.t(text));b.putClientProperty("words",text);b.setFocusPainted(false);b.addActionListener(e->action.run());return b;}
    /** The one thing a window is for. Filled, and only ever one per window. */
    static JButton primary(String text,Runnable action) {
        JButton b=button(text,action);
        b.putClientProperty(FlatClientProperties.STYLE,"background:#306348;foreground:#FFFFFF;hoverBackground:#2A5840;pressedBackground:#224A35;"
            +"borderColor:#306348;hoverBorderColor:#2A5840;focusedBorderColor:#8FB59E;disabledBackground:#A9BCAE;font:bold");
        return b;
    }
    /** Something that cannot be taken back. */
    static JButton danger(String text,Runnable action) {
        JButton b=button(text,action);b.putClientProperty(FlatClientProperties.STYLE,"foreground:#A64434;borderColor:#E3C4BD");return b;
    }
    /** Buttons in a row, with space between them, starting at the left. */
    static JPanel actions(JComponent... items){return flow(FlowLayout.LEFT,items);}
    /** A window's closing row: to the right, the primary last, where the eye ends. */
    static JPanel footer(JComponent... items){return flow(FlowLayout.RIGHT,items);}
    private static JPanel flow(int align,JComponent... items) {
        JPanel p=new JPanel(new Wrapping(align));p.setOpaque(false);
        // FlowLayout puts its gaps before the first item and above the first row too; this takes them back so rows line up
        // with text, and a row that wraps has its gap between its lines only.
        p.setBorder(BorderFactory.createEmptyBorder(-S,align==FlowLayout.LEFT?-S:0,-S,align==FlowLayout.RIGHT?-S:0));
        for(JComponent item:items)if(item!=null)p.add(item);
        return p;
    }

    /**
     * A row of buttons that, too wide for its box, goes on in a line under the first, and says it is that tall (the owner,
     * 2026-10-13: "make sure the login window always displays all buttons in full"). A plain FlowLayout wraps them as
     * well, but measures one line, and the box was made one line too short: in French the last button was cut off.
     */
    static final class Wrapping extends FlowLayout {
        Wrapping(int align){super(align,S,S);}
        @Override public Dimension preferredLayoutSize(Container target){return size(target,true);}
        @Override public Dimension minimumLayoutSize(Container target){return size(target,false);}
        private Dimension size(Container target,boolean preferred) {
            synchronized(target.getTreeLock()) {
                // The width it has, or the nearest the box gives it; none yet, one line, as FlowLayout measures.
                // Never a window's own: before it is laid out it is a narrow guess (133 for a new box), and the rows measured
                // against it stayed in the column above, a card left three buttons tall (the Backup page, decision 329).
                int width=0;for(Container up=target;up!=null&&!(up instanceof Window)&&width==0;up=up.getParent())width=up.getWidth();
                Insets in=target.getInsets();int hgap=getHgap(),vgap=getVgap();
                int most=width<=0?Integer.MAX_VALUE:width-in.left-in.right-2*hgap;
                int wide=0,tall=0,rowWide=0,rowTall=0,rows=0;
                for(Component one:target.getComponents()) {
                    if(!one.isVisible())continue;
                    Dimension d=preferred?one.getPreferredSize():one.getMinimumSize();
                    if(rowWide>0&&rowWide+hgap+d.width>most){wide=Math.max(wide,rowWide);tall+=rowTall;rows++;rowWide=0;rowTall=0;}
                    rowWide+=(rowWide>0?hgap:0)+d.width;rowTall=Math.max(rowTall,d.height);
                }
                if(rowWide>0){wide=Math.max(wide,rowWide);tall+=rowTall;rows++;}                return new Dimension(wide+in.left+in.right+2*hgap,tall+(rows+1)*vgap+in.top+in.bottom);
            }
        }
    }

    // ---- on and off ------------------------------------------------------------------------------------

    /** A switch, as on the phone: a track and a thumb. Keyboard, focus and screen readers as a check box. */
    static JCheckBox toggle(String accessibleName,boolean on) {
        JCheckBox box=new JCheckBox("",on);box.setOpaque(false);box.setFocusPainted(false);
        box.setIcon(new SwitchIcon());box.setSelectedIcon(new SwitchIcon());box.setDisabledIcon(new SwitchIcon());box.setDisabledSelectedIcon(new SwitchIcon());
        box.getAccessibleContext().setAccessibleName(Say.t(accessibleName));box.setToolTipText(null);
        box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));return box;
    }
    private static final class SwitchIcon implements Icon {
        public int getIconWidth(){return 38;}
        public int getIconHeight(){return 22;}
        public void paintIcon(Component c,Graphics g0,int x,int y) {
            AbstractButton b=(AbstractButton)c;boolean on=b.isSelected(),enabled=b.isEnabled();
            Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            Color track=on?ACCENT:new Color(205,203,194);if(!enabled)track=mix(track,PAPER,0.55f);
            g.setColor(track);g.fillRoundRect(x,y,38,22,22,22);
            g.setColor(Color.WHITE);int knob=16,kx=on?x+38-3-knob:x+3;g.fillOval(kx,y+3,knob,knob);
            if(b.isFocusOwner()){g.setColor(mix(ACCENT,Color.WHITE,0.45f));g.setStroke(new BasicStroke(2f));g.drawRoundRect(x-1,y-1,39,23,24,24);}
            g.dispose();
        }
    }
    static Color mix(Color a,Color b,float t){return new Color(Math.round(a.getRed()+(b.getRed()-a.getRed())*t),Math.round(a.getGreen()+(b.getGreen()-a.getGreen())*t),Math.round(a.getBlue()+(b.getBlue()-a.getBlue())*t));}

    // ---- layout ----------------------------------------------------------------------------------------

    /** A column that lets each row be as wide as the column, and no taller than it needs. */
    static JPanel column() {
        JPanel p=new JPanel(){
            @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
        };p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setOpaque(false);return p;
    }
    static void add(JPanel column,JComponent item){item.setAlignmentX(Component.LEFT_ALIGNMENT);column.add(item);}
    static void gap(JPanel column,int size){column.add(Box.createVerticalStrut(size));}
    /** A thing on the left, and what it does or says on the right, sharing one line. */
    static JPanel row(JComponent left,JComponent right) {
        JPanel p=new JPanel(new BorderLayout(M,0)){
            @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
        };p.setOpaque(false);
        JPanel leftMiddle=new JPanel(new GridBagLayout());leftMiddle.setOpaque(false);
        GridBagConstraints at=new GridBagConstraints();at.anchor=GridBagConstraints.WEST;at.weightx=1;at.fill=GridBagConstraints.HORIZONTAL;leftMiddle.add(left,at);p.add(leftMiddle);
        // Whatever is on the right sits in the middle of the row's height, whether a word or a control.
        if(right!=null){JPanel middle=new JPanel(new GridBagLayout());middle.setOpaque(false);middle.add(right);p.add(middle,BorderLayout.EAST);}
        p.setBorder(BorderFactory.createEmptyBorder(6,0,6,0));p.setAlignmentX(Component.LEFT_ALIGNMENT);return p;
    }
    /** A label with its switch at the right; the label turns it too. */
    static JPanel switchRow(String label,JCheckBox toggle) {
        Text said=body(label);
        said.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(toggle.isEnabled())toggle.doClick();}});
        return row(said,toggle);
    }
    /** A round with a person's first letter: people are shown as people, never as addresses. */
    static JComponent avatar(String name) {
        return new JComponent(){
            {setPreferredSize(new Dimension(32,32));setMinimumSize(getPreferredSize());}
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                // In the person's colour where one was given it (Desktop.inkOnRound), so two P's are told apart.
                Object fill=getClientProperty("fill"),letter=getClientProperty("letter");
                // Their picture, where they have one (decision 158).
                java.awt.image.BufferedImage face=getClientProperty("faceOf") instanceof String who?DesktopFaces.of(who.isEmpty()?null:who):null;
                if(face!=null)DesktopFaces.paintRound(g,face,0,0,32);
                else if(fill instanceof Color f&&letter instanceof Color l)paintAvatar(g,name,0,0,32,f,l);else paintAvatar(g,name,0,0,32);g.dispose();
            }
        };
    }
    /** The round itself, at any size: the same one on a line of people and, smaller, under a note's title. */
    static void paintAvatar(Graphics2D g,String name,int x,int y,int side){paintAvatar(g,name,x,y,side,new Color(221,232,224),ACCENT);}
    /** The same, in other colours: a person's writing colour, where the round says whose coloured words are whose. */
    static void paintAvatar(Graphics2D g,String name,int x,int y,int side,Color fill,Color letterColour) {
        String letter=name==null||name.isBlank()?"?":new String(Character.toChars(name.trim().codePointAt(0))).toUpperCase(java.util.Locale.ROOT);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setColor(fill);g.fillOval(x,y,side,side);g.setColor(letterColour);g.setFont(BODY.deriveFont(Font.BOLD,side*0.44f));
        FontMetrics m=g.getFontMetrics();g.drawString(letter,x+(side-m.stringWidth(letter))/2f,y+(side-m.getHeight())/2f+m.getAscent());
    }
    /** A person: their round, their name, and a quiet line under it. */
    static JPanel person(String name,String under) {
        JPanel words=column();add(words,body(name));if(under!=null&&!under.isEmpty())add(words,quiet(under));
        JPanel p=new JPanel(new BorderLayout(12,0));p.setOpaque(false);JPanel round=new JPanel(new GridBagLayout());round.setOpaque(false);round.add(avatar(name));
        p.add(round,BorderLayout.WEST);JPanel middle=new JPanel(new GridBagLayout());middle.setOpaque(false);
        GridBagConstraints at=new GridBagConstraints();at.anchor=GridBagConstraints.WEST;at.weightx=1;at.fill=GridBagConstraints.HORIZONTAL;middle.add(words,at);p.add(middle);
        return p;
    }

    /** A group of things that belong together, on a card of its own. */
    static JPanel card(String heading,JComponent... items) {
        JPanel inside=column();
        if(heading!=null){add(inside,heading(heading));gap(inside,12);}
        for(JComponent item:items)if(item!=null)add(inside,item);
        JPanel card=new JPanel(new BorderLayout()){
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(CARD);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                g.setColor(LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);g.dispose();
            }
            @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
        };
        card.setOpaque(false);card.putClientProperty("ground",CARD);card.setBorder(BorderFactory.createEmptyBorder(M,M+4,M,M+4));card.add(inside);card.setAlignmentX(Component.LEFT_ALIGNMENT);
        return card;
    }
    static Border padding(int top,int side,int bottom){return BorderFactory.createEmptyBorder(top,side,bottom,side);}

    /**
     * A message lying over the foot of a window, as wide as the window less a margin, on a rounded strip of its own:
     * it comes and goes over what is there without moving any of it (decision 97, the owner: "display the message over
     * the elements on the page so that they don't move for the message"). Placed again whenever the window changes
     * size or the words change; shown and hidden by its caller.
     */
    static JPanel floating(JFrame frame,Text said) {
        JPanel strip=new JPanel(new BorderLayout()){
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                // A faint shadow under it, so it reads as lying over the page and not as a part of it.
                g.setColor(new Color(20,24,20,22));g.fillRoundRect(1,3,getWidth()-2,getHeight()-3,14,14);
                g.setColor(SHELF);g.fillRoundRect(0,0,getWidth()-1,getHeight()-3,14,14);
                g.setColor(LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-4,14,14);g.dispose();
            }
        };
        strip.setOpaque(false);strip.putClientProperty("ground",SHELF);strip.setBorder(BorderFactory.createEmptyBorder(8,16,11,16));
        said.setOpaque(false);said.setBorder(null);said.setLineWrap(true);said.setWrapStyleWord(true);strip.add(said);
        JLayeredPane layers=frame.getLayeredPane();layers.add(strip,JLayeredPane.MODAL_LAYER);
        Runnable place=()->{
            // As wide as its words, and in the middle of the foot (the owner, 2026-10-13: "the message should be smaller, not
            // covering the whole footer"); words longer than the window wrap within it.
            Rectangle content=frame.getContentPane().getBounds();int margin=M,most=Math.max(80,content.width-2*margin);
            Insets in=strip.getInsets();FontMetrics measure=said.getFontMetrics(said.getFont());int words=0;
            for(String line:said.getText().split("\n"))words=Math.max(words,measure.stringWidth(line));
            int wide=Math.min(most,words+in.left+in.right+6);
            said.setSize(wide-in.left-in.right,Short.MAX_VALUE);
            int tall=said.getPreferredSize().height+in.top+in.bottom;
            strip.setBounds(content.x+(content.width-wide)/2,content.y+content.height-tall-margin+4,wide,tall);strip.revalidate();strip.repaint();
        };
        strip.putClientProperty("place",place);
        layers.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){place.run();}});
        place.run();return strip;
    }
    /**
     * A notice in the middle of a window, over what is there, for a moment (the owner, 2026-10-19: "The Integritas message is
     * too low, it should be centred on the screen"; decision 218): larger words on a card with a shadow, gone after a few
     * seconds or at a click, and a newer one takes its place. On top of any box open over the window too.
     */
    static JPanel centred(Window over,String words) {
        if(!(over instanceof RootPaneContainer root))return null;
        JLayeredPane layers=root.getLayeredPane();
        for(Component c:layers.getComponentsInLayer(JLayeredPane.POPUP_LAYER))if(c instanceof JComponent j&&j.getClientProperty("centred")!=null){layers.remove(c);layers.repaint();}
        Text said=new Text(words,BODY.deriveFont(Font.BOLD,16f),INK,0);said.setLineWrap(true);said.setWrapStyleWord(true);said.setName("centredNotice");
        JPanel card=new JPanel(new BorderLayout()){
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g=(Graphics2D)g0.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(20,24,20,40));g.fillRoundRect(2,5,getWidth()-4,getHeight()-5,20,20);
                g.setColor(CARD);g.fillRoundRect(0,0,getWidth()-1,getHeight()-5,20,20);
                g.setColor(LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-6,20,20);g.dispose();
            }
        };
        card.setOpaque(false);card.putClientProperty("centred",Boolean.TRUE);card.putClientProperty("ground",CARD);card.setBorder(BorderFactory.createEmptyBorder(20,28,24,28));card.add(said);
        Runnable place=()->{
            Rectangle area=root.getContentPane().getBounds();Insets in=card.getInsets();FontMetrics measure=said.getFontMetrics(said.getFont());int longest=0;
            for(String line:said.getText().split("\n"))longest=Math.max(longest,measure.stringWidth(line));
            int wide=Math.min(Math.max(220,area.width-2*L),Math.min(520,longest+in.left+in.right+8));
            said.setSize(wide-in.left-in.right,Short.MAX_VALUE);int tall=said.getPreferredSize().height+in.top+in.bottom;
            card.setBounds(area.x+(area.width-wide)/2,area.y+(area.height-tall)/2,wide,tall);card.revalidate();card.repaint();
        };
        layers.add(card,JLayeredPane.POPUP_LAYER);place.run();
        javax.swing.Timer gone=new javax.swing.Timer(5000,e->{layers.remove(card);layers.repaint();});gone.setRepeats(false);gone.start();
        MouseAdapter click=new MouseAdapter(){public void mouseClicked(MouseEvent e){gone.stop();layers.remove(card);layers.repaint();}};
        card.addMouseListener(click);said.addMouseListener(click);
        return card;
    }
    /** Puts a floating message where it belongs again, after its words changed. */
    static void placeFloating(JPanel strip){if(strip.getClientProperty("place") instanceof Runnable place)place.run();}

    // ---- windows ---------------------------------------------------------------------------------------

    /**
     * A window of the pad's own: its title at the top of the page, the body, and the closing row on a
     * bar of its own. Escape closes it. Pass the primary button as the last of the footer's items.
     */
    static JDialog sheet(Window owner,String title,JComponent body,JComponent footer,boolean modal) {
        JDialog dialog=new JDialog(owner,Say.t(title),modal?Dialog.ModalityType.APPLICATION_MODAL:Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel page=new JPanel(new BorderLayout());page.setBackground(PAPER);
        JPanel top=new JPanel(new BorderLayout());top.setOpaque(false);top.setBorder(padding(L-4,L,M));top.add(title(title));page.add(top,BorderLayout.NORTH);dialog.getRootPane().putClientProperty("top",top);
        JPanel middle=new JPanel(new BorderLayout());middle.setOpaque(false);middle.setBorder(padding(0,L,M));middle.add(body);page.add(middle);
        if(footer!=null) {
            JPanel bottom=new JPanel(new BorderLayout());bottom.setBackground(SHELF);
            bottom.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1,0,0,0,LINE),padding(12,L,12)));
            bottom.add(footer);page.add(bottom,BorderLayout.SOUTH);
        }
        dialog.setContentPane(page);dialog.setFocusTraversalPolicy(skippingText());
        // Opening puts the ring on the window's own button, not on whatever control happens to come first.
        dialog.addWindowListener(new WindowAdapter(){public void windowOpened(WindowEvent e){
            JButton main=dialog.getRootPane().getDefaultButton();
            JComponent wants=(JComponent)dialog.getRootPane().getClientProperty("focus");
            if(wants!=null)wants.requestFocusInWindow();else if(main!=null)main.requestFocusInWindow();else page.requestFocusInWindow();
        }});
        dialog.getRootPane().registerKeyboardAction(e->dialog.dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        return dialog;
    }
    /** Sized to what it holds, within a floor and a ceiling, over its owner. */
    static void show(JDialog dialog,int width,int maxHeight){show(dialog,width,0,maxHeight);}
    /** The same, never shorter than a floor: a box whose pages differ in length keeps one size as they are turned. */
    static void show(JDialog dialog,int width,int minHeight,int maxHeight) {
        dialog.pack();
        dialog.setSize(Math.max(width,Math.min(dialog.getWidth(),width+160)),Math.min(maxHeight,Math.max(minHeight,dialog.getHeight())));
        // Measured again at the width it now has: a row of buttons that wraps there is taller than it was at its own width,
        // and the box grows to show all of it, as far as the screen allows (see Wrapping).
        dialog.validate();int tall=dialog.getPreferredSize().height;
        if(tall>dialog.getHeight()) {
            Rectangle screen=dialog.getGraphicsConfiguration()==null?null:dialog.getGraphicsConfiguration().getBounds();
            dialog.setSize(dialog.getWidth(),screen==null?tall:Math.min(tall,screen.height-40));
        }
        dialog.setLocationRelativeTo(dialog.getOwner());
        if(!dialog.isModal()||!(dialog.getOwner() instanceof RootPaneContainer)){dialog.setVisible(true);return;}
        // Windows lets nothing reach a window behind a modal one, so a click beside the box could not close
        // it. So it is shown as an ordinary window over a shade that covers the one behind - the shade takes
        // that click - and this still waits here until it closes, as a modal window would.
        dialog.setModalityType(Dialog.ModalityType.MODELESS);
        SecondaryLoop waiting=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){waiting.exit();}});
        shade(dialog);dialog.setVisible(true);
        if(dialog.isDisplayable())waiting.enter();
    }

    /**
     * A faint shade over the window behind a box: it says which window is in front, and a click on it
     * closes the box. It goes when the box goes. The window behind stays behind while the box is open.
     */
    static void shade(JDialog dialog) {
        if(!(dialog.getOwner() instanceof RootPaneContainer behind))return;
        Component before=behind.getGlassPane();
        JComponent shade=new JComponent(){
            @Override protected void paintComponent(Graphics g){g.setColor(new Color(20,24,20,38));g.fillRect(0,0,getWidth(),getHeight());}
        };
        MouseAdapter closes=new MouseAdapter(){public void mousePressed(MouseEvent e){dialog.dispose();}};
        shade.addMouseListener(closes);shade.addMouseMotionListener(new MouseMotionAdapter(){});shade.addMouseWheelListener(e->{});
        shade.setCursor(Cursor.getDefaultCursor());
        behind.setGlassPane(shade);shade.setVisible(true);
        WindowAdapter front=new WindowAdapter(){public void windowActivated(WindowEvent e){if(dialog.isShowing())dialog.toFront();}};
        ((Window)behind).addWindowListener(front);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){
            shade.setVisible(false);behind.setGlassPane(before);before.setVisible(false);((Window)behind).removeWindowListener(front);
        }});
    }
    // ---- pages reached from pages, and two views of one box (decision 103) ------------------------------

    /**
     * A sheet's top drawn again for a page reached from another (the owner, 2026-10-05: "we can always come back to the
     * previous level when digging an element"): ‹ and where it goes back to, over the page's own title, and what can be
     * done to the page at its right. {@code backTo} null for a first level, which has its title alone.
     */
    static void head(JDialog dialog,String backTo,Runnable back,String title,JComponent more) {
        JPanel top=(JPanel)dialog.getRootPane().getClientProperty("top");
        top.removeAll();dialog.setTitle(Say.t(title));
        if(backTo!=null) {
            // As a note's way back to Home is (the owner, 2026-10-18: "make sure we don't have these boxes cut on the left side,
            // don't put these back elements in a box, align this with what we have at the note level"): the arrow and the name,
            // bold, no box, its words translated whole.
            JButton to=new JButton(Say.t(backTo),Desktop.backIcon());to.setName("back");to.setIconTextGap(6);
            to.putClientProperty(com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE,com.formdev.flatlaf.FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            to.setFont(BODY.deriveFont(Font.BOLD,14f));to.setForeground(INK);to.setFocusPainted(false);to.setMargin(new Insets(4,6,4,8));
            to.addActionListener(e->back.run());
            to.getAccessibleContext().setAccessibleName(Say.t("Back to {0}",Say.t(backTo)));
            JPanel line=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));line.setOpaque(false);line.add(to);
            line.setBorder(BorderFactory.createEmptyBorder(0,-6,4,0));top.add(line,BorderLayout.NORTH);
        }
        top.add(title(title));
        if(more!=null){JPanel right=new JPanel(new GridBagLayout());right.setOpaque(false);right.add(more);top.add(right,BorderLayout.EAST);}
        top.setBorder(padding(backTo==null?L-4:S,L,M));
        top.revalidate();top.repaint();
    }
    /** Escape and the window's ✕ go back one level, as ‹ does, in a sheet that has levels; its first level closes it. */
    static void leaves(JDialog dialog,Runnable back) {
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){back.run();}});
        dialog.getRootPane().registerKeyboardAction(e->back.run(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
    }
    /** A button drawn as words, with no frame round it: ‹ back, › into, a name that folds open. */
    static JButton quietButton(String text,Runnable action) {
        JButton b=button(text,action);b.putClientProperty(FlatClientProperties.BUTTON_TYPE,FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        b.setForeground(QUIET);b.setFont(BODY.deriveFont(14f));b.setMargin(new Insets(2,6,2,6));b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }
    /**
     * A link: words in the accent, the hand over them and underlined while it is there, opening a page or a place (the owner,
     * 2026-10-21: "Make know more a clickable link and use the integritas.technology label"; decision 231). No frame and no
     * ›, which says going into something of the app's own.
     */
    static JButton link(String text,Runnable open) {
        JButton b=button(text,open);b.putClientProperty(FlatClientProperties.BUTTON_TYPE,FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        b.setContentAreaFilled(false);b.setForeground(ACCENT);b.setFont(BODY.deriveFont(14f));b.setMargin(new Insets(2,0,2,0));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.putClientProperty("link",Boolean.TRUE);
        b.addMouseListener(new MouseAdapter(){
            @Override public void mouseEntered(MouseEvent e){b.setFont(underlined(b.getFont(),true));}
            @Override public void mouseExited(MouseEvent e){b.setFont(underlined(b.getFont(),false));}
        });
        return b;
    }
    /** The same letters, underlined or not. */
    static Font underlined(Font font,boolean on) {
        return font.deriveFont(Map.of(java.awt.font.TextAttribute.UNDERLINE,on?java.awt.font.TextAttribute.UNDERLINE_ON:Integer.valueOf(-1)));
    }
    /**
     * Two views of one box, switched at its top, the one in view marked under its name (the owner, 2026-10-05: "it should
     * be clearly 2 sections").
     */
    static JPanel views(String[] names,int shown,java.util.function.IntConsumer show) {
        JPanel line=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));line.setOpaque(false);ButtonGroup one=new ButtonGroup();
        for(int at=0;at<names.length;at++) {
            int which=at;JToggleButton view=new JToggleButton(Say.t(names[at]),at==shown);view.setFocusPainted(false);
            view.putClientProperty(FlatClientProperties.BUTTON_TYPE,FlatClientProperties.BUTTON_TYPE_TAB);
            view.putClientProperty(FlatClientProperties.STYLE,"tabUnderlineColor:#306348;tabUnderlineHeight:3;tabSelectedForeground:#2B302B");
            view.setFont(BODY.deriveFont(at==shown?Font.BOLD:Font.PLAIN,15f));view.setForeground(at==shown?INK:QUIET);view.setMargin(new Insets(6,14,8,14));
            view.getAccessibleContext().setAccessibleName(Say.t(at==shown?"{0} view, shown":"{0} view",Say.t(names[at])));
            view.addActionListener(e->{if(which!=shown)show.accept(which);else view.setSelected(true);});
            one.add(view);line.add(view);
        }
        JPanel under=new JPanel(new BorderLayout());under.setOpaque(false);under.add(line,BorderLayout.WEST);
        under.setBorder(BorderFactory.createMatteBorder(0,0,1,0,LINE));under.setAlignmentX(Component.LEFT_ALIGNMENT);
        under.setMaximumSize(new Dimension(Integer.MAX_VALUE,under.getPreferredSize().height));
        return under;
    }
    /**
     * A group somebody is in or is not, small, under their name: in is filled, with a tick; not in is outlined, with a
     * plus. A click changes it, as a switch would.
     */
    static JButton chip(String name,boolean in,Runnable flip) {
        JButton b=button(name+(in?"  ✓":"  +"),flip);b.setFont(BODY.deriveFont(12.5f));b.setMargin(new Insets(1,9,1,9));
        b.putClientProperty(FlatClientProperties.MINIMUM_HEIGHT,24);b.putClientProperty(FlatClientProperties.MINIMUM_WIDTH,0);
        b.putClientProperty(FlatClientProperties.STYLE,in?"arc:999;background:#DCE8DF;borderColor:#C3D6C9;foreground:#306348;hoverBackground:#CFE0D4;focusedBackground:#DCE8DF"
            :"arc:999;background:#FFFFFC;borderColor:#CFCCBE;foreground:#6F756C;hoverBackground:#F3F1EA;focusedBackground:#FFFFFC");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }
    /** Small things in a row that goes on to the next line when it runs out of width, as words do; {@code indent} from the left. */
    static JPanel wrapping(int indent,JComponent... items) {
        final int gap=6;
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,gap,gap)){
            @Override public Dimension getPreferredSize() {
                // As tall as its rows at the width it was given, and asking for no width of its own, so the column decides.
                int wide=getWidth()>0?getWidth():440;Insets in=getInsets();
                int most=wide-in.left-in.right-gap*2,x=0,row=0,high=in.top+gap;
                for(Component c:getComponents()) {
                    if(!c.isVisible())continue;Dimension d=c.getPreferredSize();
                    if(x>0&&x+d.width>most){high+=row+gap;x=0;row=0;}
                    x+=d.width+gap;row=Math.max(row,d.height);
                }
                return new Dimension(Math.min(wide,120),high+row+gap+in.bottom);
            }
            @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
            @Override public void setBounds(int x,int y,int width,int height) {
                boolean wider=width!=getWidth();super.setBounds(x,y,width,height);
                if(wider)SwingUtilities.invokeLater(()->{revalidate();repaint();});
            }
        };
        p.setOpaque(false);p.setBorder(BorderFactory.createEmptyBorder(-gap,indent-gap,0,0));p.setAlignmentX(Component.LEFT_ALIGNMENT);
        for(JComponent item:items)if(item!=null)p.add(item);
        return p;
    }

    /** A body that scrolls if it must, without a frame drawn round it. */
    static JScrollPane scrolling(JComponent inside) {
        JPanel fits=new Fitting();fits.add(inside);fits.setBorder(BorderFactory.createEmptyBorder(0,0,0,4));
        JScrollPane s=new JScrollPane(fits);s.setBorder(null);s.setOpaque(false);s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(20);s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);return s;
    }

    /** As wide as the window and no wider; as tall as it needs, scrolling beyond that. */
    private static final class Fitting extends JPanel implements Scrollable {
        Fitting(){super(new BorderLayout());setOpaque(false);}
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 20;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(20,r.height-40);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return getParent() instanceof JViewport v&&v.getHeight()>getPreferredSize().height;}
    }
    /** Rows in a list with room around the words. */
    static ListCellRenderer<Object> roomy() {
        DefaultListCellRenderer r=new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){super.getListCellRendererComponent(l,v,i,s,f);setBorder(BorderFactory.createEmptyBorder(0,12,0,12));return this;}
        };return r;
    }
    /** A question with one answer that does something. True if it was given. */
    static boolean confirm(Window owner,String title,String message,String yes,boolean dangerous) {
        boolean[] said={false};
        JDialog[] box={null};
        JButton go=dangerous?danger(yes,()->{said[0]=true;box[0].dispose();}):primary(yes,()->{said[0]=true;box[0].dispose();});
        Text words=note(message,360,INK,BODY);
        box[0]=sheet(owner,title,words,footer(go),true);
        box[0].getRootPane().setDefaultButton(go);show(box[0],440,400);return said[0];
    }
    /**
     * A question with one answer that does it and a quieter one beside it, as on the phone (primary last, one primary). 1 for
     * the first answer, 2 for the other, 0 if the box was closed.
     */
    static int confirmOr(Window owner,String title,String message,String yes,String other) {
        int[] said={0};JDialog[] box={null};
        JButton go=primary(yes,()->{said[0]=1;box[0].dispose();}),instead=button(other,()->{said[0]=2;box[0].dispose();});
        box[0]=sheet(owner,title,note(message,360,INK,BODY),footer(instead,go),true);
        box[0].getRootPane().setDefaultButton(go);show(box[0],460,420);return said[0];
    }
    /** A line of text, asked for. Null if they changed their mind. */
    static String ask(Window owner,String title,String label,String initial) {
        String[] said={null};JDialog[] box={null};
        JTextField field=new JTextField(initial==null?"":initial,28);
        Runnable done=()->{if(!field.getText().isBlank()){said[0]=field.getText().trim();box[0].dispose();}};
        JPanel body=column();add(body,body(label));gap(body,S);add(body,field);
        JButton go=primary(initial==null?"Create":"Rename",done);field.addActionListener(e->done.run());field.selectAll();
        box[0]=sheet(owner,title,body,footer(go),true);
        box[0].getRootPane().setDefaultButton(go);box[0].getRootPane().putClientProperty("focus",field);show(box[0],420,300);return said[0];
    }
    /** One of a few, from a dropdown. The index, or -1. */
    static int choose(Window owner,String title,String message,String[] options,int initial,String yes) {
        int[] said={-1};JDialog[] box={null};
        JComboBox<String> pick=DesktopUi.combo(options);pick.setSelectedIndex(Math.max(0,initial));
        JPanel body=column();Text words=note(message,360,INK,BODY);
        add(body,words);gap(body,12);add(body,pick);
        JButton go=primary(yes,()->{said[0]=pick.getSelectedIndex();box[0].dispose();});
        box[0]=sheet(owner,title,body,footer(go),true);
        box[0].getRootPane().setDefaultButton(go);show(box[0],420,460);return said[0];
    }
    /**
     * A role, chosen from the ones that may be given, each over what it lets them do: a drop-down of bare names said
     * nothing about what any of them meant. Null if none was taken.
     */
    static Sharing.Level chooseRole(Window owner,String title,String message,java.util.List<Sharing.Level> levels,Sharing.Level initial,String yes) {
        Sharing.Level[] said={null};JDialog[] box={null};
        JPanel body=column();add(body,note(message,360,INK,BODY));gap(body,12);
        ButtonGroup group=new ButtonGroup();java.util.List<JRadioButton> buttons=new java.util.ArrayList<>();
        for(Sharing.Level level:levels) {
            JRadioButton one=new JRadioButton(Say.t(level.words()),level==initial||initial==null&&buttons.isEmpty());one.setOpaque(false);
            one.setFont(BODY.deriveFont(Font.BOLD));one.setForeground(INK);one.setName(level.name());
            one.getAccessibleContext().setAccessibleName(Say.t(level.words())+". "+Say.t(level.does()));
            group.add(one);buttons.add(one);add(body,one);
            Text does=note(level.does(),330,QUIET,BODY.deriveFont(13f));does.setBorder(BorderFactory.createEmptyBorder(0,26,0,0));
            // A click on the words picks the role, as a click on its name does.
            does.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){one.setSelected(true);}});
            add(body,does);gap(body,8);
        }
        JButton go=primary(yes,()->{for(int i=0;i<buttons.size();i++)if(buttons.get(i).isSelected())said[0]=levels.get(i);box[0].dispose();});
        box[0]=sheet(owner,title,body,footer(go),true);
        box[0].getRootPane().setDefaultButton(go);show(box[0],440,560);return said[0];
    }
    /** A role as a line of a menu: its name, and under it what it lets them do. */
    static String roleLine(String role,String does) {
        return "<html><div style='width:250px'><b>"+Say.t(role)+"</b><br><font color='#"+String.format("%06x",QUIET.getRGB()&0xffffff)+"'>"+Say.t(does)+"</font></div></html>";
    }
    /** One item from a list. Null if none was taken. */
    static <T> T pick(Window owner,String title,String message,List<T> items,Function<T,String> label,String yes) {
        @SuppressWarnings("unchecked") T[] said=(T[])new Object[1];JDialog[] box={null};
        DefaultListModel<String> model=new DefaultListModel<>();for(T item:items)model.addElement(label.apply(item));
        JList<String> list=new JList<>(model);list.setSelectedIndex(0);list.setVisibleRowCount(Math.min(10,Math.max(4,items.size())));
        list.setFixedCellHeight(36);list.setBackground(CARD);list.setCellRenderer(roomy());
        JScrollPane scroll=new JScrollPane(list);scroll.setBorder(BorderFactory.createLineBorder(LINE));
        JPanel body=new JPanel(new BorderLayout(0,12));body.setOpaque(false);if(message!=null)body.add(quiet(message),BorderLayout.NORTH);body.add(scroll);
        Runnable take=()->{int i=list.getSelectedIndex();if(i>=0){said[0]=items.get(i);box[0].dispose();}};
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)take.run();}});
        JButton go=primary(yes,take);
        box[0]=sheet(owner,title,body,footer(go),true);
        box[0].getRootPane().setDefaultButton(go);show(box[0],460,560);return said[0];
    }
    /** Something to read, and one button to close it. */
    static void tell(Window owner,String title,JComponent body) {
        // Nothing to decide, so nothing to press: the cross, Escape, or a click beside it closes it.
        JDialog box=sheet(owner,title,body,null,true);show(box,420,720);
    }
}
