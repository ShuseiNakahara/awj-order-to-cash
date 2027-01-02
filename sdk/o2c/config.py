"""接続先と認証情報の解決。Databricks unified authentication の規則に従う (docs/auth.md)。

1. 引数、環境変数、設定ファイルの順に値を集める。先に決まった値は上書きしない。
2. 複数の認証方式の値があり、auth_type の指定がない場合はエラーにする。
"""

from __future__ import annotations

import configparser
import os
from pathlib import Path
from typing import NamedTuple


class _Attribute(NamedTuple):
    env: str
    auth: str | None = None  # この値を使用する認証方式の系統
    sensitive: bool = False


_ATTRIBUTES = {
    "api_url": _Attribute("O2C_API_URL"),
    "discovery_url": _Attribute("O2C_DISCOVERY_URL"),
    "token": _Attribute("O2C_TOKEN", auth="token", sensitive=True),
    "client_id": _Attribute("O2C_CLIENT_ID", auth="oauth"),
    "client_secret": _Attribute("O2C_CLIENT_SECRET", auth="oauth", sensitive=True),
    "scopes": _Attribute("O2C_SCOPES"),
    "auth_type": _Attribute("O2C_AUTH_TYPE"),
    "profile": _Attribute("O2C_CONFIG_PROFILE"),
    "config_file": _Attribute("O2C_CONFIG_FILE"),
}


class Config:
    def __init__(
        self,
        *,
        api_url: str | None = None,
        discovery_url: str | None = None,
        token: str | None = None,
        client_id: str | None = None,
        client_secret: str | None = None,
        scopes: str | None = None,
        auth_type: str | None = None,
        profile: str | None = None,
        config_file: str | None = None,
    ) -> None:
        arguments = {
            "api_url": api_url,
            "discovery_url": discovery_url,
            "token": token,
            "client_id": client_id,
            "client_secret": client_secret,
            "scopes": scopes,
            "auth_type": auth_type,
            "profile": profile,
            "config_file": config_file,
        }
        # 空文字列は、環境変数と設定ファイルでも未設定として扱う
        self._values = {k: v for k, v in arguments.items() if v is not None and v != ""}
        self._load_environment()
        self._load_file()
        self._reject_ambiguous_auth()

        self.api_url = self._values.get(
            "api_url", "http://localhost:8080/api/v1"
        ).rstrip("/")
        self.discovery_url = self._values.get(
            "discovery_url",
            "http://localhost:8180/realms/awj/.well-known/openid-configuration",
        )
        self.token = self._values.get("token")
        self.client_id = self._values.get("client_id")
        self.client_secret = self._values.get("client_secret")
        self.scopes = self._values.get("scopes")
        self.auth_type = self._values.get("auth_type")

    def _load_environment(self) -> None:
        for name, attribute in _ATTRIBUTES.items():
            value = os.environ.get(attribute.env, "")
            if value != "":
                self._values.setdefault(name, value)

    def _load_file(self) -> None:
        profile = self._values.get("profile")
        if profile is None and ("api_url" in self._values or self._auth_methods()):
            return  # 接続先や認証情報が決まっている場合に、別の環境の値を混ぜない
        path = Path(self._values.get("config_file", "~/.o2ccfg")).expanduser()
        # DEFAULT も通常の節として読み、その値がほかのプロファイルに継承されないようにする
        parser = configparser.ConfigParser(default_section="", interpolation=None)
        parser.read(path, encoding="utf-8")
        section = "DEFAULT" if profile is None else profile
        if not parser.has_section(section):
            if profile is not None:
                raise ValueError(f"{path} has no profile named {profile}")
            return
        for name, value in parser.items(section):
            if name not in _ATTRIBUTES:
                raise ValueError(f"{path} [{section}] has an unknown key: {name}")
            if value != "":
                self._values.setdefault(name, value)

    def _auth_methods(self) -> set[str]:
        return {
            attribute.auth
            for name, attribute in _ATTRIBUTES.items()
            if attribute.auth is not None and name in self._values
        }

    def _reject_ambiguous_auth(self) -> None:
        methods = self._auth_methods()
        if len(methods) > 1 and "auth_type" not in self._values:
            raise ValueError(
                f"more than one authentication method is configured: "
                f"{' and '.join(sorted(methods))}; set auth_type to choose one. {self.describe()}"
            )

    def describe(self) -> str:
        """設定された値の一覧。シークレットは伏せる。"""
        shown = (
            f"{name}={'***' if _ATTRIBUTES[name].sensitive else value}"
            for name, value in self._values.items()
        )
        return f"Config({', '.join(shown)})"
