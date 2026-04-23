# Munchr

Web-first meal planner: a Vite + TypeScript UI talks to a Kotlin ([Ktor](https://ktor.io/)) API. Cookbook PDFs live in GCS, text is chunked and embedded into Postgres with [pgvector](https://github.com/pgvector/pgvector), and a weekly plan is produced via retrieval + a Gemini-style JSON planner (Vertex when configured, or a local fake mode for learning the flow).

## Prerequisites

- JDK 21+ for Gradle (toolchain auto-downloads JDK 21 via the Foojay resolver), or use Docker for the API.
- Node 20+ for the web app.
- Docker (optional) for Postgres.

## Run Postgres locally

```bash
docker compose up -d
```

Default JDBC URL (matches [api/src/main/kotlin/com/munchr/config/AppConfig.kt](api/src/main/kotlin/com/munchr/config/AppConfig.kt) defaults):

`jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr`

## Run the API

From `api/`:

```bash
export JDBC_URL='jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr'
export USE_FAKE_AI=true
export ENABLE_DEV_BOOTSTRAP=true
./gradlew run
```

- `USE_FAKE_AI=true` — deterministic fake embeddings + a canned JSON meal plan (no GCP bill).
- `ENABLE_DEV_BOOTSTRAP=true` — exposes `POST /dev/bootstrap-demo` which inserts sample cookbook chunks so vector search works without GCS.

With real GCP (Document AI, GCS, Vertex), unset `USE_FAKE_AI` and configure:

| Variable | Purpose |
| --- | --- |
| `GCP_PROJECT_ID` | GCP project |
| `GCP_LOCATION` | e.g. `us-central1` |
| `DOCUMENT_AI_PROCESSOR_NAME` | Full processor resource for scanned PDFs |
| `VERTEX_EMBEDDING_MODEL` | Default `publishers/google/models/text-embedding-004` |
| `VERTEX_GEMINI_MODEL` | Default `publishers/google/models/gemini-1.5-flash-002` |

Application Default Credentials must be available to the process (`gcloud auth application-default login` locally, or a service account on Cloud Run).

## Run the web UI

From `web/`:

```bash
npm install
npm run dev
```

The dev server proxies `/api/*` to `http://127.0.0.1:8080` (see [web/vite.config.ts](web/vite.config.ts)).

## HTTP API (summary)

| Method | Path | Description |
| --- | --- | --- |
| GET | `/health` | Liveness |
| POST | `/sessions` | Create session |
| POST | `/sessions/{id}/answers` | Save JSON answers + preference embedding |
| POST | `/sessions/{id}/plans` | Retrieve chunks + generate weekly JSON plan |
| GET | `/sessions/{id}/plans/latest` | Last stored plan |
| POST | `/cookbooks` | Register `{ "title", "gcsUri" }` |
| POST | `/cookbooks/{id}/ingest` | GCS download → OCR (Document AI if configured) → chunk → embed → pgvector |
| POST | `/dev/bootstrap-demo` | Only when fake AI + `ENABLE_DEV_BOOTSTRAP` |

## Container / Cloud Run

[api/Dockerfile](api/Dockerfile) builds with Gradle inside the image and runs the `installDist` entrypoint. Set `PORT` and `JDBC_URL` for your managed Postgres (for example Cloud SQL with the pgvector extension).

## License

See [LICENSE](LICENSE).
