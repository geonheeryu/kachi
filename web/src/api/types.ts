/** 사용자가 연결해 알림을 받는 채널. */
export type Channel = 'SLACK' | 'DISCORD' | 'TELEGRAM'

/** 알림이 나갈 수 있는 모든 채널. */
export type NotificationChannel = Channel | 'SMS' | 'KAKAO' | 'EMAIL'

/** 로그인한 사용자. */
export interface Me {
  id: string
  email: string
  nickname: string
  status: string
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

/** 채널로 받은 알림 하나. 한 요약을 두 채널로 받으면 두 건이다. */
export interface ReceivedNotification {
  notificationId: string
  channel: NotificationChannel
  /** 이 알림을 받게 한 키워드의 정규화한 값. */
  keywords: string[]
  message: string | null
  requestedAt: string
}

/** 받은 알림의 한 페이지. 마지막 페이지면 `nextCursor`가 null이다. */
export interface ReceivedNotificationPage {
  notifications: ReceivedNotification[]
  nextCursor: string | null
}
