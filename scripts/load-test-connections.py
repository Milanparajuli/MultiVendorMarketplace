#!/usr/bin/env python3
"""Load test for database connections across many marketplaces (docs/architecture/connection-pooling-context.md).

    python3 scripts/load-test-connections.py .env [--marketplaces 10] [--concurrency 150] [--seconds 40]

Creates marketplaces load-01 .. load-NN through the platform API if missing (empty catalogues are fine: every
storefront request still opens the marketplace's database), then runs two phases against the local stack:
  spread  every thread picks a random marketplace for each request
  hot     every thread hammers the first marketplace, while one thread per other marketplace measures their latency
Meanwhile it samples PostgreSQL client connections every 0.5 s and signs the super-admin in every 2 s.
Pass: no request hangs (all answer within 15 s), overload shows only as fast 429/503, PostgreSQL connections stay
well under max_connections, quiet marketplaces stay fast during the hot phase, and super-admin sign-in keeps working.
"""
import argparse
import json
import random
import statistics
import subprocess
import threading
import time
import urllib.error
import urllib.request

GATEWAY = "http://localhost:8088"
PATHS = ["/api/v1/products?size=5", "/api/v1/categories", "/api/v1/stores?size=5"]


def read_env(path):
    env = {}
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k] = v
    return env


def call(method, path, tenant, token=None, body=None, timeout=15):
    req = urllib.request.Request(GATEWAY + path, method=method, data=json.dumps(body).encode() if body is not None else None)
    req.add_header("X-Tenant", tenant)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    started = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read() or b"{}"), time.monotonic() - started
    except urllib.error.HTTPError as e:
        try:
            payload = json.loads(e.read() or b"{}")
        except ValueError:
            payload = {}
        return e.code, payload, time.monotonic() - started
    except (TimeoutError, OSError):
        return 0, {"code": "TIMEOUT"}, time.monotonic() - started


def sign_in(env, statuses=None):
    status, body, _ = call("POST", "/api/v1/auth/login", "platform",
                           body={"email": env["BOOTSTRAP_ADMIN_EMAIL"], "password": env["BOOTSTRAP_ADMIN_PASSWORD"]})
    if statuses is not None:
        statuses.append(f"{status} {body.get('code', 'OK') if status != 200 else 'OK'}")
    return body["data"]["accessToken"] if status == 200 else None


def ensure_marketplaces(env, count):
    sa = sign_in(env)
    plans = call("GET", "/api/v1/platform/plans", "platform", sa)[1]["data"]
    plans = plans if isinstance(plans, list) else plans["content"]
    plan = max((p for p in plans if p.get("active", True)), key=lambda p: len(p.get("features", [])))["code"]
    slugs = [f"load-{i:02d}" for i in range(1, count + 1)]
    created = []
    for slug in slugs:
        rows = call("GET", f"/api/v1/platform/tenants?q={slug}", "platform", sa)[1]["data"]
        rows = rows.get("content", rows) if isinstance(rows, dict) else rows
        if any(t.get("slug") == slug for t in rows):
            continue
        status, body, _ = call("POST", "/api/v1/platform/tenants", "platform", sa, {
            "slug": slug, "planCode": plan,
            "profile": {"name": f"Load {slug}", "legalName": f"Load {slug} Pvt. Ltd.", "contactEmail": f"hello@{slug}.test",
                        "contactPhone": "+9779801000000"},
            "admin": {"email": f"admin@{slug}.test", "fullName": "Load Admin", "phone": "+9779801000001",
                      "password": "Load-pass-123"},
            "database": {"username": slug.replace("-", "_") + "_owner"}}, timeout=60)
        if status != 201:
            raise SystemExit(f"Could not create {slug}: {status} {body}")
        created.append(body["data"]["id"])
        print(f"  created {slug}")
    for tid in created:
        for _ in range(180):
            if call("GET", f"/api/v1/platform/tenants/{tid}", "platform", sa)[1]["data"]["status"] == "ACTIVE":
                break
            time.sleep(1)
        else:
            raise SystemExit(f"Marketplace {tid} did not become ACTIVE in 180 s")
    # X-Tenant takes the id, not the slug.
    return [call("GET", f"/api/v1/tenant/by-slug/{s}", "platform")[1]["data"]["id"] for s in slugs]


class Sampler(threading.Thread):
    """PostgreSQL client connections every 0.5 s: total, marketplace databases, and the busiest one."""

    def __init__(self):
        super().__init__(daemon=True)
        self.stop = threading.Event()
        self.samples = []

    def run(self):
        sql = ("select coalesce(datname,''), count(*) from pg_stat_activity where backend_type = 'client backend' "
               "group by 1")
        while not self.stop.is_set():
            out = subprocess.run(["docker", "exec", "mvm-postgres-1", "psql", "-U", "postgres", "-tA", "-F", "|", "-c", sql],
                                 capture_output=True, text=True).stdout
            rows = [line.split("|") for line in out.strip().splitlines() if "|" in line]
            per_db = {db: int(n) for db, n in rows}
            market = {db: n for db, n in per_db.items() if db.startswith("mvm_t_")}
            self.samples.append((sum(per_db.values()), sum(market.values()), max(market.values(), default=0)))
            self.stop.wait(0.5)


def phase(name, seconds, workers, pick, quiet=None):
    results, lock, stop = [], threading.Lock(), time.monotonic() + seconds
    quiet_lat = []

    def worker():
        rnd = random.Random()
        while time.monotonic() < stop:
            status, body, took = call("GET", rnd.choice(PATHS), pick(rnd))
            with lock:
                results.append((status, body.get("code") if status != 200 else "OK", took))

    def prober(slug):
        while time.monotonic() < stop:
            status, _, took = call("GET", PATHS[0], slug)
            with lock:
                quiet_lat.append((status, took))
            time.sleep(0.2)

    threads = [threading.Thread(target=worker) for _ in range(workers)]
    threads += [threading.Thread(target=prober, args=(s,)) for s in (quiet or [])]
    sampler = Sampler()
    sampler.start()
    admin = []

    def admin_probe():
        # Every 5 s: under the gateway's sign-in limit (20 a minute per IP), which is not what is being tested.
        while time.monotonic() < stop:
            sign_in(ENV, admin)
            time.sleep(5)

    threads.append(threading.Thread(target=admin_probe))
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    sampler.stop.set()
    sampler.join()

    lat = sorted(r[2] for r in results)
    codes = {}
    for status, code, _ in results:
        codes[f"{status} {code}"] = codes.get(f"{status} {code}", 0) + 1
    pct = lambda xs, p: xs[min(len(xs) - 1, int(len(xs) * p))] if xs else 0
    print(f"\n== {name}: {workers} threads, {seconds} s")
    print(f"  requests {len(results)}  answers: " + ", ".join(f"{k} ×{v}" for k, v in sorted(codes.items(), key=lambda kv: -kv[1])))
    print(f"  latency p50 {pct(lat, .5)*1000:.0f} ms  p95 {pct(lat, .95)*1000:.0f} ms  max {lat[-1]*1000 if lat else 0:.0f} ms"
          f"  over 10 s: {sum(1 for x in lat if x > 10)}")
    if quiet_lat:
        ql = sorted(t for s, t in quiet_lat if s == 200)
        print(f"  quiet marketplaces: {len(quiet_lat)} probes, {sum(1 for s, _ in quiet_lat if s == 200)} OK, "
              f"p50 {pct(ql, .5)*1000:.0f} ms  p95 {pct(ql, .95)*1000:.0f} ms")
    s = sampler.samples
    print(f"  PostgreSQL client connections: max total {max(x[0] for x in s)}, max to marketplace databases "
          f"{max(x[1] for x in s)}, max to one marketplace {max(x[2] for x in s)}  ({len(s)} samples)")
    print(f"  super-admin sign-in during the phase: " + ", ".join(f"{k} ×{admin.count(k)}" for k in sorted(set(admin))))
    return results


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("env_file")
    ap.add_argument("--marketplaces", type=int, default=10)
    ap.add_argument("--concurrency", type=int, default=150)
    ap.add_argument("--seconds", type=int, default=40)
    args = ap.parse_args()
    ENV = read_env(args.env_file)
    print(f"Marketplaces: ensuring {args.marketplaces}")
    ids = ensure_marketplaces(ENV, args.marketplaces)
    for tenant_id in ids:                    # warm up: each service opens its pool once
        call("GET", PATHS[0], tenant_id)
    phase("spread", args.seconds, args.concurrency, lambda rnd: rnd.choice(ids))
    time.sleep(60)                           # a fresh sign-in window between phases
    phase("hot", args.seconds, args.concurrency, lambda rnd: ids[0], quiet=ids[1:])
