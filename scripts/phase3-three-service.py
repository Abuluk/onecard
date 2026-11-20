"""Run on the development host with current jars in --directory.

Creates isolated schemas, least-privilege runtime users and client credentials.
All HTTP calls exercise real account, risk and transaction applications.
"""
import argparse
import concurrent.futures
from decimal import Decimal
import json
import os
from pathlib import Path
import secrets
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid


def command(*args, data=None):
    result = subprocess.run(args, input=data, text=True, capture_output=True)
    if result.returncode:
        raise RuntimeError("Development command failed: " + args[0])
    return result.stdout.strip()


def sql(statement):
    return command("docker", "exec", "-i", "onecard-dev-onecard-oceanbase-1", "obclient", "-h", "127.0.0.1",
                   "-u", "root@onecard", "-P", "2881", "-N", data=statement)


def request(url, method="GET", body=None, token=None, form=False):
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
        body = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read())


def success(url, method="GET", body=None, token=None):
    status, result = request(url, method, body, token)
    if status not in (200, 201) or result.get("code") != "SUCCESS":
        raise AssertionError(f"Business request failed: HTTP {status} code={result.get('code')}")
    return result["data"]


def address(name):
    return command("docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", name)


def wait(url, seconds=360):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            if request(url)[0] == 200:
                return
        except (OSError, ValueError):
            pass
        time.sleep(2)
    raise RuntimeError("Service startup timed out")


def exercise(args, root, run, schemas, urls, clients, token_url):
    def token(name):
        secret, scopes = clients[name]
        status, result = request(token_url, "POST", {"grant_type": "client_credentials", "client_id": name,
            "client_secret": secret, "scope": " ".join(scopes)}, form=True)
        if status != 200:
            raise RuntimeError("Client credentials rejected for " + name)
        return result["access_token"]
    fixture_token, terminal_token = token("phase3-fixture"), token("phase3-terminal")
    account_url = urls["account"][1] + "/api/account/internal/v1"
    debit_url = urls["transaction"][1] + "/api/transactions/internal/v1/debits"
    fixtures = []
    for i in range(40 if args.duration else 2):
        key = f"fixture-{run}-{i}"
        account = success(account_url + "/accounts", "POST", {"operationId": key, "subjectSource": "phase3", "subjectRef": key, "currency": "CNY"}, fixture_token)
        card = success(account_url + "/cards", "POST", {"operationId": key + "-card", "issuer": "phase3", "cardToken": "synthetic-" + key}, fixture_token)
        aid, cid = account["accountId"], card["cardId"]
        success(f"{account_url}/accounts/{aid}/cards/{cid}", "PUT", {"operationId": key + "-bind", "reason": "fixture"}, fixture_token)
        success(account_url + "/funds/credits", "POST", {"operationId": key + "-credit", "accountId": aid, "amount": "1000.00", "currency": "CNY", "sourceType": "TOP_UP", "sourceRef": key}, fixture_token)
        fixtures.append((aid, cid))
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
    report = {"run": run, "three_service_smoke": "passed", "runtime_database_permissions": "DML only"}
    print("Real three-service authenticated debit and retry passed", flush=True)
    if args.duration:
        initial_completed = int(sql(f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE state='COMPLETED';"))
        load_run = uuid.uuid4().hex[:10]
        durations, failures = [], []
        resource_samples = []
        monitor_stop = threading.Event()
        def monitor():
            names = [f"onecard-p3-{module}-{run}" for module in ("account", "risk", "transaction", "idp")]
            names.append("onecard-dev-onecard-oceanbase-1")
            while not monitor_stop.is_set():
                snapshot = command("docker", "stats", "--no-stream", "--format", "{{json .}}", *names)
                resource_samples.append({"time": time.time(), "containers": [json.loads(line) for line in snapshot.splitlines()]})
                (root / "resources.json").write_text(json.dumps(resource_samples))
                monitor_stop.wait(30)
        monitoring = threading.Thread(target=monitor, daemon=True)
        monitoring.start()
        started = time.monotonic()
        total = round(args.duration * args.rate)
        def perform(i):
            begin = time.monotonic()
            try:
                result = success(debit_url, "POST", debit(i + 10, "0.06" if i % 20 == 0 else "0.01", load_run), terminal_token)
                expected = "REJECTED" if i % 20 == 0 else "COMPLETED"
                return time.monotonic() - begin, result["state"] == expected
            except (OSError, ValueError, AssertionError):
                return time.monotonic() - begin, False
        with concurrent.futures.ThreadPoolExecutor(max_workers=80) as executor:
            futures = []
            for i in range(total):
                delay = started + i / args.rate - time.monotonic()
                if delay > 0:
                    time.sleep(delay)
                futures.append(executor.submit(perform, i))
            for future in futures:
                duration, ok = future.result()
                durations.append(duration * 1000)
                if not ok:
                    failures.append(1)
        monitor_stop.set()
        monitoring.join(10)
        durations.sort()
        report.update(requests=total, seconds=round(time.monotonic() - started, 2), failures=len(failures),
            p50_ms=durations[int(total * .5)], p95_ms=durations[int(total * .95)], p99_ms=durations[int(total * .99)])
    (root / "report.json").write_text(json.dumps(report, indent=2))
    print(json.dumps(report), flush=True)
    report["account_journal_count"] = int(sql(f"SELECT COUNT(*) FROM {schemas[0]}.account_journal WHERE operation_type='DEBIT';"))
    report["transaction_completed"] = int(sql(f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE state='COMPLETED';"))
    assert report["account_journal_count"] == report["transaction_completed"]
    if args.duration:
        assert report["transaction_completed"] == initial_completed + total - (total + 19) // 20
    report["unresolved_transactions"] = int(sql(f"SELECT COUNT(*) FROM {schemas[2]}.transaction_debit WHERE state NOT IN ('COMPLETED','REJECTED');"))
    assert report["unresolved_transactions"] == 0
    report["risk_posted_count"] = int(sql(f"SELECT COALESCE(SUM(posted_count),0) FROM {schemas[1]}.risk_usage_window WHERE subject_type='ACCOUNT';"))
    assert report["risk_posted_count"] == report["transaction_completed"]
    assert sql(f"SELECT COUNT(*) FROM {schemas[1]}.risk_usage_window WHERE reserved_count<>0 OR reserved_amount<>0;") == "0"
    funded_accounts = int(sql(f"SELECT COUNT(*) FROM {schemas[0]}.account_record;"))
    expected_balance = Decimal(funded_accounts * 1000) - Decimal(report["transaction_completed"]) / 100
    assert Decimal(sql(f"SELECT SUM(book_balance) FROM {schemas[0]}.account_balance;")) == expected_balance
    assert sql(f"SELECT COUNT(*) FROM (SELECT journal_id FROM {schemas[0]}.account_journal_line GROUP BY journal_id HAVING SUM(debit_amount)<>SUM(credit_amount)) x;") == "0"
    (root / "report.json").write_text(json.dumps(report, indent=2))
    print(json.dumps(report), flush=True)
    if args.duration:
        assert report["failures"] == 0, "Business outcomes failed under load"
        assert report["p95_ms"] < 500, "Development p95 latency target exceeded"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--directory", required=True)
    parser.add_argument("--duration", type=int, default=0)
    parser.add_argument("--rate", type=float, default=3200 / 60)
    parser.add_argument("--keep", action="store_true")
    parser.add_argument("--resume", action="store_true")
    args = parser.parse_args()
    root = Path(args.directory).resolve()
    os.umask(0o077)
    if args.resume:
        state = json.loads((root / "runtime.json").read_text())
        realm = json.loads((root / "realm.json").read_text())
        clients = {c["clientId"]: (c["secret"], c["optionalClientScopes"]) for c in realm["clients"] if "secret" in c}
        for _, url in state["urls"].values():
            wait(url + "/actuator/health")
        exercise(args, root, state["run"], state["schemas"], state["urls"], clients, state["token_url"])
        return
    run = uuid.uuid4().hex[:10]
    containers, schemas, users = [], [], []
    base_image = command("docker", "inspect", "-f", "{{.Config.Image}}", "onecard-dev-account-phase2")
    network = "onecard-dev_onecard-private"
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
        client("onecard-transaction-to-account", "onecard-account-service", ["onecard.account.balance.read", "onecard.account.funds.debit"]),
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

    def start(name, image, env, jar=None, hosts=None):
        env_path = root / (name + ".env")
        env_path.write_text("\n".join(f"{key}={value}" for key, value in env.items()) + "\n")
        cmd = ["docker", "run", "-d", "--name", name, "--network", network, "--memory", "1g", "--env-file", str(env_path)]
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
        return address(name)

    try:
        image = command("docker", "inspect", "-f", "{{.Config.Image}}", "onecard-dev-keycloak-phase2")
        idp_ip = start(idp, image, {"KC_HTTP_ENABLED": "true", "KC_HOSTNAME": f"http://{idp}:8080",
            "KC_HOSTNAME_STRICT": "false", "JAVA_OPTS_APPEND": "-Xms256m -Xmx640m"})
        token_url = f"http://{idp_ip}:8080/realms/phase3/protocol/openid-connect/token"
        wait(f"http://{idp_ip}:8080/realms/phase3/.well-known/openid-configuration")
        print("Isolated identity ready", flush=True)

        def token(name):
            secret, scopes = clients[name]
            status, result = request(token_url, "POST", {"grant_type": "client_credentials", "client_id": name,
                "client_secret": secret, "scope": " ".join(scopes)}, form=True)
            if status != 200:
                raise RuntimeError("Client credentials rejected for " + name)
            return result["access_token"]

        common = {"SPRING_PROFILES_ACTIVE": "dev", "SPRING_CLOUD_NACOS_CONFIG_ENABLED": "false",
            "SPRING_CLOUD_NACOS_DISCOVERY_ENABLED": "false", "JAVA_TOOL_OPTIONS": "-Xms128m -Xmx640m",
            "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE": "24", "SERVICE_OIDC_TOKEN_URI": token_url,
            "OIDC_ISSUER_URI": issuer, "OIDC_JWK_SET_URI": f"http://{idp_ip}:8080/realms/phase3/protocol/openid-connect/certs"}
        urls = {}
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
                f"{prefix}_DB_URL": f"jdbc:mysql://onecard-oceanbase:2881/{schema}",
                f"{prefix}_DB_USERNAME": user + "@onecard", f"{prefix}_DB_PASSWORD": password,
                f"{prefix}_DB_MIGRATION_USERNAME": "root@onecard", f"{prefix}_DB_MIGRATION_PASSWORD": ""})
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
                hosts = {"onecard-account-service": urls["account"][0], "onecard-risk-service": urls["risk"][0]}
                env.update(SERVICE_ACCOUNT_CLIENT_SECRET=clients["onecard-transaction-to-account"][0],
                    SERVICE_RISK_CLIENT_SECRET=clients["onecard-transaction-to-risk"][0],
                    ONECARD_TRANSACTION_API_ENABLED="true", ONECARD_TRANSACTION_API_ALLOWEDCLIENTS="phase3-terminal",
                    ONECARD_SECURITY_ISSUERURI=issuer, SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI=common["OIDC_JWK_SET_URI"],
                    SPRING_CLOUD_OPENFEIGN_CLIENT_CONFIG_ONECARDACCOUNTSERVICE_URL="http://onecard-account-service:8082",
                    SPRING_CLOUD_OPENFEIGN_CLIENT_CONFIG_ONECARDRISKSERVICE_URL="http://onecard-risk-service:8088",
                    ONECARD_TRANSACTION_RECOVERY_ENABLED="true")
            if module in ("risk", "transaction"):
                overrides = {"spring.cloud.openfeign.client.config.onecard-account-service.url": "http://onecard-account-service:8082"}
                if module == "transaction":
                    overrides["spring.cloud.openfeign.client.config.onecard-risk-service.url"] = "http://onecard-risk-service:8088"
                    overrides["spring.security.oauth2.client.registration.onecard-account-service.scope"] = ["onecard.account.balance.read", "onecard.account.funds.debit"]
                env["SPRING_APPLICATION_JSON"] = json.dumps(overrides)
            name = f"onecard-p3-{module}-{run}"
            ip = start(name, base_image, env, module + ".jar", hosts)
            urls[module] = (ip, f"http://{ip}:{port}")
            wait(urls[module][1] + "/actuator/health")
            print(module + " ready", flush=True)
        risk_schema = schemas[1]
        sql(f"INSERT INTO {risk_schema}.risk_rule_version (version_id,account_single,account_daily,account_count,card_single,card_daily,card_count,actor_id,change_reason) "
            "VALUES(1,0.05,10000,1000000,0.05,10000,1000000,'fixture','Isolated test fixture'); "
            f"UPDATE {risk_schema}.risk_rule_head SET version_id=1 WHERE head_id=1;")
        (root / "runtime.json").write_text(json.dumps({"run": run, "schemas": schemas, "urls": urls, "token_url": token_url}))
        exercise(args, root, run, schemas, urls, clients, token_url)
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
