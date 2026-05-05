# Munchr

Web-first meal planner. A Vite + TypeScript frontend talks to a Kotlin ([Ktor](https://ktor.io/)) API. Cookbook PDFs are chunked and embedded into Postgres with [pgvector](https://github.com/pgvector/pgvector), and a weekly plan is generated via retrieval + an LLM planner.

Three AI backends are supported: **fake** (offline stubs), **ollama** (fully local), and **vertex** (Google Cloud).

---

## Quick start (Ollama — fully local)

```bash
# 1. Start Postgres
docker compose up -d

# 2. Start Ollama and pull models (once)
ollama serve
ollama pull nomic-embed-text
ollama pull qwen3.5:4b

# 3. Start the API (from api/)
export JDBC_URL='jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr'
export AI_BACKEND=ollama
export ENABLE_DEV_BOOTSTRAP=true
export OLLAMA_CHAT_MODEL=qwen3.5:4b
./gradlew run

# 4. Seed sample recipes (new terminal)
curl -s -X POST http://127.0.0.1:8080/dev/bootstrap-demo | jq .

# 5. Start the frontend (from web/)
npm install
npm run dev
```

Open **http://localhost:5173**.

---

## Prerequisites

| Tool | Version | Notes |
| --- | --- | --- |
| Docker | any recent | runs Postgres via `docker compose` |
| JDK 21+ | 21+ | Gradle toolchain auto-downloads if missing |
| Node | 20+ | for the Vite frontend |
| [Ollama](https://ollama.com) | any recent | only required for the `ollama` backend |

---

## Services

| Service | Default address | How to start |
| --- | --- | --- |
| Postgres | `localhost:5432` | `docker compose up -d` |
| Ktor API | `http://localhost:8080` | `./gradlew run` in `api/` |
| Vite frontend | `http://localhost:5173` | `npm run dev` in `web/` |
| Ollama | `http://localhost:11434` | `ollama serve` |

The Vite dev server proxies requests prefixed with `/api` to the Ktor backend — no CORS config needed locally.

---

## Step-by-step setup

### 1. Start Postgres

```bash
docker compose up -d
```

This starts `pgvector/pgvector:pg16` with:

- **DB:** `munchr`
- **User / password:** `munchr` / `munchr`
- **Port:** `5432`

Data is persisted in the `munchr_pg` Docker volume.

### 2. Install and start Ollama

Download from [ollama.com](https://ollama.com/download), then:

```bash
ollama serve
```

Pull the two models Munchr needs:

```bash
# 768-dim embedding model — required, do not swap without a DB migration
ollama pull nomic-embed-text

# Chat / planning model (4b is a good speed/quality trade-off)
ollama pull qwen3.5:4b
```

> **Embedding dimension**: the schema fixes vectors at **768 dimensions**. `nomic-embed-text` produces exactly 768 — swapping to a 384- or 1024-dim model requires a DB migration.

### 3. Run the API

From the `api/` directory:

```bash
export JDBC_URL='jdbc:postgresql://localhost:5432/munchr?user=munchr&password=munchr'
export AI_BACKEND=ollama
export ENABLE_DEV_BOOTSTRAP=true
export OLLAMA_CHAT_MODEL=qwen3.5:4b
./gradlew run
```

The API is ready when you see:

```
Application started in X.XXX seconds.
```

**Optional environment variables** (defaults shown):

| Variable | Default | Purpose |
| --- | --- | --- |
| `OLLAMA_BASE_URL` | `http://127.0.0.1:11434` | Ollama API base URL |
| `OLLAMA_EMBED_MODEL` | `nomic-embed-text` | Embedding model (must be 768-dim) |
| `OLLAMA_CHAT_MODEL` | `qwen3.5` | Chat / planning model |

### 4. Seed sample data

In a second terminal, once the API is running:

```bash
curl -s -X POST http://127.0.0.1:8080/dev/bootstrap-demo | jq .
```

This inserts three sample recipes and runs real embeddings so vector search works immediately — no PDF ingestion required.

Only available when `ENABLE_DEV_BOOTSTRAP=true`.

### 5. Run the frontend

From the `web/` directory:

```bash
npm install   # first time only
npm run dev
```

Open **http://localhost:5173**.

---

## AI backends

| `AI_BACKEND` | Embeddings | Planner | External deps |
| --- | --- | --- | --- |
| `fake` (default) | Deterministic random vectors | Canned JSON response | None |
| `ollama` | Local Ollama model | Local Ollama model | Ollama on `localhost:11434` |
| `vertex` | Vertex AI `text-embedding-004` | Vertex AI Gemini | GCP project + ADC |

### Fake stubs (no external calls)

Useful for frontend development or CI:

```bash
export AI_BACKEND=fake
export ENABLE_DEV_BOOTSTRAP=true
./gradlew run
```

### Google Cloud Vertex AI

Set `AI_BACKEND=vertex` (or leave `AI_BACKEND` unset — vertex is the default) and configure:

| Variable | Purpose |
| --- | --- |
| `GCP_PROJECT_ID` | GCP project ID |
| `GCP_LOCATION` | e.g. `us-central1` |
| `DOCUMENT_AI_PROCESSOR_NAME` | Full processor resource for scanned PDFs |
| `VERTEX_EMBEDDING_MODEL` | Default: `publishers/google/models/text-embedding-004` |
| `VERTEX_GEMINI_MODEL` | Default: `publishers/google/models/gemini-1.5-flash-002` |

Application Default Credentials must be configured (`gcloud auth application-default login` locally, or a service account on Cloud Run).

---

## HTTP API

| Method | Path | Description |
| --- | --- | --- |
| GET | `/health` | Liveness check |
| POST | `/sessions` | Create a new session |
| POST | `/sessions/{id}/answers` | Save answers + generate preference embedding |
| POST | `/sessions/{id}/plans` | Retrieve chunks + generate weekly plan |
| GET | `/sessions/{id}/plans/latest` | Fetch the most recent stored plan |
| POST | `/cookbooks` | Register `{ "title", "gcsUri" }` |
| POST | `/cookbooks/{id}/ingest` | GCS download → OCR → chunk → embed → pgvector |
| POST | `/dev/bootstrap-demo` | Seed demo data (requires `ENABLE_DEV_BOOTSTRAP=true`) |

---

## Docker / Cloud Run

`api/Dockerfile` builds the API with Gradle inside the image and runs the `installDist` entrypoint:

```bash
docker build -t munchr-api ./api
docker run -e PORT=8080 -e JDBC_URL=... -e AI_BACKEND=... -p 8080:8080 munchr-api
```

---

## License

See [LICENSE](LICENSE).
