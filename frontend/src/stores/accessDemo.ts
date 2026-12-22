import { defineStore } from 'pinia'
import { ref } from 'vue'

export interface AccessDemoDoor {
  id: string
  name: string
  area: string
  controller: string
  status: string
  policy: string
  lastSeen: string
  state: 'online' | 'offline' | 'maintenance'
}

export interface AccessDemoController {
  id: string
  area: string
  model: string
  protocol: string
  state: 'online' | 'offline'
}

export interface AccessDemoCard {
  id: string
  maskedNumber: string
  status: '正常' | '已挂失'
}

export interface AccessDemoPerson {
  id: string
  name: string
  category: string
  cards: AccessDemoCard[]
}

export interface AccessDemoGroup {
  id: string
  name: string
  building: string
  policy: string
  accessHours: string
  active: boolean
  doorIds: string[]
  memberIds: string[]
}

export const useAccessDemoStore = defineStore('access-demo', () => {
  const controllers = ref<AccessDemoController[]>([
    { id: 'AC-240318-01', area: '图书馆', model: 'AC-8000', protocol: 'OSDP', state: 'online' },
    { id: 'AC-240112-07', area: '生活区', model: 'AC-6000', protocol: 'Wiegand', state: 'offline' },
    { id: 'AC-240425-03', area: '教学区', model: 'AC-8000', protocol: 'OSDP', state: 'online' },
    { id: 'AC-231208-11', area: '行政区', model: 'AC-6000', protocol: 'Wiegand', state: 'online' },
    { id: 'AC-240901-02', area: '公共场馆', model: 'AC-8000', protocol: 'OSDP', state: 'online' },
    { id: 'AC-240410-09', area: '生活区', model: 'AC-6000', protocol: 'Wiegand', state: 'online' },
  ])

  const doors = ref<AccessDemoDoor[]>([
    {
      id: 'LIB-E-01',
      name: '图书馆东侧入口',
      area: '图书馆',
      controller: 'AC-240318-01',
      status: '在线',
      policy: '师生通行 · 全天',
      lastSeen: '12:42:10',
      state: 'online',
    },
    {
      id: 'DORM-3-N',
      name: '3 号宿舍楼北门',
      area: '生活区',
      controller: 'AC-240112-07',
      status: '离线',
      policy: '本楼住宿人员',
      lastSeen: '12:21:04',
      state: 'offline',
    },
    {
      id: 'LAB-W-02',
      name: '实验楼西侧入口',
      area: '教学区',
      controller: 'AC-240425-03',
      status: '在线',
      policy: '实验室授权人员',
      lastSeen: '12:41:57',
      state: 'online',
    },
    {
      id: 'ADMIN-1',
      name: '行政楼 1 号门',
      area: '行政区',
      controller: 'AC-231208-11',
      status: '在线',
      policy: '教职工 · 工作日',
      lastSeen: '12:42:02',
      state: 'online',
    },
    {
      id: 'GYM-S-01',
      name: '体育馆南入口',
      area: '公共场馆',
      controller: 'AC-240901-02',
      status: '维护中',
      policy: '活动预约人员',
      lastSeen: '11:58:42',
      state: 'maintenance',
    },
    {
      id: 'CANTEEN-2',
      name: '二食堂员工通道',
      area: '生活区',
      controller: 'AC-240410-09',
      status: '在线',
      policy: '食堂工作人员',
      lastSeen: '12:39:18',
      state: 'online',
    },
    {
      id: 'T1-E',
      name: '一号教学楼 · 东门',
      area: '东校区 · 教学区',
      controller: 'AC-240425-03',
      status: '在线',
      policy: '师生教学时段',
      lastSeen: '12:41:55',
      state: 'online',
    },
    {
      id: 'T1-S',
      name: '一号教学楼 · 南门',
      area: '东校区 · 教学区',
      controller: 'AC-240425-03',
      status: '在线',
      policy: '师生教学时段',
      lastSeen: '12:41:52',
      state: 'online',
    },
    {
      id: 'T1-N',
      name: '一号教学楼 · 北门',
      area: '东校区 · 教学区',
      controller: 'AC-240425-03',
      status: '在线',
      policy: '师生教学时段',
      lastSeen: '12:41:50',
      state: 'online',
    },
    {
      id: 'T2-M',
      name: '二号教学楼 · 主入口',
      area: '东校区 · 教学区',
      controller: 'AC-231208-11',
      status: '在线',
      policy: '师生教学时段',
      lastSeen: '12:42:02',
      state: 'online',
    },
    {
      id: 'LAB-W',
      name: '实验楼 · 西侧入口',
      area: '东校区 · 实验区',
      controller: 'AC-240318-01',
      status: '在线',
      policy: '实验室授权名单',
      lastSeen: '12:42:10',
      state: 'online',
    },
    {
      id: 'LAB-R',
      name: '实验楼 · 高安全区',
      area: '东校区 · 实验区',
      controller: 'AC-240318-01',
      status: '在线',
      policy: '实验室授权名单',
      lastSeen: '12:42:10',
      state: 'online',
    },
    {
      id: 'DORM-1-E',
      name: '1 号宿舍楼东门',
      area: '生活区 · 宿舍区',
      controller: 'AC-240112-07',
      status: '离线',
      policy: '本楼住宿人员',
      lastSeen: '12:21:04',
      state: 'offline',
    },
    {
      id: 'DORM-2-W',
      name: '2 号宿舍楼西门',
      area: '生活区 · 宿舍区',
      controller: 'AC-240112-07',
      status: '离线',
      policy: '本楼住宿人员',
      lastSeen: '12:21:04',
      state: 'offline',
    },
    {
      id: 'T1-W',
      name: '一号教学楼 · 西门',
      area: '东校区 · 教学区',
      controller: 'AC-240425-03',
      status: '在线',
      policy: '师生教学时段',
      lastSeen: '12:41:48',
      state: 'online',
    },
    {
      id: 'LIB-W-01',
      name: '图书馆西侧入口',
      area: '图书馆',
      controller: 'AC-240318-01',
      status: '在线',
      policy: '师生通行 · 全天',
      lastSeen: '12:42:10',
      state: 'online',
    },
    {
      id: 'SPORT-E-01',
      name: '体育馆东入口',
      area: '公共场馆',
      controller: 'AC-240901-02',
      status: '在线',
      policy: '活动预约人员',
      lastSeen: '12:42:02',
      state: 'online',
    },
    {
      id: 'CANTEEN-1',
      name: '一食堂员工通道',
      area: '生活区',
      controller: 'AC-240410-09',
      status: '在线',
      policy: '食堂工作人员',
      lastSeen: '12:39:18',
      state: 'online',
    },
    {
      id: 'LAB-S-01',
      name: '实验楼南侧入口',
      area: '东校区 · 实验区',
      controller: 'AC-240318-01',
      status: '在线',
      policy: '实验室授权名单',
      lastSeen: '12:42:10',
      state: 'online',
    },
    {
      id: 'ADMIN-2',
      name: '行政楼 2 号门',
      area: '行政区',
      controller: 'AC-231208-11',
      status: '在线',
      policy: '教职工 · 工作日',
      lastSeen: '12:42:02',
      state: 'online',
    },
  ])

  const people = ref<AccessDemoPerson[]>([
    { id: 'S-2024-0321', name: '陈雨桐', category: '本科生 · 计算机学院', cards: [{ id: 'CARD-0321', maskedNumber: '•••• 0321', status: '正常' }] },
    { id: 'S-2023-1846', name: '林知远', category: '本科生 · 人文学院', cards: [{ id: 'CARD-2086', maskedNumber: '•••• 2086', status: '正常' }] },
    { id: 'T-0010382', name: '周老师', category: '教职工 · 人文学院', cards: [{ id: 'CARD-0382', maskedNumber: '•••• 0382', status: '正常' }] },
    { id: 'S-2022-0872', name: '王志远', category: '研究生 · 建筑学院', cards: [{ id: 'CARD-0872', maskedNumber: '•••• 0872', status: '已挂失' }] },
  ])

  const groups = ref<AccessDemoGroup[]>([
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

  function toggleControllerState(controllerId: string): 'online' | 'offline' | undefined {
    const current = controllers.value.find((controller) => controller.id === controllerId)
    if (!current) return undefined
    const state = current.state === 'online' ? 'offline' : 'online'
    controllers.value = controllers.value.map((controller) =>
      controller.id === controllerId ? { ...controller, state } : controller,
    )
    doors.value = doors.value.map((door) => door.controller === controllerId && door.state !== 'maintenance'
      ? { ...door, state, status: state === 'online' ? '在线' : '离线' }
      : door)
    return state
  }

  function removeController(controllerId: string): void {
    controllers.value = controllers.value.filter((controller) => controller.id !== controllerId)
    doors.value = doors.value.map((door) => door.controller === controllerId
      ? { ...door, controller: '未绑定', status: '待连接', state: 'offline' }
      : door)
  }

  function removeDoor(doorId: string): void {
    doors.value = doors.value.filter((door) => door.id !== doorId)
    groups.value = groups.value.map((group) => ({
      ...group,
      doorIds: group.doorIds.filter((id) => id !== doorId),
    }))
  }

  function removeGroup(groupId: string): void {
    groups.value = groups.value.filter((group) => group.id !== groupId)
  }

  function removePerson(personId: string): void {
    people.value = people.value.filter((person) => person.id !== personId)
    groups.value = groups.value.map((group) => ({
      ...group,
      memberIds: group.memberIds.filter((id) => id !== personId),
    }))
  }

  function addPerson(person: AccessDemoPerson): void {
    people.value.unshift(person)
  }

  function addCard(personId: string, cardSuffix: string): AccessDemoCard | undefined {
    const person = people.value.find((item) => item.id === personId)
    if (!person || people.value.some((item) => item.cards.some((card) => card.id === `CARD-${cardSuffix}`))) {
      return undefined
    }
    const card = { id: `CARD-${cardSuffix}`, maskedNumber: `•••• ${cardSuffix}`, status: '正常' as const }
    person.cards.push(card)
    return card
  }

  function removeCard(personId: string, cardId: string): void {
    const person = people.value.find((item) => item.id === personId)
    if (person) person.cards = person.cards.filter((card) => card.id !== cardId)
  }

  return {
    controllers,
    doors,
    groups,
    people,
    addCard,
    addPerson,
    removeCard,
    removeController,
    removeDoor,
    removeGroup,
    removePerson,
    toggleControllerState,
  }
})
