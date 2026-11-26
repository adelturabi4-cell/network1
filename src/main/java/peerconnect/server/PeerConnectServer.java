package peerconnect.server;

import peerconnect.protocol.Protocol;
import peerconnect.security.PasswordHasher;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.function.Consumer;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class PeerConnectServer implements AutoCloseable {
    private final ServerSocket serverSocket;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Consumer<String> log;
    private final Map<String, String> accounts;
    private final Map<String, ClientSession> sessions = new ConcurrentHashMap<>();
    private final ExecutorService clientWorkers = Executors.newCachedThreadPool();
    private final ScheduledExecutorService maintenance = Executors.newSingleThreadScheduledExecutor();
    private volatile boolean running = true;

    private PeerConnectServer(ServerSocket serverSocket, Map<String, String> accounts, Consumer<String> log) {
        this.serverSocket = serverSocket;
        this.log = log;
        this.accounts = Map.copyOf(accounts);
        maintenance.scheduleAtFixedRate(this::removeStaleSessions, 30, 30, TimeUnit.SECONDS);
    }

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5050;
        Path accountFile = Path.of(args.length > 1 ? args[1] : "config/accounts.properties");
        PeerConnectServer server = bind("0.0.0.0", port, accountFile, System.out::println);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        try (server) {
            server.serve();
        }
    }

    private static Map<String, String> loadAccounts(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Account file not found: " + path.toAbsolutePath());
        }
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        }
        Map<String, String> result = new ConcurrentHashMap<>();
        for (String username : properties.stringPropertyNames()) {
            String encodedHash = properties.getProperty(username).trim();
            if (!username.isBlank() && encodedHash.contains(":")) {
                result.put(username, encodedHash);
            }
        }
        if (result.isEmpty()) {
            throw new IOException("No valid username=saltHex:hashHex accounts in " + path.toAbsolutePath());
        }
        return result;
    }

    public static PeerConnectServer bind(String address, int port, Path accountFile,
                                         Consumer<String> log) throws IOException {
        Map<String, String> accounts = loadAccounts(accountFile);
        ServerSocket listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress(address, port));
            return new PeerConnectServer(listener, accounts, log);
        } catch (IOException | RuntimeException ex) {
            listener.close();
            throw ex;
        }
    }

    public void serve() throws IOException {
        log.accept("Listening on " + serverSocket.getLocalSocketAddress());
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                synchronized (this) {
                    if (running) {
                        sockets.add(socket);
                        clientWorkers.execute(() -> handleClient(socket));
                    } else {
                        closeSocket(socket);
                    }
                }
            } catch (SocketException ex) {
                if (running) {
                    throw ex;
                }
            }
        }
    }

    public record OnlineUser(String username, String ip, int udpPort, String presence, Instant lastSeen) { }

    public List<OnlineUser> onlineUsers() {
        return sessions.values().stream()
                .map(session -> new OnlineUser(session.username, session.socket.getInetAddress().getHostAddress(),
                        session.udpPort, session.presence.name(), session.lastSeen))
                .sorted(Comparator.comparing(OnlineUser::username))
                .toList();
    }

    public void announce(String message) {
        int sent = 0;
        for (ClientSession session : sessions.values()) {
            try {
                session.send(Protocol.ANNOUNCEMENT, message);
                sent++;
            } catch (IOException ex) {
                closeSocket(session.socket);
            }
        }
        log.accept("Announcement sent to " + sent + " client(s)");
    }

    private void handleClient(Socket socket) {
        ClientSession session = null;
        try {
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            String[] auth = Protocol.read(in, 4);
            if (!Protocol.LOGIN.equals(auth[0]) && !Protocol.AUTH.equals(auth[0])) {
                Protocol.write(out, Protocol.AUTH_FAIL, "Authentication required");
                return;
            }

            String username = auth[1];
            String password = auth[2];
            int udpPort = Integer.parseInt(auth[3]);
            if (udpPort < 1 || udpPort > 65535) {
                Protocol.write(out, Protocol.AUTH_FAIL, "Invalid UDP port");
                return;
            }
            String storedHash = accounts.get(username);
            if (storedHash == null || !PasswordHasher.verify(password.toCharArray(), storedHash)) {
                Protocol.write(out, Protocol.AUTH_FAIL, "Invalid username or password");
                return;
            }
            session = new ClientSession(username, socket, out, udpPort);
            synchronized (this) {
                if (!running) {
                    return;
                }
                if (sessions.containsKey(username)) {
                    Protocol.write(out, Protocol.AUTH_FAIL, "This account is already online");
                    return;
                }
                session.send(Protocol.AUTH_OK, username);
                sessions.put(username, session);
            }
            log.accept(username + " logged in");
            broadcastDirectory();

            while (true) {
                String command = in.readUTF();
                session.lastSeen = Instant.now();
                switch (command) {
                    case Protocol.PRESENCE -> updatePresence(session, in.readUTF());
                    case Protocol.USERS -> broadcastDirectory(session);
                    case Protocol.PING -> session.send(Protocol.PONG, Long.toString(System.currentTimeMillis()));
                    case Protocol.LOGOUT -> {
                        session.send(Protocol.AUTH_OK, "LOGGED_OUT");
                        return;
                    }
                    case Protocol.CHAT_TCP, Protocol.CHAT -> relayChat(session, in.readUTF(), in.readUTF());
                    default -> session.send(Protocol.ERROR, "Unknown command: " + command);
                }
            }
        } catch (IOException | GeneralSecurityException | IllegalArgumentException ex) {
            if (running) {
                log.accept("Client connection ended");
            }
        } finally {
            if (session != null && sessions.remove(session.username, session) && running) {
                log.accept(session.username + " disconnected");
                broadcastDirectory();
            }
            sockets.remove(socket);
            closeSocket(socket);
        }
    }

    private void updatePresence(ClientSession session, String value) throws IOException {
        Presence presence;
        try {
            presence = Presence.valueOf(value);
        } catch (IllegalArgumentException ex) {
            session.send(Protocol.ERROR, "Presence must be ONLINE, BUSY, or AWAY");
            return;
        }
        session.presence = presence;
        log.accept(session.username + " is " + presence);
        broadcastDirectory();
    }

    private void relayChat(ClientSession sender, String recipient, String message) throws IOException {
        if (message == null || message.isBlank()) {
            sender.send(Protocol.CHAT_FAIL, "Message cannot be empty");
            return;
        }
        if (message.codePointCount(0, message.length()) > 1000) {
            sender.send(Protocol.CHAT_FAIL, "Message exceeds 1,000 characters");
            return;
        }
        ClientSession destination = sessions.get(recipient);
        if (destination == null) {
            sender.send(Protocol.CHAT_FAIL, recipient + " is not online");
        } else {
            try {
                destination.send(Protocol.CHAT_TCP, sender.username, message);
            } catch (IOException ex) {
                closeSocket(destination.socket);
                sender.send(Protocol.CHAT_FAIL, recipient + " is not reachable");
                return;
            }
            sender.send(Protocol.CHAT_OK, recipient);
            log.accept("TCP chat relayed: " + sender.username + " -> " + recipient);
        }
    }

    private void broadcastDirectory(ClientSession recipient) throws IOException {
        synchronized (recipient.out) {
            List<ClientSession> directory = List.copyOf(sessions.values());
            recipient.out.writeUTF(Protocol.DIRECTORY);
            recipient.out.writeInt(directory.size());
            for (ClientSession entry : directory) {
                recipient.out.writeUTF(entry.username);
                recipient.out.writeUTF(entry.presence.name());
                recipient.out.writeUTF(entry.socket.getInetAddress().getHostAddress());
                recipient.out.writeInt(entry.udpPort);
            }
            recipient.out.flush();
        }
    }

    private void removeStaleSessions() {
        if (!running) {
            return;
        }
        Instant cutoff = Instant.now().minusSeconds(90);
        for (ClientSession session : sessions.values()) {
            if (session.lastSeen.isBefore(cutoff)) {
                log.accept("Removing stale session: " + session.username);
                closeSocket(session.socket);
            }
        }
    }

    private void broadcastDirectory() {
        List<ClientSession> snapshot = new ArrayList<>(sessions.values());
        for (ClientSession client : snapshot) {
            try {
                synchronized (client.out) {
                    client.out.writeUTF(Protocol.DIRECTORY);
                    client.out.writeInt(snapshot.size());
                    for (ClientSession entry : snapshot) {
                        client.out.writeUTF(entry.username);
                        client.out.writeUTF(entry.presence.name());
                        client.out.writeUTF(entry.socket.getInetAddress().getHostAddress());
                        client.out.writeInt(entry.udpPort);
                    }
                    client.out.flush();
                }
            } catch (IOException ex) {
                try {
                    client.socket.close();
                } catch (IOException closeError) {
                    ex.addSuppressed(closeError);
                }
            }
        }
    }

    @Override
    public synchronized void close() {
        if (!running) {
            return;
        }
        running = false;
        try {
            serverSocket.close();
        } catch (IOException ex) {
            log.accept("Error closing listening socket");
        }
        sockets.forEach(this::closeSocket);
        sessions.clear();
        maintenance.shutdownNow();
        clientWorkers.shutdownNow();
    }

    private void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ex) {
            log.accept("Error closing client socket");
        }
    }

    private enum Presence {
        ONLINE, BUSY, AWAY
    }

    private static final class ClientSession {
        private final String username;
        private final Socket socket;
        private final DataOutputStream out;
        private final int udpPort;
        private volatile Instant lastSeen = Instant.now();
        private volatile Presence presence = Presence.ONLINE;

        private ClientSession(String username, Socket socket, DataOutputStream out, int udpPort) {
            this.username = username;
            this.socket = socket;
            this.out = out;
            this.udpPort = udpPort;
        }

        private void send(String... fields) throws IOException {
            synchronized (out) {
                Protocol.write(out, fields);
            }
        }
    }
}
