import type { Channel, ChannelBinding, NotificationChannel } from '../../api/types'

export const CHANNEL_NAMES: Record<NotificationChannel, string> = {
  SLACK: 'Slack',
  DISCORD: 'Discord',
  TELEGRAM: 'Telegram',
  SMS: '문자',
  KAKAO: '카카오톡',
  EMAIL: '이메일',
}

/** webhook 주소를 붙여 넣어 연결하는 채널. */
export interface WebhookChannel {
  channel: 'SLACK' | 'DISCORD'
  placeholder: string
  guide: { text: string; url: string }
}

export const WEBHOOK_CHANNELS: WebhookChannel[] = [
  {
    channel: 'SLACK',
    placeholder: 'https://hooks.slack.com/services/...',
    guide: {
      text: 'Slack 앱을 만들고 Incoming Webhooks를 켠 뒤, 알림을 받을 채널의 Webhook URL을 복사합니다.',
      url: 'https://docs.slack.dev/messaging/sending-messages-using-incoming-webhooks/',
    },
  },
  {
    channel: 'DISCORD',
    placeholder: 'https://discord.com/api/webhooks/...',
    guide: {
      text: '알림을 받을 채널의 설정에서 연동을 열고, 웹후크를 만들어 웹후크 URL을 복사합니다.',
      url: 'https://support.discord.com/hc/en-us/articles/228383668',
    },
  },
]

/** 지금 알림을 받을 수 있는 채널만 고르는 함수. */
export function connectedChannels(bindings: ChannelBinding[]): Channel[] {
  return bindings.filter((it) => it.status === 'ACTIVE').map((it) => it.channel)
}
