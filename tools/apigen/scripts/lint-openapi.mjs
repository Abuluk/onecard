import { spawnSync } from "node:child_process";
import { existsSync, readFileSync, readdirSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import YAML from "yaml";
import { checkDocument } from "./contract-rules.mjs";

const toolingDirectory = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(toolingDirectory, "../../..");
const contractsDirectory = path.join(repositoryRoot, "docs/api/openapi");
const redoclyDirectory = path.join(repositoryRoot, "tools/apigen/node_modules/@redocly/cli");
const redoclyPackage = JSON.parse(readFileSync(path.join(redoclyDirectory, "package.json"), "utf8"));
const redoclyEntry = path.join(redoclyDirectory, typeof redoclyPackage.bin === "string" ? redoclyPackage.bin : redoclyPackage.bin.redocly);
const redoclyConfig = path.join(repositoryRoot, "tools/apigen/redocly.yaml");
const explicitFiles = process.argv.slice(2);
const files = explicitFiles.length > 0
  ? explicitFiles.map((file) => path.resolve(repositoryRoot, file))
  : (existsSync(contractsDirectory) ? readdirSync(contractsDirectory, { withFileTypes: true }) : [])
    .filter((entry) => entry.isFile() && /\.ya?ml$/i.test(entry.name))
    .map((entry) => path.join(contractsDirectory, entry.name));

if (files.length === 0) {
  console.log("No OpenAPI YAML files found; contract lint will run when the first API is added.");
  process.exit(0);
}

let failed = false;
for (const file of files) {
  const relative = path.relative(repositoryRoot, file).replaceAll(path.sep, "/");
  let document;
  try {
    const parsed = YAML.parseDocument(readFileSync(file, "utf8"), { uniqueKeys: true });
    if (parsed.errors.length > 0) throw parsed.errors[0];
    document = parsed.toJS();
  } catch (error) {
    console.error(`${relative}: YAML parse failed: ${error.message}`);
    failed = true;
    continue;
  }

  const issues = checkDocument(document);
  if (issues.length > 0) {
    for (const issue of issues) console.error(`${relative}#/${issue.path}: ${issue.message} [${issue.code}]`);
    failed = true;
  }

  const result = spawnSync(process.execPath, [redoclyEntry, "lint", "--config", redoclyConfig, file], {
    cwd: repositoryRoot,
    encoding: "utf8",
    windowsHide: true
  });
  if (result.stdout) process.stdout.write(result.stdout);
  if (result.stderr) process.stderr.write(result.stderr);
  if (result.error) {
    console.error(`Redocly lint could not start for ${relative}: ${result.error.message}`);
    failed = true;
  } else if (result.status !== 0) {
    failed = true;
  }
}

if (failed) process.exit(1);
console.log(`OpenAPI lint passed for ${files.length} file(s).`);
