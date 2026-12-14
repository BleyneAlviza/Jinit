#!/usr/bin/env python3
"""Small bounded concurrency smoke test for a running JInit-generated service."""

from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


def request_once(url: str, timeout: float) -> tuple[bool, float, str]:
    started = time.perf_counter()
    try:
        request = Request(url, headers={"Accept": "application/json", "User-Agent": "jinit-smoke-load/1.0"})
        with urlopen(request, timeout=timeout) as response:
            payload = response.read(64 * 1024)
            elapsed = (time.perf_counter() - started) * 1000
            if response.status != 200:
                return False, elapsed, f"HTTP {response.status}"
            try:
                body = json.loads(payload.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                return False, elapsed, "health endpoint returned invalid JSON"
            if isinstance(body, dict) and body.get("status") not in (None, "UP"):
                return False, elapsed, f"health status={body.get('status')}"
            return True, elapsed, ""
    except HTTPError as exc:
        return False, (time.perf_counter() - started) * 1000, f"HTTP {exc.code}"
    except (URLError, TimeoutError, OSError) as exc:
        return False, (time.perf_counter() - started) * 1000, type(exc).__name__


def percentile(values: list[float], fraction: float) -> float:
    ordered = sorted(values)
    index = max(0, min(len(ordered) - 1, int((len(ordered) - 1) * fraction + 0.999999)))
    return ordered[index]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", required=True)
    parser.add_argument("--requests", type=int, default=200)
    parser.add_argument("--concurrency", type=int, default=20)
    parser.add_argument("--timeout-seconds", type=float, default=5.0)
    parser.add_argument("--max-p95-ms", type=float, default=5000.0)
    args = parser.parse_args()
    if args.requests < 1 or args.concurrency < 1 or args.concurrency > 100:
        parser.error("requests must be positive and concurrency must be between 1 and 100")

    started = time.perf_counter()
    results: list[tuple[bool, float, str]] = []
    with ThreadPoolExecutor(max_workers=args.concurrency) as executor:
        futures = [executor.submit(request_once, args.url, args.timeout_seconds) for _ in range(args.requests)]
        for future in as_completed(futures):
            results.append(future.result())
    elapsed = time.perf_counter() - started
    latencies = [item[1] for item in results]
    failures = [item[2] for item in results if not item[0]]
    p95 = percentile(latencies, 0.95)
    p99 = percentile(latencies, 0.99)
    rps = len(results) / elapsed if elapsed > 0 else 0.0
    print(f"requests={len(results)} failures={len(failures)} concurrency={args.concurrency}")
    print(f"throughput={rps:.1f} req/s p95={p95:.1f}ms p99={p99:.1f}ms")
    if failures:
        print("failure samples: " + "; ".join(failures[:10]), file=sys.stderr)
        return 1
    if p95 > args.max_p95_ms:
        print(f"p95 exceeded limit: {p95:.1f}ms > {args.max_p95_ms:.1f}ms", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
