/** 알림을 받는 채널. */
export type Channel = 'SLACK' | 'DISCORD' | 'TELEGRAM'

/** 로그인한 사용자. */
export interface Me {
  id: string
  email: string
  nickname: string
  status: string
  role: string
  authProvider: 'GOOGLE' | 'KAKAO' | 'NAVER'
  registeredAt: string
}

/** 사용자의 채널 하나와 그 연결 상태. */
export interface ChannelBinding {
  channel: Channel
  status: 'PENDING' | 'ACTIVE' | 'REVOKED'
  addressMasked: string | null
  boundAt: string | null
  revokedAt: string | null
}

/** 사용자가 등록한 키워드 하나. */
export interface Subscription {
  id: string
  keywordId: string
  name: string
  canonicalKey: string
  channels: Channel[]
  enabled: boolean
  registeredAt: string
  disabledAt: string | null
}
