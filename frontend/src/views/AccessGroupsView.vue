<script setup lang="ts">
import { ArrowRight, Check, DoorOpen, Plus, ShieldCheck, UsersRound } from '@lucide/vue'
import { storeToRefs } from 'pinia'
import { computed, onMounted, reactive, ref, watch } from 'vue'

import PageHeading from '@/components/PageHeading.vue'
import { portalApi, type AccessCard, type AccessPerson, type DoorGroup as ApiDoorGroup } from '@/api/portal'
import { useAccessDemoStore, type AccessDemoGroup, type AccessDemoPerson } from '@/stores/accessDemo'
import { useSessionStore } from '@/stores/session'

const session = useSessionStore()
const accessDemo = useAccessDemoStore()
const { doors, groups, people } = storeToRefs(accessDemo)

const selectedGroupId = ref('DG-T1-001')
const memberDialogOpen = ref(false)
const groupDialogOpen = ref(false)
const userDialogOpen = ref(false)
const cardDialogOpen = ref(false)
const selectedPersonId = ref('')
const cardOwnerId = ref('')
const userFormError = ref('')
const cardFormError = ref('')
const personDraft = reactive({ id: '', name: '', category: '本科生 · 计算机学院' })
const cardSuffix = ref('')
const testPersonId = ref('S-2024-0321')
const testDoorId = ref('T1-E')
const associationPageSize = 12
const associatedDoorPage = ref(1)
const groupDraftDoorPage = ref(1)
const feedback = ref('')
const testResult = ref<{ allowed: boolean; person: string; door: string; reason: string }>()
const groupDraft = reactive({
  name: '',
  building: '东校区 · 教学区',
  policy: '师生教学时段',
  accessHours: '06:30–23:00',
  doorIds: [] as string[],
})

const selectedGroup = computed(
  () => groups.value.find((item) => item.id === selectedGroupId.value) ?? groups.value[0],
)
const selectedMembers = computed(() =>
  (selectedGroup.value?.memberIds ?? [])
    .map((id) => people.value.find((person) => person.id === id))
    .filter((person): person is AccessDemoPerson => person !== undefined),
)
const availablePeople = computed(() =>
  people.value.filter((person) => !selectedGroup.value?.memberIds.includes(person.id)),
)
const totalAssignedPeople = computed(
  () => new Set(groups.value.flatMap((item) => item.memberIds)).size,
)
const testPerson = computed(() => people.value.find((person) => person.id === testPersonId.value))
const testDoor = computed(() => doors.value.find((door) => door.id === testDoorId.value))
const selectedDraftDoors = computed(() => doors.value.filter((door) => groupDraft.doorIds.includes(door.id)))
const cardOwner = computed(() => people.value.find((person) => person.id === cardOwnerId.value))
const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const realGroups = ref<ApiDoorGroup[]>([])
const realPeople = ref<AccessPerson[]>([])
const realCards = ref<AccessCard[]>([])
const realSelectedGroupId = ref('')
const realSelectedPersonId = ref('')
const realDoorPage = ref<{ items: Array<{ doorId: string; securityZone: string; status: string }>; page: number; size: number; totalElements: number }>()
const realDoorPageIndex = ref(0)
const realGroupDoorIds = ref<string[]>([])
const realGroupMembers = ref<AccessPerson[]>([])
const realMemberDialogOpen = ref(false)
const realMemberId = ref('')
const realLoading = ref(false)
const realError = ref('')
const realMessage = ref('')
const realGroupDialogOpen = ref(false)
const realPersonDialogOpen = ref(false)
const realCardDialogOpen = ref(false)
const realGroupDraft = reactive({ name: '', building: '东校区 · 教学区', policyRef: '师生教学时段', accessHours: '06:30–23:00' })
const realPersonDraft = reactive({ personId: '', displayName: '', departmentCode: '', personnelType: '本科生', employmentStatus: 'ACTIVE' })
const realCardDraft = reactive({ credentialRef: '', maskedNumber: '', issuer: 'standalone' })

const realSelectedPerson = computed(() => realPeople.value.find((person) => person.personId === realSelectedPersonId.value))
const realDoorPageCount = computed(() => Math.max(1, Math.ceil((realDoorPage.value?.totalElements ?? 0) / 12)))
const realAvailableMembers = computed(() => realPeople.value.filter((person) => !realGroupMembers.value.some((member) => member.personId === person.personId)))

onMounted(() => {
  if (!session.isDemo) void loadRealWorkspace()
})

async function loadRealWorkspace(): Promise<void> {
  realLoading.value = true
  realError.value = ''
  try {
    const [groupsResult, peopleResult, doorsResult] = await Promise.all([
      portalApi.getDoorGroups(tenantId),
      portalApi.getAccessPeople(tenantId),
      portalApi.getDoorAssetPage(tenantId, realDoorPageIndex.value, 12),
    ])
    realGroups.value = groupsResult.items
    realPeople.value = peopleResult.items
    if (!realSelectedGroupId.value) realSelectedGroupId.value = realGroups.value[0]?.groupId ?? ''
    if (!realSelectedPersonId.value) realSelectedPersonId.value = realPeople.value[0]?.personId ?? ''
    if (realSelectedPersonId.value) realCards.value = await portalApi.getAccessPersonCards(tenantId, realSelectedPersonId.value)
    realDoorPage.value = doorsResult
    await loadRealGroupDetail()
  } catch (cause) {
    realError.value = cause instanceof Error ? cause.message : '门组和人员读取失败。'
  } finally {
    realLoading.value = false
  }
}

async function loadRealGroupDetail(): Promise<void> {
  if (!realSelectedGroupId.value) return
  const [group, members] = await Promise.all([
    portalApi.getDoorGroup(tenantId, realSelectedGroupId.value),
    portalApi.getDoorGroupMembers(tenantId, realSelectedGroupId.value),
  ])
  realGroupDoorIds.value = group.doorIds
  realGroupMembers.value = members
}

async function selectRealGroup(groupId: string): Promise<void> {
  realSelectedGroupId.value = groupId
  await loadRealGroupDetail()
}

async function loadRealDoorPage(): Promise<void> {
  realDoorPage.value = await portalApi.getDoorAssetPage(tenantId, realDoorPageIndex.value, 12)
}

async function saveRealGroupDoors(): Promise<void> {
  if (!realSelectedGroupId.value) return
  try {
    await portalApi.replaceDoorGroupDoors(tenantId, realSelectedGroupId.value, realGroupDoorIds.value)
    realMessage.value = '门组关联门点已保存。'
    await loadRealGroupDetail()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '门点关联保存失败。' }
}

async function addRealMember(): Promise<void> {
  if (!realSelectedGroupId.value || !realMemberId.value) return
  try {
    await portalApi.addDoorGroupMember(tenantId, realSelectedGroupId.value, realMemberId.value)
    realMemberId.value = ''
    realMemberDialogOpen.value = false
    realMessage.value = '人员已加入门组。'
    await loadRealGroupDetail()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '门组成员添加失败。' }
}

async function removeRealMember(person: AccessPerson): Promise<void> {
  if (!realSelectedGroupId.value || !window.confirm(`确定将${person.displayName}移出当前门组吗？`)) return
  try {
    await portalApi.removeDoorGroupMember(tenantId, realSelectedGroupId.value, person.personId)
    realMessage.value = `${person.displayName}已移出门组。`
    await loadRealGroupDetail()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '门组成员移除失败。' }
}

async function createRealGroup(): Promise<void> {
  try {
    const created = await portalApi.createDoorGroup(tenantId, realGroupDraft)
    realMessage.value = `门组“${created.name}”已创建。`
    realGroupDialogOpen.value = false
    Object.assign(realGroupDraft, { name: '', building: '东校区 · 教学区', policyRef: '师生教学时段', accessHours: '06:30–23:00' })
    await loadRealWorkspace()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '门组创建失败。' }
}

async function retireRealGroup(group: ApiDoorGroup): Promise<void> {
  if (!window.confirm(`确定退役“${group.name}”门组吗？`)) return
  try { await portalApi.retireDoorGroup(tenantId, group.groupId); realMessage.value = `“${group.name}”已退役。`; await loadRealWorkspace() }
  catch (cause) { realError.value = cause instanceof Error ? cause.message : '门组退役失败。' }
}

async function createRealPerson(): Promise<void> {
  try {
    await portalApi.createAccessPerson(tenantId, realPersonDraft)
    realMessage.value = `${realPersonDraft.displayName}已创建。`
    realPersonDialogOpen.value = false
    Object.assign(realPersonDraft, { personId: '', displayName: '', departmentCode: '', personnelType: '本科生', employmentStatus: 'ACTIVE' })
    await loadRealWorkspace()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '人员创建失败。' }
}

async function createRealCard(): Promise<void> {
  if (!realSelectedPerson.value) return
  try {
    await portalApi.createAccessPersonCard(tenantId, realSelectedPerson.value.personId, realCardDraft)
    realMessage.value = `门卡已绑定到${realSelectedPerson.value.displayName}。`
    realCardDialogOpen.value = false
    Object.assign(realCardDraft, { credentialRef: '', maskedNumber: '', issuer: 'standalone' })
    realCards.value = await portalApi.getAccessPersonCards(tenantId, realSelectedPerson.value.personId)
    await loadRealWorkspace()
  } catch (cause) { realError.value = cause instanceof Error ? cause.message : '门卡绑定失败。' }
}

async function selectRealPerson(personId: string): Promise<void> {
  realSelectedPersonId.value = personId
  realCards.value = await portalApi.getAccessPersonCards(tenantId, personId)
}
const associationPageCount = computed(() => Math.max(1, Math.ceil(doors.value.length / associationPageSize)))
const associatedDoorPageItems = computed(() => {
  const start = (associatedDoorPage.value - 1) * associationPageSize
  return doors.value.slice(start, start + associationPageSize)
})
const groupDraftDoorPageItems = computed(() => {
  const start = (groupDraftDoorPage.value - 1) * associationPageSize
  return doors.value.slice(start, start + associationPageSize)
})
const selectedDraftDoorSummary = computed(() => {
  const names = selectedDraftDoors.value.map((door) => door.name)
  if (!names.length) return '请选择一个或多个门点'
  const preview = names.slice(0, 3).join('、')
  return names.length > 3 ? `${preview}等 ${names.length} 个门点` : preview
})

watch(doors, (items) => {
  if (!items.some((door) => door.id === testDoorId.value)) testDoorId.value = items[0]?.id ?? ''
  const pageCount = Math.max(1, Math.ceil(items.length / associationPageSize))
  if (associatedDoorPage.value > pageCount) associatedDoorPage.value = pageCount
  if (groupDraftDoorPage.value > pageCount) groupDraftDoorPage.value = pageCount
}, { immediate: true })

watch(groups, (items) => {
  if (!items.some((group) => group.id === selectedGroupId.value)) selectedGroupId.value = items[0]?.id ?? ''
}, { deep: true })

watch(selectedGroupId, () => {
  associatedDoorPage.value = 1
})

function assignedGroupsFor(personId: string): string {
  const assigned = groups.value.filter((group) => group.memberIds.includes(personId))
  return assigned.length ? assigned.map((group) => group.name).join('、') : '未加入门组'
}

function cardSummary(person: AccessDemoPerson): string {
  return person.cards.map((card) => card.maskedNumber).join('、') || '未绑定门卡'
}

function updateSelectedGroup(update: (group: AccessDemoGroup) => AccessDemoGroup): void {
  groups.value = groups.value.map((group) =>
    group.id === selectedGroupId.value ? update(group) : group,
  )
  testResult.value = undefined
}

function addMember(): void {
  if (!selectedGroup.value || !selectedPersonId.value) return
  const person = people.value.find((item) => item.id === selectedPersonId.value)
  if (!person || selectedGroup.value.memberIds.includes(person.id)) return
  updateSelectedGroup((group) => ({ ...group, memberIds: [...group.memberIds, person.id] }))
  feedback.value = `${person.name}已加入“${selectedGroup.value.name}”门组。`
  selectedPersonId.value = ''
  memberDialogOpen.value = false
}

function removeMember(person: AccessDemoPerson): void {
  updateSelectedGroup((group) => ({
    ...group,
    memberIds: group.memberIds.filter((id) => id !== person.id),
  }))
  feedback.value = `${person.name}已从当前门组移除。`
}

function createUser(): void {
  const id = personDraft.id.trim()
  const name = personDraft.name.trim()
  if (people.value.some((person) => person.id === id)) {
    userFormError.value = `人员编号 ${id} 已存在。`
    return
  }
  accessDemo.addPerson({ id, name, category: personDraft.category, cards: [] })
  feedback.value = `${name}已加入人员列表。`
  userFormError.value = ''
  Object.assign(personDraft, { id: '', name: '', category: '本科生 · 计算机学院' })
  userDialogOpen.value = false
}

function openCardDialog(person: AccessDemoPerson): void {
  cardOwnerId.value = person.id
  cardSuffix.value = ''
  cardFormError.value = ''
  cardDialogOpen.value = true
}

function createCard(): void {
  if (!cardOwner.value) return
  const card = accessDemo.addCard(cardOwner.value.id, cardSuffix.value.trim())
  if (!card) {
    cardFormError.value = '该卡号后四位已存在，请核对后重试。'
    return
  }
  feedback.value = `${card.maskedNumber}已绑定到${cardOwner.value.name}。`
  cardFormError.value = ''
  cardDialogOpen.value = false
}

function deleteCard(person: AccessDemoPerson, cardId: string, maskedNumber: string): void {
  if (!window.confirm(`确定从${person.name}名下移除 ${maskedNumber} 吗？`)) return
  accessDemo.removeCard(person.id, cardId)
  feedback.value = `${maskedNumber}已从${person.name}名下移除。`
}

function deletePerson(person: AccessDemoPerson): void {
  if (!window.confirm(`确定删除用户 ${person.name} 及其门卡绑定吗？`)) return
  accessDemo.removePerson(person.id)
  if (testPersonId.value === person.id) testPersonId.value = people.value[0]?.id ?? ''
  feedback.value = `${person.name}已删除，相关门组授权已清理。`
}

function toggleDoor(doorId: string): void {
  updateSelectedGroup((group) => ({
    ...group,
    doorIds: group.doorIds.includes(doorId)
      ? group.doorIds.filter((id) => id !== doorId)
      : [...group.doorIds, doorId],
  }))
}

function toggleGroup(): void {
  if (!selectedGroup.value) return
  const willBeActive = !selectedGroup.value.active
  updateSelectedGroup((group) => ({ ...group, active: !group.active }))
  feedback.value = `${selectedGroup.value.name}门组已${willBeActive ? '启用' : '停用'}。`
}

function deleteSelectedGroup(): void {
  const group = selectedGroup.value
  if (!group || !window.confirm(`确定删除“${group.name}”门组吗？`)) return
  accessDemo.removeGroup(group.id)
  selectedGroupId.value = groups.value[0]?.id ?? ''
  feedback.value = `“${group.name}”门组已删除。`
}

function selectGroup(groupId: string): void {
  selectedGroupId.value = groupId
  testResult.value = undefined
}

function createGroup(): void {
  const lastNumericSuffix = Math.max(0, ...groups.value.map((group) => Number(group.id.match(/(\d+)$/)?.[1] ?? 0)))
  const nextGroup: AccessDemoGroup = {
    id: `DG-${String(lastNumericSuffix + 1).padStart(3, '0')}`,
    name: groupDraft.name.trim(),
    building: groupDraft.building,
    policy: groupDraft.policy,
    accessHours: groupDraft.accessHours,
    active: true,
    doorIds: [...groupDraft.doorIds],
    memberIds: [],
  }
  groups.value = [...groups.value, nextGroup]
  selectedGroupId.value = nextGroup.id
  feedback.value = `“${nextGroup.name}”门组已建立。添加人员后可按组内门点测试通行。`
  Object.assign(groupDraft, {
    name: '',
    building: '东校区 · 教学区',
    policy: '师生教学时段',
    accessHours: '06:30–23:00',
    doorIds: [],
  })
  groupDialogOpen.value = false
}

function simulateSwipe(): void {
  const hasActiveCard = testPerson.value?.cards.some((card) => card.status === '正常') === true
  const allowed = Boolean(
    selectedGroup.value?.active &&
    selectedGroup.value.memberIds.includes(testPersonId.value) &&
    hasActiveCard &&
    selectedGroup.value.doorIds.includes(testDoorId.value),
  )
  const reason = !selectedGroup.value?.active
    ? '门组已停用'
    : !selectedGroup.value.memberIds.includes(testPersonId.value)
      ? '人员不在当前门组'
      : !hasActiveCard
        ? testPerson.value?.cards.length ? '校园卡已挂失' : '尚未绑定校园卡'
      : !selectedGroup.value.doorIds.includes(testDoorId.value)
        ? '门点不属于当前门组'
        : `命中“${selectedGroup.value.policy}”策略，允许模拟开门`
  testResult.value = {
    allowed,
    person: testPerson.value?.name ?? '未知人员',
    door: testDoor.value?.name ?? '未知门点',
    reason,
  }
}
</script>

<template>
  <template v-if="session.isDemo">
    <PageHeading
      eyebrow="门禁管理 / 授权管理"
      title="门组与人员授权"
      description="将门点归入教学楼门组，再把师生或授权名单加入门组。门组成员可通行组内已授权门点。"
    >
      <button class="button button--primary" type="button" @click="groupDialogOpen = true">
        <Plus :size="16" /> 新建门组
      </button>
    </PageHeading>
    <p v-if="feedback" class="success-inline" role="status">{{ feedback }}</p>

    <section class="door-group-summary">
      <article class="panel">
        <span><ShieldCheck :size="15" /> 已启用门组</span
        ><strong>{{ groups.filter((group) => group.active).length }}</strong>
      </article>
      <article class="panel">
        <span><DoorOpen :size="15" /> 纳入门组的门点</span
        ><strong>{{ new Set(groups.flatMap((group) => group.doorIds)).size }}</strong>
      </article>
      <article class="panel">
        <span><UsersRound :size="15" /> 已授权人员</span><strong>{{ totalAssignedPeople }}</strong>
      </article>
    </section>

    <section class="door-group-layout">
      <aside class="panel door-group-list">
        <div class="section-title">
          <div>
            <span class="eyebrow">按区域授权</span>
            <h2>门组</h2>
          </div>
          <span>{{ groups.length }}</span>
        </div>
        <button
          v-for="group in groups"
          :key="group.id"
          :class="[
            'door-group-choice',
            { 'door-group-choice--selected': group.id === selectedGroupId },
          ]"
          type="button"
          :aria-pressed="group.id === selectedGroupId"
          @click="selectGroup(group.id)"
        >
          <span class="door-group-choice__icon"><DoorOpen :size="17" /></span>
          <span
            ><strong>{{ group.name }}</strong
            ><small>{{ group.building }}</small
            ><small
              >{{ group.memberIds.length }} 人 · {{ group.doorIds.length }} 个门点</small
            ></span
          >
          <i :class="{ 'is-enabled': group.active }" />
        </button>
        <button class="door-group-add" type="button" @click="groupDialogOpen = true">
          <Plus :size="15" /> 新建门组
        </button>
      </aside>

      <div v-if="selectedGroup" class="door-group-detail-column">
        <section class="panel door-group-detail">
          <div class="door-group-detail__heading">
            <div>
              <span class="eyebrow">{{ selectedGroup.building }} · {{ selectedGroup.id }}</span>
              <h2>{{ selectedGroup.name }}</h2>
              <p>组内人员按已发布的通行策略使用关联门点。</p>
            </div>
            <span
              :class="[
                'voucher-status',
                selectedGroup.active ? 'voucher-status--active' : 'voucher-status--paused',
              ]"
              >{{ selectedGroup.active ? '门组启用中' : '已停用' }}</span
            >
          </div>
          <div class="door-group-policy-row">
            <span><ShieldCheck :size="16" /> 生效策略</span
            ><strong>{{ selectedGroup.policy }}</strong
            ><span><span class="door-group-clock" /> {{ selectedGroup.accessHours }}</span
            ><button class="table-action" type="button" @click="toggleGroup">
              {{ selectedGroup.active ? '停用门组' : '启用门组' }}
            </button>
            <button class="table-action table-action--quiet" type="button" @click="deleteSelectedGroup">删除门组</button>
          </div>
        </section>

        <section class="panel door-group-detail">
          <div class="section-title">
            <div>
              <span class="eyebrow">门组范围</span>
              <h2>关联门点</h2>
            </div>
            <span class="muted">{{ selectedGroup.doorIds.length }} 个门点</span>
          </div>
          <div class="door-group-door-list">
            <label
              v-for="door in associatedDoorPageItems"
              :key="door.id"
              :class="[
                'door-group-door-choice',
                { 'door-group-door-choice--enabled': selectedGroup.doorIds.includes(door.id) },
              ]"
            >
              <input
                type="checkbox"
                :checked="selectedGroup.doorIds.includes(door.id)"
                @change="toggleDoor(door.id)"
              />
              <span
                ><strong>{{ door.name }}</strong
                ><small>{{ door.id }} · {{ door.area }}</small></span
              >
              <span class="door-group-door-status"><i />{{ door.status }}</span>
            </label>
          </div>
          <div class="door-group-association-pagination">
            <span class="muted">第 {{ associatedDoorPage }} / {{ associationPageCount }} 页 · 共 {{ doors.length }} 个门点</span>
            <div class="pagination">
              <button type="button" :disabled="associatedDoorPage <= 1" @click="associatedDoorPage--">上一页</button>
              <button type="button" :disabled="associatedDoorPage >= associationPageCount" @click="associatedDoorPage++">下一页</button>
            </div>
          </div>
        </section>

        <section class="panel door-group-detail">
          <div class="section-title">
            <div>
              <span class="eyebrow">授权名单</span>
              <h2>门组成员</h2>
            </div>
            <button
              class="button button--secondary"
              type="button"
              :disabled="!availablePeople.length"
              @click="memberDialogOpen = true"
            >
              <Plus :size="15" /> 添加人员
            </button>
          </div>
          <div class="table-scroll">
            <table class="data-table">
              <thead>
                <tr>
                  <th>人员</th>
                  <th>身份类别</th>
                  <th>校园卡</th>
                  <th>门组授权</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="person in selectedMembers" :key="person.id">
                  <td>
                    <strong>{{ person.name }}</strong>
                  </td>
                  <td>{{ person.category.split(' · ')[0] }}</td>
                  <td><strong>{{ cardSummary(person) }}</strong><small class="cell-subtext">{{ person.id }}</small></td>
                  <td>
                    <span :class="['access-result', person.cards.some((card) => card.status === '正常') ? 'access-result--ok' : 'access-result--warning']"><i />{{ person.cards.some((card) => card.status === '正常') ? '有效' : '无有效门卡' }}</span>
                  </td>
                  <td>
                    <button
                      class="table-action table-action--quiet"
                      type="button"
                      @click="removeMember(person)"
                    >
                      移出门组
                    </button>
                  </td>
                </tr>
                <tr v-if="!selectedMembers.length">
                  <td colspan="5" class="empty-state">
                    此门组暂未添加人员，加入人员后可模拟刷卡判定。
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="panel door-group-test-panel">
          <div class="section-title">
            <div>
              <span class="eyebrow">本地模拟</span>
              <h2>测试刷卡授权</h2>
            </div>
            <span class="door-group-test-tag">不连接真实控制器</span>
          </div>
          <div class="door-group-test-form">
            <label class="field-label"
              >模拟人员<select v-model="testPersonId" class="real-select">
                <option v-for="person in people" :key="person.id" :value="person.id">
                  {{ person.name }} · {{ person.id }}
                </option>
              </select></label
            >
            <label class="field-label"
              >刷卡门点<select v-model="testDoorId" class="real-select">
                <option v-for="door in doors" :key="door.id" :value="door.id">
                  {{ door.name }}
                </option>
              </select></label
            >
            <button class="button button--primary" type="button" @click="simulateSwipe">
              模拟刷卡
            </button>
          </div>
          <div
            v-if="testResult"
            :class="[
              'door-group-test-result',
              testResult.allowed
                ? 'door-group-test-result--allowed'
                : 'door-group-test-result--denied',
            ]"
            role="status"
          >
            <span
              ><Check v-if="testResult.allowed" :size="17" /><ArrowRight v-else :size="17"
            /></span>
            <div>
              <strong>{{ testResult.allowed ? '允许通行 · 模拟开门' : '拒绝通行' }}</strong><small
                >{{ testResult.person }} · {{ testResult.door }}</small
              ><small>{{ testResult.reason }}</small>
            </div>
          </div>
          <p class="door-group-test-note">
            判定依据为当前门组启用状态、人员成员关系和关联门点。正式门禁策略、时段与控制器执行仍由后端服务校验。
          </p>
        </section>
      </div>
    </section>

    <section class="panel table-panel door-person-card-panel">
      <div class="section-title">
        <div><span class="eyebrow">人员与凭证</span><h2>用户—门卡列表</h2></div>
        <button class="button button--primary" type="button" @click="userDialogOpen = true"><Plus :size="15" /> 新增用户</button>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>用户</th><th>人员编号</th><th>身份 / 单位</th><th>绑定门卡</th><th>所属门组</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="person in people" :key="person.id">
              <td><strong>{{ person.name }}</strong></td>
              <td class="access-controller-id">{{ person.id }}</td>
              <td>{{ person.category }}</td>
              <td>
                <div v-if="person.cards.length" class="door-person-cards">
                  <span v-for="card in person.cards" :key="card.id" class="door-person-card">
                    <span :class="['access-result', card.status === '正常' ? 'access-result--ok' : 'access-result--warning']"><i />{{ card.maskedNumber }} · {{ card.status }}</span>
                    <button class="table-action table-action--quiet" type="button" @click="deleteCard(person, card.id, card.maskedNumber)">移除</button>
                  </span>
                </div>
                <span v-else class="muted">未绑定门卡</span>
              </td>
              <td>{{ assignedGroupsFor(person.id) }}</td>
              <td>
                <button class="table-action" type="button" @click="openCardDialog(person)">增加门卡</button>
                <button class="table-action table-action--quiet" type="button" @click="deletePerson(person)">删除用户</button>
              </td>
            </tr>
            <tr v-if="!people.length"><td colspan="6" class="empty-state">暂无人员，请新增用户。</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <section
      v-if="groupDialogOpen"
      class="voucher-dialog-backdrop"
      @click.self="groupDialogOpen = false"
    >
      <form
        class="panel voucher-create-dialog"
        aria-labelledby="group-create-title"
        @submit.prevent="createGroup"
      >
        <div class="section-title">
          <div>
            <span class="eyebrow">门禁授权 / 新建</span>
            <h2 id="group-create-title">新建门组</h2>
          </div>
          <button
            class="icon-button"
            type="button"
            aria-label="关闭"
            @click="groupDialogOpen = false"
          >
            ×
          </button>
        </div>
        <label class="field-label"
          >门组名称<input
            v-model.trim="groupDraft.name"
            class="real-select"
            required
            maxlength="80"
            placeholder="例如：一号教学楼"
        /></label>
        <label class="field-label"
          >所属区域<select v-model="groupDraft.building" class="real-select">
            <option>东校区 · 教学区</option>
            <option>东校区 · 实验区</option>
            <option>西校区 · 教学区</option>
            <option>生活区 · 宿舍区</option>
          </select></label
        >
        <label class="field-label"
          >通行策略<select v-model="groupDraft.policy" class="real-select">
            <option>师生教学时段</option>
            <option>实验室授权名单</option>
            <option>宿舍住宿人员</option>
            <option>自定义预约时段</option>
          </select></label
        >
        <label class="field-label"
          >允许通行时段<input
            v-model.trim="groupDraft.accessHours"
            class="real-select"
            required
            maxlength="64"
        /></label>
        <fieldset class="door-group-dialog-doors">
          <legend>关联门点 · 已选 {{ groupDraft.doorIds.length }} 个</legend>
          <label v-for="door in groupDraftDoorPageItems" :key="door.id"
            ><input v-model="groupDraft.doorIds" type="checkbox" :value="door.id" /><span><strong>{{ door.name }}</strong><small>{{ door.id }} · {{ door.area }}</small></span></label
          >
        </fieldset>
        <div class="door-group-association-pagination">
          <span class="muted">第 {{ groupDraftDoorPage }} / {{ associationPageCount }} 页 · 共 {{ doors.length }} 个门点</span>
          <div class="pagination">
            <button type="button" :disabled="groupDraftDoorPage <= 1" @click="groupDraftDoorPage--">上一页</button>
            <button type="button" :disabled="groupDraftDoorPage >= associationPageCount" @click="groupDraftDoorPage++">下一页</button>
          </div>
        </div>
        <p class="door-group-dialog-copy">已选门点：{{ selectedDraftDoorSummary }}</p>
        <div class="voucher-dialog-actions">
          <button class="button button--secondary" type="button" @click="groupDialogOpen = false">
            取消</button
          ><button class="button button--primary" type="submit" :disabled="groupDraft.doorIds.length === 0">
            <Check :size="15" /> 建立门组
          </button>
        </div>
      </form>
    </section>

    <section v-if="userDialogOpen" class="voucher-dialog-backdrop" @click.self="userDialogOpen = false">
      <form class="panel voucher-create-dialog" aria-labelledby="user-create-title" @submit.prevent="createUser">
        <div class="section-title">
          <div><span class="eyebrow">人员与凭证 / 新增</span><h2 id="user-create-title">新增用户</h2></div>
          <button class="icon-button" type="button" aria-label="关闭" @click="userDialogOpen = false">×</button>
        </div>
        <label class="field-label">人员编号<input v-model.trim="personDraft.id" class="real-select" required maxlength="128" /></label>
        <label class="field-label">姓名<input v-model.trim="personDraft.name" class="real-select" required maxlength="80" /></label>
        <label class="field-label">身份 / 单位<select v-model="personDraft.category" class="real-select"><option>本科生 · 计算机学院</option><option>本科生 · 人文学院</option><option>研究生 · 建筑学院</option><option>教职工 · 人文学院</option><option>后勤人员 · 后勤中心</option></select></label>
        <p v-if="userFormError" class="error-inline" role="alert">{{ userFormError }}</p>
        <div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="userDialogOpen = false">取消</button><button class="button button--primary" type="submit">创建用户</button></div>
      </form>
    </section>

    <section v-if="cardDialogOpen" class="voucher-dialog-backdrop" @click.self="cardDialogOpen = false">
      <form class="panel voucher-create-dialog" aria-labelledby="card-create-title" @submit.prevent="createCard">
        <div class="section-title">
          <div><span class="eyebrow">{{ cardOwner?.name }} / 凭证</span><h2 id="card-create-title">增加门卡</h2></div>
          <button class="icon-button" type="button" aria-label="关闭" @click="cardDialogOpen = false">×</button>
        </div>
        <label class="field-label">卡号后四位<input v-model.trim="cardSuffix" class="real-select" required pattern="[0-9]{4}" minlength="4" maxlength="4" inputmode="numeric" /></label>
        <p class="door-group-dialog-copy">演示列表只显示卡号末四位。</p>
        <p v-if="cardFormError" class="error-inline" role="alert">{{ cardFormError }}</p>
        <div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="cardDialogOpen = false">取消</button><button class="button button--primary" type="submit">绑定门卡</button></div>
      </form>
    </section>

    <section
      v-if="memberDialogOpen"
      class="voucher-dialog-backdrop"
      @click.self="memberDialogOpen = false"
    >
      <form
        class="panel voucher-create-dialog"
        aria-labelledby="member-add-title"
        @submit.prevent="addMember"
      >
        <div class="section-title">
          <div>
            <span class="eyebrow">{{ selectedGroup?.name }} / 成员</span>
            <h2 id="member-add-title">添加门组成员</h2>
          </div>
          <button
            class="icon-button"
            type="button"
            aria-label="关闭"
            @click="memberDialogOpen = false"
          >
            ×
          </button>
        </div>
        <p class="door-group-dialog-copy">添加后，该人员可按门组策略使用当前门组关联的门点。</p>
        <label class="field-label"
          >选择人员<select v-model="selectedPersonId" class="real-select" required>
            <option value="" disabled>选择校园人员</option>
            <option v-for="person in availablePeople" :key="person.id" :value="person.id">
              {{ person.name }} · {{ person.category }} · {{ cardSummary(person) }}
            </option>
          </select></label
        >
        <div class="voucher-dialog-actions">
          <button class="button button--secondary" type="button" @click="memberDialogOpen = false">
            取消</button
          ><button class="button button--primary" type="submit">
            <Plus :size="15" /> 加入门组
          </button>
        </div>
      </form>
    </section>
  </template>
  <template v-else>
    <PageHeading
      eyebrow="门禁管理 / 授权管理"
      title="门组与人员授权"
      description="按教学楼、实验区和宿舍区维护门点分组与人员授权。"
    >
      <button class="button button--primary" type="button" @click="realGroupDialogOpen = true"><Plus :size="15" /> 新建门组</button>
    </PageHeading>
    <p v-if="realMessage" class="success-inline" role="status">{{ realMessage }}</p>
    <p v-if="realError" class="error-inline" role="alert">{{ realError }}</p>
    <section v-if="realLoading" class="panel loading-state">正在读取门组和人员…</section>
    <template v-else>
      <section class="panel table-panel">
        <div class="section-title"><div><span class="eyebrow">授权范围</span><h2>门组</h2></div><span class="muted">{{ realGroups.length }} 个门组</span></div>
        <div class="table-scroll"><table class="data-table"><thead><tr><th>门组</th><th>区域</th><th>策略</th><th>门点</th><th>人员</th><th>状态</th><th>操作</th></tr></thead><tbody>
          <tr v-for="group in realGroups" :key="group.groupId" :class="{ 'is-selected-row': group.groupId === realSelectedGroupId }" @click="selectRealGroup(group.groupId)">
            <td><strong>{{ group.name }}</strong><small class="cell-subtext">{{ group.groupId }}</small></td><td>{{ group.building }}</td><td>{{ group.policyRef }}<small class="cell-subtext">{{ group.accessHours }}</small></td><td>{{ group.doorCount }}</td><td>{{ group.memberCount }}</td><td><span class="type-pill">{{ group.status }}</span></td><td><button class="table-action table-action--quiet" type="button" @click.stop="retireRealGroup(group)">退役</button></td>
          </tr>
          <tr v-if="!realGroups.length"><td colspan="7" class="empty-state">暂无门组，请先创建门组。</td></tr>
        </tbody></table></div>
      </section>

      <section v-if="realSelectedGroupId" class="panel table-panel">
        <div class="section-title"><div><span class="eyebrow">{{ realGroups.find((group) => group.groupId === realSelectedGroupId)?.name }} / 门点策略</span><h2>关联门点</h2></div><button class="button button--primary" type="button" @click="saveRealGroupDoors">保存门点关联</button></div>
        <p class="door-group-dialog-copy">当前页最多显示 12 个门点，可翻页后继续勾选。已选 {{ realGroupDoorIds.length }} 个门点。</p>
        <div class="door-group-dialog-doors real-door-association-list"><label v-for="door in realDoorPage?.items ?? []" :key="door.doorId"><input v-model="realGroupDoorIds" type="checkbox" :value="door.doorId" /><span><strong>{{ door.doorId }}</strong><small>{{ door.securityZone }} · {{ door.status }}</small></span></label><p v-if="!realDoorPage?.items.length" class="empty-state">暂无可关联门点。</p></div>
        <div class="table-footer"><span>当前页 {{ realDoorPage?.items.length ?? 0 }} 个，共 {{ realDoorPage?.totalElements ?? 0 }} 个门点</span><div class="pagination"><button type="button" :disabled="realDoorPageIndex <= 0" @click="realDoorPageIndex--; loadRealDoorPage()">上一页</button><span class="muted">第 {{ realDoorPageIndex + 1 }} / {{ realDoorPageCount }} 页</span><button type="button" :disabled="realDoorPageIndex + 1 >= realDoorPageCount" @click="realDoorPageIndex++; loadRealDoorPage()">下一页</button></div></div>
      </section>

      <section v-if="realSelectedGroupId" class="panel table-panel">
        <div class="section-title"><div><span class="eyebrow">门组成员</span><h2>授权人员</h2></div><button class="button button--primary" type="button" @click="realMemberDialogOpen = true"><Plus :size="15" /> 添加人员</button></div>
        <div class="table-scroll"><table class="data-table"><thead><tr><th>人员</th><th>编号</th><th>部门</th><th>门卡</th><th>操作</th></tr></thead><tbody><tr v-for="person in realGroupMembers" :key="person.personId"><td><strong>{{ person.displayName }}</strong></td><td>{{ person.personId }}</td><td>{{ person.departmentCode || '—' }}</td><td>{{ person.activeCardCount }} / {{ person.cardCount }}</td><td><button class="table-action table-action--quiet" type="button" @click="removeRealMember(person)">移出门组</button></td></tr><tr v-if="!realGroupMembers.length"><td colspan="5" class="empty-state">当前门组还没有授权人员。</td></tr></tbody></table></div>
      </section>

      <section class="panel table-panel door-person-card-panel">
        <div class="section-title"><div><span class="eyebrow">独立门禁目录</span><h2>用户—门卡</h2></div><button class="button button--primary" type="button" @click="realPersonDialogOpen = true"><Plus :size="15" /> 新增用户</button></div>
        <div class="table-scroll"><table class="data-table"><thead><tr><th>用户</th><th>人员编号</th><th>身份</th><th>部门</th><th>门卡</th><th>状态</th><th>操作</th></tr></thead><tbody>
          <tr v-for="person in realPeople" :key="person.personId" :class="{ 'is-selected-row': person.personId === realSelectedPersonId }" @click="selectRealPerson(person.personId)">
            <td><strong>{{ person.displayName }}</strong></td><td class="access-controller-id">{{ person.personId }}</td><td>{{ person.personnelType }}</td><td>{{ person.departmentCode || '—' }}</td><td>{{ person.activeCardCount }} / {{ person.cardCount }}</td><td><span class="type-pill">{{ person.status }}</span></td><td><button class="table-action" type="button" @click.stop="realSelectedPersonId = person.personId; realCardDialogOpen = true">增加门卡</button></td>
          </tr>
          <tr v-if="!realPeople.length"><td colspan="7" class="empty-state">暂无用户，请先新增用户。</td></tr>
        </tbody></table></div>
      </section>

      <section v-if="realSelectedPerson" class="panel table-panel door-person-card-panel">
        <div class="section-title"><div><span class="eyebrow">{{ realSelectedPerson.displayName }} / 门卡</span><h2>卡片明细</h2></div><button class="button button--secondary" type="button" @click="realCardDialogOpen = true">增加门卡</button></div>
        <div class="table-scroll"><table class="data-table"><thead><tr><th>卡号</th><th>发卡方</th><th>状态</th><th>有效期</th><th>操作</th></tr></thead><tbody>
          <tr v-for="card in realCards" :key="card.cardId"><td>{{ card.maskedNumber }}</td><td>{{ card.issuer }}</td><td><span class="type-pill">{{ card.status }}</span></td><td>{{ card.validFrom }}<span v-if="card.validUntil"> 至 {{ card.validUntil }}</span></td><td><button v-if="card.status === 'ACTIVE'" class="table-action table-action--quiet" type="button" @click="portalApi.updateAccessCardStatus(tenantId, realSelectedPerson!.personId, card.cardId, 'LOST').then(() => selectRealPerson(realSelectedPerson!.personId))">挂失</button><button v-else class="table-action" type="button" @click="portalApi.updateAccessCardStatus(tenantId, realSelectedPerson!.personId, card.cardId, 'ACTIVE').then(() => selectRealPerson(realSelectedPerson!.personId))">恢复</button></td></tr>
          <tr v-if="!realCards.length"><td colspan="5" class="empty-state">该用户还没有门卡。</td></tr>
        </tbody></table></div>
      </section>
    </template>

    <section v-if="realGroupDialogOpen" class="voucher-dialog-backdrop" @click.self="realGroupDialogOpen = false"><form class="panel voucher-create-dialog" @submit.prevent="createRealGroup"><div class="section-title"><div><span class="eyebrow">门禁授权 / 新增</span><h2>新建门组</h2></div><button class="icon-button" type="button" @click="realGroupDialogOpen = false">×</button></div><label class="field-label">门组名称<input v-model.trim="realGroupDraft.name" class="real-select" required /></label><label class="field-label">所属区域<input v-model.trim="realGroupDraft.building" class="real-select" required /></label><label class="field-label">策略引用<input v-model.trim="realGroupDraft.policyRef" class="real-select" required /></label><label class="field-label">通行时段<input v-model.trim="realGroupDraft.accessHours" class="real-select" required /></label><div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="realGroupDialogOpen = false">取消</button><button class="button button--primary" type="submit">创建</button></div></form></section>
    <section v-if="realPersonDialogOpen" class="voucher-dialog-backdrop" @click.self="realPersonDialogOpen = false"><form class="panel voucher-create-dialog" @submit.prevent="createRealPerson"><div class="section-title"><div><span class="eyebrow">人员目录 / 新增</span><h2>新增用户</h2></div><button class="icon-button" type="button" @click="realPersonDialogOpen = false">×</button></div><label class="field-label">人员编号<input v-model.trim="realPersonDraft.personId" class="real-select" required /></label><label class="field-label">姓名<input v-model.trim="realPersonDraft.displayName" class="real-select" required /></label><label class="field-label">部门<input v-model.trim="realPersonDraft.departmentCode" class="real-select" /></label><label class="field-label">人员类型<input v-model.trim="realPersonDraft.personnelType" class="real-select" required /></label><div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="realPersonDialogOpen = false">取消</button><button class="button button--primary" type="submit">创建</button></div></form></section>
    <section v-if="realCardDialogOpen && realSelectedPerson" class="voucher-dialog-backdrop" @click.self="realCardDialogOpen = false"><form class="panel voucher-create-dialog" @submit.prevent="createRealCard"><div class="section-title"><div><span class="eyebrow">{{ realSelectedPerson.displayName }} / 门卡</span><h2>增加门卡</h2></div><button class="icon-button" type="button" @click="realCardDialogOpen = false">×</button></div><label class="field-label">opaque 凭证引用<input v-model.trim="realCardDraft.credentialRef" class="real-select" required /></label><label class="field-label">显示卡号<input v-model.trim="realCardDraft.maskedNumber" class="real-select" placeholder="•••• 2086" required /></label><label class="field-label">发卡方<input v-model.trim="realCardDraft.issuer" class="real-select" required /></label><div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="realCardDialogOpen = false">取消</button><button class="button button--primary" type="submit">绑定门卡</button></div></form></section>
    <section v-if="realMemberDialogOpen" class="voucher-dialog-backdrop" @click.self="realMemberDialogOpen = false"><form class="panel voucher-create-dialog" @submit.prevent="addRealMember"><div class="section-title"><div><span class="eyebrow">门组成员 / 新增</span><h2>添加授权人员</h2></div><button class="icon-button" type="button" @click="realMemberDialogOpen = false">×</button></div><label class="field-label">选择人员<select v-model="realMemberId" class="real-select" required><option value="" disabled>请选择人员</option><option v-for="person in realAvailableMembers" :key="person.personId" :value="person.personId">{{ person.displayName }} · {{ person.personId }}</option></select></label><div class="voucher-dialog-actions"><button class="button button--secondary" type="button" @click="realMemberDialogOpen = false">取消</button><button class="button button--primary" type="submit">加入门组</button></div></form></section>
  </template>
</template>
