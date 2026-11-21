"""Retry persisted phase3 debit operations through the authenticated HTTP API."""
import argparse
import concurrent.futures
import json
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


def command(*args, data=None):
    result = subprocess.run(args, input=data, text=True, capture_output=True)
    if result.returncode:
        raise RuntimeError(result.stderr.strip() or args[0])
    return result.stdout.strip()


def request(url, method="GET", body=None, token=None, form=False):
    headers = {"Authorization": "Bearer " + token} if token else {}
    payload = None
    if body is not None:
        headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
        payload = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=payload, headers=headers, method=method), timeout=20) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read())


def token(token_url, client_id, secret):
    status, result = request(token_url, "POST", {"grant_type": "client_credentials", "client_id": client_id,
        "client_secret": secret, "scope": "onecard.transaction.debit"}, form=True)
    if status != 200:
        raise RuntimeError(f"token request failed: HTTP {status}")
    return result["access_token"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--directory", required=True)
    parser.add_argument("--concurrency", type=int, default=8)
    parser.add_argument("--attempts", type=int, default=3)
    args = parser.parse_args()
    root = Path(args.directory).resolve()
    state = json.loads((root / "runtime.json").read_text())
    realm = json.loads((root / "realm.json").read_text())
    terminal = next(client for client in realm["clients"] if client["clientId"] == "phase3-terminal")
    run = state["run"]
    schema = state["schemas"][2]
    transaction_ip = command("docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}",
        f"onecard-p3-transaction-{run}")
    debit_url = f"http://{transaction_ip}:8083/api/transactions/internal/v1/debits"
    token_url = state["token_url"]
    rows = command("docker", "exec", "-i", "onecard-dev-onecard-oceanbase-1", "obclient", "-h", "127.0.0.1",
        "-u", "root@onecard", "-P", "2881", "-N", data=(
            f"SELECT operation_id,account_id,card_id,amount,currency,source_type,source_ref "
            f"FROM {schema}.transaction_debit WHERE state NOT IN (\"COMPLETED\",\"REJECTED\");"))
    operations = []
    for line in rows.splitlines():
        fields = line.split("\t")
        if len(fields) == 7:
            operations.append(dict(zip(("operationId", "accountId", "cardId", "amount", "currency", "sourceType", "sourceRef"), fields)))
    print(json.dumps({"pending_at_start": len(operations), "concurrency": args.concurrency}), flush=True)
    access = [token(token_url, terminal["clientId"], terminal["secret"])]
    token_lock = threading.Lock()

    def current_token():
        return access[0]

    def refresh_token():
        with token_lock:
            access[0] = token(token_url, terminal["clientId"], terminal["secret"])
            return access[0]

    def retry(operation):
        last = "unknown"
        for attempt in range(args.attempts):
            try:
                status, result = request(debit_url, "POST", operation, current_token())
                if status == 401:
                    status, result = request(debit_url, "POST", operation, refresh_token())
                last = result.get("code", f"HTTP_{status}")
                if status in (200, 201) and last == "SUCCESS":
                    return result["data"].get("state", "unknown")
            except Exception as error:
                last = type(error).__name__
            time.sleep(min(2, attempt + 1))
        return "FAILED:" + last

    with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as executor:
        states = list(executor.map(retry, operations))
    counts = {}
    for state in states:
        counts[state] = counts.get(state, 0) + 1
    print(json.dumps({"retried": len(states), "states": counts}), flush=True)


if __name__ == "__main__":
    main()
