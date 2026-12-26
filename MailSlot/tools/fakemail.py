"""Fills the fake mail server (GreenMail on this PC, see docs/notes.md) with made-up mail.
Usage: python fakemail.py [number of extra plain messages, 60 if left out]"""
import datetime
import imaplib
import pathlib
import sys

extra = int(sys.argv[1]) if len(sys.argv) > 1 else 60
now = datetime.datetime.now().astimezone()
server = imaplib.IMAP4("127.0.0.1", 3143)
server.login("test@localhost", "pw")
for box in "Sent", "Trash":
    server.create(box)


def add(box, minutes_ago, data, seen):
    when = imaplib.Time2Internaldate(now - datetime.timedelta(minutes=minutes_ago))
    result = server.append(box, "\\Seen" if seen else None, when, data)
    assert result[0] == "OK", result


def plain(i, who, body):
    return (f"From: {who} {i} <person{i}@mail.example>\r\nTo: Friend {i} <friend{i}@mail.example>\r\nSubject: Message number {i}\r\n"
            f"Message-ID: <{i}@mail.example>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n{body}\r\n").encode()


for i in range(extra, 0, -1):
    add("INBOX", 5000 + i * 700, plain(i, "Person", f"Hello, this is number {i}."), i % 3 > 0)
long_text = "".join(f"Paragraph {i}. " + "All work and no play makes a very long message. " * 12 + "\r\n\r\n" for i in range(3000))
add("INBOX", 4000, plain(9001, "Very long", long_text), False)
rows = "".join(f'<tr><td><a href="https://shop.example/{i}">Offer {i}</a><p>Now &euro;{i}, was more</p></td></tr>' for i in range(3000))
add("INBOX", 3900, b"From: Newsletter <n@shop.example>\r\nSubject: 3000 offers\r\nContent-Type: text/html\r\n\r\n<table>" + rows.encode() + b"</table>", False)
samples = sorted((pathlib.Path(__file__).parent.parent / "app/src/test/resources/mail").glob("*.eml"), reverse=True)
for i, f in enumerate(samples):
    add("INBOX", (len(samples) - i) * 200, f.read_bytes(), False)
for i in range(3):
    add("Sent", i * 900, plain(i, "Me", "Sent by me."), True)
add("Trash", 100, plain(1, "Deleted", "Thrown away."), True)
print("Inbox now holds", server.select("INBOX")[1][0].decode())
server.logout()
