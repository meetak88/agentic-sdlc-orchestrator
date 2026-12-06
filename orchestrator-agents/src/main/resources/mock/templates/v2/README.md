> MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.

# URL Shortener 1.1.0

Run with `mvn spring-boot:run`. API contract: `openapi.yaml`.

- `POST /api/v1/links` creates a link (random 7-character code or a custom alias)
- `GET /{code}` redirects (302) and records a click
- `GET /api/v1/links/{code}` and `/stats` show metadata and analytics; `DELETE` removes the link
- Only salted hashes of visitor addresses are stored; set `SHORTENER_IP_SALT` to keep them stable across restarts
- Link creation is rate limited per client address, per instance
- Links may expire: pass `ttl_seconds` (60 s to 365 days); an expired link returns 410 and is not counted
- A custom alias that is already taken returns 409 `alias_conflict`
