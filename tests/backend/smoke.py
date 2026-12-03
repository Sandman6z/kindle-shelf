import json
import os
from pathlib import Path
import sys
import threading
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "backend"))
import relay

query = relay.search_all("Pride and Prejudice")
found = {(book["source"], book["id"]) for book in query["books"]}
assert {("standard", "jane-austen/pride-and-prejudice"), ("gutenberg", "1342")} <= found, query
for source, book in (("standard", "jane-austen/pride-and-prejudice"), ("gutenberg", "1342")):
    assert relay.book_cover(source, book).startswith(b"\xff\xd8\xff")
    details = relay.book_details(source, book)
    assert details["language"] or details["description"], details
    data = relay.download_epub(source, book)
    print(f"PASS live {source} search, cover, details & EPUB ({len(data):,} bytes)", flush=True)

server = relay.ThreadingHTTPServer(("127.0.0.1", 0), relay.Router)
threading.Thread(target=server.serve_forever, daemon=True).start()
url = f"http://127.0.0.1:{server.server_address[1]}/send"
payload = json.dumps({
    "kindle": "sample@kindle.com", "source": "gutenberg", "id": "1342",
    "title": "傲慢与偏见",
}).encode()
request = Request(url, data=payload, headers={"Content-Type": "application/json"})
try:
    with patch.dict(os.environ, {"BOOK_SMTP_HOST": "", "BOOK_RELAY_KEY": ""}):
        try:
            urlopen(request)
            raise AssertionError("Relay accepted send without a mail account")
        except HTTPError as error:
            assert error.code == 503
    with patch.dict(os.environ, {
        "BOOK_SMTP_HOST": "relay.example.test", "BOOK_SMTP_FROM": "sender@example.test",
        "BOOK_SMTP_PASSWORD": "test-only", "BOOK_RELAY_KEY": "", "BOOK_KINDLE_TO": "sample@kindle.com",
    }), patch.object(relay, "download_epub", return_value=data), patch.object(relay.smtplib, "SMTP_SSL") as smtp:
        with urlopen(request) as response:
            assert json.load(response) == {"sent": True}
        mail = smtp.return_value.__enter__.return_value.send_message.call_args.args[0]
        file = next(mail.iter_attachments())
        assert mail["To"] == "sample@kindle.com"
        assert file.get_payload(decode=True) == data
        assert file.get_filename() == "傲慢与偏见.epub"
    print("PASS missing mail config and encoded EPUB attachment to mock SMTP", flush=True)
finally:
    server.shutdown()
    server.server_close()
