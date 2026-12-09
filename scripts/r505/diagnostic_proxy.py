"""R505-only loopback HTTP/1.1 fault proxy; no retries or synthetic successes."""

import argparse
import http.client
import socket
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

MAX_BYTES = 1_000_000
MODES = ("healthy", "slow", "transport")


class BenchmarkProxyServer(ThreadingHTTPServer):
    # A simultaneous 10-client wave must not overflow the default backlog of 5.
    request_queue_size = 128
    daemon_threads = True


def create_server(mode_file, port, upstream_port=19210):
    """Bind only loopback. Alternate upstream port is for isolated regression tests."""

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        disable_nagle_algorithm = True
        timeout = 60

        def reply(self, status, data):
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            if self.close_connection:
                self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(data)
            self.wfile.flush()

        def abort_connection(self):
            self.close_connection = True
            try:
                self.connection.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass

        def read_mode(self):
            return mode_file.read_text(encoding="utf-8").strip()

        def do_GET(self):
            if self.path != "/healthz":
                self.send_error(404)
                return
            try:
                if self.read_mode() not in MODES:
                    self.send_error(503)
                    return
            except OSError:
                self.send_error(503)
                return
            self.reply(200, b'{"status":"ready"}')

        def do_POST(self):
            if (
                not self.path.startswith("/laoban-dict-v1-")
                or "/_search?" not in self.path
            ):
                self.send_error(404)
                return
            # Reject ambiguous message framing before allowing a persistent socket.
            lengths = self.headers.get_all("Content-Length", [])
            if self.headers.get("Transfer-Encoding") or len(lengths) != 1:
                self.send_error(400)
                return
            try:
                length = int(lengths[0])
            except ValueError:
                self.send_error(400)
                return
            if not 0 < length <= MAX_BYTES:
                self.send_error(413)
                return
            try:
                body = self.rfile.read(length)
                if len(body) != length:
                    self.abort_connection()
                    return
                mode = self.read_mode()
            except OSError as exc:
                self.log_message("request I/O failed: %s", type(exc).__name__)
                self.abort_connection()
                return
            if mode == "transport":
                self.log_message("fault transport: closing reader connection")
                self.abort_connection()
                return
            if mode not in ("healthy", "slow"):
                self.send_error(503)
                return
            if mode == "slow":
                self.log_message("fault slow: delaying reader response 2500 ms")
                time.sleep(2.5)
            upstream = http.client.HTTPConnection(
                "127.0.0.1", upstream_port, timeout=5
            )
            started = time.monotonic()
            phase = "upstream_request"
            try:
                # Exactly one upstream attempt. Never retry or turn a failure into 200.
                upstream.request(
                    "POST",
                    self.path,
                    body=body,
                    headers={"Content-Type": "application/json"},
                )
                phase = "upstream_response"
                response = upstream.getresponse()
                data = response.read(MAX_BYTES + 1)
                if len(data) > MAX_BYTES:
                    self.send_error(502)
                    return
                phase = "downstream_response"
                self.reply(response.status, data)
            except (OSError, http.client.HTTPException) as exc:
                self.log_message(
                    "%s I/O failed: %s elapsed_ms=%.1f",
                    phase,
                    type(exc).__name__,
                    (time.monotonic() - started) * 1000,
                )
                self.abort_connection()
            finally:
                upstream.close()

    return BenchmarkProxyServer(("127.0.0.1", port), Handler)


def serve(mode_file, port):
    with create_server(mode_file, port) as server:
        server.serve_forever()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode-file", type=Path, required=True)
    parser.add_argument("--port", type=int, default=19211)
    args = parser.parse_args()
    serve(args.mode_file, args.port)


if __name__ == "__main__":
    main()
