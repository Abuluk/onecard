"""Crash the development OceanBase while real three-service debits are in flight.

Requires a completed phase3-three-service.py --keep run on the same Docker host.
Only synthetic fixture accounts are used. The shared development database restarts.
"""
import argparse
import concurrent.futures
from decimal import Decimal
import importlib.util
import json
from pathlib import Path
import time
import uuid


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--directory", required=True)
    args = parser.parse_args()
    root = Path(args.directory).resolve()
    spec = importlib.util.spec_from_file_location("phase3", Path(__file__).with_name("phase3-three-service.py"))
    app = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(app)
    state = json.loads((root / "runtime.json").read_text())
    account, risk, transaction = state["schemas"]
    assert app.sql(f"SELECT COUNT(*) FROM {transaction}.transaction_debit WHERE state NOT IN ('COMPLETED','REJECTED');") == "0", "Resolve the preceding load before fault injection"
    realm = json.loads((root / "realm.json").read_text())
    client = next(c for c in realm["clients"] if c["clientId"] == "phase3-terminal")
    status, credential = app.request(state["token_url"], "POST", {"grant_type": "client_credentials",
        "client_id": client["clientId"], "client_secret": client["secret"],
        "scope": "onecard.transaction.debit"}, form=True)
    assert status == 200, "Terminal credentials were rejected"
    token = credential["access_token"]
    debit_url = state["urls"]["transaction"][1] + "/api/transactions/internal/v1/debits"
    fixtures = app.sql(f"SELECT account_id,card_id FROM {account}.account_card ORDER BY account_id LIMIT 40;")
    run = "fault-" + uuid.uuid4().hex[:12]
    intents = [{"operationId": f"{run}-{i}", "accountId": aid, "cardId": cid, "amount": "0.01",
        "currency": "CNY", "sourceType": "FAULT_VERIFICATION", "sourceRef": f"{run}-{i}"}
        for i, (aid, cid) in enumerate(line.split("\t") for line in fixtures.splitlines())]
    assert len(intents) == 40, "Forty synthetic fixture accounts are required"
    keys = ",".join("'" + intent["operationId"] + "'" for intent in intents)
    baseline_balance = Decimal(app.sql(f"SELECT SUM(book_balance) FROM {account}.account_balance;"))
    database = "onecard-dev-onecard-oceanbase-1"
    crashed = False
    responses = {}

    def submit(intent):
        try:
            return intent["operationId"], app.request(debit_url, "POST", intent, token)
        except (OSError, ValueError):
            return intent["operationId"], None

    try:
        with concurrent.futures.ThreadPoolExecutor(max_workers=40) as executor:
            futures = [executor.submit(submit, intent) for intent in intents]
            deadline = time.monotonic() + 90
            in_flight = 0
            while time.monotonic() < deadline:
                in_flight = int(app.sql(f"SELECT COUNT(*) FROM {transaction}.transaction_debit WHERE operation_id IN ({keys}) AND state='DEBIT_UNKNOWN';"))
                if in_flight:
                    break
                time.sleep(.05)
            assert in_flight > 0, "No debit entered the account-call boundary before injection"
            crash_time = time.monotonic()
            app.command("docker", "kill", "-s", "KILL", database)
            crashed = True
            app.command("docker", "start", database)
            print("OceanBase killed with unresolved debits at the account-call boundary; waiting for recovery", flush=True)
            for future in futures:
                operation, response = future.result()
                responses[operation] = response
        deadline = time.monotonic() + 600
        while time.monotonic() < deadline:
            try:
                if app.sql("SELECT 1;") == "1":
                    break
            except RuntimeError:
                pass
            time.sleep(2)
        else:
            raise AssertionError("OceanBase did not recover within ten minutes")
        crashed = False
        database_recovery_seconds = time.monotonic() - crash_time
        remaining = {intent["operationId"]: intent for intent in intents}
        resubmitted = set()
        completed = {}
        deadline = time.monotonic() + 240
        while remaining and time.monotonic() < deadline:
            for operation, intent in list(remaining.items()):
                try:
                    code, response = app.request(debit_url + "/" + operation, token=token)
                    if response.get("code") == "NOT_FOUND" and operation not in resubmitted:
                        # A registration lost before commit needs the original client intent.
                        resubmitted.add(operation)
                        app.request(debit_url, "POST", intent, token)
                    elif code == 200 and response.get("code") == "SUCCESS":
                        value = response["data"]
                        assert value["state"] not in ("REJECTED", "NEED_REVIEW"), "Valid debit reached an unexpected terminal state"
                        if value["state"] == "COMPLETED":
                            completed[operation] = value
                            del remaining[operation]
                except (OSError, ValueError):
                    pass
            if remaining:
                time.sleep(.5)
        assert not remaining, f"Automatic recovery left {len(remaining)} registered intents unresolved"
        for intent in intents:
            operation = intent["operationId"]
            repeated = app.success(debit_url, "POST", intent, token)
            assert repeated == completed[operation], "A same-key retry changed the committed result"
            original = responses[operation]
            if original and original[0] == 200 and original[1].get("code") == "SUCCESS":
                previous = original[1]["data"]
                if previous["state"] == "COMPLETED":
                    assert previous == repeated, "A success observed before the crash was not durable"
        journal_count = int(app.sql(f"SELECT COUNT(*) FROM {account}.account_journal WHERE operation_id IN ({keys});"))
        assert journal_count == len(intents)
        assert app.sql(f"SELECT COUNT(*) FROM {transaction}.transaction_debit WHERE operation_id IN ({keys}) AND state='COMPLETED';") == str(len(intents))
        assert app.sql(f"SELECT COUNT(*) FROM {risk}.risk_decision WHERE operation_id IN ({keys}) AND reason='POSTED' AND usage_reserved=0;") == str(len(intents))
        assert app.sql(f"SELECT COUNT(*) FROM {account}.account_outbox WHERE operation_id IN ({keys}) AND event_type='FUNDS_DEBITED';") == str(len(intents))
        assert app.sql(f"SELECT COUNT(*) FROM (SELECT journal_id FROM {account}.account_journal_line WHERE journal_id IN (SELECT journal_id FROM {account}.account_journal WHERE operation_id IN ({keys})) GROUP BY journal_id HAVING SUM(debit_amount)<>SUM(credit_amount)) x;") == "0"
        assert Decimal(app.sql(f"SELECT SUM(book_balance) FROM {account}.account_balance;")) == baseline_balance - Decimal(len(intents)) / 100
        report = {"run": run, "intents": len(intents), "debit_unknown_at_kill": in_flight,
            "database_recovery_seconds": round(database_recovery_seconds, 2),
            "total_recovery_seconds": round(time.monotonic() - crash_time, 2),
            "uncommitted_registrations_resubmitted_with_original_key": len(resubmitted),
            "completed": len(completed), "journals": journal_count, "outbox_events": len(intents),
            "balance_and_double_entry": "passed", "same_key_retry": "passed"}
        (root / "fault-report.json").write_text(json.dumps(report, indent=2))
        print(json.dumps(report), flush=True)
    finally:
        if crashed:
            app.command("docker", "start", database)


if __name__ == "__main__":
    main()
