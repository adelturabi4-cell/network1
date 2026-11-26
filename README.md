# PeerConnect

PeerConnect is a Java desktop messenger using a persistent TCP control plane and direct UDP peer-to-peer chat.

## Requirements

- JDK 17 or newer
- Maven 3.9+ for building from source and running the JavaFX dashboard
- JavaFX 17 for the server dashboard

## Demo accounts

| Username | Password |
|---|---|
| alice | alice-demo |
| bob | bob-demo |
| carol | carol-demo |
| dave | dave-demo |
| sadeq | demo-sadeq |

Passwords are never stored in plaintext: `config/accounts.properties` stores PBKDF2-SHA256 salt/hash values.

## Run the server

On Windows, open `run-server-dashboard.bat`.

From `PeerConnect/`:

```bat
mvn compile javafx:run
```

Keep `127.0.0.1:5050` for a one-PC demonstration. Select **Start** in the dashboard to accept connections. The dashboard also shows the connected directory, event log and broadcast controls.

A server-only console launch is also available:

```bat
java -cp target/classes peerconnect.server.PeerConnectServer 5050 config/accounts.properties
```

## Run clients

On Windows, open `run-client.bat` once for each client after building the project. To launch from a terminal in `PeerConnect/`:

```bat
java -cp target/classes peerconnect.client.PeerConnectClient
```

Enter `127.0.0.1`, port `5050`, and a demo account in each client. Select an online contact and choose UDP P2P or TCP via Server before sending.

Use **Enter** to send and **Shift+Enter** for a new line. Each chat keeps the last 100 messages for the current login. The network map previews the selected transport and responds to dragging or arrow keys. Use **Reset** or **Home** to restore its starting view.

## Demonstration scenarios

1. Three clients log in; the online list updates automatically.
2. Try a duplicate login and confirm rejection.
3. Send UDP P2P; verify the ACK and retry behavior.
4. Send TCP via Server; the recipient and sender receive delivery evidence.
5. Change presence and send to an offline recipient.
6. Close one client process unexpectedly and observe the server directory update.
7. Temporarily stop UDP receiving to observe three attempts and a Failed status.

## Protocol summary

TCP uses `DataInputStream/DataOutputStream.writeUTF` strings as a framed command format. Every TCP frame begins with a command name, followed by its documented fields.

Mandatory commands: `LOGIN`, `LOGOUT`, `USERS`, `PRESENCE`, `PING/PONG`, `CHAT_TCP`, `CHAT_OK`, `CHAT_FAIL`, and `DIRECTORY`.

UDP datagrams are tab-separated UTF-8 text:

- CHAT: `CHAT <TAB> messageId <TAB> encodedSender <TAB> encodedRecipient <TAB> timestamp <TAB> encodedPayload`
- ACK: `ACK <TAB> messageId <TAB> timestamp`

Sender, recipient, and payload use URL-safe Base64 for lossless text escaping. UDP sends are retried up to two times with a one-second timeout. The receiver ACKs repeated packets but only displays a message once.

Authentication is unencrypted and is intended only for the classroom/local network demonstration. Internet NAT traversal may be provided by ZeroTier or Tailscale; peers must advertise reachable IPv4 addresses and UDP ports.
