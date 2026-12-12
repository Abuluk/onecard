import { execFileSync, spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const toolingDirectory = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(toolingDirectory, "../../..");
const base = process.env.OPENAPI_BASE_SHA ?? process.argv[2];
const contractDirectory = "docs/api/openapi";
const redoclyDirectory = path.join(repositoryRoot, "tools/apigen/node_modules/@redocly/cli");
const redoclyPackage = JSON.parse(readFileSync(path.join(redoclyDirectory, "package.json"), "utf8"));
const redoclyEntry = path.join(redoclyDirectory, typeof redoclyPackage.bin === "string" ? redoclyPackage.bin : redoclyPackage.bin.redocly);
const redoclyConfig = path.join(repositoryRoot, "tools/apigen/redocly.yaml");

if (!base) {
  if (process.env.GITHUB_ACTIONS === "true") {
    console.error("OPENAPI_BASE_SHA is required in CI to check contract compatibility.");
    process.exit(1);
  }
  console.log("OPENAPI_BASE_SHA is unset; compatibility diff skipped for this local run.");
  process.exit(0);
}

function git(args, options = {}) {
  return execFileSync("git", args, { cwd: repositoryRoot, encoding: "utf8", ...options });
}

let changes;
try {
  changes = git(["diff", "--name-status", "--no-renames", base, "--", contractDirectory]).trim();
} catch (error) {
  console.error(`Could not compare OpenAPI contracts with base ${base}: ${error.message}`);
  process.exit(1);
}

if (!changes) {
  console.log("No OpenAPI contract changes to compare.");
  process.exit(0);
}

const tempDirectory = mkdtempSync(path.join(os.tmpdir(), "onecard-openapi-diff-"));
let failed = false;
try {
  const baseContracts = git(["ls-tree", "-r", "--name-only", base, "--", contractDirectory])
    .trim()
    .split(/\r?\n/)
    .filter((relativePath) => /\.ya?ml$/i.test(relativePath));
  for (const relativePath of baseContracts) {
    const baseFile = path.join(tempDirectory, relativePath);
    mkdirSync(path.dirname(baseFile), { recursive: true });
    writeFileSync(baseFile, git(["show", `${base}:${relativePath}`]), "utf8");
  }

  for (const line of changes.split(/\r?\n/)) {
    const [status, relativePath] = line.split("\t");
    if (!relativePath || !/\.ya?ml$/i.test(relativePath)) continue;
    if (status === "D") {
      console.error(`Removing an existing OpenAPI contract is breaking: ${relativePath}`);
      failed = true;
      continue;
    }
    if (status !== "M") continue;

    const baseFile = path.join(tempDirectory, relativePath);
    const result = spawnSync(process.execPath, [
      redoclyEntry,
      "diff",
      "--config",
      redoclyConfig,
      "--fail-on",
      "major",
      baseFile,
      path.join(repositoryRoot, relativePath)
    ], { cwd: repositoryRoot, encoding: "utf8", windowsHide: true });
    if (result.stdout) process.stdout.write(result.stdout);
    if (result.stderr) process.stderr.write(result.stderr);
    if (result.error) {
      console.error(`Redocly diff could not start for ${relativePath}: ${result.error.message}`);
      failed = true;
    } else if (result.status !== 0) {
      failed = true;
    }
  }
} finally {
  rmSync(tempDirectory, { recursive: true, force: true });
}

if (failed) process.exit(1);
console.log("OpenAPI compatibility check passed.");
