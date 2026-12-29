export type CampaignStatus = 'ACTIVE' | 'PENDING' | 'DRAFT' | 'PAUSED'

export interface VoucherCampaign {
  id: string
  name: string
  type: string
  faceValue: string
  audience: string
  scene: string
  claimed: number
  quota: number
  redeemed: number
  expires: string
  status: CampaignStatus
  scopeType?: 'ALL' | 'SUBJECT_SOURCE' | 'ACCOUNT_IDS'
  scopeValue?: string
}

export interface ApprovalRequest {
  id: string
  department: string
  applicant: string
  packageName: string
  type: string
  quantity: number
  amount: string
  submittedAt: string
  status: '待审核' | '已通过' | '已退回'
}

export interface RedemptionRecord {
  time: string
  orderId: string
  holder: string
  campaign: string
  merchant: string
  faceValue: string
  paid: string
  channel: string
  status: string
}

export interface VoucherSettlement {
  merchant: string
  windows: number
  orders: number
  discount: string
  payable: string
  status: '待对账' | '已核对'
}

export interface VoucherDraftInput {
  name: string
  type: string
  value: string
  threshold: string
  quantity: string
  audience: string
  scene: string
  validUntil: string
  approvalDepartment: string
  scopeType: 'ALL' | 'SUBJECT_SOURCE' | 'ACCOUNT_IDS'
  subjectSource: string
  accountIds: string
}

export const demoVoucherCampaigns: VoucherCampaign[] = [
  {
    id: 'VCH-202612-018',
    name: '冬至暖心餐券',
    type: '满减券',
    faceValue: '满 ¥30 减 ¥8',
    audience: '东校区本科生',
    scene: '东区一食堂 · 12 家商户',
    claimed: 3_862,
    quota: 5_000,
    redeemed: 2_145,
    expires: '2026-12-31',
    status: 'ACTIVE',
  },
  {
    id: 'VCH-202612-017',
    name: '教职工工作餐次卡',
    type: '次卡券',
    faceValue: '10 次 · ¥120',
    audience: '在职教职工名单',
    scene: '教工餐厅 · 4 个窗口',
    claimed: 624,
    quota: 800,
    redeemed: 2_390,
    expires: '2027-01-31',
    status: 'ACTIVE',
  },
  {
    id: 'VCH-202612-016',
    name: '迎新餐饮补贴',
    type: '储值券',
    faceValue: '¥50',
    audience: '2026 级新生',
    scene: '全校食堂 · 乘车场景',
    claimed: 0,
    quota: 6_000,
    redeemed: 0,
    expires: '2027-03-01',
    status: 'PENDING',
  },
  {
    id: 'VCH-202612-011',
    name: '勤工助学餐补',
    type: '储值券',
    faceValue: '¥100',
    audience: '定向学生名单',
    scene: '生活区食堂',
    claimed: 1_180,
    quota: 1_200,
    redeemed: 1_002,
    expires: '2026-12-25',
    status: 'PAUSED',
  },
]

export const demoVoucherApprovals: ApprovalRequest[] = [
  {
    id: 'AP-261221-032',
    department: '学生工作处',
    applicant: '王老师',
    packageName: '迎新餐饮补贴',
    type: '储值券 · ¥50',
    quantity: 6_000,
    amount: '¥ 300,000.00',
    submittedAt: '今天 10:24',
    status: '待审核',
  },
  {
    id: 'AP-261221-029',
    department: '国际合作处',
    applicant: '陈老师',
    packageName: '国际学生欢迎券',
    type: '满减券 · 满 ¥20 减 ¥5',
    quantity: 320,
    amount: '¥ 1,600.00',
    submittedAt: '今天 09:52',
    status: '待审核',
  },
  {
    id: 'AP-261220-014',
    department: '工会办公室',
    applicant: '刘老师',
    packageName: '冬季教职工餐补',
    type: '次卡券 · 8 次',
    quantity: 160,
    amount: '¥ 12,800.00',
    submittedAt: '昨天 16:41',
    status: '已通过',
  },
]

export const demoVoucherRedemptions: RedemptionRecord[] = [
  {
    time: '12:41:53',
    orderId: 'POS-6612081042',
    holder: '林知远 · 2023201846',
    campaign: '冬至暖心餐券',
    merchant: '东区一食堂 · 面档',
    faceValue: '¥8.00',
    paid: '¥24.00',
    channel: 'POS',
    status: '已核销',
  },
  {
    time: '12:40:28',
    orderId: 'POS-6612081037',
    holder: '周老师 · 教职工',
    campaign: '教职工工作餐次卡',
    merchant: '教工餐厅 · 3 号窗',
    faceValue: '1 次',
    paid: '¥0.00',
    channel: 'POS',
    status: '已核销',
  },
  {
    time: '12:37:16',
    orderId: 'BUS-6603140831',
    holder: '陈雨桐 · 2024100321',
    campaign: '勤工助学餐补',
    merchant: '东区摆渡车',
    faceValue: '¥6.00',
    paid: '¥0.00',
    channel: '车载终端',
    status: '已核销',
  },
  {
    time: '12:32:09',
    orderId: 'POS-6612081022',
    holder: '访客 · V-0913',
    campaign: '冬至暖心餐券',
    merchant: '东区一食堂 · 饮品',
    faceValue: '—',
    paid: '—',
    channel: 'POS',
    status: '不适用',
  },
]

export const demoVoucherSettlements: VoucherSettlement[] = [
  {
    merchant: '东区一食堂',
    windows: 12,
    orders: 1_042,
    discount: '¥ 8,336.00',
    payable: '¥ 26,480.00',
    status: '待对账',
  },
  {
    merchant: '教工餐厅',
    windows: 4,
    orders: 386,
    discount: '¥ 4,632.00',
    payable: '¥ 12,180.00',
    status: '待对账',
  },
  {
    merchant: '校园摆渡车',
    windows: 3,
    orders: 214,
    discount: '¥ 1,284.00',
    payable: '¥ 2,140.00',
    status: '已核对',
  },
]
