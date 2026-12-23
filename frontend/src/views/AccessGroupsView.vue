<script setup lang="ts">
import { Building2, Check, Clock3, CreditCard, DoorOpen, Pencil, Plus, RefreshCw, UserPlus, UsersRound, X } from '@lucide/vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'

import { portalApi, type AccessCard, type AccessPerson, type DoorAsset, type DoorGroup } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const groups = ref<DoorGroup[]>([])
const people = ref<AccessPerson[]>([])
const cards = ref<AccessCard[]>([])
const doors = ref<DoorAsset[]>([])
const members = ref<AccessPerson[]>([])
const selectedGroupId = ref('')
const selectedPersonId = ref('')
const selectedPerson = computed(() => people.value.find((person) => person.personId === selectedPersonId.value))
const selectedGroup = computed(() => groups.value.find((group) => group.groupId === selectedGroupId.value))
const groupPage = ref(0)
const groupTotal = ref(0)
const groupSearch = ref('')
const personPage = ref(0)
const personTotal = ref(0)
const personSearch = ref('')
const doorPage = ref(0)
const doorTotal = ref(0)
const groupDoorIds = ref<string[]>([])
const loading = ref(false)
const error = ref('')
const message = ref('')
const groupDialog = ref(false)
const personDialog = ref(false)
const cardDialog = ref(false)
const memberDialog = ref(false)
const pendingGroupAction = ref<{ type: 'retire'; group: DoorGroup } | { type: 'remove-member'; groupId: string; person: AccessPerson }>()
const groupActionSaving = ref(false)
const editingGroup = ref<DoorGroup>()
const editingPerson = ref(false)
const editingCard = ref<AccessCard>()
const personForm = reactive({ personId: '', displayName: '', departmentCode: '', personnelType: '本科生', employmentStatus: 'ACTIVE' })
const groupForm = reactive({ name: '', building: '', policyRef: '', accessHours: '' })
const cardForm = reactive({ credentialRef: '', maskedNumber: '', issuer: '', validFrom: '', validUntil: '' })
const memberId = ref('')
const detailTab = ref<'doors' | 'members' | 'people' | 'cards'>('doors')

const availableMembers = computed(() => people.value.filter((person) => !members.value.some((member) => member.personId === person.personId)))
const doorPageCount = computed(() => Math.max(1, Math.ceil(doorTotal.value / 12)))
const personPageCount = computed(() => Math.max(1, Math.ceil(personTotal.value / 20)))
const groupPageCount = computed(() => Math.max(1, Math.ceil(groupTotal.value / 20)))

onMounted(() => { void loadWorkspace() })
watch(selectedGroupId, () => {
  detailTab.value = 'doors'
  void loadGroupDetail()
})

async function loadWorkspace(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [groupPageResult, personPageResult, doorPageResult] = await Promise.all([
      portalApi.getDoorGroups(tenantId, groupPage.value, 20, groupSearch.value),
      portalApi.getAccessPeople(tenantId, personPage.value, 20, personSearch.value),
      portalApi.getDoorAssetPage(tenantId, doorPage.value, 12),
    ])
    groups.value = groupPageResult.items
    groupTotal.value = groupPageResult.totalElements
    people.value = personPageResult.items
    personTotal.value = personPageResult.totalElements
    doors.value = doorPageResult.items
    doorTotal.value = doorPageResult.totalElements
    if (!selectedGroupId.value || !groups.value.some((group) => group.groupId === selectedGroupId.value)) selectedGroupId.value = groups.value[0]?.groupId ?? ''
    if (!selectedPersonId.value || !people.value.some((person) => person.personId === selectedPersonId.value)) selectedPersonId.value = people.value[0]?.personId ?? ''
    if (selectedPersonId.value) cards.value = await portalApi.getAccessPersonCards(tenantId, selectedPersonId.value)
    await loadGroupDetail()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '门组和人员读取失败。' }
  finally { loading.value = false }
}

async function loadGroupDetail(): Promise<void> {
  if (!selectedGroupId.value) { members.value = []; groupDoorIds.value = []; return }
  try {
    const [group, groupMembers] = await Promise.all([portalApi.getDoorGroup(tenantId, selectedGroupId.value), portalApi.getDoorGroupMembers(tenantId, selectedGroupId.value)])
    groupDoorIds.value = group.doorIds
    members.value = groupMembers
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '门组详情读取失败。' }
}

async function loadDoors(): Promise<void> {
  try { doors.value = (await portalApi.getDoorAssetPage(tenantId, doorPage.value, 12)).items } catch (cause) { error.value = cause instanceof Error ? cause.message : '门点读取失败。' }
}

async function selectPerson(personId: string): Promise<void> {
  selectedPersonId.value = personId
  cards.value = await portalApi.getAccessPersonCards(tenantId, personId)
}

function openCreateGroup(): void { editingGroup.value = undefined; Object.assign(groupForm, { name: '', building: '', policyRef: '', accessHours: '' }); groupDialog.value = true }
function openEditGroup(group: DoorGroup): void { editingGroup.value = group; Object.assign(groupForm, { name: group.name, building: group.building, policyRef: group.policyRef, accessHours: group.accessHours }); groupDialog.value = true }
function openCreatePerson(): void { editingPerson.value = false; Object.assign(personForm, { personId: '', displayName: '', departmentCode: '', personnelType: '本科生', employmentStatus: 'ACTIVE' }); personDialog.value = true }
function openEditPerson(person: AccessPerson): void { editingPerson.value = true; Object.assign(personForm, { personId: person.personId, displayName: person.displayName, departmentCode: person.departmentCode || '', personnelType: person.personnelType, employmentStatus: person.employmentStatus }); personDialog.value = true }
function openCreateCard(): void { editingCard.value = undefined; Object.assign(cardForm, { credentialRef: '', maskedNumber: '', issuer: '', validFrom: '', validUntil: '' }); cardDialog.value = true }
function openEditCard(card: AccessCard): void { editingCard.value = card; Object.assign(cardForm, { credentialRef: '', maskedNumber: card.maskedNumber, issuer: card.issuer, validFrom: card.validFrom?.slice(0, 16) || '', validUntil: card.validUntil?.slice(0, 16) || '' }); cardDialog.value = true }

function statusLabel(status: string): string {
  if (status === 'ACTIVE') return '启用中'
  if (status === 'INACTIVE') return '已停用'
  if (status === 'RETIRED') return '已退役'
  if (status === 'LOST') return '已挂失'
  return status
}

async function saveGroup(): Promise<void> {
  try { const result = editingGroup.value ? await portalApi.updateDoorGroup(tenantId, editingGroup.value.groupId, groupForm) : await portalApi.createDoorGroup(tenantId, groupForm); message.value = `门组“${result.name}”已保存。`; groupDialog.value = false; editingGroup.value = undefined; await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '门组保存失败。' }
}
async function savePerson(): Promise<void> {
  try { if (editingPerson.value) await portalApi.updateAccessPerson(tenantId, personForm.personId, personForm); else await portalApi.createAccessPerson(tenantId, personForm); message.value = '人员资料已保存。'; personDialog.value = false; await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '人员保存失败。' }
}
async function saveCard(): Promise<void> {
  if (!selectedPerson.value) return
  const body = { maskedNumber: cardForm.maskedNumber, issuer: cardForm.issuer, validFrom: cardForm.validFrom ? new Date(cardForm.validFrom).toISOString() : undefined, validUntil: cardForm.validUntil ? new Date(cardForm.validUntil).toISOString() : null }
  try { if (editingCard.value) await portalApi.updateAccessPersonCard(tenantId, selectedPerson.value.personId, editingCard.value.cardId, body); else await portalApi.createAccessPersonCard(tenantId, selectedPerson.value.personId, { ...body, credentialRef: cardForm.credentialRef }); message.value = '门卡资料已保存。'; cardDialog.value = false; cards.value = await portalApi.getAccessPersonCards(tenantId, selectedPerson.value.personId); await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '门卡保存失败。' }
}
function retireGroup(group: DoorGroup): void { pendingGroupAction.value = { type: 'retire', group } }
async function saveDoors(): Promise<void> { if (!selectedGroupId.value) return; try { await portalApi.replaceDoorGroupDoors(tenantId, selectedGroupId.value, groupDoorIds.value); message.value = '门点关联已保存。'; await loadGroupDetail() } catch (cause) { error.value = cause instanceof Error ? cause.message : '门点关联保存失败。' } }
async function addMember(): Promise<void> { if (!selectedGroupId.value || !memberId.value) return; error.value = ''; try { await portalApi.addDoorGroupMember(tenantId, selectedGroupId.value, memberId.value); memberId.value = ''; memberDialog.value = false; await loadGroupDetail() } catch (cause) { error.value = cause instanceof Error ? cause.message : '添加成员失败。' } }
function removeMember(person: AccessPerson): void { if (selectedGroupId.value) pendingGroupAction.value = { type: 'remove-member', groupId: selectedGroupId.value, person } }
async function setCardStatus(card: AccessCard, status: string): Promise<void> { if (!selectedPerson.value) return; try { await portalApi.updateAccessCardStatus(tenantId, selectedPerson.value.personId, card.cardId, status); cards.value = await portalApi.getAccessPersonCards(tenantId, selectedPerson.value.personId) } catch (cause) { error.value = cause instanceof Error ? cause.message : '门卡状态更新失败。' } }
async function setPersonStatus(person: AccessPerson, status: string): Promise<void> { try { await portalApi.updateAccessPersonStatus(tenantId, person.personId, status); await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '人员状态更新失败。' } }

async function confirmGroupAction(): Promise<void> {
  const action = pendingGroupAction.value
  if (!action) return
  groupActionSaving.value = true
  error.value = ''
  message.value = ''
  try {
    if (action.type === 'retire') {
      await portalApi.retireDoorGroup(tenantId, action.group.groupId)
      message.value = '门组已退役。'
      pendingGroupAction.value = undefined
      await loadWorkspace()
    } else {
      await portalApi.removeDoorGroupMember(tenantId, action.groupId, action.person.personId)
      pendingGroupAction.value = undefined
      await loadGroupDetail()
    }
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : action.type === 'retire' ? '门组退役失败。' : '移除成员失败。'
  } finally {
    groupActionSaving.value = false
  }
}
</script>

<template>
  <div class="access-page access-groups-page">
    <PageHeading eyebrow="门禁管理 / 授权管理" title="门组授权" description="配置门点范围和人员通行权限。">
      <button class="button button--secondary" type="button" :disabled="loading" @click="loadWorkspace"><RefreshCw :size="15" />刷新</button>
      <button class="button button--primary" type="button" @click="openCreateGroup"><Plus :size="16" />新建门组</button>
    </PageHeading>

    <div class="access-message-stack" aria-live="polite">
      <p v-if="message" class="success-inline" role="status">{{ message }}</p>
      <p v-if="error" class="error-inline" role="alert">{{ error }}</p>
    </div>

    <div class="access-groups-workspace">
      <aside class="access-group-index panel" aria-label="门组目录">
        <header class="access-group-index__header">
          <div><span class="eyebrow">授权范围</span><h2>门组目录</h2></div>
          <span class="access-total-count">{{ groupTotal }}</span>
        </header>
        <form class="access-search" @submit.prevent="groupPage = 0; loadWorkspace()">
          <label for="group-search">按名称、区域或策略搜索</label>
          <div><input id="group-search" v-model="groupSearch" type="search" placeholder="搜索门组" /><button class="button button--quiet" type="submit">搜索</button></div>
        </form>
        <div class="access-group-list" aria-live="polite">
          <button
            v-for="group in groups"
            :key="group.groupId"
            class="access-group-choice"
            :class="{ 'access-group-choice--active': group.groupId === selectedGroupId }"
            type="button"
            :aria-pressed="group.groupId === selectedGroupId"
            @click="selectedGroupId = group.groupId"
          >
            <span class="access-group-choice__main">
              <strong>{{ group.name }}</strong>
              <span>{{ group.building }}</span>
            </span>
            <span class="access-group-choice__meta"><span>{{ group.doorCount }} 门点</span><span>{{ group.memberCount }} 人员</span></span>
            <span class="access-state" :class="`access-state--${group.status.toLowerCase()}`">{{ statusLabel(group.status) }}</span>
          </button>
          <p v-if="!groups.length && !loading" class="access-empty">没有匹配的门组。</p>
          <p v-if="loading && !groups.length" class="access-loading">正在读取门组…</p>
        </div>
        <footer class="access-group-index__footer">
          <span>第 {{ groupPage + 1 }} / {{ groupPageCount }} 页</span>
          <div class="pagination"><button type="button" :disabled="groupPage <= 0 || loading" @click="groupPage--; loadWorkspace()">上一页</button><button type="button" :disabled="groupPage + 1 >= groupPageCount || loading" @click="groupPage++; loadWorkspace()">下一页</button></div>
        </footer>
      </aside>

      <section v-if="selectedGroup" class="access-group-detail panel" aria-label="门组详情">
        <header class="access-group-detail__header">
          <div>
            <span class="eyebrow">当前门组</span>
            <div class="access-group-title-row"><h2>{{ selectedGroup.name }}</h2><span class="access-state" :class="`access-state--${selectedGroup.status.toLowerCase()}`">{{ statusLabel(selectedGroup.status) }}</span></div>
            <p class="access-group-context"><Building2 :size="15" />{{ selectedGroup.building }}<span>{{ selectedGroup.policyRef }}</span></p>
          </div>
          <div class="access-group-actions">
            <button v-if="selectedGroup.status !== 'RETIRED'" class="button button--secondary" type="button" @click="openEditGroup(selectedGroup)"><Pencil :size="15" />编辑</button>
            <button v-if="selectedGroup.status !== 'RETIRED'" class="button button--quiet access-button--danger" type="button" @click="retireGroup(selectedGroup)">退役门组</button>
          </div>
        </header>

        <dl class="access-group-facts">
          <div><dt><DoorOpen :size="15" />关联门点</dt><dd>{{ selectedGroup.doorCount }}</dd></div>
          <div><dt><UsersRound :size="15" />授权人员</dt><dd>{{ selectedGroup.memberCount }}</dd></div>
          <div><dt><Clock3 :size="15" />通行时段</dt><dd>{{ selectedGroup.accessHours }}</dd></div>
          <div><dt>门组编号</dt><dd class="access-mono">{{ selectedGroup.groupId }}</dd></div>
        </dl>

        <nav class="access-detail-tabs" aria-label="门组资料">
          <button type="button" :class="{ 'access-detail-tab--active': detailTab === 'doors' }" @click="detailTab = 'doors'"><DoorOpen :size="16" />门点范围</button>
          <button type="button" :class="{ 'access-detail-tab--active': detailTab === 'members' }" @click="detailTab = 'members'"><UsersRound :size="16" />授权人员 <span>{{ members.length }}</span></button>
          <button type="button" :class="{ 'access-detail-tab--active': detailTab === 'people' }" @click="detailTab = 'people'"><UserPlus :size="16" />人员目录</button>
          <button type="button" :class="{ 'access-detail-tab--active': detailTab === 'cards' }" @click="detailTab = 'cards'"><CreditCard :size="16" />门卡资料</button>
        </nav>

        <section v-if="detailTab === 'doors'" class="access-detail-panel">
          <header class="access-subsection-heading"><div><h3>门点范围</h3><p>选择此门组可以管理的门点。</p></div><button class="button button--primary" type="button" :disabled="selectedGroup.status === 'RETIRED'" @click="saveDoors">保存关联</button></header>
          <div class="access-door-options">
            <label v-for="door in doors" :key="door.doorId" class="access-door-option" :class="{ 'access-door-option--selected': groupDoorIds.includes(door.doorId) }">
              <input v-model="groupDoorIds" type="checkbox" :value="door.doorId" :disabled="selectedGroup.status === 'RETIRED'" />
              <span class="access-door-option__copy"><strong>{{ door.doorId }}</strong><small>{{ door.securityZone }} · {{ door.doorType }}</small></span>
              <span class="access-state" :class="`access-state--${door.status.toLowerCase()}`">{{ statusLabel(door.status) }}</span>
            </label>
            <p v-if="!doors.length" class="access-empty">当前租户还没有登记门点。</p>
          </div>
          <footer class="access-list-footer"><span>已选 {{ groupDoorIds.length }} 个，共 {{ doorTotal }} 个门点</span><div class="pagination"><button type="button" :disabled="doorPage <= 0" @click="doorPage--; loadDoors()">上一页</button><span>第 {{ doorPage + 1 }} / {{ doorPageCount }} 页</span><button type="button" :disabled="doorPage + 1 >= doorPageCount" @click="doorPage++; loadDoors()">下一页</button></div></footer>
        </section>

        <section v-else-if="detailTab === 'members'" class="access-detail-panel">
          <header class="access-subsection-heading"><div><h3>授权人员</h3><p>管理当前门组的通行成员。</p></div><button class="button button--primary" type="button" :disabled="selectedGroup.status === 'RETIRED' || !availableMembers.length" @click="memberDialog = true"><Plus :size="15" />添加人员</button></header>
          <div class="access-person-list">
            <article v-for="person in members" :key="person.personId" class="access-person-row">
              <span class="access-person-avatar">{{ person.displayName.slice(0, 1) }}</span>
              <div class="access-person-row__identity"><strong>{{ person.displayName }}</strong><span>{{ person.personId }}<template v-if="person.departmentCode"> · {{ person.departmentCode }}</template></span></div>
              <span class="access-person-cards"><CreditCard :size="15" />{{ person.activeCardCount }} / {{ person.cardCount }} 张有效门卡</span>
              <button class="button button--quiet access-button--danger" type="button" :disabled="selectedGroup.status === 'RETIRED'" @click="removeMember(person)">移除</button>
            </article>
            <p v-if="!members.length" class="access-empty">该门组还没有授权人员。</p>
          </div>
        </section>

        <section v-else-if="detailTab === 'people'" class="access-detail-panel">
          <header class="access-subsection-heading"><div><h3>人员目录</h3><p>维护可加入门组的人员资料。</p></div><button class="button button--primary" type="button" @click="openCreatePerson"><Plus :size="15" />新增人员</button></header>
          <form class="access-search access-search--inline" @submit.prevent="personPage = 0; loadWorkspace()"><label for="person-search">搜索人员</label><div><input id="person-search" v-model="personSearch" type="search" placeholder="姓名、编号或部门" /><button class="button button--quiet" type="submit">搜索</button></div></form>
          <div class="access-table-scroll"><table class="access-table"><thead><tr><th>人员</th><th>人员类型</th><th>门卡</th><th>状态</th><th>操作</th></tr></thead><tbody>
            <tr v-for="person in people" :key="person.personId" :class="{ 'access-table__row--selected': person.personId === selectedPersonId }">
              <td><strong>{{ person.displayName }}</strong><small>{{ person.personId }}<template v-if="person.departmentCode"> · {{ person.departmentCode }}</template></small></td>
              <td>{{ person.personnelType }}</td><td>{{ person.activeCardCount }} / {{ person.cardCount }}</td>
              <td><span class="access-state" :class="`access-state--${person.status.toLowerCase()}`">{{ statusLabel(person.status) }}</span></td>
              <td><div class="access-row-actions"><button type="button" @click="selectPerson(person.personId); detailTab = 'cards'">门卡</button><button type="button" @click="openEditPerson(person)">编辑</button><button v-if="person.status !== 'RETIRED'" type="button" @click="setPersonStatus(person, person.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE')">{{ person.status === 'ACTIVE' ? '停用' : '启用' }}</button></div></td>
            </tr>
            <tr v-if="!people.length"><td colspan="5" class="access-table__empty">没有匹配的人员。</td></tr>
          </tbody></table></div>
          <footer class="access-list-footer"><span>第 {{ personPage + 1 }} / {{ personPageCount }} 页 · 共 {{ personTotal }} 人</span><div class="pagination"><button type="button" :disabled="personPage <= 0" @click="personPage--; loadWorkspace()">上一页</button><button type="button" :disabled="personPage + 1 >= personPageCount" @click="personPage++; loadWorkspace()">下一页</button></div></footer>
        </section>

        <section v-else class="access-detail-panel">
          <header class="access-subsection-heading"><div><h3>门卡资料</h3><p>查看并维护人员门卡及有效期。</p></div><button class="button button--primary" type="button" :disabled="!selectedPerson" @click="openCreateCard"><Plus :size="15" />增加门卡</button></header>
          <div v-if="selectedPerson" class="access-selected-person"><span class="access-person-avatar">{{ selectedPerson.displayName.slice(0, 1) }}</span><div><strong>{{ selectedPerson.displayName }}</strong><span>{{ selectedPerson.personId }}<template v-if="selectedPerson.departmentCode"> · {{ selectedPerson.departmentCode }}</template></span></div><span>{{ selectedPerson.activeCardCount }} 张有效门卡</span></div>
          <p v-else class="access-empty">请先在人员目录中选择人员。</p>
          <div v-if="selectedPerson" class="access-table-scroll"><table class="access-table"><thead><tr><th>显示卡号</th><th>发卡方</th><th>状态</th><th>有效期</th><th>操作</th></tr></thead><tbody>
            <tr v-for="card in cards" :key="card.cardId"><td><strong>{{ card.maskedNumber }}</strong></td><td>{{ card.issuer }}</td><td><span class="access-state" :class="`access-state--${card.status.toLowerCase()}`">{{ statusLabel(card.status) }}</span></td><td>{{ card.validFrom }}<template v-if="card.validUntil"> 至 {{ card.validUntil }}</template></td><td><div class="access-row-actions"><button type="button" @click="openEditCard(card)">编辑</button><button type="button" @click="setCardStatus(card, card.status === 'ACTIVE' ? 'LOST' : 'ACTIVE')">{{ card.status === 'ACTIVE' ? '挂失' : '恢复' }}</button></div></td></tr>
            <tr v-if="!cards.length"><td colspan="5" class="access-table__empty">该人员没有门卡资料。</td></tr>
          </tbody></table></div>
        </section>
      </section>

      <section v-else class="access-group-detail panel access-no-selection"><span class="eyebrow">授权范围</span><h2>{{ loading ? '正在读取门组' : '选择一个门组' }}</h2><p>{{ loading ? '请稍候。' : '从左侧目录选择门组，查看和编辑通行范围。' }}</p><button v-if="!loading" class="button button--primary" type="button" @click="openCreateGroup"><Plus :size="15" />新建门组</button></section>
    </div>

    <section v-if="groupDialog || personDialog || cardDialog || memberDialog" class="access-dialog-backdrop">
      <form v-if="groupDialog" class="access-dialog panel" @submit.prevent="saveGroup">
        <header><div><span class="eyebrow">门组信息</span><h2>{{ editingGroup ? '编辑门组' : '新建门组' }}</h2></div><button type="button" aria-label="关闭" @click="groupDialog = false"><X :size="18" /></button></header>
        <label class="field-label">门组名称<input v-model.trim="groupForm.name" class="real-select" required /></label><label class="field-label">所属区域<input v-model.trim="groupForm.building" class="real-select" required /></label><label class="field-label">通行策略<input v-model.trim="groupForm.policyRef" class="real-select" required /></label><label class="field-label">允许时段<input v-model.trim="groupForm.accessHours" class="real-select" required placeholder="例如 06:00-22:00" /></label>
        <footer><button class="button button--secondary" type="button" @click="groupDialog = false">取消</button><button class="button button--primary" type="submit"><Check :size="15" />保存门组</button></footer>
      </form>
      <form v-else-if="personDialog" class="access-dialog panel" @submit.prevent="savePerson">
        <header><div><span class="eyebrow">人员目录</span><h2>{{ editingPerson ? '编辑人员' : '新增人员' }}</h2></div><button type="button" aria-label="关闭" @click="personDialog = false"><X :size="18" /></button></header>
        <label class="field-label">人员编号<input v-model.trim="personForm.personId" class="real-select" required :readonly="editingPerson" /></label><label class="field-label">姓名<input v-model.trim="personForm.displayName" class="real-select" required /></label><label class="field-label">部门编号<input v-model.trim="personForm.departmentCode" class="real-select" /></label><label class="field-label">人员类型<input v-model.trim="personForm.personnelType" class="real-select" required /></label><label class="field-label">任职状态<select v-model="personForm.employmentStatus" class="real-select"><option>ACTIVE</option><option>INACTIVE</option><option>ON_LEAVE</option><option>RETIRED</option></select></label>
        <footer><button class="button button--secondary" type="button" @click="personDialog = false">取消</button><button class="button button--primary" type="submit">保存人员</button></footer>
      </form>
      <form v-else-if="cardDialog" class="access-dialog panel" @submit.prevent="saveCard">
        <header><div><span class="eyebrow">{{ selectedPerson?.displayName || '人员' }}</span><h2>{{ editingCard ? '编辑门卡' : '增加门卡' }}</h2></div><button type="button" aria-label="关闭" @click="cardDialog = false"><X :size="18" /></button></header>
        <label class="field-label">凭证引用<input v-model.trim="cardForm.credentialRef" class="real-select" :required="!editingCard" :readonly="Boolean(editingCard)" /></label><label class="field-label">显示卡号<input v-model.trim="cardForm.maskedNumber" class="real-select" required /></label><label class="field-label">发卡方<input v-model.trim="cardForm.issuer" class="real-select" required /></label><label class="field-label">有效期开始<input v-model="cardForm.validFrom" class="real-select" type="datetime-local" /></label><label class="field-label">有效期结束<input v-model="cardForm.validUntil" class="real-select" type="datetime-local" /></label>
        <footer><button class="button button--secondary" type="button" @click="cardDialog = false">取消</button><button class="button button--primary" type="submit">保存门卡</button></footer>
      </form>
      <form v-else class="access-dialog panel" @submit.prevent="addMember">
        <header><div><span class="eyebrow">{{ selectedGroup?.name }}</span><h2>添加授权人员</h2></div><button type="button" aria-label="关闭" @click="memberDialog = false"><X :size="18" /></button></header>
        <label class="field-label">人员<select v-model="memberId" class="real-select" required><option value="" disabled>请选择人员</option><option v-for="person in availableMembers" :key="person.personId" :value="person.personId">{{ person.displayName }} · {{ person.personId }}</option></select></label>
        <footer><button class="button button--secondary" type="button" @click="memberDialog = false">取消</button><button class="button button--primary" type="submit">加入门组</button></footer>
      </form>
    </section>

    <section v-if="pendingGroupAction" class="access-dialog-backdrop">
      <section class="access-dialog access-confirm-dialog panel" role="alertdialog" aria-modal="true" aria-labelledby="group-action-title">
        <header><div><span class="eyebrow">{{ pendingGroupAction.type === 'retire' ? '门组管理' : pendingGroupAction.groupId }}</span><h2 id="group-action-title">{{ pendingGroupAction.type === 'retire' ? '退役门组' : '移除授权人员' }}</h2></div><button type="button" aria-label="关闭确认框" :disabled="groupActionSaving" @click="pendingGroupAction = undefined"><X :size="18" /></button></header>
        <p>{{ pendingGroupAction.type === 'retire' ? `确定退役“${pendingGroupAction.group.name}”吗？` : `确定从当前门组移除${pendingGroupAction.person.displayName}吗？` }}</p>
        <footer><button class="button button--secondary" type="button" :disabled="groupActionSaving" @click="pendingGroupAction = undefined">取消</button><button class="button button--primary access-button--danger" type="button" :disabled="groupActionSaving" @click="confirmGroupAction">{{ groupActionSaving ? '正在处理…' : '确认操作' }}</button></footer>
      </section>
    </section>
  </div>
</template>
