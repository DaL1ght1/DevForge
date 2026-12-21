from alembic import command
from alembic.config import Config
from alembic.script import ScriptDirectory


def test_migrations_have_a_single_head() -> None:
    assert ScriptDirectory.from_config(Config("alembic.ini")).get_heads() == ["0001"]


def test_migrations_render_as_sql(capsys) -> None:
    command.upgrade(Config("alembic.ini"), "head", sql=True)

    assert "CREATE TABLE example_item" in capsys.readouterr().out
