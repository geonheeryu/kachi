import { useState } from 'react'
import type { Channel, Subscription } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorText } from '../../ui/ErrorText'
import { CHANNEL_NAMES } from '../channels/channels'
import { ChannelPicker } from './ChannelPicker'
import { useDeleteKeyword, useUpdateKeyword } from './queries'

/** 등록한 키워드 하나와, 끄고 켜고 채널을 바꾸고 삭제하는 조작. */
export function KeywordItem({ subscription, connected }: { subscription: Subscription; connected: Channel[] }) {
  const [mode, setMode] = useState<'view' | 'channels' | 'delete'>('view')
  const [picked, setPicked] = useState<Channel[]>([])
  const update = useUpdateKeyword(subscription.id)
  const remove = useDeleteKeyword(subscription.id)
  const { name, enabled } = subscription

  const receiving = subscription.channels.filter((it) => connected.includes(it))
  const channels = picked.filter((it) => connected.includes(it))
  const disconnected = subscription.channels.filter((it) => !connected.includes(it))

  // 진행 중인 요청을 빼고 지우는 지난 실패
  const clearErrors = (): void => {
    for (const request of [update, remove]) {
      if (request.isError) {
        request.reset()
      }
    }
  }
  const open = (next: 'view' | 'channels' | 'delete'): void => {
    clearErrors()
    setMode(next)
  }

  return (
    <li className="flex flex-col gap-3 px-5 py-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex min-w-0 flex-1 basis-48 flex-col gap-1">
          <h2 className={`font-semibold ${enabled ? '' : 'text-muted'}`}>{name}</h2>
          <p className="text-sm text-muted">
            {enabled ? receiving.map((it) => CHANNEL_NAMES[it]).join(', ') : '꺼 둠'}
          </p>
          {disconnected.length > 0 && (
            <p className="text-sm text-warn">
              {disconnected.map((it) => CHANNEL_NAMES[it]).join(', ')} 연결이 끊겨 그쪽으로는 알림이 가지 않습니다.
            </p>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            role="switch"
            aria-checked={enabled}
            aria-label={`${name} 알림 받기`}
            disabled={update.isPending}
            onClick={() => {
              clearErrors()
              update.mutate({ enabled: !enabled })
            }}
            className="relative mr-2 h-6 w-11 rounded-full bg-muted/50 transition-colors disabled:opacity-50 aria-checked:bg-accent"
          >
            <span
              className={`absolute top-0.5 left-0.5 size-5 rounded-full bg-surface transition-transform motion-reduce:transition-none ${enabled ? 'translate-x-5' : ''}`}
            />
          </button>
          <Button
            aria-label={`${name} 채널 바꾸기`}
            aria-expanded={mode === 'channels'}
            disabled={connected.length === 0}
            onClick={() => {
              setPicked(receiving)
              open('channels')
            }}
          >
            채널
          </Button>
          <Button aria-label={`${name} 삭제`} aria-expanded={mode === 'delete'} onClick={() => open('delete')}>
            삭제
          </Button>
        </div>
      </div>

      {mode === 'channels' && (
        <div role="group" aria-label={`${name} 채널`} className="flex flex-wrap items-center gap-3">
          <div className="flex-1 basis-64">
            <ChannelPicker connected={connected} selected={channels} onChange={setPicked} />
          </div>
          <Button
            look="primary"
            disabled={update.isPending || channels.length === 0}
            onClick={() => {
              clearErrors()
              update.mutate({ channels }, { onSuccess: () => setMode('view') })
            }}
          >
            저장
          </Button>
          <Button onClick={() => open('view')}>취소</Button>
        </div>
      )}

      {mode === 'delete' && (
        <div role="group" aria-label={`${name} 삭제 확인`} className="flex flex-wrap items-center gap-3">
          <p className="flex-1 basis-64 text-sm">이 키워드를 삭제할까요? 알림만 멈추려면 꺼 두면 됩니다.</p>
          <Button
            look="danger"
            disabled={remove.isPending}
            onClick={() => {
              clearErrors()
              remove.mutate()
            }}
          >
            삭제하기
          </Button>
          <Button onClick={() => open('view')}>취소</Button>
        </div>
      )}

      <ErrorText error={update.error ?? remove.error} />
    </li>
  )
}
