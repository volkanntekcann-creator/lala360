# Lala360 Memory API

A small FastAPI service backed by PostgreSQL. It stores only manually created memories; automatic extraction is intentionally out of scope.

## Data model

One `memories` table:
- `id`: UUID string primary key
- `user_id`: owner key (indexed)
- `content`: UTF-8 text (the Android client stores its title/detail JSON here)
- `type`: e.g. `manual`
- `created_at`, `updated_at`: UTC timestamps

## Run

Python 3.12+ and PostgreSQL 14+.

```bash
cd backend/memory-api
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
export DATABASE_URL='postgresql+psycopg://lala:password@localhost:5432/lala360'
export LALA_MEMORY_API_TOKEN='a-long-random-secret'
export LALA_MEMORY_USER_ID='primary-user'
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

The API creates the table at startup. For production, terminate TLS at the hosting ingress and restrict database network access. Never commit real credentials.

## API

All routes except `GET /health` require `Authorization: Bearer <LALA_MEMORY_API_TOKEN>`.

- `GET /memories`
- `POST /memories` JSON: `{"content":"...","type":"manual"}`
- `PUT /memories/{id}` JSON: `{"content":"...","type":"manual"}`
- `DELETE /memories/{id}`

Rows are always scoped to the configured `LALA_MEMORY_USER_ID`; a caller cannot choose another owner in the request. This initial deployment is a single-user service. Multi-user public operation requires per-user authentication and token-to-user mapping before launch.

## Tests

```bash
pip install -r requirements.txt
pytest -q
```

Tests use in-memory SQLite to validate API behavior without requiring a PostgreSQL server. Production SQL dialect is PostgreSQL via psycopg.
