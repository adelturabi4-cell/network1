package peerconnect.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

public final class Protocol {
    public static final String LOGIN = "LOGIN";
    public static final String AUTH = "AUTH"; // Backward-compatible alias for LOGIN.
    public static final String AUTH_OK = "AUTH_OK";
    public static final String AUTH_FAIL = "AUTH_FAIL";
    public static final String LOGOUT = "LOGOUT";
    public static final String PRESENCE = "PRESENCE";
    public static final String USERS = "USERS";
    public static final String DIRECTORY = "DIRECTORY";
    public static final String CHAT_TCP = "CHAT_TCP";
    public static final String CHAT = "CHAT"; // Backward-compatible alias for CHAT_TCP.
    public static final String CHAT_OK = "CHAT_OK";
    public static final String CHAT_FAIL = "CHAT_FAIL";
    public static final String PING = "PING";
    public static final String PONG = "PONG";
    public static final String ANNOUNCEMENT = "ANNOUNCEMENT";
    public static final String ERROR = "ERROR";

    private Protocol() {
    }

    public static void write(DataOutputStream out, String... fields) throws IOException {
        for (String field : fields) {
            out.writeUTF(field);
        }
        out.flush();
    }

    public static String[] read(DataInputStream in, int fieldCount) throws IOException {
        String[] fields = new String[fieldCount];
        for (int i = 0; i < fieldCount; i++) {
            fields[i] = in.readUTF();
        }
        return fields;
    }
}
