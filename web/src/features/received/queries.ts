import { useInfiniteQuery } from '@tanstack/react-query'
import { request } from '../../api/client'
import type { ReceivedNotificationPage } from '../../api/types'

const receivedKey = ['received-notifications'] as const
const RECEIVED_PATH = '/api/v1/me/notifications'

/** 내가 받은 알림을 최근에 받은 순으로 나눠 조회하는 hook. */
export function useReceivedNotifications() {
  return useInfiniteQuery({
    queryKey: receivedKey,
    queryFn: ({ pageParam }) =>
      request<ReceivedNotificationPage>(
        'GET',
        pageParam === null ? RECEIVED_PATH : `${RECEIVED_PATH}?${new URLSearchParams({ cursor: pageParam })}`,
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
    select: ({ pages }) => pages.flatMap((it) => it.notifications),
  })
}
