@echo off
cd /d "%~dp0"
java -cp target\classes peerconnect.server.PeerConnectServer 5050 config\accounts.properties
pause
