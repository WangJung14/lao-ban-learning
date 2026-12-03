"""Real API smoke test, invoked only against the disposable CI database."""

import os
import tempfile
from pathlib import Path
from uuid import uuid4

from laoban_pipeline.checkpoint import Checkpoint
from laoban_pipeline.cli import main
from laoban_pipeline.client import BackendClient
from laoban_pipeline.media.hybrid.client import MediaClient

from character_backend_smoke import character_smoke
from hybrid_backend_smoke import hybrid_smoke

FIXTURES = Path(__file__).resolve().parent / "fixtures"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def create_target(client: BackendClient) -> tuple[str, str, str]:
    suffix = uuid4().hex[:8].upper()
    curriculum = client.request(
        "POST",
        "/api/v1/admin/curriculums",
        expected=201,
        json={"code": "CI_" + suffix, "name": "Synthetic " + suffix, "version": "1"},
    )
    level = client.request(
        "POST",
        "/api/v1/admin/levels",
        expected=201,
        json={
            "curriculumId": curriculum["id"],
            "code": "HSK1",
            "name": "Synthetic HSK",
            "sortOrder": 1,
        },
    )
    topic = client.request(
        "POST",
        "/api/v1/admin/topics",
        expected=201,
        json={
            "levelId": level["id"],
            "draftId": level["draftId"],
            "code": "GREETINGS",
            "name": "Greetings",
            "sortOrder": 1,
        },
    )
    return level["id"], level["draftId"], topic["id"]


def smoke() -> None:
    base_url = "http://127.0.0.1:18080"
    with MediaClient(base_url) as client, tempfile.TemporaryDirectory() as folder:
        client.login(
            os.environ["LAOBAN_ADMIN_EMAIL"],
            os.environ["LAOBAN_ADMIN_PASSWORD"],
        )
        level, draft, topic = create_target(client)
        root = Path(folder)
        output = root / "prepared.json"
        state = root / "state.sqlite"
        options = [
            "--base-url",
            base_url,
            "--checkpoint",
            str(state),
            "--yes",
        ]
        require(
            main(
                [
                    "prepare",
                    "--input",
                    str(FIXTURES / "synthetic_words.json"),
                    "--topics",
                    str(FIXTURES / "synthetic_topics.json"),
                    "--output",
                    str(output),
                ]
            )
            == 0,
            "Prepare failed",
        )
        require(
            main(
                [
                    "import",
                    "--input",
                    str(output),
                    "--level-id",
                    level,
                    "--draft-id",
                    draft,
                    "--source",
                    "synthetic-ci",
                    "--license-reference",
                    "internal-demo",
                    "--confirm-license",
                    "--batch-size",
                    "1",
                    *options,
                ]
            )
            == 0,
            "Import failed",
        )
        with Checkpoint(state) as store:
            rows = store.connection.execute("SELECT id FROM runs").fetchall()
            require(len(rows) == 1, "Expected exactly one run")
            run_id = rows[0]["id"]
            batches = store.batches(run_id)
            require(len(batches) == 2, "Expected two batches")
            require(
                all(batch.status == "COMPLETED" for batch in batches),
                "Expected completed batches",
            )

        require(
            main(["resume", "--run-id", run_id, *options]) == 0,
            "Resume failed",
        )
        require(
            main(["source-map", "--run-id", run_id, *options]) == 0,
            "Source mapping export failed",
        )
        import json

        mappings = json.loads(
            (root / "reports" / run_id / "source-mappings.json").read_text(
                encoding="utf-8"
            )
        )
        require(mappings["count"] == 2, "Expected two source mappings")
        require(
            {row["sourceId"] for row in mappings["items"]} == {"1", "2"},
            "Unexpected source IDs",
        )
        words = list(client.pages("/api/v1/admin/words", {"draftId": draft}))
        require(
            {row["wordId"] for row in mappings["items"]}
            == {word["id"] for word in words},
            "Source mapping UUIDs differ from committed vocabulary",
        )
        require(len(words) == 2, "Expected exactly two committed words")
        require(
            {word["hanzi"] for word in words} == {"你好", "谢谢"},
            "Unexpected words",
        )
        for word in words:
            require(word["topicIds"] == [topic], "Topic mapping failed")
            response = client.http.get("/api/v1/words/" + word["id"])
            require(response.status_code == 404, "Draft word leaked to public")
        logs = list(
            client.pages(
                "/api/v1/admin/audit-logs",
                {"action": "IMPORT_COMPLETED"},
            )
        )
        ids = {batch.job_id for batch in batches}
        require(
            ids <= {entry["entityId"] for entry in logs},
            "Import audit records missing",
        )
        hybrid_smoke(
            client,
            root,
            output,
            root / "reports" / run_id / "source-mappings.json",
            level,
            draft,
        )
        character_smoke(
            root,
            output,
            root / "reports" / run_id / "source-mappings.json",
            level,
            draft,
            base_url,
        )
    print(
        "REAL BACKEND SMOKE PASSED: two batches, resume, topics, audit, draft isolation"
    )


if __name__ == "__main__":
    smoke()
