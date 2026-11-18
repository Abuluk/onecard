import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';
import exec from 'k6/execution';

const RATE_PER_MINUTE = Number(__ENV.RATE_PER_MINUTE || 3200);
const DURATION = __ENV.DURATION || '30m';
const readData = () => __ENV.ACCOUNT_PERF_DATA_FILE ? JSON.parse(open(__ENV.ACCOUNT_PERF_DATA_FILE)) : {};
const ACCOUNTS = new SharedArray('account-fixtures', () => {
  const accounts = readData().accounts;
  return Array.isArray(accounts) ? accounts : [];
});
const REFUND_ORIGINALS = new SharedArray('refund-fixtures', () => {
  const refunds = readData().refundOriginals;
  return Array.isArray(refunds) ? refunds : [];
});
const SITE_IDS = new SharedArray('fixture-sites', () =>
  [...new Set(ACCOUNTS.map(({ siteId }) => siteId).filter(Boolean))].sort());
const SITE_ACCOUNTS = SITE_IDS.length === 4 ? Object.fromEntries(SITE_IDS.map((siteId) => [siteId,
  new SharedArray(`accounts-${siteId}`, () => ACCOUNTS.filter((account) => account.siteId === siteId)),
])) : {};
const SITE_REFUNDS = SITE_IDS.length === 4 ? Object.fromEntries(SITE_IDS.map((siteId) => [siteId,
  new SharedArray(`refunds-${siteId}`, () => REFUND_ORIGINALS.filter((entry) => entry.siteId === siteId)),
])) : {};
const AMOUNT = __ENV.ACCOUNT_PERF_AMOUNT || '0.01';
const RUN_ID = __ENV.RUN_ID || Date.now().toString();
const TOKEN_REFRESH_BUFFER_SECONDS = 60;
const CREDENTIALS = __ENV.ACCOUNT_PERF_CREDENTIALS_FILE
  ? JSON.parse(open(__ENV.ACCOUNT_PERF_CREDENTIALS_FILE)) : null;

export const options = {
  scenarios: {
    account_business_mix: {
      executor: 'constant-arrival-rate',
      rate: RATE_PER_MINUTE,
      timeUnit: '1m',
      duration: DURATION,
      preAllocatedVUs: Number(__ENV.PREALLOCATED_VUS || 250),
      maxVUs: Number(__ENV.MAX_VUS || 1000),
      exec: 'accountOperation',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<=1000'],
    checks: ['rate>0.99'],
    dropped_iterations: ['count==0'],
  },
};

function required(name) {
  const value = __ENV[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
}

function requestServiceToken(credentials, operation) {
  const client = credentials.clients[operation];
  if (!client) throw new Error(`Credentials for ${operation} are required`);
  const response = http.post(credentials.tokenUrl, {
    grant_type: 'client_credentials',
    client_id: client.clientId,
    client_secret: client.clientSecret,
    scope: client.scope,
  }, { headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, tags: { name: 'keycloak_token' } });
  const body = response.json();
  if (response.status !== 200 || !body.access_token || !Number.isFinite(Number(body.expires_in))) {
    throw new Error(`Unable to obtain a ${operation} service token from Keycloak`);
  }
  const lifetime = Number(body.expires_in);
  return {
    value: body.access_token,
    expiresAt: Date.now() + lifetime * 1000,
  };
}

function serviceToken(data, operation) {
  const cached = data.tokenCache[operation];
  const vuId = Number(exec.vu?.idInTest || 1);
  const refreshBuffer = TOKEN_REFRESH_BUFFER_SECONDS + ((vuId * 37) % 60);
  if (data.credentials && (!cached || Date.now() >= cached.expiresAt - refreshBuffer * 1000)) {
    data.tokenCache[operation] = requestServiceToken(data.credentials, operation);
  }
  return data.tokenCache[operation].value;
}

function parseDurationSeconds(value) {
  const match = value.match(/^(\d+)(s|m|h)$/);
  if (!match) throw new Error('DURATION must use seconds, minutes, or hours, such as 30m');
  const seconds = Number(match[1]) * { s: 1, m: 60, h: 3600 }[match[2]];
  if (seconds < 1) throw new Error('DURATION must be positive');
  return seconds;
}

export function setup() {
  required('BASE_URL');
  if (!__ENV.ACCOUNT_PERF_DATA_FILE || SITE_IDS.length !== 4
      || ACCOUNTS.some(({ accountId, cardId, siteId }) => !accountId || !cardId
        || !/^[A-Za-z0-9_-]{1,32}$/.test(siteId || ''))) {
    throw new Error('ACCOUNT_PERF_DATA_FILE must provide accountId/cardId pairs for exactly four valid siteId values');
  }
  if (RATE_PER_MINUTE <= 0 || !Number.isInteger(RATE_PER_MINUTE)) {
    throw new Error('RATE_PER_MINUTE must be a positive integer');
  }
  if (!Number.isInteger(Number(__ENV.PREALLOCATED_VUS || 250)) || !Number.isInteger(Number(__ENV.MAX_VUS || 1000))) {
    throw new Error('PREALLOCATED_VUS and MAX_VUS must be integers');
  }
  const preallocatedVUs = Number(__ENV.PREALLOCATED_VUS || 250);
  const maxVUs = Number(__ENV.MAX_VUS || 1000);
  if (preallocatedVUs < 1 || maxVUs < preallocatedVUs) {
    throw new Error('VUs must satisfy 1 <= PREALLOCATED_VUS <= MAX_VUS');
  }
  const expectedRefunds = Math.floor((RATE_PER_MINUTE * parseDurationSeconds(DURATION)) / 6000);
  const refundsPerSite = Math.ceil(expectedRefunds / SITE_IDS.length);
  if (REFUND_ORIGINALS.length < expectedRefunds
      || REFUND_ORIGINALS.some(({ operationId, accountId, siteId }) => !operationId || !accountId || !SITE_IDS.includes(siteId))) {
    throw new Error(`ACCOUNT_PERF_DATA_FILE must provide at least ${expectedRefunds} posted operationId/accountId/siteId refund entries`);
  }
  if (new Set(REFUND_ORIGINALS.map(({ operationId }) => operationId)).size !== REFUND_ORIGINALS.length) {
    throw new Error('Refund original operation IDs must be unique');
  }
  for (const siteId of SITE_IDS) {
    const siteAccounts = SITE_ACCOUNTS[siteId];
    const siteRefunds = SITE_REFUNDS[siteId];
    if (siteAccounts.length === 0 || siteRefunds.length < refundsPerSite) {
      throw new Error(`Site ${siteId} needs an account/card pair and at least ${refundsPerSite} refund originals`);
    }
    const accountIds = new Set(siteAccounts.map((account) => account.accountId));
    if (siteRefunds.some((entry) => !accountIds.has(entry.accountId))) {
      throw new Error(`Refund originals for site ${siteId} must belong to accounts in that site's dataset`);
    }
  }
  if (!/^\d{1,17}\.\d{2}$/.test(AMOUNT) || /^0+\.00$/.test(AMOUNT)) {
    throw new Error('ACCOUNT_PERF_AMOUNT must be a positive CNY amount with exactly two decimal places');
  }
  let credentials = null;
  let tokenCache;
  if (CREDENTIALS) {
    credentials = CREDENTIALS;
    if (!credentials.tokenUrl || ['debit', 'credit', 'refund'].some((operation) =>
      !credentials.clients?.[operation]?.clientId || !credentials.clients?.[operation]?.clientSecret
        || !credentials.clients?.[operation]?.scope)) {
      throw new Error('ACCOUNT_PERF_CREDENTIALS_FILE must provide the Keycloak token URL and three operation clients');
    }
    tokenCache = Object.fromEntries(['debit', 'credit', 'refund'].map((operation) =>
      [operation, requestServiceToken(credentials, operation)]));
  } else {
    tokenCache = Object.fromEntries(['debit', 'credit', 'refund'].map((operation) => [operation, {
      value: required(`ACCOUNT_PERF_${operation.toUpperCase()}_TOKEN`), refreshAt: Number.POSITIVE_INFINITY,
    }]));
  }
  return { baseUrl: required('BASE_URL').replace(/\/$/, ''), runId: RUN_ID, credentials, tokenCache };
}

export function accountOperation(data) {
  const iteration = exec.scenario.iterationInTest;
  const requestNumber = iteration % 100;
  const operation = requestNumber < 92 ? 'debit' : requestNumber < 99 ? 'credit' : 'refund';
  const siteIndex = (iteration + Math.floor(iteration / 100)) % SITE_IDS.length;
  const siteId = SITE_IDS[siteIndex];
  let accountId;
  let cardId;
  let originalOperationId;
  if (operation === 'refund') {
    const siteRefunds = SITE_REFUNDS[siteId];
    const refundOrdinal = Math.floor(iteration / 100);
    const original = siteRefunds[Math.floor(refundOrdinal / SITE_IDS.length)];
    accountId = original.accountId;
    originalOperationId = original.operationId;
  } else {
    const siteAccounts = SITE_ACCOUNTS[siteId];
    const account = siteAccounts[Math.floor(iteration / SITE_IDS.length) % siteAccounts.length];
    accountId = account.accountId;
    cardId = account.cardId;
  }
  const operationId = `account-perf-${data.runId}-${iteration}`;
  const sourceRef = `account-perf-source-${data.runId}-${iteration}`;
  const token = serviceToken(data, operation);
  let path;
  let body;

  if (operation === 'debit') {
    path = '/api/account/internal/v1/funds/debits';
    body = { operationId, accountId, cardId, amount: AMOUNT, currency: 'CNY', sourceType: `PERF_LOAD_${siteId}`, sourceRef };
  } else if (operation === 'credit') {
    path = '/api/account/internal/v1/funds/credits';
    body = { operationId, accountId, amount: AMOUNT, currency: 'CNY', sourceType: `PERF_LOAD_${siteId}`, sourceRef };
  } else {
    path = '/api/account/internal/v1/funds/reversals';
    body = {
      operationId,
      accountId,
      originalOperationId,
      amount: AMOUNT,
      currency: 'CNY',
      sourceType: `PERF_LOAD_${siteId}`,
      sourceRef,
      reason: 'Performance test partial refund',
    };
  }

  const response = http.post(`${data.baseUrl}${path}`, JSON.stringify(body), {
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    tags: { operation_type: operation, site: siteId },
  });
  let responseCode;
  try {
    responseCode = response.json('code');
  } catch {
    responseCode = null;
  }
  check(response, {
    [`${operation} returns success`]: (r) => [200, 201].includes(r.status) && responseCode === 'SUCCESS',
  });
}
