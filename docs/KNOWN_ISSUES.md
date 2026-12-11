# Known issues

### Scripts written for pandas 2

The `datascience` bundle installs pandas 3 (3.1.1 since 4.6.5; Linux gateways
have pulled pandas 3 from PyPI since its release). Installed packages are kept
across module upgrades, so a gateway changes only when the bundle is installed
again. These pandas 2 patterns behave differently, checked on a gateway against
pandas 2.3.3:

| Pandas 2 script | Under pandas 3 | Change it to |
| --- | --- | --- |
| `resample("H")`, `freq="H"`, `"30T"`, `"S"` | `ValueError: Invalid frequency` | `"h"`, `"30min"`, `"s"` |
| `resample("M")` (month end) | `ValueError` | `"ME"` (also `"QE"`, `"YE"`) |
| `df["col"][0] = x` | Silently does nothing (copy-on-write) | `df.loc[0, "col"] = x` |
| `df["col"].fillna(0, inplace=True)` | Silently does nothing | `df["col"] = df["col"].fillna(0)` |
| Writing to a column you pulled out (`s = df["col"]; s.iloc[0] = x`) | `df` is unchanged | Write through `df.loc` / `df.iloc` |
| `df["tag"].dtype == object` for text | `False`; text columns are dtype `str` | `pd.api.types.is_string_dtype(...)` |
| Missing text value is `None` | It is `NaN`, so a result shows `NaN`, not null | `df.astype(object).where(df.notna(), None)` before returning |
| `datetime64[ns]` assumed | New datetimes are `datetime64[us]` | Don't hard-code the unit |

Group-bys, rolling windows, pivots, merges, `concat`, `describe`, CSV/JSON
round trips, `to_dict`, string methods and matplotlib output behave the same.

### Audit log records the Designer user, not the REST or gateway-script caller

`Python3SecurityUtils.getCurrentUser()`/`getSourceIP()` read the Designer session behind the
current module RPC call (`RpcDelegate.CURRENT_CONTEXT`). A Designer Script Console run is
audited with that session's username and address. Anything else, a `system.python3.*` call
from a gateway script or Perspective session script, or a REST call, runs with no RPC session
on the thread and is audited as `user="no user (gateway script or REST)"`, `sourceIP="n/a"`.
The REST caller's gateway user is known to the route's access check but is not passed to the
script module, so REST executions are not attributed. A Perspective/Vision session's user is
not available to a gateway-scope script in 8.3 either. Not an authorisation bypass; the role
gates are separate code. See [SECURITY.md](../SECURITY.md).

### `shell-interactive/*` routes skip the execute-route checks

`POST /shell-interactive/create`, `/exec` and `/close` (mounted in `Python3RestEndpoints.java`,
handlers in `ExecutionHandlers.java`) start a persistent `python -u -i` process as the gateway
OS user and feed it whatever `command` the caller sends. Neither the web UI nor the Designer
calls them. The routes use `checkExecutePermission` (any gateway-authenticated session or
actor, plus 100 requests a minute), but the handlers do not call `determineSecurityMode`, so
the Bearer-token or admin-key requirement, the HTTPS requirement for admin mode and the admin
IP whitelist that `/exec` enforces are not applied; they also skip the 1 MB code limit, the
process pool and the structured audit event (only a text `SHELL_INTERACTIVE_*` line is logged).
Sessions are meant to expire after 30 minutes idle, but `cleanupInactiveSessions()` has no
caller, so an unclosed session lives until the module shuts down. The charter's won't-do list
does not mention an interactive shell; section 3 puts remote execution on the REST API
"token-gated", which these routes are not. Left in place pending a decision.

### Autocomplete fails silently when `jedi` is missing

If a Python distribution's venv has no `jedi` installed,
`Python3CompletionProvider` returns zero completions and the popup never
appears — no error in the Designer, no user-facing warning; the only
evidence is `ModuleNotFoundError: No module named 'jedi'` in the gateway log.
`jedi` should be installed as part of provisioning a Python version, and a
missing dependency should surface as a visible "completions unavailable"
state rather than silence.

### Audit log concatenates source lines without a separator

`Action=PYTHON_CHECK_SYNTAX, Details=import pandas as pdpd.` is
`import pandas as pd` followed by `pd.`, run together with no separator.
Cosmetic, but it is the audit trail, which should be readable literally.
