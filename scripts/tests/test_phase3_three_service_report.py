import importlib.util
import json
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch


SCRIPT_PATH = Path(__file__).parents[1] / "phase3-three-service.py"
SPEC = importlib.util.spec_from_file_location("phase3_three_service", SCRIPT_PATH)
phase3 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(phase3)


class ThreeServiceReportTest(unittest.TestCase):
    def test_driver_concurrency_choices_cover_measured_post_latency(self):
        self.assertIn(3000, phase3.DRIVER_CONCURRENCY_CHOICES)

    def test_driver_concurrency_raises_linux_file_descriptor_limit(self):
        fake_resource = SimpleNamespace(RLIMIT_NOFILE=7, getrlimit=lambda _: (1024, 65536))
        fake_resource.setrlimit = lambda key, value: setattr(fake_resource, "setrlimit_args", (key, value))
        with patch.object(phase3, "resource", fake_resource):
            phase3.ensure_file_descriptor_limit(3000)

        self.assertEqual(fake_resource.setrlimit_args, (7, (8192, 65536)))

    def test_recovery_worker_choices_include_measured_recovery_capacity(self):
        self.assertIn(128, phase3.TRANSACTION_RECOVERY_WORKER_CHOICES)

    def test_resume_keeps_reused_service_configuration(self):
        service_configuration = {
            "application_pool_size": 64,
            "transaction_pool_size": 128,
            "transaction_recovery_worker_count": 16,
            "downstream_concurrency": 64,
            "downstream_timeout_seconds": 60,
            "oceanbase_query_timeout_microseconds": 60000000,
        }
        args = SimpleNamespace(concurrency=3000, rate=53.3333333333, post_timeout_seconds=90,
            application_pool_size=64, transaction_pool_size=128, transaction_recovery_workers=128,
            downstream_concurrency=64, downstream_timeout_seconds=60)

        configuration = phase3.resume_runtime_configuration(service_configuration, args)

        self.assertEqual(configuration["transaction_recovery_worker_count"], 16)
        self.assertEqual(configuration["oceanbase_query_timeout_microseconds"], 60000000)
        self.assertEqual(configuration["driver_concurrency"], 3000)
        self.assertEqual(configuration["arrival_rate_per_second"], 53.3333333333)
        self.assertEqual(configuration["post_timeout_seconds"], 90)

    def test_transaction_service_scopes_match_development_configuration(self):
        self.assertEqual(phase3.TRANSACTION_ACCOUNT_SCOPES, [
            "onecard.account.balance.read",
            "onecard.account.funds.debit",
            "onecard.account.funds.reverse",
            "onecard.account.reserve.manage",
        ])

    def test_downstream_timeout_is_applied_to_both_feign_clients(self):
        overrides = phase3.downstream_overrides(32, 30)

        self.assertEqual(overrides, {
            "spring.cloud.openfeign.client.config.onecard-account-service.connectTimeout": 2000,
            "spring.cloud.openfeign.client.config.onecard-account-service.readTimeout": 30000,
            "resilience4j.timelimiter.instances.onecard-account-service.timeoutDuration": "30s",
            "resilience4j.bulkhead.instances.onecard-account-service.maxConcurrentCalls": 32,
            "spring.cloud.openfeign.client.config.onecard-risk-service.connectTimeout": 2000,
            "spring.cloud.openfeign.client.config.onecard-risk-service.readTimeout": 30000,
            "resilience4j.timelimiter.instances.onecard-risk-service.timeoutDuration": "30s",
            "resilience4j.bulkhead.instances.onecard-risk-service.maxConcurrentCalls": 32,
        })

    def test_transaction_heap_reserves_container_memory_for_native_overhead(self):
        self.assertEqual(phase3.transaction_java_options("1g"), "-Xms256m -Xmx512m")
        self.assertEqual(phase3.transaction_java_options("1536m"), "-Xms256m -Xmx768m")
        self.assertEqual(phase3.transaction_java_options("2g"), "-Xms256m -Xmx1024m")

    def test_fixture_load_is_bounded_for_mechanical_storage(self):
        self.assertEqual(phase3.FIXTURE_CONCURRENCY, 32)
        self.assertEqual(phase3.FIXTURE_REQUEST_TIMEOUT_SECONDS, 90)

    def test_request_uses_configured_timeout(self):
        with patch.object(phase3.urllib.request, "urlopen") as urlopen:
            response = urlopen.return_value.__enter__.return_value
            response.read.return_value = b'{"code":"SUCCESS","data":{}}'

            phase3.request("http://service/debits", "POST", {}, timeout=90)

        self.assertEqual(urlopen.call_args.kwargs["timeout"], 90)

    def test_database_url_sets_test_session_query_timeout(self):
        self.assertEqual(
            phase3.database_url("p3_risk_test"),
            "jdbc:mysql://onecard-oceanbase:2881/p3_risk_test?sessionVariables=ob_query_timeout=60000000")

    def test_database_queries_use_the_test_session_query_timeout(self):
        with patch.object(phase3, "command", return_value="60000000") as command:
            self.assertEqual(phase3.sql("SELECT @@ob_query_timeout"), "60000000")

        command.assert_called_once_with(
            "docker", "exec", "-i", "onecard-dev-onecard-oceanbase-1", "obclient",
            "--init-command=SET SESSION ob_query_timeout=60000000", "-h", "127.0.0.1",
            "-u", "root@onecard", "-P", "2881", "-N", data="SELECT @@ob_query_timeout")

    def test_database_queries_use_an_explicit_local_oceanbase_container(self):
        with patch.dict(phase3.os.environ, {"PHASE3_OCEANBASE_CONTAINER": "phase3-local-ob",
                                           "PHASE3_DATABASE_TENANT": "sys"}):
            with patch.object(phase3, "command", return_value="1") as command:
                self.assertEqual(phase3.sql("SELECT 1"), "1")

        self.assertEqual(command.call_args.args[3], "phase3-local-ob")
        self.assertIn("root@sys", command.call_args.args)

    def test_default_database_tenant_preserves_development_server_behavior(self):
        with patch.dict(phase3.os.environ, {}, clear=True):
            self.assertEqual(phase3.database_tenant_name(), "onecard")

    def test_local_published_url_uses_the_loopback_binding(self):
        with patch.dict(phase3.os.environ, {"PHASE3_LOCAL_PORT_8082": "49152"}):
            with patch.object(phase3.subprocess, "run") as run:
                run.return_value.returncode = 0
                run.return_value.stdout = "127.0.0.1:49152\n"
                run.return_value.stderr = ""
                url = phase3.local_published_url("phase3-local-account", 8082)

        self.assertEqual(url, "http://127.0.0.1:49152")
        run.assert_called_once_with(["docker", "port", "phase3-local-account", "8082/tcp"],
            text=True, capture_output=True)

    def test_local_published_url_rejects_non_loopback_bindings(self):
        with patch.dict(phase3.os.environ, {"PHASE3_LOCAL_PORT_8082": "49152"}):
            with patch.object(phase3.subprocess, "run") as run:
                run.return_value.returncode = 0
                run.return_value.stdout = "0.0.0.0:49152\n"
                run.return_value.stderr = ""
                with self.assertRaisesRegex(RuntimeError, "not bound to loopback"):
                    phase3.local_published_url("phase3-local-account", 8082)

    def test_local_docker_mode_rejects_remote_docker_contexts(self):
        with patch.object(phase3, "command", return_value="ssh://user@remote"):
            with self.assertRaisesRegex(RuntimeError, "requires a local Docker engine"):
                phase3.require_local_docker_engine()

    def test_local_docker_mode_accepts_windows_named_pipes(self):
        with patch.object(phase3, "command", return_value="npipe:////./pipe/dockerDesktopLinuxEngine"):
            self.assertEqual(phase3.require_local_docker_engine(),
                             "npipe:////./pipe/dockerDesktopLinuxEngine")

    def test_host_io_snapshot_reports_unavailability_on_non_linux_hosts(self):
        with patch.object(phase3.Path, "read_text", side_effect=FileNotFoundError):
            snapshot = phase3.host_io_snapshot()

        self.assertEqual(snapshot["available"], False)

    def test_host_io_snapshot_reports_pressure_and_disk_counters(self):
        pressure = (
            "some avg10=12.50 avg60=10.25 avg300=8.75 total=12345\n"
            "full avg10=5.00 avg60=4.50 avg300=3.75 total=6789\n")
        diskstats = "8 0 sda 100 2 3000 40 200 3 5000 80 1 120 160 0 0 0 0\n"

        snapshot = phase3.parse_host_io(pressure, diskstats)

        self.assertEqual(snapshot["io_pressure"]["some"]["avg10"], 12.5)
        self.assertEqual(snapshot["io_pressure"]["full"]["total"], 6789)
        self.assertEqual(snapshot["disk_stats"]["sda"]["sectors_written"], 5000)
        self.assertEqual(snapshot["disk_stats"]["sda"]["io_ms"], 120)

    def test_oceanbase_wait_summary_parses_scoped_audit_rows(self):
        audit = "sync tx commiting wait\t3\t200\t10\t180\t150\t2\t1"
        with patch.object(phase3, "sql", return_value=audit) as sql:
            summary = phase3.oceanbase_sql_wait_summary(100, 200)

        self.assertEqual(summary, [{
            "event": "sync tx commiting wait",
            "count": 3,
            "avg_elapsed_us": 200.0,
            "avg_queue_us": 10.0,
            "avg_execute_us": 180.0,
            "avg_user_io_wait_us": 150.0,
            "disk_reads": 2,
            "retries": 1,
        }])
        self.assertIn("REQUEST_TIME >= 100 AND REQUEST_TIME <= 200", sql.call_args.args[0])

    def test_service_wait_allows_a_slow_cold_start(self):
        with patch.object(phase3, "request", side_effect=[ConnectionError(), (200, {})]), \
             patch.object(phase3.time, "monotonic", side_effect=[0, 1000, 1001]), \
             patch.object(phase3.time, "sleep") as sleep:
            phase3.wait("http://service/actuator/health",
                        seconds=phase3.SERVICE_STARTUP_TIMEOUT_SECONDS)

        sleep.assert_called_once_with(2)

    def test_wait_stops_when_container_exits_before_readiness(self):
        with patch.object(phase3, "request", side_effect=ConnectionError()), \
             patch.object(phase3, "command", return_value="false") as command, \
             patch.object(phase3.time, "sleep") as sleep:
            with self.assertRaisesRegex(RuntimeError, "onecard-p3-account exited before readiness"):
                phase3.wait("http://account/actuator/health", container_name="onecard-p3-account")

        command.assert_called_once_with(
            "docker", "inspect", "-f", "{{.State.Running}}", "onecard-p3-account")
        sleep.assert_not_called()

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

    def test_load_request_start_times_are_persisted_for_terminal_analysis(self):
        with tempfile.TemporaryDirectory() as directory:
            phase3.save_load_request_starts(Path(directory), {"debit-run-1": 100.25})
            saved = json.loads((Path(directory) / "load-request-starts.json").read_text())

        self.assertEqual(saved, {"debit-run-1": 100.25})

    def test_reused_fixture_file_must_cover_requested_account_count(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "fixtures.json").write_text(json.dumps([["account-1", "card-1"]]))
            args = SimpleNamespace(reuse_fixtures=True, accounts=2, duration=60, prepare_only=False)
            clients = {"phase3-fixture": ("secret", []), "phase3-terminal": ("secret", [])}
            urls = {"account": ("127.0.0.1", "http://account"),
                    "transaction": ("127.0.0.1", "http://transaction")}

            with patch.object(phase3, "client_token", return_value="token"):
                with self.assertRaisesRegex(ValueError, "1 accounts, 2 required"):
                    phase3.exercise(args, root, "run", [], urls, clients, "http://token", {})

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

    def test_startup_failure_saves_phase_and_container_logs(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch.object(phase3, "command", return_value="Flyway startup failed"):
            phase3.save_startup_failure(Path(directory), "run-id", "risk_startup",
                RuntimeError("Service startup timed out"), ["onecard-p3-risk-run-id"])
            report = json.loads((Path(directory) / "startup-failure.json").read_text())

        self.assertEqual(report["phase"], "risk_startup")
        self.assertEqual(report["execution_error"]["message"], "Service startup timed out")
        self.assertEqual(report["container_logs"]["onecard-p3-risk-run-id"], "Flyway startup failed")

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
