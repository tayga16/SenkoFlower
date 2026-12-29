"""Local control for the two guest metadata requests."""

import argparse
import ipaddress
import json
import time
from http.cookies import CookieError, SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit


REFRESH = "/web-api/v2/token/refresh"
CATALOG = "/api/v1/graphql"
LOCAL_NETWORKS = tuple(
    map(ipaddress.IPv4Network, ("127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"))
)
COOKIE_NAMES = {"fixture_guest", "fixture_refresh", "fixture_secure", "fixture_foreign"}


class FixtureHandler(BaseHTTPRequestHandler):
    def reply(self, status, mime="application/json", body=b"", headers=()):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.handle_probe()

    def do_POST(self):
        self.handle_probe()

    def handle_probe(self):
        phase = {REFRESH: "refresh", CATALOG: "catalog", "/refresh-target": "redirect-target"}.get(
            urlsplit(self.path).path, "other"
        )
        try:
            size = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            size = -1
        if not 0 <= size <= 65536:
            self.reply(400)
            return
        body = self.rfile.read(size)
        cookies = SimpleCookie()
        try:
            cookies.load(self.headers.get("Cookie", ""))
        except CookieError:
            cookies.clear()
        names = set(cookies)
        content_type = self.headers.get_content_type() if "Content-Type" in self.headers else "-"
        print(
            f"{phase} {self.command} bytes={size} type={content_type} "
            f"fixture_cookies={','.join(sorted(names & COOKIE_NAMES)) or '-'} "
            f"other_cookie_count={len(names - COOKIE_NAMES)}",
            flush=True,
        )

        if phase == "refresh" and self.command == "POST" and not body:
            headers = [
                ("Set-Cookie", "fixture_guest=synthetic; Path=/; HttpOnly"),
                ("Set-Cookie", "fixture_refresh=synthetic; Path=/web-api/"),
                ("Set-Cookie", "fixture_secure=synthetic; Path=/; Secure"),
                ("Set-Cookie", "fixture_foreign=synthetic; Domain=invalid.example; Path=/"),
            ]
            if self.server.mode == "redirect":
                headers.append(("Location", "/refresh-target"))
                self.reply(302, headers=headers)
            else:
                self.reply(204, headers=headers)
        elif phase == "redirect-target":
            self.reply(204)
        elif phase == "catalog" and self.command == "POST":
            try:
                payload_matches = json.loads(body) == self.server.expected_payload
            except (ValueError, UnicodeError):
                payload_matches = False
            print(f"catalog payload_matches={payload_matches}", flush=True)
            if not payload_matches or content_type != "application/json":
                self.reply(400, body=b'{"errors":[{"message":"Unexpected catalog request"}]}')
            elif names & COOKIE_NAMES != {"fixture_guest"}:
                self.reply(401, body=b'{"errors":[{"message":"Unexpected fixture cookies"}]}')
            elif self.server.mode == "html":
                self.reply(418, "text/html", b"<html>ID: fixture-418</html>")
            else:
                self.reply(200, body=b'{"data":{"search":{"tracks":{"items":[]}}}}')
        else:
            self.reply(404)

    def log_message(self, *_args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("host", type=ipaddress.IPv4Address)
    parser.add_argument("--mode", choices=("direct", "redirect", "html"), default="direct")
    args = parser.parse_args()
    if not any(args.host in network for network in LOCAL_NETWORKS):
        parser.error("use loopback or a private LAN IPv4 address")

    operations = Path(__file__).resolve().parents[1] / "src/main/resources/zvuk-operations.json"
    search = next(row for row in json.loads(operations.read_text(encoding="utf-8"))["operations"]
                  if row["name"] == "getSearchAll")
    with ThreadingHTTPServer((str(args.host), 18765), FixtureHandler) as server:
        server.mode = args.mode
        server.expected_payload = {
            "operationName": "getSearchAll",
            "query": search["document"],
            "variables": {
                "query": "Kino", "limit": 30, "tracks": True, "artists": False,
                "releases": False, "playlists": False, "books": False,
                "bookAuthors": False, "episodes": False, "podcasts": False,
            },
        }
        server.timeout = 1
        print(f"Listening on http://{args.host}:18765 ({args.mode})", flush=True)
        deadline = time.monotonic() + 1800
        while time.monotonic() < deadline:
            server.handle_request()
