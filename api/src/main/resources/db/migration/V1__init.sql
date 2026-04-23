CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE cookbooks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title TEXT NOT NULL,
    gcs_uri TEXT NOT NULL,
    ingest_status TEXT NOT NULL DEFAULT 'pending',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE cookbook_pages (
    cookbook_id UUID NOT NULL REFERENCES cookbooks (id) ON DELETE CASCADE,
    page_number INT NOT NULL,
    ocr_text TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (cookbook_id, page_number)
);

CREATE TABLE cookbook_chunks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cookbook_id UUID NOT NULL REFERENCES cookbooks (id) ON DELETE CASCADE,
    chunk_text TEXT NOT NULL,
    embedding vector(768) NOT NULL,
    page_start INT,
    page_end INT,
    recipe_guess TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX cookbook_chunks_cookbook_id_idx ON cookbook_chunks (cookbook_id);

CREATE INDEX cookbook_chunks_embedding_idx ON cookbook_chunks
    USING hnsw (embedding vector_cosine_ops);

CREATE TABLE sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE session_answers (
    session_id UUID PRIMARY KEY REFERENCES sessions (id) ON DELETE CASCADE,
    answers JSONB NOT NULL,
    preferences_embedding vector(768),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE meal_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES sessions (id) ON DELETE CASCADE,
    plan_json JSONB NOT NULL,
    model_version TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX meal_plans_session_id_idx ON meal_plans (session_id);
