<script setup lang="ts">
import { Plus, Check } from '@lucide/vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'

import { portalApi, type AccessCard, type AccessPerson, type DoorGroup } from '@/api/portal'
import PageHeading from '@/components/PageHeading.vue'

const tenantId = import.meta.env.VITE_ACCESS_TENANT_ID || 'default'
const groups = ref<DoorGroup[]>([])
const people = ref<AccessPerson[]>([])
const cards = ref<AccessCard[]>([])
const doors = ref<{ doorId: string; securityZone: string; status: string }[]>([])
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
const editingGroup = ref<DoorGroup>()
const editingPerson = ref(false)
const editingCard = ref<AccessCard>()
const personForm = reactive({ personId: '', displayName: '', departmentCode: '', personnelType: '本科生', employmentStatus: 'ACTIVE' })
const groupForm = reactive({ name: '', building: '', policyRef: '', accessHours: '' })
const cardForm = reactive({ credentialRef: '', maskedNumber: '', issuer: '', validFrom: '', validUntil: '' })
const memberId = ref('')

const availableMembers = computed(() => people.value.filter((person) => !members.value.some((member) => member.personId === person.personId)))
const doorPageCount = computed(() => Math.max(1, Math.ceil(doorTotal.value / 12)))
const personPageCount = computed(() => Math.max(1, Math.ceil(personTotal.value / 20)))
const groupPageCount = computed(() => Math.max(1, Math.ceil(groupTotal.value / 20)))

onMounted(() => { void loadWorkspace() })
watch(selectedGroupId, () => { void loadGroupDetail() })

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
async function retireGroup(group: DoorGroup): Promise<void> { if (!window.confirm(`确定退役“${group.name}”吗？`)) return; try { await portalApi.retireDoorGroup(tenantId, group.groupId); message.value = '门组已退役。'; await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '门组退役失败。' } }
async function saveDoors(): Promise<void> { if (!selectedGroupId.value) return; try { await portalApi.replaceDoorGroupDoors(tenantId, selectedGroupId.value, groupDoorIds.value); message.value = '门点关联已保存。'; await loadGroupDetail() } catch (cause) { error.value = cause instanceof Error ? cause.message : '门点关联保存失败。' } }
async function addMember(): Promise<void> { if (!selectedGroupId.value || !memberId.value) return; error.value = ''; try { await portalApi.addDoorGroupMember(tenantId, selectedGroupId.value, memberId.value); memberId.value = ''; memberDialog.value = false; await loadGroupDetail() } catch (cause) { error.value = cause instanceof Error ? cause.message : '添加成员失败。' } }
async function removeMember(person: AccessPerson): Promise<void> { if (!selectedGroupId.value || !window.confirm(`确定移除${person.displayName}吗？`)) return; try { await portalApi.removeDoorGroupMember(tenantId, selectedGroupId.value, person.personId); await loadGroupDetail() } catch (cause) { error.value = cause instanceof Error ? cause.message : '移除成员失败。' } }
async function setCardStatus(card: AccessCard, status: string): Promise<void> { if (!selectedPerson.value) return; try { await portalApi.updateAccessCardStatus(tenantId, selectedPerson.value.personId, card.cardId, status); cards.value = await portalApi.getAccessPersonCards(tenantId, selectedPerson.value.personId) } catch (cause) { error.value = cause instanceof Error ? cause.message : '门卡状态更新失败。' } }
async function setPersonStatus(person: AccessPerson, status: string): Promise<void> { try { await portalApi.updateAccessPersonStatus(tenantId, person.personId, status); await loadWorkspace() } catch (cause) { error.value = cause instanceof Error ? cause.message : '人员状态更新失败。' } }
</script>

<template>
  <PageHeading eyebrow="门禁管理 / 授权管理" title="门组与人员授权" description="维护门组、门点关联、授权人员和门卡资料。"><button class="button button--primary" type="button" @click="openCreateGroup"><Plus :size="15" /> 新建门组</button></PageHeading>
  <p v-if="message" class="success-inline" role="status">{{ message }}</p><p v-if="error" class="error-inline" role="alert">{{ error }}</p>
  <section class="panel table-panel"><div class="section-title"><div><span class="eyebrow">授权范围</span><h2>门组</h2></div><span class="muted">共 {{ groupTotal }} 个</span></div><div class="access-toolbar"><label class="search-field"><input v-model="groupSearch" placeholder="搜索门组、区域或策略" @keyup.enter="groupPage = 0; loadWorkspace()" /></label><button class="button button--quiet" type="button" @click="groupPage = 0; loadWorkspace()">搜索</button></div><div class="table-scroll"><table class="data-table"><thead><tr><th>门组</th><th>区域</th><th>策略</th><th>门点</th><th>人员</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="group in groups" :key="group.groupId" :class="{ 'is-selected-row': group.groupId === selectedGroupId }" @click="selectedGroupId = group.groupId"><td><strong>{{ group.name }}</strong><small class="cell-subtext">{{ group.groupId }}</small></td><td>{{ group.building }}</td><td>{{ group.policyRef }}<small class="cell-subtext">{{ group.accessHours }}</small></td><td>{{ group.doorCount }}</td><td>{{ group.memberCount }}</td><td>{{ group.status }}</td><td><button v-if="group.status !== 'RETIRED'" class="table-action" type="button" @click.stop="openEditGroup(group)">编辑</button><button v-if="group.status !== 'RETIRED'" class="table-action table-action--quiet" type="button" @click.stop="retireGroup(group)">退役</button></td></tr><tr v-if="!groups.length"><td colspan="7" class="empty-state">暂无门组。</td></tr></tbody></table></div><div class="table-footer"><span>第 {{ groupPage + 1 }} / {{ groupPageCount }} 页</span><div class="pagination"><button type="button" :disabled="groupPage <= 0" @click="groupPage--; loadWorkspace()">上一页</button><button type="button" :disabled="groupPage + 1 >= groupPageCount" @click="groupPage++; loadWorkspace()">下一页</button></div></div></section>
  <section v-if="selectedGroup" class="panel table-panel"><div class="section-title"><div><span class="eyebrow">{{ selectedGroup.name }} / 门点</span><h2>关联门点</h2></div><button class="button button--primary" type="button" @click="saveDoors">保存关联</button></div><div class="door-group-dialog-doors"><label v-for="door in doors" :key="door.doorId"><input v-model="groupDoorIds" type="checkbox" :value="door.doorId" /><span><strong>{{ door.doorId }}</strong><small>{{ door.securityZone }} · {{ door.status }}</small></span></label></div><div class="table-footer"><span>已选 {{ groupDoorIds.length }} 个门点，共 {{ doorTotal }} 个</span><div class="pagination"><button type="button" :disabled="doorPage <= 0" @click="doorPage--; loadDoors()">上一页</button><span>第 {{ doorPage + 1 }} / {{ doorPageCount }} 页</span><button type="button" :disabled="doorPage + 1 >= doorPageCount" @click="doorPage++; loadDoors()">下一页</button></div></div></section>
  <section v-if="selectedGroup" class="panel table-panel"><div class="section-title"><div><span class="eyebrow">门组成员</span><h2>授权人员</h2></div><button class="button button--primary" type="button" @click="memberDialog = true"><Plus :size="15" /> 添加人员</button></div><div class="table-scroll"><table class="data-table"><thead><tr><th>姓名</th><th>编号</th><th>部门</th><th>门卡</th><th>操作</th></tr></thead><tbody><tr v-for="person in members" :key="person.personId"><td>{{ person.displayName }}</td><td>{{ person.personId }}</td><td>{{ person.departmentCode || '—' }}</td><td>{{ person.activeCardCount }} / {{ person.cardCount }}</td><td><button class="table-action" type="button" @click="removeMember(person)">移除</button></td></tr><tr v-if="!members.length"><td colspan="5" class="empty-state">当前门组暂无人员。</td></tr></tbody></table></div></section>
  <section class="panel table-panel"><div class="section-title"><div><span class="eyebrow">独立目录</span><h2>用户—门卡</h2></div><button class="button button--primary" type="button" @click="openCreatePerson"><Plus :size="15" /> 新增用户</button></div><div class="access-toolbar"><label class="search-field"><input v-model="personSearch" placeholder="搜索姓名、编号或部门" @keyup.enter="personPage = 0; loadWorkspace()" /></label><button class="button button--quiet" type="button" @click="personPage = 0; loadWorkspace()">搜索</button></div><div class="table-scroll"><table class="data-table"><thead><tr><th>姓名</th><th>编号</th><th>类型</th><th>部门</th><th>门卡</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="person in people" :key="person.personId" :class="{ 'is-selected-row': person.personId === selectedPersonId }" @click="selectPerson(person.personId)"><td>{{ person.displayName }}</td><td>{{ person.personId }}</td><td>{{ person.personnelType }}</td><td>{{ person.departmentCode || '—' }}</td><td>{{ person.activeCardCount }} / {{ person.cardCount }}</td><td>{{ person.status }}</td><td><button class="table-action" type="button" @click.stop="openEditPerson(person)">编辑</button><button v-if="person.status !== 'RETIRED'" class="table-action table-action--quiet" type="button" @click.stop="setPersonStatus(person, person.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE')">{{ person.status === 'ACTIVE' ? '停用' : '启用' }}</button></td></tr><tr v-if="!people.length"><td colspan="7" class="empty-state">暂无人员。</td></tr></tbody></table></div><div class="table-footer"><span>第 {{ personPage + 1 }} / {{ personPageCount }} 页</span><div class="pagination"><button type="button" :disabled="personPage <= 0" @click="personPage--; loadWorkspace()">上一页</button><button type="button" :disabled="personPage + 1 >= personPageCount" @click="personPage++; loadWorkspace()">下一页</button></div></div></section>
  <section v-if="selectedPerson" class="panel table-panel"><div class="section-title"><div><span class="eyebrow">{{ selectedPerson.displayName }} / 门卡</span><h2>卡片明细</h2></div><button class="button button--primary" type="button" @click="openCreateCard"><Plus :size="15" /> 增加门卡</button></div><div class="table-scroll"><table class="data-table"><thead><tr><th>卡号</th><th>发卡方</th><th>状态</th><th>有效期</th><th>操作</th></tr></thead><tbody><tr v-for="card in cards" :key="card.cardId"><td>{{ card.maskedNumber }}</td><td>{{ card.issuer }}</td><td>{{ card.status }}</td><td>{{ card.validFrom }}<span v-if="card.validUntil"> 至 {{ card.validUntil }}</span></td><td><button class="table-action" type="button" @click="openEditCard(card)">编辑</button><button class="table-action table-action--quiet" type="button" @click="setCardStatus(card, card.status === 'ACTIVE' ? 'LOST' : 'ACTIVE')">{{ card.status === 'ACTIVE' ? '挂失' : '恢复' }}</button></td></tr><tr v-if="!cards.length"><td colspan="5" class="empty-state">该用户没有门卡。</td></tr></tbody></table></div></section>
  <section v-if="groupDialog || personDialog || cardDialog || memberDialog" class="voucher-dialog-backdrop" @click.self="groupDialog = false; personDialog = false; cardDialog = false; memberDialog = false"><form v-if="groupDialog" class="panel voucher-create-dialog" @submit.prevent="saveGroup"><h2>{{ editingGroup ? '编辑门组' : '新建门组' }}</h2><label class="field-label">名称<input v-model.trim="groupForm.name" class="real-select" required /></label><label class="field-label">区域<input v-model.trim="groupForm.building" class="real-select" required /></label><label class="field-label">策略<input v-model.trim="groupForm.policyRef" class="real-select" required /></label><label class="field-label">时段<input v-model.trim="groupForm.accessHours" class="real-select" required /></label><button class="button button--primary" type="submit"><Check :size="15" />保存</button></form><form v-else-if="personDialog" class="panel voucher-create-dialog" @submit.prevent="savePerson"><h2>{{ editingPerson ? '编辑人员' : '新增人员' }}</h2><label class="field-label">编号<input v-model.trim="personForm.personId" class="real-select" required :readonly="editingPerson" /></label><label class="field-label">姓名<input v-model.trim="personForm.displayName" class="real-select" required /></label><label class="field-label">部门<input v-model.trim="personForm.departmentCode" class="real-select" /></label><label class="field-label">人员类型<input v-model.trim="personForm.personnelType" class="real-select" required /></label><label class="field-label">任职状态<select v-model="personForm.employmentStatus" class="real-select"><option>ACTIVE</option><option>INACTIVE</option><option>ON_LEAVE</option><option>RETIRED</option></select></label><button class="button button--primary" type="submit">保存</button></form><form v-else-if="cardDialog" class="panel voucher-create-dialog" @submit.prevent="saveCard"><h2>{{ editingCard ? '编辑门卡' : '增加门卡' }}</h2><label class="field-label">凭证引用<input v-model.trim="cardForm.credentialRef" class="real-select" :required="!editingCard" :readonly="Boolean(editingCard)" /></label><label class="field-label">显示卡号<input v-model.trim="cardForm.maskedNumber" class="real-select" required /></label><label class="field-label">发卡方<input v-model.trim="cardForm.issuer" class="real-select" required /></label><label class="field-label">有效期开始<input v-model="cardForm.validFrom" class="real-select" type="datetime-local" /></label><label class="field-label">有效期结束<input v-model="cardForm.validUntil" class="real-select" type="datetime-local" /></label><button class="button button--primary" type="submit">保存</button></form><form v-else class="panel voucher-create-dialog" @submit.prevent="addMember"><h2>添加门组成员</h2><label class="field-label">人员<select v-model="memberId" class="real-select" required><option value="" disabled>请选择</option><option v-for="person in availableMembers" :key="person.personId" :value="person.personId">{{ person.displayName }} · {{ person.personId }}</option></select></label><button class="button button--primary" type="submit">加入</button></form></section>
</template>
