"""人がブラウザでログインする認証方式 (認可コードグラントと PKCE。docs/auth.md)。"""

from __future__ import annotations

import base64
import hashlib
import os
import queue
import secrets
import sys
import tempfile
import threading
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlsplit

import httpx

from o2c.oauth import AuthorizationServer, Grant, InvalidGrant
from o2c.transport import AuthenticationError

LOGIN_TIMEOUT = 300


class ExternalBrowser:
    """ログイン後は、保存したリフレッシュトークンでアクセストークンを取得する。"""

    def __init__(
        self, discovery_url: str, client_id: str, scopes: str | None, http: httpx.Client
    ) -> None:
        self._server = AuthorizationServer(discovery_url, http)
        self._client_id = client_id
        self._scopes = scopes
        key = f"{discovery_url}\n{client_id}\n{scopes or ''}"
        name = hashlib.sha256(key.encode()).hexdigest()
        self._path = Path("~/.o2c").expanduser() / name

    def fetch(self) -> Grant:
        grant = self._refresh() or self._login()
        self._save(grant)
        return grant

    def _refresh(self) -> Grant | None:
        """保存したトークンがない場合と、Keycloak のセッションが終了していた場合は None を返す。"""
        if not self._path.exists():
            return None
        try:
            return self._server.grant(
                lambda: {
                    "grant_type": "refresh_token",
                    "client_id": self._client_id,
                    "refresh_token": self._path.read_text(encoding="utf-8"),
                }
            )
        except InvalidGrant:
            return None

    def _login(self) -> Grant:
        verifier = secrets.token_urlsafe(32)
        digest = hashlib.sha256(verifier.encode()).digest()
        challenge = base64.urlsafe_b64encode(digest).rstrip(b"=").decode()
        state = secrets.token_urlsafe(32)
        answers: queue.Queue[dict[str, str]] = queue.Queue()

        class Callback(BaseHTTPRequestHandler):
            def do_GET(self) -> None:
                url = urlsplit(self.path)
                answer = {k: v[0] for k, v in parse_qs(url.query).items()}
                # 自分が始めたログインの応答だけを受け付け、ほかのページからの要求では終了しない
                expected = url.path == "/callback" and secrets.compare_digest(
                    answer.get("state", "").encode(), state.encode()
                )
                text = "Return to the terminal." if expected else "Not found."
                # send_response は、認可コードを含む URL をログに出力するため使用しない
                self.send_response_only(200 if expected else 404)
                self.send_header("Content-Type", "text/plain")
                self.end_headers()
                self.wfile.write(text.encode())
                if expected:
                    answers.put(answer)

        # 外部から接続できないように 127.0.0.1 だけで待ち受け、空いているポートを使用する
        with ThreadingHTTPServer(("127.0.0.1", 0), Callback) as server:
            redirect_uri = f"http://127.0.0.1:{server.server_port}/callback"
            query = {
                "response_type": "code",
                "client_id": self._client_id,
                "redirect_uri": redirect_uri,
                "state": state,
                "code_challenge": challenge,
                "code_challenge_method": "S256",
            }
            if self._scopes is not None:
                query["scope"] = self._scopes
            url = (
                f"{self._server.metadata('authorization_endpoint')}?{urlencode(query)}"
            )
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                print(f"Log in with your browser: {url}", file=sys.stderr)
                webbrowser.open(url)
                answer = answers.get(timeout=LOGIN_TIMEOUT)
            except queue.Empty:
                raise AuthenticationError(
                    f"no login within {LOGIN_TIMEOUT} seconds"
                ) from None
            finally:
                server.shutdown()

        if "code" not in answer:
            reason = answer.get("error_description", answer.get("error"))
            raise AuthenticationError(f"login failed: {reason}")
        return self._server.grant(
            lambda: {
                "grant_type": "authorization_code",
                "client_id": self._client_id,
                "code": answer["code"],
                "redirect_uri": redirect_uri,
                "code_verifier": verifier,
            }
        )

    def _save(self, grant: Grant) -> None:
        """本人だけが読めるファイルに保存する。書き込み中のファイルを、ほかのプロセスに読ませない。"""
        self._path.parent.mkdir(mode=0o700, exist_ok=True)
        fd, temporary = tempfile.mkstemp(dir=self._path.parent)  # 権限は 0600 になる
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(grant["refresh_token"])
        Path(temporary).replace(self._path)
