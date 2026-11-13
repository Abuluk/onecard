import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import YAML from "yaml";
import { checkDocument } from "../scripts/contract-rules.mjs";

const validContract = YAML.parse(readFileSync(new URL("./fixtures/account-service.yaml", import.meta.url), "utf8"));

test("accepts a documented, authenticated, idempotency-declared OpenAPI operation", () => {
  assert.deepEqual(checkDocument(validContract), []);
});

test("rejects placeholder descriptions, undocumented parameters, and missing write idempotency", () => {
  const contract = structuredClone(validContract);
  const operation = contract.paths["/api/account/internal/v1/funds/credits"].post;
  operation.summary = "TODO";
  operation.parameters[0].description = "字段";
  delete operation.parameters[0].example;
  delete operation["x-onecard-idempotency"];
  delete operation.requestBody;
  delete operation.responses["401"];

  const codes = new Set(checkDocument(contract).map((issue) => issue.code));
  assert.ok(codes.has("operation-summary"));
  assert.ok(codes.has("parameter-description"));
  assert.ok(codes.has("parameter-example"));
  assert.ok(codes.has("idempotency-mode"));
  assert.ok(codes.has("request-body"));
  assert.ok(codes.has("authentication-response"));
});

test("rejects unbalanced Result envelopes and schemas without field descriptions", () => {
  const contract = structuredClone(validContract);
  delete contract.components.schemas.ResultVO.properties.message.description;
  delete contract.components.schemas.ResultVO.properties.data.description;
  contract.paths["/api/account/internal/v1/accounts/{accountId}/balance"].get.responses["404"].content["application/json"].schema = {
    type: "object",
    properties: {
      code: { type: "string", description: "错误代码" }
    }
  };

  const codes = new Set(checkDocument(contract).map((issue) => issue.code));
  assert.ok(codes.has("schema-description"));
  assert.ok(codes.has("result-envelope"));
});
