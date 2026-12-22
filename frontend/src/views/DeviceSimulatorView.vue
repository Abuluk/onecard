<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { storeToRefs } from 'pinia'

import PageHeading from '@/components/PageHeading.vue'
import { ApiError } from '@/api/http'
import {
  portalApi,
  type AccessSnapshotDelivery,
  type AdminCard,
  type AdminReservation,
  type DeviceCommand,
  type DeviceCommandStatus,
  type DeviceConnection,
  type DeviceCapabilityRequest,
  type DeviceAuditPage,
  type DeviceManagement,
  type DeviceRegistryPage,
  type DeviceOfflinePolicyConfiguration,
  type DeviceShadow,
  type DeviceSimulatorIdentity,
  type DeviceSimulatorCommandBatch,
  type DeviceSimulatorStatus,
} from '@/api/portal'
import { useSessionStore } from '@/stores/session'
import { useAccessDemoStore } from '@/stores/accessDemo'

const session = useSessionStore()
const accessDemo = useAccessDemoStore()
const { controllers, doors } = storeToRefs(accessDemo)
const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const simulatorStatus = ref<DeviceSimulatorStatus>()
const device = ref<DeviceManagement>()
const registeredDevices = ref<DeviceRegistryPage['items']>([])
const registryPage = ref(0)
const registryTotal = ref(0)
const registrySearch = ref('')
const registryLoading = ref(false)
const connection = ref<DeviceConnection>()
const shadow = ref<DeviceShadow>()
const commands = ref<DeviceSimulatorCommandBatch['commands']>([])
const selectedCommand = ref<DeviceCommand | DeviceCommandStatus>()
const deliveries = ref<unknown[]>([])
const auditEvents = ref<DeviceAuditPage['items']>([])
const snapshotDelivery = ref<AccessSnapshotDelivery>()
const debitResult = ref<unknown>()
const accessEventResult = ref<{ outcome: 'ACCEPTED' | 'REJECTED'; receipt: Record<string, unknown> }>()
const offlinePolicy = ref<unknown>()
const offlinePolicyConfiguration = ref<DeviceOfflinePolicyConfiguration>()
const accountCards = ref<AdminCard[]>([])
const offlineReservation = ref<AdminReservation>()
const offlineRecoveryPending = ref(false)
const busy = ref(false)
const issuingCard = ref(false)
const issueCardOperationId = ref('')
const reservationOperationId = ref('')
const releaseReservationOperationId = ref('')
const error = ref('')
const message = ref('')
const demoControllerId = ref('AC-240425-03')
const demoDoorId = ref('T1-E')
const demoDoorOpen = ref(false)
const demoPerson = ref('林知远')
const demoAccessResult = ref<'ACCEPTED' | 'REJECTED'>('ACCEPTED')
const selectedDemoController = computed(() => controllers.value.find((item) => item.id === demoControllerId.value))
const demoControllerOnline = computed(() => selectedDemoController.value?.state === 'online')
const selectedDemoDoor = computed(() => doors.value.find((item) => item.id === demoDoorId.value))

watch(controllers, (items) => {
  if (!items.some((controller) => controller.id === demoControllerId.value)) {
    demoControllerId.value = items[0]?.id ?? ''
    demoDoorOpen.value = false
  }
}, { immediate: true })

watch(doors, (items) => {
  if (!items.some((door) => door.id === demoDoorId.value)) demoDoorId.value = items[0]?.id ?? ''
}, { immediate: true })
const demoEvents = ref([
  { time: '12:42:18', person: '林知远', card: '校园卡 ···· 2086', result: '允许通行', door: '一号教学楼 · 东门' },
  { time: '12:41:56', person: '周老师', card: '手机 NFC', result: '允许通行', door: '一号教学楼 · 东门' },
  { time: '12:40:31', person: '访客二维码', card: '预约码 · 0938', result: '权限已过期', door: '一号教学楼 · 东门' },
])

const form = reactive({
  terminalId: 'sim-reader-01',
  deviceType: 'CONSUMPTION' as 'CONSUMPTION' | 'ACCESS',
  accountId: '',
  cardId: '',
  debitMessageId: '',
  debitSequence: '',
  amount: '1.00',
  doorId: 'sim-door-01',
  subjectRef: 'local-test-subject',
  accessOutcome: 'ACCEPTED' as 'ACCEPTED' | 'REJECTED',
  commandType: 'DOOR_RELEASE',
  commandId: '',
  deliveryId: '',
  desiredState: '{\n  "lock": "SECURE"\n}',
  accountReservationId: '',
  cardIssuer: 'local-simulator',
  opaqueCardToken: '',
  reservationAmount: '10.00',
  reservationExpiresMinutes: '60',
  reservationPermanent: false,
  offlinePolicyVersion: '1',
  maxTransactionAmount: '10.00',
  freezeEntries: '[]',
})

const identity = computed<DeviceSimulatorIdentity>(() => ({
  tenantId,
  terminalId: form.terminalId.trim(),
  deviceType: form.deviceType,
}))
const simulatorReady = computed(() => simulatorStatus.value?.ready === true)
const configuredReservationCanRelease = computed(() => {
  const configuration = offlinePolicyConfiguration.value
  return Boolean(configuration
    && ['ACTIVE', 'PARTIALLY_CLOSED'].includes(configuration.reservationStatus)
    && Number(configuration.remainingAmount) > 0)
})

watch(() => [form.terminalId, form.deviceType], () => {
  device.value = undefined
  connection.value = undefined
  shadow.value = undefined
  commands.value = []
  auditEvents.value = []
  selectedCommand.value = undefined
  deliveries.value = []
  offlinePolicyConfiguration.value = undefined
  accessEventResult.value = undefined
})

watch(() => form.deviceType, (deviceType, previousDeviceType) => {
  const previousDefault = previousDeviceType === 'ACCESS' ? 'sim-door-01' : 'sim-reader-01'
  if (form.terminalId === previousDefault) {
    form.terminalId = deviceType === 'ACCESS' ? 'sim-door-01' : 'sim-reader-01'
  }
})

watch(() => [form.accountId, form.cardId], () => {
  offlinePolicyConfiguration.value = undefined
})

onMounted(async () => {
  if (session.isDemo) return
  await refreshSimulatorStatus()
  await refreshDevice()
  await loadDeviceRegistry()
})

async function loadDeviceRegistry(): Promise<void> {
  registryLoading.value = true
  try {
    const result = await portalApi.getDevicePage(tenantId, registryPage.value, 12, registrySearch.value)
    registeredDevices.value = result.items
    registryTotal.value = result.totalElements
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '设备目录读取失败。'
  } finally {
    registryLoading.value = false
  }
}

function simulateAccess(): void {
  const allowed = demoControllerOnline.value && demoAccessResult.value === 'ACCEPTED'
  demoDoorOpen.value = allowed
  demoEvents.value.unshift({
    time: new Intl.DateTimeFormat('zh-CN', {
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hour12: false,
    }).format(new Date()),
    person: demoPerson.value,
    card: demoPerson.value === '访客二维码' ? '预约码 · 0938' : '校园卡 ···· 2086',
    result: !demoControllerOnline.value ? '控制器离线' : allowed ? '允许通行' : '权限拒绝',
    door: selectedDemoDoor.value?.name ?? '未选择门点',
  })
  message.value = !demoControllerOnline.value
    ? '控制器当前离线，未执行开门。'
    : allowed
      ? `${demoPerson.value}通过模拟刷卡，门已开启。`
      : `${demoPerson.value}未获通行许可，门保持关闭。`
}

function toggleDemoController(): void {
  const state = accessDemo.toggleControllerState(demoControllerId.value)
  if (!state) return
  if (state === 'offline') demoDoorOpen.value = false
  message.value = state === 'online' ? '模拟控制器已恢复在线。' : '模拟控制器已离线，门锁保持安全状态。'
}

function toggleDemoDoor(): void {
  if (!demoControllerOnline.value) {
    message.value = '控制器离线，暂时无法操作门锁。'
    return
  }
  demoDoorOpen.value = !demoDoorOpen.value
  message.value = demoDoorOpen.value ? '已模拟开门。' : '已模拟关门。'
}

async function runAction(action: () => Promise<void>): Promise<void> {
  busy.value = true
  error.value = ''
  message.value = ''
  try {
    await action()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '操作失败。'
  } finally {
    busy.value = false
  }
}

async function refreshSimulatorStatus(): Promise<void> {
  await runAction(async () => {
    simulatorStatus.value = await portalApi.getDeviceSimulatorStatus()
  })
}

async function refreshDevice(): Promise<void> {
  await runAction(loadDeviceWorkspace)
}

async function loadDeviceWorkspace(): Promise<void> {
  let registry: DeviceManagement
  try {
    registry = await portalApi.getDevice(tenantId, form.terminalId)
  } catch (cause) {
    if (cause instanceof ApiError && cause.code === 'NOT_FOUND') {
      device.value = undefined
      connection.value = undefined
      shadow.value = undefined
      commands.value = []
      auditEvents.value = []
      message.value = '该终端尚未登记，可先登记上方显示的本机设备证书。'
      return
    }
    throw cause
  }
  const [connectionResult, shadowResult] = await Promise.all([
    portalApi.getDeviceConnection(tenantId, form.terminalId),
    portalApi.getDeviceShadow(tenantId, form.terminalId),
  ])
  if (registry.deviceType !== form.deviceType) {
    throw new Error(`该终端已登记为 ${registry.deviceType}，请使用对应设备用途。`)
  }
  device.value = registry
  connection.value = connectionResult
  shadow.value = shadowResult
  auditEvents.value = form.deviceType === 'ACCESS'
    ? (await portalApi.getDeviceAudit(tenantId, form.terminalId)).items
    : []
  commands.value = (await portalApi.listSimulatedDeviceCommands({ ...identity.value, afterVersion: 0 })).commands
}

async function registerDevice(): Promise<void> {
  await runAction(async () => {
    const deviceCertificate = form.deviceType === 'ACCESS'
      ? simulatorStatus.value?.accessCertificate
      : simulatorStatus.value?.consumptionCertificate
    if (!deviceCertificate) throw new Error('当前设备类型对应的本机设备证书未就绪。')
    device.value = await portalApi.registerDevice(tenantId, {
      terminalId: form.terminalId,
      deviceType: form.deviceType,
      protocol: 'HTTP_JSON',
      certificateFingerprint: deviceCertificate.fingerprint,
      certificateSerialNumber: deviceCertificate.serialNumber,
      certificateNotAfter: deviceCertificate.notAfter,
    })
    message.value = '设备已登记，可执行激活。'
    await loadDeviceWorkspace()
  })
}

async function activateDevice(): Promise<void> {
  await runAction(async () => {
    await portalApi.activateSimulatedDevice(identity.value)
    message.value = '设备激活请求已通过本机 mTLS 和 JWS 验证。'
    await refreshDevice()
  })
}

async function heartbeat(): Promise<void> {
  await runAction(async () => {
    const result = await portalApi.sendSimulatedHeartbeat(identity.value) as {
      recovery?: { state?: string; reservationReconciliation?: { reservationId: string; remainingAmount: string } | null }
      terminal?: { transactions?: Array<Record<string, unknown>> } | null
    }
    connection.value = await portalApi.getDeviceConnection(tenantId, form.terminalId)
    if (result.terminal?.transactions) {
      offlineRecoveryPending.value = hasPendingTransactions(result.terminal.transactions)
    }
    const reconciliation = result.recovery?.reservationReconciliation
    message.value = reconciliation?.remainingAmount === '0.00'
      ? `设备已联网并完成流水核对，过期预留 ${reconciliation.reservationId} 已自动释放。`
      : result.recovery?.state === 'DRAINED'
        ? '设备已联网并完成流水核对。'
        : '设备心跳已发送。'
  })
}

async function submitDebit(mode: 'ONLINE' | 'OFFLINE'): Promise<void> {
  await runAction(async () => {
    const result = await portalApi.submitSimulatedDebit({
      ...identity.value,
      accountId: form.accountId.trim(),
      cardId: form.cardId.trim(),
      amount: form.amount,
      mode,
    })
    debitResult.value = result
    const charge = objectValue(result.charge)
    const localSeqNo = charge?.localSeqNo
    const transaction = result.terminal.transactions.find(record => record.localSeqNo === localSeqNo)
    form.debitMessageId = typeof transaction?.messageId === 'string' ? transaction.messageId : ''
    form.debitSequence = typeof transaction?.localSeqNo === 'number' ? `${transaction.localSeqNo}` : ''
    offlineRecoveryPending.value = hasPendingTransactions(result.terminal.transactions)
    if (mode === 'OFFLINE' && charge?.state === 'OFFLINE_ACCEPTED') {
      message.value = '离线消费已在终端本地受理，尚未完成平台入账。联网后点击“联网补传并核对状态”。'
    } else if (mode === 'OFFLINE') {
      message.value = '离线消费未受理，请核对离线预留剩余金额、单笔上限和有效期。'
    } else {
      message.value = '已收到终端消费结果，请核对下方状态及账户流水。'
    }
  })
}

async function recoverOfflineDebit(): Promise<void> {
  await runAction(async () => {
    const result = await portalApi.recoverSimulatedOfflineDebit({
      ...identity.value,
      accountId: form.accountId.trim(),
      cardId: form.cardId.trim(),
    })
    const previousResult = objectValue(debitResult.value) ?? {}
    debitResult.value = { ...previousResult, recovery: result.recovery, terminal: result.terminal }
    offlineRecoveryPending.value = hasPendingTransactions(result.terminal.transactions)
    const reconciliation = result.recovery.reservationReconciliation
    message.value = result.recovery.state === 'DRAINED' && reconciliation
      ? reconciliation.remainingAmount === '0.00'
        ? `离线流水已完成平台对账，过期预留 ${reconciliation.reservationId} 已自动释放。`
        : `离线流水已完成平台对账，预留仍为 ${reconciliation.status}，剩余 ${reconciliation.remainingAmount}。`
      : result.recovery.state === 'DRAINED'
        ? '离线流水已完成平台对账。'
      : '补传已尝试，平台仍有交易待处理。请稍后再次核对状态。'
  })
}

async function loadAccountCards(): Promise<void> {
  await runAction(async () => {
    const accountId = form.accountId.trim()
    if (!accountId) throw new Error('请先输入账户 UUID。')
    accountCards.value = await portalApi.getAdminAccountCards(accountId)
    if (!accountCards.value.some(card => card.cardId === form.cardId)) form.cardId = ''
    message.value = `已读取 ${accountCards.value.length} 张账户卡片。`
  })
}

async function issueAndBindCard(): Promise<void> {
  issuingCard.value = true
  error.value = ''
  message.value = ''
  if (!issueCardOperationId.value) issueCardOperationId.value = crypto.randomUUID()
  try {
    const card = await portalApi.issueAdminCard(
      form.accountId.trim(),
      issueCardOperationId.value,
      form.cardIssuer.trim(),
      form.opaqueCardToken.trim(),
    )
    form.cardId = card.cardId
    form.opaqueCardToken = ''
    issueCardOperationId.value = ''
    accountCards.value = await portalApi.getAdminAccountCards(form.accountId.trim())
    message.value = `卡片已登记并绑定到账户。卡片 UUID ${card.cardId}`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '卡片登记失败。保留当前卡片凭证后可以使用同一操作重试。'
  } finally {
    issuingCard.value = false
  }
}

async function queryDebitStatus(): Promise<void> {
  await runAction(async () => {
    const messageId = form.debitMessageId.trim()
    const localSeqNo = Number(form.debitSequence)
    if (!messageId || !Number.isSafeInteger(localSeqNo) || localSeqNo < 1) throw new Error('请输入有效的 messageId 和设备序列号。')
    debitResult.value = await portalApi.getSimulatedDeviceDebitStatus({ ...identity.value, messageId, localSeqNo })
  })
}

async function queryOfflinePolicy(): Promise<void> {
  await runAction(async () => {
    const result = await portalApi.cacheSimulatedOfflinePolicy({
      ...identity.value,
      accountId: form.accountId.trim(),
      cardId: form.cardId.trim(),
    })
    offlinePolicy.value = result.policy
    offlineRecoveryPending.value = hasPendingTransactions(result.terminal.transactions)
    message.value = '有效离线策略已预载到本机终端，可用于模拟断网消费。'
  })
}

async function createOfflineReservation(): Promise<void> {
  await runAction(async () => {
    if (form.deviceType !== 'CONSUMPTION') throw new Error('离线消费预留仅适用于刷卡消费终端。')
    if (!reservationOperationId.value) reservationOperationId.value = crypto.randomUUID()
    offlineReservation.value = await portalApi.createAdminReservation(form.accountId.trim(), {
      operationId: reservationOperationId.value,
      cardId: form.cardId.trim(),
      terminalId: form.terminalId.trim(),
      amount: form.reservationAmount,
      expiresAt: form.reservationPermanent
        ? null
        : new Date(Date.now() + Number(form.reservationExpiresMinutes) * 60_000).toISOString(),
      tokenVersion: 1,
    })
    reservationOperationId.value = ''
    form.accountReservationId = offlineReservation.value.reservationId
    message.value = `资金预留已创建，可用余额已转入预留余额。预留编号 ${offlineReservation.value.reservationId}`
  })
}

async function releaseOfflineReservation(): Promise<void> {
  if (!offlineReservation.value || !window.confirm('释放剩余预留会恢复账户可用余额。确定释放吗？')) return
  if (!releaseReservationOperationId.value) releaseReservationOperationId.value = crypto.randomUUID()
  await runAction(async () => {
    offlineReservation.value = await portalApi.releaseAdminReservation(offlineReservation.value!.reservationId, {
      operationId: releaseReservationOperationId.value,
      amount: offlineReservation.value!.remainingAmount,
      reason: 'Local device simulator reservation released',
    })
    releaseReservationOperationId.value = ''
    message.value = `预留状态已更新为 ${offlineReservation.value.status}。`
  })
}

async function readOfflinePolicyConfiguration(): Promise<void> {
  await runAction(async () => {
    offlinePolicyConfiguration.value = await portalApi.getDeviceOfflinePolicyConfiguration(
      tenantId,
      form.terminalId.trim(),
      form.cardId.trim(),
    )
    form.offlinePolicyVersion = `${offlinePolicyConfiguration.value.policyVersion + 1}`
    if (!form.accountReservationId) form.accountReservationId = offlinePolicyConfiguration.value.reservationId
    message.value = `当前策略版本 ${offlinePolicyConfiguration.value.policyVersion}，保存时将使用版本 ${form.offlinePolicyVersion}。`
  })
}

async function releaseConfiguredOfflineReservation(): Promise<void> {
  const configuration = offlinePolicyConfiguration.value
  if (!configuration || !window.confirm('释放当前策略预留中的剩余资金？释放后旧策略不可继续扣款。')) return
  await runAction(async () => {
    if (!releaseReservationOperationId.value) releaseReservationOperationId.value = crypto.randomUUID()
    const released = await portalApi.releaseAdminReservation(configuration.reservationId, {
      operationId: releaseReservationOperationId.value,
      amount: configuration.remainingAmount,
      reason: 'Local device simulator policy rotation',
    })
    releaseReservationOperationId.value = ''
    offlinePolicyConfiguration.value = {
      ...configuration,
      reservationStatus: released.status,
      remainingAmount: released.remainingAmount,
    }
    message.value = `旧策略预留已更新为 ${released.status}，剩余金额 ${released.remainingAmount}。`
  })
}

async function sendDoorEvent(): Promise<void> {
  await runAction(async () => {
    const outcome = form.accessOutcome
    const receipt = await portalApi.sendSimulatedEvent({
      ...identity.value,
      eventType: 'ACCESS',
      payload: {
        eventSchemaVersion: 1,
        eventId: crypto.randomUUID(),
        eventType: 'PASSAGE_DECISION',
        outcome,
        doorId: form.doorId.trim(),
        subjectRef: form.subjectRef.trim(),
        credentialRef: 'simulated-credential',
        reasonCode: outcome === 'ACCEPTED' ? 'SIMULATED_POLICY_ALLOW' : 'SIMULATED_POLICY_DENY',
        usedAt: new Date().toISOString(),
      },
    })
    accessEventResult.value = { outcome, receipt }
    const decision = outcome === 'ACCEPTED' ? '允许通行' : '拒绝通行'
    message.value = `${decision}事件已上报，设备服务回执为 ${String(receipt.receiptStatus ?? '未知')}。该事件回执不代表门锁已动作。`
  })
}

async function queueSnapshot(): Promise<void> {
  await runAction(async () => {
    snapshotDelivery.value = await portalApi.queueDoorAccessSnapshot(tenantId, form.doorId.trim(), crypto.randomUUID())
    form.deliveryId = snapshotDelivery.value.deliveryId
    message.value = '权限快照已进入异步下发队列。设备收到并确认后状态才会变为已应用。'
  })
}

async function refreshSnapshot(): Promise<void> {
  await runAction(async () => {
    if (!form.deliveryId.trim()) throw new Error('请输入 deliveryId。')
    snapshotDelivery.value = await portalApi.getDoorAccessSnapshotDelivery(tenantId, form.deliveryId.trim())
  })
}

async function createCommand(): Promise<void> {
  await runAction(async () => {
    selectedCommand.value = await portalApi.createDeviceCommand(
      tenantId,
      form.terminalId,
      crypto.randomUUID(),
      form.commandType.trim(),
      { doorId: form.doorId.trim(), action: form.commandType.trim() },
      new Date(Date.now() + 15 * 60_000).toISOString(),
    )
    form.commandId = selectedCommand.value.commandId
    message.value = '命令已创建。模拟控制器轮询并确认后，状态才表示已执行。'
  })
}

async function pollCommands(): Promise<void> {
  await runAction(async () => {
    const batch = await portalApi.pollSimulatedDeviceCommands({ ...identity.value, afterVersion: 0, limit: 50 })
    commands.value = batch.commands
    message.value = `设备轮询收到 ${batch.commands.length} 条命令。`
  })
}

async function acknowledgeCommand(command: DeviceSimulatorCommandBatch['commands'][number]): Promise<void> {
  await runAction(async () => {
    let resultPayload: Record<string, unknown> = { simulated: true, applied: true }
    if (command.commandType === 'ACCESS_SNAPSHOT_APPLY') {
      const snapshot = command.payload
      resultPayload = {
        snapshotVersion: snapshot.snapshotVersion,
        snapshotDigest: snapshot.snapshotDigest,
        ...snapshotVersionDigest(snapshot.signedCredentialSnapshot, 'credential'),
        ...snapshotVersionDigest(snapshot.signedConsumptionSnapshot, 'consumption'),
      }
    }
    await portalApi.acknowledgeSimulatedCommand(command.commandId, {
      ...identity.value,
      commandVersion: command.commandVersion,
      result: 'APPLIED',
      resultPayload,
    })
    if (command.commandType === 'ACCESS_SNAPSHOT_APPLY') {
      message.value = '快照确认已回报。后台会校验版本和摘要后更新投递状态。'
    } else {
      const nextState = command.commandType === 'DOOR_RELEASE' ? 'RELEASED' : 'SECURE'
      await portalApi.reportSimulatedShadow({
        ...identity.value,
        reportedVersion: (shadow.value?.reportedVersion ?? 0) + 1,
        reportedState: { doorId: form.doorId.trim(), lock: nextState, simulated: true },
      })
      shadow.value = await portalApi.getDeviceShadow(tenantId, form.terminalId)
      message.value = `已模拟门锁状态变更为 ${nextState} 并回报设备影子。`
    }
    await loadCommandState(command.commandId)
  })
}

async function refreshCommandState(commandId = form.commandId): Promise<void> {
  await runAction(async () => {
    await loadCommandState(commandId)
  })
}

async function loadCommandState(commandId: string): Promise<void> {
  if (!commandId.trim()) throw new Error('请输入命令编号。')
  selectedCommand.value = await portalApi.getDeviceCommand(tenantId, form.terminalId, commandId)
  deliveries.value = await portalApi.getDeviceCommandDeliveries(tenantId, form.terminalId, commandId)
}

async function updateDesiredShadow(): Promise<void> {
  await runAction(async () => {
    const desiredState = JSON.parse(form.desiredState) as Record<string, unknown>
    await portalApi.updateDeviceShadow(
      tenantId,
      form.terminalId,
      shadow.value?.desiredVersion ?? 0,
      desiredState,
      crypto.randomUUID(),
    )
    shadow.value = await portalApi.getDeviceShadow(tenantId, form.terminalId)
    message.value = '设备期望状态已更新。控制器收到命令并回报后才会收敛。'
  })
}

async function cancelCommand(): Promise<void> {
  await runAction(async () => {
    if (!form.commandId.trim()) throw new Error('请输入命令编号。')
    await portalApi.cancelDeviceCommand(tenantId, form.terminalId, form.commandId.trim())
    await loadCommandState(form.commandId)
    message.value = '命令已取消。'
  })
}

async function changeLifecycle(action: 'suspend' | 'resume' | 'revoke'): Promise<void> {
  if (action === 'revoke' && !window.confirm('撤销后该设备将无法继续接入协议服务。确定撤销吗？')) return
  await runAction(async () => {
    const reason = action === 'revoke' ? 'DECOMMISSIONED' : 'MAINTENANCE'
    device.value = await portalApi.changeDeviceLifecycle(tenantId, form.terminalId, action, reason)
    message.value = `设备状态已更新为 ${device.value.status}。`
  })
}

async function registerSimulatedAccessCapability(): Promise<void> {
  await runAction(async () => {
    const capability: DeviceCapabilityRequest = {
      controllerModel: 'OneCard Local Door Simulator',
      firmwareVersion: 'local-simulator',
      protocol: 'HTTP_JSON',
      commMethod: 'HTTPS_MTLS',
      readerProtocol: 'SIMULATED',
      localCapacity: 1000,
      offlineEventCapacity: 0,
      maxOfflineCacheTtlSeconds: 0,
      supportedPowerLossModes: ['POWER_FAILS_OPEN', 'POWER_FAILS_SECURE'],
      supportedFireInterfaces: ['DRY_CONTACT', 'FIRE_SIGNAL_INPUT', 'NONE'],
      masterSlaveGroupId: null,
      controllerLinkProtection: 'SIMULATED',
      osdpSecureChannelCipher: 'NONE',
      capabilityEvidenceReference: 'local-simulator',
      verificationProfileReference: 'local-simulator',
      osdpSecureChannelSupported: false,
      osdpSecureChannelEnforced: false,
      controllerLinkProtectionVerified: false,
      firmwareAttested: false,
      firmwareConsistentAcrossMasterSlave: false,
      deviceWhiteListed: false,
      nationalCryptoCredentialChainVerified: false,
      verified: false,
    }
    try {
      await portalApi.setDeviceAccessCapability(tenantId, form.terminalId, capability)
      message.value = '模拟控制器能力已登记为未验证状态。'
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 403) {
        throw new Error('设备服务尚未授权门禁能力登记。请启用设备数据库和门禁能力管理配置，并使用 default 租户管理员登录。')
      }
      throw cause
    }
  })
}

async function saveOfflinePolicy(): Promise<void> {
  await runAction(async () => {
    let nextPolicyVersion = 1
    try {
      offlinePolicyConfiguration.value = await portalApi.getDeviceOfflinePolicyConfiguration(
        tenantId,
        form.terminalId.trim(),
        form.cardId.trim(),
      )
      nextPolicyVersion = offlinePolicyConfiguration.value.policyVersion + 1
    } catch (error) {
      if (!(error instanceof ApiError) || error.code !== 'NOT_FOUND') throw error
    }
    form.offlinePolicyVersion = `${nextPolicyVersion}`
    const freezeEntries = JSON.parse(form.freezeEntries) as Record<string, unknown>[]
    await portalApi.setDeviceOfflinePolicy(tenantId, form.terminalId, form.cardId.trim(), {
      accountId: form.accountId.trim(),
      reservationId: form.accountReservationId.trim(),
      policyVersion: nextPolicyVersion,
      maxTransactionAmount: form.maxTransactionAmount,
      freezeEntries,
    })
    offlinePolicyConfiguration.value = await portalApi.getDeviceOfflinePolicyConfiguration(
      tenantId,
      form.terminalId.trim(),
      form.cardId.trim(),
    )
    form.offlinePolicyVersion = `${offlinePolicyConfiguration.value.policyVersion + 1}`
    message.value = '离线消费策略已保存。策略版本自动递增，切换预留需先耗尽或释放旧预留。'
  })
}

function objectValue(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : undefined
}

function hasPendingTransactions(transactions: Array<Record<string, unknown>>): boolean {
  const terminalStates = new Set([
    'COMPLETED', 'REJECTED', 'COMPENSATED', 'OFFLINE_REJECTED', 'ONLINE_REQUIRED', 'FROZEN_REJECTED',
  ])
  return transactions.some(transaction => !terminalStates.has(String(transaction.state)))
}

function snapshotVersionDigest(value: unknown, prefix: 'credential' | 'consumption'): Record<string, unknown> {
  const snapshot = objectValue(value)
  if (!snapshot) return {}
  const payload = objectValue(snapshot.payload)
  const suffix = prefix === 'credential' ? 'credential' : 'consumption'
  return {
    [`${suffix}SnapshotVersion`]: payload?.version,
    [`${suffix}SnapshotDigest`]: snapshot.contentDigest,
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading eyebrow="设备联调" title="刷卡与门禁模拟器" description="模拟控制器状态、人员刷卡判定和门锁动作，查看实时更新的样例通行记录。" />
    <p v-if="message" class="success-inline" role="status">{{ message }}</p>

    <section class="simulator-grid">
      <article class="panel simulator-card simulator-card--wide">
        <div class="section-title">
          <div><span class="eyebrow">设备身份</span><h2>{{ selectedDemoController?.id ?? '门禁控制器' }}</h2></div>
          <span :class="['simulator-status', demoControllerOnline ? 'is-ready' : 'is-offline']">{{ demoControllerOnline ? '在线' : '离线' }}</span>
        </div>
        <dl class="simulator-facts">
          <div><dt>租户</dt><dd>{{ tenantId }}</dd></div>
          <div><dt>终端编号</dt><dd>{{ selectedDemoController?.id ?? '—' }}</dd></div>
          <div><dt>设备用途</dt><dd>门禁控制器</dd></div>
          <div><dt>门点</dt><dd>{{ selectedDemoDoor?.name ?? '—' }}</dd></div>
          <div><dt>门锁状态</dt><dd>{{ demoDoorOpen ? '已开启' : '已关闭' }}</dd></div>
          <div><dt>连接方式</dt><dd>本地模拟</dd></div>
        </dl>
        <div class="simulator-actions">
          <button class="button button--quiet" type="button" :disabled="!selectedDemoController" @click="toggleDemoController">{{ demoControllerOnline ? '模拟控制器离线' : '模拟控制器上线' }}</button>
          <button class="button button--primary" type="button" :disabled="!demoControllerOnline" @click="toggleDemoDoor">{{ demoDoorOpen ? '模拟关门' : '模拟开门' }}</button>
        </div>
      </article>

      <article class="panel simulator-card">
        <div class="section-title"><div><span class="eyebrow">读卡器</span><h2>模拟刷卡</h2></div></div>
        <label class="field-label">控制器
          <select v-model="demoControllerId" class="real-select">
            <option v-for="controller in controllers" :key="controller.id" :value="controller.id">{{ controller.id }} · {{ controller.area }} · {{ controller.state === 'online' ? '在线' : '离线' }}</option>
          </select>
        </label>
        <label class="field-label">模拟人员
          <select v-model="demoPerson" class="real-select">
            <option>林知远</option><option>周老师</option><option>陈雨桐</option><option>访客二维码</option>
          </select>
        </label>
        <label class="field-label">门点
          <select v-model="demoDoorId" class="real-select"><option v-for="door in doors" :key="door.id" :value="door.id">{{ door.name }} · {{ door.id }}</option></select>
        </label>
        <label class="field-label">通行判定
          <select v-model="demoAccessResult" class="real-select"><option value="ACCEPTED">允许通行</option><option value="REJECTED">拒绝通行</option></select>
        </label>
        <button class="button button--primary" type="button" @click="simulateAccess">模拟刷卡并判定</button>
        <p class="simulator-note">授权通过且控制器在线时会模拟开门，拒绝或设备离线时门锁保持关闭。</p>
      </article>

      <article class="panel simulator-card simulator-card--wide">
        <div class="section-title"><div><span class="eyebrow">控制器事件</span><h2>最近通行记录</h2></div><span class="muted">{{ demoEvents.length }} 条</span></div>
        <div class="table-scroll">
          <table class="data-table">
            <thead><tr><th>时间</th><th>人员</th><th>凭证</th><th>门点</th><th>结果</th></tr></thead>
            <tbody>
              <tr v-for="(event, index) in demoEvents" :key="`${event.time}-${index}`">
                <td class="muted">{{ event.time }}</td><td>{{ event.person }}</td><td>{{ event.card }}</td><td>{{ event.door }}</td>
                <td><span :class="['access-result', event.result === '允许通行' ? 'access-result--ok' : 'access-result--warning']"><i />{{ event.result }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="simulator-note">模拟刷卡和门锁状态会在当前页面更新。</p>
      </article>
    </section>
  </template>

  <template v-else>
  <PageHeading eyebrow="设备联调" title="刷卡与门禁模拟器" description="通过本机 mTLS 设备通道发送签名请求，管理员操作通过 Gateway 调用真实业务接口。">
    <button class="button button--quiet" type="button" :disabled="busy || session.isDemo" @click="refreshDevice">刷新设备</button>
  </PageHeading>

  <p v-if="message" class="success-inline" role="status">{{ message }}</p>
  <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
  <section class="panel table-panel">
    <div class="section-title"><div><span class="eyebrow">设备注册表</span><h2>门禁控制器与终端</h2></div><span class="muted">共 {{ registryTotal }} 台</span></div>
    <div class="access-toolbar"><label class="search-field"><input v-model="registrySearch" aria-label="搜索设备" placeholder="搜索终端编号、类型或状态" @keyup.enter="registryPage = 0; loadDeviceRegistry()" /></label><button class="button button--quiet" type="button" @click="registryPage = 0; loadDeviceRegistry()">搜索</button><button class="button button--quiet" type="button" :disabled="registryLoading" @click="loadDeviceRegistry">刷新列表</button></div>
    <div class="table-scroll"><table class="data-table"><thead><tr><th>终端编号</th><th>设备用途</th><th>协议</th><th>证书指纹</th><th>状态</th><th>更新时间</th></tr></thead><tbody><tr v-for="item in registeredDevices" :key="item.terminalId" @click="form.terminalId = item.terminalId; form.deviceType = item.deviceType === 'ACCESS' ? 'ACCESS' : 'CONSUMPTION'; refreshDevice()"><td><strong>{{ item.terminalId }}</strong></td><td>{{ item.deviceType }}</td><td>{{ item.protocol }}</td><td class="simulator-mono">{{ item.certificateFingerprint }}</td><td>{{ item.status }}</td><td>{{ item.updatedAt }}</td></tr><tr v-if="!registryLoading && !registeredDevices.length"><td colspan="6" class="empty-state">暂无已登记设备，可在下方登记本机设备。</td></tr></tbody></table></div>
    <div class="table-footer"><span>每页最多显示 12 台设备</span><div class="pagination"><button type="button" :disabled="registryPage <= 0" @click="registryPage--; loadDeviceRegistry()">上一页</button><span class="muted">第 {{ registryPage + 1 }} / {{ Math.max(1, Math.ceil(registryTotal / 12)) }} 页</span><button type="button" :disabled="registryPage + 1 >= Math.max(1, Math.ceil(registryTotal / 12))" @click="registryPage++; loadDeviceRegistry()">下一页</button></div></div>
  </section>
  <section class="simulator-grid">
    <article class="panel simulator-card simulator-card--wide">
      <div class="section-title"><div><span class="eyebrow">设备身份</span><h2>本机设备与连接</h2></div><span :class="['simulator-status', simulatorReady ? 'is-ready' : 'is-offline']">{{ simulatorReady ? 'mTLS 已就绪' : '未就绪' }}</span></div>
      <div v-if="simulatorStatus?.error" class="simulator-note simulator-note--error">{{ simulatorStatus.error }}</div>
      <div class="simulator-form-row">
        <label class="field-label">租户<input class="real-select" :value="tenantId" readonly /></label>
        <label class="field-label">终端编号<input v-model="form.terminalId" class="real-select" maxlength="128" :disabled="busy || offlineRecoveryPending" /></label>
        <label class="field-label">设备用途<select v-model="form.deviceType" class="real-select" :disabled="busy || offlineRecoveryPending"><option value="CONSUMPTION">刷卡消费终端</option><option value="ACCESS">门禁控制器</option></select></label>
      </div>
      <div class="simulator-actions">
        <button class="button button--quiet" type="button" :disabled="busy" @click="refreshSimulatorStatus">检查本机证书</button>
        <button class="button button--primary" type="button" :disabled="busy || !simulatorReady" @click="registerDevice">登记本机设备证书</button>
        <button class="button button--quiet" type="button" :disabled="busy || device?.status === 'ACTIVE' || !device" @click="activateDevice">激活设备</button>
        <button class="button button--quiet" type="button" :disabled="busy || !device" @click="heartbeat">发送心跳</button>
      </div>
      <dl class="simulator-facts">
        <div><dt>登记状态</dt><dd>{{ device?.status || '尚未登记' }}</dd></div>
        <div><dt>连接状态</dt><dd>{{ connection?.connectionStatus || '未知' }}</dd></div>
        <div><dt>协议版本</dt><dd>{{ connection?.protocolVersion || '—' }}</dd></div>
        <div><dt>最后心跳</dt><dd>{{ connection?.lastHeartbeatAt || '—' }}</dd></div>
        <div><dt>设备证书指纹</dt><dd class="simulator-mono">{{ (form.deviceType === 'ACCESS' ? simulatorStatus?.accessCertificate : simulatorStatus?.consumptionCertificate)?.fingerprint || '—' }}</dd></div>
        <div><dt>设备证书序列号</dt><dd class="simulator-mono">{{ (form.deviceType === 'ACCESS' ? simulatorStatus?.accessCertificate : simulatorStatus?.consumptionCertificate)?.serialNumber || '—' }}</dd></div>
      </dl>
    </article>

    <article class="panel simulator-card">
      <div class="section-title"><div><span class="eyebrow">读卡器</span><h2>模拟刷卡消费</h2></div></div>
        <p class="simulator-note">在线消费按账户实时可用余额扣款。离线消费需先预载有效策略，只在终端本地受理预留额度；联网后补传并核对状态。</p>
      <label class="field-label">账户 UUID<input v-model="form.accountId" class="real-select" autocomplete="off" :disabled="busy || offlineRecoveryPending" @change="loadAccountCards" /></label>
      <label v-if="accountCards.length" class="field-label">已绑定卡片<select v-model="form.cardId" class="real-select" :disabled="busy || offlineRecoveryPending"><option value="" disabled>选择卡片</option><option v-for="card in accountCards" :key="card.cardId" :value="card.cardId" :disabled="card.status !== 'ACTIVE'">{{ card.cardId }} · {{ card.issuer }} · {{ card.status }}</option></select></label>
      <label v-else class="field-label">卡片 UUID<input v-model="form.cardId" class="real-select" autocomplete="off" :disabled="busy || offlineRecoveryPending" /></label>
      <details class="simulator-details">
        <summary>为该账户登记并绑定一张测试卡</summary>
        <p class="simulator-note">卡介质标识只发送给账户服务，不会返回给浏览器。联调重试期间请保留相同凭证。</p>
        <label class="field-label">发卡方<input v-model="form.cardIssuer" class="real-select" maxlength="64" /></label>
        <label class="field-label">测试卡介质凭证<input v-model="form.opaqueCardToken" class="real-select" type="password" minlength="16" maxlength="255" autocomplete="new-password" /></label>
        <button class="button button--quiet" type="button" :disabled="issuingCard || !form.accountId || !form.opaqueCardToken" @click="issueAndBindCard">登记并绑定测试卡</button>
      </details>
      <div class="simulator-form-row simulator-form-row--amount">
        <label class="field-label">金额（CNY）<input v-model="form.amount" class="real-select" type="number" min="0.01" step="0.01" /></label>
        <button class="button button--quiet" type="button" :disabled="busy || !form.accountId || !form.cardId" @click="queryOfflinePolicy">预载离线策略</button>
      </div>
      <div class="simulator-actions">
        <button class="button button--primary" type="button" :disabled="busy || offlineRecoveryPending || !device || !form.accountId || !form.cardId" @click="submitDebit('ONLINE')">在线扣款</button>
        <button class="button button--quiet" type="button" :disabled="busy || !device || !form.accountId || !form.cardId" @click="submitDebit('OFFLINE')">模拟离线消费</button>
        <button class="button button--quiet" type="button" :disabled="busy || !device || !form.accountId || !form.cardId" @click="recoverOfflineDebit">联网补传并核对状态</button>
      </div>
      <div class="simulator-form-row">
        <label class="field-label">消费 messageId<input v-model="form.debitMessageId" class="real-select" /></label>
        <label class="field-label">设备序列号<input v-model="form.debitSequence" class="real-select" type="number" min="1" /></label>
        <button class="button button--quiet" type="button" :disabled="busy || !form.debitMessageId" @click="queryDebitStatus">查询消费状态</button>
      </div>
      <pre v-if="offlinePolicy" class="simulator-result">{{ JSON.stringify(offlinePolicy, null, 2) }}</pre>
      <pre v-if="debitResult" class="simulator-result">{{ JSON.stringify(debitResult, null, 2) }}</pre>
      <details class="simulator-details">
        <summary>配置终端离线策略</summary>
        <p class="simulator-note">建立离线策略前，需要为指定卡片与终端预留资金。预留金额会从可用余额转入预留余额，可按下方操作释放剩余金额。</p>
        <div class="simulator-form-row">
          <label class="field-label">预留金额<input v-model="form.reservationAmount" class="real-select" type="number" min="0.01" step="0.01" /></label>
          <label class="field-label"><span>永久有效</span><input v-model="form.reservationPermanent" type="checkbox" /></label>
          <label v-if="!form.reservationPermanent" class="field-label">有效分钟<input v-model="form.reservationExpiresMinutes" class="real-select" type="number" min="1" max="1440" /></label>
          <button class="button button--quiet" type="button" :disabled="busy || !device || !form.accountId || !form.cardId" @click="createOfflineReservation">创建资金预留</button>
        </div>
        <p v-if="offlineReservation" class="simulator-inline-state">预留 {{ offlineReservation.reservationId }} · 剩余 {{ offlineReservation.remainingAmount }} · {{ offlineReservation.status }}</p>
        <button v-if="offlineReservation && ['ACTIVE', 'PARTIALLY_CLOSED'].includes(offlineReservation.status)" class="button button--quiet" type="button" :disabled="busy" @click="releaseOfflineReservation">释放剩余预留</button>
        <button class="button button--quiet" type="button" :disabled="busy || !device || !form.cardId" @click="readOfflinePolicyConfiguration">读取当前管理策略</button>
        <p v-if="offlinePolicyConfiguration" class="simulator-inline-state">策略版本 {{ offlinePolicyConfiguration.policyVersion }} · 预留 {{ offlinePolicyConfiguration.reservationId }} · 剩余 {{ offlinePolicyConfiguration.remainingAmount }} · {{ offlinePolicyConfiguration.reservationStatus }}</p>
        <button v-if="configuredReservationCanRelease && offlinePolicyConfiguration" class="button button--quiet" type="button" :disabled="busy" @click="releaseConfiguredOfflineReservation">释放当前策略预留</button>
        <div class="simulator-form-row">
          <label class="field-label">预留额度 UUID<input v-model="form.accountReservationId" class="real-select" /></label>
          <label class="field-label">下次策略版本<input v-model="form.offlinePolicyVersion" class="real-select" type="number" min="1" readonly /></label>
          <label class="field-label">单笔上限<input v-model="form.maxTransactionAmount" class="real-select" type="number" min="0.01" step="0.01" /></label>
        </div>
        <label class="field-label">冻结规则 JSON<textarea v-model="form.freezeEntries" class="real-select" rows="3" /></label>
        <button class="button button--quiet" type="button" :disabled="busy || !device || !form.cardId" @click="saveOfflinePolicy">保存离线策略</button>
      </details>
    </article>

    <article class="panel simulator-card">
      <div class="section-title"><div><span class="eyebrow">门禁控制器</span><h2>门状态与通行事件</h2></div></div>
      <label class="field-label">门编号<input v-model="form.doorId" class="real-select" maxlength="128" /></label>
      <label class="field-label">模拟人员标识<input v-model="form.subjectRef" class="real-select" maxlength="128" /></label>
      <label class="field-label">通行结果<select v-model="form.accessOutcome" class="real-select"><option value="ACCEPTED">允许通行</option><option value="REJECTED">拒绝通行</option></select></label>
      <button class="button button--quiet" type="button" :disabled="busy || !device" @click="registerSimulatedAccessCapability">登记模拟控制器能力（未验证）</button>
      <button class="button button--primary" type="button" :disabled="busy || !device" @click="sendDoorEvent">上报模拟通行事件</button>
      <p class="simulator-note">通行事件只记录控制器上报的判定。模拟开门需要创建开门命令、由控制器轮询后执行并确认。</p>
      <p v-if="accessEventResult" class="simulator-inline-state">
        事件判定：{{ accessEventResult.outcome === 'ACCEPTED' ? '允许通行' : '拒绝通行' }} · 设备回执：{{ accessEventResult.receipt.receiptStatus || '未知' }}
      </p>
      <div class="simulator-divider" />
      <label class="field-label">控制命令<select v-model="form.commandType" class="real-select"><option value="DOOR_RELEASE">开门</option><option value="DOOR_SECURE">关门</option></select></label>
      <div class="simulator-actions">
        <button class="button button--quiet" type="button" :disabled="busy || !device" @click="createCommand">创建控制命令</button>
        <button class="button button--quiet" type="button" :disabled="busy || !device" @click="pollCommands">控制器轮询</button>
      </div>
      <ul v-if="commands.length" class="simulator-command-list">
        <li v-for="command in commands" :key="command.commandId">
          <div><strong>{{ command.commandType }}</strong><small>{{ command.commandId }} · v{{ command.commandVersion }}</small></div>
          <button class="button button--quiet" type="button" :disabled="busy" @click="acknowledgeCommand(command)">模拟执行并确认</button>
        </li>
      </ul>
      <label class="field-label">命令编号<input v-model="form.commandId" class="real-select" /></label>
      <button class="button button--quiet" type="button" :disabled="busy || !form.commandId" @click="refreshCommandState()">查询命令与投递记录</button>
      <p v-if="selectedCommand" class="simulator-inline-state">命令状态：{{ selectedCommand.status }}</p>
      <button v-if="selectedCommand && !['ACKNOWLEDGED', 'CANCELLED', 'EXPIRED', 'FAILED', 'DEAD_LETTERED'].includes(selectedCommand.status)" class="button button--quiet" type="button" :disabled="busy" @click="cancelCommand">取消未完成命令</button>
      <pre v-if="deliveries.length" class="simulator-result">{{ JSON.stringify(deliveries, null, 2) }}</pre>
      <div class="simulator-divider" />
      <button class="button button--quiet" type="button" :disabled="busy || !device" @click="queueSnapshot">下发当前门禁权限快照</button>
      <label class="field-label">快照 deliveryId<input v-model="form.deliveryId" class="real-select" /></label>
      <button class="button button--quiet" type="button" :disabled="busy || !form.deliveryId" @click="refreshSnapshot">查询快照投递状态</button>
      <p v-if="snapshotDelivery" class="simulator-inline-state">{{ snapshotDelivery.status }} · {{ snapshotDelivery.lastErrorCode || '无错误' }}</p>
      <label class="field-label">期望状态 JSON<textarea v-model="form.desiredState" class="real-select" rows="3" /></label>
      <button class="button button--quiet" type="button" :disabled="busy || !device" @click="updateDesiredShadow">更新设备期望状态</button>
      <p v-if="shadow" class="simulator-inline-state">期望版本 {{ shadow.desiredVersion }} · 实际版本 {{ shadow.reportedVersion }}</p>
      <div class="simulator-actions">
        <button v-if="device?.status === 'ACTIVE'" class="button button--quiet" type="button" :disabled="busy" @click="changeLifecycle('suspend')">暂停设备</button>
        <button v-if="device?.status === 'SUSPENDED'" class="button button--quiet" type="button" :disabled="busy" @click="changeLifecycle('resume')">恢复设备</button>
        <button v-if="device && device.status !== 'REVOKED'" class="button button--quiet" type="button" :disabled="busy" @click="changeLifecycle('revoke')">撤销设备</button>
      </div>
      <div v-if="auditEvents.length" class="table-scroll simulator-audit"><table class="data-table"><thead><tr><th>时间</th><th>操作</th><th>结果</th></tr></thead><tbody><tr v-for="event in auditEvents" :key="event.auditEventId"><td>{{ event.createdAt }}</td><td>{{ event.action }}</td><td>{{ event.outcome }}</td></tr></tbody></table></div>
    </article>
  </section>

  <section class="panel simulator-api-map">
    <div class="section-title"><div><span class="eyebrow">接口覆盖</span><h2>页面操作调用的真实接口</h2></div></div>
    <div class="table-scroll"><table class="data-table"><thead><tr><th>操作</th><th>接口链路</th><th>用途</th></tr></thead><tbody>
      <tr><td>设备登记、查询、状态</td><td>Gateway → Device management</td><td>设备注册表、连接状态、命令、投递记录、设备影子</td></tr>
      <tr><td>激活、心跳、事件、读策略、消费</td><td>Vite 本机桥 → HTTPS mTLS + JWS → Device protocol</td><td>设备证书身份校验和终端协议模拟</td></tr>
      <tr><td>门禁快照</td><td>Gateway → Access snapshot delivery → Device command</td><td>异步排队、设备确认和投递状态查询</td></tr>
    </tbody></table></div>
    <p class="simulator-note">开门、关门和快照应用的执行确认由浏览器中的模拟控制器生成，不代表真实硬件动作。其余请求会进入本机 Docker 服务。</p>
  </section>
  </template>
</template>

<style scoped>
.simulator-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.simulator-card, .simulator-api-map { min-width: 0; padding: 22px; }
.simulator-card--wide { grid-column: 1 / -1; }
.simulator-form-row { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin: 14px 0; }
.simulator-form-row--amount { grid-template-columns: minmax(0, 1fr) auto; align-items: end; }
.simulator-actions { display: flex; flex-wrap: wrap; gap: 9px; margin: 14px 0; }
.simulator-status { border-radius: 99px; padding: 7px 10px; font-size: 12px; font-weight: 700; }
.is-ready { color: #146a50; background: #e7f5ef; }
.is-offline { color: #8b5b12; background: #fff4da; }
.simulator-facts { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin: 16px 0 0; }
.simulator-facts div { min-width: 0; padding: 11px; border-radius: 10px; background: #f5f7f7; }
.simulator-facts dt { color: #657372; font-size: 11px; }
.simulator-facts dd { margin: 5px 0 0; font-size: 13px; overflow-wrap: anywhere; }
.simulator-mono { font-family: 'IBM Plex Mono', monospace; font-size: 11px !important; }
.simulator-note { margin: 0 0 14px; color: #657372; font-size: 13px; line-height: 1.6; }
.simulator-note--error { padding: 10px; border-radius: 8px; color: #a33131; background: #fff0ee; }
.simulator-card > .field-label { display: block; margin: 12px 0; }
.simulator-card > .button { margin: 6px 8px 6px 0; }
.simulator-divider { height: 1px; margin: 18px 0; background: #e5ebea; }
.simulator-details { margin-top: 16px; border-top: 1px solid #e5ebea; padding-top: 12px; }
.simulator-details summary { cursor: pointer; color: #355d57; font-size: 13px; font-weight: 650; }
.simulator-result { max-height: 240px; overflow: auto; padding: 12px; border-radius: 8px; background: #f4f6f6; color: #304543; font: 11px/1.55 'IBM Plex Mono', monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
.simulator-command-list { display: grid; gap: 8px; padding: 0; list-style: none; }
.simulator-command-list li { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 10px; border: 1px solid #e5ebea; border-radius: 9px; }
.simulator-command-list small { display: block; margin-top: 4px; color: #75817f; overflow-wrap: anywhere; }
.simulator-inline-state { color: #536663; font-size: 12px; }
.simulator-audit { margin-top: 12px; }
.simulator-api-map { margin-top: 16px; }
@media (max-width: 920px) { .simulator-grid { grid-template-columns: 1fr; } .simulator-card--wide { grid-column: auto; } }
@media (max-width: 640px) { .simulator-card, .simulator-api-map { padding: 16px; } .simulator-form-row, .simulator-facts { grid-template-columns: 1fr; } .simulator-form-row--amount { grid-template-columns: 1fr; } .simulator-command-list li { align-items: flex-start; flex-direction: column; } }
</style>
