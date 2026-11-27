import importlib.util
from pathlib import Path
import sys
import unittest


sys.dont_write_bytecode = True
CHECKER_PATH = Path(__file__).parents[1] / "check_resource_lifecycle.py"
SPEC = importlib.util.spec_from_file_location("resource_lifecycle_check", CHECKER_PATH)
checker = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(checker)


class ResourceLifecycleCheckTest(unittest.TestCase):
    def test_unmanaged_jdbc_connection_is_rejected(self):
        source = """
            class Example {
                void run() throws Exception {
                    var connection = DriverManager.getConnection("jdbc:test");
                }
            }
        """

        findings = checker.check_source(source, Path("Example.java"))

        self.assertEqual(len(findings), 1)
        self.assertIn("JDBC connection", findings[0])

    def test_jdbc_resources_in_try_with_resources_are_accepted(self):
        source = """
            class Example {
                void run() throws Exception {
                    try (var connection = DriverManager.getConnection("jdbc:test");
                         var statement = connection.createStatement();
                         var results = statement.executeQuery("SELECT 1")) {
                        results.next();
                    }
                }
            }
        """

        self.assertEqual(checker.check_source(source, Path("Example.java")), [])

    def test_comments_and_strings_do_not_trigger_findings(self):
        source = r'''
            class Example {
                String query = "DriverManager.getConnection(\"jdbc:test\")";
                // statement.executeQuery("SELECT 1");
            }
        '''

        self.assertEqual(checker.check_source(source, Path("Example.java")), [])

    def test_unmanaged_hikari_data_source_is_rejected(self):
        source = """
            class Example {
                void run() {
                    var dataSource = new HikariDataSource();
                }
            }
        """

        findings = checker.check_source(source, Path("Example.java"))

        self.assertEqual(len(findings), 1)
        self.assertIn("HikariDataSource", findings[0])

    def test_hikari_field_closed_by_after_each_is_accepted(self):
        source = """
            class Example {
                private HikariDataSource dataSource;

                @AfterEach
                void closeDataSource() {
                    if (dataSource != null) dataSource.close();
                }

                void run() {
                    dataSource = new HikariDataSource();
                }
            }
        """

        self.assertEqual(checker.check_source(source, Path("Example.java")), [])

    def test_hikari_local_closed_explicitly_is_accepted(self):
        source = """
            class Example {
                void run() {
                    var dataSource = new HikariDataSource();
                    dataSource.close();
                }
            }
        """

        self.assertEqual(checker.check_source(source, Path("Example.java")), [])


if __name__ == "__main__":
    unittest.main()
