"""Admin-key access rules on a real gateway: HTTPS requirement, IP whitelist, X-Forwarded-For
trust. Restarts the rig gateway between configurations (own rig only)."""
import re

import common as c
from common import API, BASE, check, http, set_jvm

K = True
BASE_PROPS = {"ignition.python3.admin.apikey": c.KEY}
OTHER = "203.0.113.9"


def exec_ok(**kw):
    s, r = http("POST", API + "/exec", {"code": "result = 1"}, **kw)
    return s, r


def refused(r):
    return isinstance(r, dict) and r.get("success") is False


def main():
    # A: https relaxed, whitelist excludes the test client
    set_jvm(dict(BASE_PROPS, **{"ignition.python3.admin.requirehttps": "false", "ignition.python3.admin.ip.whitelist": OTHER}))
    s, r = exec_ok(key=K)
    check("whitelist: admin key from a non-whitelisted IP is refused", refused(r) and "not whitelisted" in r.get("error", ""), (s, r))
    m = re.search(r"IP address \(([0-9.]+)\)", r.get("error", "")) if isinstance(r, dict) else None
    peer = m.group(1) if m else None
    check("whitelist: the refusal names the socket peer address", peer is not None and peer != OTHER, r)
    s, r = exec_ok(key=K, headers={"X-Forwarded-For": OTHER})
    check("whitelist: spoofed X-Forwarded-For from an untrusted peer does not get in", refused(r) and "not whitelisted" in r.get("error", ""), (s, r))
    # B: the peer is a trusted proxy, so X-Forwarded-For counts
    set_jvm(dict(BASE_PROPS, **{"ignition.python3.admin.requirehttps": "false", "ignition.python3.admin.ip.whitelist": OTHER,
                                "ignition.python3.admin.trusted.proxies": peer}))
    s, r = exec_ok(key=K, headers={"X-Forwarded-For": OTHER})
    check("trusted proxy: X-Forwarded-For with a whitelisted address is accepted", s == 200 and r.get("success") is True, (s, r))
    s, r = exec_ok(key=K, headers={"X-Forwarded-For": "198.51.100.1"})
    check("trusted proxy: X-Forwarded-For with another address is refused", refused(r) and "not whitelisted" in r.get("error", ""), (s, r))
    # C: whitelist names the peer itself
    set_jvm(dict(BASE_PROPS, **{"ignition.python3.admin.requirehttps": "false", "ignition.python3.admin.ip.whitelist": peer + "/32"}))
    s, r = exec_ok(key=K)
    check("whitelist: a client inside the CIDR entry is accepted", s == 200 and r.get("success") is True, (s, r))
    # D: https required (default)
    set_jvm(dict(BASE_PROPS))
    s, r = exec_ok(key=K)
    check("https: admin key over plain http is refused by default", refused(r) and "HTTPS" in r.get("error", ""), (s, r))
    # leave the gateway in the standard test configuration
    set_jvm(dict(BASE_PROPS, **{"ignition.python3.admin.requirehttps": "false"}))
    c.finish()


if __name__ == "__main__":
    main()
