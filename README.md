# Munchr

Web-first meal planner: a Vite + TypeScript UI talks to a Kotlin ([Ktor](https://ktor.io/)) API. Cookbook PDFs live in GCS, text is chunked and embedded into Postgres with [pgvector](https://github.com/pgvector/pgvector), and a weekly plan is produced via retrieval + an LLM planner. Three AI backends are supported: **fake** (offline stubs), **ollama** (fully local), and **vertex** (Google Cloud).

## Prerequisites

- JDK 21+ for Gradle (toolchain auto-downloads JDK 21 via the Foojay resolver), or use Docker for the API.
- Node 20+ for the web app.
- Docker for Postgres.
- [Ollama](https://ollama.com) — only for the `ollama` backend (see below).

## Run Postgres locally

```bash
docker compose up -d
```

Default JDBC URL (matches [api/src/main/kotlin/com/munchr/config/AppConfig.kt](api/src/main/kotlin/com/munchr/config/AppConfig.kt) defaults):

`jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr`

## AI backends

The `AI_BACKEND` environment variable selects the stack (falls back to `USE_FAKE_AI` for backward compatibility).

| `AI_BACKEND` | Embeddings | Planner | External deps |
| --- | --- | --- | --- |
| `fake` (default) | Deterministic random vectors | Canned JSON | None |
| `ollama` | Local Ollama model | Local Ollama model | Ollama running on `localhost:11434` |
| `vertex` | Vertex AI `text-embedding-004` | Vertex AI Gemini | GCP project + ADC |

---

## Run fully locally with Ollama (recommended first-pass)

> **Embedding dimension note**: the schema fixes vectors at **768 dimensions**. `nomic-embed-text` produces exactly 768 — do not swap to a 384- or 1024-dim model without a DB migration.

### 1 — Install and start Ollama

Download from [ollama.com](https://ollama.com/download) then:

```bash
ollama serve   # starts the API on http://127.0.0.1:11434
```

### 2 — Pull the required models

```bash
# 768-dim embedding model — required for pgvector search
ollama pull nomic-embed-text

# Chat / planning model
ollama pull qwen3.5
```

First pulls may take a few minutes depending on your connection.

### 3 — Start Postgres

```bash
docker compose up -d
```

### 4 — Run the API

From `api/`:

```bash
export JDBC_URL='jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr'
export AI_BACKEND=ollama
export ENABLE_DEV_BOOTSTRAP=true
./gradlew run
```

Optional overrides (defaults shown):

| Variable | Default | Purpose |
| --- | --- | --- |
| `OLLAMA_BASE_URL` | `http://127.0.0.1:11434` | Ollama API base URL |
| `OLLAMA_EMBED_MODEL` | `nomic-embed-text` | Embedding model (must produce 768-dim vectors) |
| `OLLAMA_CHAT_MODEL` | `qwen3.5` | Chat / planning model |

### 5 — Seed sample cookbook chunks

```bash
curl -s -X POST http://127.0.0.1:8080/dev/bootstrap-demo | jq .
```

This inserts three sample recipes and runs real embeddings through Ollama so vector search works immediately, without needing to ingest a PDF.

### 6 — Run the web UI

From `web/`:

```bash
npm install
npm run dev
```

Open **http://localhost:5173** — the Vite dev server proxies `/api/*` to the Ktor API.

---

## Run with fake stubs (no external calls)

From `api/`:

```bash
export USE_FAKE_AI=true
export ENABLE_DEV_BOOTSTRAP=true
./gradlew run
```

- `USE_FAKE_AI=true` — equivalent to `AI_BACKEND=fake`.
- Embeddings are deterministic random vectors; the plan is a hard-coded JSON response.
- Useful for front-end development or CI where no model is available.

---

## Run with Google Cloud Vertex AI

Unset `AI_BACKEND` (or set it to `vertex`) and configure:

| Variable | Purpose |
| --- | --- |
| `GCP_PROJECT_ID` | GCP project |
| `GCP_LOCATION` | e.g. `us-central1` |
| `DOCUMENT_AI_PROCESSOR_NAME` | Full processor resource for scanned PDFs |
| `VERTEX_EMBEDDING_MODEL` | Default `publishers/google/models/text-embedding-004` |
| `VERTEX_GEMINI_MODEL` | Default `publishers/google/models/gemini-1.5-flash-002` |

Application Default Credentials must be available (`gcloud auth application-default login` locally, or a service account on Cloud Run).

---

## HTTP API (summary)

| Method | Path | Description |
| --- | --- | --- |
| GET | `/health` | Liveness |
| POST | `/sessions` | Create session |
| POST | `/sessions/{id}/answers` | Save JSON answers + preference embedding |
| POST | `/sessions/{id}/plans` | Retrieve chunks + generate weekly JSON plan |
| GET | `/sessions/{id}/plans/latest` | Last stored plan |
| POST | `/cookbooks` | Register `{ "title", "gcsUri" }` |
| POST | `/cookbooks/{id}/ingest` | GCS download → OCR → chunk → embed → pgvector |
| POST | `/dev/bootstrap-demo` | Available when `AI_BACKEND=fake\|ollama` + `ENABLE_DEV_BOOTSTRAP=true` |

## Container / Cloud Run

[api/Dockerfile](api/Dockerfile) builds with Gradle inside the image and runs the `installDist` entrypoint. Set `PORT`, `JDBC_URL`, and `AI_BACKEND` for your managed Postgres and chosen AI stack.

## License

See [LICENSE](LICENSE).
