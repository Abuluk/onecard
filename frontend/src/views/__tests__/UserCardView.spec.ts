import { createPinia } from 'pinia'
import { createApp, nextTick } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

import { portalApi } from '@/api/portal'
import UserCardView from '../UserCardView.vue'

vi.mock('@/api/portal', () => ({
  portalApi: {
    getMyCards: vi.fn<typeof portalApi.getMyCards>(),
    changeMyCardStatus: vi.fn<typeof portalApi.changeMyCardStatus>(),
  },
}))

let app: ReturnType<typeof createApp> | undefined

afterEach(() => {
  app?.unmount()
  document.body.replaceChildren()
  vi.clearAllMocks()
  vi.unstubAllEnvs()
})

it('changes only the selected card after confirmation on the shared card screen', async () => {
  vi.stubEnv('VITE_DEMO_MODE', 'false')
  const first = { cardId: 'fixture-12345678', issuer: '第一发卡方', status: 'ACTIVE' } as const
  const second = { cardId: 'fixture-87654321', issuer: '第二发卡方', status: 'ACTIVE' } as const
  vi.mocked(portalApi.getMyCards).mockResolvedValue([first, second])
  vi.mocked(portalApi.changeMyCardStatus).mockResolvedValue({ ...second, status: 'LOST' })
  app = createApp(UserCardView).use(createPinia()).use(createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', alias: '/me/services', component: { render: () => null } }],
  }))
  app.mount(document.body)
  await Promise.resolve()
  await nextTick()

  const selector = document.querySelector('select')!
  selector.value = second.cardId
  selector.dispatchEvent(new Event('change'))
  await nextTick()
  expect(document.querySelector('.user-card-face')?.textContent).toContain(second.issuer)

  const action = [...document.querySelectorAll('button')].find(button => button.textContent?.trim() === '挂失卡片')
  action?.click()
  await nextTick()
  expect(portalApi.changeMyCardStatus).not.toHaveBeenCalled()

  const confirm = [...document.querySelectorAll<HTMLButtonElement>('dialog button')].find(button => button.textContent?.trim() === '确认挂失')
  confirm?.click()
  await Promise.resolve()
  await nextTick()
  expect(portalApi.changeMyCardStatus).toHaveBeenCalledWith(second.cardId, expect.objectContaining({ targetStatus: 'LOST' }))
  expect(document.querySelector('.user-card-face')?.textContent).toContain('已挂失')
  expect(selector.options[0]?.textContent).toContain('正常')
  expect(document.querySelector('dialog')).toBeNull()
})
