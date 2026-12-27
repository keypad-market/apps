"""A proxy that makes the connection of the debug build bad. On the PC:
  adb reverse tcp:8899 tcp:8899
  python tools/bad_connection.py MODE_FILE
  adb shell am start -n io.github.djmcc34.rabbithole.test/io.github.djmcc34.rabbithole.BadConnectionActivity -f 0x18000000
For no connection at all, add --ez offline true to the last line; it can be repeated while the app is open.
MODE_FILE holds the mode and can be changed while it runs: "ok", "slow 3000" (bytes per second), "hang" (no answer) or "cut 9000" (breaks off after
as many bytes). """
import socket, sys, threading, time

def mode():
    return (open(sys.argv[1]).read().split() + ["0"])[:2]

def pump(a, b, down):
    sent = 0
    try:
        while True:
            kind, n = mode()
            data = a.recv(1024 if down and kind == "slow" else 16384)
            if not data:
                break
            while mode()[0] == "hang":
                time.sleep(0.2)
            kind, n = mode()
            if down and kind == "cut" and sent > int(n):
                break
            b.sendall(data)
            sent += len(data)
            if down and kind == "slow":
                time.sleep(len(data) / float(n))
    except OSError:
        pass
    for s in (a, b):
        try: s.shutdown(socket.SHUT_RDWR)
        except OSError: pass

def serve(client):
    try:
        head = b""
        while b"\r\n\r\n" not in head:
            head += client.recv(4096)
        host, port = head.split()[1].decode().split(":")
        print(time.strftime("%H:%M:%S"), host, *mode(), flush=True)
        if not (host.endswith(".wikipedia.org") or host.endswith(".wikimedia.org")):
            return client.close()
        server = socket.create_connection((host, int(port)), 20)
        client.sendall(b"HTTP/1.1 200 OK\r\n\r\n")
        threading.Thread(target=pump, args=(client, server, False), daemon=True).start()
        pump(server, client, True)
    except (OSError, ValueError, IndexError):
        client.close()

listener = socket.create_server(("127.0.0.1", 8899))
while True:
    threading.Thread(target=serve, args=(listener.accept()[0],), daemon=True).start()
