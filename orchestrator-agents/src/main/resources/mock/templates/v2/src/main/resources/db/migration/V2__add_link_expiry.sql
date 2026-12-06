-- MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
-- Backward compatible: nullable column, existing rows never expire.
ALTER TABLE link ADD COLUMN expires_at TIMESTAMP(6) WITH TIME ZONE;
