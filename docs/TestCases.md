# PeerConnect Test Cases

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| TC-01 | Server start | Start server on 127.0.0.1:5050 | Listening status and Start/Stop controls work |
| TC-02 | Valid login | Login alice in client | AUTH_OK and client appears online |
| TC-03 | Invalid login | Enter wrong password | AUTH_FAIL and no session is registered |
| TC-04 | Duplicate login | Login alice from two clients | Second login receives already-online error |
| TC-05 | Directory update | Start three clients | All clients receive updated user lists |
| TC-06 | UDP P2P chat | Alice sends UDP chat to Bob | Bob displays once; Alice receives matching ACK |
| TC-07 | UDP retry | Stop Bob UDP receive, send from Alice | Two retries then Failed after 3 attempts |
| TC-08 | UDP deduplication | Replay a message packet | Bob ACKs it but does not display twice |
| TC-09 | TCP relay | Alice sends TCP chat to Carol | Carol receives CHAT_TCP and Alice receives CHAT_OK |
| TC-10 | Offline recipient | Send TCP/UDP to logout recipient | Clear unavailable/offline or no-endpoint result |
| TC-11 | Presence | Set Bob to Busy/Away | Directory update with new presence |
| TC-12 | Unexpected disconnect | Kill one client process | Session removed and remaining directory updated |
| TC-13 | Broadcast | Send server announcement | All connected clients display a system message |
| TC-14 | Input validation | Send empty text or >1,000 characters | Blocked with clear diagnostic |
| TC-15 | Server failure | Stop server while client connected | Client reports connection closed and remains responsive |
