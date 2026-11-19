Transaction-owned Flyway migrations belong in this directory.

Use `V<version>__<description>.sql`, commit each migration with the code that
uses it, and never edit a migration after it has been applied. Test-only
migration probes stay under `src/test/resources`.
