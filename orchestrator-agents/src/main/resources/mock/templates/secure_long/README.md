> MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.

# URL Shortener 1.0.0

Run with `mvn spring-boot:run`. API contract: `openapi.yaml`.

- `POST /api/v1/links` creates a link (random 10-character code; 7-character codes created earlier keep working or a custom alias)
- `GET /{code}` redirects (302) and records a click
- `GET /api/v1/links/{code}` and `/stats` show metadata and analytics; `DELETE` removes the link
- Only salted hashes of visitor addresses are stored; set `SHORTENER_IP_SALT` to keep them stable across restarts
- Link creation is rate limited per client address, per instance

## Security

- Targets on private, loopback and link-local addresses are rejected. Host names are not resolved.
- There is no authentication.
