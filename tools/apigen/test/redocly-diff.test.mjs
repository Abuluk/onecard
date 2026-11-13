import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const repositoryRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../..");
const redoclyEntry = path.join(repositoryRoot, "tools/apigen/node_modules/@redocly/cli/bin/cli.js");
const config = path.join(repositoryRoot, "tools/apigen/redocly.yaml");
const fixture = (name) => path.join(repositoryRoot, "tools/apigen/test/fixtures", name);

test("fails compatibility checks when an existing API path is removed", () => {
  const result = spawnSync(process.execPath, [
    redoclyEntry,
    "diff",
    "--config",
    config,
    "--fail-on",
    "major",
    fixture("diff-base.yaml"),
    fixture("diff-removed-path.yaml")
  ], { cwd: repositoryRoot, encoding: "utf8", windowsHide: true });

  assert.equal(result.error, undefined, result.error?.message);
  assert.notEqual(result.status, 0, `${result.stdout}\n${result.stderr}`);
  assert.match(result.stdout + result.stderr, /breaking|major|remove|removed/i);
});
