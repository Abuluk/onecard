import Keycloak, { type KeycloakInstance } from 'keycloak-js'

let keycloak: KeycloakInstance | undefined
let initialization: Promise<boolean> | undefined

export async function initializeAuth(): Promise<void> {
  if (import.meta.env.VITE_DEMO_MODE !== 'false') return
  await initializeKeycloak()
}

export async function initializeAccessAuth(): Promise<void> {
  await initializeKeycloak()
}

async function initializeKeycloak(): Promise<void> {
  if (initialization) {
    await initialization
    return
  }

  const url = import.meta.env.VITE_OIDC_URL
  const realm = import.meta.env.VITE_OIDC_REALM
  const clientId = import.meta.env.VITE_OIDC_CLIENT_ID

  if (!url || !realm || !clientId) {
    throw new Error('真实登录模式需要配置 VITE_OIDC_URL、VITE_OIDC_REALM 和 VITE_OIDC_CLIENT_ID。')
  }

  keycloak = new Keycloak({ url, realm, clientId })
  initialization = keycloak.init({
    onLoad: 'check-sso',
    pkceMethod: 'S256',
    checkLoginIframe: false,
    scope: import.meta.env.VITE_OIDC_SCOPE || 'openid onecard-api',
  })
  try {
    await initialization
  } catch (cause) {
    keycloak = undefined
    initialization = undefined
    throw cause
  }
}

export function isAuthenticated(): boolean {
  return keycloak?.authenticated ?? false
}

export function hasRole(role: string): boolean {
  return keycloak?.tokenParsed?.realm_access?.roles?.includes(role) ?? false
}

export function getUsername(): string | undefined {
  return keycloak?.tokenParsed?.preferred_username
}

export async function login(redirectUri = window.location.href): Promise<void> {
  await keycloak?.login({ redirectUri })
}

export async function logout(): Promise<void> {
  await keycloak?.logout({ redirectUri: window.location.origin })
}

export async function getAccessToken(): Promise<string | undefined> {
  if (!keycloak?.authenticated) {
    return undefined
  }

  await keycloak.updateToken(30)
  return keycloak.token
}

export async function refreshAccessToken(): Promise<string | undefined> {
  if (!keycloak?.authenticated) {
    return undefined
  }

  await keycloak.updateToken(-1)
  return keycloak.token
}
