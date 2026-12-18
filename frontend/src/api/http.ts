import { getAccessToken } from '@/auth/keycloak'

export interface ApiResult<T> {
  code: string
  message: string
  data: T
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = await getAccessToken()
  const headers = new Headers(init.headers)
  headers.set('Accept', 'application/json')
  if (init.body) headers.set('Content-Type', 'application/json')
  if (token) headers.set('Authorization', `Bearer ${token}`)

  const response = await fetch(`${import.meta.env.VITE_API_BASE_URL}${path}`, {
    ...init,
    headers,
  })

  const result = (await response.json()) as ApiResult<T>
  if (!response.ok || result.code !== 'SUCCESS') {
    throw new ApiError(result.message || '请求失败，请稍后重试。', response.status, result.code)
  }

  return result.data
}
