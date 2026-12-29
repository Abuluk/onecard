import { getAccessToken, refreshAccessToken } from '@/auth/keycloak'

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

  const url = `${import.meta.env.VITE_API_BASE_URL}${path}`
  const options: RequestInit = {
    ...init,
    headers,
  }
  let response = await fetch(url, options)
  if (response.status === 401) {
    const refreshedToken = await refreshAccessToken()
    if (refreshedToken) {
      headers.set('Authorization', `Bearer ${refreshedToken}`)
      response = await fetch(url, options)
    }
  }

  const result = await response.json().catch(() => undefined) as ApiResult<T> | undefined
  if (!result) {
    throw new ApiError(response.status >= 500 ? '服务暂时不可用，请稍后重试。' : '服务响应异常。', response.status)
  }
  if (!response.ok || result.code !== 'SUCCESS') {
    throw new ApiError(result.message || '请求失败，请稍后重试。', response.status, result.code)
  }

  return result.data
}
