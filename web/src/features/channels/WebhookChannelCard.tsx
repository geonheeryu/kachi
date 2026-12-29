import { type FormEvent, useId, useState } from 'react'
import type { ChannelBinding } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorText } from '../../ui/ErrorText'
import { CHANNEL_NAMES, type WebhookChannel } from './channels'
import { useConnectChannel, useDisconnectChannel } from './queries'

/** webhook 채널 하나의 연결 상태와, 연결하고 바꾸고 끊는 조작. */
export function WebhookChannelCard({
  channel,
  placeholder,
  guide,
  binding,
}: WebhookChannel & { binding: ChannelBinding | undefined }) {
  const [mode, setMode] = useState<'view' | 'edit' | 'disconnect'>('view')
  const connect = useConnectChannel(channel)
  const disconnect = useDisconnectChannel(channel)
  const inputId = useId()
  const name = CHANNEL_NAMES[channel]
  const editing = binding === undefined || mode === 'edit'

  // 끝날 때까지 이 카드의 다른 조작을 막는 요청
  const pending = connect.isPending || disconnect.isPending

  const open = (next: 'view' | 'edit' | 'disconnect'): void => {
    connect.reset()
    disconnect.reset()
    setMode(next)
  }

  const submit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault()
    const form = event.currentTarget
    const webhookUrl = new FormData(form).get('webhookUrl')
    if (typeof webhookUrl !== 'string') {
      return
    }
    disconnect.reset()
    connect.mutate(webhookUrl.trim(), {
      onSuccess: () => {
        form.reset()
        setMode('view')
      },
    })
  }

  return (
    <li className="flex flex-col gap-4 rounded-lg border border-line bg-surface px-5 py-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-col gap-1">
          <h2 className="font-semibold">{name}</h2>
          {binding === undefined ? (
            <p className="text-sm text-muted">연결하지 않음</p>
          ) : (
            <p className="text-sm">
              <span className="font-medium text-accent">연결됨</span>{' '}
              <span className="text-muted">{binding.addressMasked}</span>
            </p>
          )}
        </div>
        {binding !== undefined && mode === 'view' && (
          <div className="flex gap-2">
            <Button disabled={pending} onClick={() => open('edit')}>
              주소 바꾸기
            </Button>
            <Button disabled={pending} onClick={() => open('disconnect')}>
              연결 끊기
            </Button>
          </div>
        )}
      </div>

      {binding !== undefined && mode === 'view' && connect.isSuccess && (
        <p role="status" className="text-sm text-muted">
          주소를 저장했습니다.
        </p>
      )}

      {editing && (
        <form onSubmit={submit} className="flex flex-col gap-3">
          <p className="text-sm text-muted">
            {guide.text}{' '}
            <a href={guide.url} target="_blank" rel="noreferrer" className="text-accent underline">
              만드는 방법
            </a>
          </p>
          <label htmlFor={inputId} className="text-sm font-medium">
            {name} webhook 주소
          </label>
          <div className="flex flex-wrap gap-2">
            <input
              id={inputId}
              name="webhookUrl"
              type="url"
              required
              readOnly={pending}
              maxLength={512}
              autoComplete="off"
              spellCheck={false}
              placeholder={placeholder}
              className="min-h-10 min-w-0 flex-1 basis-64 rounded-md border border-line bg-canvas px-3 text-sm"
            />
            <Button type="submit" look="primary" disabled={pending}>
              {binding === undefined ? '연결' : '바꾸기'}
            </Button>
            {binding !== undefined && (
              <Button disabled={pending} onClick={() => open('view')}>
                취소
              </Button>
            )}
          </div>
        </form>
      )}

      {binding !== undefined && mode === 'disconnect' && (
        <div role="group" aria-label={`${name} 연결 끊기 확인`} className="flex flex-wrap items-center gap-3">
          <p className="flex-1 basis-64 text-sm">
            연결을 끊으면 {name}으로는 알림이 가지 않습니다. 등록한 키워드는 그대로 남습니다.
          </p>
          <Button
            look="danger"
            disabled={pending}
            onClick={() => disconnect.mutate(undefined, { onSuccess: () => setMode('view') })}
          >
            끊기
          </Button>
          <Button disabled={pending} onClick={() => open('view')}>
            취소
          </Button>
        </div>
      )}

      <ErrorText error={connect.error ?? disconnect.error} />
    </li>
  )
}
