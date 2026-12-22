"""Shared helpers for the live suites (real gateway on a rig, real browser).

Environment (set by run.sh):
  PY3_URL       gateway base URL, no trailing slash
  PY3_KEY       the admin API key the gateway was started with
  PY3_PASSWORD  password of the gateway's `admin` login (never printed)
  PY3_RIG       rig gateway name (for `tools/rig sh` docker exec)
"""
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

URL = os.environ.get("PY3_URL", "").rstrip("/")
KEY = os.environ.get("PY3_KEY", "")
PASSWORD = os.environ.get("PY3_PASSWORD", "")
RIG_NAME = os.environ.get("PY3_RIG", "")
RIG = os.environ.get("PY3_RIG_TOOL", "/home/nigel/Ignition-Work/tools/rig")
RIG_HOST = os.environ.get("PY3_RIG_HOST", "win")
BASE = "/data/python3integration"
API = BASE + "/api/v1"

_results = []


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


_opener = urllib.request.build_opener(_NoRedirect)


def http(method, path, body=None, headers=None, key=None, raw=False):
    """One HTTP call with no cookies. key=True adds the admin key as a Bearer token."""
    h = {"Content-Type": "application/json"}
    if key:
        h["Authorization"] = "Bearer " + (KEY if key is True else key)
    h.update(headers or {})
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(URL + path, data=data, method=method, headers=h)
    try:
        with _opener.open(req, timeout=120) as r:
            status, text, hdrs = r.status, r.read().decode("utf-8", "replace"), r.headers
    except urllib.error.HTTPError as e:
        status, text, hdrs = e.code, e.read().decode("utf-8", "replace"), e.headers
    if raw:
        return status, text, hdrs
    try:
        return status, json.loads(text)
    except ValueError:
        return status, text


def check(name, cond, detail=""):
    _results.append((name, bool(cond), detail))
    print(("PASS " if cond else "FAIL ") + name + ("" if cond else "  <- " + str(detail)[:300]), flush=True)
    return bool(cond)


def finish():
    bad = [r for r in _results if not r[1]]
    print("\n%d checks, %d failed" % (len(_results), len(bad)))
    sys.exit(1 if bad else 0)


def rig_sh(cmd, timeout=180):
    """Run a shell command inside the rig gateway container."""
    full = 'docker exec %s sh -c %s' % (RIG_NAME, json.dumps(cmd))
    out = subprocess.run([RIG, "sh", "--rig", RIG_HOST, full], capture_output=True, text=True, timeout=timeout)
    return out.returncode, out.stdout


QS = '[data-component="web-ui.quick-start-modal"]'
LOGIN_LINK = ("a.login-link, a[href*='login'], button.login-button, #login-button, "
              "[data-testid='login'], nav a:has-text('Login')")
USER_FIELD = "input[name='j_username'], input[name='username'], input[type='text']"
PASS_FIELD = "input[name='j_password'], input[name='password'], input[type='password']"


def gateway_login(page, user="admin", password=None):
    page.goto(URL + "/", wait_until="load", timeout=30000)
    try:
        page.wait_for_selector(QS, state="visible", timeout=6000)
        page.locator(QS + ' button[data-label^="No thanks"]').first.click(timeout=5000)
        page.wait_for_selector(QS, state="detached", timeout=10000)
    except Exception:
        pass
    page.wait_for_selector(LOGIN_LINK, state="visible", timeout=30000)
    page.click(LOGIN_LINK)
    page.wait_for_selector(USER_FIELD, timeout=10000)
    page.fill(USER_FIELD, user)
    page.click("text='CONTINUE'")
    page.wait_for_selector(PASS_FIELD, timeout=10000)
    page.fill(PASS_FIELD, PASSWORD if password is None else password)
    page.click("text='CONTINUE'")
    page.wait_for_selector("nav", timeout=20000)


def page_fetch(page, method, path, body=None, headers=None):
    """fetch() from inside the logged-in page, so the browser's own cookies are used."""
    return page.evaluate(
        """async (a) => {
            const r = await fetch(a.p, {method: a.m, credentials: 'include',
              headers: Object.assign({'Content-Type': 'application/json'}, a.h || {}),
              body: a.b ? JSON.stringify(a.b) : undefined});
            const t = await r.text(); let j = null; try { j = JSON.parse(t); } catch (e) {}
            return {status: r.status, json: j, text: t.slice(0, 400)};
        }""",
        {"p": path, "m": method, "b": body, "h": headers})


CONF = "/usr/local/bin/ignition/data/ignition.conf"


def set_jvm(props):
    """Rewrite the module's -D lines (wrapper.java.additional.2xx) in ignition.conf and
    restart the rig gateway container. props: {name: value or None}. Own rig only."""
    import time
    n = 200
    lines = []
    for k, v in props.items():
        if v is not None:
            lines.append("wrapper.java.additional.%d=-D%s=%s" % (n, k, v))
            n += 1
    cmd = "sed -i '/^wrapper.java.additional.2[0-9][0-9]=/d' %s; " % CONF
    for ln in lines:
        cmd += "echo '%s' >> %s; " % (ln, CONF)
    rig_sh(cmd)
    subprocess.run([RIG, "sh", "--rig", RIG_HOST, "docker restart " + RIG_NAME], capture_output=True, timeout=180)
    wait_module()


def wait_module(timeout=420):
    import time
    end = time.time() + timeout
    while time.time() < end:
        try:
            s, _ = http("GET", API + "/health", key=True)
            if s == 200:
                return True
        except Exception:
            pass
        time.sleep(10)
    raise RuntimeError("gateway/module did not come back")


def open_manage_users(page, source="default"):
    page.goto(URL + "/app/platform/security/user-sources", wait_until="load", timeout=30000)
    page.wait_for_timeout(1500)
    row = page.locator(".ia-data-grid-row").filter(has=page.locator("text=/^%s$/" % source))
    row.get_by_label("show-more-button").click()
    page.wait_for_timeout(400)
    page.locator("li[data-label='Manage Users']").click()
    page.wait_for_timeout(1500)


def create_user(page, username, password, source="default"):
    """Create a user with no role in the internal user source (admin page session)."""
    open_manage_users(page, source)
    page.get_by_role("button", name="Create User", exact=True).click()
    page.wait_for_timeout(800)
    page.fill("#username-input", username)
    page.fill("#password-input", password)
    page.fill("#confirm-password-input", password)
    page.get_by_role("button", name="Create User", exact=True).last.click()
    page.wait_for_timeout(1500)


def delete_user(page, username, source="default"):
    open_manage_users(page, source)
    row = page.locator(".ia-data-grid-row").filter(has=page.locator("text=/^%s$/" % username))
    if row.count() == 0:
        return
    row.get_by_label("show-more-button").click()
    page.wait_for_timeout(400)
    page.locator("li[data-label='Delete User']").click()
    page.wait_for_timeout(600)
    page.get_by_role("button", name="Delete", exact=False).last.click()
    page.wait_for_timeout(1200)
