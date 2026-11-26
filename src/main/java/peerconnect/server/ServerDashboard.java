package peerconnect.server;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Tooltip;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;
import peerconnect.ui.TopologyScene;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

public final class ServerDashboard extends Application {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final TextField address = new TextField("127.0.0.1");
    private final TextField port = new TextField("5050");
    private final Button startButton = new Button("Start");
    private final Button stopButton = new Button("Stop");
    private final Label status = new Label("●  Stopped");
    private final Label count = new Label("0 connected");
    private final TableView<PeerConnectServer.OnlineUser> users = new TableView<>();
    private final TextArea log = new TextArea();
    private final TextField announcement = new TextField();
    private final Button broadcast = new Button("Broadcast");
    private final OrbitCanvas orbit = new OrbitCanvas();
    private final Label mapState = new Label("Server stopped");
    private final ExecutorService lifecycle = Executors.newSingleThreadExecutor();
    private final ExecutorService network = Executors.newCachedThreadPool();
    private volatile PeerConnectServer server;
    private List<PeerConnectServer.OnlineUser> lastDirectory = List.of();
    private Timeline refresh;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        address.setPrefColumnCount(13);
        port.setPrefColumnCount(6);
        addColumn("Username", PeerConnectServer.OnlineUser::username);
        addColumn("IP address", PeerConnectServer.OnlineUser::ip);
        addColumn("UDP port", user -> Integer.toString(user.udpPort()));
        addColumn("Presence", PeerConnectServer.OnlineUser::presence).setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String presence, boolean empty) {
                super.updateItem(presence, empty);
                getStyleClass().removeAll("presence-online", "presence-busy", "presence-away");
                setText(empty || presence == null ? null : "●  " + switch (presence) {
                    case "BUSY" -> "Busy";
                    case "AWAY" -> "Away";
                    default -> "Online";
                });
                if (!empty && presence != null) {
                    getStyleClass().add("presence-" + presence.toLowerCase(java.util.Locale.ROOT));
                }
            }
        });
        addColumn("Last seen", user -> CLOCK.withZone(ZoneId.systemDefault()).format(user.lastSeen()));
        users.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        users.setPlaceholder(heading("No users connected", "muted"));
        users.setMinHeight(130);
        log.setEditable(false);
        log.setWrapText(true);
        log.getStyleClass().add("event-log");
        log.setAccessibleText("Server event log");
        announcement.setPromptText("Message for all connected users");
        startButton.setOnAction(event -> startServer());
        stopButton.setOnAction(event -> stopServer());
        broadcast.setOnAction(event -> broadcast());
        announcement.setOnAction(event -> broadcast());
        setControls(false, false);
        startButton.getStyleClass().add("primary");
        broadcast.getStyleClass().add("primary");
        status.getStyleClass().add("server-status");
        count.getStyleClass().add("count");

        HBox masthead = spread(brand(), status);
        masthead.getStyleClass().add("masthead");
        HBox controls = new HBox(9, startButton, stopButton);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox connection = new HBox(12, field("Bind address", address), field("TCP port", port), controls);
        connection.setAlignment(Pos.BOTTOM_LEFT);
        VBox listener = card(heading("Listener", "section-title"), connection);

        VBox directory = card(spread(heading("Connected users", "section-title"), count), users);
        VBox.setVgrow(users, Priority.ALWAYS);
        HBox announcements = new HBox(8, announcement, broadcast);
        HBox.setHgrow(announcement, Priority.ALWAYS);
        VBox broadcastPanel = card(heading("System announcement", "section-title"), announcements);
        VBox work = new VBox(13, listener, directory, broadcastPanel);
        VBox.setVgrow(directory, Priority.ALWAYS);
        HBox.setHgrow(work, Priority.ALWAYS);

        Button reset = new Button("Reset");
        reset.setOnAction(event -> orbit.reset());
        reset.setTooltip(new Tooltip("Reset the network map view"));
        mapState.getStyleClass().add("muted");
        VBox map = card(spread(heading("Network map", "section-title"), reset), orbit,
                spread(mapState, heading("Drag to rotate", "muted")));
        Button clear = new Button("Clear");
        clear.setOnAction(event -> log.clear());
        clear.setTooltip(new Tooltip("Clear the server event log"));
        VBox events = card(spread(heading("Event log", "section-title"), clear), log);
        VBox.setVgrow(log, Priority.ALWAYS);
        VBox rail = new VBox(13, map, events);
        rail.setPrefWidth(360);
        rail.setMaxWidth(440);
        rail.setMinWidth(290);
        VBox.setVgrow(events, Priority.ALWAYS);

        HBox workspace = new HBox(14, work, rail);
        VBox root = new VBox(16, masthead, workspace);
        root.getStyleClass().add("dashboard");
        VBox.setVgrow(workspace, Priority.ALWAYS);

        refresh = new Timeline(new KeyFrame(Duration.millis(500), event -> refreshUsers()));
        refresh.setCycleCount(Timeline.INDEFINITE);
        refresh.play();
        stage.setTitle("PeerConnect · Server");
        stage.setMinWidth(920);
        stage.setMinHeight(605);
        Scene scene = new Scene(root, 1150, 740);
        scene.getStylesheets().add(ServerDashboard.class.getResource("dashboard.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    private TableColumn<PeerConnectServer.OnlineUser, String> addColumn(
            String title, Function<PeerConnectServer.OnlineUser, String> value) {
        TableColumn<PeerConnectServer.OnlineUser, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        users.getColumns().add(column);
        return column;
    }

    private static HBox brand() {
        Canvas mark = new Canvas(38, 38);
        var g = mark.getGraphicsContext2D();
        g.setFill(Color.web("#24423c"));
        g.fillRoundRect(0, 0, 37, 37, 11, 11);
        g.setStroke(Color.web("#99f5cf"));
        g.setFill(Color.web("#99f5cf"));
        g.setLineWidth(1.5);
        g.strokePolygon(new double[]{11, 19, 27, 18}, new double[]{21, 11, 17, 26}, 4);
        g.fillOval(8, 18, 6, 6);
        g.fillOval(16, 8, 6, 6);
        g.fillOval(24, 14, 6, 6);
        g.fillOval(15, 23, 6, 6);
        VBox title = new VBox(1, heading("PeerConnect", "brand"), heading("Server dashboard", "muted"));
        HBox brand = new HBox(10, mark, title);
        brand.setAlignment(Pos.CENTER_LEFT);
        return brand;
    }

    private static HBox spread(javafx.scene.Node left, javafx.scene.Node right) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, left, spacer, right);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static VBox field(String name, TextField input) {
        Label label = heading(name, "muted");
        label.setLabelFor(input);
        return new VBox(5, label, input);
    }

    private static Label heading(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static VBox card(javafx.scene.Node... children) {
        VBox card = new VBox(12, children);
        card.getStyleClass().add("card");
        return card;
    }

    private void startServer() {
        String bindIp = address.getText().strip();
        int bindPort;
        try {
            bindPort = Integer.parseInt(port.getText().strip());
            if (bindIp.isBlank() || bindPort < 1 || bindPort > 65535) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            appendLog("Enter a bind address and a port from 1 to 65535.");
            return;
        }
        setControls(false, true);
        status.setText("●  Starting…");
        lifecycle.execute(() -> {
            try {
                PeerConnectServer started = PeerConnectServer.bind(bindIp, bindPort,
                        Path.of("config/accounts.properties"), this::appendLog);
                server = started;
                Platform.runLater(() -> {
                    status.setText("●  Listening  /  " + bindIp + ":" + bindPort);
                    setControls(true, false);
                });
                network.execute(() -> serve(started));
            } catch (IOException ex) {
                appendLog("Could not start: " + ex.getMessage());
                Platform.runLater(this::showStopped);
            }
        });
    }

    private void serve(PeerConnectServer started) {
        try {
            started.serve();
        } catch (IOException ex) {
            appendLog("Server stopped: " + ex.getMessage());
            Platform.runLater(() -> {
                if (server == started && !lifecycle.isShutdown()) {
                    stopServer();
                }
            });
        }
    }

    private void stopServer() {
        setControls(false, true);
        status.setText("●  Stopping…");
        lifecycle.execute(() -> {
            closeServer();
            appendLog("Server stopped");
            Platform.runLater(this::showStopped);
        });
    }

    private void closeServer() {
        PeerConnectServer current = server;
        if (current != null) {
            current.close();
            server = null;
        }
    }

    private void showStopped() {
        status.setText("●  Stopped");
        setControls(false, false);
        refreshUsers();
    }

    private void setControls(boolean running, boolean busy) {
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("online"), running);
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("busy"), busy);
        startButton.setDisable(running || busy);
        stopButton.setDisable(!running || busy);
        address.setDisable(running || busy);
        port.setDisable(running || busy);
        announcement.setDisable(!running || busy);
        broadcast.setDisable(!running || busy);
    }

    private void refreshUsers() {
        PeerConnectServer current = server;
        var onlineUsers = current == null ? List.<PeerConnectServer.OnlineUser>of() : current.onlineUsers();
        if (!lastDirectory.equals(onlineUsers)) {
            var selected = users.getSelectionModel().getSelectedItem();
            lastDirectory = onlineUsers;
            users.getItems().setAll(onlineUsers);
            users.sort();
            if (selected != null) {
                users.getItems().stream().filter(user -> user.username().equals(selected.username()))
                        .findFirst().ifPresent(users.getSelectionModel()::select);
            }
        }
        int connected = users.getItems().size();
        count.setText(connected + " connected");
        mapState.setText(current == null ? "Server stopped" : connected == 0 ? "Waiting for peers" : "TCP control links");
        orbit.update(current != null, connected);
    }

    private void broadcast() {
        PeerConnectServer current = server;
        String message = announcement.getText().strip();
        if (current == null || message.isEmpty()) {
            return;
        }
        if (message.codePointCount(0, message.length()) > 1000) {
            appendLog("An announcement can contain at most 1,000 characters.");
            return;
        }
        announcement.clear();
        network.execute(() -> current.announce(message));
    }

    private void appendLog(String message) {
        String entry = "[" + LocalTime.now().format(CLOCK) + "] " + message + "\n";
        Platform.runLater(() -> log.appendText(entry));
    }

    private static final class OrbitCanvas extends StackPane {
        private final Canvas canvas = new Canvas();
        private final TopologyScene scene = new TopologyScene();
        private WritableImage frame;
        private int[] pixels;
        private double x;
        private double y;
        private boolean online;
        private int connected;

        OrbitCanvas() {
            getChildren().add(canvas);
            canvas.setManaged(false);
            getStyleClass().add("orbit");
            setMinSize(190, 175);
            setPrefSize(320, 228);
            setCursor(Cursor.MOVE);
            setFocusTraversable(true);
            setAccessibleText("Network topology. Use the arrow keys to rotate or Home to reset.");
            Tooltip.install(this, new Tooltip("Drag or use the arrow keys to rotate. Home resets the view."));
            setOnMousePressed(event -> {
                requestFocus();
                x = event.getX();
                y = event.getY();
            });
            setOnMouseDragged(event -> {
                move((event.getX() - x) * .014, (y - event.getY()) * .012);
                x = event.getX();
                y = event.getY();
            });
            setOnKeyPressed(event -> {
                switch (event.getCode()) {
                    case LEFT -> move(-.13, 0);
                    case RIGHT -> move(.13, 0);
                    case UP -> move(0, .09);
                    case DOWN -> move(0, -.09);
                    case HOME -> reset();
                    default -> { return; }
                }
                event.consume();
            });
        }

        @Override protected void layoutChildren() {
            canvas.relocate(1, 1);
            canvas.setWidth(Math.max(0, getWidth() - 2));
            canvas.setHeight(Math.max(0, getHeight() - 2));
            draw();
        }

        void update(boolean online, int connected) {
            int visiblePeers = Math.min(connected, 2);
            if (this.online != online || this.connected != visiblePeers) {
                this.online = online;
                this.connected = visiblePeers;
                draw();
            }
        }

        void reset() {
            scene.reset();
            draw();
        }

        private void move(double horizontal, double vertical) {
            scene.orbit(horizontal, vertical);
            draw();
        }

        private void draw() {
            int width = (int) canvas.getWidth() * 2;
            int height = (int) canvas.getHeight() * 2;
            if (width < 1 || height < 1) return;
            if (frame == null || frame.getWidth() != width || frame.getHeight() != height) {
                frame = new WritableImage(width, height);
                pixels = new int[width * height];
            }
            var route = connected > 0 ? TopologyScene.Route.CONTROL : TopologyScene.Route.NONE;
            var model = scene.render(width, height, route, online, connected > 0, connected > 1);
            model.getRGB(0, 0, width, height, pixels, 0, width);
            frame.getPixelWriter().setPixels(0, 0, width, height,
                    PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
            canvas.getGraphicsContext2D().drawImage(frame, 0, 0, canvas.getWidth(), canvas.getHeight());
        }
    }

    @Override
    public void stop() {
        refresh.stop();
        lifecycle.execute(() -> {
            closeServer();
            network.shutdownNow();
        });
        lifecycle.shutdown();
    }
}
