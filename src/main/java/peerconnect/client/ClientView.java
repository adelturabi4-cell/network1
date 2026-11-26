package peerconnect.client;

import peerconnect.ui.TopologyScene;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static peerconnect.client.ClientTheme.*;

final class ClientView {
    enum Transport {
        UDP("UDP P2P"), TCP("TCP via Server");

        private final String label;

        Transport(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    record Contact(String name, String presence, String endpoint, int unread) { }

    static final class Message {
        final String peer;
        final String body;
        final Transport transport;
        final boolean outgoing;
        final LocalTime time = LocalTime.now();
        String status;

        Message(String peer, String body, Transport transport, boolean outgoing) {
            this.peer = peer;
            this.body = body;
            this.transport = transport;
            this.outgoing = outgoing;
            status = outgoing ? "Sending…" : "Received";
        }
    }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter MESSAGE_TIME = DateTimeFormatter.ofPattern("HH:mm");

    final JFrame frame = new JFrame("PeerConnect");
    final JTextField host = new JTextField("127.0.0.1");
    final JTextField port = new JTextField("5050");
    final JTextField username = new JTextField();
    final JPasswordField password = new JPasswordField();
    final JComboBox<String> presence = new JComboBox<>(new String[]{"Online", "Busy", "Away"});
    final JComboBox<Transport> transport = new JComboBox<>(Transport.values());
    final JButton connect = button("Connect", true);
    final JButton logout = button("Log out", false);
    final JButton refresh = button("Refresh", false);
    final JButton send = button("Send", true);
    final JTextArea composer = new PromptArea("Write a message…");

    private final JTextField search = new PromptField("Search people");
    private final JTextArea diagnostics = new JTextArea();
    private final DefaultListModel<Contact> contactModel = new DefaultListModel<>();
    private final JList<Contact> contacts = new JList<>(contactModel);
    private final JLabel onlineCount = label("0 online", 12, Font.PLAIN, MUTED);
    private final JLabel contactHint = label("Connect to load the directory", 12, Font.PLAIN, MUTED);
    private final JLabel connectionState = label("●  Disconnected", 13, Font.BOLD, MUTED);
    private final JLabel tcpState = label("Disconnected", 12, Font.BOLD, MUTED);
    private final JLabel udpState = label("Not listening", 12, Font.BOLD, MUTED);
    private final JLabel peerEndpoint = label("—", 12, Font.BOLD, MUTED);
    private final JLabel lastTransport = label("—", 12, Font.BOLD, MUTED);
    private final JLabel loginFeedback = label(" ", 12, Font.PLAIN, MUTED);
    private final JLabel identity = label("", 20, Font.BOLD, TEXT);
    private final JLabel chatTitle = label("Conversation", 24, Font.BOLD, TEXT);
    private final JLabel chatSubtitle = label("Select someone to start a chat", 13, Font.PLAIN, MUTED);
    private final JLabel composeFeedback = label("Enter to send · Shift+Enter for a new line", 12, Font.PLAIN, MUTED);
    private final JLabel emptyTitle = label("No conversation selected", 23, Font.BOLD, TEXT);
    private final JLabel emptyCaption = label("Choose someone from the online directory.", 13, Font.PLAIN, MUTED);
    private final JLabel announcement = label("", 13, Font.BOLD, BRASS);
    private final JLabel routeLabel = label("Direct peer-to-peer", 12, Font.BOLD, MINT);
    private final JPanel session = new JPanel(new CardLayout()) {
        @Override public Dimension getPreferredSize() {
            for (var component : getComponents()) {
                if (component.isVisible()) return component.getPreferredSize();
            }
            return super.getPreferredSize();
        }
    };
    private final JPanel chatBody = panel(new CardLayout());
    private final Feed feed = new Feed();
    private final JScrollPane feedScroll = scroll(feed, PANEL);
    private final OrbitView orbit = new OrbitView();
    private final Supplier<Clipboard> clipboard;
    private List<Contact> directory = List.of();
    private boolean updatingContacts;
    private boolean connected;
    private Contact selected;
    private Consumer<Contact> selectionChanged = contact -> { };

    ClientView() {
        this(() -> Toolkit.getDefaultToolkit().getSystemClipboard());
    }

    ClientView(Supplier<Clipboard> clipboard) {
        this.clipboard = clipboard;
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(960, 670));
        frame.setSize(1250, 810);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 17));
        root.setBackground(BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(16, 22, 20, 22));
        root.add(header(), BorderLayout.NORTH);
        JPanel workspace = panel(new BorderLayout(14, 0));
        workspace.add(people(), BorderLayout.WEST);
        workspace.add(chat(), BorderLayout.CENTER);
        workspace.add(network(), BorderLayout.EAST);
        root.add(workspace, BorderLayout.CENTER);
        frame.setContentPane(root);
        sessionState(false, "", "", 0);
    }

    private JPanel header() {
        JPanel header = panel(new BorderLayout());
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE),
                BorderFactory.createEmptyBorder(0, 0, 14, 0)));
        JPanel brand = panel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        brand.add(new Mark(36));
        brand.add(label("PeerConnect", 25, Font.BOLD, TEXT));
        header.add(brand, BorderLayout.WEST);
        JPanel status = panel(new FlowLayout(FlowLayout.RIGHT, 0, 11));
        status.add(connectionState);
        header.add(status, BorderLayout.EAST);
        return header;
    }

    private JPanel people() {
        JPanel rail = surface(new BorderLayout(0, 12), PANEL, 20);
        rail.setPreferredSize(new Dimension(231, 0));
        rail.setBorder(BorderFactory.createEmptyBorder(17, 14, 14, 14));
        JPanel tools = vertical();
        tools.add(row(label("People", 22, Font.BOLD, TEXT), onlineCount));
        tools.add(Box.createVerticalStrut(12));
        field(search);
        search.getAccessibleContext().setAccessibleName("Search people");
        tools.add(search);
        tools.add(Box.createVerticalStrut(8));
        JPanel buttons = panel(new GridLayout(1, 2, 6, 0));
        JButton newChat = button("New chat", false);
        newChat.addActionListener(event -> {
            search.setText("");
            contacts.clearSelection();
            search.requestFocusInWindow();
        });
        newChat.setToolTipText("Choose a person for a new conversation");
        buttons.add(newChat);
        buttons.add(refresh);
        tools.add(buttons);
        rail.add(tools, BorderLayout.NORTH);

        contacts.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        contacts.setBackground(PANEL);
        contacts.setFixedCellHeight(51);
        contacts.setCellRenderer((list, contact, index, active, focused) -> contactRow(contact, active, focused));
        contacts.getAccessibleContext().setAccessibleName("Contacts");
        contacts.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !updatingContacts) {
                selectionChanged.accept(contacts.getSelectedValue());
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterContacts(); }
            @Override public void removeUpdate(DocumentEvent event) { filterContacts(); }
            @Override public void changedUpdate(DocumentEvent event) { filterContacts(); }
        });
        search.addActionListener(event -> {
            if (!contactModel.isEmpty()) {
                contacts.setSelectedIndex(0);
                contacts.requestFocusInWindow();
            }
        });
        JPanel contactArea = panel(new BorderLayout(0, 5));
        contactArea.add(contactHint, BorderLayout.NORTH);
        contactArea.add(scroll(contacts, PANEL), BorderLayout.CENTER);
        rail.add(contactArea, BorderLayout.CENTER);
        session.setOpaque(false);
        session.add(loginPanel(), "login");
        session.add(identityPanel(), "identity");
        rail.add(session, BorderLayout.SOUTH);
        return rail;
    }

    private JPanel loginPanel() {
        JPanel endpoint = panel(new BorderLayout(6, 0));
        port.setPreferredSize(new Dimension(50, 29));
        endpoint.add(host, BorderLayout.CENTER);
        endpoint.add(port, BorderLayout.EAST);
        loginField(host, "Server address");
        loginField(port, "TCP port");
        JPanel compact = vertical();
        compact.add(loginFeedback);
        compact.add(Box.createVerticalStrut(6));
        compact.add(connect);
        JPanel result = surface(new BorderLayout(0, 6), WELL, 15);
        result.setBorder(BorderFactory.createEmptyBorder(11, 10, 10, 10));
        result.add(label("Connect to a server", 14, Font.BOLD, TEXT), BorderLayout.NORTH);
        JPanel fields = vertical();
        fields.add(leadFields("Server address / port", host, endpoint));
        fields.add(Box.createVerticalStrut(7));
        fields.add(leadFields("Username", username, loginFieldWithPaste(username, "username")));
        fields.add(Box.createVerticalStrut(7));
        fields.add(leadFields("Password", password, loginFieldWithPaste(password, "password")));
        result.add(fields, BorderLayout.CENTER);
        result.add(compact, BorderLayout.SOUTH);
        return result;
    }

    private JPanel identityPanel() {
        JPanel panel = surface(new BorderLayout(0, 8), WELL, 15);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 11, 12, 11));
        JPanel account = vertical();
        account.add(label("Signed in as", 12, Font.PLAIN, MUTED));
        account.add(identity);
        panel.add(account, BorderLayout.NORTH);
        combo(presence);
        presence.getAccessibleContext().setAccessibleName("Your presence");
        panel.add(row(presence, logout), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel chat() {
        JPanel chat = surface(new BorderLayout(), PANEL, 20);
        JPanel heading = vertical();
        heading.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE),
                BorderFactory.createEmptyBorder(13, 19, 13, 19)));
        heading.add(chatTitle);
        heading.add(Box.createVerticalStrut(3));
        heading.add(chatSubtitle);
        announcement.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        announcement.setVisible(false);
        heading.add(announcement);
        chat.add(heading, BorderLayout.NORTH);

        JPanel empty = panel(new java.awt.GridBagLayout());
        JPanel emptyContent = vertical();
        Mark mark = new Mark(62);
        mark.setAlignmentX(.5f);
        emptyContent.add(mark);
        emptyContent.add(Box.createVerticalStrut(14));
        emptyTitle.setAlignmentX(.5f);
        emptyCaption.setAlignmentX(.5f);
        emptyContent.add(emptyTitle);
        emptyContent.add(Box.createVerticalStrut(5));
        emptyContent.add(emptyCaption);
        empty.add(emptyContent);
        feed.setLayout(new BoxLayout(feed, BoxLayout.Y_AXIS));
        feed.setBackground(PANEL);
        feed.setBorder(BorderFactory.createEmptyBorder(14, 15, 10, 15));
        feedScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        feedScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { resizeMessages(); }
        });
        chatBody.add(empty, "empty");
        chatBody.add(feedScroll, "feed");
        chat.add(chatBody, BorderLayout.CENTER);

        JPanel compose = vertical();
        compose.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, LINE),
                BorderFactory.createEmptyBorder(11, 14, 13, 14)));
        composer.setRows(3);
        composer.setLineWrap(true);
        composer.setWrapStyleWord(true);
        field(composer);
        composer.getAccessibleContext().setAccessibleName("Message");
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "send");
        composer.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK),
                DefaultEditorKit.insertBreakAction);
        composer.getActionMap().put("send", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (send.isEnabled()) {
                    send.doClick(0);
                } else {
                    composer.replaceSelection("\n");
                }
            }
        });
        AbstractAction copy = copyAction(composer);
        AbstractAction paste = pasteAction(composer, this::composeError, this::resetComposeFeedback);
        installClipboardMenu(composer, copy, paste);
        compose.add(scroll(composer, FIELD));
        compose.add(Box.createVerticalStrut(8));
        combo(transport);
        transport.getAccessibleContext().setAccessibleName("Chat transport");
        transport.addActionListener(event -> updateMap());
        Box actions = Box.createHorizontalBox();
        for (AbstractAction action : new AbstractAction[]{copy, paste}) {
            JButton menuButton = button("", false);
            menuButton.setAction(action);
            menuButton.setBorder(BorderFactory.createEmptyBorder(8, 7, 8, 7));
            menuButton.setToolTipText(menuButton.getText() + " message text");
            actions.add(menuButton);
            actions.add(Box.createHorizontalStrut(4));
        }
        send.setPreferredSize(new Dimension(59, 34));
        actions.add(send);
        JPanel sendRow = row(transport, actions);
        compose.add(sendRow);
        compose.add(Box.createVerticalStrut(6));
        compose.add(composeFeedback);
        chat.add(compose, BorderLayout.SOUTH);
        return chat;
    }

    private JPanel network() {
        JPanel rail = panel(new BorderLayout(0, 12));
        rail.setPreferredSize(new Dimension(316, 0));
        JPanel map = surface(new BorderLayout(0, 10), PANEL, 20);
        map.setBorder(BorderFactory.createEmptyBorder(13, 12, 12, 12));
        JButton reset = button("Reset", false);
        reset.setToolTipText("Reset the network map view");
        reset.addActionListener(event -> orbit.reset());
        map.add(row(label("Network map", 19, Font.BOLD, TEXT), reset), BorderLayout.NORTH);
        map.add(orbit, BorderLayout.CENTER);
        JPanel legend = vertical();
        legend.add(row(routeLabel, label("Drag to rotate", 12, Font.PLAIN, MUTED)));
        legend.add(Box.createVerticalStrut(3));
        JLabel caption = label("Two peers and one TCP server", 12, Font.PLAIN, MUTED);
        caption.setAlignmentX(0);
        legend.add(caption);
        map.add(legend, BorderLayout.SOUTH);

        JPanel details = vertical();
        details.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 1));
        details.add(detail("TCP", tcpState));
        details.add(detail("UDP", udpState));
        details.add(detail("Peer endpoint", peerEndpoint));
        details.add(detail("Last transport", lastTransport));
        JPanel upper = panel(new BorderLayout(0, 10));
        upper.add(map, BorderLayout.CENTER);
        upper.add(details, BorderLayout.SOUTH);
        rail.add(upper, BorderLayout.NORTH);

        JPanel activity = surface(new BorderLayout(0, 9), PANEL, 16);
        activity.setBorder(BorderFactory.createEmptyBorder(10, 11, 11, 11));
        JButton clear = button("Clear", false);
        clear.setToolTipText("Clear network activity");
        clear.addActionListener(event -> diagnostics.setText(""));
        activity.add(row(label("Activity", 17, Font.BOLD, TEXT), clear), BorderLayout.NORTH);
        field(diagnostics);
        diagnostics.setFont(mono(11));
        diagnostics.setBackground(WELL);
        diagnostics.setRows(4);
        diagnostics.setEditable(false);
        diagnostics.setLineWrap(true);
        diagnostics.setWrapStyleWord(true);
        diagnostics.getAccessibleContext().setAccessibleName("Network event log");
        activity.add(scroll(diagnostics, WELL), BorderLayout.CENTER);
        rail.add(activity, BorderLayout.CENTER);
        return rail;
    }

    void onSelection(Consumer<Contact> listener) {
        selectionChanged = listener;
    }

    void setDirectory(List<Contact> directory) {
        this.directory = directory;
        long online = directory.stream().filter(contact -> contact.endpoint != null).count();
        onlineCount.setText(online + " online");
        filterContacts();
    }

    private void filterContacts() {
        String name = selected == null ? null : selected.name;
        String query = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
        updatingContacts = true;
        contactModel.clear();
        directory.stream().filter(contact -> contact.name.toLowerCase(java.util.Locale.ROOT).contains(query))
                .forEach(contactModel::addElement);
        for (int i = 0; i < contactModel.size(); i++) {
            if (contactModel.get(i).name.equals(name)) {
                contacts.setSelectedIndex(i);
                break;
            }
        }
        if (contactModel.isEmpty()) {
            contactHint.setText(!connected ? "Connect to load the directory"
                    : query.isEmpty() ? "No other peers online" : "No matches");
        }
        contactHint.setVisible(contactModel.isEmpty());
        updatingContacts = false;
    }

    void select(Contact contact) {
        boolean changedContact = !java.util.Objects.equals(
                selected == null ? null : selected.name, contact == null ? null : contact.name);
        selected = contact;
        chatTitle.setText(contact == null ? "Conversation" : contact.name);
        chatSubtitle.setText(contact == null ? "Select someone to start a chat" : contact.presence);
        chatSubtitle.setForeground(contact == null ? MUTED : presenceColor(contact.presence));
        peerEndpoint.setText(contact == null || contact.endpoint == null ? "—" : contact.endpoint);
        peerEndpoint.setToolTipText(peerEndpoint.getText());
        send.setEnabled(connected && contact != null);
        if (changedContact) {
            resetComposeFeedback();
        }
        updateMap();
    }

    void showMessages(List<Message> messages, boolean changedContact) {
        var bar = feedScroll.getVerticalScrollBar();
        boolean follow = changedContact || bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 32;
        if (messages.isEmpty()) {
            emptyTitle.setText(selected == null ? "No conversation selected" : "No messages yet");
            emptyCaption.setText(selected == null ? "Choose someone from the online directory."
                    : "Write a message to start the conversation.");
        }
        cards(chatBody).show(chatBody, messages.isEmpty() ? "empty" : "feed");
        if (changedContact || messages.isEmpty()) {
            feed.removeAll();
        } else {
            while (feed.getComponentCount() > 0 && ((MessageRow) feed.getComponent(0)).message != messages.get(0)) {
                feed.remove(0);
            }
        }
        int displayed = feed.getComponentCount();
        for (int index = 0; index < messages.size(); index++) {
            if (index < displayed) {
                ((MessageRow) feed.getComponent(index)).refreshStatus();
            } else {
                feed.add(new MessageRow(messages.get(index)));
            }
        }
        resizeMessages();
        if (follow) {
            SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
        }
    }

    private void resizeMessages() {
        int width = feedScroll.getViewport().getWidth() - 32;
        for (var component : feed.getComponents()) {
            if (component instanceof MessageRow row) {
                row.sizeFor(width);
            }
        }
        feed.revalidate();
        feed.repaint();
    }

    void connecting(boolean busy) {
        connect.setEnabled(!busy);
        connect.setText(busy ? "Connecting…" : "Connect");
        host.setEnabled(!busy);
        port.setEnabled(!busy);
        username.setEnabled(!busy);
        password.setEnabled(!busy);
        connectionState.setText(busy ? "●  Connecting" : "●  Disconnected");
        connectionState.setForeground(busy ? BRASS : MUTED);
        showLoginFeedback(busy ? "Connecting…" : " ", busy ? BRASS : MUTED);
    }

    void loginError(String text) {
        connecting(false);
        showLoginFeedback(text, ERROR);
    }

    private void showLoginFeedback(String text, Color color) {
        loginFeedback.setText(text);
        loginFeedback.setToolTipText(text.isBlank() ? null : text);
        loginFeedback.setForeground(color);
    }

    void sessionState(boolean online, String account, String endpoint, int udpPort) {
        connected = online;
        connecting(false);
        connectionState.setText(online ? "●  Connected  /  " + endpoint : "●  Disconnected");
        connectionState.setForeground(online ? MINT : MUTED);
        identity.setText(account);
        logout.setEnabled(online);
        refresh.setEnabled(online);
        tcpState.setText(online ? "Connected" : "Disconnected");
        tcpState.setForeground(online ? MINT : MUTED);
        udpState.setText(online ? "Listening on " + udpPort : "Not listening");
        udpState.setForeground(online ? MINT : MUTED);
        password.setText("");
        if (!online) {
            composer.setText("");
            announcement.setVisible(false);
            lastTransport.setText("—");
        }
        cards(session).show(session, online ? "identity" : "login");
        select(selected);
        resetComposeFeedback();
        filterContacts();
    }

    void showAnnouncement(String text) {
        announcement.setText("Server announcement  •  " + text);
        announcement.setToolTipText(text);
        announcement.setVisible(true);
    }

    void showLastTransport(Transport mode) {
        lastTransport.setText(mode.toString());
        lastTransport.setForeground(mode == Transport.UDP ? MINT : BRASS);
    }

    void composeError(String text) {
        showComposeFeedback(text, ERROR);
    }

    void resetComposeFeedback() {
        String hint = !connected ? "Connect to send your draft."
                : selected == null ? "Choose a contact to send your draft."
                : "Enter to send · Shift+Enter for a new line";
        showComposeFeedback(hint, MUTED);
    }

    private void showComposeFeedback(String text, Color color) {
        composeFeedback.setText(text);
        composeFeedback.setForeground(color);
    }

    void log(String text) {
        diagnostics.append(LocalTime.now().format(CLOCK) + "  " + text + "\n");
        diagnostics.setCaretPosition(diagnostics.getDocument().getLength());
    }

    private void updateMap() {
        boolean direct = transport.getSelectedItem() == Transport.UDP;
        routeLabel.setText(direct ? "UDP  /  Direct" : "TCP  /  Via server");
        routeLabel.setForeground(direct ? MINT : BRASS);
        orbit.preview(direct ? TopologyScene.Route.DIRECT : TopologyScene.Route.RELAY, connected,
                selected != null && selected.endpoint != null);
    }

    private static JPanel contactRow(Contact contact, boolean active, boolean focused) {
        JPanel line = new JPanel(new BorderLayout(7, 0));
        line.setBackground(active ? new Color(0x29453e) : PANEL);
        line.setBorder(focused ? BorderFactory.createLineBorder(MINT)
                : BorderFactory.createEmptyBorder(3, 5, 3, 5));
        JLabel initial = label(firstLetter(contact.name), 15, Font.BOLD, MINT);
        initial.setHorizontalAlignment(SwingConstants.CENTER);
        initial.setPreferredSize(new Dimension(32, 0));
        JPanel avatar = surface(new BorderLayout(), FIELD, 12);
        avatar.add(initial);
        line.add(avatar, BorderLayout.WEST);
        JPanel name = vertical();
        name.add(label(contact.name, 14, Font.BOLD, TEXT));
        name.add(label("●  " + contact.presence, 11, Font.PLAIN, presenceColor(contact.presence)));
        line.add(name, BorderLayout.CENTER);
        if (contact.unread > 0) {
            line.add(label(Integer.toString(contact.unread), 12, Font.BOLD, MINT), BorderLayout.EAST);
        }
        return line;
    }

    private static String firstLetter(String name) {
        return name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    private static Color presenceColor(String state) {
        return switch (state) {
            case "Online" -> MINT;
            case "Busy" -> ERROR;
            case "Away" -> BRASS;
            default -> MUTED;
        };
    }

    private static JPanel vertical() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        return panel;
    }

    private static JPanel row(JComponent left, JComponent right) {
        JPanel row = panel(new BorderLayout(6, 0));
        row.add(left, BorderLayout.WEST);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static JPanel detail(String name, JLabel value) {
        JPanel row = row(label(name, 12, Font.PLAIN, MUTED), value);
        row.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        return row;
    }

    private AbstractAction loginField(JTextField input, String name) {
        field(input);
        input.getAccessibleContext().setAccessibleName(name);
        AbstractAction paste = pasteAction(input, text -> showLoginFeedback(text, ERROR),
                () -> showLoginFeedback(" ", MUTED));
        input.addPropertyChangeListener("enabled", event -> paste.setEnabled(input.isEnabled()));
        installClipboardMenu(input, paste);
        return paste;
    }

    private AbstractAction pasteAction(JTextComponent input, Consumer<String> error, Runnable pasted) {
        AbstractAction paste = new AbstractAction("Paste") {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (!input.isEnabled() || !input.isEditable()) {
                    return;
                }
                try {
                    String text = (String) clipboard.get().getData(DataFlavor.stringFlavor);
                    if (text == null || text.isEmpty()) {
                        error.accept("Clipboard has no text.");
                        return;
                    }
                    input.replaceSelection(text);
                    pasted.run();
                } catch (UnsupportedFlavorException ex) {
                    error.accept("Clipboard has no text.");
                } catch (IllegalStateException ex) {
                    error.accept("Clipboard busy. Try again.");
                } catch (IOException | SecurityException ex) {
                    error.accept("Could not access the clipboard.");
                } finally {
                    input.requestFocusInWindow();
                }
            }
        };
        input.getActionMap().put(DefaultEditorKit.pasteAction, paste);
        return paste;
    }

    private AbstractAction copyAction(JTextComponent input) {
        AbstractAction copy = new AbstractAction("Copy") {
            @Override
            public void actionPerformed(ActionEvent event) {
                String selectedText = input.getSelectedText();
                String text = selectedText == null ? input.getText() : selectedText;
                if (text.isEmpty()) {
                    composeError("No message text to copy.");
                    return;
                }
                try {
                    clipboard.get().setContents(new StringSelection(text), null);
                    showComposeFeedback("Copied to clipboard.", MINT);
                } catch (IllegalStateException ex) {
                    composeError("Clipboard busy. Try again.");
                } catch (SecurityException ex) {
                    composeError("Could not access the clipboard.");
                }
            }
        };
        input.getActionMap().put(DefaultEditorKit.copyAction, copy);
        return copy;
    }

    private static void installClipboardMenu(JTextComponent input, AbstractAction... actions) {
        JPopupMenu clipboardMenu = new JPopupMenu();
        clipboardMenu.setBorder(BorderFactory.createLineBorder(LINE));
        for (AbstractAction action : actions) {
            JMenuItem item = new JMenuItem(action);
            item.setForeground(TEXT);
            item.setBackground(FIELD);
            clipboardMenu.add(item);
        }
        input.setComponentPopupMenu(clipboardMenu);
    }

    private JPanel loginFieldWithPaste(JTextField input, String name) {
        JButton paste = button("Paste", false);
        paste.setAction(loginField(input, name));
        paste.getAccessibleContext().setAccessibleName("Paste " + name);
        paste.setToolTipText("Paste " + name + " from the clipboard");
        JPanel row = panel(new BorderLayout(5, 0));
        row.add(input, BorderLayout.CENTER);
        row.add(paste, BorderLayout.EAST);
        return row;
    }

    private static JPanel leadFields(String title, JTextField input, JComponent contents) {
        JPanel wrapper = panel(new BorderLayout(0, 3));
        JLabel label = label(title, 11, Font.PLAIN, MUTED);
        label.setLabelFor(input);
        wrapper.add(label, BorderLayout.NORTH);
        wrapper.add(contents, BorderLayout.CENTER);
        return wrapper;
    }

    private static CardLayout cards(JPanel panel) {
        return (CardLayout) panel.getLayout();
    }

    private static void paintPrompt(JComponent component, Graphics graphics, String text) {
        Graphics2D g = smooth(graphics);
        g.setFont(component.getFont());
        g.setColor(MUTED);
        g.drawString(text, component.getInsets().left, component.getInsets().top + g.getFontMetrics().getAscent());
        g.dispose();
    }

    private static final class PromptArea extends JTextArea {
        private final String prompt;

        PromptArea(String prompt) {
            this.prompt = prompt;
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (getText().isEmpty()) paintPrompt(this, graphics, prompt);
        }
    }

    private static final class PromptField extends JTextField {
        private final String prompt;

        PromptField(String prompt) {
            this.prompt = prompt;
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (getText().isEmpty()) paintPrompt(this, graphics, prompt);
        }
    }

    private static final class Mark extends JComponent {
        Mark(int size) {
            Dimension dimension = new Dimension(size, size);
            setMinimumSize(dimension);
            setPreferredSize(dimension);
            setMaximumSize(dimension);
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = smooth(graphics);
            double scale = Math.min(getWidth(), getHeight()) / 36.0;
            g.scale(scale, scale);
            g.setColor(new Color(0x24423c));
            g.fillRoundRect(0, 0, 35, 35, 10, 10);
            g.setColor(MINT);
            g.setStroke(new BasicStroke(1.45f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(11, 20, 17, 12);
            g.drawLine(19, 12, 26, 16);
            g.drawLine(25, 19, 18, 25);
            g.drawLine(16, 25, 11, 22);
            g.fillOval(8, 18, 6, 6);
            g.fillOval(15, 8, 6, 6);
            g.fillOval(23, 14, 6, 6);
            g.fillOval(15, 23, 6, 6);
            g.dispose();
        }
    }

    private static final class Feed extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle rect, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle rect, int orientation, int direction) {
            return Math.max(18, rect.height - 18);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private final class MessageRow extends JPanel {
        private static final int GAP = 9;
        private final Message message;
        private final JPanel bubble;
        private final JTextArea body;
        private final JLabel status;

        MessageRow(Message message) {
            super(new BorderLayout());
            this.message = message;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(0, 0, GAP, 0));
            bubble = surface(new BorderLayout(0, 5), message.outgoing ? new Color(0x25443b) : FIELD, 15);
            bubble.setBorder(BorderFactory.createEmptyBorder(9, 11, 8, 11));
            JLabel author = label(message.outgoing ? "You to " + message.peer : message.peer, 12, Font.BOLD, TEXT);
            JLabel badge = label(message.transport.name(), 11, Font.BOLD, message.transport == Transport.UDP ? MINT : BRASS);
            bubble.add(row(author, badge), BorderLayout.NORTH);
            body = new JTextArea(message.body);
            body.setEditable(false);
            body.setOpaque(false);
            body.setForeground(TEXT);
            body.setFont(font(14, Font.PLAIN));
            body.setLineWrap(true);
            body.setWrapStyleWord(true);
            body.setBorder(null);
            installClipboardMenu(body, copyAction(body));
            bubble.add(body, BorderLayout.CENTER);
            status = label(message.status, 11, Font.PLAIN, MUTED);
            refreshStatus();
            bubble.add(row(status,
                    label(message.time.format(MESSAGE_TIME), 11, Font.PLAIN, MUTED)), BorderLayout.SOUTH);
            add(bubble, message.outgoing ? BorderLayout.EAST : BorderLayout.WEST);
        }

        void refreshStatus() {
            status.setText(message.status);
            status.setForeground(message.status.startsWith("Failed") ? ClientTheme.ERROR : MUTED);
        }

        void sizeFor(int width) {
            int textWidth = body.getFontMetrics(body.getFont()).stringWidth(body.getText());
            int max = Math.max(174, (int) (width * .82));
            int bubbleWidth = Math.min(max, Math.max(Math.max(160, textWidth + 26),
                    Math.max(bubble.getComponent(0).getPreferredSize().width,
                            bubble.getComponent(2).getPreferredSize().width) + 23));
            body.setSize(bubbleWidth - 22, Short.MAX_VALUE);
            int bubbleHeight = body.getPreferredSize().height + 57;
            bubble.setPreferredSize(new Dimension(bubbleWidth, bubbleHeight));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, bubbleHeight + GAP));
        }
    }

    private static final class OrbitView extends JPanel {
        private final TopologyScene scene = new TopologyScene();
        private TopologyScene.Route route = TopologyScene.Route.NONE;
        private BufferedImage image;
        private Point drag;
        private boolean online;
        private boolean peer;

        OrbitView() {
            setPreferredSize(new Dimension(284, 194));
            setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            setFocusable(true);
            getAccessibleContext().setAccessibleName("Network topology");
            setToolTipText("Drag or use the arrow keys to rotate. Home resets the view.");
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent event) {
                    requestFocusInWindow();
                    drag = event.getPoint();
                }
                @Override public void mouseDragged(MouseEvent event) {
                    if (drag != null) {
                        move((event.getX() - drag.x) * .014, (drag.y - event.getY()) * .012);
                        drag = event.getPoint();
                    }
                }
                @Override public void mouseReleased(MouseEvent event) { drag = null; }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            bind(KeyEvent.VK_LEFT, () -> move(-.13, 0));
            bind(KeyEvent.VK_RIGHT, () -> move(.13, 0));
            bind(KeyEvent.VK_UP, () -> move(0, .09));
            bind(KeyEvent.VK_DOWN, () -> move(0, -.09));
            bind(KeyEvent.VK_HOME, this::reset);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent event) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent event) { repaint(); }
            });
        }

        private void bind(int key, Runnable action) {
            String id = Integer.toString(key);
            getInputMap().put(KeyStroke.getKeyStroke(key, 0), id);
            getActionMap().put(id, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent event) { action.run(); }
            });
        }

        void preview(TopologyScene.Route route, boolean online, boolean peer) {
            if (this.route != route || this.online != online || this.peer != peer) {
                this.route = route;
                this.online = online;
                this.peer = peer;
                invalidateImage();
            }
        }

        void reset() {
            scene.reset();
            invalidateImage();
        }

        private void move(double x, double y) {
            scene.orbit(x, y);
            invalidateImage();
        }

        private void invalidateImage() {
            image = null;
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            if (getWidth() < 1 || getHeight() < 1) return;
            int width = getWidth() * 2;
            int height = getHeight() * 2;
            if (image == null || image.getWidth() != width || image.getHeight() != height) {
                image = scene.render(width, height, route, online, online, peer);
            }
            Graphics2D g = smooth(graphics);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, getWidth(), getHeight(), null);
            g.setColor(isFocusOwner() ? BRASS : LINE);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            g.dispose();
        }
    }
}
