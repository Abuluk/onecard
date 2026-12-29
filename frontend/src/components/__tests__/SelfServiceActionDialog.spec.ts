import { createApp, h } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'

import SelfServiceActionDialog from '../SelfServiceActionDialog.vue'

let app: ReturnType<typeof createApp> | undefined

afterEach(() => {
  app?.unmount()
  document.body.replaceChildren()
})

it('registers a transaction password change request without collecting a password', () => {
  const submit = vi.fn<(result: { action: string; detail: string }) => void>()
  app = createApp({ render: () => h(SelfServiceActionDialog, { action: 'password', demo: false, onSubmit: submit }) })
  app.mount(document.body)

  expect(document.querySelector('input[type="password"]')).toBeNull()
  document.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }))
  expect(submit).toHaveBeenCalledWith({ action: 'password', detail: '申请变更交易密码' })
})
