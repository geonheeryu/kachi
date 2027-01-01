import { Button } from '../../ui/Button'
import { ErrorText } from '../../ui/ErrorText'
import { Loaded } from '../../ui/Loaded'
import { PageTitle } from '../../ui/PageTitle'
import { useReceivedNotifications } from './queries'
import { ReceivedItem } from './ReceivedItem'

/** 채널로 받은 요약을 다시 읽는 화면. */
export function ReceivedPage() {
  const received = useReceivedNotifications()

  return (
    <>
      <PageTitle title="받은 요약">연결한 채널로 보낸 요약을 최근 순으로 보여 줍니다.</PageTitle>
      <Loaded query={received}>
        {(notifications) =>
          notifications.length === 0 ? (
            <p className="py-10 text-center text-sm text-muted">
              받은 요약이 없습니다. 등록한 키워드의 새 소식이 나오면 여기에 쌓입니다.
            </p>
          ) : (
            <div className="flex flex-col items-center gap-4">
              <ul className="w-full divide-y divide-line rounded-lg border border-line bg-surface">
                {notifications.map((it) => (
                  <ReceivedItem key={it.notificationId} notification={it} />
                ))}
              </ul>
              {received.isFetchNextPageError && <ErrorText error={received.error} />}
              {received.hasNextPage && (
                <Button disabled={received.isFetchingNextPage} onClick={() => void received.fetchNextPage()}>
                  {received.isFetchingNextPage ? '불러오는 중입니다' : '더 보기'}
                </Button>
              )}
            </div>
          )
        }
      </Loaded>
    </>
  )
}
