<script setup lang="ts">
import { ArrowRight, Check, DoorOpen, Plus, ShieldCheck, UsersRound } from '@lucide/vue'
import { computed, reactive, ref } from 'vue'

import ApiPendingState from '@/components/ApiPendingState.vue'
import PageHeading from '@/components/PageHeading.vue'
import { useSessionStore } from '@/stores/session'

interface DoorGroup {
  id: string
  name: string
  building: string
  policy: string
  accessHours: string
  active: boolean
  doorIds: string[]
  memberIds: string[]
}

interface CampusPerson {
  id: string
  name: string
  category: string
}

const session = useSessionStore()
const people: CampusPerson[] = [
  { id: 'S-2024-0321', name: '陈雨桐', category: '本科生 · 计算机学院' },
  { id: 'S-2023-1846', name: '林知远', category: '本科生 · 人文学院' },
  { id: 'T-0010382', name: '周老师', category: '教职工 · 人文学院' },
  { id: 'S-2022-0872', name: '王志远', category: '研究生 · 建筑学院' },
]
const doors = [
  { id: 'T1-E', name: '一号教学楼 · 东门', area: '一号教学楼' },
  { id: 'T1-S', name: '一号教学楼 · 南门', area: '一号教学楼' },
  { id: 'T1-N', name: '一号教学楼 · 北门', area: '一号教学楼' },
  { id: 'T2-M', name: '二号教学楼 · 主入口', area: '二号教学楼' },
  { id: 'LAB-W', name: '实验楼 · 西侧入口', area: '实验楼' },
  { id: 'LAB-R', name: '实验楼 · 高安全区', area: '实验楼' },
]

const groups = ref<DoorGroup[]>([
  {
    id: 'DG-T1-001',
    name: '一号教学楼',
    building: '东校区 · 教学区',
    policy: '师生教学时段',
    accessHours: '06:30–23:00',
    active: true,
    doorIds: ['T1-E', 'T1-S', 'T1-N'],
    memberIds: ['S-2024-0321', 'T-0010382'],
  },
  {
    id: 'DG-T2-002',
    name: '二号教学楼',
    building: '东校区 · 教学区',
    policy: '师生教学时段',
    accessHours: '06:30–23:00',
    active: true,
    doorIds: ['T2-M'],
    memberIds: ['S-2023-1846', 'T-0010382'],
  },
  {
    id: 'DG-LAB-003',
    name: '实验楼高安全区',
    building: '东校区 · 实验区',
    policy: '实验室授权名单',
    accessHours: '工作日 07:00–21:30',
    active: true,
    doorIds: ['LAB-R'],
    memberIds: ['S-2022-0872'],
  },
])

const selectedGroupId = ref('DG-T1-001')
const memberDialogOpen = ref(false)
const groupDialogOpen = ref(false)
const selectedPersonId = ref('')
const testPersonId = ref('S-2024-0321')
const testDoorId = ref('T1-E')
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
    .map((id) => people.find((person) => person.id === id))
    .filter((person): person is CampusPerson => person !== undefined),
)
const availablePeople = computed(() =>
  people.filter((person) => !selectedGroup.value?.memberIds.includes(person.id)),
)
const totalAssignedPeople = computed(
  () => new Set(groups.value.flatMap((item) => item.memberIds)).size,
)
const testPerson = computed(() => people.find((person) => person.id === testPersonId.value))
const testDoor = computed(() => doors.find((door) => door.id === testDoorId.value))

function updateSelectedGroup(update: (group: DoorGroup) => DoorGroup): void {
  groups.value = groups.value.map((group) =>
    group.id === selectedGroupId.value ? update(group) : group,
  )
  testResult.value = undefined
}

function addMember(): void {
  if (!selectedGroup.value || !selectedPersonId.value) return
  const person = people.find((item) => item.id === selectedPersonId.value)
  if (!person || selectedGroup.value.memberIds.includes(person.id)) return
  updateSelectedGroup((group) => ({ ...group, memberIds: [...group.memberIds, person.id] }))
  feedback.value = `${person.name}已加入“${selectedGroup.value.name}”门组。`
  selectedPersonId.value = ''
  memberDialogOpen.value = false
}

function removeMember(person: CampusPerson): void {
  updateSelectedGroup((group) => ({
    ...group,
    memberIds: group.memberIds.filter((id) => id !== person.id),
  }))
  feedback.value = `${person.name}已从当前门组移除。`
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

function selectGroup(groupId: string): void {
  selectedGroupId.value = groupId
  testResult.value = undefined
}

function createGroup(): void {
  const nextGroup: DoorGroup = {
    id: `DG-${String(groups.value.length + 1).padStart(3, '0')}`,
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
  const allowed = Boolean(
    selectedGroup.value?.active &&
    selectedGroup.value.memberIds.includes(testPersonId.value) &&
    selectedGroup.value.doorIds.includes(testDoorId.value),
  )
  const reason = !selectedGroup.value?.active
    ? '门组已停用'
    : !selectedGroup.value.memberIds.includes(testPersonId.value)
      ? '人员不在当前门组'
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
              v-for="door in doors"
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
              <span class="door-group-door-status"><i />在线</span>
            </label>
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
                  <th>校园卡号 / 身份编号</th>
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
                  <td class="access-controller-id">{{ person.id }}</td>
                  <td>
                    <span class="access-result access-result--ok"><i />有效</span>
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
          <legend>关联门点</legend>
          <label v-for="door in doors" :key="door.id"
            ><input v-model="groupDraft.doorIds" type="checkbox" :value="door.id" />{{
              door.name
            }}</label
          >
        </fieldset>
        <div class="voucher-dialog-actions">
          <button class="button button--secondary" type="button" @click="groupDialogOpen = false">
            取消</button
          ><button class="button button--primary" type="submit">
            <Check :size="15" /> 建立门组
          </button>
        </div>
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
              {{ person.name }} · {{ person.category }} · {{ person.id }}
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
    />
    <ApiPendingState />
  </template>
</template>
