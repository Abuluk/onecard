import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


SCRIPT_PATH = Path(__file__).parents[1] / "phase3-three-service.py"
SPEC = importlib.util.spec_from_file_location("phase3_three_service", SCRIPT_PATH)
phase3 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(phase3)


class ThreeServiceReportTest(unittest.TestCase):
    def test_request_uses_configured_timeout(self):
        with patch.object(phase3.urllib.request, "urlopen") as urlopen:
            response = urlopen.return_value.__enter__.return_value
            response.read.return_value = b'{"code":"SUCCESS","data":{}}'

            phase3.request("http://service/debits", "POST", {}, timeout=90)

        self.assertEqual(urlopen.call_args.kwargs["timeout"], 90)

    def test_client_token_retries_until_identity_import_is_ready(self):
        with patch.object(phase3, "request", side_effect=[(401, {}), (200, {"access_token": "token"})]), \
             patch.object(phase3.time, "sleep") as sleep:
            token = phase3.client_token("http://idp/token", "phase3-fixture", "secret", ["scope"])

        self.assertEqual(token, "token")
        sleep.assert_called_once_with(1)

    def test_load_request_uses_one_operation_id_for_request_and_expected_state(self):
        def debit(index, amount, run):
            operation_id = f"debit-{run}-{index}"
            return {"operationId": operation_id, "amount": amount}

        rejected, rejected_state = phase3.build_load_request(0, "run", debit)
        approved, approved_state = phase3.build_load_request(1, "run", debit)

        self.assertEqual(rejected["operationId"], "debit-run-0")
        self.assertEqual(rejected_state, "REJECTED")
        self.assertEqual(approved["operationId"], "debit-run-1")
        self.assertEqual(approved_state, "COMPLETED")

    def test_database_epoch_offset_is_read_from_database(self):
        with patch.object(phase3, "sql", return_value="28800"):
            self.assertEqual(phase3.database_epoch_offset(), 28800)

    def test_risk_histogram_without_buckets_is_unavailable(self):
        self.assertIsNone(phase3.risk_p95_below_500ms({}))

    def test_risk_histogram_reports_whether_p95_is_below_500ms(self):
        self.assertTrue(phase3.risk_p95_below_500ms({"0.5": 95, "+Inf": 100}))
        self.assertFalse(phase3.risk_p95_below_500ms({"0.5": 94, "+Inf": 100}))

    def test_load_latency_uses_persisted_terminal_time_and_expected_state(self):
        rows = [
            ("debit-run-1", "COMPLETED", "100.5"),
            ("debit-run-2", "REJECTED", "102.0"),
            ("debit-run-3", "DEBIT_PENDING", "103.0"),
        ]
        started_at = {operation_id: 100 for operation_id in ("debit-run-1", "debit-run-2", "debit-run-3")}
        expected = {"debit-run-1": "COMPLETED", "debit-run-2": "REJECTED", "debit-run-3": "COMPLETED"}

        latencies, failures, samples, failure_ids = phase3.load_terminal_results(rows, started_at, expected)

        self.assertEqual(latencies, [500, 2000])
        self.assertEqual(failures, {"unexpected_state": 1})
        self.assertEqual(samples, [{"operation_id": "debit-run-3", "state": "DEBIT_PENDING"}])
        self.assertEqual(failure_ids, {"debit-run-3"})

    def test_validation_error_is_saved_before_it_is_raised(self):
        report = {"requests_sent": 123}

        def fail_validation():
            report["account_journal_count"] = 100
            raise AssertionError("journal count mismatch")

        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaisesRegex(AssertionError, "journal count mismatch"):
                phase3.verify_and_save_report(Path(directory), report, fail_validation)

            saved = json.loads((Path(directory) / "report.json").read_text())

        self.assertEqual(saved["requests_sent"], 123)
        self.assertEqual(saved["account_journal_count"], 100)
        self.assertEqual(saved["verification_error"], {
            "type": "AssertionError",
            "message": "journal count mismatch",
        })

    def test_successful_validation_is_saved(self):
        report = {"requests_sent": 123}

        with tempfile.TemporaryDirectory() as directory:
            phase3.verify_and_save_report(Path(directory), report, lambda: report.update(accounting_consistent=True))
            saved = json.loads((Path(directory) / "report.json").read_text())

        self.assertTrue(saved["accounting_consistent"])

    def test_early_runtime_error_is_saved_before_it_is_raised(self):
        report = {"run": "test-run", "phase": "authenticated_smoke"}

        def fail_smoke():
            raise TimeoutError("smoke request timed out")

        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaisesRegex(TimeoutError, "smoke request timed out"):
                phase3.run_with_report(Path(directory), report, fail_smoke)
            saved = json.loads((Path(directory) / "report.json").read_text())

        self.assertEqual(saved["phase"], "authenticated_smoke")
        self.assertEqual(saved["execution_error"], {
            "type": "TimeoutError",
            "message": "smoke request timed out",
        })

    def test_recovery_waits_until_all_transactions_are_terminal(self):
        unresolved = iter((2, 1, 0))

        with patch.object(phase3.time, "sleep") as sleep:
            elapsed = phase3.wait_for_recovery(lambda: next(unresolved), timeout_seconds=30, poll_seconds=5)

        self.assertGreaterEqual(elapsed, 0)
        self.assertEqual(sleep.call_count, 2)
        sleep.assert_called_with(5)

    def test_recovery_timeout_reports_the_remaining_count(self):
        with self.assertRaisesRegex(TimeoutError, "2 transactions remain unresolved"):
            phase3.wait_for_recovery(lambda: 2, timeout_seconds=0, poll_seconds=5)


if __name__ == "__main__":
    unittest.main()
