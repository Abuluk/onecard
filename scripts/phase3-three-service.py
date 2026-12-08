"""Run on the development host with current jars in --directory.

Creates isolated schemas, least-privilege runtime users and client credentials.
All HTTP calls exercise real account, risk and transaction applications.
"""
import argparse
import concurrent.futures
from collections import Counter
from decimal import Decimal
import json
import os
import re
from pathlib import Path
try:
    import resource
except ImportError:
    resource = None
import secrets
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

KEYCLOAK_STARTUP_TIMEOUT_SECONDS = 1800
SERVICE_STARTUP_TIMEOUT_SECONDS = 1800
OCEANBASE_QUERY_TIMEOUT_MICROSECONDS = 60_000_000
FIXTURE_CONCURRENCY = 32
FIXTURE_REQUEST_TIMEOUT_SECONDS = 90
DRIVER_CONCURRENCY_CHOICES = (50, 100, 200, 250, 500, 750, 1000, 1500, 2000, 3000)
TRANSACTION_RECOVERY_WORKER_CHOICES = (4, 8, 16, 24, 32, 48, 64, 96, 128)
TRANSACTION_ACCOUNT_SCOPES = [
    "onecard.account.balance.read",
    "onecard.account.funds.debit",
    "onecard.account.funds.reverse",
    "onecard.account.reserve.manage",
]
MINIMUM_FILE_DESCRIPTOR_LIMIT = 8192


def command(*args, data=None):
    result = subprocess.run(args, input=data, text=True, capture_output=True)
    if result.returncode:
        raise RuntimeError("Development command failed: " + args[0])
    return result.stdout.strip()


def ensure_file_descriptor_limit(concurrency):
    if resource is None:
        return None
    soft, hard = resource.getrlimit(resource.RLIMIT_NOFILE)
    desired = max(MINIMUM_FILE_DESCRIPTOR_LIMIT, concurrency + 2048)
    if soft >= desired or hard < desired:
        return soft
    resource.setrlimit(resource.RLIMIT_NOFILE, (desired, hard))
    return desired


def sql(statement):
    container = os.environ.get("PHASE3_OCEANBASE_CONTAINER", "onecard-dev-onecard-oceanbase-1")
    tenant = database_tenant_name()
    return command("docker", "exec", "-i", container, "obclient",
                   "--init-command=SET SESSION ob_query_timeout=" + str(OCEANBASE_QUERY_TIMEOUT_MICROSECONDS),
                   "-h", "127.0.0.1", "-u", f"root@{tenant}", "-P", "2881", "-N", data=statement)


def database_tenant_name():
    return os.environ.get("PHASE3_DATABASE_TENANT", "onecard")


def database_url(schema):
    return (f"jdbc:mysql://onecard-oceanbase:2881/{schema}"
            f"?sessionVariables=ob_query_timeout={OCEANBASE_QUERY_TIMEOUT_MICROSECONDS}")


def downstream_overrides(concurrency, timeout_seconds):
    overrides = {}
    for downstream in ("onecard-account-service", "onecard-risk-service"):
        overrides[f"spring.cloud.openfeign.client.config.{downstream}.connectTimeout"] = 2000
        overrides[f"spring.cloud.openfeign.client.config.{downstream}.readTimeout"] = timeout_seconds * 1000
        overrides[f"resilience4j.timelimiter.instances.{downstream}.timeoutDuration"] = f"{timeout_seconds}s"
        overrides[f"resilience4j.bulkhead.instances.{downstream}.maxConcurrentCalls"] = concurrency
    return overrides


def transaction_java_options(memory_limit):
    heap_limit = {"1g": "512m", "1536m": "768m", "2g": "1024m"}[memory_limit]
    return f"-Xms256m -Xmx{heap_limit}"


def oceanbase_sql_wait_summary(start_time_microseconds, end_time_microseconds):
    rows = sql(
        "SELECT COALESCE(EVENT,''),COUNT(*),COALESCE(AVG(ELAPSED_TIME),0),COALESCE(AVG(QUEUE_TIME),0),"
        "COALESCE(AVG(EXECUTE_TIME),0),COALESCE(AVG(USER_IO_WAIT_TIME),0),COALESCE(SUM(DISK_READS),0),"
        "COALESCE(SUM(RETRY_CNT),0) FROM oceanbase.GV$OB_SQL_AUDIT "
        f"WHERE TENANT_ID={1 if database_tenant_name() == 'sys' else 1002} "
        f"AND REQUEST_TIME >= {start_time_microseconds} "
        f"AND REQUEST_TIME <= {end_time_microseconds} GROUP BY EVENT ORDER BY COUNT(*) DESC LIMIT 20;")
    summary = []
    for row in rows.splitlines():
        fields = row.split("\t")
        if len(fields) == 8:
            summary.append({
                "event": "" if fields[0] == "NULL" else fields[0],
                "count": int(fields[1]),
                "avg_elapsed_us": float(fields[2]),
                "avg_queue_us": float(fields[3]),
                "avg_execute_us": float(fields[4]),
                "avg_user_io_wait_us": float(fields[5]),
                "disk_reads": int(fields[6]),
                "retries": int(fields[7]),
            })
    return summary


def parse_host_io(pressure_text, diskstats_text):
    pressure = {}
    for line in pressure_text.splitlines():
        fields = line.split()
        pressure[fields[0]] = {
            key: float(value) if key.startswith("avg") else int(value)
            for key, value in (item.split("=", 1) for item in fields[1:])}

    disk_stats = {}
    for line in diskstats_text.splitlines():
        fields = line.split()
        if fields[2] == "sda":
            disk_stats[fields[2]] = {
                "reads_completed": int(fields[3]),
                "sectors_read": int(fields[5]),
                "read_ms": int(fields[6]),
                "writes_completed": int(fields[7]),
                "sectors_written": int(fields[9]),
                "write_ms": int(fields[10]),
                "io_in_progress": int(fields[11]),
                "io_ms": int(fields[12]),
                "weighted_io_ms": int(fields[13]),
            }
    return {"io_pressure": pressure, "disk_stats": disk_stats}


def keycloak_image():
    return os.environ.get("PHASE3_KEYCLOAK_IMAGE") or command(
        "docker", "inspect", "-f", "{{.Config.Image}}", "onecard-dev-keycloak-phase2")


def host_io_snapshot():
    try:
        return parse_host_io(Path("/proc/pressure/io").read_text(), Path("/proc/diskstats").read_text())
    except OSError:
        return {"available": False, "reason": "Linux host I/O pressure and diskstats are unavailable"}


def local_published_url(container_name, container_port):
    environment_name = f"PHASE3_LOCAL_PORT_{container_port}"
    host_port = os.environ.get(environment_name)
    if not host_port:
        raise RuntimeError(f"{environment_name} is required for a loopback-published container")
    expected_mapping = f"127.0.0.1:{host_port}"
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        result = subprocess.run(["docker", "port", container_name, f"{container_port}/tcp"],
                                text=True, capture_output=True)
        if result.returncode == 0:
            mapping = result.stdout.splitlines()
            if mapping and mapping[0] == expected_mapping:
                return "http://" + mapping[0]
            if mapping:
                raise RuntimeError(f"{container_name}:{container_port} is not bound to loopback")
        time.sleep(0.25)
    detail = result.stderr.strip().replace("\r", " ").replace("\n", " ")[:300]
    raise TimeoutError(f"Loopback mapping for {container_name}:{container_port} did not become ready: {detail}")


def require_local_docker_engine():
    endpoint = command("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
    if endpoint.startswith(("ssh://", "tcp://")):
        raise RuntimeError("--local-docker requires a local Docker engine, not a remote Docker context")
    return endpoint


def request(url, method="GET", body=None, token=None, form=False, timeout=20):
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
        body = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read())


def success(url, method="GET", body=None, token=None, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS):
    status, result = request(url, method, body, token, timeout=timeout)
    if status not in (200, 201) or result.get("code") != "SUCCESS":
        raise AssertionError(f"Business request failed: HTTP {status} code={result.get('code')}")
    return result["data"]


def client_token(token_url, name, secret, scopes, timeout_seconds=60):
    deadline = time.monotonic() + timeout_seconds
    while True:
        status, result = request(token_url, "POST", {"grant_type": "client_credentials", "client_id": name,
            "client_secret": secret, "scope": " ".join(scopes)}, form=True,
            timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        if status == 200:
            return result["access_token"]
        if time.monotonic() >= deadline:
            raise RuntimeError("Client credentials rejected for " + name)
        time.sleep(1)


def address(name):
    return command("docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", name)


def wait(url, seconds=360, container_name=None):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            if request(url)[0] == 200:
                return
        except (OSError, ValueError):
            pass
        if container_name and command(
                "docker", "inspect", "-f", "{{.State.Running}}", container_name) != "true":
            raise RuntimeError(container_name + " exited before readiness")
        time.sleep(2)
    raise RuntimeError("Service startup timed out")


def risk_timings(url):
    with urllib.request.urlopen(url + "/actuator/prometheus", timeout=20) as response:
        lines = response.read().decode().splitlines()
    counts = {}
    for line in lines:
        if not line.startswith("http_server_requests_seconds_bucket{"):
            continue
        if 'uri="/api/risk/internal/v1/decisions"' not in line or 'status="200"' not in line:
            continue
        bound = re.search(r'le="([^"]+)"', line).group(1)
        counts[bound] = counts.get(bound, 0) + float(line.rsplit(" ", 1)[1])
    return counts


def risk_p95_below_500ms(buckets):
    total = buckets.get("+Inf", 0)
    if total <= 0 or "0.5" not in buckets:
        return None
    return buckets["0.5"] >= total * .95


def load_terminal_results(rows, request_started_at, expected_states):
    durations = []
    failures = Counter()
    samples = []
    failure_ids = set()
    seen = set()
    for operation_id, state, updated_at in rows:
        if operation_id not in expected_states:
            continue
        seen.add(operation_id)
        if state != expected_states[operation_id]:
            failures["unexpected_state"] += 1
            failure_ids.add(operation_id)
            if len(samples) < 100:
                samples.append({"operation_id": operation_id, "state": state})
            continue
        duration = (float(updated_at) - request_started_at[operation_id]) * 1000
        if duration < 0:
            failures["invalid_terminal_time"] += 1
            failure_ids.add(operation_id)
            if len(samples) < 100:
                samples.append({"operation_id": operation_id, "state": state,
                    "reason": "terminal time precedes request time"})
            continue
        durations.append(round(duration))
    for operation_id in sorted(expected_states.keys() - seen):
        failures["missing_transaction"] += 1
        failure_ids.add(operation_id)
        if len(samples) < 100:
            samples.append({"operation_id": operation_id, "state": None,
                "reason": "transaction row missing"})
    return durations, dict(failures), samples, failure_ids


def build_load_request(index, run, debit):
    amount = "0.06" if index % 20 == 0 else "0.01"
    request_body = debit(index, amount, run)
    expected_state = "REJECTED" if amount == "0.06" else "COMPLETED"
    return request_body, expected_state


def database_epoch_offset():
    return int(sql("SELECT TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), NOW());"))


def runtime_snapshot(urls):
    metrics = {}
    prefixes = ("hikaricp_connections", "jvm_gc_pause_seconds", "jvm_memory_used_bytes",
        "jvm_threads_live_threads", "process_cpu_usage", "http_server_requests_seconds_count",
        "http_server_requests_seconds_sum", "http_server_requests_seconds_max")
    for name in ("account", "risk", "transaction"):
        with urllib.request.urlopen(urls[name][1] + "/actuator/prometheus", timeout=10) as response:
            lines = response.read().decode().splitlines()
        metrics[name] = [line for line in lines if line.startswith(prefixes)]
    return metrics


def percentile(values, quantile):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(len(ordered) * quantile))]


def save_report(root, report):
    (root / "report.json").write_text(json.dumps(report, indent=2))


def save_load_request_starts(root, request_started_at):
    (root / "load-request-starts.json").write_text(json.dumps(request_started_at))


def verify_and_save_report(root, report, verify):
    try:
        verify()
    except Exception as error:
        report["verification_error"] = {"type": type(error).__name__, "message": str(error)}
        save_report(root, report)
        raise
    save_report(root, report)


def run_with_report(root, report, operation):
    save_report(root, report)
    try:
        operation()
    except Exception as error:
        report["execution_error"] = {"type": type(error).__name__, "message": str(error)[:500]}
        save_report(root, report)
        raise


def save_startup_failure(root, run, phase, error, containers):
    report = {
        "run": run,
        "phase": phase,
        "execution_error": {"type": type(error).__name__, "message": str(error)[:500]},
        "container_logs": {},
    }
    for name in containers:
        try:
            report["container_logs"][name] = command("docker", "logs", "--tail", "120", name)
        except RuntimeError as log_error:
            report["container_logs"][name] = "log capture failed: " + str(log_error)
    (root / "startup-failure.json").write_text(json.dumps(report, indent=2))


def wait_for_recovery(unresolved_count, timeout_seconds=7200, poll_seconds=5):
    started = time.monotonic()
    deadline = started + timeout_seconds
    while True:
        remaining = unresolved_count()
        if remaining == 0:
            return round(time.monotonic() - started, 2)
        if time.monotonic() >= deadline:
            raise TimeoutError(f"{remaining} transactions remain unresolved after {timeout_seconds} seconds")
        time.sleep(poll_seconds)


def exercise(args, root, run, schemas, urls, clients, token_url, report):
    report["phase"] = "authenticated_smoke"
    save_report(root, report)
    def token(name):
        secret, scopes = clients[name]
        return client_token(token_url, name, secret, scopes)
    fixture_token, terminal_token = token("phase3-fixture"), token("phase3-terminal")
    account_url = urls["account"][1] + "/api/account/internal/v1"
    debit_url = urls["transaction"][1] + "/api/transactions/internal/v1/debits"
    preparation_started = time.monotonic()
    def fixture(i):
        key = f"fixture-{run}-{i}"
        account = success(account_url + "/accounts", "POST", {"operationId": key, "subjectSource": "phase3", "subjectRef": key, "currency": "CNY"}, fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        card = success(account_url + "/cards", "POST", {"operationId": key + "-card", "issuer": "phase3", "cardToken": "synthetic-" + key}, fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        aid, cid = account["accountId"], card["cardId"]
        success(f"{account_url}/accounts/{aid}/cards/{cid}", "PUT", {"operationId": key + "-bind", "reason": "fixture"}, fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        success(account_url + "/funds/credits", "POST", {"operationId": key + "-credit", "accountId": aid, "amount": "1000.00", "currency": "CNY", "sourceType": "TOP_UP", "sourceRef": key}, fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        current = success(f"{account_url}/accounts/{aid}", token=fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        binding = success(f"{account_url}/cards/{cid}", token=fixture_token, timeout=FIXTURE_REQUEST_TIMEOUT_SECONDS)
        assert current["status"] == "ACTIVE" and binding["status"] == "ACTIVE" and binding["accountId"] == aid
        return aid, cid
    fixture_file = root / "fixtures.json"
    if args.reuse_fixtures:
        fixtures = [tuple(item) for item in json.loads(fixture_file.read_text())]
        if len(fixtures) < args.accounts:
            raise ValueError(f"fixture file contains {len(fixtures)} accounts, {args.accounts} required")
    else:
        initial_fixture_count = min(2, args.accounts) if args.duration else 2
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as preparation:
            fixtures = list(preparation.map(fixture, range(initial_fixture_count)))
    report.update(accounts=len(fixtures), phase="three_service_smoke")
    save_report(root, report)
    def debit(i, amount="0.01", operation_run=run):
        aid, cid = fixtures[i % len(fixtures)]
        op = f"debit-{operation_run}-{i}"
        return {"operationId": op, "accountId": aid, "cardId": cid, "amount": amount,
                "currency": "CNY", "sourceType": "SALE" if operation_run == run else f"SALE-SITE-{i % 4}", "sourceRef": op}
    intent = debit(0)
    posted = success(debit_url, "POST", intent, terminal_token)
    for _ in range(60):
        if posted["state"] == "COMPLETED":
            break
        time.sleep(1)
        posted = success(debit_url + "/" + intent["operationId"], token=terminal_token)
    assert posted["state"] == "COMPLETED", "Three-service debit did not complete: " + posted["state"]
    assert success(debit_url, "POST", intent, terminal_token) == posted
    assert success(debit_url + "/" + intent["operationId"], token=terminal_token) == posted
    rejected = success(debit_url, "POST", debit(1, "0.06"), terminal_token)
    assert rejected["state"] == "REJECTED"
    assert request(debit_url, "POST", intent)[0] == 401
    assert request(debit_url, "POST", intent, fixture_token)[0] == 401
    report.update(three_service_smoke="passed", runtime_database_permissions="DML only")
    save_report(root, report)
    print("Real three-service authenticated debit and retry passed", flush=True)
    if args.prepare_only:
        if args.accounts > len(fixtures):
            report["phase"] = "fixture_expansion"
            save_report(root, report)
            with concurrent.futures.ThreadPoolExecutor(max_workers=FIXTURE_CONCURRENCY) as preparation:
                fixtures.extend(preparation.map(fixture, range(len(fixtures), args.accounts)))
        fixture_file.write_text(json.dumps(fixtures))
        report.update(accounts=len(fixtures),
            preparation_and_warmup_seconds=round(time.monotonic() - preparation_started, 2),
            phase="fixture_ready")
        save_report(root, report)
        print(json.dumps(report), flush=True)
        return
    if args.duration:
        if args.accounts > len(fixtures) and not args.reuse_fixtures:
            report["phase"] = "fixture_expansion"
            save_report(root, report)
            with concurrent.futures.ThreadPoolExecutor(max_workers=FIXTURE_CONCURRENCY) as preparation:
                fixtures.extend(preparation.map(fixture, range(len(fixtures), args.accounts)))
        fixture_file.write_text(json.dumps(fixtures))
        report.update(accounts=len(fixtures),
            preparation_and_warmup_seconds=round(time.monotonic() - preparation_started, 2),
            phase="load")
        save_report(root, report)
        risk_before = risk_timings(urls["risk"][1])
        load_run = uuid.uuid4().hex[:10]
        report["load_run"] = load_run
        save_report(root, report)
        post_durations, queue_delays = [], []
        request_started_at = {}
        expected_states = {}
        failure_reasons = Counter()
        failure_samples = []
        post_failure_ids = set()
        dropped_ids = set()
        resource_samples = []
        monitor_stop = threading.Event()
        def monitor():
            names = [f"onecard-p3-{module}-{run}" for module in ("account", "risk", "transaction", "idp")]
            names.append(os.environ.get("PHASE3_OCEANBASE_CONTAINER", "onecard-dev-onecard-oceanbase-1"))
            while not monitor_stop.is_set():
                snapshot = command("docker", "stats", "--no-stream", "--format", "{{json .}}", *names)
                resource_samples.append({"time": time.time(), "host_io": host_io_snapshot(),
                    "containers": [json.loads(line) for line in snapshot.splitlines()],
                    "application_metrics": runtime_snapshot(urls)})
                (root / "resources.json").write_text(json.dumps(resource_samples))
                monitor_stop.wait(10)
        monitoring = threading.Thread(target=monitor, daemon=True)
        monitoring.start()
        load_started_at_us = int(time.time() * 1_000_000)
        started = time.monotonic()
        total = round(args.duration * args.rate)
        slots = threading.BoundedSemaphore(args.concurrency)
        dropped = 0
        def perform(i):
            begin = time.monotonic()
            queued = max(0, begin - (started + i / args.rate))
            started_at = time.time()
            request_body, expected = build_load_request(i, load_run, debit)
            operation_id = request_body["operationId"]
            post_begin = time.monotonic()
            try:
                result = success(debit_url, "POST", request_body, terminal_token, args.post_timeout_seconds)
                post_duration = time.monotonic() - post_begin
                return operation_id, started_at, expected, result["state"], post_duration, queued, None
            except Exception as error:
                message = str(error).replace("\r", " ").replace("\n", " ")[:300]
                return operation_id, started_at, expected, None, time.monotonic() - post_begin, queued, \
                    type(error).__name__ + ": " + message
            finally:
                slots.release()
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as executor:
            futures = []
            for i in range(total):
                delay = started + i / args.rate - time.monotonic()
                if delay > 0:
                    time.sleep(delay)
                if not slots.acquire(blocking=False):
                    dropped += 1
                    dropped_ids.add(f"debit-{load_run}-{i}")
                    if len(failure_samples) < 100:
                        failure_samples.append({"operation_id": f"debit-{load_run}-{i}", "state": None,
                            "reason": "driver concurrency limit reached before POST"})
                    continue
                futures.append((i, executor.submit(perform, i)))
            dispatch_seconds = time.monotonic() - started
            concurrent.futures.wait([future for _, future in futures])
            for index, future in futures:
                operation_id, started_at, expected, state, post_duration, queued, failure_reason = future.result()
                request_started_at[operation_id] = started_at
                expected_states[operation_id] = expected
                post_durations.append(post_duration * 1000)
                queue_delays.append(queued * 1000)
                if failure_reason is not None:
                    post_failure_ids.add(operation_id)
                    failure_reasons[failure_reason.split(":", 1)[0]] += 1
                    if len(failure_samples) < 100:
                        failure_samples.append({"operation_id": operation_id, "state": state,
                            "reason": failure_reason})
        monitor_stop.set()
        monitoring.join(10)
        load_finished_at_us = int(time.time() * 1_000_000)
        save_load_request_starts(root, request_started_at)
        report.update(requests=total, requests_sent=len(futures), dropped_requests=dropped,
            concurrency=args.concurrency, seconds=round(time.monotonic() - started, 2),
            load_started_at_epoch_microseconds=load_started_at_us,
            load_finished_at_epoch_microseconds=load_finished_at_us,
            failures=len(post_failure_ids | dropped_ids),
            failure_reasons=dict(failure_reasons), failure_samples=failure_samples,
            dispatch_seconds=round(dispatch_seconds, 2), queue_p95_ms=percentile(queue_delays, .95),
            queue_max_ms=max(queue_delays, default=0),
            p50_ms=None, p95_ms=None, p99_ms=None,
            post_p50_ms=percentile(post_durations, .5), post_p95_ms=percentile(post_durations, .95),
            post_p99_ms=percentile(post_durations, .99), end_to_end_p95_target_ms=500)
        try:
            report["oceanbase_sql_waits"] = oceanbase_sql_wait_summary(
                load_started_at_us, load_finished_at_us)
        except (RuntimeError, ValueError) as error:
            report["oceanbase_sql_waits_error"] = type(error).__name__ + ": " + str(error)
    save_report(root, report)
    print(json.dumps(report), flush=True)

    def verify_results():
        report["phase"] = "recovery"

        def unresolved_count():
            count = int(sql(
                f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit "
                "WHERE state NOT IN ('COMPLETED','REJECTED');"))
            report["unresolved_transactions"] = count
            report["recovery_wait_seconds"] = round(time.monotonic() - recovery_started, 2)
            save_report(root, report)
            return count

        recovery_started = time.monotonic()
        report["recovery_wait_seconds"] = wait_for_recovery(unresolved_count)
        report["phase"] = "verification"
        report["account_journal_count"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[0]}.account_journal WHERE operation_type='DEBIT';"))
        report["transaction_completed"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE state='COMPLETED';"))
        report["transaction_rejected"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE state='REJECTED';"))
        report["transaction_count"] = int(sql(f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit;"))
        report["load_transaction_count"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE source_ref LIKE 'debit-{load_run}-%';")) \
            if args.duration else None
        report["load_transactions_missing"] = len(futures) - report["load_transaction_count"] \
            if args.duration else None
        if args.duration:
            terminal_rows = []
            epoch_offset = database_epoch_offset()
            terminal_rows_text = sql(
                f"SELECT operation_id,state,UNIX_TIMESTAMP(update_time)+{epoch_offset} FROM {schemas[2]}.transaction_debit "
                f"WHERE operation_id LIKE 'debit-{load_run}-%';")
            report["database_epoch_offset_seconds"] = epoch_offset
            for row in terminal_rows_text.splitlines():
                fields = row.split("\t")
                if len(fields) == 3:
                    terminal_rows.append((fields[0], fields[1], fields[2]))
            durations, terminal_failures, terminal_samples, terminal_failure_ids = load_terminal_results(
                terminal_rows, request_started_at, expected_states)
            failure_reasons.update(terminal_failures)
            for sample in terminal_samples:
                if len(failure_samples) == 100:
                    break
                failure_samples.append(sample)
            report["failures"] = len(post_failure_ids | dropped_ids | terminal_failure_ids)
            report["failure_reasons"] = dict(failure_reasons)
            report["failure_samples"] = failure_samples
            report["load_terminal_failure_reasons"] = terminal_failures
            report["p50_ms"] = percentile(durations, .5)
            report["p95_ms"] = percentile(durations, .95)
            report["p99_ms"] = percentile(durations, .99)
            report["end_to_end_p95_target_met"] = report["p95_ms"] is not None \
                and report["p95_ms"] < report["end_to_end_p95_target_ms"]
            risk_after = risk_timings(urls["risk"][1])
            buckets = {key: value - risk_before.get(key, 0) for key, value in risk_after.items()}
            report["risk_http_buckets"] = buckets
            report["risk_http_p95_below_500ms"] = risk_p95_below_500ms(buckets)
        assert report["account_journal_count"] == report["transaction_completed"], \
            "Account debit journal count does not match completed transactions"
        if args.duration:
            assert report["load_transaction_count"] == len(futures), \
                "Persisted load transactions do not match requests sent by the driver"
        report["risk_posted_count"] = int(sql(
            f"SELECT COALESCE(SUM(posted_count),0) FROM {schemas[1]}.risk_usage_window WHERE subject_type='ACCOUNT';"))
        assert report["risk_posted_count"] == report["transaction_completed"], \
            "Risk posted count does not match completed transactions"
        report["risk_decision_count"] = int(sql(f"SELECT COUNT(*) FROM {schemas[1]}.risk_decision;"))
        assert report["risk_decision_count"] == report["transaction_count"], \
            "Risk decision count does not match transaction count"
        report["risk_reserved_count"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[1]}.risk_usage_window WHERE reserved_count<>0 OR reserved_amount<>0;"))
        assert report["risk_reserved_count"] == 0, "Risk reservations remain after the recovery window"
        funded_accounts = int(sql(f"SELECT COUNT(*) FROM {schemas[0]}.account_record;"))
        report["account_count"] = funded_accounts
        report["expected_balance"] = str(
            Decimal(funded_accounts * 1000) - Decimal(report["transaction_completed"]) / 100)
        report["actual_balance"] = sql(f"SELECT SUM(book_balance) FROM {schemas[0]}.account_balance;")
        assert Decimal(report["actual_balance"]) == Decimal(report["expected_balance"]), \
            "Account balances do not match completed debit transactions"
        report["unbalanced_journal_count"] = int(sql(
            f"SELECT COUNT(*) FROM (SELECT journal_id FROM {schemas[0]}.account_journal_line "
            "GROUP BY journal_id HAVING SUM(debit_amount)<>SUM(credit_amount)) x;"))
        assert report["unbalanced_journal_count"] == 0, "Unbalanced account journals were found"
        report["outbox_debit_count"] = int(sql(
            f"SELECT COUNT(*) FROM {schemas[0]}.account_outbox o JOIN {schemas[0]}.account_journal j "
            "ON j.operation_id = o.operation_id WHERE j.operation_type='DEBIT';"))
        assert report["outbox_debit_count"] == report["account_journal_count"], \
            "Account debit outbox count does not match debit journals"
        report["accounting_consistent"] = True
        if args.duration:
            report["load_delivery_complete"] = report["requests_sent"] == report["requests"] \
                and report["failures"] == 0
            report["capacity_target_met"] = report["load_delivery_complete"]
            assert report["load_delivery_complete"], "The driver did not deliver all planned requests successfully"

    verify_and_save_report(root, report, verify_results)
    print(json.dumps(report), flush=True)


def resume_runtime_configuration(service_configuration, args):
    runtime_configuration = dict(service_configuration)
    runtime_configuration.update(driver_concurrency=args.concurrency, arrival_rate_per_second=args.rate,
        post_timeout_seconds=args.post_timeout_seconds,
        application_startup_timeout_seconds=SERVICE_STARTUP_TIMEOUT_SECONDS)
    return runtime_configuration


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--directory", required=True)
    parser.add_argument("--duration", type=int, default=0)
    parser.add_argument("--rate", type=float, default=3200 / 60)
    parser.add_argument("--accounts", type=int, default=400)
    parser.add_argument("--concurrency", type=int, choices=DRIVER_CONCURRENCY_CHOICES, default=500)
    parser.add_argument("--application-pool-size", type=int, choices=(32, 64, 96, 128), default=64)
    parser.add_argument("--transaction-pool-size", type=int, choices=(32, 64, 96, 128, 192, 256), default=64)
    parser.add_argument("--transaction-recovery-workers", type=int,
        choices=TRANSACTION_RECOVERY_WORKER_CHOICES, default=8)
    parser.add_argument("--downstream-concurrency", type=int, choices=(16, 32, 64), default=32)
    parser.add_argument("--downstream-timeout-seconds", type=int, choices=(5, 10, 15, 30, 60), default=5)
    parser.add_argument("--transaction-memory-limit", choices=("1g", "1536m", "2g"), default="1536m")
    parser.add_argument("--post-timeout-seconds", type=int, choices=(20, 30, 60, 90, 120), default=90)
    parser.add_argument("--keep", action="store_true")
    parser.add_argument("--resume", action="store_true")
    parser.add_argument("--prepare-only", action="store_true")
    parser.add_argument("--reuse-fixtures", action="store_true")
    parser.add_argument("--local-docker", action="store_true",
        help="run isolated application containers through loopback-published ports on the local Docker engine")
    args = parser.parse_args()
    if args.local_docker:
        require_local_docker_engine()
    ensure_file_descriptor_limit(args.concurrency)
    root = Path(args.directory).resolve()
    os.umask(0o077)
    if args.resume:
        state = json.loads((root / "runtime.json").read_text())
        realm = json.loads((root / "realm.json").read_text())
        clients = {c["clientId"]: (c["secret"], c["optionalClientScopes"]) for c in realm["clients"] if "secret" in c}
        for module, (_, url) in state["urls"].items():
            wait(url + "/actuator/health", seconds=SERVICE_STARTUP_TIMEOUT_SECONDS,
                 container_name=f"onecard-p3-{module}-{state['run']}")
        runtime_configuration = resume_runtime_configuration(
            state.get("runtime_configuration", {"services": "reused by --resume"}), args)
        report = {"run": state["run"], "runtime_configuration": runtime_configuration}
        run_with_report(root, report, lambda: exercise(args, root, state["run"], state["schemas"],
            state["urls"], clients, state["token_url"], report))
        return
    run = uuid.uuid4().hex[:10]
    containers, schemas, users = [], [], []
    base_image = os.environ.get("PHASE3_APPLICATION_IMAGE") or command(
        "docker", "inspect", "-f", "{{.Config.Image}}", "onecard-dev-account-phase2")
    network = os.environ.get("PHASE3_DOCKER_NETWORK", "onecard-dev_onecard-private")
    database_tenant = database_tenant_name()
    idp = "onecard-p3-idp-" + run
    issuer = f"http://{idp}:8080/realms/phase3"
    clients = {}

    def client(name, audience, scopes):
        secret = secrets.token_urlsafe(32)
        clients[name] = (secret, scopes)
        return {"clientId": name, "secret": secret, "enabled": True, "protocol": "openid-connect",
                "serviceAccountsEnabled": True, "standardFlowEnabled": False, "directAccessGrantsEnabled": False,
                "optionalClientScopes": scopes, "protocolMappers": [{"name": "audience", "protocol": "openid-connect",
                    "protocolMapper": "oidc-audience-mapper", "config": {"included.client.audience": audience,
                        "access.token.claim": "true", "id.token.claim": "false"}}]}

    realm_clients = [client("onecard-risk-to-account", "onecard-account-service", ["onecard.account.balance.read"]),
        client("onecard-transaction-to-account", "onecard-account-service", TRANSACTION_ACCOUNT_SCOPES),
        client("onecard-transaction-to-risk", "onecard-risk-service", ["onecard.risk.evaluate", "onecard.risk.outcome"]),
        client("phase3-fixture", "onecard-account-service", ["onecard.account.card.manage", "onecard.account.funds.credit", "onecard.account.balance.read"]),
        client("phase3-terminal", "onecard-transaction-service", ["onecard.transaction.debit"])]
    realm_clients += [{"clientId": name, "enabled": True, "protocol": "openid-connect", "publicClient": True,
        "standardFlowEnabled": False, "directAccessGrantsEnabled": False} for name in
        ("onecard-account-service", "onecard-risk-service", "onecard-transaction-service")]
    realm = {"realm": "phase3", "enabled": True, "accessTokenLifespan": 3600, "clients": realm_clients,
        "clientScopes": [{"name": scope, "protocol": "openid-connect", "attributes": {"include.in.token.scope": "true"}}
                         for scope in sorted({s for _, scopes in clients.values() for s in scopes})]}
    (root / "realm.json").write_text(json.dumps(realm))

    def start(name, image, env, jar=None, hosts=None, memory_limit="1g", container_port=8080):
        env_path = root / (name + ".env")
        env_path.write_text("\n".join(f"{key}={value}" for key, value in env.items()) + "\n")
        cmd = ["docker", "run", "-d", "--name", name, "--network", network, "--memory", memory_limit,
               "--env-file", str(env_path)]
        if args.local_docker:
            host_port = os.environ.get(f"PHASE3_LOCAL_PORT_{container_port}")
            if not host_port:
                raise RuntimeError(f"PHASE3_LOCAL_PORT_{container_port} must be configured")
            cmd += ["--publish", f"127.0.0.1:{host_port}:{container_port}"]
            print(f"Local loopback mapping requested for {name}:{container_port}", flush=True)
        if jar:
            cmd += ["-v", f"{root / jar}:/app/app.jar:ro"]
        else:
            cmd += ["-v", f"{root / 'realm.json'}:/opt/keycloak/data/import/realm.json:ro"]
        for host, ip in (hosts or {}).items():
            cmd += ["--add-host", f"{host}:{ip}"]
        cmd += [image]
        if not jar:
            cmd += ["start-dev", "--import-realm"]
        containers.append(name)
        command(*cmd)
        if args.local_docker:
            bindings = command("docker", "inspect", "--format", "{{json .HostConfig.PortBindings}}", name)
            print(f"Local loopback mapping configured for {name}: {bindings}", flush=True)
        return address(name)

    phase = "identity_startup"
    try:
        image = keycloak_image()
        idp_ip = start(idp, image, {"KC_HTTP_ENABLED": "true", "KC_HTTP_HOST": "0.0.0.0",
            "KC_HOSTNAME": f"http://{idp}:8080",
            "KC_HOSTNAME_STRICT": "false", "JAVA_OPTS_APPEND": "-Xms256m -Xmx640m"})
        service_token_url = f"http://{idp}:8080/realms/phase3/protocol/openid-connect/token"
        external_idp_url = local_published_url(idp, 8080) if args.local_docker else f"http://{idp_ip}:8080"
        token_url = external_idp_url + "/realms/phase3/protocol/openid-connect/token"
        wait(external_idp_url + "/realms/phase3/.well-known/openid-configuration",
            seconds=KEYCLOAK_STARTUP_TIMEOUT_SECONDS, container_name=idp)
        print("Isolated identity ready", flush=True)

        def token(name):
            secret, scopes = clients[name]
            return client_token(token_url, name, secret, scopes)

        common = {"SPRING_PROFILES_ACTIVE": "dev", "SPRING_CLOUD_NACOS_CONFIG_ENABLED": "false",
            "SPRING_CLOUD_NACOS_DISCOVERY_ENABLED": "false", "JAVA_TOOL_OPTIONS": "-Xms128m -Xmx640m",
            "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE": str(args.application_pool_size),
            "SPRING_THREADS_VIRTUAL_ENABLED": "true",
            "SERVICE_OIDC_TOKEN_URI": service_token_url,
            "OIDC_ISSUER_URI": issuer, "OIDC_JWK_SET_URI": f"http://{idp_ip}:8080/realms/phase3/protocol/openid-connect/certs"}
        urls = {}
        phase = "schema_setup"
        for module, port in [("account", 8082), ("risk", 8088), ("transaction", 8083)]:
            schema = f"p3_{module}_{run}"
            user = f"p3_{module[:3]}_{run}"
            schemas.append(schema)
            users.append(user)
            password = secrets.token_hex(24)
            sql(f"CREATE DATABASE {schema}; CREATE USER '{user}' IDENTIFIED BY '{password}'; "
                f"GRANT SELECT,INSERT,UPDATE,DELETE ON {schema}.* TO '{user}';")
            prefix = module.upper()
            env = dict(common, **{f"{prefix}_DB_ENABLED": "true", f"{prefix}_DB_SCHEMA": schema,
                f"{prefix}_DB_URL": database_url(schema),
                f"{prefix}_DB_USERNAME": user + "@" + database_tenant, f"{prefix}_DB_PASSWORD": password,
                f"{prefix}_DB_MIGRATION_URL": database_url(schema),
                f"{prefix}_DB_MIGRATION_USERNAME": "root@" + database_tenant,
                f"{prefix}_DB_MIGRATION_PASSWORD": ""})
            env["SERVER_PORT"] = str(port)
            hosts = {}
            if module == "account":
                env.update(ACCOUNT_CARD_MANAGE_CLIENTS="phase3-fixture", ACCOUNT_FUNDS_CREDIT_CLIENTS="phase3-fixture",
                    ACCOUNT_BALANCE_READ_CLIENTS="phase3-fixture,onecard-risk-to-account,onecard-transaction-to-account")
            if module == "risk":
                hosts["onecard-account-service"] = urls["account"][0]
                env.update(RISK_ACCOUNT_CLIENT_SECRET=clients["onecard-risk-to-account"][0],
                    SPRING_CLOUD_OPENFEIGN_OAUTH2_ENABLED="true", ONECARD_RISK_API_ENABLED="true",
                    SPRING_CLOUD_OPENFEIGN_CLIENT_CONFIG_ONECARDACCOUNTSERVICE_URL="http://onecard-account-service:8082")
            if module == "transaction":
                env["JAVA_TOOL_OPTIONS"] = transaction_java_options(args.transaction_memory_limit)
                hosts = {"onecard-account-service": urls["account"][0], "onecard-risk-service": urls["risk"][0]}
                env.update(SERVICE_ACCOUNT_CLIENT_SECRET=clients["onecard-transaction-to-account"][0],
                    SERVICE_ACCOUNT_CLIENT_ID="onecard-transaction-to-account",
                    SERVICE_RISK_CLIENT_SECRET=clients["onecard-transaction-to-risk"][0],
                    SERVICE_RISK_CLIENT_ID="onecard-transaction-to-risk",
                    ONECARD_TRANSACTION_API_ENABLED="true", ONECARD_TRANSACTION_API_ALLOWEDCLIENTS="phase3-terminal",
                    ONECARD_SECURITY_ISSUERURI=issuer, SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI=common["OIDC_JWK_SET_URI"],
                    SPRING_CLOUD_OPENFEIGN_CLIENT_CONFIG_ONECARDACCOUNTSERVICE_URL="http://onecard-account-service:8082",
                    SPRING_CLOUD_OPENFEIGN_CLIENT_CONFIG_ONECARDRISKSERVICE_URL="http://onecard-risk-service:8088",
                    ONECARD_TRANSACTION_RECOVERY_ENABLED="true",
                    TRANSACTION_RECOVERY_WORKER_COUNT=str(args.transaction_recovery_workers))
                env["SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE"] = str(args.transaction_pool_size)
            if module in ("risk", "transaction"):
                overrides = {"spring.cloud.openfeign.client.config.onecard-account-service.url": "http://onecard-account-service:8082"}
                overrides.update(downstream_overrides(args.downstream_concurrency,
                    args.downstream_timeout_seconds))
                if module == "transaction":
                    overrides["spring.cloud.openfeign.client.config.onecard-risk-service.url"] = "http://onecard-risk-service:8088"
                env["SPRING_APPLICATION_JSON"] = json.dumps(overrides)
            name = f"onecard-p3-{module}-{run}"
            memory_limit = args.transaction_memory_limit if module == "transaction" else "1g"
            phase = module + "_startup"
            ip = start(name, base_image, env, module + ".jar", hosts, memory_limit, port)
            external_url = local_published_url(name, port) if args.local_docker else f"http://{ip}:{port}"
            wait(external_url + "/actuator/health", seconds=SERVICE_STARTUP_TIMEOUT_SECONDS,
                 container_name=name)
            urls[module] = (ip, external_url)
            print(module + " ready", flush=True)
        phase = "fixture_setup"
        risk_schema = schemas[1]
        sql(f"INSERT INTO {risk_schema}.risk_rule_version (version_id,account_single,account_daily,account_count,card_single,card_daily,card_count,actor_id,change_reason) "
            "VALUES(1,0.05,10000,1000000,0.05,10000,1000000,'fixture','Isolated test fixture'); "
            f"UPDATE {risk_schema}.risk_rule_head SET version_id=1 WHERE head_id=1;")
        runtime_configuration = {"application_pool_size": args.application_pool_size,
            "transaction_pool_size": args.transaction_pool_size,
            "transaction_memory_limit": args.transaction_memory_limit,
            "transaction_java_options": transaction_java_options(args.transaction_memory_limit),
            "transaction_recovery_worker_count": args.transaction_recovery_workers,
            "downstream_concurrency": args.downstream_concurrency,
            "downstream_timeout_seconds": args.downstream_timeout_seconds,
            "driver_concurrency": args.concurrency, "arrival_rate_per_second": args.rate,
            "post_timeout_seconds": args.post_timeout_seconds,
            "local_docker": args.local_docker,
            "database_tenant": database_tenant,
            "oceanbase_query_timeout_microseconds": OCEANBASE_QUERY_TIMEOUT_MICROSECONDS,
            "application_startup_timeout_seconds": SERVICE_STARTUP_TIMEOUT_SECONDS}
        (root / "runtime.json").write_text(json.dumps({"run": run, "schemas": schemas, "urls": urls,
            "token_url": token_url, "runtime_configuration": runtime_configuration}))
        report = {"run": run, "runtime_configuration": runtime_configuration}
        run_with_report(root, report, lambda: exercise(args, root, run, schemas, urls, clients, token_url, report))
    except Exception as error:
        save_startup_failure(root, run, phase, error, containers)
        raise
    finally:
        if not args.keep:
            for name in reversed(containers):
                command("docker", "rm", "-f", name)
            for schema in schemas:
                sql(f"DROP DATABASE IF EXISTS {schema};")
            for user in users:
                sql(f"DROP USER IF EXISTS '{user}';")
            for path in root.glob("*.env"):
                path.unlink()
            (root / "realm.json").unlink(missing_ok=True)


if __name__ == "__main__":
    main()
