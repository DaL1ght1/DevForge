from pathlib import Path

import pytest

from config.database import database_config


def test_without_a_url_it_uses_sqlite() -> None:
    config = database_config(None, Path("/app"))

    assert config["ENGINE"] == "django.db.backends.sqlite3"


@pytest.mark.parametrize(
    ("url", "engine"),
    [
        ("postgres://app:s%40cret@db:5432/orders", "django.db.backends.postgresql"),
        ("mysql://app:s%40cret@db:5432/orders", "django.db.backends.mysql"),
    ],
)
def test_urls_are_parsed(url: str, engine: str) -> None:
    config = database_config(url, Path("/app"))

    assert config["ENGINE"] == engine
    assert (config["HOST"], config["PORT"], config["NAME"]) == ("db", "5432", "orders")
    assert (config["USER"], config["PASSWORD"]) == ("app", "s@cret")


def test_unknown_schemes_are_rejected() -> None:
    with pytest.raises(ValueError):
        database_config("oracle://db/x", Path("/app"))
