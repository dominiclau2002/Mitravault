from __future__ import annotations

import json
import os
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse

from dotenv import load_dotenv

from handler import handler as lambda_handler


def _cors_headers() -> dict[str, str]:
    # Restrict CORS to configured frontend origin(s), defaulting to local Vite.
    origin = os.environ.get("CORS_ALLOW_ORIGIN", "http://localhost:5173")
    return {
        "Access-Control-Allow-Origin": origin,
        "Access-Control-Allow-Methods": "GET,DELETE,OPTIONS",
        "Access-Control-Allow-Headers": "Authorization,Content-Type,Accept",
        "Access-Control-Max-Age": "600",
        "Vary": "Origin",
    }


class AuditQueryHandler(BaseHTTPRequestHandler):
    server_version = ""
    sys_version = ""

    def version_string(self) -> str:
        # Prevent leaking Python/http.server version details via Server header.
        return ""

    @staticmethod
    def _security_headers() -> dict[str, str]:
        return {
            "X-Content-Type-Options": "nosniff",
            "Cross-Origin-Resource-Policy": "same-origin",
        }

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        for k, v in _cors_headers().items():
            self.send_header(k, v)
        for k, v in self._security_headers().items():
            self.send_header(k, v)
        self.end_headers()

    def _dispatch(self, method: str) -> None:
        parsed = urlparse(self.path)
        query = {k: v[0] for k, v in parse_qs(parsed.query).items()}

        # Build a minimal ALB-Lambda-like event.
        event = {
            "httpMethod": method,
            "path": parsed.path,
            "queryStringParameters": query or None,
            "headers": {k: v for k, v in self.headers.items()},
        }

        resp = lambda_handler(event, None) or {}
        status = int(resp.get("statusCode", 500))
        body = resp.get("body", "")
        headers = resp.get("headers") or {}

        self.send_response(status)
        # Lambda headers first, then ensure CORS is present for dev.
        for k, v in headers.items():
            self.send_header(k, v)
        for k, v in _cors_headers().items():
            if k not in headers:
                self.send_header(k, v)
        for k, v in self._security_headers().items():
            if k not in headers:
                self.send_header(k, v)
        self.end_headers()

        if isinstance(body, (dict, list)):
            body = json.dumps(body)
        if body is None:
            body = ""
        self.wfile.write(body.encode("utf-8"))

    def do_GET(self) -> None:
        self._dispatch("GET")

    def do_DELETE(self) -> None:
        self._dispatch("DELETE")

    def log_message(self, fmt: str, *args) -> None:
        # Quiet default HTTPServer logging.
        return


def main() -> None:
    # Load local env overrides (non-fatal if missing).
    load_dotenv(".env")
    load_dotenv(".env.local")

    host = os.environ.get("HOST", "127.0.0.1")
    port = int(os.environ.get("PORT", "9000"))
    httpd = HTTPServer((host, port), AuditQueryHandler)
    print(f"audit-query local server listening on http://{host}:{port}")
    httpd.serve_forever()


if __name__ == "__main__":
    main()

