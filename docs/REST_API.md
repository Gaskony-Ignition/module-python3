# REST API

Base path `/data/python3integration/api/v1/`; the session route is `/data/python3integration/auth/session`.
These routes exist for the gateway web page. Every one needs a signed-in gateway user; there is no API key, and a
request with none gets `401`. A caller that is signed in but lacks the role gets `403` and
`{"success": false, "error": "..."}` naming the roles that would work.

From a script or another tool, sign in to the gateway the way a browser does, then `POST /auth/session` with
`{"client_id": "my-tool"}`; the answer has `token` (send as `X-CSRF-Token` on every `POST`) and `api_token` (send as
`Authorization: Bearer <api_token>`). Both are valid for 8 hours. The routes marked "author" need the Bearer token.

Errors are normally `200` with `{"success": false, "error": "..."}`.

## Run code (author)

| Route | Body | Returns |
| --- | --- | --- |
| `POST /exec` | `code`, `variables`, `version` | `result`, `output`, `executionTimeMs` |
| `POST /eval` | `expression`, `variables`, `version` | `result` |
| `POST /call-module` | `module`, `function`, `args`, `kwargs` | `result` |
| `POST /call-script` | `scriptPath`, `args`, `kwargs`, `version` | `result` |
| `POST /check-syntax` | `code` | `errors: [{line, column, message}]` |
| `POST /completions` | `code`, `line`, `column` | `completions` (needs Jedi) |
| `GET /example` | | runs a small built-in script |

## Saved scripts

| Route | Notes |
| --- | --- |
| `POST /scripts/save` | `name`, `code`, `description`, `folderPath`, `pythonVersion`. Author role |
| `GET /scripts/list`, `GET /scripts/available` | |
| `GET /scripts/load/{name}` | |
| `POST /scripts/delete/{name}` | Author role |

## Packages and Pythons

| Route | Notes |
| --- | --- |
| `GET /packages/catalog`, `GET /packages/status` | |
| `POST /packages/install/{name}`, `POST /packages/uninstall/{name}`, `POST /packages/verify` | install and uninstall: author |
| `GET /packages/search-pypi?q=` | Needs outbound HTTPS to pypi.org |
| `GET /packages/pypi-info/{name}` | |
| `GET /distributions` | Pythons that can be installed on this platform, and which are |
| `POST /distributions/install`, `POST /distributions/uninstall` | `{"version": "3.12"}`; author. The default version cannot be uninstalled |

## Status and monitoring

| Route | Returns |
| --- | --- |
| `GET /status` | `state` (`ready`, `starting`, `failed`), `pythonFound`, `pythonPath`, `source`, and when failed `reason` and `fix` |
| `GET /health`, `GET /version`, `GET /versions` | |
| `GET /pool-stats`; `POST /pool-size` `{"size": n}` (1 to 20) | pool size: administrator role |
| `GET /diagnostics`, `/metrics`, `/gateway-impact`, `/metrics/script-metrics`, `/monitoring/metrics` | |
| `GET /logs` | Recent module log lines |

Removed in 5.0.0: `/monitoring/prometheus`, `/monitoring/circuit-breaker`, `/monitoring/alerts`,
`/metrics/alerts`, `/metrics/historical`, and the admin key.
