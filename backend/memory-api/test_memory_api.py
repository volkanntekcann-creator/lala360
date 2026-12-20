import uuid

from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.pool import StaticPool

from app.main import Base, create_app


def client_for(user="volkan", engine=None):
    engine = engine or create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    Base.metadata.create_all(engine)
    app = create_app(api_token="test-secret", user_id=user, engine_override=engine)
    return TestClient(app)


def test_manual_memory_crud_and_timestamps():
    client = client_for()
    headers = {"Authorization": "Bearer test-secret"}

    created = client.post("/memories", headers=headers, json={
        "content": '{"title":"Bade","detail":"Doğum günü 5 Mayıs"}',
        "type": "manual",
    })
    assert created.status_code == 201
    item = created.json()
    assert item["content"].startswith('{"title"')
    assert item["type"] == "manual"
    assert item["id"]
    assert item["created_at"] == item["updated_at"]

    listed = client.get("/memories", headers=headers)
    assert listed.status_code == 200
    assert len(listed.json()) == 1

    changed = client.put(f"/memories/{item['id']}", headers=headers, json={
        "content": '{"title":"Bade","detail":"Güncellendi"}',
        "type": "manual",
    })
    assert changed.status_code == 200
    assert "Güncellendi" in changed.json()["content"]
    assert changed.json()["updated_at"] >= item["updated_at"]

    deleted = client.delete(f"/memories/{item['id']}", headers=headers)
    assert deleted.status_code == 204
    assert client.get("/memories", headers=headers).json() == []


def test_auth_and_user_isolation():
    shared_engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    Base.metadata.create_all(shared_engine)
    owner = client_for("owner", shared_engine)
    outsider = client_for("outsider", shared_engine)
    created = owner.post("/memories", headers={"Authorization":"Bearer test-secret"},
                         json={"content":"private note"})
    assert created.status_code == 201
    assert outsider.get("/memories", headers={"Authorization":"Bearer test-secret"}).json() == []
    assert owner.get("/memories").status_code == 401


def test_validation_and_missing_record():
    client = client_for()
    headers = {"Authorization":"Bearer test-secret"}
    assert client.post("/memories", headers=headers, json={"content":" "}).status_code == 422
    assert client.delete(f"/memories/{uuid.uuid4()}", headers=headers).status_code == 404



def test_postgresql_roundtrip_when_configured():
    import os
    import pytest
    from sqlalchemy import create_engine

    database_url = os.getenv("LALA_TEST_DATABASE_URL")
    if not database_url:
        pytest.skip("PostgreSQL integration URL not configured")
    engine = create_engine(database_url, pool_pre_ping=True)
    try:
        Base.metadata.create_all(engine)
        client = client_for("postgres-ci", engine)
        headers = {"Authorization": "Bearer test-secret"}
        created = client.post("/memories", headers=headers, json={"content": "postgres roundtrip"})
        assert created.status_code == 201
        memory_id = created.json()["id"]
        assert client.get("/memories", headers=headers).json()[0]["id"] == memory_id
        assert client.delete(f"/memories/{memory_id}", headers=headers).status_code == 204
    finally:
        Base.metadata.drop_all(engine)
        engine.dispose()
