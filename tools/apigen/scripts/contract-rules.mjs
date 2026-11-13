const HTTP_METHODS = new Set(["get", "put", "post", "delete", "options", "head", "patch", "trace"]);
const READ_METHODS = new Set(["get", "head", "options"]);
const PLACEHOLDER_DESCRIPTION = /^(参数|字段|todo|暂无|待补充|待完善|n\/?a|tbd)[。.!！\s]*$/i;
const SCHEMA_CHILDREN = ["items", "not", "additionalProperties", "contains", "propertyNames"];
const SCHEMA_ARRAYS = ["allOf", "anyOf", "oneOf", "prefixItems"];

function isObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function meaningful(value) {
  return typeof value === "string" && value.trim().length > 0 && !PLACEHOLDER_DESCRIPTION.test(value.trim());
}

function resolvePointer(document, pointer) {
  if (!pointer.startsWith("#/")) return undefined;
  return pointer.slice(2).split("/").map((part) => part.replaceAll("~1", "/").replaceAll("~0", "~"))
    .reduce((current, part) => current?.[part], document);
}

function dereference(document, value) {
  if (!isObject(value) || typeof value.$ref !== "string" || !value.$ref.startsWith("#/")) return value;
  const target = resolvePointer(document, value.$ref);
  return isObject(target) ? { ...target, ...Object.fromEntries(Object.entries(value).filter(([key]) => key !== "$ref")) } : value;
}

function addIssue(issues, code, path, message) {
  issues.push({ code, path, message });
}

function checkDescription(value, path, issues, code = "description") {
  if (!meaningful(value)) addIssue(issues, code, path, "must have a meaningful, non-placeholder description");
}

function checkSchema(document, schema, path, issues, visited = new Set()) {
  if (!isObject(schema)) return;

  if (typeof schema.$ref === "string" && schema.$ref.startsWith("#/")) {
    if (!visited.has(schema.$ref)) {
      const target = resolvePointer(document, schema.$ref);
      if (target) checkSchema(document, target, `${path} -> ${schema.$ref}`, issues, new Set([...visited, schema.$ref]));
    }
  }

  for (const [name, propertySchema] of Object.entries(schema.properties ?? {})) {
    const propertyPath = `${path}/properties/${name}`;
    checkDescription(propertySchema?.description, `${propertyPath}/description`, issues, "schema-description");
    checkSchema(document, propertySchema, propertyPath, issues, visited);
  }

  for (const key of SCHEMA_CHILDREN) {
    if (isObject(schema[key])) checkSchema(document, schema[key], `${path}/${key}`, issues, visited);
  }
  for (const key of SCHEMA_ARRAYS) {
    if (Array.isArray(schema[key])) {
      schema[key].forEach((item, index) => checkSchema(document, item, `${path}/${key}/${index}`, issues, visited));
    }
  }
}

function hasExample(value) {
  return Object.hasOwn(value ?? {}, "example") || (isObject(value?.examples) && Object.keys(value.examples).length > 0);
}

function checkParameter(document, rawParameter, path, issues) {
  const parameter = dereference(document, rawParameter);
  if (!isObject(parameter)) return;
  checkDescription(parameter.description, `${path}/description`, issues, "parameter-description");
  if (!hasExample(parameter) && !hasExample(parameter.schema)) {
    addIssue(issues, "parameter-example", path, "path, query, and header parameters must include an example");
  }
  checkSchema(document, parameter.schema, `${path}/schema`, issues);
}

function checkMediaExamples(content, path, issues) {
  const mediaTypes = Object.entries(content ?? {});
  if (mediaTypes.length === 0) {
    addIssue(issues, "media-example", path, "must define request or response content with an example");
    return;
  }
  for (const [mediaType, media] of mediaTypes) {
    if (!hasExample(media)) addIssue(issues, "media-example", `${path}/${mediaType}`, "must include example or examples");
  }
}

function topLevelProperties(document, schema, visited = new Set()) {
  if (!isObject(schema)) return new Set();
  const properties = new Set(Object.keys(schema.properties ?? {}));
  for (const part of schema.allOf ?? []) {
    for (const name of topLevelProperties(document, part, visited)) properties.add(name);
  }
  if (typeof schema.$ref === "string" && schema.$ref.startsWith("#/") && !visited.has(schema.$ref)) {
    const target = resolvePointer(document, schema.$ref);
    for (const name of topLevelProperties(document, target, new Set([...visited, schema.$ref]))) properties.add(name);
  }
  return properties;
}

function isResultEnvelope(document, schema, visited = new Set()) {
  if (!isObject(schema)) return false;
  const properties = topLevelProperties(document, schema);
  if (["code", "message", "data"].every((name) => properties.has(name))) return true;
  if (typeof schema.$ref === "string" && schema.$ref.startsWith("#/")) {
    if (visited.has(schema.$ref)) return false;
    const target = resolvePointer(document, schema.$ref);
    return isResultEnvelope(document, target, new Set([...visited, schema.$ref]));
  }
  return false;
}

function checkErrorCodes(operation, path, issues) {
  const entries = operation["x-onecard-error-codes"];
  if (!Array.isArray(entries) || entries.length === 0) {
    addIssue(issues, "error-codes", `${path}/x-onecard-error-codes`, "must list business error codes, triggers, and retryability");
    return;
  }
  entries.forEach((entry, index) => {
    const entryPath = `${path}/x-onecard-error-codes/${index}`;
    if (typeof entry?.code !== "string" || entry.code.trim() === "") addIssue(issues, "error-code", `${entryPath}/code`, "must be a non-empty code");
    if (!Number.isInteger(entry?.httpStatus) || entry.httpStatus < 400 || entry.httpStatus >= 500) {
      addIssue(issues, "error-status", `${entryPath}/httpStatus`, "must be the 4xx response status for this business error");
    } else if (!Object.hasOwn(operation.responses ?? {}, String(entry.httpStatus))) {
      addIssue(issues, "error-status-response", `${entryPath}/httpStatus`, "must match a declared 4xx response");
    }
    checkDescription(entry?.meaning, `${entryPath}/meaning`, issues, "error-meaning");
    checkDescription(entry?.trigger, `${entryPath}/trigger`, issues, "error-trigger");
    if (typeof entry?.retryable !== "boolean") addIssue(issues, "error-retryable", `${entryPath}/retryable`, "must state whether the error can be retried");
  });
}

function checkOperation(document, method, route, pathItem, operation, operationIds, issues) {
  const path = `paths/${route}/${method}`;
  if (!isObject(operation)) return;
  for (const field of ["operationId", "summary", "description"]) {
    if (field === "operationId") {
      if (typeof operation.operationId !== "string" || operation.operationId.trim() === "") {
        addIssue(issues, "operation-id", `${path}/operationId`, "must be non-empty");
      } else if (operationIds.has(operation.operationId)) {
        addIssue(issues, "operation-id-duplicate", `${path}/operationId`, `duplicates ${operation.operationId}`);
      } else {
        operationIds.add(operation.operationId);
      }
    } else {
      checkDescription(operation[field], `${path}/${field}`, issues, `operation-${field}`);
    }
  }
  if (!Array.isArray(operation.tags) || operation.tags.length === 0) addIssue(issues, "operation-tags", `${path}/tags`, "must include at least one tag");
  if (!Object.hasOwn(operation, "security")) addIssue(issues, "operation-security", `${path}/security`, "must explicitly declare security or security: []");
  if (Array.isArray(operation.security) && operation.security.length > 0
      && !Object.hasOwn(operation.responses ?? {}, "401")) {
    addIssue(issues, "authentication-response", `${path}/responses/401`, "authenticated operations must document HTTP 401");
  }

  const parameters = [...(pathItem.parameters ?? []), ...(operation.parameters ?? [])];
  parameters.forEach((parameter, index) => checkParameter(document, parameter, `${path}/parameters/${index}`, issues));

  if (!READ_METHODS.has(method) && method !== "delete" && !operation.requestBody) {
    addIssue(issues, "request-body", `${path}/requestBody`, "write operations must document their request schema");
  }

  if (operation.requestBody) {
    const requestBody = dereference(document, operation.requestBody);
    checkDescription(requestBody.description, `${path}/requestBody/description`, issues, "request-description");
    checkMediaExamples(requestBody.content, `${path}/requestBody/content`, issues);
    for (const [mediaType, media] of Object.entries(requestBody.content ?? {})) {
      checkSchema(document, media.schema, `${path}/requestBody/content/${mediaType}/schema`, issues);
    }
  }

  const responses = operation.responses;
  if (!isObject(responses) || Object.keys(responses).length === 0) {
    addIssue(issues, "operation-responses", `${path}/responses`, "must define response schemas and errors");
  } else {
    const responseEntries = Object.entries(responses).map(([status, value]) => [status, dereference(document, value)]);
    if (!responseEntries.some(([status]) => /^2\d\d$/.test(status))) {
      addIssue(issues, "success-response", `${path}/responses`, "must include a 2xx response");
    }
    if (!responseEntries.some(([status]) => /^4\d\d$/.test(status))) {
      addIssue(issues, "error-response", `${path}/responses`, "must include at least one 4xx error response");
    }
    for (const [status, response] of responseEntries) {
      const responsePath = `${path}/responses/${status}`;
      if (!isObject(response)) continue;
      checkDescription(response.description, `${responsePath}/description`, issues, "response-description");
      const content = response.content;
      if (/^2\d\d$/.test(status) && status !== "204") checkMediaExamples(content, `${responsePath}/content`, issues);
      if ((/^2\d\d$/.test(status) && status !== "204") || /^4\d\d$/.test(status)) {
        for (const [mediaType, media] of Object.entries(content ?? {})) {
          if (!isObject(media.schema)) {
            addIssue(issues, "response-schema", `${responsePath}/content/${mediaType}/schema`, "must declare a response schema");
          }
        }
        if (!isObject(content) || Object.keys(content).length === 0) {
          addIssue(issues, "response-schema", `${responsePath}/content`, "must declare response content and schema");
        }
      }
      for (const [mediaType, media] of Object.entries(content ?? {})) {
        checkSchema(document, media.schema, `${responsePath}/content/${mediaType}/schema`, issues);
        if (/^4\d\d$/.test(status) && !isResultEnvelope(document, media.schema)) {
          addIssue(issues, "result-envelope", `${responsePath}/content/${mediaType}/schema`, "error responses must use the Result envelope with code, message, and data");
        }
      }
    }
  }

  checkErrorCodes(operation, path, issues);
  const pagination = operation["x-onecard-pagination"];
  if (typeof pagination?.applicable !== "boolean") addIssue(issues, "pagination-note", `${path}/x-onecard-pagination`, "must state whether pagination applies");
  checkDescription(pagination?.description, `${path}/x-onecard-pagination/description`, issues, "pagination-description");

  const idempotency = operation["x-onecard-idempotency"];
  const expectedModes = READ_METHODS.has(method) ? ["not_applicable"] : ["required", "natural"];
  if (!expectedModes.includes(idempotency?.mode)) {
    addIssue(issues, "idempotency-mode", `${path}/x-onecard-idempotency/mode`, `must be one of ${expectedModes.join(", ")}`);
  }
  checkDescription(idempotency?.description, `${path}/x-onecard-idempotency/description`, issues, "idempotency-description");
}

export function checkDocument(document) {
  const issues = [];
  if (!isObject(document) || !/^3\./.test(document.openapi ?? "")) {
    addIssue(issues, "openapi-version", "openapi", "must declare OpenAPI 3.x");
    return issues;
  }
  const operationIds = new Set();
  for (const [name, schema] of Object.entries(document.components?.schemas ?? {})) {
    checkSchema(document, schema, `components/schemas/${name}`, issues);
  }
  for (const [name, parameter] of Object.entries(document.components?.parameters ?? {})) {
    checkParameter(document, parameter, `components/parameters/${name}`, issues);
  }
  for (const [route, rawPathItem] of Object.entries(document.paths ?? {})) {
    const pathItem = dereference(document, rawPathItem);
    if (!isObject(pathItem)) continue;
    for (const [method, operation] of Object.entries(pathItem)) {
      if (HTTP_METHODS.has(method.toLowerCase())) checkOperation(document, method.toLowerCase(), route, pathItem, operation, operationIds, issues);
    }
  }
  return issues;
}
