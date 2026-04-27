-- Allow cookbooks that were ingested from a local file upload rather than GCS.
ALTER TABLE cookbooks ALTER COLUMN gcs_uri DROP NOT NULL;

-- Track how text was extracted so we know what to expect on re-ingest.
-- Values: 'auto' | 'digital' | 'ocr'
ALTER TABLE cookbooks ADD COLUMN IF NOT EXISTS ingest_mode TEXT NOT NULL DEFAULT 'auto';
