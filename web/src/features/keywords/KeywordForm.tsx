import { type FormEvent, useState } from 'react'
import type { Channel } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorText } from '../../ui/ErrorText'
import { ChannelPicker } from './ChannelPicker'
import { useRegisterKeyword } from './queries'

/** 키워드 등록 폼. 연결한 채널을 모두 고른 채로 시작한다. */
export function KeywordForm({ connected }: { connected: Channel[] }) {
  const [name, setName] = useState('')
  const [excluded, setExcluded] = useState<Channel[]>([])
  const register = useRegisterKeyword()
  const channels = connected.filter((it) => !excluded.includes(it))

  const submit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault()
    register.mutate({ name: name.trim(), channels }, { onSuccess: () => setName('') })
  }

  return (
    <form onSubmit={submit} className="mb-8 flex flex-col gap-3 rounded-lg border border-line bg-surface px-5 py-4">
      <label htmlFor="keyword-name" className="text-sm font-medium">
        새 키워드
      </label>
      <div className="flex gap-2">
        <input
          id="keyword-name"
          value={name}
          onChange={(event) => setName(event.target.value)}
          readOnly={register.isPending}
          maxLength={100}
          autoComplete="off"
          placeholder="예: 삼성전자"
          className="min-h-10 min-w-0 flex-1 rounded-md border border-line bg-canvas px-3"
        />
        <Button
          type="submit"
          look="primary"
          disabled={register.isPending || name.trim() === '' || channels.length === 0}
        >
          등록
        </Button>
      </div>
      {connected.length > 0 && (
        <ChannelPicker
          connected={connected}
          selected={channels}
          disabled={register.isPending}
          onChange={(selected) => setExcluded(connected.filter((it) => !selected.includes(it)))}
        />
      )}
      <ErrorText error={register.error} />
    </form>
  )
}
