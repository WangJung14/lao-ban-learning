"""R505-only copy of the loopback fault proxy with transport diagnostics."""

import argparse
import http.client
import socket
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path


def serve(mode_file, port):
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            if (
                not self.path.startswith("/laoban-dict-v1-")
                or "/_search?" not in self.path
            ):
                self.send_error(404)
                return
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 1_000_000:
                self.send_error(413)
                return
            body = self.rfile.read(size)
            mode = mode_file.read_text(encoding="utf-8").strip()
            if mode == "transport":
                self.log_message("fault transport: closing reader connection")
                self.close_connection = True
                try:
                    self.connection.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                return
            if mode not in ("healthy", "slow"):
                self.send_error(503)
                return
            if mode == "slow":
                self.log_message("fault slow: delaying reader response 2500 ms")
                time.sleep(2.5)
            upstream = http.client.HTTPConnection("127.0.0.1", 19210, timeout=5)
            started = time.monotonic()
            try:
                upstream.request(
                    "POST",
                    self.path,
                    body=body,
                    headers={"Content-Type": "application/json"},
                )
                response = upstream.getresponse()
                data = response.read(1_000_001)
                if len(data) > 1_000_000:
                    self.send_error(502)
                    return
                self.send_response(response.status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            except (OSError, http.client.HTTPException) as exc:
                self.log_message(
                    "upstream/response I/O failed: %s elapsed_ms=%.1f",
                    type(exc).__name__,
                    (time.monotonic() - started) * 1000,
                )
                self.close_connection = True
            finally:
                upstream.close()

    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    server.daemon_threads = True
    server.serve_forever()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode-file", type=Path, required=True)
    parser.add_argument("--port", type=int, default=19211)
    args = parser.parse_args()
    serve(args.mode_file, args.port)


if __name__ == "__main__":
    main()
