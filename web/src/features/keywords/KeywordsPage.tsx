import { Link } from 'react-router'
import { LoadError } from '../../ui/LoadError'
import { Loading } from '../../ui/Loading'
import { PageTitle } from '../../ui/PageTitle'
import { connectedChannels } from '../channels/channels'
import { useChannelBindings } from '../channels/queries'
import { KeywordForm } from './KeywordForm'
import { KeywordItem } from './KeywordItem'
import { useSubscriptions } from './queries'

/** 키워드를 등록하고 관리하는 화면. */
export function KeywordsPage() {
  const bindings = useChannelBindings()
  const subscriptions = useSubscriptions()

  if (bindings.isError) return <LoadError query={bindings} />
  if (subscriptions.isError) return <LoadError query={subscriptions} />
  if (bindings.isPending || subscriptions.isPending) return <Loading />

  const connected = connectedChannels(bindings.data)

  return (
    <>
      <PageTitle title="키워드">등록한 키워드의 새 소식을 요약해 연결한 채널로 보냅니다.</PageTitle>
      {connected.length === 0 ? (
        <div className="mb-8 flex flex-col gap-2 rounded-lg border border-accent/50 bg-surface px-5 py-4">
          <p className="font-medium">먼저 알림을 받을 채널을 연결해 주세요.</p>
          <Link to="/channels" className="w-fit text-sm font-medium text-accent underline">
            채널 연결하기
          </Link>
        </div>
      ) : (
        <KeywordForm key={connected.join()} connected={connected} />
      )}
      {subscriptions.data.length === 0 ? (
        <p className="py-10 text-center text-sm text-muted">등록한 키워드가 없습니다.</p>
      ) : (
        <ul className="divide-y divide-line rounded-lg border border-line bg-surface">
          {subscriptions.data.map((subscription) => (
            <KeywordItem key={subscription.id} subscription={subscription} connected={connected} />
          ))}
        </ul>
      )}
    </>
  )
}
