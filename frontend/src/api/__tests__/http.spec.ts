import { beforeEach, describe, expect, it, vi } from 'vitest'

import { refreshAccessToken, getAccessToken } from '@/auth/keycloak'
import { request } from '@/api/http'

vi.mock('@/auth/keycloak', () => ({
  getAccessToken: vi.fn<() => Promise<string | undefined>>(),
  refreshAccessToken: vi.fn<() => Promise<string | undefined>>(),
}))

describe('request', () => {
  beforeEach(() => {
    vi.mocked(getAccessToken).mockReset()
    vi.mocked(refreshAccessToken).mockReset()
  })

  it('refreshes a stale audience token once after an unauthorized response', async () => {
    vi.mocked(getAccessToken).mockResolvedValue('stale-token')
    vi.mocked(refreshAccessToken).mockResolvedValue('refreshed-token')
    const responses = [
      new Response('{"code":"AUTHENTICATION_REQUIRED","message":"Unauthorized"}', {
        status: 401,
        headers: { 'Content-Type': 'application/json' },
      }),
      new Response('{"code":"SUCCESS","message":"ok","data":{"items":[]}}', {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    ]
    const requestHeaders: Headers[] = []
    const fakeFetch = vi.fn<(input: RequestInfo | URL, init?: RequestInit) => Promise<Response>>(
      async (_input, init) => {
        requestHeaders.push(new Headers(init?.headers))
        const response = responses.shift()
        if (!response) throw new Error('Unexpected extra request')
        return response
      },
    )
    vi.stubGlobal('fetch', fakeFetch)

    await expect(request<{ items: unknown[] }>('/access/management/v1/tenants/default/doors'))
      .resolves.toEqual({ items: [] })

    expect(fakeFetch).toHaveBeenCalledTimes(2)
    expect(requestHeaders[0]?.get('Authorization')).toBe('Bearer stale-token')
    expect(requestHeaders[1]?.get('Authorization')).toBe('Bearer refreshed-token')
    expect(refreshAccessToken).toHaveBeenCalledOnce()
  })
})
