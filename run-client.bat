@echo off
cd /d "%~dp0"
if not exist "target\classes\peerconnect\client\ClientView.class" (
  echo Build PeerConnect with Maven or open run-server-dashboard.bat first.
  pause
  exit /b 1
)
start "PeerConnect Client" javaw -cp target\classes peerconnect.client.PeerConnectClient
