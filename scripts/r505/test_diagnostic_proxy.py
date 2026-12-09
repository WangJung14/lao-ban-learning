import contextlib
import http.client
import json
import os
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from diagnostic_proxy import BenchmarkProxyServer, create_server

SEARCH = "/laoban-dict-v1-probe/_search?probe=true"


class EchoServer(ThreadingHTTPServer):
    request_queue_size = 128
    daemon_threads = True

    def __init__(self):
        self.seen = Counter()
        self.lock = threading.Lock()
        super().__init__(("127.0.0.1", 0), EchoHandler)

    def reset(self):
        with self.lock:
            self.seen.clear()

    def observed(self):
        with self.lock:
            return dict(self.seen)


class EchoHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    disable_nagle_algorithm = True

    def do_POST(self):
        data = self.rfile.read(int(self.headers["Content-Length"]))
        with self.server.lock:
            self.server.seen[data.decode()] += 1
        status = 404 if data == b"missing" else 200
        body = (
            b'{"error":{"type":"index_not_found_exception","index":"laoban-dict-v1-probe"}}'
            if status == 404
            else data
        )
        self.send_response(status)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_args):
        pass


@contextlib.contextmanager
def running(server):
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server
    finally:
        server.shutdown()
        server.server_close()
        thread.join(5)


@contextlib.contextmanager
def connection(port, timeout=5):
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=timeout)
    try:
        yield client
    finally:
        client.close()


def post(client, body=b'{"query":{}}'):
    client.request("POST", SEARCH, body=body)
    result = client.getresponse()
    return result, result.read()


class ProxyTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.mode = Path(temp.name) / "mode"
        self.mode.write_text("healthy", encoding="utf-8")
        self.stack = contextlib.ExitStack()
        self.addCleanup(self.stack.close)
        self.upstream = self.stack.enter_context(running(EchoServer()))
        self.proxy = self.stack.enter_context(
            running(create_server(self.mode, 0, self.upstream.server_port))
        )

    def test_http11_persistent_socket_and_status_passthrough(self):
        self.assertEqual(BenchmarkProxyServer.request_queue_size, 128)
        with connection(self.proxy.server_port) as client:
            client.request("GET", "/healthz")
            response = client.getresponse()
            self.assertEqual(response.status, 200)
            self.assertEqual(response.version, 11)
            self.assertEqual(json.loads(response.read()), {"status": "ready"})
            first_socket = client.sock
            for body in (b"first", b"second", b"missing", b"third"):
                response, actual = post(client, body)
                self.assertIs(client.sock, first_socket)
                if body == b"missing":
                    self.assertEqual(response.status, 404)
                    self.assertEqual(
                        json.loads(actual)["error"]["type"], "index_not_found_exception"
                    )
                else:
                    self.assertEqual(response.status, 200)
                    self.assertEqual(actual, body)
            self.assertEqual(self.upstream.observed(), dict.fromkeys(
                ("first", "second", "missing", "third"), 1
            ))

    def test_invalid_length_and_transfer_encoding_close_socket(self):
        for headers, status in (
            ({"Content-Length": "not-an-int"}, 400),
            ({"Content-Length": "1000001"}, 413),
            ({"Transfer-Encoding": "chunked"}, 400),
        ):
            with connection(self.proxy.server_port) as client:
                client.request("POST", SEARCH, headers=headers)
                response = client.getresponse()
                self.assertEqual(response.status, status)
                self.assertEqual(response.getheader("Connection"), "close")
                response.read()
        self.assertEqual(self.upstream.observed(), {})

    def test_transport_fault_is_real_disconnect_and_recovery_uses_new_connection(self):
        with connection(self.proxy.server_port) as client:
            self.assertEqual(post(client, b"before")[0].status, 200)
            self.mode.write_text("transport", encoding="utf-8")
            with self.assertRaises((OSError, http.client.HTTPException)):
                post(client, b"lost")
            self.mode.write_text("healthy", encoding="utf-8")
            self.assertEqual(post(client, b"after")[1], b"after")
        self.assertEqual(self.upstream.observed(), {"before": 1, "after": 1})

    def test_slow_fault_is_not_short_circuited(self):
        self.mode.write_text("slow", encoding="utf-8")
        start = time.monotonic()
        with connection(self.proxy.server_port) as client:
            self.assertEqual(post(client, b"slow")[1], b"slow")
        self.assertGreaterEqual(time.monotonic() - start, 2.5)
        self.assertEqual(self.upstream.observed(), {"slow": 1})

    def test_readiness_checks_mode_and_does_not_call_upstream(self):
        self.mode.write_text("invalid", encoding="utf-8")
        with connection(self.proxy.server_port) as client:
            client.request("GET", "/healthz")
            result = client.getresponse()
            self.assertEqual(result.status, 503)
            result.read()
        self.assertEqual(self.upstream.observed(), {})

    def test_java_shared_client_direct_legacy_and_corrected_proxy(self):
        workers, waves = 10, 120
        total = workers * waves
        expected = {
            json.dumps({"probe": i}, separators=(",", ":")): 1 for i in range(total)
        }
        source = Path(__file__).with_name("TransportProbe.java")
        with tempfile.TemporaryDirectory() as directory:
            subprocess.run(["javac", "-d", directory, str(source)], check=True)

            def probe(label, port, strict):
                self.upstream.reset()
                result = subprocess.run(
                    ["java", "-cp", directory, "TransportProbe", str(port),
                     str(workers), str(waves)],
                    capture_output=True,
                    text=True,
                    timeout=240,
                    check=False,
                )
                seen = self.upstream.observed()
                evidence = {
                    "route": label,
                    "exit": result.returncode,
                    "result": result.stdout.strip(),
                    "uniqueUpstream": len(seen),
                    "upstreamAttempts": sum(seen.values()),
                    "missing": len(set(expected) - set(seen)),
                    "duplicates": sum(max(0, count - 1) for count in seen.values()),
                    "errors": result.stderr.strip()[:2000],
                }
                print("R505_TRANSPORT_PROBE", json.dumps(evidence), flush=True)
                if strict:
                    self.assertEqual(result.returncode, 0, evidence)
                    self.assertEqual(seen, expected, evidence)

            probe("direct", self.upstream.server_port, True)
            legacy = os.environ.get("R505_LEGACY_PROXY")
            if legacy:
                # Exact old implementation, with only its loopback upstream port
                # substituted to avoid binding a real Elasticsearch or fixed port.
                old = Path(legacy).read_text(encoding="utf-8")
                anchor = 'HTTPConnection("127.0.0.1", 19210, timeout=5)'
                self.assertEqual(old.count(anchor), 1)
                old = old.replace(
                    anchor,
                    f'HTTPConnection("127.0.0.1", {self.upstream.server_port}, timeout=5)',
                )
                old_file = Path(directory) / "legacy.py"
                old_file.write_text(old, encoding="utf-8")
                with socket.socket() as sock:
                    sock.bind(("127.0.0.1", 0))
                    legacy_port = sock.getsockname()[1]
                with (Path(directory) / "legacy.log").open("w", encoding="utf-8") as log:
                    process = subprocess.Popen(
                        [sys.executable, str(old_file), "--mode-file", str(self.mode),
                         "--port", str(legacy_port)],
                        stdout=log,
                        stderr=log,
                    )
                    try:
                        for _ in range(100):
                            if process.poll() is not None:
                                self.fail("legacy proxy exited during startup")
                            try:
                                with socket.create_connection(("127.0.0.1", legacy_port), 0.1):
                                    break
                            except OSError:
                                time.sleep(0.05)
                        else:
                            self.fail("legacy proxy did not listen")
                        # A nondeterministic old failure is diagnostic, not a required outcome.
                        probe("legacy", legacy_port, False)
                    finally:
                        process.terminate()
                        try:
                            process.wait(5)
                        except subprocess.TimeoutExpired:
                            process.kill()
                            process.wait(5)
            else:
                print("R505_TRANSPORT_PROBE legacy=NOT_RUN", flush=True)
            probe("corrected", self.proxy.server_port, True)


if __name__ == "__main__":
    unittest.main()
