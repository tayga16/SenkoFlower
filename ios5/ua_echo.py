"""Return the User-Agent header from a local diagnostic request."""

import argparse
import ipaddress
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class UserAgentHandler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/user-agent":
            self.send_error(404)
            return
        user_agent = self.headers.get("User-Agent")
        print(f"User-Agent: {user_agent!r}", flush=True)
        body = (user_agent or "Заголовок User-Agent отсутствует").encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("host", type=ipaddress.IPv4Address)
    parser.add_argument("--minutes", type=int, default=30)
    args = parser.parse_args()
    if not any(args.host in ipaddress.IPv4Network(network)
               for network in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")):
        parser.error("use the private IPv4 address of the host")
    with ThreadingHTTPServer((str(args.host), 18765), UserAgentHandler) as server:
        print(f"Listening on http://{args.host}:18765/user-agent", flush=True)
        server.timeout = 1
        deadline = time.monotonic() + args.minutes * 60
        while time.monotonic() < deadline:
            server.handle_request()
