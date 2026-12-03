"""Local book catalog and authenticated SMTP relay for the Kindle Android app."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from email.message import EmailMessage
from email.utils import formatdate, make_msgid
from functools import lru_cache
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import hmac
import io
import json
import os
import re
import smtplib
import ssl
import threading
import time
from urllib.parse import parse_qs, unquote_plus, urlencode, urlsplit
from urllib.request import Request, urlopen
import xml.etree.ElementTree as ET
import zipfile


STANDARD = "https://standardebooks.org"
GUTENBERG = "https://gutenberg.pglaf.org"
ARCHIVE_SEARCH = "https://archive.org/advancedsearch.php"
NS = {"x": "http://www.w3.org/1999/xhtml"}
SLUG = r"[a-z0-9][a-z0-9-]*(?:/[a-z0-9][a-z0-9-]*){1,3}"
LIMIT = 20 * 1024 * 1024
SOURCES = {"standard": "Standard Ebooks", "gutenberg": "Project Gutenberg"}
KINDLE = re.compile(r"[a-z0-9._%+-]{1,64}@kindle\.com", re.I)
pool = ThreadPoolExecutor(max_workers=6)
delivery_slots = threading.BoundedSemaphore(2)


def fetch(url, limit=3_000_000):
    request = Request(url, headers={"User-Agent": "KindleTransfer/0.8 (personal ebook client)"})
    with urlopen(request, timeout=14) as response:
        if urlsplit(response.geturl()).scheme != "https":
            raise ValueError("Unexpected non-HTTPS catalog response")
        length = response.headers.get("Content-Length")
        if length and length.isdigit() and int(length) > limit:
            raise ValueError("File exceeds size limit")
        data = response.read(limit + 1)
    if len(data) > limit:
        raise ValueError("File exceeds size limit")
    return data


def book(source, key, title, author="", page=""):
    return {"source": source, "id": key, "title": title, "author": author, "page": page,
            "format": "EPUB"}


def standard_search(query):
    url = STANDARD + "/ebooks?" + urlencode({"query": query})
    root = ET.fromstring(fetch(url).decode("utf-8-sig"))
    results = []
    for entry in root.findall(".//x:li", NS):
        path = entry.get("about", "")
        if not re.fullmatch(r"/ebooks/" + SLUG, path):
            continue
        names = ["".join(node.itertext()).strip() for node in entry.findall(".//x:span", NS)
                 if node.get("property") == "schema:name"]
        if names:
            results.append(book("standard", path.removeprefix("/ebooks/"), names[0],
                                " · ".join(names[1:]), STANDARD + path))
    return results[:10]


def gutenberg_search(query):
    words = re.findall(r"\w+", query, re.UNICODE)[:12]
    if not words:
        return []
    # Internet Archive indexes this Gutenberg collection. The EPUB is served by Gutenberg.
    tokens = " AND ".join(f'(title:"{word}" OR creator:"{word}")' for word in words)
    params = {"q": f"collection:gutenberg AND mediatype:texts AND {tokens}",
              "fl[]": ["identifier", "title", "creator"], "rows": 15, "output": "json"}
    payload = json.loads(fetch(ARCHIVE_SEARCH + "?" + urlencode(params, doseq=True)))
    results = []
    for entry in payload["response"]["docs"]:
        matched = re.search(r"(\d{5})gut$", entry.get("identifier", ""))
        if not matched or not entry.get("title"):
            continue
        key = str(int(matched.group(1)))
        creators = entry.get("creator") or ""
        if isinstance(creators, list):
            creators = " · ".join(creators)
        results.append(book("gutenberg", key, entry["title"], creators,
                            "https://www.gutenberg.org/ebooks/" + key))
    results.sort(key=lambda item: (item["title"].casefold() != query.casefold(), int(item["id"])))
    return results[:8]


def search_all(query):
    jobs = {source: pool.submit(search, query) for source, search in
            (("standard", standard_search), ("gutenberg", gutenberg_search))}
    grouped, unavailable = [], []
    for source, future in jobs.items():
        try:
            grouped.append(future.result(timeout=16))
        except (OSError, ValueError, KeyError, ET.ParseError, TimeoutError):
            unavailable.append(SOURCES[source])
    # Interleave editions so both catalogs stay visible in the first screenful.
    books = [items[i] for i in range(max(map(len, grouped), default=0))
             for items in grouped if len(items) > i]
    return {"books": books, "unavailable": unavailable}


def validate_book(source, key):
    if source == "standard" and re.fullmatch(SLUG, key):
        return
    if source == "gutenberg" and re.fullmatch(r"[1-9]\d{0,5}", key):
        return
    raise ValueError("书源或书目无效")


@lru_cache(maxsize=32)
def standard_page(key):
    return ET.fromstring(fetch(f"{STANDARD}/ebooks/{key}").decode("utf-8-sig"))


@lru_cache(maxsize=48)
def book_cover(source, key):
    validate_book(source, key)
    if source == "standard":
        data = fetch(f"{STANDARD}/ebooks/{key}/downloads/cover-thumbnail.jpg", 600_000)
    else:
        data = fetch(f"{GUTENBERG}/cache/epub/{key}/pg{key}.cover.medium.jpg", 600_000)
    if not data.startswith(b"\xff\xd8\xff"):
        raise ValueError("书源未返回 JPEG 封面")
    return data


def clean_text(value, max_length):
    text = " ".join(value.split())
    return text if len(text) <= max_length else text[:max_length].rstrip() + "…"


@lru_cache(maxsize=64)
def book_details(source, key):
    validate_book(source, key)
    if source == "standard":
        page = standard_page(key)
        description = next((node for node in page.findall(".//x:div", NS)
                            if node.get("property") == "schema:description"), None)
        summary = " ".join("".join(p.itertext()) for p in description.findall(".//x:p", NS)[:2]) \
            if description is not None else ""
        language = next((node.get("content", "") for node in page.findall(".//x:meta", NS)
                         if node.get("property") == "schema:inLanguage"), "") or "en"
        return {"description": clean_text(summary, 420), "language": language}
    rdf = ET.fromstring(fetch(f"{GUTENBERG}/cache/epub/{key}/pg{key}.rdf", 350_000))
    terms = {"d": "http://purl.org/dc/terms/",
             "r": "http://www.w3.org/1999/02/22-rdf-syntax-ns#"}
    language = rdf.findtext(".//d:language/r:Description/r:value", default="", namespaces=terms)
    summary = rdf.findtext(".//d:description", default="", namespaces=terms)
    subjects = [clean_text(node.text or "", 78)
                for node in rdf.findall(".//d:subject/r:Description/r:value", terms) if node.text]
    subjects = [subject for subject in subjects if len(subject) > 2][:3]
    if not summary:
        summary = " · ".join(subjects)
    return {"description": clean_text(summary, 420), "language": language}


def download_epub(source, key):
    validate_book(source, key)
    if source == "standard":
        path = "/ebooks/" + key
        page = standard_page(key)
        options = [link.get("href", "") for link in page.findall(".//x:a", NS)
                   if link.get("property") == "schema:contentUrl"]
        link = next((url for url in options if url.startswith(path + "/downloads/")
                     and url.endswith(".epub") and not url.endswith((".kepub.epub", "_advanced.epub"))), None)
        if not link:
            raise ValueError("未找到这个版本的 EPUB")
        data = fetch(STANDARD + link + "?source=download", LIMIT)
    else:
        data = fetch(f"{GUTENBERG}/cache/epub/{key}/pg{key}.epub", LIMIT)
    validate_epub(data)
    return data


def validate_epub(data):
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            mime = archive.getinfo("mimetype")
            if mime.file_size != len(b"application/epub+zip") or (
                    archive.read(mime) != b"application/epub+zip"):
                raise ValueError("书源没有返回 EPUB 文件")
            container = archive.getinfo("META-INF/container.xml")
            if container.is_dir() or not container.file_size:
                raise ValueError("EPUB 容器缺失")
    except (KeyError, RuntimeError, zipfile.BadZipFile) as error:
        raise ValueError("书源没有返回 EPUB 文件") from error


def mail_attachment(recipient, title, data):
    sender = os.environ["BOOK_SMTP_FROM"]
    message = EmailMessage()
    message["From"], message["To"] = sender, recipient
    message["Subject"] = "Kindle document"
    message["Date"], message["Message-ID"] = formatdate(localtime=True), make_msgid()
    filename = re.sub(r'[/\\\x00-\x1f]', "_", title).strip()[:72] or "book"
    message.set_content("Sent to your Kindle library.")
    message.add_attachment(data, maintype="application", subtype="epub+zip", filename=filename + ".epub")
    tls = ssl.create_default_context()
    smtp = smtplib.SMTP_SSL(os.environ["BOOK_SMTP_HOST"], int(os.environ.get("BOOK_SMTP_PORT", "465")),
                            timeout=25, context=tls)
    try:
        smtp.login(os.environ.get("BOOK_SMTP_USER", sender), os.environ["BOOK_SMTP_PASSWORD"])
        smtp.send_message(message)
    finally:
        try:
            smtp.quit()
        except (smtplib.SMTPException, OSError):
            # The DATA response already determined the delivery outcome.
            try:
                smtp.close()
            except OSError:
                pass


def mail_ready():
    return all(os.environ.get(key) for key in ("BOOK_SMTP_HOST", "BOOK_SMTP_FROM", "BOOK_SMTP_PASSWORD"))


class Router(BaseHTTPRequestHandler):
    def log_message(self, form, *args):
        # No URL query strings or addresses in normal logs.
        pass

    def respond(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False).encode()
        self.respond_bytes(status, body, "application/json; charset=utf-8", "no-store")

    def respond_bytes(self, status, body, content_type, cache):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Cache-Control", cache)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def authorized(self):
        key = os.environ.get("BOOK_RELAY_KEY")
        if not key or hmac.compare_digest(
                self.headers.get("Authorization", "").encode(), ("Bearer " + key).encode()):
            return True
        self.respond(401, {"error": "后台访问密钥无效"})
        return False

    def do_GET(self):
        if not self.authorized():
            return
        url = urlsplit(self.path)
        if url.path == "/health":
            self.respond(200, {"mailReady": mail_ready()})
        elif url.path == "/search":
            query = parse_qs(url.query).get("q", [""])[0].strip()
            if not query or len(query) > 100:
                self.respond(400, {"error": "请输入 1–100 个字符的书名或作者"})
            else:
                self.respond(200, search_all(query))
        elif url.path == "/epub":
            query = parse_qs(url.query)
            source, key = (query.get(name, [""])[0] for name in ("source", "id"))
            try:
                validate_book(source, key)
            except ValueError:
                self.respond(400, {"error": "书源或书目无效"})
                return
            if not delivery_slots.acquire(blocking=False):
                self.respond(429, {"error": "后台正在下载其他书籍，请稍后再试"})
                return
            try:
                body = download_epub(source, key)
            except (OSError, ValueError, ET.ParseError):
                self.respond(502, {"error": "该书源没有返回可用的 EPUB。"})
            else:
                self.respond_bytes(200, body, "application/epub+zip", "no-store")
            finally:
                delivery_slots.release()
        elif url.path in ("/cover", "/details"):
            query = parse_qs(url.query)
            source, key = (query.get(name, [""])[0] for name in ("source", "id"))
            try:
                validate_book(source, key)
            except ValueError:
                self.respond(400, {"error": "书源或书目无效"})
                return
            try:
                if url.path == "/cover":
                    self.respond_bytes(200, book_cover(source, key), "image/jpeg", "private, max-age=3600")
                else:
                    self.respond(200, book_details(source, key))
            except (OSError, ValueError, ET.ParseError):
                self.respond(502, {"error": "书源暂时无法提供详情或封面"})
        else:
            self.respond(404, {"error": "接口不存在"})

    def do_POST(self):
        if not self.authorized():
            return
        self.connection.settimeout(30)
        uploaded = self.path == "/send-epub"
        if self.path != "/send" and not uploaded:
            self.respond(404, {"error": "接口不存在"})
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= (LIMIT if uploaded else 4096):
                raise ValueError()
            if uploaded:
                if self.headers.get("Content-Type") != "application/epub+zip":
                    raise ValueError()
                recipient = self.headers["X-Kindle-Recipient"]
                title = unquote_plus(self.headers.get("X-Book-Title", ""))
                source = key = ""
            else:
                content = self.rfile.read(size)
                if len(content) != size:
                    raise ValueError()
                payload = json.loads(content)
                recipient, source, key, title = (payload[field] for field in ("kindle", "source", "id", "title"))
            if not all(isinstance(value, str) for value in (recipient, source, key, title)):
                raise ValueError()
            if not KINDLE.fullmatch(recipient) or len(title) > 300:
                raise ValueError()
        except (KeyError, TypeError, ValueError):
            self.respond(400, {"error": "无效的书目或 Kindle 邮箱"})
            return
        except OSError:
            self.respond(408, {"error": "请求未接收完整，请重试"})
            return
        if not mail_ready():
            message = "EPUB 已下载。后台还未启用发信。" if uploaded else "后台还未启用发信。书源搜索可用。"
            self.respond(503, {"error": message})
            return
        allowed_recipient = os.environ.get("BOOK_KINDLE_TO")
        if allowed_recipient and not hmac.compare_digest(recipient.lower(), allowed_recipient.lower()):
            self.respond(403, {"error": "此 Kindle 邮箱未获后台授权"})
            return
        if not delivery_slots.acquire(blocking=False):
            self.respond(429, {"error": "后台正在发送其他书籍，请稍后再试"})
            return
        try:
            try:
                if uploaded:
                    data = self.rfile.read(size)
                    if len(data) != size:
                        raise ValueError("附件不完整")
                    validate_epub(data)
                else:
                    data = download_epub(source, key)
            except (OSError, ValueError, ET.ParseError):
                self.respond(502, {"error": "该书源没有返回可用的 EPUB。可选另一个版本。"})
                return
            try:
                mail_attachment(recipient, title, data)
            except (smtplib.SMTPException, OSError, ValueError):
                self.respond(502, {"error": "未能确认发件。请先查看 Kindle 图书馆，再决定是否重试。"})
                return
            self.respond(200, {"sent": True})
        finally:
            delivery_slots.release()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    options = parser.parse_args()
    server = ThreadingHTTPServer(("127.0.0.1", options.port), Router)
    print(f"Catalog relay listening at localhost:{options.port}; mail={'ready' if mail_ready() else 'disabled'}",
          flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
