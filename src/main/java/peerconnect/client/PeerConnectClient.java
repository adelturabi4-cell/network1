package peerconnect.client;

import peerconnect.client.ClientView.Contact;
import peerconnect.client.ClientView.Message;
import peerconnect.client.ClientView.Transport;
import peerconnect.protocol.Protocol;

import javax.swing.SwingUtilities;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class PeerConnectClient {
    private static final int HISTORY_LIMIT = 100;

    private final ClientView view = new ClientView();
    private final ScheduledExecutorService io = Executors.newScheduledThreadPool(4);
    private final ExecutorService tcpWrites = Executors.newSingleThreadExecutor();
    private final Map<String, List<Message>> history = new LinkedHashMap<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private Map<String, Peer> peers = Map.of();
    private Connection connection;
    private String selected;
    private boolean loggingOut;

    private PeerConnectClient() {
        view.connect.addActionListener(event -> connect());
        view.password.addActionListener(event -> view.connect.doClick(0));
        view.logout.addActionListener(event -> logout());
        view.refresh.addActionListener(event -> write(Protocol.USERS));
        view.presence.addActionListener(event -> {
            String presence = (String) view.presence.getSelectedItem();
            write(Protocol.PRESENCE, presence.toUpperCase(Locale.ROOT));
        });
        view.send.addActionListener(event -> send());
        view.onSelection(contact -> select(contact == null ? null : contact.name()));
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ClientTheme.install();
            PeerConnectClient client = new PeerConnectClient();
            client.view.frame.setVisible(true);
        });
    }

    private void connect() {
        String host = view.host.getText().strip();
        String name = view.username.getText().strip();
        int port;
        try {
            port = Integer.parseInt(view.port.getText().strip());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            view.loginError("Enter a port from 1 to 65535.");
            return;
        }
        if (host.isBlank() || host.chars().anyMatch(Character::isWhitespace)) {
            view.loginError("Enter a server IP or hostname.");
            return;
        }
        char[] password = view.password.getPassword();
        if (name.isBlank() || password.length == 0) {
            Arrays.fill(password, '\0');
            view.loginError("Enter username and password.");
            return;
        }
        view.connecting(true);
        io.execute(() -> openConnection(host, port, name, password));
    }

    private void openConnection(String host, int port, String name, char[] password) {
        Socket tcp = new Socket();
        DatagramSocket udp = null;
        try {
            InetSocketAddress address = new InetSocketAddress(host, port);
            if (address.isUnresolved()) {
                throw new IOException("Server address was not found.");
            }
            tcp.connect(address, 4_000);
            tcp.setSoTimeout(6_000);
            udp = new DatagramSocket();
            DataInputStream in = new DataInputStream(tcp.getInputStream());
            DataOutputStream out = new DataOutputStream(tcp.getOutputStream());
            Protocol.write(out, Protocol.LOGIN, name, new String(password), Integer.toString(udp.getLocalPort()));
            String response = in.readUTF();
            if (Protocol.AUTH_FAIL.equals(response)) {
                throw new IOException(in.readUTF());
            }
            if (!Protocol.AUTH_OK.equals(response)) {
                throw new IOException("Unexpected login response.");
            }
            String account = in.readUTF();
            tcp.setSoTimeout(60_000);
            Connection session = new Connection(tcp, udp, in, out, account);
            SwingUtilities.invokeLater(() -> startSession(session, host + ":" + port));
        } catch (IOException ex) {
            close(tcp);
            if (udp != null) udp.close();
            SwingUtilities.invokeLater(() -> {
                String message;
                if (ex instanceof SocketTimeoutException) {
                    message = "Connection timed out.";
                } else if (ex instanceof ConnectException) {
                    message = "Could not reach the server.";
                } else {
                    message = ex.getMessage();
                }
                view.loginError(message);
                view.log("Connection failed: " + ex.getMessage());
            });
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void startSession(Connection session, String endpoint) {
        connection = session;
        history.clear();
        unread.clear();
        peers = Map.of();
        selected = null;
        view.presence.setSelectedIndex(0);
        view.sessionState(true, session.name, endpoint, session.udp.getLocalPort());
        view.log("Connected as " + session.name + " · UDP " + session.udp.getLocalPort());
        session.heartbeat = io.scheduleAtFixedRate(() -> {
            try {
                session.write(Protocol.PING);
            } catch (IOException ex) {
                close(session.tcp);
            }
        }, 20, 20, TimeUnit.SECONDS);
        io.execute(() -> readTcp(session));
        io.execute(() -> readUdp(session));
        updateContacts();
        view.showMessages(List.of(), true);
    }

    private void readTcp(Connection session) {
        String disconnected = "Disconnected from the server.";
        try {
            while (!session.tcp.isClosed()) {
                String command = session.in.readUTF();
                switch (command) {
                    case Protocol.DIRECTORY -> readDirectory(session);
                    case Protocol.CHAT_TCP, Protocol.CHAT -> {
                        String sender = session.in.readUTF();
                        String body = session.in.readUTF();
                        onSession(session, client -> client.receive(sender, body, Transport.TCP));
                    }
                    case Protocol.CHAT_OK, Protocol.CHAT_FAIL -> {
                        String detail = session.in.readUTF();
                        Message outgoing = session.tcpPending.poll();
                        if (outgoing != null) {
                            boolean delivered = Protocol.CHAT_OK.equals(command);
                            onSession(session, client -> {
                                client.updateStatus(outgoing, delivered ? "Delivered" : "Failed");
                                if (!delivered) view.log("TCP delivery failed: " + detail);
                            });
                        }
                    }
                    case Protocol.PONG -> session.in.readUTF();
                    case Protocol.ANNOUNCEMENT -> {
                        String announcement = session.in.readUTF();
                        onSession(session, client -> {
                            view.showAnnouncement(announcement);
                            view.log("Server announcement: " + announcement);
                        });
                    }
                    case Protocol.AUTH_OK -> {
                        if ("LOGGED_OUT".equals(session.in.readUTF())) {
                            return;
                        }
                    }
                    case Protocol.ERROR -> {
                        String error = session.in.readUTF();
                        onSession(session, client -> view.log("Server: " + error));
                    }
                    default -> throw new IOException("Unexpected server command: " + command);
                }
            }
        } catch (IOException ex) {
            disconnected = ex instanceof SocketTimeoutException ? "Server connection timed out."
                    : ex.getMessage() == null ? "Server connection closed." : "Server connection closed: " + ex.getMessage();
        } finally {
            session.close();
            String reason = disconnected;
            onSession(session, client -> client.endSession(reason));
        }
    }

    private void readDirectory(Connection session) throws IOException {
        int count = session.in.readInt();
        if (count < 0 || count > 10_000) {
            throw new IOException("Invalid server directory size.");
        }
        Map<String, Peer> directory = new HashMap<>();
        for (int i = 0; i < count; i++) {
            String name = session.in.readUTF();
            String presence = session.in.readUTF();
            String address = session.in.readUTF();
            int port = session.in.readInt();
            if (!name.equals(session.name) && !name.isBlank() && !address.isBlank() && port > 0 && port <= 65535) {
                directory.put(name, new Peer(name, presence, address, port));
            }
        }
        onSession(session, client -> {
            client.peers = Map.copyOf(directory);
            client.updateContacts();
            int others = directory.size();
            view.log("Directory updated · " + others + (others == 1 ? " other peer online" : " other peers online"));
        });
    }

    private void readUdp(Connection session) {
        byte[] buffer = new byte[65_507];
        while (!session.udp.isClosed()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                session.udp.receive(packet);
                handleUdp(session, packet);
            } catch (IOException ex) {
                if (!session.udp.isClosed()) {
                    onSession(session, client -> view.log("UDP receive failed: " + ex.getMessage()));
                }
            } catch (IllegalArgumentException ex) {
                onSession(session, client -> view.log("Ignored a malformed UDP packet."));
            }
        }
    }

    private void handleUdp(Connection session, DatagramPacket packet) throws IOException {
        String[] fields = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8)
                .split("\\t", -1);
        if (fields.length == 3 && fields[0].equals("ACK")) {
            Pending pending = session.udpPending.get(fields[1]);
            if (pending != null && pending.address.equals(packet.getSocketAddress())
                    && session.udpPending.remove(fields[1], pending)) {
                onSession(session, client -> client.updateStatus(pending.message, "Delivered · ACK received"));
            }
        } else if (fields.length == 6 && fields[0].equals("CHAT") && session.name.equals(decode(fields[3]))) {
            String sender = decode(fields[2]);
            String body = decode(fields[5]);
            if (sender.isBlank() || body.isBlank() || body.codePointCount(0, body.length()) > 1000) {
                return;
            }
            String key = sender + "\t" + fields[1];
            if (session.knownMessages.putIfAbsent(key, Boolean.TRUE) == null) {
                if (session.knownMessages.size() > 4096) {
                    session.knownMessages.remove(session.knownMessages.keySet().iterator().next());
                }
                onSession(session, client -> client.receive(sender, body, Transport.UDP));
            }
            byte[] ack = ("ACK\t" + fields[1] + "\t" + System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8);
            session.udp.send(new DatagramPacket(ack, ack.length, packet.getSocketAddress()));
        }
    }

    private void select(String name) {
        boolean changed = !java.util.Objects.equals(selected, name);
        selected = name;
        if (name != null) unread.remove(name);
        view.resetComposeFeedback();
        updateContacts();
        view.showMessages(history.getOrDefault(name, List.of()), changed);
    }

    private void updateContacts() {
        Map<String, Contact> contacts = new HashMap<>();
        peers.values().forEach(peer -> contacts.put(peer.name, new Contact(peer.name, presenceLabel(peer.presence),
                peer.address + ":" + peer.port, unread.getOrDefault(peer.name, 0))));
        history.keySet().forEach(name -> contacts.putIfAbsent(name, new Contact(name, "Offline", null,
                unread.getOrDefault(name, 0))));
        Contact current = contacts.get(selected);
        if (selected != null && current == null) {
            selected = null;
            view.showMessages(List.of(), true);
        }
        view.select(current);
        view.setDirectory(contacts.values().stream().sorted(Comparator
                .comparing((Contact contact) -> contact.endpoint() == null)
                .thenComparing(Contact::name, String.CASE_INSENSITIVE_ORDER)).toList());
    }

    private static String presenceLabel(String presence) {
        return switch (presence) {
            case "BUSY" -> "Busy";
            case "AWAY" -> "Away";
            default -> "Online";
        };
    }

    private void receive(String sender, String body, Transport transport) {
        if (!sender.equals(selected)) {
            unread.merge(sender, 1, Integer::sum);
        }
        view.showLastTransport(transport);
        addMessage(new Message(sender, body, transport, false));
    }

    private void addMessage(Message message) {
        List<Message> messages = history.computeIfAbsent(message.peer, name -> new ArrayList<>());
        messages.add(message);
        if (messages.size() > HISTORY_LIMIT) messages.remove(0);
        updateContacts();
        if (message.peer.equals(selected)) {
            view.showMessages(messages, false);
        }
    }

    private void updateStatus(Message message, String status) {
        message.status = status;
        if (message.peer.equals(selected)) {
            view.showMessages(history.get(selected), false);
        }
    }

    private void send() {
        Connection session = connection;
        if (session == null || selected == null || loggingOut) return;
        String body = view.composer.getText().strip();
        if (body.isEmpty() || body.codePointCount(0, body.length()) > 1000) {
            view.composeError(body.isEmpty() ? "Write a message first." : "Use up to 1,000 characters.");
            return;
        }
        Peer peer = peers.get(selected);
        if (peer == null) {
            view.composeError(selected + " is offline.");
            return;
        }
        Transport transport = (Transport) view.transport.getSelectedItem();
        Message message = new Message(peer.name, body, transport, true);
        view.composer.setText("");
        view.resetComposeFeedback();
        view.showLastTransport(transport);
        addMessage(message);
        if (transport == Transport.TCP) {
            tcpWrites.execute(() -> sendTcp(session, message));
        } else {
            io.execute(() -> sendUdp(session, peer, message));
        }
    }

    private void sendTcp(Connection session, Message message) {
        try {
            synchronized (session.out) {
                session.tcpPending.add(message);
                session.write(Protocol.CHAT_TCP, message.peer, message.body);
            }
        } catch (IOException ex) {
            session.tcpPending.remove(message);
            onSession(session, client -> {
                client.updateStatus(message, "Failed");
                view.log("TCP send failed: " + ex.getMessage());
            });
        }
    }

    private void sendUdp(Connection session, Peer peer, Message message) {
        String id = UUID.randomUUID().toString();
        String payload = String.join("\t", "CHAT", id, encode(session.name), encode(peer.name),
                Long.toString(System.currentTimeMillis()), encode(message.body));
        InetSocketAddress address = new InetSocketAddress(peer.address, peer.port);
        if (address.isUnresolved()) {
            onSession(session, client -> client.updateStatus(message, "Failed · invalid peer address"));
            return;
        }
        Pending pending = new Pending(message, payload.getBytes(StandardCharsets.UTF_8), address);
        session.udpPending.put(id, pending);
        sendUdpAttempt(session, id, pending, 0);
    }

    private void sendUdpAttempt(Connection session, String id, Pending pending, int attempt) {
        if (session.udpPending.get(id) != pending) return;
        if (attempt == 3) {
            if (session.udpPending.remove(id, pending)) {
                onSession(session, client -> {
                    client.updateStatus(pending.message, "Failed · timed out");
                    view.log("UDP delivery timed out after 3 attempts.");
                });
            }
            return;
        }
        try {
            session.udp.send(new DatagramPacket(pending.payload, pending.payload.length, pending.address));
            if (attempt > 0) {
                onSession(session, client -> view.log("UDP retry " + attempt + "/2 to " + pending.message.peer));
            }
            io.schedule(() -> sendUdpAttempt(session, id, pending, attempt + 1), 1, TimeUnit.SECONDS);
        } catch (IOException ex) {
            if (session.udpPending.remove(id, pending)) {
                onSession(session, client -> {
                    client.updateStatus(pending.message, "Failed");
                    view.log("UDP send failed: " + ex.getMessage());
                });
            }
        }
    }

    private void write(String... fields) {
        Connection session = connection;
        if (session == null || loggingOut) return;
        tcpWrites.execute(() -> {
            try {
                session.write(fields);
            } catch (IOException ex) {
                onSession(session, client -> view.log("TCP request failed: " + ex.getMessage()));
            }
        });
    }

    private void logout() {
        Connection session = connection;
        if (session == null || loggingOut) return;
        loggingOut = true;
        view.logout.setEnabled(false);
        view.send.setEnabled(false);
        tcpWrites.execute(() -> {
            try {
                session.write(Protocol.LOGOUT);
                io.schedule(() -> close(session.tcp), 3, TimeUnit.SECONDS);
            } catch (IOException ex) {
                close(session.tcp);
            }
        });
    }

    private void endSession(String reason) {
        view.log(loggingOut ? "Logged out." : reason);
        connection = null;
        loggingOut = false;
        peers = Map.of();
        selected = null;
        history.clear();
        unread.clear();
        view.select(null);
        view.sessionState(false, "", "", 0);
        updateContacts();
        view.showMessages(List.of(), true);
    }

    private void onSession(Connection session, Consumer<PeerConnectClient> action) {
        SwingUtilities.invokeLater(() -> {
            if (connection == session) {
                action.accept(this);
            }
        });
    }

    private static void close(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) { }
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private record Peer(String name, String presence, String address, int port) { }
    private record Pending(Message message, byte[] payload, InetSocketAddress address) { }

    private static final class Connection {
        final Socket tcp;
        final DatagramSocket udp;
        final DataInputStream in;
        final DataOutputStream out;
        final String name;
        final java.util.Queue<Message> tcpPending = new java.util.concurrent.ConcurrentLinkedQueue<>();
        final Map<String, Pending> udpPending = new ConcurrentHashMap<>();
        final Map<String, Boolean> knownMessages = new LinkedHashMap<>();
        ScheduledFuture<?> heartbeat;

        Connection(Socket tcp, DatagramSocket udp, DataInputStream in, DataOutputStream out, String name) {
            this.tcp = tcp;
            this.udp = udp;
            this.in = in;
            this.out = out;
            this.name = name;
        }

        void write(String... fields) throws IOException {
            synchronized (out) {
                Protocol.write(out, fields);
            }
        }

        void close() {
            heartbeat.cancel(false);
            PeerConnectClient.close(tcp);
            udp.close();
            udpPending.clear();
            tcpPending.clear();
        }
    }
}
