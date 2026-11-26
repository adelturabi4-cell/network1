# PeerConnect Application Protocol

## TCP framing

All TCP frames use Java `DataInputStream`/`DataOutputStream` with `writeUTF` and `readUTF`. A frame is a command followed by typed fields. Strings are UTF-8; `writeUTF` strings must not contain unpaired surrogate sequences.

| Command | Fields | Result |
|---|---|---|
| LOGIN | username, password, UDP port | AUTH_OK or AUTH_FAIL |
| LOGOUT | none | close session and broadcast DIRECTORY |
| PRESENCE | ONLINE/BUSY/AWAY | DIRECTORY broadcast or ERROR |
| USERS | none | current DIRECTORY frame |
| PING | none | PONG timestamp |
| CHAT_TCP | recipient, message | CHAT_OK to sender; CHAT_TCP to recipient, or CHAT_FAIL |
| DIRECTORY | count, repeated username/presence/address/UDP port | client directory update |
| ANNOUNCEMENT | message | system message broadcast |

Example login:

`LOGIN, alice, alice-demo, 6001`

Success:

`AUTH_OK, alice`

Example TCP chat:

`CHAT_TCP, bob, Hello Bob`

Success:

`CHAT_OK, bob`

Recipient frame:

`CHAT_TCP, alice, Hello Bob`

## UDP framing

UDP text datagrams are UTF-8 and tab-separated. Sender, recipient, and payload are URL-safe Base64. Fields with Base64 can contain no unescaped tabs or newlines.

CHAT: `CHAT<TAB>messageId<TAB>encodedSender<TAB>encodedRecipient<TAB>timestamp<TAB>encodedPayload`

ACK: `ACK<TAB>messageId<TAB>timestamp`

A sender generates a UUID message ID, sends immediately, then retries at 1-second intervals up to two additional attempts. Receipt of the matching ACK marks the message acknowledged. The receiver keeps recently seen IDs and ACKs duplicates without displaying them again.

## TCP versus UDP

TCP provides a persistent ordered byte stream and OS-managed retransmission. UDP provides datagrams, no connection setup, no ordering or delivery guarantee. PeerConnect therefore implements application-level ACK/retry/deduplication for UDP. TCP controls authentication, presence, discovery, and optional server relay.
