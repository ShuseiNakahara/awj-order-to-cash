import os
from pathlib import Path

import pytest

from o2c import Config, O2CClient


@pytest.fixture(autouse=True)
def isolated(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    for name in [n for n in os.environ if n.startswith("O2C_")]:
        monkeypatch.delenv(name)
    monkeypatch.setenv("O2C_CONFIG_FILE", str(tmp_path / "o2ccfg"))


def write_file(tmp_path: Path) -> None:
    (tmp_path / "o2ccfg").write_text(
        "[DEFAULT]\ntoken = default-token\n"
        "[ci]\napi_url = http://ci/\nclient_id = ci\nclient_secret = 100%%secret\n",
        encoding="utf-8",
    )


def test_arguments_win_over_the_environment(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("O2C_CLIENT_ID", "from-env")
    monkeypatch.setenv("O2C_CLIENT_SECRET", "env-secret")
    cfg = Config(client_id="from-argument")
    assert (cfg.client_id, cfg.client_secret) == ("from-argument", "env-secret")


def test_the_file_is_skipped_when_the_environment_has_credentials(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    write_file(tmp_path)
    assert Config().token == "default-token"
    monkeypatch.setenv("O2C_CLIENT_ID", "x")
    assert Config().token is None


def test_a_profile_does_not_inherit_from_default(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    write_file(tmp_path)
    monkeypatch.setenv("O2C_CONFIG_PROFILE", "ci")
    cfg = Config()
    assert (cfg.api_url, cfg.token) == ("http://ci", None)
    assert cfg.client_secret == "100%%secret"
    with pytest.raises(ValueError, match="no profile named missing"):
        Config(profile="missing")


def test_ambiguous_credentials_are_rejected_unless_auth_type_is_set() -> None:
    with pytest.raises(ValueError, match="oauth and token") as e:
        Config(token="t-value", client_id="c", client_secret="s-value")
    assert "t-value" not in str(e.value) and "s-value" not in str(e.value)
    cfg = Config(token="t", client_id="c", client_secret="s", auth_type="oauth-m2m")
    assert cfg.auth_type == "oauth-m2m"


def test_incomplete_or_unknown_credentials_are_rejected() -> None:
    match = "cannot configure credentials"
    with pytest.raises(ValueError, match=match):
        O2CClient()
    with pytest.raises(ValueError, match=match):
        O2CClient(client_id="c", client_secret="")
    with pytest.raises(ValueError, match=match):
        O2CClient(token="t", auth_type="basic")
    with pytest.raises(TypeError, match="unknown options: tokn"):
        O2CClient(tokn="t")
