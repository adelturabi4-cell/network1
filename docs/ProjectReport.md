# PeerConnect Project Report

## 1. Architecture

The central TCP server performs authentication, maintains online sessions and presence, publishes peer discovery directories, and optionally relays text over TCP. Each client has a persistent TCP control connection and a DatagramSocket for direct UDP peer-to-peer messages.

## 2. Data Flows

Login: client -> TCP LOGIN -> server validates PBKDF2 hash -> AUTH_OK and directory update.

Presence/discovery: client -> TCP PRESENCE or USERS -> server -> DIRECTORY push.

UDP chat: sender -> UDP CHAT to advertised peer address/port -> peer ACK -> sender deduces delivery.

TCP chat: sender -> TCP CHAT_TCP -> server -> recipient TCP CHAT_TCP; server -> sender CHAT_OK or CHAT_FAIL.

## 3. Protocol

TCP is framed using command strings and DataOutputStream.writeUTF fields. UDP is a tab-separated UTF-8 datagram with message ID, sender, recipient, timestamp, type, and Base64 payload. See Protocol.md.

## 4. Concurrency

The server accepts TCP clients with a cached thread pool. GUI updates are performed with Platform.runLater or SwingUtilities.invokeLater. UDP receive and TCP receive are separate client worker tasks, while send/retry work is scheduled off the Swing EDT.

## 5. Reliability and Failures

UDP CHAT is retried up to two times after one-second intervals. The receiver deduplicates UUID IDs and ACKs duplicate datagrams. TCP relay has explicit CHAT_OK/CHAT_FAIL responses. The server rejects malformed values and duplicate usernames. Stale TCP sessions are checked every 30 seconds with a 90-second last-seen threshold.

## 6. TCP and UDP Comparison

| Property | TCP | UDP |
|---|---|---|
| Connection | Persistent stream | Datagram socket |
| Routing | Server control or server relay | Direct peer endpoint |
| Ordering | Transport guarantees byte order | Application receives arrival order only |
| Reliability | ACK/retransmission by TCP | Application ACK/retry/deduplication |
| PeerConnect use | Login, presence, discovery, relay | Direct P2P chat |

## 7. GUI and Security

The client has contacts, conversation, transport selection, and network diagnostics. Passwords are not stored in configuration or logs. Authentication is plaintext for local classroom use; encryption is outside scope. Internet testing may use ZeroTier or Tailscale.

## 8. Demonstration Evidence

Record three client processes, duplicate login rejection, UDP ACK/retry, TCP relay, offline recipient, presence, unexpected disconnect, and broadcast. Save screenshots and video in screenshots/ or an accessible link.
