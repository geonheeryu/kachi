import { LoadError } from '../../ui/LoadError'
import { Loading } from '../../ui/Loading'
import { PageTitle } from '../../ui/PageTitle'
import { WEBHOOK_CHANNELS } from './channels'
import { useChannelBindings } from './queries'
import { WebhookChannelCard } from './WebhookChannelCard'

/** 알림을 받을 채널을 연결하고 끊는 화면. */
export function ChannelsPage() {
  const bindings = useChannelBindings()

  return (
    <>
      <PageTitle title="채널">요약을 받을 곳입니다. 하나 이상 연결해야 키워드를 등록할 수 있습니다.</PageTitle>
      {bindings.isPending ? (
        <Loading />
      ) : bindings.isError ? (
        <LoadError query={bindings} />
      ) : (
        <ul className="flex flex-col gap-4">
          {WEBHOOK_CHANNELS.map((it) => (
            <WebhookChannelCard
              key={it.channel}
              {...it}
              binding={bindings.data.find((binding) => binding.channel === it.channel && binding.status === 'ACTIVE')}
            />
          ))}
          <li className="flex items-center justify-between rounded-lg border border-dashed border-line px-5 py-4 text-muted">
            <h2 className="font-semibold">Telegram</h2>
            <span className="text-sm">준비 중</span>
          </li>
        </ul>
      )}
    </>
  )
}
